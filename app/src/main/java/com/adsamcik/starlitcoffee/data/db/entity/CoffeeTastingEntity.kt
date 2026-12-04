package com.adsamcik.starlitcoffee.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "coffee_tastings")
data class CoffeeTastingEntity(
    @PrimaryKey val id: String,
    val coffeeName: String,
    val roaster: String?,
    val rating: Float?,
    val notes: String?,
    val loggedAt: Long,
)
