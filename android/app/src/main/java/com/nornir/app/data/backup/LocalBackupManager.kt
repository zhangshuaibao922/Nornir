package com.nornir.app.data.backup

import com.nornir.app.data.local.BodyMetricRecordEntity
import com.nornir.app.data.local.EquipmentCategoryEntity
import com.nornir.app.data.local.ExpenseRecordEntity
import com.nornir.app.data.local.GymEquipmentEntity
import com.nornir.app.data.local.MealRecordEntity
import com.nornir.app.data.local.MerchantCategoryRuleEntity
import com.nornir.app.data.local.NornirDatabase
import com.nornir.app.data.local.WeeklyPlanEntryEntity
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.local.WorkoutTemplateEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

@Serializable
data class NornirBackupPayload(
    val schemaVersion: Int = 3,
    val exportedAt: Long = System.currentTimeMillis(),
    val categories: List<EquipmentCategoryEntity> = emptyList(),
    val equipments: List<GymEquipmentEntity> = emptyList(),
    val workouts: List<WorkoutSetLogEntity> = emptyList(),
    val meals: List<MealRecordEntity> = emptyList(),
    val expenses: List<ExpenseRecordEntity> = emptyList(),
    val merchantRules: List<MerchantCategoryRuleEntity> = emptyList(),
    val bodyMetrics: List<BodyMetricRecordEntity> = emptyList(),
    val workoutTemplates: List<WorkoutTemplateEntity> = emptyList(),
    val workoutSessions: List<WorkoutSessionEntity> = emptyList(),
    val weeklyPlanEntries: List<WeeklyPlanEntryEntity> = emptyList()
)

data class BackupImportSummary(
    val workoutsCount: Int,
    val mealsCount: Int,
    val expensesCount: Int,
    val customEquipmentsCount: Int
)

/**
 * Local-first JSON backup & restore via Android Storage Access Framework (zero server cost,
 * never exports API keys).
 */
object LocalBackupManager {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportToStream(db: NornirDatabase, outputStream: OutputStream): NornirBackupPayload =
        withContext(Dispatchers.IO) {
            val payload = NornirBackupPayload(
                categories = db.equipmentDao().getAllCategories(),
                equipments = db.equipmentDao().getAllEquipments(),
                workouts = db.workoutDao().getAllLogs(),
                meals = db.mealDao().getAllMeals().map { it.copy(photoPath = null) },
                expenses = db.expenseDao().getAllExpenses(),
                merchantRules = db.expenseDao().getAllMerchantRules(),
                bodyMetrics = db.bodyMetricDao().getAllRecords().map { it.copy(photoPath = null) },
                workoutTemplates = db.workoutTemplateDao().getAllTemplates(),
                workoutSessions = db.workoutDao().getAllSessions(),
                weeklyPlanEntries = db.workoutDao().getAllWeeklyPlans()
            )
            outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(json.encodeToString(payload))
            }
            payload
        }

    fun decodePayload(rawJson: String): NornirBackupPayload =
        json.decodeFromString(rawJson)

    suspend fun importFromStream(db: NornirDatabase, inputStream: InputStream): BackupImportSummary =
        withContext(Dispatchers.IO) {
            val raw = inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val payload = decodePayload(raw)

            if (payload.categories.isNotEmpty()) {
                db.equipmentDao().insertCategoriesIgnore(payload.categories)
            }
            if (payload.equipments.isNotEmpty()) {
                db.equipmentDao().insertEquipmentsIgnore(payload.equipments)
            }
            if (payload.workouts.isNotEmpty()) {
                db.workoutDao().insertLogs(payload.workouts)
            }
            if (payload.meals.isNotEmpty()) {
                db.mealDao().upsertMeals(payload.meals)
            }
            if (payload.expenses.isNotEmpty()) {
                db.expenseDao().upsertExpenses(payload.expenses)
            }
            if (payload.merchantRules.isNotEmpty()) {
                db.expenseDao().upsertMerchantRules(payload.merchantRules)
            }
            if (payload.bodyMetrics.isNotEmpty()) {
                db.bodyMetricDao().upsertRecords(payload.bodyMetrics)
            }
            if (payload.workoutTemplates.isNotEmpty()) {
                db.workoutTemplateDao().insertTemplatesIgnore(payload.workoutTemplates)
            }
            if (payload.workoutSessions.isNotEmpty()) {
                db.workoutDao().upsertSessions(payload.workoutSessions)
            }
            if (payload.weeklyPlanEntries.isNotEmpty()) {
                db.workoutDao().upsertWeeklyPlans(payload.weeklyPlanEntries)
            }

            BackupImportSummary(
                workoutsCount = payload.workouts.size,
                mealsCount = payload.meals.size,
                expensesCount = payload.expenses.size,
                customEquipmentsCount = payload.equipments.count { it.isCustom }
            )
        }
}
