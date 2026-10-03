package com.takeabreak.api.domain.model

data class Business(
    val id: String,
    val name: String,
    val address: String,
    val neighborhood: String,
    val lat: Double,
    val lng: Double,
    val openingHours: String,
)

data class Reward(
    val id: String,
    val businessId: String,
    val title: String,
    val points: Int,
    val dailyStock: Int,
    val updatedAt: Long,
)

// Lo que cambió en el catálogo desde una fecha
data class Catalog(val businesses: List<Business>, val rewards: List<Reward>)

// El id lo genera el teléfono, así un reintento no duplica el canje
data class Redemption(
    val id: String,
    val rewardId: String,
    val points: Int,
    val code: String?,
    val status: RedemptionStatus,
    val createdAt: Long,
    val expiresAt: Long?,
)

enum class RedemptionStatus { ACTIVE, USED, EXPIRED, REJECTED }
