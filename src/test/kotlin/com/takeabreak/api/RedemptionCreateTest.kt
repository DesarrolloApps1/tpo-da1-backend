package com.takeabreak.api

import com.takeabreak.api.data.Redemptions
import com.takeabreak.api.data.Rewards
import com.takeabreak.api.dto.CatalogDto
import com.takeabreak.api.dto.RedemptionDto
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RedemptionCreateTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `un canje nuevo devuelve 201 con un codigo de 6 caracteres que vence a los 10 minutos`() = authTestApp {
        val response = client.redeem(googleToken(), "c-1", "b1-r1")

        assertEquals(HttpStatusCode.Created, response.status)
        val dto = response.redemption()
        assertEquals("ACTIVE", dto.status)
        assertTrue(dto.code!!.matches(Regex("[A-Z0-9]{6}")))
        assertEquals(dto.createdAt + 10 * 60 * 1000, dto.expiresAt)
    }

    @Test
    fun `reintentar el mismo canje devuelve 200 con el mismo canje y descuenta stock una sola vez`() = authTestApp {
        val token = googleToken()
        setStock("b1-r1", 2)

        val first = client.redeem(token, "c-1", "b1-r1").redemption()
        val retry = client.redeem(token, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.OK, retry.status)
        assertEquals(first, retry.redemption())
        assertEquals(1, countRedemptions("b1-r1"))
        // Si el reintento hubiera descontado stock, este ya sería 409
        assertEquals(HttpStatusCode.Created, client.redeem(token, "c-2", "b1-r1").status)
        assertEquals(HttpStatusCode.Conflict, client.redeem(token, "c-3", "b1-r1").status)
    }

    @Test
    fun `dos canjes simultaneos del ultimo stock dan uno 201 y otro 409`() = authTestApp {
        val token = googleToken()
        setStock("b1-r1", 1)

        val statuses = coroutineScope {
            listOf("c-1", "c-2").map { id -> async { client.redeem(token, id, "b1-r1").status } }.awaitAll()
        }

        assertEquals(setOf(HttpStatusCode.Created, HttpStatusCode.Conflict), statuses.toSet())
        assertEquals(1, countRedemptions("b1-r1"))
    }

    @Test
    fun `sin stock devuelve 409 en JSON`() = authTestApp {
        val token = googleToken()
        setStock("b1-r1", 0)

        val response = client.redeem(token, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.Conflict, response.status)
        assertTrue("out_of_stock" in response.bodyAsText())
    }

    @Test
    fun `el stock diario se repone al dia siguiente`() {
        val clock = TestClock()
        authTestApp(clock) {
            val token = googleToken()
            setStock("b1-r1", 1)
            client.redeem(token, "c-1", "b1-r1")
            assertEquals(HttpStatusCode.Conflict, client.redeem(token, "c-2", "b1-r1").status)

            clock.advance(24 * 60 * 60 * 1000L)

            assertEquals(HttpStatusCode.Created, client.redeem(token, "c-3", "b1-r1").status)
        }
    }

    @Test
    fun `un codigo consultado despues de 10 minutos figura como EXPIRED`() {
        val clock = TestClock()
        authTestApp(clock) {
            val token = googleToken()
            client.redeem(token, "c-1", "b1-r1")

            clock.advance(9 * 60 * 1000L)
            assertEquals("ACTIVE", client.getRedemption(token, "c-1").redemption().status)

            clock.advance(60 * 1000L + 1)
            assertEquals("EXPIRED", client.getRedemption(token, "c-1").redemption().status)
            // Un reintento tardío también lo ve vencido
            assertEquals("EXPIRED", client.redeem(token, "c-1", "b1-r1").redemption().status)
        }
    }

    @Test
    fun `los puntos salen del premio aunque la app mande otros`() = authTestApp {
        val dto = client.redeem(googleToken(), "c-1", "b1-r1", points = 1).redemption()

        assertEquals(60, dto.points)
    }

    @Test
    fun `premio inexistente o dado de baja devuelve 404`() = authTestApp {
        val token = googleToken()
        transaction { Rewards.update({ Rewards.id eq "b1-r1" }) { it[deleted] = true } }

        assertEquals(HttpStatusCode.NotFound, client.redeem(token, "c-1", "no-existe").status)
        assertEquals(HttpStatusCode.NotFound, client.redeem(token, "c-2", "b1-r1").status)
    }

    @Test
    fun `el canje de otro usuario no se ve ni se puede pisar`() = authTestApp {
        val owner = googleToken()
        val other = client.postJson("/auth/email", emailBody("otro@test.com", "12345678", true)).sessionToken()
        client.redeem(owner, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.NotFound, client.getRedemption(other, "c-1").status)
        assertEquals(HttpStatusCode.Conflict, client.redeem(other, "c-1", "b1-r1").status)
    }

    @Test
    fun `GET rewards sin since devuelve el catalogo semilla sin los dados de baja`() = authTestApp {
        startApplication()
        transaction { Rewards.update({ Rewards.id eq "b1-r1" }) { it[deleted] = true } }

        val catalog = client.catalog("/rewards")

        assertEquals(6, catalog.businesses.size)
        assertTrue(catalog.rewards.none { it.id == "b1-r1" })
        assertTrue(catalog.rewards.all { reward -> catalog.businesses.any { it.id == reward.businessId } })
    }

    @Test
    fun `GET rewards con since devuelve solo lo que cambio despues, incluidas las bajas`() = authTestApp {
        startApplication()
        val later = System.currentTimeMillis() + 60_000
        transaction {
            Rewards.update({ Rewards.id eq "b1-r1" }) { it[title] = "Café doble"; it[updatedAt] = later }
            Rewards.update({ Rewards.id eq "b2-r1" }) { it[deleted] = true; it[updatedAt] = later }
        }

        val catalog = client.catalog("/rewards?since=${later - 1}")

        assertEquals(setOf("b1-r1", "b2-r1"), catalog.rewards.map { it.id }.toSet())
        assertTrue(catalog.rewards.single { it.id == "b2-r1" }.deleted)
        assertEquals(setOf("b1", "b2"), catalog.businesses.map { it.id }.toSet())
        assertTrue(client.catalog("/rewards?since=$later").rewards.isEmpty())
    }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.googleToken(): String =
        client.postJson("/auth/google", """{"idToken":"$VALID_GOOGLE_TOKEN"}""").sessionToken()

    private suspend fun HttpClient.redeem(token: String, id: String, rewardId: String, points: Int = 60) =
        post("/redemptions") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"id":"$id","rewardId":"$rewardId","points":$points}""")
        }

    private suspend fun HttpClient.getRedemption(token: String, id: String) = get("/redemptions/$id") { bearerAuth(token) }

    private suspend fun HttpClient.catalog(path: String): CatalogDto = json.decodeFromString(get(path).bodyAsText())

    private suspend fun HttpResponse.redemption(): RedemptionDto = json.decodeFromString(bodyAsText())

    private fun setStock(rewardId: String, stock: Int) = transaction {
        Rewards.update({ Rewards.id eq rewardId }) { it[dailyStock] = stock }
    }

    private fun countRedemptions(rewardId: String): Long = transaction {
        Redemptions.selectAll().where { Redemptions.rewardId eq rewardId }.count()
    }
}
