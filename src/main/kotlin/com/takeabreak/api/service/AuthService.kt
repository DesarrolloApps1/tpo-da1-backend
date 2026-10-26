package com.takeabreak.api.service

import com.takeabreak.api.domain.model.User
import com.takeabreak.api.domain.repository.UserRepository
import java.util.UUID

// Resultado del acceso, para que la ruta elija el código HTTP
sealed interface AuthResult {
    data class Success(val token: String) : AuthResult
    data object InvalidEmail : AuthResult
    data object InvalidPassword : AuthResult
    data object EmailTaken : AuthResult
    data object InvalidCredentials : AuthResult
    data object InvalidGoogleToken : AuthResult
}

class AuthService(
    private val users: UserRepository,
    private val google: GoogleTokenVerifier,
    private val passwords: PasswordHasher,
    private val tokens: TokenIssuer,
) {

    // Busca la cuenta por el sub de Google o la crea en el primer acceso
    suspend fun signInWithGoogle(idToken: String): AuthResult {
        val sub = google.verify(idToken) ?: return AuthResult.InvalidGoogleToken
        val user = users.findByGoogleSub(sub) ?: users.create(newUser(googleSub = sub))
        return AuthResult.Success(tokens.issue(user.id))
    }

    suspend fun signInWithEmail(email: String, password: String, register: Boolean): AuthResult {
        val normalized = email.trim().lowercase()
        if (!EMAIL_REGEX.matches(normalized)) return AuthResult.InvalidEmail
        if (password.length < MIN_PASSWORD_LENGTH || !passwords.fits(password)) return AuthResult.InvalidPassword
        return if (register) register(normalized, password) else signIn(normalized, password)
    }

    private suspend fun register(email: String, password: String): AuthResult {
        if (users.findByEmail(email) != null) return AuthResult.EmailTaken
        val user = users.create(newUser(email = email, passwordHash = passwords.hash(password)))
        return AuthResult.Success(tokens.issue(user.id))
    }

    // Mismo error si no existe el email o si la contraseña no coincide
    private suspend fun signIn(email: String, password: String): AuthResult {
        val user = users.findByEmail(email)
        val hash = user?.passwordHash ?: return AuthResult.InvalidCredentials
        if (!passwords.matches(password, hash)) return AuthResult.InvalidCredentials
        return AuthResult.Success(tokens.issue(user.id))
    }

    private fun newUser(email: String? = null, passwordHash: String? = null, googleSub: String? = null) = User(
        id = UUID.randomUUID().toString(),
        email = email,
        passwordHash = passwordHash,
        googleSub = googleSub,
        createdAt = System.currentTimeMillis(),
    )

    companion object {
        const val MIN_PASSWORD_LENGTH = 8
        private val EMAIL_REGEX = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""")
    }
}
