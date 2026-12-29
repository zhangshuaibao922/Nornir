package com.nornir.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface EquipmentDao {
    @Query("SELECT * FROM equipment_categories ORDER BY sortOrder ASC, name ASC")
    fun observeCategories(): Flow<List<EquipmentCategoryEntity>>

    @Query("SELECT * FROM equipment_categories ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllCategories(): List<EquipmentCategoryEntity>

    @Query("SELECT * FROM gym_equipments ORDER BY sortOrder ASC, name ASC")
    fun observeEquipments(): Flow<List<GymEquipmentEntity>>

    @Query("SELECT * FROM gym_equipments ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllEquipments(): List<GymEquipmentEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategoriesIgnore(categories: List<EquipmentCategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEquipmentsIgnore(equipments: List<GymEquipmentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategory(category: EquipmentCategoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEquipment(equipment: GymEquipmentEntity)

    @Update
    suspend fun updateEquipment(equipment: GymEquipmentEntity)

    @Delete
    suspend fun deleteEquipment(equipment: GymEquipmentEntity)

    @Query("UPDATE gym_equipments SET lastUsedAt = :usedAt WHERE remoteKey = :remoteKey")
    suspend fun markEquipmentUsed(remoteKey: String, usedAt: Long)

    @Query("UPDATE gym_equipments SET isArchived = :archived, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEquipmentArchived(id: String, archived: Boolean, updatedAt: Long = System.currentTimeMillis())
}

@Dao
interface WorkoutDao {
    @Query("SELECT * FROM workout_set_logs ORDER BY performedAt DESC")
    fun observeAllLogs(): Flow<List<WorkoutSetLogEntity>>

    @Query("SELECT * FROM workout_set_logs WHERE dayKey = :dayKey ORDER BY performedAt ASC")
    suspend fun getLogsForDay(dayKey: String): List<WorkoutSetLogEntity>

    @Query("SELECT * FROM workout_set_logs ORDER BY performedAt DESC")
    suspend fun getAllLogs(): List<WorkoutSetLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: WorkoutSetLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLogs(logs: List<WorkoutSetLogEntity>)

    @Delete
    suspend fun deleteLog(log: WorkoutSetLogEntity)

    @Query("DELETE FROM workout_set_logs WHERE sessionId = :sessionId AND sessionItemId = :sessionItemId")
    suspend fun deleteLogsForSessionItem(sessionId: String, sessionItemId: String)

    @Query("SELECT * FROM workout_sessions ORDER BY updatedAt DESC")
    fun observeAllSessions(): Flow<List<WorkoutSessionEntity>>

    @Query("SELECT * FROM workout_sessions ORDER BY updatedAt DESC")
    suspend fun getAllSessions(): List<WorkoutSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: WorkoutSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessions(sessions: List<WorkoutSessionEntity>)

    @Delete
    suspend fun deleteSession(session: WorkoutSessionEntity)

    @Query("SELECT * FROM weekly_plan_entries ORDER BY updatedAt DESC")
    fun observeAllWeeklyPlans(): Flow<List<WeeklyPlanEntryEntity>>

    @Query("SELECT * FROM weekly_plan_entries ORDER BY updatedAt DESC")
    suspend fun getAllWeeklyPlans(): List<WeeklyPlanEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeeklyPlan(entry: WeeklyPlanEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeeklyPlans(entries: List<WeeklyPlanEntryEntity>)

    @Query("DELETE FROM weekly_plan_entries WHERE repeatsWeekly = 0 AND weekStartKey = :weekStartKey AND weekday = :weekday")
    suspend fun deleteSingleWeekOverrides(weekStartKey: String, weekday: Int)

    @Delete
    suspend fun deleteWeeklyPlan(entry: WeeklyPlanEntryEntity)
}

@Dao
interface MealDao {
    @Query("SELECT * FROM meal_records ORDER BY occurredAt DESC")
    fun observeAllMeals(): Flow<List<MealRecordEntity>>

    @Query("SELECT * FROM meal_records ORDER BY occurredAt DESC")
    suspend fun getAllMeals(): List<MealRecordEntity>

    @Query("SELECT * FROM meal_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MealRecordEntity?

    @Query("SELECT * FROM meal_records WHERE barcode = :barcode AND barcode != '' ORDER BY occurredAt DESC LIMIT 1")
    suspend fun findLatestByBarcode(barcode: String): MealRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeal(meal: MealRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeals(meals: List<MealRecordEntity>)

    @Delete
    suspend fun deleteMeal(meal: MealRecordEntity)
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expense_records ORDER BY occurredAt DESC")
    fun observeAllExpenses(): Flow<List<ExpenseRecordEntity>>

    @Query("SELECT * FROM expense_records ORDER BY occurredAt DESC")
    suspend fun getAllExpenses(): List<ExpenseRecordEntity>

    @Query("SELECT * FROM expense_records WHERE dedupFingerprint = :fingerprint LIMIT 1")
    suspend fun findByFingerprint(fingerprint: String): ExpenseRecordEntity?

    @Query("SELECT * FROM expense_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ExpenseRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpense(expense: ExpenseRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpenses(expenses: List<ExpenseRecordEntity>)

    @Query("DELETE FROM expense_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Delete
    suspend fun deleteExpense(expense: ExpenseRecordEntity)

    @Query("SELECT * FROM merchant_category_rules WHERE normalizedMerchant = :normalized LIMIT 1")
    suspend fun findMerchantRule(normalized: String): MerchantCategoryRuleEntity?

    @Query("SELECT * FROM merchant_category_rules")
    suspend fun getAllMerchantRules(): List<MerchantCategoryRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMerchantRule(rule: MerchantCategoryRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMerchantRules(rules: List<MerchantCategoryRuleEntity>)
}

@Dao
interface BodyMetricDao {
    @Query("SELECT * FROM body_metric_records ORDER BY recordedAt DESC")
    fun observeAllRecords(): Flow<List<BodyMetricRecordEntity>>

    @Query("SELECT * FROM body_metric_records ORDER BY recordedAt DESC")
    suspend fun getAllRecords(): List<BodyMetricRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecord(record: BodyMetricRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecords(records: List<BodyMetricRecordEntity>)

    @Delete
    suspend fun deleteRecord(record: BodyMetricRecordEntity)
}

@Dao
interface WorkoutTemplateDao {
    @Query("SELECT * FROM workout_templates ORDER BY sortOrder ASC, name ASC")
    fun observeAllTemplates(): Flow<List<WorkoutTemplateEntity>>

    @Query("SELECT * FROM workout_templates ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllTemplates(): List<WorkoutTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTemplatesIgnore(templates: List<WorkoutTemplateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: WorkoutTemplateEntity)

    @Query("UPDATE workout_templates SET lastUsedAt = :usedAt WHERE id = :id")
    suspend fun markTemplateUsed(id: String, usedAt: Long)

    @Delete
    suspend fun deleteTemplate(template: WorkoutTemplateEntity)
}
