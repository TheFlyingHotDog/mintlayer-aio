package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackedWalletEntity::class,
        DiscoveredVenueEntity::class,
        SeenDexOrderEntity::class
    ],
    version = 5,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun trackedWalletDao(): TrackedWalletDao
    abstract fun discoveredVenueDao(): DiscoveredVenueDao
    abstract fun seenDexOrderDao(): SeenDexOrderDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tracked_wallets` (
                        `address` TEXT NOT NULL,
                        `nickname` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `alertOnWithdrawal` INTEGER NOT NULL,
                        `alertOnTrade` INTEGER NOT NULL,
                        `minAlertAmount` REAL NOT NULL,
                        `savedTimestamp` INTEGER NOT NULL,
                        `lastActiveTimestamp` INTEGER NOT NULL,
                        `cachedBalance` REAL NOT NULL,
                        PRIMARY KEY(`address`)
                    )
                    """.trimIndent()
                )
                val existingColumns = HashSet<String>()
                db.query("PRAGMA table_info(`tracked_wallets`)").use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIdx >= 0) {
                            existingColumns.add(cursor.getString(nameIdx).lowercase())
                        }
                    }
                }
                val requiredColumns = listOf(
                    "nickname" to "TEXT NOT NULL DEFAULT ''",
                    "category" to "TEXT NOT NULL DEFAULT 'Personal'",
                    "notes" to "TEXT NOT NULL DEFAULT ''",
                    "alertOnWithdrawal" to "INTEGER NOT NULL DEFAULT 1",
                    "alertOnTrade" to "INTEGER NOT NULL DEFAULT 1",
                    "minAlertAmount" to "REAL NOT NULL DEFAULT 5000.0",
                    "savedTimestamp" to "INTEGER NOT NULL DEFAULT 0",
                    "lastActiveTimestamp" to "INTEGER NOT NULL DEFAULT 0",
                    "cachedBalance" to "REAL NOT NULL DEFAULT 0.0"
                )
                for ((colName, colDef) in requiredColumns) {
                    if (colName.lowercase() !in existingColumns) {
                        db.execSQL("ALTER TABLE `tracked_wallets` ADD COLUMN `$colName` $colDef")
                    }
                }
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `discovered_venues` (
                        `venueId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `shortCode` TEXT NOT NULL,
                        `venueKind` TEXT NOT NULL,
                        `pairLabel` TEXT NOT NULL,
                        `mappedExchangeName` TEXT,
                        `colorHex` INTEGER NOT NULL,
                        `lastPriceUsd` REAL NOT NULL,
                        `volume24hUsd` REAL NOT NULL,
                        `liquidityUsd` REAL NOT NULL,
                        `spreadPct` REAL NOT NULL,
                        `sourceLabel` TEXT NOT NULL,
                        `tradeUrl` TEXT NOT NULL,
                        `firstDiscoveredAtMs` INTEGER NOT NULL,
                        `lastSeenAtMs` INTEGER NOT NULL,
                        `listingAlertSent` INTEGER NOT NULL,
                        PRIMARY KEY(`venueId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `seen_dex_orders` (
                        `orderKey` TEXT NOT NULL,
                        `orderIdBech32` TEXT NOT NULL,
                        `giveAssetSymbol` TEXT NOT NULL,
                        `askAssetSymbol` TEXT NOT NULL,
                        `giveAmount` REAL NOT NULL,
                        `askAmount` REAL NOT NULL,
                        `initiallyGivenAmount` REAL NOT NULL,
                        `initiallyAskedAmount` REAL NOT NULL,
                        `htlcState` TEXT NOT NULL,
                        `firstSeenAtMs` INTEGER NOT NULL,
                        `lastUpdatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`orderKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val existingColumns = HashSet<String>()
                db.query("PRAGMA table_info(`tracked_wallets`)").use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIdx >= 0) {
                            existingColumns.add(cursor.getString(nameIdx).lowercase())
                        }
                    }
                }
                if ("ispinned" !in existingColumns) {
                    db.execSQL("ALTER TABLE `tracked_wallets` ADD COLUMN `isPinned` INTEGER NOT NULL DEFAULT 0")
                }
                if ("pinnedtimestamp" !in existingColumns) {
                    db.execSQL("ALTER TABLE `tracked_wallets` ADD COLUMN `pinnedTimestamp` INTEGER NOT NULL DEFAULT 0")
                }
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5
        )

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val isRobolectric = android.os.Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
                val instance = if (isRobolectric) {
                    Room.inMemoryDatabaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java
                    )
                        .allowMainThreadQueries()
                        .build()
                } else {
                    Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        "mintlayer_surveillance.db"
                    )
                        .addMigrations(*ALL_MIGRATIONS)
                        .build()
                }
                INSTANCE = instance
                instance
            }
        }
    }
}

