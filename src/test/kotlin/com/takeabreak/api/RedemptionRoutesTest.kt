package com.takeabreak.api

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RedemptionRoutesTest {

    private val redemptionBody = """{"id":"r-1","rewardId":"b1-r1","points":60}"""

    @Test
    fun `POST redemptions sin token devuelve 401 en JSON`() = authTestApp {
        val response = client.postJson("/redemptions", redemptionBody)

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue("unauthorized" in response.bodyAsText())
    }

    @Test
    fun `GET redemption sin token devuelve 401`() = authTestApp {
        assertEquals(HttpStatusCode.Unauthorized, client.get("/redemptions/r-1").status)
    }

    @Test
    fun `token vencido devuelve 401`() = authTestApp {
        val expired = JWT.create()
            .withIssuer(TEST_ISSUER)
            .withSubject("user-1")
            .withExpiresAt(Instant.now().minusSeconds(60))
            .sign(Algorithm.HMAC256(TEST_SECRET))

        assertEquals(HttpStatusCode.Unauthorized, client.get("/redemptions/r-1") { bearerAuth(expired) }.status)
    }

    @Test
    fun `token firmado con otra clave devuelve 401`() = authTestApp {
        val forged = JWT.create().withIssuer(TEST_ISSUER).withSubject("user-1").sign(Algorithm.HMAC256("otra-clave"))

        assertEquals(HttpStatusCode.Unauthorized, client.get("/redemptions/r-1") { bearerAuth(forged) }.status)
    }

    @Test
    fun `con token de sesion pasa la autenticacion`() = authTestApp {
        val token = client.postJson("/auth/google", """{"idToken":"$VALID_GOOGLE_TOKEN"}""").sessionToken()

        // El canje no existe, pero ya no es 401
        assertEquals(HttpStatusCode.NotFound, client.get("/redemptions/r-1") { bearerAuth(token) }.status)
    }
}
