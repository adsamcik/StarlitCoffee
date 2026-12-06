package com.adsamcik.starlitcoffee.ui.screen

import com.adsamcik.starlitcoffee.data.db.entity.BrewLogEntity

import com.adsamcik.starlitcoffee.data.db.entity.CoffeeBagEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeIdentityEntity
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import com.adsamcik.starlitcoffee.ui.component.DecafFilter

internal data class CoffeeCollectionEntry(
    val key: String,
    val packs: List<CoffeeBagEntity>,
    val records: List<CoffeeTastingEntity>,
    val identity: CoffeeIdentityEntity?,
) {
    val latestActivity: Long
        get() = maxOf(
            packs.maxOfOrNull { it.createdAt } ?: 0L,
            records.firstOrNull()?.loggedAt ?: 0L,
        )

    fun matches(filter: DecafFilter): Boolean =
        filter == DecafFilter.ALL || packs.any { filter.matches(it.decafStatus) }
}

internal fun buildCoffeeCollection(
    bags: List<CoffeeBagEntity>,
    records: List<CoffeeTastingEntity>,
    identities: List<CoffeeIdentityEntity> = emptyList(),
): List<CoffeeCollectionEntry> {
    val identitiesById = identities.associateBy { it.id }
    val packsByCoffee = bags.groupBy { bag ->
        bag.coffeeId?.let { "coffee_$it" } ?: "bag_${bag.id}"
    }
    // Older entries have no ID. Only an unambiguous name and roaster can
    // place them alongside a bag, and the original record stays editable.
    val coffeeByLabel = mutableMapOf<Pair<String, String>, MutableSet<String>>()
    for ((key, packs) in packsByCoffee) {
        val identity = packs.first().coffeeId?.let(identitiesById::get)
        identity?.let {
            matchingCoffeeLabel(it.name, it.roaster)?.let { label ->
                coffeeByLabel.getOrPut(label, ::mutableSetOf).add(key)
            }
        }
        for (pack in packs) {
            matchingCoffeeLabel(pack.name, pack.roaster)?.let { label ->
                coffeeByLabel.getOrPut(label, ::mutableSetOf).add(key)
            }
        }
    }
    val recordsByCoffee = records.sortedByDescending { it.loggedAt }.groupBy { record ->
        val matchedCoffee = if (record.coffeeId != null) {
            "coffee_${record.coffeeId}".takeIf { it in packsByCoffee }
        } else {
            matchingCoffeeLabel(record.coffeeName, record.roaster)
                ?.let { coffeeByLabel[it]?.singleOrNull() }
        }
        matchedCoffee ?: "record_${record.id}"
    }
    return (packsByCoffee.keys + recordsByCoffee.keys).map { key ->
        val packs = packsByCoffee[key].orEmpty()
        val identity = packs.firstOrNull()?.coffeeId?.let(identitiesById::get)
        CoffeeCollectionEntry(key, packs, recordsByCoffee[key].orEmpty(), identity)
    }.sortedByDescending { it.latestActivity }
}

private fun matchingCoffeeLabel(name: String, roaster: String?): Pair<String, String>? =
    roaster?.trim()?.takeIf(String::isNotEmpty)?.let { name.trim().lowercase() to it.lowercase() }

internal fun latestCoffeeBrew(packs: List<CoffeeBagEntity>, brews: List<BrewLogEntity>): BrewLogEntity? {
    val packIds = packs.mapTo(hashSetOf()) { it.id }
    return brews.asSequence()
        .filter { it.coffeeBagId in packIds }
        .maxWithOrNull(compareBy(BrewLogEntity::createdAt, BrewLogEntity::id))
}
