package com.takeabreak.api.data

import com.takeabreak.api.service.PasswordHasher
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

// Comercios y premios de ejemplo; no hay panel para cargarlos (fuera de alcance).
// Editar esta lista y volver a desplegar es la forma de cambiar el catálogo
object Seed {

    private data class SeedReward(val title: String, val points: Int, val dailyStock: Int)

    private data class SeedBusiness(
        val id: String, val name: String, val address: String, val neighborhood: String,
        val lat: Double, val lng: Double, val hours: String, val pin: String, val category: String,
        val rewards: List<SeedReward>,
    )

    private val businesses = listOf(
        SeedBusiness("b1", "Café Pausa", "Gorriti 4800", "Palermo", -34.5889, -58.4306, "L a V 8 a 20 h", "4821", "COFFEE",
            listOf(SeedReward("Café chico", 60, 20), SeedReward("Medialuna y café", 120, 10), SeedReward("Brownie", 90, 8))),
        SeedBusiness("b2", "Librería Hoja", "Av. Corrientes 1500", "San Nicolás", -34.6037, -58.3880, "L a S 10 a 21 h", "7306", "BOOKS",
            listOf(SeedReward("Señalador artesanal", 45, 15), SeedReward("10% en un libro", 180, 5))),
        SeedBusiness("b3", "Heladería Fría", "Av. Cabildo 2200", "Belgrano", -34.5612, -58.4567, "Todos los días 12 a 24 h", "1954", "ICE_CREAM",
            listOf(SeedReward("Cucurucho simple", 90, 15), SeedReward("Cuarto kilo", 220, 5))),
        SeedBusiness("b4", "Yoga Calma", "Av. Monroe 3000", "Coghlan", -34.5598, -58.4721, "L a V 7 a 21 h", "6238", "WELLNESS",
            listOf(SeedReward("Clase de prueba", 240, 3), SeedReward("Té de hierbas", 50, 10))),
        SeedBusiness("b5", "Panadería Miga", "Av. San Juan 900", "San Telmo", -34.6225, -58.3740, "L a D 7 a 20 h", "3075", "BAKERY",
            listOf(SeedReward("Factura", 30, 30), SeedReward("Pan casero", 150, 6))),
        SeedBusiness("b6", "Verdulería Brote", "Av. Rivadavia 5000", "Caballito", -34.6189, -58.4362, "L a S 8 a 20 h", "8142", "GROCERY",
            listOf(SeedReward("Jugo exprimido", 80, 12), SeedReward("Bolsa de frutas", 160, 5))),
    )

    // Idempotente: agrega lo que falta, actualiza lo que cambió y da de baja los premios que ya no están.
    // Solo toca updated_at cuando hay un cambio, así GET /rewards?since= no reenvía todo en cada arranque.
    // El PIN se hashea una sola vez: bcrypt es lento y no hace falta repetirlo en cada arranque
    fun sync(hasher: PasswordHasher, now: Long = System.currentTimeMillis()) {
        // Comercios con otra categoría: sus premios se vuelven a publicar para que la app la reciba
        val recategorized = mutableSetOf<String>()
        businesses.forEach { b ->
            val row = Businesses.selectAll().where { Businesses.id eq b.id }.singleOrNull()
            if (row != null && row[Businesses.category] != b.category) recategorized += b.id
            if (row == null) Businesses.insert {
                it[id] = b.id
                it[name] = b.name
                it[address] = b.address
                it[neighborhood] = b.neighborhood
                it[lat] = b.lat
                it[lng] = b.lng
                it[openingHours] = b.hours
                it[category] = b.category
                it[pinHash] = hasher.hashBlocking(b.pin)
            } else Businesses.update({ Businesses.id eq b.id }) {
                it[name] = b.name
                it[address] = b.address
                it[neighborhood] = b.neighborhood
                it[lat] = b.lat
                it[lng] = b.lng
                it[openingHours] = b.hours
                it[category] = b.category
                if (row[Businesses.pinHash] == null) it[pinHash] = hasher.hashBlocking(b.pin)
            }
        }

        val wanted = businesses.flatMap { b ->
            b.rewards.mapIndexed { i, r -> Triple("${b.id}-r${i + 1}", b.id, r) }
        }
        val current = Rewards.selectAll().associateBy { it[Rewards.id] }

        wanted.forEach { (rewardId, businessId, r) ->
            val row = current[rewardId]
            if (row == null) {
                Rewards.insert {
                    it[id] = rewardId
                    it[this.businessId] = businessId
                    it[title] = r.title
                    it[points] = r.points
                    it[dailyStock] = r.dailyStock
                    it[updatedAt] = now
                }
            } else if (row[Rewards.title] != r.title || row[Rewards.points] != r.points ||
                row[Rewards.dailyStock] != r.dailyStock || row[Rewards.deleted] || businessId in recategorized
            ) {
                Rewards.update({ Rewards.id eq rewardId }) {
                    it[title] = r.title
                    it[points] = r.points
                    it[dailyStock] = r.dailyStock
                    it[deleted] = false
                    it[updatedAt] = now
                }
            }
        }

        val wantedIds = wanted.map { it.first }.toSet()
        current.values.filter { it[Rewards.id] !in wantedIds && !it[Rewards.deleted] }.forEach { row ->
            Rewards.update({ Rewards.id eq row[Rewards.id] }) {
                it[deleted] = true
                it[updatedAt] = now
            }
        }
    }
}
