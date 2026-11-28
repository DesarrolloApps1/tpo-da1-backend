package com.takeabreak.api.service

import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.CreateOutcome
import com.takeabreak.api.domain.model.FailedPinOutcome
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.model.RedemptionStatus
import com.takeabreak.api.domain.repository.CatalogRepository
import com.takeabreak.api.domain.repository.PointsRepository
import com.takeabreak.api.domain.repository.RedemptionRepository
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Los días y el stock diario se cuentan con la hora de los comercios
private val ZONE = ZoneId.of("America/Argentina/Buenos_Aires")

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
    data object InsufficientBalance : RedemptionResult

    // Token válido de un usuario que ya no está en la base
    data object UserNotFound : RedemptionResult
}

// Resultado de confirmar un canje con el PIN del comercio
sealed interface UseResult {
    data class Used(val redemption: Redemption) : UseResult
    data class WrongPin(val attemptsLeft: Int) : UseResult
    data object Rejected : UseResult
    data object AlreadyUsed : UseResult
    data object Expired : UseResult
    data object NotFound : UseResult
}

// clock se reemplaza en los tests para probar el vencimiento sin esperar 10 minutos
class RedemptionService(
    private val redemptions: RedemptionRepository,
    private val catalog: CatalogRepository,
    private val pins: PasswordHasher,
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
        return when (val result = redemptions.createWithDebit(redemption, startOfDay(now))) {
            is CreateOutcome.Created -> RedemptionResult.Created(result.redemption)
            // Dos reintentos simultáneos: el segundo llega acá después de que el primero lo guardó
            is CreateOutcome.Existing -> existing(result.redemption, userId)
            CreateOutcome.OutOfStock -> RedemptionResult.OutOfStock
            CreateOutcome.InsufficientBalance -> RedemptionResult.InsufficientBalance
            CreateOutcome.UserNotFound -> RedemptionResult.UserNotFound
        }
    }

    // El comercio escribe su PIN en el teléfono del cliente. Quien gana el UPDATE condicional usa el código;
    // el que pierde la carrera vuelve a leer para contestar por qué ya no se puede
    suspend fun use(userId: String, id: String, pin: String): UseResult {
        val redemption = find(id, userId) ?: return UseResult.NotFound
        if (redemption.status != RedemptionStatus.ACTIVE) return notUsable(redemption)

        val hash = catalog.pinHashForReward(redemption.rewardId)
        val correct = hash != null && PIN_FORMAT.matches(pin) && pins.matches(pin, hash)
        val now = clock()
        if (correct) {
            return if (redemptions.markUsed(id, now)) UseResult.Used(redemption.copy(status = RedemptionStatus.USED))
            else afterLostRace(id, userId)
        }
        return when (val failed = redemptions.registerFailedPin(id, now, MAX_PIN_ATTEMPTS)) {
            is FailedPinOutcome.Counted -> UseResult.WrongPin(failed.attemptsLeft)
            FailedPinOutcome.Rejected -> UseResult.Rejected
            FailedPinOutcome.NotActive -> afterLostRace(id, userId)
        }
    }

    private suspend fun afterLostRace(id: String, userId: String): UseResult =
        find(id, userId)?.let(::notUsable) ?: UseResult.NotFound

    private fun notUsable(redemption: Redemption): UseResult = when (redemption.status) {
        RedemptionStatus.USED -> UseResult.AlreadyUsed
        RedemptionStatus.REJECTED -> UseResult.Rejected
        else -> UseResult.Expired
    }

    private suspend fun existing(redemption: Redemption, userId: String): RedemptionResult =
        if (redemption.userId != userId) RedemptionResult.IdTaken
        else RedemptionResult.AlreadyExists(expireIfDue(redemption))

    // El vencimiento se resuelve al consultar, sin un proceso aparte
    private suspend fun expireIfDue(redemption: Redemption): Redemption {
        val expiresAt = redemption.expiresAt ?: return redemption
        val now = clock()
        if (redemption.status != RedemptionStatus.ACTIVE || now < expiresAt) return redemption
        redemptions.expire(redemption.id, now)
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
        const val MAX_PIN_ATTEMPTS = 5
        private val PIN_FORMAT = Regex("\\d{4}")
        private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    }
}

data class DailyPoints(val day: String, val points: Int)

sealed interface DailyPointsResult {
    data class Balance(val balance: Int) : DailyPointsResult
    data object InvalidPoints : DailyPointsResult
    data object InvalidDay : DailyPointsResult
    data object UserNotFound : DailyPointsResult
}

class PointsService(
    private val points: PointsRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    // Si un día no es válido se rechaza todo el envío. Una lista vacía sirve para consultar el saldo
    suspend fun report(userId: String, days: List<DailyPoints>): DailyPointsResult {
        val now = clock()
        val today = Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate()
        if (days.any { it.points !in 0..MAX_DAILY_POINTS }) return DailyPointsResult.InvalidPoints
        if (!days.all { isReportable(it.day, today) }) return DailyPointsResult.InvalidDay

        val credits = days.groupBy { it.day }.mapValues { (_, sameDay) -> sameDay.maxOf { it.points } }
        val balance = points.creditDays(userId, credits, now) ?: return DailyPointsResult.UserNotFound
        return DailyPointsResult.Balance(balance)
    }

    private fun isReportable(day: String, today: LocalDate): Boolean {
        val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return false
        return !date.isAfter(today) && !date.isBefore(today.minusDays(MAX_DAY_AGE))
    }

    companion object {
        const val MAX_DAILY_POINTS = 240
        const val MAX_DAY_AGE = 10L
    }
}
