package com.takeabreak.api.service

import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.model.RedemptionStatus
import com.takeabreak.api.domain.model.StockResult
import com.takeabreak.api.domain.repository.CatalogRepository
import com.takeabreak.api.domain.repository.RedemptionRepository
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId

class CatalogService(private val catalog: CatalogRepository) {
    suspend fun catalogSince(since: Long?): Catalog = catalog.catalogSince(since)
}

// Resultado de crear un canje, para que la ruta elija el código HTTP
sealed interface RedemptionResult {
    data class Created(val redemption: Redemption) : RedemptionResult
    data class AlreadyExists(val redemption: Redemption) : RedemptionResult
    data object OutOfStock : RedemptionResult
    data object RewardNotFound : RedemptionResult

    // El id ya lo usó otro usuario: no se le muestra su canje
    data object IdTaken : RedemptionResult
}

// clock se reemplaza en los tests para probar el vencimiento sin esperar 10 minutos
class RedemptionService(
    private val redemptions: RedemptionRepository,
    private val catalog: CatalogRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val random = SecureRandom()

    // Un canje de otro usuario se trata como inexistente
    suspend fun find(id: String, userId: String): Redemption? =
        redemptions.find(id)?.takeIf { it.userId == userId }?.let { expireIfDue(it) }

    // El id lo genera el teléfono, así que un reintento devuelve el mismo canje en vez de crear otro.
    // Los puntos salen del premio y no del pedido: manda el servidor aunque el catálogo de la app esté viejo
    suspend fun create(userId: String, id: String, rewardId: String, points: Int): RedemptionResult {
        redemptions.find(id)?.let { return existing(it, userId) }

        val reward = catalog.reward(rewardId)?.takeIf { !it.deleted } ?: return RedemptionResult.RewardNotFound
        val now = clock()
        val redemption = Redemption(
            id = id,
            userId = userId,
            rewardId = rewardId,
            points = reward.points,
            code = newCode(),
            status = RedemptionStatus.ACTIVE,
            createdAt = now,
            expiresAt = now + CODE_TTL_MILLIS,
        )
        return when (val result = redemptions.createIfInStock(redemption, startOfDay(now))) {
            is StockResult.Created -> RedemptionResult.Created(result.redemption)
            // Dos reintentos simultáneos: el segundo llega acá después de que el primero lo guardó
            is StockResult.Existing -> existing(result.redemption, userId)
            StockResult.OutOfStock -> RedemptionResult.OutOfStock
        }
    }

    private suspend fun existing(redemption: Redemption, userId: String): RedemptionResult =
        if (redemption.userId != userId) RedemptionResult.IdTaken
        else RedemptionResult.AlreadyExists(expireIfDue(redemption))

    // El vencimiento se resuelve al consultar, sin un proceso aparte
    private suspend fun expireIfDue(redemption: Redemption): Redemption {
        val expiresAt = redemption.expiresAt ?: return redemption
        if (redemption.status != RedemptionStatus.ACTIVE || clock() < expiresAt) return redemption
        redemptions.markExpired(listOf(redemption.id))
        return redemption.copy(status = RedemptionStatus.EXPIRED)
    }

    // 6 caracteres sin los que se confunden al dictarlos (0/O, 1/I/L)
    private fun newCode(): String = String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })

    // El stock diario se repone a la medianoche de Buenos Aires
    private fun startOfDay(now: Long): Long =
        Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate().atStartOfDay(ZONE).toInstant().toEpochMilli()

    companion object {
        const val CODE_TTL_MILLIS = 10 * 60 * 1000L
        const val CODE_LENGTH = 6
        private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        private val ZONE = ZoneId.of("America/Argentina/Buenos_Aires")
    }
}
