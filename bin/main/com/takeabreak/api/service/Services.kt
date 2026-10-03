package com.takeabreak.api.service

import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.repository.CatalogRepository
import com.takeabreak.api.domain.repository.RedemptionRepository

class CatalogService(private val catalog: CatalogRepository) {
    suspend fun catalogSince(since: Long?): Catalog = catalog.catalogSince(since)
}

// Resultado de crear un canje, para que la ruta elija el código HTTP
sealed interface RedemptionResult {
    data class Created(val redemption: Redemption) : RedemptionResult
    data class AlreadyExists(val redemption: Redemption) : RedemptionResult
    data object OutOfStock : RedemptionResult
    data object RewardNotFound : RedemptionResult
}

class RedemptionService(
    private val redemptions: RedemptionRepository,
    private val catalog: CatalogRepository,
) {
    suspend fun find(id: String): Redemption? = redemptions.find(id)

    suspend fun create(id: String, rewardId: String, points: Int): RedemptionResult =
        TODO("si el id ya existe devolverlo; validar premio y stock del día; generar código que vence a los 10 min")
}

class AuthService(private val tokens: TokenIssuer) {
    suspend fun signInWithGoogle(idToken: String): String =
        TODO("verificar el idToken con Google y emitir el token de sesión con tokens.issue(userId)")
}
