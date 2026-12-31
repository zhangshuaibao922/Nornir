package com.nornir.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.L10n
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private val nornirEntityJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
@Entity(
    tableName = "equipment_categories",
    indices = [Index(value = ["remoteKey"], unique = true), Index(value = ["sortOrder"])]
)
data class EquipmentCategoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val remoteKey: String,
    val name: String,
    val englishName: String = "",
    val symbolName: String = "dumbbell.fill",
    val colorToken: String = "mint",
    val sortOrder: Int = 0,
    val isCustom: Boolean = false,
    val isArchived: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isStrengthCategory: Boolean
        get() = remoteKey != "cat-warmup" && remoteKey != "cat-cardio" && remoteKey != "cat-stretch"

    val localizedName: String
        get() = com.nornir.app.domain.L10n.categoryName(remoteKey, name)
}

@Serializable
@Entity(
    tableName = "gym_equipments",
    indices = [
        Index(value = ["remoteKey"], unique = true),
        Index(value = ["categoryKey"]),
        Index(value = ["sortOrder"])
    ]
)
data class GymEquipmentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val remoteKey: String,
    val categoryKey: String,
    val name: String,
    val aliases: String = "",
    val symbolName: String = "dumbbell.fill",
    val defaultUnit: String = "kg",
    val defaultIncrement: Double = 2.5,
    val isBodyweight: Boolean = false,
    val sortOrder: Int = 0,
    val isCustom: Boolean = false,
    val isArchived: Boolean = false,
    val lastUsedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val localizedName: String
        get() = com.nornir.app.domain.L10n.equipmentName(remoteKey, name)
}

@Serializable
@Entity(
    tableName = "workout_set_logs",
    indices = [
        Index(value = ["dayKey"]),
        Index(value = ["equipmentKey"]),
        Index(value = ["performedAt"]),
        Index(value = ["sessionId", "sessionItemId", "setIndex"])
    ]
)
data class WorkoutSetLogEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val dayKey: String,
    val performedAt: Long = System.currentTimeMillis(),
    val equipmentKey: String,
    val equipmentNameSnapshot: String,
    val categoryKeySnapshot: String,
    @ColumnInfo(defaultValue = "") val phaseRaw: String = "",
    val setIndex: Int = 1,
    val weight: Double = 0.0,
    val unit: String = "kg",
    val reps: Int = 10,
    val note: String = "",
    val isPR: Boolean = false,
    val calendarEventId: String = "",
    @ColumnInfo(defaultValue = "0.0") val inclinePercent: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0") val speedKmh: Double = 0.0,
    @ColumnInfo(defaultValue = "0") val resistanceLevel: Int = 0,
    @ColumnInfo(defaultValue = "0.0") val distanceKm: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0") val caloriesBurned: Double = 0.0,
    val sessionId: String? = null,
    val sessionItemId: String? = null
) {
    /**
     * Resolves explicit phase or safely infers phase for legacy v1 records with empty [phaseRaw].
     */
    val phase: WorkoutPhase
        get() {
            WorkoutPhase.fromRaw(phaseRaw)?.let { return it }
            return when {
                categoryKeySnapshot == "cat-warmup" -> WorkoutPhase.WARMUP
                categoryKeySnapshot == "cat-stretch" -> WorkoutPhase.STRETCH
                categoryKeySnapshot == "cat-cardio" || unit == "min" -> WorkoutPhase.CARDIO
                else -> WorkoutPhase.STRENGTH
            }
        }

    val durationMinutes: Double
        get() = if (unit == "min") weight.coerceAtLeast(0.0) else 0.0

    val localizedEquipmentName: String
        get() = com.nornir.app.domain.L10n.equipmentName(equipmentKey, equipmentNameSnapshot)

    val cardioMetricsTags: List<String>
        get() {
            val spec = com.nornir.app.domain.CardioEquipmentSpec.resolve(equipmentKey, equipmentNameSnapshot)
            return buildList {
                if (inclinePercent > 0.0) add("坡度 ${cleanNumber(inclinePercent)}%")
                if (speedKmh > 0.0) add("速度 ${cleanNumber(speedKmh)}")
                if (resistanceLevel > 0) add("${spec.resistanceTagPrefix}$resistanceLevel 档")
                if (distanceKm > 0.0) add("${cleanNumber(distanceKm)} km")
                if (caloriesBurned > 0.0) add("${caloriesBurned.roundToInt()} kcal")
            }
        }

    val formattedWeight: String
        get() = when {
            unit == "min" && weight <= 0.0 -> "已打卡"
            unit == "min" -> "${cleanNumber(weight)} 分钟"
            weight <= 0.0 -> "自重"
            else -> "${cleanNumber(weight)} $unit"
        }

    val formattedSummary: String
        get() = when {
            unit == "min" -> {
                val base = if (weight <= 0.0) "已打卡" else "${cleanNumber(weight)} 分钟"
                val extras = cardioMetricsTags
                if (extras.isEmpty()) base else (listOf(base) + extras).joinToString(" · ")
            }
            weight <= 0.0 -> "自重 × ${reps}次"
            else -> "${cleanNumber(weight)}$unit × $reps"
        }

    val volumeInKg: Double
        get() {
            if (phase != WorkoutPhase.STRENGTH || weight <= 0.0) return 0.0
            val r = reps.coerceAtLeast(1)
            return when (unit.lowercase(Locale.US)) {
                "kg" -> weight * r
                "lb" -> weight * 0.45359237 * r
                else -> 0.0
            }
        }

    fun matchesEquipment(remoteKey: String, name: String): Boolean {
        if (equipmentKey == remoteKey) return true
        val target = name.trim()
        if (target.isEmpty()) return false
        return equipmentNameSnapshot
            .split("·")
            .map { it.trim() }
            .any { it.equals(target, ignoreCase = true) }
    }

    companion object {
        fun cleanNumber(value: Double): String {
            return if (value % 1.0 == 0.0) {
                value.toInt().toString()
            } else {
                String.format(Locale.US, "%.1f", value)
            }
        }
    }
}

