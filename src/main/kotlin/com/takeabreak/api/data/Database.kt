package com.takeabreak.api.data

import com.takeabreak.api.service.PasswordHasher
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.net.URI

object DatabaseFactory {

    // Conecta, crea las tablas que falten y carga los datos semilla
    fun init(url: String, user: String, password: String, hasher: PasswordHasher = PasswordHasher()) {
        val connection = DbConnection.parse(url, user, password)
        val dataSource = HikariDataSource(HikariConfig().apply {
            jdbcUrl = connection.jdbcUrl
            username = connection.user
            this.password = connection.password
            maximumPoolSize = 5
        })
        Database.connect(dataSource)
        transaction {
            SchemaUtils.create(Businesses, Rewards, Users, Redemptions, PointMovements)
            // Las bases ya creadas pueden no tener las columnas que se agregaron después
            SchemaUtils.addMissingColumnsStatements(Businesses, Rewards, Redemptions).forEach { exec(it) }
            Seed.sync(hasher)
        }
    }
}

// Las consultas bloqueantes de JDBC corren fuera del hilo de Ktor
suspend fun <T> dbQuery(block: () -> T): T = withContext(Dispatchers.IO) { transaction { block() } }

// Render da la base como postgresql://usuario:clave@host:puerto/base; JDBC necesita jdbc:postgresql://host:puerto/base
// y el usuario aparte. Una URL que ya es JDBC se usa tal cual
data class DbConnection(val jdbcUrl: String, val user: String, val password: String) {
    companion object {
        fun parse(url: String, user: String, password: String): DbConnection {
            if (!url.startsWith("postgres://") && !url.startsWith("postgresql://")) return DbConnection(url, user, password)
            val uri = URI(url)
            val credentials = uri.userInfo?.split(":", limit = 2)
            val port = if (uri.port == -1) 5432 else uri.port
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            return DbConnection(
                jdbcUrl = "jdbc:postgresql://${uri.host}:$port${uri.path}$query",
                user = credentials?.getOrNull(0) ?: user,
                password = credentials?.getOrNull(1) ?: password,
            )
        }
    }
}
