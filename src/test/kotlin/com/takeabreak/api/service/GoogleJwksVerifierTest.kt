package com.takeabreak.api.service

import com.auth0.jwk.Jwk
import com.auth0.jwk.JwkProvider
import com.auth0.jwk.SigningKeyNotFoundException
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import kotlinx.coroutines.runBlocking
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GoogleJwksVerifierTest {

    private val clientId = "client-123.apps.googleusercontent.com"
    private val keyPair = rsaKeyPair()
    private val publicKey = keyPair.public as RSAPublicKey
    private val privateKey = keyPair.private as RSAPrivateKey

    // Reemplaza el endpoint de claves de Google con la clave generada para el test
    private val keys = JwkProvider { kid ->
        if (kid != KEY_ID) throw SigningKeyNotFoundException("kid desconocido", null)
        Jwk.fromValues(
            mapOf("kid" to KEY_ID, "kty" to "RSA", "alg" to "RS256", "use" to "sig",
                "n" to publicKey.modulus.base64Url(), "e" to publicKey.publicExponent.base64Url()),
        )
    }

    private val verifier = GoogleJwksVerifier(clientId, keys)

    @Test
    fun `token valido devuelve el sub`() = runBlocking {
        assertEquals("sub-1", verifier.verify(googleToken()))
    }

    @Test
    fun `acepta el issuer sin https`() = runBlocking {
        assertEquals("sub-1", verifier.verify(googleToken(issuer = "accounts.google.com")))
    }

    @Test
    fun `rechaza otro aud`() = runBlocking {
        assertNull(verifier.verify(googleToken(audience = "otra-app")))
    }

    @Test
    fun `rechaza otro issuer`() = runBlocking {
        assertNull(verifier.verify(googleToken(issuer = "https://evil.example.com")))
    }

    @Test
    fun `rechaza token vencido`() = runBlocking {
        assertNull(verifier.verify(googleToken(expiresAt = Instant.now().minusSeconds(60))))
    }

    @Test
    fun `rechaza token sin exp`() = runBlocking {
        assertNull(verifier.verify(googleToken(expiresAt = null)))
    }

    @Test
    fun `rechaza firma con otra clave`() = runBlocking {
        val other = rsaKeyPair()
        val token = googleToken(algorithm = Algorithm.RSA256(other.public as RSAPublicKey, other.private as RSAPrivateKey))
        assertNull(verifier.verify(token))
    }

    @Test
    fun `rechaza kid desconocido`() = runBlocking {
        assertNull(verifier.verify(googleToken(keyId = "otro-kid")))
    }

    @Test
    fun `rechaza token firmado con HS256`() = runBlocking {
        assertNull(verifier.verify(googleToken(algorithm = Algorithm.HMAC256("secreto"))))
    }

    @Test
    fun `rechaza texto que no es un JWT`() = runBlocking {
        assertNull(verifier.verify("no-es-un-jwt"))
    }

    @Test
    fun `sin client ID configurado rechaza todo`() = runBlocking {
        assertNull(GoogleJwksVerifier("", keys).verify(googleToken()))
    }

    private fun googleToken(
        issuer: String = "https://accounts.google.com",
        audience: String = clientId,
        expiresAt: Instant? = Instant.now().plusSeconds(3600),
        keyId: String = KEY_ID,
        algorithm: Algorithm = Algorithm.RSA256(publicKey, privateKey),
    ): String = JWT.create()
        .withKeyId(keyId)
        .withIssuer(issuer)
        .withAudience(audience)
        .withSubject("sub-1")
        .apply { if (expiresAt != null) withExpiresAt(expiresAt) }
        .sign(algorithm)

    private companion object {
        const val KEY_ID = "test-kid"

        fun rsaKeyPair() = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

        // Base64url sin el byte de signo que agrega BigInteger
        fun BigInteger.base64Url(): String {
            val bytes = toByteArray().let { if (it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}
