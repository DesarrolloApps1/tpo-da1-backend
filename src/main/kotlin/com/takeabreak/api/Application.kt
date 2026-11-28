package com.takeabreak.api

import com.takeabreak.api.data.DatabaseFactory
import com.takeabreak.api.plugins.configureSecurity
import com.takeabreak.api.plugins.configureSerialization
import com.takeabreak.api.plugins.configureStatusPages
import com.takeabreak.api.routes.authRoutes
import com.takeabreak.api.routes.pointsRoutes
import com.takeabreak.api.routes.redemptionRoutes
import com.takeabreak.api.routes.rewardRoutes
import io.ktor.server.application.Application
import io.ktor.server.routing.routing

// Punto de entrada que carga application.yaml
fun Application.module() {
    val config = environment.config
    DatabaseFactory.init(
        url = config.property("database.url").getString(),
        user = config.property("database.user").getString(),
        password = config.property("database.password").getString(),
    )
    configure(AppContainer(config))
}

// Separado de module() para que los tests armen su propio contenedor y base
fun Application.configure(container: AppContainer) {
    configureSerialization()
    configureStatusPages()
    configureSecurity(container.tokens)

    routing {
        authRoutes(container.authService)
        rewardRoutes(container.catalogService)
        redemptionRoutes(container.redemptionService)
        pointsRoutes(container.pointsService)
    }
}
