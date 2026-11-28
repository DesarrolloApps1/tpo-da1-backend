package com.takeabreak.api

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.takeabreak.api.data.PointMovements
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PointsRoutesTest {

    @Test
    fun `informar dias devuelve el saldo que se puede gastar`() = authTestApp {
        val token = signIn(points = 0)

        val response = client.reportPoints(token, today() to 100, today().minusDays(1) to 40)

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"balance":140}""", response.bodyAsText())
    }

    @Test
    fun `mas de 240 puntos en un dia o puntos negativos se rechazan`() = authTestApp {
        val token = signIn(points = 0)

        val tooMany = client.reportPoints(token, today() to 300)

        assertEquals(HttpStatusCode.BadRequest, tooMany.status)
        assertTrue("invalid_points" in tooMany.bodyAsText())
        assertEquals(HttpStatusCode.BadRequest, client.reportPoints(token, today() to -1).status)
        assertEquals(HttpStatusCode.OK, client.reportPoints(token, today() to 240).status)
    }

    @Test
    fun `un dia futuro o de hace mas de 10 dias se rechaza`() = authTestApp {
        val token = signIn(points = 0)

        val future = client.reportPoints(token, today().plusDays(1) to 10)

        assertEquals(HttpStatusCode.BadRequest, future.status)
        assertTrue("invalid_day" in future.bodyAsText())
        assertEquals(HttpStatusCode.BadRequest, client.reportPoints(token, today().minusDays(15) to 10).status)
        assertEquals(HttpStatusCode.BadRequest, client.reportPoints(token, today().minusDays(11) to 10).status)
        assertEquals(HttpStatusCode.OK, client.reportPoints(token, today().minusDays(10) to 10).status)
    }

    @Test
    fun `un dia con formato invalido se rechaza`() = authTestApp {
        val response = client.post("/points/daily") {
            bearerAuth(signIn(points = 0))
            contentType(ContentType.Application.Json)
            setBody("""[{"day":"08/11/2026","points":10}]""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `si un dia no es valido no se guarda ninguno`() = authTestApp {
        val token = signIn(points = 0)

        client.reportPoints(token, today() to 50, today().plusDays(1) to 50)

        assertEquals(0, client.balance(token))
    }

    @Test
    fun `mandar dos veces el mismo dia no duplica los puntos`() = authTestApp {
        val token = signIn(points = 0)

        client.reportPoints(token, today() to 100)
        client.reportPoints(token, today() to 100)

        assertEquals(100, client.balance(token))
        assertEquals(1, transaction { PointMovements.selectAll().count() })
    }

    @Test
    fun `si el dia ya existe se queda con el mayor valor`() = authTestApp {
        val token = signIn(points = 0)

        client.reportPoints(token, today() to 100)
        client.reportPoints(token, today() to 150)
        assertEquals(150, client.balance(token))

        client.reportPoints(token, today() to 80)
        assertEquals(150, client.balance(token))
    }

    @Test
    fun `el mismo dia repetido en una lista cuenta una vez con el mayor valor`() = authTestApp {
        val token = signIn(points = 0)

        client.reportPoints(token, today() to 30, today() to 70)

        assertEquals(70, client.balance(token))
    }

    @Test
    fun `envios simultaneos del mismo dia no duplican los puntos`() = authTestApp {
        val token = signIn(points = 0)

        coroutineScope { List(5) { async { client.reportPoints(token, today() to 100).status } }.awaitAll() }

        assertEquals(100, client.balance(token))
    }

    @Test
    fun `sin token devuelve 401`() = authTestApp {
        val response = client.postJson("/points/daily", "[]")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `un token de un usuario que ya no existe devuelve 401`() = authTestApp {
        val ghost = JWT.create().withIssuer(TEST_ISSUER).withSubject("no-existe").sign(Algorithm.HMAC256(TEST_SECRET))

        assertEquals(HttpStatusCode.Unauthorized, client.reportPoints(ghost, today() to 10).status)
    }

    @Test
    fun `canjear sin saldo suficiente devuelve 422 y no gasta stock ni puntos`() = authTestApp {
        val token = signIn(points = 59)
        setStock("b1-r1", 1)

        val response = client.redeem(token, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertTrue("insufficient_balance" in response.bodyAsText())
        assertEquals(59, client.balance(token))
        assertEquals(0, countRedemptions("b1-r1"))
    }

    @Test
    fun `canjear descuenta los puntos del saldo`() = authTestApp {
        val token = signIn(points = 100)

        client.redeem(token, "c-1", "b1-r1")

        assertEquals(40, client.balance(token))
    }

    @Test
    fun `reintentar un canje descuenta el saldo una sola vez`() = authTestApp {
        val token = signIn(points = 100)

        client.redeem(token, "c-1", "b1-r1")
        val retry = client.redeem(token, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.OK, retry.status)
        assertEquals(40, client.balance(token))
    }

    @Test
    fun `reintentar un canje que dejo el saldo en cero sigue devolviendo 200`() = authTestApp {
        val token = signIn(points = 60)
        client.redeem(token, "c-1", "b1-r1")

        assertEquals(HttpStatusCode.OK, client.redeem(token, "c-1", "b1-r1").status)
    }

    @Test
    fun `dos canjes simultaneos que juntos superan el saldo dan uno 201 y otro 422`() = authTestApp {
        val token = signIn(points = 100)

        // Premios distintos: el bloqueo del premio no los ordena, solo el del usuario
        val statuses = coroutineScope {
            listOf("c-1" to "b1-r1", "c-2" to "b3-r1").map { (id, reward) ->
                async { client.redeem(token, id, reward).status }
            }.awaitAll()
        }

        assertEquals(setOf(HttpStatusCode.Created, HttpStatusCode.UnprocessableEntity), statuses.toSet())
        assertTrue(client.balance(token) in setOf(40, 10))
    }
}
