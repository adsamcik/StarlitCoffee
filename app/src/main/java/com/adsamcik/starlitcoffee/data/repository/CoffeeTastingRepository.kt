package com.adsamcik.starlitcoffee.data.repository

import com.adsamcik.starlitcoffee.data.db.dao.CoffeeTastingDao
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity

internal class CoffeeTastingRepository(private val dao: CoffeeTastingDao) {
    val tastings = dao.observeAll()

    suspend fun find(id: String): CoffeeTastingEntity? = dao.find(id)

    suspend fun save(tasting: CoffeeTastingEntity, isNew: Boolean) {
        require(tasting.coffeeName.isNotBlank())
        if (isNew) {
            if (dao.insert(tasting) == -1L) {
                // A restored editor can repeat a submission that already committed.
                val saved = dao.find(tasting.id)
                check(saved?.copy(loggedAt = tasting.loggedAt) == tasting)
            }
        } else {
            check(dao.update(tasting) == 1)
        }
    }

    suspend fun delete(id: String) = dao.delete(id)
}
