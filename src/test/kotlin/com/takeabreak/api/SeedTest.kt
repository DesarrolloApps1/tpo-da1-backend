package com.takeabreak.api

import com.takeabreak.api.data.Rewards
import com.takeabreak.api.data.Seed
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SeedTest {

    @Test
    fun `volver a correr el seed no duplica ni toca updated_at si no hubo cambios`() = authTestApp {
        startApplication()
        val before = transaction { Rewards.selectAll().associate { it[Rewards.id] to it[Rewards.updatedAt] } }

        transaction { Seed.sync(now = Long.MAX_VALUE) }

        val after = transaction { Rewards.selectAll().associate { it[Rewards.id] to it[Rewards.updatedAt] } }
        assertEquals(before, after)
    }

    @Test
    fun `el seed vuelve a publicar un premio dado de baja que sigue en la lista`() = authTestApp {
        startApplication()
        transaction { Rewards.update({ Rewards.id eq "b1-r1" }) { it[deleted] = true } }

        transaction { Seed.sync(now = 42) }

        val row = transaction { Rewards.selectAll().where { Rewards.id eq "b1-r1" }.single() }
        assertFalse(row[Rewards.deleted])
        assertEquals(42, row[Rewards.updatedAt])
    }
}
