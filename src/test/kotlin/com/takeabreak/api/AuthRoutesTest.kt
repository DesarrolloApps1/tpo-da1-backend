package com.takeabreak.api

import com.takeabreak.api.data.Users
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AuthRoutesTest {

    @Test
    fun `registro con email devuelve token de sesion`() = authTestApp {
        val response = client.postJson("/auth/email", emailBody("ana@mail.com", "secreta123", register = true))

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.sessionSubject().isNotBlank())
    }

    @Test
    fun `registro con email repetido devuelve 409`() = authTestApp {
        client.postJson("/auth/email", emailBody("ana@mail.com", "secreta123", register = true))
        val response = client.postJson("/auth/email", emailBody("ANA@mail.com", "otra-clave1", register = true))

        assertEquals(HttpStatusCode.Conflict, response.status)
        assertTrue("email_taken" in response.bodyAsText())
    }

    @Test
    fun `ingreso con email entra al mismo usuario`() = authTestApp {
        val registered = client.postJson("/auth/email", emailBody(" Ana@Mail.com", "secreta123", register = true))
        val signedIn = client.postJson("/auth/email", emailBody("ana@mail.com", "secreta123", register = false))

        assertEquals(HttpStatusCode.OK, signedIn.status)
        assertEquals(registered.sessionSubject(), signedIn.sessionSubject())
    }

    @Test
    fun `ingreso con contrasena incorrecta devuelve 401`() = authTestApp {
        client.postJson("/auth/email", emailBody("ana@mail.com", "secreta123", register = true))
        val response = client.postJson("/auth/email", emailBody("ana@mail.com", "incorrecta", register = false))

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue("invalid_credentials" in response.bodyAsText())
    }

    @Test
    fun `ingreso con email inexistente devuelve 401`() = authTestApp {
        val response = client.postJson("/auth/email", emailBody("nadie@mail.com", "secreta123", register = false))

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue("invalid_credentials" in response.bodyAsText())
    }

    @Test
    fun `email con formato invalido devuelve 400`() = authTestApp {
        val response = client.postJson("/auth/email", emailBody("no-es-un-email", "secreta123", register = true))

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue("invalid_email" in response.bodyAsText())
    }

    @Test
    fun `contrasena corta devuelve 400`() = authTestApp {
        val response = client.postJson("/auth/email", emailBody("ana@mail.com", "corta", register = true))

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue("invalid_password" in response.bodyAsText())
    }

    @Test
    fun `body incompleto devuelve 400`() = authTestApp {
        val response = client.postJson("/auth/email", """{"email":"ana@mail.com"}""")

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue("bad_request" in response.bodyAsText())
    }

    @Test
    fun `google con token valido crea el usuario una sola vez`() = authTestApp {
        val first = client.postJson("/auth/google", """{"idToken":"$VALID_GOOGLE_TOKEN"}""")
        val second = client.postJson("/auth/google", """{"idToken":"$VALID_GOOGLE_TOKEN"}""")

        assertEquals(HttpStatusCode.OK, first.status)
        assertEquals(first.sessionSubject(), second.sessionSubject())
    }

    @Test
    fun `google con token rechazado devuelve 401`() = authTestApp {
        val response = client.postJson("/auth/google", """{"idToken":"token-falso"}""")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertTrue("invalid_google_token" in response.bodyAsText())
    }

    @Test
    fun `la contrasena nunca se guarda en texto plano`() = authTestApp {
        client.postJson("/auth/email", emailBody("ana@test.com", "clave-secreta", register = true))

        val stored = transaction { Users.selectAll().single()[Users.passwordHash] }

        // Las cuentas de Google no tienen contraseña, pero esta sí: tiene que haber un hash bcrypt
        assertNotNull(stored)
        assertNotEquals("clave-secreta", stored)
        assertTrue(stored.startsWith("\$2"))
    }
}
