package com.takeabreak.api.data

import com.takeabreak.api.domain.model.Business
import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.model.RedemptionStatus
import com.takeabreak.api.domain.model.Reward
import com.takeabreak.api.domain.model.StockResult
import com.takeabreak.api.domain.model.User
import com.takeabreak.api.domain.repository.CatalogRepository
import com.takeabreak.api.domain.repository.RedemptionRepository
import com.takeabreak.api.domain.repository.UserRepository
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

class ExposedCatalogRepository : CatalogRepository {

    // Premios que cambiaron y los comercios a los que pertenecen. El catálogo completo no lleva
    // los dados de baja; el incremental sí, para que la app los borre
    override suspend fun catalogSince(since: Long?): Catalog = dbQuery {
        val query = Rewards.selectAll()
        if (since != null) query.where { Rewards.updatedAt greater since }
        else query.where { Rewards.deleted eq false }
        val rewards = query.map { it.toReward() }
        val businessIds = rewards.map { it.businessId }.distinct()
        val businesses = Businesses.selectAll().where { Businesses.id inList businessIds }.map { it.toBusiness() }
        Catalog(businesses, rewards)
    }

    override suspend fun reward(id: String): Reward? = dbQuery {
        Rewards.selectAll().where { Rewards.id eq id }.singleOrNull()?.toReward()
    }
}

class ExposedRedemptionRepository : RedemptionRepository {

    override suspend fun find(id: String): Redemption? = dbQuery {
        Redemptions.selectAll().where { Redemptions.id eq id }.singleOrNull()?.toRedemption()
    }

    override suspend fun create(redemption: Redemption): Redemption = dbQuery {
        Redemptions.insert {
            it[id] = redemption.id
            it[userId] = redemption.userId
            it[rewardId] = redemption.rewardId
            it[points] = redemption.points
            it[code] = redemption.code
            it[status] = redemption.status
            it[createdAt] = redemption.createdAt
            it[expiresAt] = redemption.expiresAt
        }
        redemption
    }

    override suspend fun createIfInStock(redemption: Redemption, dayStart: Long): StockResult = dbQuery {
        // FOR UPDATE: el segundo canje simultáneo del mismo premio espera a que termine el primero
        val reward = Rewards.selectAll().where { Rewards.id eq redemption.rewardId }.forUpdate().single()
        val existing = Redemptions.selectAll().where { Redemptions.id eq redemption.id }.singleOrNull()
        when {
            existing != null -> StockResult.Existing(existing.toRedemption())
            usedToday(redemption.rewardId, dayStart) >= reward[Rewards.dailyStock] -> StockResult.OutOfStock
            else -> {
                Redemptions.insert {
                    it[id] = redemption.id
                    it[userId] = redemption.userId
                    it[rewardId] = redemption.rewardId
                    it[points] = redemption.points
                    it[code] = redemption.code
                    it[status] = redemption.status
                    it[createdAt] = redemption.createdAt
                    it[expiresAt] = redemption.expiresAt
                }
                StockResult.Created(redemption)
            }
        }
    }

    override suspend fun markExpired(ids: List<String>) {
        if (ids.isEmpty()) return
        dbQuery {
            Redemptions.update({ (Redemptions.id inList ids) and (Redemptions.status eq RedemptionStatus.ACTIVE) }) {
                it[status] = RedemptionStatus.EXPIRED
            }
        }
    }

    // El stock se repone cada día: cuenta los canjes del día que no fueron rechazados
    private fun usedToday(rewardId: String, dayStart: Long): Long = Redemptions.selectAll().where {
        (Redemptions.rewardId eq rewardId) and
            (Redemptions.createdAt greaterEq dayStart) and
            (Redemptions.status neq RedemptionStatus.REJECTED)
    }.count()
}

class ExposedUserRepository : UserRepository {

    override suspend fun findByEmail(email: String): User? = dbQuery {
        Users.selectAll().where { Users.email eq email }.singleOrNull()?.toUser()
    }

    override suspend fun findByGoogleSub(sub: String): User? = dbQuery {
        Users.selectAll().where { Users.googleSub eq sub }.singleOrNull()?.toUser()
    }

    override suspend fun create(user: User): User = dbQuery {
        Users.insert {
            it[id] = user.id
            it[email] = user.email
            it[passwordHash] = user.passwordHash
            it[googleSub] = user.googleSub
            it[createdAt] = user.createdAt
        }
        user
    }
}

private fun ResultRow.toBusiness() = Business(
    id = this[Businesses.id],
    name = this[Businesses.name],
    address = this[Businesses.address],
    neighborhood = this[Businesses.neighborhood],
    lat = this[Businesses.lat],
    lng = this[Businesses.lng],
    openingHours = this[Businesses.openingHours],
)

private fun ResultRow.toReward() = Reward(
    id = this[Rewards.id],
    businessId = this[Rewards.businessId],
    title = this[Rewards.title],
    points = this[Rewards.points],
    dailyStock = this[Rewards.dailyStock],
    updatedAt = this[Rewards.updatedAt],
    deleted = this[Rewards.deleted],
)

private fun ResultRow.toRedemption() = Redemption(
    id = this[Redemptions.id],
    userId = this[Redemptions.userId],
    rewardId = this[Redemptions.rewardId],
    points = this[Redemptions.points],
    code = this[Redemptions.code],
    status = this[Redemptions.status],
    createdAt = this[Redemptions.createdAt],
    expiresAt = this[Redemptions.expiresAt],
)

private fun ResultRow.toUser() = User(
    id = this[Users.id],
    email = this[Users.email],
    passwordHash = this[Users.passwordHash],
    googleSub = this[Users.googleSub],
    createdAt = this[Users.createdAt],
)
