package com.takeabreak.api.routes

import com.takeabreak.api.dto.BalanceDto
import com.takeabreak.api.dto.DailyPointsDto
import com.takeabreak.api.dto.EmailAuthRequest
import com.takeabreak.api.dto.ErrorDto
import com.takeabreak.api.dto.GoogleAuthRequest
import com.takeabreak.api.dto.RedemptionRequest
import com.takeabreak.api.dto.SessionDto
import com.takeabreak.api.dto.UseRedemptionRequest
import com.takeabreak.api.dto.WrongPinDto
import com.takeabreak.api.dto.toDto
import com.takeabreak.api.service.AuthResult
import com.takeabreak.api.service.AuthService
import com.takeabreak.api.service.CatalogService
import com.takeabreak.api.service.DailyPoints
import com.takeabreak.api.service.DailyPointsResult
import com.takeabreak.api.service.PointsService
import com.takeabreak.api.service.RedemptionResult
import com.takeabreak.api.service.RedemptionService
import com.takeabreak.api.service.UseResult
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.authRoutes(auth: AuthService) {
    post("/auth/google") {
        val body = call.receive<GoogleAuthRequest>()
        call.respondAuth(auth.signInWithGoogle(body.idToken))
    }

    post("/auth/email") {
        val body = call.receive<EmailAuthRequest>()
        call.respondAuth(auth.signInWithEmail(body.email, body.password, body.register))
    }
}

private suspend fun ApplicationCall.respondAuth(result: AuthResult) = when (result) {
    is AuthResult.Success -> respond(SessionDto(result.token))
    AuthResult.InvalidEmail -> respond(HttpStatusCode.BadRequest, ErrorDto("invalid_email"))
    AuthResult.InvalidPassword -> respond(HttpStatusCode.BadRequest, ErrorDto("invalid_password"))
    AuthResult.EmailTaken -> respond(HttpStatusCode.Conflict, ErrorDto("email_taken"))
    AuthResult.InvalidCredentials -> respond(HttpStatusCode.Unauthorized, ErrorDto("invalid_credentials"))
    AuthResult.InvalidGoogleToken -> respond(HttpStatusCode.Unauthorized, ErrorDto("invalid_google_token"))
}

fun Route.rewardRoutes(catalog: CatalogService) {
    get("/rewards") {
        val since = call.request.queryParameters["since"]?.toLongOrNull()
        call.respond(catalog.catalogSince(since).toDto())
    }
}

// Los canjes exigen el JWT de sesión; el usuario sale del subject
fun Route.redemptionRoutes(redemptions: RedemptionService) {
    authenticate("session") {
        post("/redemptions") {
            val body = call.receive<RedemptionRequest>()
            when (val result = redemptions.create(call.userId(), body.id, body.rewardId, body.points)) {
                is RedemptionResult.Created -> call.respond(HttpStatusCode.Created, result.redemption.toDto())
                is RedemptionResult.AlreadyExists -> call.respond(HttpStatusCode.OK, result.redemption.toDto())
                RedemptionResult.OutOfStock -> call.respond(HttpStatusCode.Conflict, ErrorDto("out_of_stock"))
                RedemptionResult.RewardNotFound -> call.respond(HttpStatusCode.NotFound, ErrorDto("reward_not_found"))
                RedemptionResult.IdTaken -> call.respond(HttpStatusCode.Conflict, ErrorDto("id_taken"))
                RedemptionResult.InsufficientBalance ->
                    call.respond(HttpStatusCode.UnprocessableEntity, ErrorDto("insufficient_balance"))
                RedemptionResult.UserNotFound -> call.respond(HttpStatusCode.Unauthorized, ErrorDto("unauthorized"))
            }
        }

        // Un PIN incorrecto es 403 y no 401: el 401 hace que la app cierre la sesión
        post("/redemptions/{id}/use") {
            val body = call.receive<UseRedemptionRequest>()
            when (val result = redemptions.use(call.userId(), call.parameters["id"].orEmpty(), body.pin)) {
                is UseResult.Used -> call.respond(result.redemption.toDto())
                is UseResult.WrongPin -> call.respond(HttpStatusCode.Forbidden, WrongPinDto("wrong_pin", result.attemptsLeft))
                UseResult.Rejected -> call.respond(HttpStatusCode.Conflict, ErrorDto("rejected"))
                UseResult.AlreadyUsed -> call.respond(HttpStatusCode.Conflict, ErrorDto("already_used"))
                UseResult.Expired -> call.respond(HttpStatusCode.Conflict, ErrorDto("expired"))
                UseResult.NotFound -> call.respond(HttpStatusCode.NotFound, ErrorDto("not_found"))
            }
        }

        get("/redemptions/{id}") {
            val redemption = redemptions.find(call.parameters["id"].orEmpty(), call.userId())
            if (redemption == null) call.respond(HttpStatusCode.NotFound, ErrorDto("not_found"))
            else call.respond(redemption.toDto())
        }
    }
}

// Solo totales por día: el servidor nunca recibe pausas ni horarios
fun Route.pointsRoutes(points: PointsService) {
    authenticate("session") {
        post("/points/daily") {
            val body = call.receive<List<DailyPointsDto>>()
            when (val result = points.report(call.userId(), body.map { DailyPoints(it.day, it.points) })) {
                is DailyPointsResult.Balance -> call.respond(BalanceDto(result.balance))
                DailyPointsResult.InvalidPoints -> call.respond(HttpStatusCode.BadRequest, ErrorDto("invalid_points"))
                DailyPointsResult.InvalidDay -> call.respond(HttpStatusCode.BadRequest, ErrorDto("invalid_day"))
                DailyPointsResult.UserNotFound -> call.respond(HttpStatusCode.Unauthorized, ErrorDto("unauthorized"))
            }
        }
    }
}

// configureSecurity ya garantiza que el subject existe
private fun ApplicationCall.userId(): String = principal<JWTPrincipal>()!!.subject!!
