package com.takeabreak.api

import com.takeabreak.api.data.Businesses
import com.takeabreak.api.data.Rewards
import com.takeabreak.api.data.Seed
import com.takeabreak.api.service.PasswordHasher
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class SeedTest {

    private val hasher = PasswordHasher(cost = 4)

    @Test
    fun `volver a correr el seed no duplica ni toca updated_at si no hubo cambios`() = authTestApp {
        startApplication()
        val before = transaction { Rewards.selectAll().associate { it[Rewards.id] to it[Rewards.updatedAt] } }

        transaction { Seed.sync(hasher, now = Long.MAX_VALUE) }

        val after = transaction { Rewards.selectAll().associate { it[Rewards.id] to it[Rewards.updatedAt] } }
        assertEquals(before, after)
    }

    @Test
    fun `el seed vuelve a publicar un premio dado de baja que sigue en la lista`() = authTestApp {
        startApplication()
        transaction { Rewards.update({ Rewards.id eq "b1-r1" }) { it[deleted] = true } }

        transaction { Seed.sync(hasher, now = 42) }

        val row = transaction { Rewards.selectAll().where { Rewards.id eq "b1-r1" }.single() }
        assertFalse(row[Rewards.deleted])
        assertEquals(42, row[Rewards.updatedAt])
    }

    @Test
    fun `volver a correr el seed no cambia el hash del PIN y completa el que falta`() = authTestApp {
        startApplication()
        val before = transaction { Businesses.selectAll().where { Businesses.id eq "b1" }.single()[Businesses.pinHash] }
        transaction { Businesses.update({ Businesses.id eq "b2" }) { it[pinHash] = null } }

        transaction { Seed.sync(hasher) }

        val rows = transaction { Businesses.selectAll().associate { it[Businesses.id] to it[Businesses.pinHash] } }
        assertEquals(before, rows["b1"])
        assertNotNull(rows["b2"])
    }

    @Test
    fun `cambiar la categoria de un comercio vuelve a publicar sus premios`() = authTestApp {
        startApplication()
        assertEquals("COFFEE", transaction { Businesses.selectAll().where { Businesses.id eq "b1" }.single()[Businesses.category] })
        transaction { Businesses.update({ Businesses.id eq "b1" }) { it[category] = "OTHER" } }

        transaction { Seed.sync(hasher, now = 99) }

        val business = transaction { Businesses.selectAll().where { Businesses.id eq "b1" }.single() }
        val rewards = transaction { Rewards.selectAll().associate { it[Rewards.id] to it[Rewards.updatedAt] } }
        assertEquals("COFFEE", business[Businesses.category])
        assertEquals(99, rewards["b1-r1"])
        assertNotEquals(99, rewards["b2-r1"])
    }
}
