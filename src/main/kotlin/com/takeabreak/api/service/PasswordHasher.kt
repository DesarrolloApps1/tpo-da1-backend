package com.takeabreak.api.service

import at.favre.lib.crypto.bcrypt.BCrypt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// bcrypt es lento a propósito; corre fuera del hilo de Ktor. Los tests usan un costo bajo
class PasswordHasher(private val cost: Int = 12) {

    // bcrypt solo usa los primeros 72 bytes
    fun fits(password: String): Boolean = password.toByteArray().size <= MAX_BYTES

    suspend fun hash(password: String): String = withContext(Dispatchers.Default) { hashBlocking(password) }

    // Para el seed, que corre dentro de una transacción al arrancar
    fun hashBlocking(password: String): String = BCrypt.withDefaults().hashToString(cost, password.toCharArray())

    suspend fun matches(password: String, hash: String): Boolean = withContext(Dispatchers.Default) {
        BCrypt.verifyer().verify(password.toCharArray(), hash).verified
    }

    private companion object {
        const val MAX_BYTES = 72
    }
}
