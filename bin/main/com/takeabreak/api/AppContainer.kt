package com.takeabreak.api

import com.takeabreak.api.data.ExposedCatalogRepository
import com.takeabreak.api.data.ExposedRedemptionRepository
import com.takeabreak.api.service.AuthService
import com.takeabreak.api.service.CatalogService
import com.takeabreak.api.service.RedemptionService
import com.takeabreak.api.service.TokenIssuer
import io.ktor.server.config.ApplicationConfig

// Inyección manual, igual que en la app
class AppContainer(config: ApplicationConfig) {

    val tokens = TokenIssuer(
        secret = config.property("jwt.secret").getString(),
        issuer = config.property("jwt.issuer").getString(),
    )

    private val catalogRepository = ExposedCatalogRepository()
    private val redemptionRepository = ExposedRedemptionRepository()

    val authService = AuthService(tokens)
    val catalogService = CatalogService(catalogRepository)
    val redemptionService = RedemptionService(redemptionRepository, catalogRepository)
}
