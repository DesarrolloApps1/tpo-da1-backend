package com.takeabreak.api

import com.auth0.jwt.JWT
import com.takeabreak.api.data.DatabaseFactory
import com.takeabreak.api.dto.SessionDto
import com.takeabreak.api.service.GoogleTokenVerifier
import com.takeabreak.api.service.PasswordHasher
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import java.util.UUID

const val TEST_SECRET = "test-secret"
const val TEST_ISSUER = "takeabreak"
const val VALID_GOOGLE_TOKEN = "valid-google-token"

// Google falso: solo acepta VALID_GOOGLE_TOKEN
private val fakeGoogle = GoogleTokenVerifier { idToken -> if (idToken == VALID_GOOGLE_TOKEN) "google-sub-1" else null }

// Reloj que el test adelanta a mano para probar vencimientos y la reposición diaria
class TestClock(var now: Long = System.currentTimeMillis()) {
    fun advance(millis: Long) { now += millis }
}

// App completa sobre una base H2 en memoria nueva por test, sin Docker
fun authTestApp(
    clock: TestClock = TestClock(),
    block: suspend ApplicationTestBuilder.() -> Unit,
) = testApplication {
    val config = MapApplicationConfig("jwt.secret" to TEST_SECRET, "jwt.issuer" to TEST_ISSUER)
    environment { this.config = config }
    application {
        DatabaseFactory.init(
            url = "jdbc:h2:mem:${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            user = "sa",
            password = "",
        )
        configure(AppContainer(config, fakeGoogle, PasswordHasher(cost = 4), clock = { clock.now }))
    }
    block()
}

suspend fun HttpClient.postJson(path: String, json: String): HttpResponse = post(path) {
    contentType(ContentType.Application.Json)
    setBody(json)
}

fun emailBody(email: String, password: String, register: Boolean) =
    """{"email":"$email","password":"$password","register":$register}"""

suspend fun HttpResponse.sessionToken(): String = Json.decodeFromString<SessionDto>(bodyAsText()).token

// Usuario dueño del token de sesión
suspend fun HttpResponse.sessionSubject(): String = JWT.decode(sessionToken()).subject
