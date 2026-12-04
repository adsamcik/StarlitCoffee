package com.adsamcik.starlitcoffee.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.data.model.BrewRating
import com.adsamcik.starlitcoffee.data.repository.CoffeeTastingRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoffeeTastingPersistenceTest {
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
