package com.takeabreak.api.service

import com.auth0.jwk.JwkProvider
import com.auth0.jwk.JwkProviderBuilder
import com.auth0.jwk.SigningKeyNotFoundException
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.TimeUnit

// Devuelve el sub de Google si el ID token es válido, o null si no lo es
fun interface GoogleTokenVerifier {
    suspend fun verify(idToken: String): String?
}

// Verifica firma RS256 contra las claves públicas de Google, iss, aud y exp
class GoogleJwksVerifier(
    private val clientId: String,
    private val keys: JwkProvider = JwkProviderBuilder(URI(GOOGLE_CERTS_URL).toURL())
        .cached(10, 24, TimeUnit.HOURS)
        .rateLimited(10, 1, TimeUnit.MINUTES)
        .build(),
) : GoogleTokenVerifier {

    override suspend fun verify(idToken: String): String? = withContext(Dispatchers.IO) {
        if (clientId.isBlank()) return@withContext null
        try {
            val decoded = JWT.decode(idToken)
            val key = keys.get(decoded.keyId).publicKey as RSAPublicKey
            JWT.require(Algorithm.RSA256(key, null))
                .withIssuer(*GOOGLE_ISSUERS)
                .withAudience(clientId)
                .withClaimPresence("exp")
                .build()
                .verify(decoded)
                .subject
        } catch (_: JWTVerificationException) {
            null
        } catch (_: SigningKeyNotFoundException) {
            null
        }
    }

    private companion object {
        const val GOOGLE_CERTS_URL = "https://www.googleapis.com/oauth2/v3/certs"
        val GOOGLE_ISSUERS = arrayOf("accounts.google.com", "https://accounts.google.com")
    }
}
