package com.takeabreak.api

import com.takeabreak.api.data.DbConnection
import kotlin.test.Test
import kotlin.test.assertEquals

class DbConnectionTest {

    @Test
    fun `la URL de Render se pasa a JDBC con el usuario y la clave aparte`() {
        val connection = DbConnection.parse("postgresql://tab:s3cr3t@dpg-abc.oregon-postgres.render.com/takeabreak", "x", "y")

        assertEquals(DbConnection("jdbc:postgresql://dpg-abc.oregon-postgres.render.com:5432/takeabreak", "tab", "s3cr3t"), connection)
    }

    @Test
    fun `una URL JDBC se usa tal cual`() {
        val url = "jdbc:postgresql://localhost:5433/takeabreak"

        assertEquals(DbConnection(url, "takeabreak", "takeabreak"), DbConnection.parse(url, "takeabreak", "takeabreak"))
    }
}
