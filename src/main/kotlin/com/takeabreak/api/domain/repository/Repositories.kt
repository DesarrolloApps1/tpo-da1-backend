package com.takeabreak.api.domain.repository

import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.model.Reward

interface CatalogRepository {
    // Sin since devuelve todo el catálogo
    suspend fun catalogSince(since: Long?): Catalog
    suspend fun reward(id: String): Reward?
}

interface RedemptionRepository {
    suspend fun find(id: String): Redemption?
    suspend fun create(redemption: Redemption): Redemption
}