@Serializable
@Entity(
    tableName = "meal_records",
    indices = [Index(value = ["dayKey"]), Index(value = ["occurredAt"])]
)
data class MealRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val occurredAt: Long = System.currentTimeMillis(),
    val dayKey: String = DayKeyFormatter.dayKey(occurredAt),
    val mealTypeRaw: String = MealType.LUNCH.rawValue,
    val title: String = "",
    val statusRaw: String = MealAnalysisStatus.COMPLETED.rawValue,
    val baseCalories: Double = 0.0,
    val baseProtein: Double = 0.0,
    val baseCarbs: Double = 0.0,
    val baseFat: Double = 0.0,
    val portionMultiplier: Double = 1.0,
    val itemsJson: String = "[]",
    val aiSummary: String = "",
    val confidenceNote: String = "",
    val barcode: String = "",
    val syncedToHealthConnect: Boolean = false,
    val photoPath: String? = null
) {
    val mealType: MealType get() = MealType.fromRaw(mealTypeRaw)
    val status: MealAnalysisStatus get() = MealAnalysisStatus.fromRaw(statusRaw)

    val effectiveCalories: Double get() = baseCalories * portionMultiplier
    val effectiveProtein: Double get() = baseProtein * portionMultiplier
    val effectiveCarbs: Double get() = baseCarbs * portionMultiplier
    val effectiveFat: Double get() = baseFat * portionMultiplier

    fun decodedItems(): List<MealFoodItem> =
        runCatching { nornirEntityJson.decodeFromString<List<MealFoodItem>>(itemsJson) }
            .getOrDefault(emptyList())

    fun withItems(newItems: List<MealFoodItem>): MealRecordEntity {
        val encoded = nornirEntityJson.encodeToString(newItems)
        return if (newItems.isEmpty()) {
            copy(itemsJson = encoded)
        } else {
            copy(
                itemsJson = encoded,
                baseCalories = newItems.sumOf { it.calories },
                baseProtein = newItems.sumOf { it.proteinGrams },
                baseCarbs = newItems.sumOf { it.carbsGrams },
                baseFat = newItems.sumOf { it.fatGrams }
            )
        }
    }

    companion object {
        fun encodeItems(items: List<MealFoodItem>): String =
            nornirEntityJson.encodeToString(items)
    }
}

