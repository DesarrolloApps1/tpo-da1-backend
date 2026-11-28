package com.takeabreak.api

import com.auth0.jwt.JWT
import com.takeabreak.api.data.DatabaseFactory
import com.takeabreak.api.data.Redemptions
import com.takeabreak.api.data.Rewards
import com.takeabreak.api.dto.BalanceDto
import com.takeabreak.api.dto.RedemptionDto
import com.takeabreak.api.dto.SessionDto
import com.takeabreak.api.service.GoogleTokenVerifier
import com.takeabreak.api.service.PasswordHasher
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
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
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.time.LocalDate
import java.time.ZoneId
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
            hasher = PasswordHasher(cost = 4),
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

private val json = Json { ignoreUnknownKeys = true }

fun today(): LocalDate = LocalDate.now(ZoneId.of("America/Argentina/Buenos_Aires"))

// Entra con Google y carga saldo para poder canjear
suspend fun ApplicationTestBuilder.signIn(points: Int = 240): String {
    val token = client.postJson("/auth/google", """{"idToken":"$VALID_GOOGLE_TOKEN"}""").sessionToken()
    if (points > 0) client.reportPoints(token, today() to points)
    return token
}

suspend fun HttpClient.authedPost(token: String, path: String, body: String): HttpResponse = post(path) {
    bearerAuth(token)
    contentType(ContentType.Application.Json)
    setBody(body)
}

suspend fun HttpClient.reportPoints(token: String, vararg days: Pair<LocalDate, Int>): HttpResponse =
    authedPost(token, "/points/daily", days.joinToString(",", "[", "]") { (day, points) -> """{"day":"$day","points":$points}""" })

// Una lista vacía no cambia nada y devuelve el saldo
suspend fun HttpClient.balance(token: String): Int =
    json.decodeFromString<BalanceDto>(authedPost(token, "/points/daily", "[]").bodyAsText()).balance

suspend fun HttpClient.redeem(token: String, id: String, rewardId: String, points: Int = 60): HttpResponse =
    authedPost(token, "/redemptions", """{"id":"$id","rewardId":"$rewardId","points":$points}""")

suspend fun HttpClient.use(token: String, id: String, pin: String): HttpResponse =
    authedPost(token, "/redemptions/$id/use", """{"pin":"$pin"}""")

suspend fun HttpClient.getRedemption(token: String, id: String): HttpResponse = get("/redemptions/$id") { bearerAuth(token) }

suspend fun HttpResponse.redemption(): RedemptionDto = json.decodeFromString(bodyAsText())

fun setStock(rewardId: String, stock: Int) = transaction {
    Rewards.update({ Rewards.id eq rewardId }) { it[dailyStock] = stock }
}

fun countRedemptions(rewardId: String): Long = transaction {
    Redemptions.selectAll().where { Redemptions.rewardId eq rewardId }.count()
}
