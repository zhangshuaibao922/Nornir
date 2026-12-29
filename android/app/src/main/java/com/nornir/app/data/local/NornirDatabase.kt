package com.nornir.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        EquipmentCategoryEntity::class,
        GymEquipmentEntity::class,
        WorkoutSetLogEntity::class,
        MealRecordEntity::class,
        ExpenseRecordEntity::class,
        MerchantCategoryRuleEntity::class,
        BodyMetricRecordEntity::class,
        WorkoutTemplateEntity::class,
        WorkoutSessionEntity::class,
        WeeklyPlanEntryEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class NornirDatabase : RoomDatabase() {
    abstract fun equipmentDao(): EquipmentDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun mealDao(): MealDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun bodyMetricDao(): BodyMetricDao
    abstract fun workoutTemplateDao(): WorkoutTemplateDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workout_set_logs ADD COLUMN phaseRaw TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE workout_set_logs ADD COLUMN inclinePercent REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE workout_set_logs ADD COLUMN speedKmh REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE workout_set_logs ADD COLUMN resistanceLevel INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE workout_set_logs ADD COLUMN distanceKm REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE workout_set_logs ADD COLUMN caloriesBurned REAL NOT NULL DEFAULT 0.0")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `body_metric_records` (
                        `id` TEXT NOT NULL,
                        `recordedAt` INTEGER NOT NULL,
                        `dayKey` TEXT NOT NULL,
                        `weightKg` REAL NOT NULL,
                        `bodyFatPercent` REAL NOT NULL,
                        `bodyFatRangeLabel` TEXT NOT NULL,
                        `bodyFatTierTitle` TEXT NOT NULL,
                        `estimationMethodRaw` TEXT NOT NULL,
                        `visualObservations` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `heightCm` REAL NOT NULL,
                        `waistCm` REAL NOT NULL,
                        `neckCm` REAL NOT NULL,
                        `hipCm` REAL NOT NULL,
                        `photoPath` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_body_metric_records_dayKey` ON `body_metric_records` (`dayKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_body_metric_records_recordedAt` ON `body_metric_records` (`recordedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workout_templates` (
                        `id` TEXT NOT NULL,
                        `remoteKey` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `symbolName` TEXT NOT NULL,
                        `colorToken` TEXT NOT NULL,
                        `itemsJson` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `isPreset` INTEGER NOT NULL,
                        `lastUsedAt` INTEGER,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_templates_remoteKey` ON `workout_templates` (`remoteKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_templates_sortOrder` ON `workout_templates` (`sortOrder`)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `workout_set_logs` ADD COLUMN `sessionId` TEXT")
                db.execSQL("ALTER TABLE `workout_set_logs` ADD COLUMN `sessionItemId` TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_set_logs_sessionId_sessionItemId_setIndex` ON `workout_set_logs` (`sessionId`, `sessionItemId`, `setIndex`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `workout_sessions` (
                        `id` TEXT NOT NULL,
                        `dayKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `templateKey` TEXT,
                        `statusRaw` TEXT NOT NULL,
                        `plannedItemsJson` TEXT NOT NULL,
                        `startedAt` INTEGER,
                        `endedAt` INTEGER,
                        `durationSeconds` INTEGER NOT NULL,
                        `restEndsAt` INTEGER,
                        `summaryNote` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sessions_dayKey` ON `workout_sessions` (`dayKey`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `weekly_plan_entries` (
                        `id` TEXT NOT NULL,
                        `weekStartKey` TEXT NOT NULL,
                        `weekday` INTEGER NOT NULL,
                        `repeatsWeekly` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `templateKey` TEXT,
                        `isRestDay` INTEGER NOT NULL,
                        `colorToken` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_weekly_plan_entries_weekday_weekStartKey` ON `weekly_plan_entries` (`weekday`, `weekStartKey`)")
            }
        }

        fun build(context: Context): NornirDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                NornirDatabase::class.java,
                "nornir.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
    }
}
