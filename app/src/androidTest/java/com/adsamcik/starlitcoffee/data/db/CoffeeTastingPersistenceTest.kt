package com.adsamcik.starlitcoffee.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.repository.CoffeeTastingRepository
import com.adsamcik.starlitcoffee.data.repository.CoffeeBagRepository
import com.adsamcik.starlitcoffee.data.repository.SavedCoffeeBagOwner
import com.adsamcik.starlitcoffee.data.repository.TransactionRunner
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoffeeTastingPersistenceTest {
    @Test
    fun concurrentPacksShareTheSavedCoffeeAndRetryDoesNotCreateStock() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val records = CoffeeTastingRepository(db.coffeeTastingDao())
            val bags = CoffeeBagRepository(
                db.coffeeBagDao(), db.coffeeIdentityDao(), TransactionRunner.room(db), db.coffeeTastingDao(),
            )
            val coffee = CoffeeTastingEntity(
                id = "saved-coffee", coffeeName = "Guji", roaster = null, rating = BrewRating.GOOD.storedValue,
                notes = "Peach and black tea", loggedAt = 123L,
            )
            records.save(coffee, isNew = true)
            val owner = SavedCoffeeBagOwner.Record(coffee.id)
            val first = CoffeeBagEntity(name = "Older form name", weightG = 250f, scanSessionId = "pack-1")
            val second = first.copy(weightG = 500f, scanSessionId = "pack-2")
            val ids = listOf(
                async { bags.insertBag(first, owner) },
                async { bags.insertBag(second, owner) },
            ).awaitAll()
            assertEquals(-1L, bags.insertBag(first, owner))

            val third = bags.insertBag(first.copy(scanSessionId = "pack-3"), SavedCoffeeBagOwner.Pack(ids.first()))
            val identity = db.coffeeIdentityDao().getAll().first().single()
            assertEquals(coffee.copy(coffeeId = identity.id), records.find(coffee.id))
            val packs = bags.getAllBags().first()
            assertEquals(setOf(1, 2, 3), packs.map { it.packNumber }.toSet())
            assertEquals(3, packs.size)
            assertTrue(packs.all { it.coffeeId == identity.id && it.name == coffee.coffeeName })
            assertEquals(500f, bags.getBagByIdOnce(ids[1])?.weightG)
            assertEquals(3, bags.getBagByIdOnce(third)?.packNumber)
            assertTrue(db.coffeeUsageDao().getAll().first().isEmpty())
            assertTrue(db.brewLogDao().getAll().first().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun tastingCanBeRatedEditedAndRemovedWithoutChangingBrewOrStockRecords() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val bag = CoffeeBagEntity(name = "Guji", roaster = "Sample Roastery", weightG = 250f)
            val bagId = db.coffeeBagDao().insert(bag)
            val tasting = CoffeeTastingEntity(
                id = "first-tasting",
                coffeeName = bag.name,
                roaster = bag.roaster,
                rating = BrewRating.GOOD.storedValue,
                notes = "Peach and black tea",
                loggedAt = 123L,
            )
            val repository = CoffeeTastingRepository(db.coffeeTastingDao())

            repository.save(tasting, isNew = true)
            repository.save(tasting.copy(loggedAt = 456L), isNew = true)
            assertEquals(listOf(tasting), repository.tastings.first())

            val corrected = tasting.copy(rating = null, notes = "Peach")
            repository.save(corrected, isNew = false)
            assertEquals(corrected, repository.find(tasting.id))

            repository.delete(tasting.id)
            assertTrue(repository.tastings.first().isEmpty())
            assertEquals(listOf(bag.copy(id = bagId)), db.coffeeBagDao().getAll().first())
            assertTrue(db.coffeeUsageDao().getAll().first().isEmpty())
            assertTrue(db.brewLogDao().getAll().first().isEmpty())
        } finally {
            db.close()
        }
    }
}
