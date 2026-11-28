package com.takeabreak.api.dto

import com.takeabreak.api.domain.model.Business
import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.model.Reward
import kotlinx.serialization.Serializable

// Mismos nombres de campo que los DTO de la app. Las fechas viajan en epoch millis

@Serializable
data class GoogleAuthRequest(val idToken: String)

// register = true crea la cuenta; false ingresa con una existente
@Serializable
data class EmailAuthRequest(val email: String, val password: String, val register: Boolean)

@Serializable
data class SessionDto(val token: String)

@Serializable
data class CatalogDto(val businesses: List<BusinessDto>, val rewards: List<RewardDto>)

@Serializable
data class BusinessDto(
    val id: String,
    val name: String,
    val address: String,
    val neighborhood: String,
    val lat: Double,
    val lng: Double,
    val openingHours: String,
    val category: String = "OTHER",
)

@Serializable
data class RewardDto(
    val id: String,
    val businessId: String,
    val title: String,
    val points: Int,
    val dailyStock: Int,
    val updatedAt: Long,
    // true si se dio de baja: la app lo borra de su catálogo
    val deleted: Boolean = false,
)

@Serializable
data class RedemptionRequest(val id: String, val rewardId: String, val points: Int)

@Serializable
data class RedemptionDto(
    val id: String,
    val rewardId: String,
    val points: Int,
    val code: String?,
    val status: String,
    val createdAt: Long,
    val expiresAt: Long?,
)

// Total de puntos de un día (yyyy-MM-dd). El servidor nunca recibe pausas ni horarios
@Serializable
data class DailyPointsDto(val day: String, val points: Int)

// Saldo que se puede gastar
@Serializable
data class BalanceDto(val balance: Int)

@Serializable
data class UseRedemptionRequest(val pin: String)

@Serializable
data class ErrorDto(val error: String)

@Serializable
data class WrongPinDto(val error: String, val attemptsLeft: Int)

fun Catalog.toDto() = CatalogDto(businesses.map { it.toDto() }, rewards.map { it.toDto() })

fun Business.toDto() = BusinessDto(id, name, address, neighborhood, lat, lng, openingHours, category)

fun Reward.toDto() = RewardDto(id, businessId, title, points, dailyStock, updatedAt, deleted)

fun Redemption.toDto() = RedemptionDto(id, rewardId, points, code, status.name, createdAt, expiresAt)
