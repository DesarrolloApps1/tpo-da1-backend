package com.takeabreak.api.service

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import java.time.Duration
import java.time.Instant

// Emite y verifica los tokens de sesión (JWT)
class TokenIssuer(private val secret: String, val issuer: String) {

    val algorithm: Algorithm get() = Algorithm.HMAC256(secret)

    fun issue(userId: String): String =
        JWT.create()
            .withIssuer(issuer)
            .withSubject(userId)
            .withExpiresAt(Instant.now().plus(Duration.ofDays(30)))
            .sign(algorithm)
}