@Serializable
@Entity(
    tableName = "expense_records",
    indices = [
        Index(value = ["dayKey"]),
        Index(value = ["occurredAt"]),
        Index(value = ["dedupFingerprint"])
    ]
)
data class ExpenseRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val amount: Double,
    val isIncome: Boolean = false,
    val merchant: String,
    val categoryRaw: String = ExpenseCategory.DINING.rawValue,
    val sourceRaw: String = PaymentSource.MANUAL.rawValue,
    val occurredAt: Long = System.currentTimeMillis(),
    val dayKey: String = DayKeyFormatter.dayKey(occurredAt),
    val note: String = "",
    val rawSnippet: String = "",
    val dedupFingerprint: String = ""
) {
    val category: ExpenseCategory get() = ExpenseCategory.fromRaw(categoryRaw)
    val source: PaymentSource get() = PaymentSource.fromRaw(sourceRaw)
    val normalizedAmount: Double get() = abs(amount)
}

@Serializable
@Entity(
    tableName = "merchant_category_rules",
    indices = [Index(value = ["normalizedMerchant"], unique = true)]
)
data class MerchantCategoryRuleEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val normalizedMerchant: String,
    val categoryRaw: String = ExpenseCategory.OTHER.rawValue,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val category: ExpenseCategory get() = ExpenseCategory.fromRaw(categoryRaw)
}

@Serializable
@Entity(
    tableName = "body_metric_records",
    indices = [Index(value = ["dayKey"]), Index(value = ["recordedAt"])]
)
data class BodyMetricRecordEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val recordedAt: Long = System.currentTimeMillis(),
    val dayKey: String = DayKeyFormatter.dayKey(recordedAt),
    val weightKg: Double = 0.0,
    val bodyFatPercent: Double = 0.0,
    val bodyFatRangeLabel: String = "",
    val bodyFatTierTitle: String = "",
    val estimationMethodRaw: String = BodyFatEstimationMethod.MANUAL.rawValue,
    val visualObservations: String = "",
    val note: String = "",
    val heightCm: Double = 0.0,
    val waistCm: Double = 0.0,
    val neckCm: Double = 0.0,
    val hipCm: Double = 0.0,
    val photoPath: String? = null
) {
    val estimationMethod: BodyFatEstimationMethod
        get() = BodyFatEstimationMethod.fromRaw(estimationMethodRaw)

    val hasWeight: Boolean get() = weightKg > 0.0
    val hasBodyFat: Boolean get() = bodyFatPercent > 0.0

    fun displayWeight(unit: String): Double = if (unit == "jin") weightKg * 2.0 else weightKg

    fun formattedWeight(unit: String): String {
        if (weightKg <= 0.0) return "—"
        val suffix = if (unit == "jin") "斤" else "kg"
        return "${weightText(displayWeight(unit))} $suffix"
    }

    val formattedBodyFat: String
        get() = if (bodyFatPercent <= 0.0) "—" else String.format(Locale.US, "%.1f%%", bodyFatPercent)

    companion object {
        fun weightText(value: Double): String = String.format(Locale.US, "%.2f", value).removeSuffix("0")
    }
}

@Serializable
@Entity(
    tableName = "workout_templates",
    indices = [Index(value = ["remoteKey"], unique = true), Index(value = ["sortOrder"])]
)
data class WorkoutTemplateEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val remoteKey: String = "tpl-${UUID.randomUUID().toString().take(8)}",
    val name: String,
    val subtitle: String = "",
    val symbolName: String = "dumbbell.fill",
    val colorToken: String = "mint",
    val itemsJson: String = "[]",
    val sortOrder: Int = 0,
    val isPreset: Boolean = false,
    val lastUsedAt: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun decodedItems(): List<WorkoutTemplateItem> =
        runCatching { nornirEntityJson.decodeFromString<List<WorkoutTemplateItem>>(itemsJson) }
            .getOrDefault(emptyList())

    companion object {
        fun encodeItems(items: List<WorkoutTemplateItem>): String =
            nornirEntityJson.encodeToString(items)
    }
}

