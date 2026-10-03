package com.takeabreak.api.data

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
    override val primaryKey = PrimaryKey(id)
}

object Rewards : Table("rewards") {
    val id = varchar("id", 36)
    val businessId = reference("business_id", Businesses.id)
    val title = varchar("title", 120)
    val points = integer("points")
    val dailyStock = integer("daily_stock")
    val updatedAt = long("updated_at")
    override val primaryKey = PrimaryKey(id)
}

object Redemptions : Table("redemptions") {
    val id = varchar("id", 36)
    val rewardId = reference("reward_id", Rewards.id)
    val points = integer("points")
    val code = varchar("code", 12).nullable()
    val status = enumerationByName<RedemptionStatus>("status", 16)
    val createdAt = long("created_at")
    val expiresAt = long("expires_at").nullable()
    override val primaryKey = PrimaryKey(id)
}
