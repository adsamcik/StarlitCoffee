package com.adsamcik.starlitcoffee.ui.screen

import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeIdentityEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class CoffeeCollectionTest {
    @Test
    fun coffeeGroupsItsPacksAndFeedbackWhileANameAloneRemainsVisible() {
        val open = CoffeeBagEntity(
            id = 1, coffeeId = 8, name = "Karatu", roaster = "Sample Roastery", status = "OPEN", createdAt = 10,
        )
        val finished = open.copy(id = 2, packNumber = 2, status = "FINISHED", createdAt = 5)
        val oldFeedback = record("old", " karatu ", "sample roastery", 11)
        val linkedFeedback = record("linked", "Former name", null, 12).copy(coffeeId = 8)
        val onlyName = record("name", "Limu", null, 13)

        val identity = CoffeeIdentityEntity(id = 8, name = "Karatu Reserve", roaster = open.roaster)
        val coffees = buildCoffeeCollection(
            listOf(open, finished),
            listOf(oldFeedback, onlyName, linkedFeedback),
            listOf(identity),
        )

        assertEquals(2, coffees.size)
        assertEquals(listOf(onlyName), coffees[0].records)
        assertEquals(emptyList<CoffeeBagEntity>(), coffees[0].packs)
        assertEquals(listOf(open, finished), coffees[1].packs)
        assertEquals(listOf(linkedFeedback, oldFeedback), coffees[1].records)
        assertEquals(identity, coffees[1].identity)
    }

    @Test
    fun ambiguousAndOrphanedRecordsStayIndividuallyAccessible() {
        val first = CoffeeBagEntity(id = 1, coffeeId = 8, name = "Karatu", roaster = "Sample Roastery")
        val second = first.copy(id = 2, coffeeId = 9)
        val ambiguous = record("ambiguous", first.name, first.roaster, 11)
        val orphan = ambiguous.copy(id = "orphan", coffeeId = 10)

        val coffees = buildCoffeeCollection(listOf(first, second), listOf(ambiguous, orphan))

        assertEquals(4, coffees.size)
        assertEquals(setOf(ambiguous, orphan), coffees.filter { it.packs.isEmpty() }.map { it.records.single() }.toSet())
    }

    private fun record(id: String, name: String, roaster: String?, loggedAt: Long) =
        CoffeeTastingEntity(id, name, roaster, rating = null, notes = null, loggedAt = loggedAt)
}
