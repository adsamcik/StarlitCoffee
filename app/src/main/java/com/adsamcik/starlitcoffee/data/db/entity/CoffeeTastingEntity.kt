package com.adsamcik.starlitcoffee.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "coffee_tastings",
    indices = [Index("coffeeId")],
    foreignKeys = [ForeignKey(
        entity = CoffeeIdentityEntity::class,
        parentColumns = ["id"],
        childColumns = ["coffeeId"],
        onDelete = ForeignKey.SET_NULL,
    )],
)
data class CoffeeTastingEntity(
    @PrimaryKey val id: String,
    val coffeeName: String,
    val roaster: String?,
    val rating: Float?,
    val notes: String?,
    val loggedAt: Long,
    val coffeeId: Long? = null,
)
