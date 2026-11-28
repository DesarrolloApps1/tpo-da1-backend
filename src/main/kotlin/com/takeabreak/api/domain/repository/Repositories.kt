package com.takeabreak.api.domain.repository

import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.CreateOutcome
import com.takeabreak.api.domain.model.FailedPinOutcome
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.model.Reward
import com.takeabreak.api.domain.model.User

interface CatalogRepository {
    // Sin since devuelve todo el catálogo
    suspend fun catalogSince(since: Long?): Catalog
    suspend fun reward(id: String): Reward?

    // Hash del PIN del comercio que entrega el premio
    suspend fun pinHashForReward(rewardId: String): String?
}

interface RedemptionRepository {
    suspend fun find(id: String): Redemption?
    // En una sola transacción con el usuario y el premio bloqueados: si el id ya existe lo devuelve;
    // si los canjes desde dayStart agotaron el stock o no alcanza el saldo no guarda nada;
    // si no, guarda el canje y su débito
    suspend fun createWithDebit(redemption: Redemption, dayStart: Long): CreateOutcome

    // Pasa a EXPIRED un canje ACTIVE vencido y devuelve sus puntos
    suspend fun expire(id: String, now: Long)

    // Un único UPDATE condicionado a ACTIVE y vigente: true solo para el pedido que lo pasó a USED
    suspend fun markUsed(id: String, now: Long): Boolean

    // Suma un intento fallido; el último pasa el canje a REJECTED y devuelve los puntos
    suspend fun registerFailedPin(id: String, now: Long, maxAttempts: Int): FailedPinOutcome
}

interface PointsRepository {
    // Por cada día (ISO) se queda con el mayor total. Devuelve el saldo, o null si el usuario no existe
    suspend fun creditDays(userId: String, credits: Map<String, Int>, now: Long): Int?
}

interface UserRepository {
    suspend fun findByEmail(email: String): User?
    suspend fun findByGoogleSub(sub: String): User?
    suspend fun create(user: User): User
}
