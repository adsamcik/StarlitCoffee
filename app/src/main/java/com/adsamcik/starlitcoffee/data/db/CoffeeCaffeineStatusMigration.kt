package com.adsamcik.starlitcoffee.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Legacy false also meant unspecified. Only a legacy positive value is distinguishable. */
internal object CoffeeCaffeineStatusMigration : Migration(21, 22) {
    override fun migrate(db: SupportSQLiteDatabase) {
        listOf("coffee_bags", "coffee_identities").forEach { table ->
            db.execSQL("ALTER TABLE $table ADD COLUMN decafStatusKnown INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE $table SET decafStatusKnown = 1 WHERE isDecaf = 1")
        }
    }
}
