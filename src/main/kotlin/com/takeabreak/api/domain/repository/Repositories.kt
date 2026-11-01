package com.takeabreak.api.domain.repository

import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.model.Reward
import com.takeabreak.api.domain.model.StockResult
import com.takeabreak.api.domain.model.User

interface CatalogRepository {
    // Sin since devuelve todo el catálogo
    suspend fun catalogSince(since: Long?): Catalog
    suspend fun reward(id: String): Reward?
}

interface RedemptionRepository {
    suspend fun find(id: String): Redemption?
    suspend fun create(redemption: Redemption): Redemption

    // En una sola transacción con el premio bloqueado: si el id ya existe lo devuelve, si los canjes
    // desde dayStart ya agotaron el stock diario no guarda nada, y si no, guarda el canje
    suspend fun createIfInStock(redemption: Redemption, dayStart: Long): StockResult

    // Pasa a EXPIRED los canjes ACTIVE vencidos
    suspend fun markExpired(ids: List<String>)
}

interface UserRepository {
    suspend fun findByEmail(email: String): User?
    suspend fun findByGoogleSub(sub: String): User?
    suspend fun create(user: User): User
}
