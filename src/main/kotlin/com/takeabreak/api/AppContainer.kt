package com.takeabreak.api

import com.takeabreak.api.data.ExposedCatalogRepository
import com.takeabreak.api.data.ExposedPointsRepository
import com.takeabreak.api.data.ExposedRedemptionRepository
import com.takeabreak.api.data.ExposedUserRepository
import com.takeabreak.api.service.AuthService
import com.takeabreak.api.service.CatalogService
import com.takeabreak.api.service.GoogleJwksVerifier
import com.takeabreak.api.service.GoogleTokenVerifier
import com.takeabreak.api.service.PasswordHasher
import com.takeabreak.api.service.PointsService
import com.takeabreak.api.service.RedemptionService
import com.takeabreak.api.service.TokenIssuer
import io.ktor.server.config.ApplicationConfig

// Inyección manual, igual que en la app. Los tests pasan un verificador de Google falso y su propio reloj
class AppContainer(
    config: ApplicationConfig,
    googleVerifier: GoogleTokenVerifier = GoogleJwksVerifier(config.property("google.clientId").getString()),
    passwordHasher: PasswordHasher = PasswordHasher(),
    clock: () -> Long = System::currentTimeMillis,
) {

    val tokens = TokenIssuer(
        secret = config.property("jwt.secret").getString(),
        issuer = config.property("jwt.issuer").getString(),
    )

    private val catalogRepository = ExposedCatalogRepository()
    private val redemptionRepository = ExposedRedemptionRepository()
    private val userRepository = ExposedUserRepository()
    private val pointsRepository = ExposedPointsRepository()

    val authService = AuthService(userRepository, googleVerifier, passwordHasher, tokens)
    val catalogService = CatalogService(catalogRepository)
    val redemptionService = RedemptionService(redemptionRepository, catalogRepository, passwordHasher, clock)
    val pointsService = PointsService(pointsRepository, clock)
}
