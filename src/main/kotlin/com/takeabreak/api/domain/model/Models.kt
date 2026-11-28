package com.takeabreak.api.domain.model

data class Business(
    val id: String,
    val name: String,
    val address: String,
    val neighborhood: String,
    val lat: Double,
    val lng: Double,
    val openingHours: String,
    val category: String = "OTHER",
)

data class Reward(
    val id: String,
    val businessId: String,
    val title: String,
    val points: Int,
    val dailyStock: Int,
    val updatedAt: Long,
    // Dado de baja: viaja en el catálogo incremental para que la app lo borre
    val deleted: Boolean = false,
)

// Lo que cambió en el catálogo desde una fecha
data class Catalog(val businesses: List<Business>, val rewards: List<Reward>)

// El id lo genera el teléfono, así un reintento no duplica el canje
data class Redemption(
    val id: String,
    val userId: String,
    val rewardId: String,
    val points: Int,
    val code: String?,
    val status: RedemptionStatus,
    val createdAt: Long,
    val expiresAt: Long?,
)

// Nunca se guarda la contraseña, solo su hash
data class User(
    val id: String,
    val email: String?,
    val passwordHash: String?,
    val googleSub: String?,
    val createdAt: Long,
)

enum class RedemptionStatus { ACTIVE, USED, EXPIRED, REJECTED }

// El saldo es la suma de los movimientos: créditos (total de un día), débitos (canjes) y devoluciones
enum class MovementKind { CREDIT, DEBIT, REFUND }

// Resultado de guardar un canje con el usuario y el premio bloqueados
sealed interface CreateOutcome {
    data class Created(val redemption: Redemption) : CreateOutcome
    data class Existing(val redemption: Redemption) : CreateOutcome
    data object OutOfStock : CreateOutcome
    data object InsufficientBalance : CreateOutcome
    data object UserNotFound : CreateOutcome
}

// Resultado de contar un PIN incorrecto
sealed interface FailedPinOutcome {
    data class Counted(val attemptsLeft: Int) : FailedPinOutcome
    data object Rejected : FailedPinOutcome
    data object NotActive : FailedPinOutcome
}
