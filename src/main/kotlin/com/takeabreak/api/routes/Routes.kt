package com.takeabreak.api.routes

import com.takeabreak.api.dto.EmailAuthRequest
import com.takeabreak.api.dto.ErrorDto
import com.takeabreak.api.dto.GoogleAuthRequest
import com.takeabreak.api.dto.RedemptionRequest
import com.takeabreak.api.dto.SessionDto
import com.takeabreak.api.dto.toDto
import com.takeabreak.api.service.AuthResult
import com.takeabreak.api.service.AuthService
import com.takeabreak.api.service.CatalogService
import com.takeabreak.api.service.RedemptionResult
import com.takeabreak.api.service.RedemptionService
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
            }
        }

        get("/redemptions/{id}") {
            val redemption = redemptions.find(call.parameters["id"].orEmpty(), call.userId())
            if (redemption == null) call.respond(HttpStatusCode.NotFound, ErrorDto("not_found"))
            else call.respond(redemption.toDto())
        }
    }
}

// configureSecurity ya garantiza que el subject existe
private fun ApplicationCall.userId(): String = principal<JWTPrincipal>()!!.subject!!
