package com.takeabreak.api.data

import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll

// Comercios y premios de ejemplo; no hay panel para cargarlos (fuera de alcance)
object Seed {

    private data class SeedBusiness(
        val id: String, val name: String, val address: String, val neighborhood: String,
        val lat: Double, val lng: Double, val hours: String, val rewards: List<Pair<String, Int>>,
    )

    private val businesses = listOf(
        SeedBusiness("b1", "Café Pausa", "Gorriti 4800", "Palermo", -34.5889, -58.4306, "L a V 8 a 20 h",
            listOf("Café chico" to 60, "Medialuna y café" to 120)),
        SeedBusiness("b2", "Librería Hoja", "Av. Corrientes 1500", "San Nicolás", -34.6037, -58.3880, "L a S 10 a 21 h",
            listOf("Señalador artesanal" to 45, "10% en un libro" to 180)),
        SeedBusiness("b3", "Heladería Fría", "Av. Cabildo 2200", "Belgrano", -34.5612, -58.4567, "Todos los días 12 a 24 h",
            listOf("Cucurucho simple" to 90)),
        SeedBusiness("b4", "Yoga Calma", "Av. Monroe 3000", "Coghlan", -34.5598, -58.4721, "L a V 7 a 21 h",
            listOf("Clase de prueba" to 240)),
        SeedBusiness("b5", "Panadería Miga", "Av. San Juan 900", "San Telmo", -34.6225, -58.3740, "L a D 7 a 20 h",
            listOf("Factura" to 30, "Pan casero" to 150)),
    )

    fun insertIfEmpty() {
        if (Businesses.selectAll().count() > 0) return
        val now = System.currentTimeMillis()
        businesses.forEach { b ->
            Businesses.insert {
                it[id] = b.id
                it[name] = b.name
                it[address] = b.address
                it[neighborhood] = b.neighborhood
                it[lat] = b.lat
                it[lng] = b.lng
                it[openingHours] = b.hours
            }
            b.rewards.forEachIndexed { i, (title, points) ->
                Rewards.insert {
                    it[id] = "${b.id}-r${i + 1}"
                    it[businessId] = b.id
                    it[this.title] = title
                    it[this.points] = points
                    it[dailyStock] = 10
                    it[updatedAt] = now
                }
            }
        }
    }
}