enum class WorkoutSessionStatus(val rawValue: String) {
    PLANNED("planned"),
    IN_PROGRESS("inProgress"),
    COMPLETED("completed");

    companion object {
        fun fromRaw(raw: String?): WorkoutSessionStatus =
            entries.firstOrNull { it.rawValue == raw } ?: PLANNED
    }
}

@Serializable
data class WorkoutSessionRow(
    val weight: Double = 0.0,
    val reps: Int = 10
)

@Serializable
data class WorkoutSessionItem(
    val id: String = UUID.randomUUID().toString(),
    val equipmentKey: String,
    val equipmentName: String,
    val categoryKey: String,
    val phaseRaw: String = WorkoutPhase.STRENGTH.rawValue,
    val unit: String = "kg",
    val rows: List<WorkoutSessionRow> = emptyList()
) {
    val phase: WorkoutPhase
        get() = WorkoutPhase.fromRaw(phaseRaw) ?: WorkoutPhase.defaultPhase(categoryKey)

    val isTimed: Boolean
        get() = unit == "min" || phase != WorkoutPhase.STRENGTH

    val targetSetsCount: Int
        get() = rows.size.coerceAtLeast(1)

    val targetMinutes: Double
        get() = rows.firstOrNull()?.weight ?: 0.0

    val compactTargetLabel: String
        get() {
            if (isTimed) return if (targetMinutes > 0.0) {
                "${targetMinutes.toBigDecimal().stripTrailingZeros().toPlainString()} ${L10n.pick("分钟", "分鐘", "min", "分")}"
            } else L10n.pick("打卡", "打卡", "Check in", "記録")
            val first = rows.firstOrNull() ?: return "—"
            val sets = "${rows.size} ${L10n.pick("组", "組", if (rows.size == 1) "set" else "sets", "セット")}"
            if (rows.any { it != first }) return sets
            val load = if (first.weight > 0.0) "${first.weight.toBigDecimal().stripTrailingZeros().toPlainString()} $unit · " else ""
            return "$load$sets × ${first.reps} ${L10n.pick("次", "次", "reps", "回")}"
        }
}

@Serializable
@Entity(
    tableName = "workout_sessions",
    indices = [Index(value = ["dayKey"])]
)
data class WorkoutSessionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val dayKey: String,
    val title: String = "",
    val templateKey: String? = null,
    val statusRaw: String = WorkoutSessionStatus.PLANNED.rawValue,
    val plannedItemsJson: String = "[]",
    val startedAt: Long? = null,
    val endedAt: Long? = null,
    val durationSeconds: Int = 0,
    val restEndsAt: Long? = null,
    val summaryNote: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    val status: WorkoutSessionStatus
        get() = WorkoutSessionStatus.fromRaw(statusRaw)

    fun decodedItems(): List<WorkoutSessionItem> =
        runCatching { nornirEntityJson.decodeFromString<List<WorkoutSessionItem>>(plannedItemsJson) }
            .getOrDefault(emptyList())

    companion object {
        fun encodeItems(items: List<WorkoutSessionItem>): String =
            nornirEntityJson.encodeToString(items)
    }
}

@Serializable
@Entity(
    tableName = "weekly_plan_entries",
    indices = [Index(value = ["weekday", "weekStartKey"])]
)
data class WeeklyPlanEntryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val weekStartKey: String,
    val weekday: Int,
    val repeatsWeekly: Boolean = false,
    val title: String = "",
    val templateKey: String? = null,
    val isRestDay: Boolean = false,
    val colorToken: String = "neutral",
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isExplicitClear: Boolean
        get() = !isRestDay && title.trim().isEmpty() && templateKey == null
}
