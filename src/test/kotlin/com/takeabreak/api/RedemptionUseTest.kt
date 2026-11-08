package com.takeabreak.api

import com.takeabreak.api.data.Businesses
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RedemptionUseTest {

    private val pinB1 = "4821"
    private val pinB2 = "7306"
    private val wrongPin = "0000"

    @Test
    fun `con el PIN correcto el canje queda USED`() = authTestApp {
        val token = signIn()
        client.redeem(token, "c-1", "b1-r1")

        val response = client.use(token, "c-1", pinB1)

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("USED", response.redemption().status)
        assertEquals("USED", client.getRedemption(token, "c-1").redemption().status)
    }

    @Test
    fun `usarlo de nuevo responde error y no cambia nada`() = authTestApp {
        val token = signIn()
        client.redeem(token, "c-1", "b1-r1")
        client.use(token, "c-1", pinB1)
        val balance = client.balance(token)

        val again = client.use(token, "c-1", pinB1)

        assertEquals(HttpStatusCode.Conflict, again.status)
        assertTrue("already_used" in again.bodyAsText())
        assertEquals("USED", client.getRedemption(token, "c-1").redemption().status)
        assertEquals(balance, client.balance(token))
    }

    @Test
    fun `dos usos simultaneos con el PIN correcto dejan pasar solo uno`() = authTestApp {
        val token = signIn()
        client.redeem(token, "c-1", "b1-r1")

        val statuses = coroutineScope { List(2) { async { client.use(token, "c-1", pinB1).status } }.awaitAll() }

        assertEquals(listOf(HttpStatusCode.OK, HttpStatusCode.Conflict), statuses.sortedBy { it.value })
    }

    @Test
    fun `un PIN incorrecto responde 403 con los intentos que quedan`() = authTestApp {
        val token = signIn()
        client.redeem(token, "c-1", "b1-r1")

        val response = client.use(token, "c-1", wrongPin)

        assertEquals(HttpStatusCode.Forbidden, response.status)
        assertEquals("""{"error":"wrong_pin","attemptsLeft":4}""", response.bodyAsText())
        assertEquals("ACTIVE", client.getRedemption(token, "c-1").redemption().status)
    }

    @Test
    fun `el PIN de otro comercio no sirve`() = authTestApp {
        val token = signIn()
        client.redeem(token, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.Forbidden, client.use(token, "c-1", pinB2).status)
    }

    @Test
    fun `un PIN mal formado cuenta como intento fallido`() = authTestApp {
        val token = signIn()
        client.redeem(token, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.Forbidden, client.use(token, "c-1", "x".repeat(100)).status)
    }

    @Test
    fun `con 4 PIN incorrectos todavia se puede usar`() = authTestApp {
        val token = signIn()
        client.redeem(token, "c-1", "b1-r1")
        repeat(4) { client.use(token, "c-1", wrongPin) }

        assertEquals(HttpStatusCode.OK, client.use(token, "c-1", pinB1).status)
    }

    @Test
    fun `con 5 PIN incorrectos el canje queda REJECTED y los puntos vuelven al saldo`() = authTestApp {
        val token = signIn(points = 100)
        client.redeem(token, "c-1", "b1-r1")
        assertEquals(40, client.balance(token))

        repeat(4) { assertEquals(HttpStatusCode.Forbidden, client.use(token, "c-1", wrongPin).status) }
        val fifth = client.use(token, "c-1", wrongPin)

        assertEquals(HttpStatusCode.Conflict, fifth.status)
        assertTrue("rejected" in fifth.bodyAsText())
        assertEquals("REJECTED", client.getRedemption(token, "c-1").redemption().status)
        assertEquals(100, client.balance(token))
    }

    @Test
    fun `un canje rechazado no se puede usar ni devuelve los puntos dos veces`() = authTestApp {
        val token = signIn(points = 100)
        client.redeem(token, "c-1", "b1-r1")
        repeat(5) { client.use(token, "c-1", wrongPin) }

        assertEquals(HttpStatusCode.Conflict, client.use(token, "c-1", pinB1).status)
        assertEquals(HttpStatusCode.Conflict, client.use(token, "c-1", wrongPin).status)
        assertEquals(100, client.balance(token))
    }

    @Test
    fun `muchos PIN incorrectos simultaneos devuelven los puntos una sola vez`() = authTestApp {
        val token = signIn(points = 100)
        client.redeem(token, "c-1", "b1-r1")

        coroutineScope { List(8) { async { client.use(token, "c-1", wrongPin).status } }.awaitAll() }

        assertEquals("REJECTED", client.getRedemption(token, "c-1").redemption().status)
        assertEquals(100, client.balance(token))
    }

    @Test
    fun `un canje rechazado sigue contando para el stock del dia`() = authTestApp {
        val token = signIn()
        setStock("b1-r1", 1)
        client.redeem(token, "c-1", "b1-r1")
        repeat(5) { client.use(token, "c-1", wrongPin) }

        assertEquals(HttpStatusCode.Conflict, client.redeem(token, "c-2", "b1-r1").status)
    }

    @Test
    fun `un codigo vencido figura EXPIRED y no se puede usar`() {
        val clock = TestClock()
        authTestApp(clock) {
            val token = signIn()
            client.redeem(token, "c-1", "b1-r1")

            clock.advance(10 * 60 * 1000L)
            val response = client.use(token, "c-1", pinB1)

            assertEquals(HttpStatusCode.Conflict, response.status)
            assertTrue("expired" in response.bodyAsText())
            assertEquals("EXPIRED", client.getRedemption(token, "c-1").redemption().status)
        }
    }

    @Test
    fun `un codigo vencido devuelve los puntos una sola vez`() {
        val clock = TestClock()
        authTestApp(clock) {
            val token = signIn(points = 100)
            client.redeem(token, "c-1", "b1-r1")
            assertEquals(40, client.balance(token))

            clock.advance(10 * 60 * 1000L)
            client.getRedemption(token, "c-1")
            client.getRedemption(token, "c-1")

            assertEquals(100, client.balance(token))
        }
    }

    @Test
    fun `los puntos de un codigo vencido vuelven aunque nadie lo consulte`() {
        val clock = TestClock()
        authTestApp(clock) {
            val token = signIn(points = 100)
            client.redeem(token, "c-1", "b1-r1")

            clock.advance(10 * 60 * 1000L)

            assertEquals(100, client.balance(token))
            assertEquals("EXPIRED", client.getRedemption(token, "c-1").redemption().status)
        }
    }

    @Test
    fun `los puntos de un codigo vencido se pueden volver a canjear`() {
        val clock = TestClock()
        authTestApp(clock) {
            val token = signIn(points = 60)
            client.redeem(token, "c-1", "b1-r1")
            assertEquals(HttpStatusCode.UnprocessableEntity, client.redeem(token, "c-2", "b1-r1").status)

            clock.advance(10 * 60 * 1000L)

            assertEquals(HttpStatusCode.Created, client.redeem(token, "c-3", "b1-r1").status)
        }
    }

    @Test
    fun `un codigo usado no devuelve puntos aunque pase el vencimiento`() {
        val clock = TestClock()
        authTestApp(clock) {
            val token = signIn(points = 100)
            client.redeem(token, "c-1", "b1-r1")
            client.use(token, "c-1", pinB1)

            clock.advance(60 * 60 * 1000L)

            assertEquals(40, client.balance(token))
            assertEquals("USED", client.getRedemption(token, "c-1").redemption().status)
        }
    }

    @Test
    fun `el canje de otro usuario o uno inexistente devuelve 404`() = authTestApp {
        val owner = signIn()
        val other = client.postJson("/auth/email", emailBody("otro@test.com", "12345678", true)).sessionToken()
        client.redeem(owner, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.NotFound, client.use(other, "c-1", pinB1).status)
        assertEquals(HttpStatusCode.NotFound, client.use(owner, "no-existe", pinB1).status)
        assertEquals("ACTIVE", client.getRedemption(owner, "c-1").redemption().status)
    }

    @Test
    fun `sin token devuelve 401`() = authTestApp {
        assertEquals(HttpStatusCode.Unauthorized, client.postJson("/redemptions/c-1/use", """{"pin":"$pinB1"}""").status)
    }

    @Test
    fun `el PIN se guarda con hash y no sale en el catalogo`() = authTestApp {
        val catalog = client.get("/rewards").bodyAsText()

        val hashes = transaction { Businesses.selectAll().map { it[Businesses.pinHash] } }
        assertEquals(6, hashes.size)
        assertTrue(hashes.all { it != null && it.startsWith("$2") })
        assertTrue("pin" !in catalog.lowercase().replace("opening", ""))
    }
}
