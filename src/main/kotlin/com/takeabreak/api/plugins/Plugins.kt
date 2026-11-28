package com.takeabreak.api.plugins

import com.auth0.jwt.JWT
import com.takeabreak.api.dto.ErrorDto
import com.takeabreak.api.service.TokenIssuer
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond

fun Application.configureSerialization() {
    install(ContentNegotiation) { json() }
}

// Todo error sale como JSON, sin filtrar detalles internos
fun Application.configureStatusPages() {
    install(StatusPages) {
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorDto("bad_request"))
        }
        exception<NotImplementedError> { call, _ ->
            call.respond(HttpStatusCode.NotImplemented, ErrorDto("not_implemented"))
        }
        exception<Throwable> { call, cause ->
            call.application.log.error("Error no controlado", cause)
            call.respond(HttpStatusCode.InternalServerError, ErrorDto("internal_error"))
        }
    }
}

fun Application.configureSecurity(tokens: TokenIssuer) {
    install(Authentication) {
        jwt("session") {
            verifier(JWT.require(tokens.algorithm).withIssuer(tokens.issuer).build())
            validate { credential -> credential.payload.subject?.let { JWTPrincipal(credential.payload) } }
            // Sin token, con firma inválida o vencido
            challenge { _, _ -> call.respond(HttpStatusCode.Unauthorized, ErrorDto("unauthorized")) }
        }
    }
}
