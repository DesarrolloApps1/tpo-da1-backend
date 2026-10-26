package com.takeabreak.api.data

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

object DatabaseFactory {

    // Conecta, crea las tablas que falten y carga los datos semilla
    fun init(url: String, user: String, password: String) {
        val dataSource = HikariDataSource(HikariConfig().apply {
            jdbcUrl = url
            username = user
            this.password = password
            maximumPoolSize = 5
        })
        Database.connect(dataSource)
        transaction {
            SchemaUtils.create(Businesses, Rewards, Users, Redemptions)
            // Las bases creadas antes de US-07 no tienen redemptions.user_id
            SchemaUtils.addMissingColumnsStatements(Redemptions).forEach { exec(it) }
            Seed.insertIfEmpty()
        }
    }
}

// Las consultas bloqueantes de JDBC corren fuera del hilo de Ktor
suspend fun <T> dbQuery(block: () -> T): T = withContext(Dispatchers.IO) { transaction { block() } }
