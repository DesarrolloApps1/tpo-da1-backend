package com.takeabreak.api.data

import com.takeabreak.api.domain.model.Business
import com.takeabreak.api.domain.model.Catalog
import com.takeabreak.api.domain.model.CreateOutcome
import com.takeabreak.api.domain.model.FailedPinOutcome
import com.takeabreak.api.domain.model.MovementKind
import com.takeabreak.api.domain.model.Redemption
import com.takeabreak.api.domain.model.RedemptionStatus
import com.takeabreak.api.domain.model.Reward
import com.takeabreak.api.domain.model.User
import com.takeabreak.api.domain.repository.CatalogRepository
import com.takeabreak.api.domain.repository.PointsRepository
import com.takeabreak.api.domain.repository.RedemptionRepository
import com.takeabreak.api.domain.repository.UserRepository
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.innerJoin
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.core.sum
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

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

    override suspend fun pinHashForReward(rewardId: String): String? = dbQuery {
        (Rewards innerJoin Businesses).select(Businesses.pinHash).where { Rewards.id eq rewardId }
            .singleOrNull()?.get(Businesses.pinHash)
    }
}

class ExposedRedemptionRepository : RedemptionRepository {

    override suspend fun find(id: String): Redemption? = dbQuery {
        Redemptions.selectAll().where { Redemptions.id eq id }.singleOrNull()?.toRedemption()
    }

    override suspend fun createWithDebit(redemption: Redemption, dayStart: Long): CreateOutcome = dbQuery {
        // FOR UPDATE: el usuario para no gastar dos veces el mismo saldo y el premio para no vender de más.
        // Siempre en este orden, así dos canjes simultáneos no se traban entre sí
        if (!lockUser(redemption.userId)) return@dbQuery CreateOutcome.UserNotFound
        settleExpired(redemption.userId, redemption.createdAt)
        val reward = Rewards.selectAll().where { Rewards.id eq redemption.rewardId }.forUpdate().single()
        val existing = Redemptions.selectAll().where { Redemptions.id eq redemption.id }.singleOrNull()
        when {
            existing != null -> CreateOutcome.Existing(existing.toRedemption())
            usedToday(redemption.rewardId, dayStart) >= reward[Rewards.dailyStock] -> CreateOutcome.OutOfStock
            balanceOf(redemption.userId) < redemption.points -> CreateOutcome.InsufficientBalance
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
                insertMovement(
                    userId = redemption.userId,
                    kind = MovementKind.DEBIT,
                    points = -redemption.points,
                    at = redemption.createdAt,
                    redemptionId = redemption.id,
                )
                CreateOutcome.Created(redemption)
            }
        }
    }

    override suspend fun expire(id: String, now: Long) = dbQuery { expireAndRefund(id, now) }

    override suspend fun markUsed(id: String, now: Long): Boolean = dbQuery {
        Redemptions.update({ isUsable(id, now) }) { it[status] = RedemptionStatus.USED } == 1
    }

    override suspend fun registerFailedPin(id: String, now: Long, maxAttempts: Int): FailedPinOutcome = dbQuery {
        // El UPDATE bloquea la fila: los intentos simultáneos se cuentan de a uno y solo uno llega al último
        val counted = Redemptions.update({ isUsable(id, now) }) { it[failedAttempts] = failedAttempts + 1 }
        if (counted == 0) return@dbQuery FailedPinOutcome.NotActive
        val row = Redemptions.selectAll().where { Redemptions.id eq id }.single()
        val attemptsLeft = maxAttempts - row[Redemptions.failedAttempts]
        if (attemptsLeft > 0) return@dbQuery FailedPinOutcome.Counted(attemptsLeft)
        Redemptions.update({ Redemptions.id eq id }) { it[status] = RedemptionStatus.REJECTED }
        insertMovement(
            userId = row[Redemptions.userId],
            kind = MovementKind.REFUND,
            points = row[Redemptions.points],
            at = now,
            redemptionId = id,
        )
        FailedPinOutcome.Rejected
    }

    private fun isUsable(id: String, now: Long) =
        (Redemptions.id eq id) and (Redemptions.status eq RedemptionStatus.ACTIVE) and (Redemptions.expiresAt greater now)

    // El stock se repone cada día. Los rechazados también cuentan: si devolvieran el stock,
    // se podrían probar PINs sin límite creando canjes nuevos
    private fun usedToday(rewardId: String, dayStart: Long): Long = Redemptions.selectAll().where {
        (Redemptions.rewardId eq rewardId) and (Redemptions.createdAt greaterEq dayStart)
    }.count()
}

class ExposedPointsRepository : PointsRepository {

    override suspend fun creditDays(userId: String, credits: Map<String, Int>, now: Long): Int? = dbQuery {
        if (!lockUser(userId)) return@dbQuery null
        settleExpired(userId, now)
        credits.forEach { (day, points) ->
            val existing = PointMovements.selectAll()
                .where { (PointMovements.userId eq userId) and (PointMovements.day eq day) }
                .singleOrNull()
            when {
                existing == null -> insertMovement(userId, MovementKind.CREDIT, points, now, day = day)
                points > existing[PointMovements.points] ->
                    PointMovements.update({ PointMovements.id eq existing[PointMovements.id] }) { it[PointMovements.points] = points }
            }
        }
        balanceOf(userId)
    }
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

// Deben correr dentro de una transacción
private fun lockUser(userId: String): Boolean =
    Users.selectAll().where { Users.id eq userId }.forUpdate().singleOrNull() != null

// El vencimiento no tiene un proceso aparte: antes de mirar el saldo se devuelven los canjes vencidos,
// así los puntos vuelven aunque nadie consulte ese canje
private fun settleExpired(userId: String, now: Long) {
    Redemptions.select(Redemptions.id)
        .where { (Redemptions.userId eq userId) and (Redemptions.status eq RedemptionStatus.ACTIVE) and (Redemptions.expiresAt lessEq now) }
        .map { it[Redemptions.id] }
        .forEach { expireAndRefund(it, now) }
}

// El UPDATE condicional hace que solo uno lo pase a EXPIRED, así los puntos vuelven una sola vez
private fun expireAndRefund(id: String, now: Long) {
    val expired = Redemptions.update({
        (Redemptions.id eq id) and (Redemptions.status eq RedemptionStatus.ACTIVE) and (Redemptions.expiresAt lessEq now)
    }) { it[status] = RedemptionStatus.EXPIRED }
    if (expired == 0) return
    val row = Redemptions.selectAll().where { Redemptions.id eq id }.single()
    insertMovement(
        userId = row[Redemptions.userId],
        kind = MovementKind.REFUND,
        points = row[Redemptions.points],
        at = now,
        redemptionId = id,
    )
}

private fun balanceOf(userId: String): Int {
    val total = PointMovements.points.sum()
    return PointMovements.select(total).where { PointMovements.userId eq userId }.single()[total] ?: 0
}

private fun insertMovement(
    userId: String,
    kind: MovementKind,
    points: Int,
    at: Long,
    day: String? = null,
    redemptionId: String? = null,
) {
    PointMovements.insert {
        it[id] = UUID.randomUUID().toString()
        it[PointMovements.userId] = userId
        it[PointMovements.kind] = kind
        it[PointMovements.points] = points
        it[PointMovements.day] = day
        it[PointMovements.redemptionId] = redemptionId
        it[createdAt] = at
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
    category = this[Businesses.category],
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
