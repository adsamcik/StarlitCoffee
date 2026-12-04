package com.adsamcik.starlitcoffee.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.adsamcik.starlitcoffee.data.db.entity.CoffeeTastingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CoffeeTastingDao {
    @Query("SELECT * FROM coffee_tastings ORDER BY loggedAt DESC, id DESC")
    fun observeAll(): Flow<List<CoffeeTastingEntity>>

    @Query("SELECT * FROM coffee_tastings WHERE id = :id")
    suspend fun find(id: String): CoffeeTastingEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tasting: CoffeeTastingEntity): Long

    @Update
    suspend fun update(tasting: CoffeeTastingEntity): Int

    @Query("UPDATE coffee_tastings SET coffeeId = :coffeeId WHERE id = :id")
    suspend fun linkCoffee(id: String, coffeeId: Long): Int

    @Query("DELETE FROM coffee_tastings WHERE id = :id")
    suspend fun delete(id: String)
}
