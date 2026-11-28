package com.takeabreak.api.data

import com.takeabreak.api.domain.model.MovementKind
import com.takeabreak.api.domain.model.RedemptionStatus
import org.jetbrains.exposed.v1.core.Table

object Businesses : Table("businesses") {
    val id = varchar("id", 36)
    val name = varchar("name", 120)
    val address = varchar("address", 200)
    val neighborhood = varchar("neighborhood", 80)
    val lat = double("lat")
    val lng = double("lng")
    val openingHours = varchar("opening_hours", 120)
    // Tipo de comercio (COFFEE, BOOKS...): la app elige el ícono y los filtros con esto
    val category = varchar("category", 20).default("OTHER")
    val pinHash = varchar("pin_hash", 60).nullable()
    override val primaryKey = PrimaryKey(id)
}

object Rewards : Table("rewards") {
    val id = varchar("id", 36)
    val businessId = reference("business_id", Businesses.id)
    val title = varchar("title", 120)
    val points = integer("points")
    val dailyStock = integer("daily_stock")
    val updatedAt = long("updated_at")
    val deleted = bool("deleted").default(false)
    override val primaryKey = PrimaryKey(id)
}

// Un usuario entra con Google (google_sub) o con email y contraseña (email + hash bcrypt)
object Users : Table("users") {
    val id = varchar("id", 36)
    val email = varchar("email", 254).nullable().uniqueIndex()
    val passwordHash = varchar("password_hash", 60).nullable()
    val googleSub = varchar("google_sub", 255).nullable().uniqueIndex()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)
}

object Redemptions : Table("redemptions") {
    val id = varchar("id", 36)
    val userId = reference("user_id", Users.id)
    val rewardId = reference("reward_id", Rewards.id)
    val points = integer("points")
    val code = varchar("code", 12).nullable()
    val status = enumerationByName<RedemptionStatus>("status", 16)
    val createdAt = long("created_at")
    val expiresAt = long("expires_at").nullable()
    val failedAttempts = integer("failed_attempts").default(0)
    override val primaryKey = PrimaryKey(id)

    // Para contar rápido los canjes del día de un premio
    init {
        index(false, rewardId, createdAt)
    }
}

// Libro de puntos: points va con signo. day solo en los créditos, redemption_id en débitos y devoluciones
object PointMovements : Table("point_movements") {
    val id = varchar("id", 36)
    val userId = reference("user_id", Users.id)
    val kind = enumerationByName<MovementKind>("kind", 16)
    val points = integer("points")
    val day = varchar("day", 10).nullable()
    val redemptionId = reference("redemption_id", Redemptions.id).nullable()
    val createdAt = long("created_at")
    override val primaryKey = PrimaryKey(id)

    // Un crédito por día y un débito y una devolución por canje, aunque falle la lógica de arriba
    init {
        uniqueIndex(userId, day)
        uniqueIndex(redemptionId, kind)
    }
}
