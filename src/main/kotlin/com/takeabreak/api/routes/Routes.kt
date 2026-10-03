package com.takeabreak.api.routes

import com.takeabreak.api.dto.ErrorDto
import com.takeabreak.api.dto.GoogleAuthRequest
import com.takeabreak.api.dto.RedemptionRequest
import com.takeabreak.api.dto.SessionDto
import com.takeabreak.api.dto.toDto
import com.takeabreak.api.service.AuthService
import com.takeabreak.api.service.CatalogService
import com.takeabreak.api.service.RedemptionResult
import com.takeabreak.api.service.RedemptionService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

fun Route.authRoutes(auth: AuthService) {
    post("/auth/google") {
        val body = call.receive<GoogleAuthRequest>()
        call.respond(SessionDto(auth.signInWithGoogle(body.idToken)))
    }
}

fun Route.rewardRoutes(catalog: CatalogService) {
    get("/rewards") {
        val since = call.request.queryParameters["since"]?.toLongOrNull()
        call.respond(catalog.catalogSince(since).toDto())
    }
}

// TODO: envolver en authenticate("session") cuando el acceso con Google esté listo
fun Route.redemptionRoutes(redemptions: RedemptionService) {
    post("/redemptions") {
        val body = call.receive<RedemptionRequest>()
        when (val result = redemptions.create(body.id, body.rewardId, body.points)) {
            is RedemptionResult.Created -> call.respond(HttpStatusCode.Created, result.redemption.toDto())
            is RedemptionResult.AlreadyExists -> call.respond(HttpStatusCode.OK, result.redemption.toDto())
            RedemptionResult.OutOfStock -> call.respond(HttpStatusCode.Conflict, ErrorDto("out_of_stock"))
            RedemptionResult.RewardNotFound -> call.respond(HttpStatusCode.NotFound, ErrorDto("reward_not_found"))
        }
    }

    get("/redemptions/{id}") {
        val redemption = redemptions.find(call.parameters["id"].orEmpty())
        if (redemption == null) call.respond(HttpStatusCode.NotFound, ErrorDto("not_found"))
        else call.respond(redemption.toDto())
    }
}
