package com.adsamcik.starlitcoffee.data.repository

import com.adsamcik.starlitcoffee.data.db.dao.CoffeeIdentityDao
import com.adsamcik.starlitcoffee.data.db.dao.CoffeeTastingDao
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBarcodeEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeIdentityEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.testutil.FakeCoffeeBagDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoffeeIdentityCorrectionTest {
    private val identities = FakeCoffeeIdentityDao()
    private val repository = CoffeeBagRepository(FakeCoffeeBagDao(), identities)

    @Test
    fun `hints include saved records without packs and use the corrected identity for linked copies`() = runTest {
        val coffeeId = identities.insert(CoffeeIdentityEntity(name = "Current name", roaster = "Current roaster"))
        identities.insert(CoffeeIdentityEntity(name = "Deleted coffee"))
        val tastingOnly = CoffeeTastingEntity("tasting", "Tasting only", "Tasting roaster", 4f, "Private notes", 1L)
        val stale = tastingOnly.copy(id = "linked", coffeeName = "Old name", roaster = "Old roaster", coffeeId = coffeeId)
        val tastingDao = object : CoffeeTastingDao {
            override fun observeAll(): Flow<List<CoffeeTastingEntity>> = flowOf(listOf(tastingOnly, stale))
            override suspend fun find(id: String): CoffeeTastingEntity? = error("Read only")
            override suspend fun insert(tasting: CoffeeTastingEntity): Long = error("Read only")
            override suspend fun update(tasting: CoffeeTastingEntity): Int = error("Read only")
            override suspend fun delete(id: String): Unit = error("Read only")
            override suspend fun linkCoffee(id: String, coffeeId: Long): Int = error("Read only")
        }
        val library = CoffeeBagRepository(FakeCoffeeBagDao(), identities, tastingDao = tastingDao).savedCoffeeIdentityHints()

        assertEquals(listOf("Current name", "Tasting only"), library.names)
        assertEquals(listOf("Current roaster", "Tasting roaster"), library.roasters)
    }

    @Test
    fun `correcting a pack updates reusable coffee without replacing its identity or sibling inventory`() = runTest {
        val firstId = repository.insertBag(CoffeeBagEntity(name = "Scanned name", roaster = "Wrong roaster",
            barcode = "123456789012", weightG = 120f, roastDate = 100L, notes = "First lot"))
        val first = requireNotNull(repository.getBagByIdOnce(firstId))
        val coffeeId = requireNotNull(first.coffeeId)
        val siblingId = repository.insertBag(CoffeeBagEntity(name = "Ignored", coffeeId = coffeeId,
            weightG = 250f, roastDate = 200L, notes = "Second lot"))
        val sibling = repository.getBagByIdOnce(siblingId)
        val originalIdentity = requireNotNull(repository.getCoffee(coffeeId))

        val corrected = first.copy(name = "Correct coffee", roaster = null, isDecaf = true, decafStatusKnown = true)
        repository.updateBag(corrected)

        assertEquals(corrected, repository.getBagByIdOnce(firstId))
        assertEquals(sibling, repository.getBagByIdOnce(siblingId))
        assertEquals(originalIdentity.copy(name = corrected.name, roaster = null, isDecaf = true, decafStatusKnown = true),
            repository.findCoffeeIdentitiesByBarcode("123456789012").single())
        val newId = repository.insertBag(CoffeeBagEntity(name = "Ignored", coffeeId = coffeeId, weightG = 500f))
        val newPack = requireNotNull(repository.getBagByIdOnce(newId))
        assertEquals(coffeeId, newPack.coffeeId)
        assertEquals(3, newPack.packNumber)
        assertEquals(corrected.name, newPack.name)
        assertNull(newPack.roaster)
        assertEquals(true, newPack.decafStatus)
    }

    @Test
    fun `editing a sibling preserves corrected shared fields that the sibling did not change`() = runTest {
        val firstId = repository.insertBag(CoffeeBagEntity(name = "Old name", roaster = "Old roaster"))
        val first = requireNotNull(repository.getBagByIdOnce(firstId))
        val coffeeId = requireNotNull(first.coffeeId)
        val siblingId = repository.insertBag(CoffeeBagEntity(name = "Ignored", coffeeId = coffeeId, weightG = 250f))
        val sibling = requireNotNull(repository.getBagByIdOnce(siblingId))
        repository.updateBag(first.copy(name = "Correct name", isDecaf = true, decafStatusKnown = true))

        repository.updateBag(sibling.copy(weightG = 200f, status = "OPEN", roastDate = 300L))
        assertEquals("Correct name", repository.getCoffee(coffeeId)?.name)
        assertEquals(true, requireNotNull(repository.getCoffee(coffeeId)).decafStatus)

        repository.updateBag(requireNotNull(repository.getBagByIdOnce(siblingId)).copy(roaster = "Correct roaster"))
        val identity = requireNotNull(repository.getCoffee(coffeeId))
        assertEquals("Correct name", identity.name)
        assertEquals("Correct roaster", identity.roaster)
        assertEquals(true, identity.decafStatus)
    }

    private class FakeCoffeeIdentityDao : CoffeeIdentityDao {
        private val coffees = MutableStateFlow<List<CoffeeIdentityEntity>>(emptyList())
        private val barcodes = mutableSetOf<CoffeeBarcodeEntity>()

        override fun getAll(): Flow<List<CoffeeIdentityEntity>> = coffees
        override suspend fun getById(id: Long): CoffeeIdentityEntity? = coffees.value.find { it.id == id }
        override suspend fun insert(coffee: CoffeeIdentityEntity): Long {
            val id = (coffees.value.maxOfOrNull { it.id } ?: 0L) + 1
            coffees.value += coffee.copy(id = id)
            return id
        }
        override suspend fun update(coffee: CoffeeIdentityEntity) {
            coffees.value = coffees.value.map { if (it.id == coffee.id) coffee else it }
        }
        override suspend fun addBarcode(code: CoffeeBarcodeEntity) { barcodes += code }
        override suspend fun findByBarcode(code: String): List<CoffeeIdentityEntity> = coffees.value.filter { coffee ->
            barcodes.any { it.coffeeId == coffee.id && it.normalizedCode == code }
        }
    }
}
