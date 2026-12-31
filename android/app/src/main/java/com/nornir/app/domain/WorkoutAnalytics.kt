package com.nornir.app.domain

import com.nornir.app.data.local.BodySex
import com.nornir.app.data.local.GymEquipmentEntity
import com.nornir.app.data.local.WeeklyPlanEntryEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSessionItem
import com.nornir.app.data.local.WorkoutSessionRow
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.local.WorkoutTemplateDao
import com.nornir.app.data.local.WorkoutTemplateEntity
import com.nornir.app.data.local.WorkoutTemplateItem
import com.nornir.app.data.prefs.ConfigStore
import java.time.LocalDate
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

data class MuscleRegionLoad(
    val categoryKey: String,
    val title: String,
    val setsCount: Int,
    val totalVolume: Double,
    val intensity: Float,
    val colorToken: String
) {
    val statusLabel: String
        get() = when (setsCount) {
            0 -> L10n.t("未练")
            in 1..3 -> L10n.t("轻度")
            in 4..8 -> L10n.t("适中")
            in 9..14 -> L10n.t("充血")
            else -> L10n.t("高容量")
        }
}

data class ExerciseProgressPoint(
    val dayKey: String,
    val epochMillis: Long,
    val maxWeight: Double,
    val estimated1RM: Double,
    val totalVolume: Double,
    val setCount: Int,
    val bestSetLabel: String
)

/**
 * 1:1 Kotlin port of iOS WorkoutAnalytics (Epley 1RM, weekly muscle heatmap load, per-exercise progression).
 */
object WorkoutAnalytics {
    private data class RegionSpec(val key: String, val title: String, val colorToken: String)

    private val anatomicalRegions = listOf(
        RegionSpec("cat-chest", "胸", "coral"),
        RegionSpec("cat-back", "背", "teal"),
        RegionSpec("cat-shoulders", "肩", "amber"),
        RegionSpec("cat-arms", "臂", "purple"),
        RegionSpec("cat-core", "核心", "mint"),
        RegionSpec("cat-legs", "腿臀", "indigo")
    )

    fun estimated1RM(weight: Double, reps: Int): Double {
        if (weight <= 0.0 || reps <= 0) return 0.0
        if (reps == 1) return weight
        return round((weight * (1.0 + reps / 30.0)) * 10.0) / 10.0
    }

    fun calendarWeekMuscleLoad(
        logs: List<WorkoutSetLogEntity>,
        referenceDate: LocalDate = LocalDate.now()
    ): List<MuscleRegionLoad> {
        val weekStart = DayKeyFormatter.weekStartDate(referenceDate)
        val startMillis = DayKeyFormatter.startOfDayMillis(weekStart)
        val endMillis = DayKeyFormatter.startOfDayMillis(weekStart.plusDays(7))

        val weekStrength = logs.filter {
            it.phase == WorkoutPhase.STRENGTH && it.performedAt in startMillis until endMillis
        }

        return anatomicalRegions.map { region ->
            val matching = weekStrength.filter { it.categoryKeySnapshot == region.key }
            val sets = matching.size
            val volume = matching.sumOf { it.volumeInKg }
            MuscleRegionLoad(
                categoryKey = region.key,
                title = region.title,
                setsCount = sets,
                totalVolume = volume,
                intensity = min(1f, sets / 12f),
                colorToken = region.colorToken
            )
        }
    }

    fun weeklyMuscleLoad(
        logs: List<WorkoutSetLogEntity>,
        referenceDate: LocalDate = LocalDate.now()
    ): List<MuscleRegionLoad> {
        val startMillis = DayKeyFormatter.startOfDayMillis(referenceDate.minusDays(6))
        val endMillis = DayKeyFormatter.startOfDayMillis(referenceDate.plusDays(1))

        val recentStrength = logs.filter {
            it.phase == WorkoutPhase.STRENGTH && it.performedAt in startMillis until endMillis
        }

        return anatomicalRegions.map { region ->
            val matching = recentStrength.filter { it.categoryKeySnapshot == region.key }
            val sets = matching.size
            val volume = matching.sumOf { it.volumeInKg }
            MuscleRegionLoad(
                categoryKey = region.key,
                title = region.title,
                setsCount = sets,
                totalVolume = volume,
                intensity = min(1f, sets / 12f),
                colorToken = region.colorToken
            )
        }
    }

    fun exerciseProgression(
        logs: List<WorkoutSetLogEntity>,
        equipmentKey: String
    ): List<ExerciseProgressPoint> {
        val matching = logs.filter { it.equipmentKey == equipmentKey && it.phase == WorkoutPhase.STRENGTH }
        val byDay = matching.groupBy { it.dayKey }

        return byDay.keys.sorted().mapNotNull { dk ->
            val dayLogs = byDay[dk]?.sortedBy { it.performedAt } ?: return@mapNotNull null
            val first = dayLogs.firstOrNull() ?: return@mapNotNull null
            val maxWeight = dayLogs.maxOf { it.weight }
            val best1RM = dayLogs.maxOf { estimated1RM(it.weight, it.reps) }
            val volume = dayLogs.sumOf { max(0.0, it.weight) * max(1, it.reps) }
            val bestSet = dayLogs.maxWithOrNull(compareBy<WorkoutSetLogEntity> { it.weight }.thenBy { it.reps })
            val dateMillis = DayKeyFormatter.dateFromDayKey(dk)?.let { DayKeyFormatter.startOfDayMillis(it) } ?: first.performedAt
            ExerciseProgressPoint(
                dayKey = dk,
                epochMillis = dateMillis,
                maxWeight = maxWeight,
                estimated1RM = best1RM,
                totalVolume = volume,
                setCount = dayLogs.size,
                bestSetLabel = bestSet?.formattedSummary.orEmpty()
            )
        }
    }
}

object WorkoutTemplateSeeder {
    fun beginnerFullBodyTemplate(): WorkoutTemplateEntity = WorkoutTemplateEntity(
        remoteKey = "tpl-preset-beginner-fullbody",
        name = "新手全身入门",
        subtitle = "推胸 · 高位下拉 · 倒蹬 · 卷腹（固定器械）",
        symbolName = "sparkles",
        colorToken = "mint",
        itemsJson = WorkoutTemplateEntity.encodeItems(
            listOf(
                WorkoutTemplateItem(equipmentKey = "eq-chest-press-machine", equipmentName = "坐姿推胸机", categoryKey = "cat-chest", targetSets = 3, defaultReps = 12),
                WorkoutTemplateItem(equipmentKey = "eq-lat-pulldown", equipmentName = "高位下拉机", categoryKey = "cat-back", targetSets = 3, defaultReps = 12),
                WorkoutTemplateItem(equipmentKey = "eq-leg-press", equipmentName = "倒蹬机", categoryKey = "cat-legs", targetSets = 3, defaultReps = 12),
                WorkoutTemplateItem(equipmentKey = "eq-ab-crunch-machine", equipmentName = "坐姿卷腹机", categoryKey = "cat-core", targetSets = 3, defaultReps = 15)
            )
        ),
        sortOrder = -1,
        isPreset = true
    )

    fun starterTemplates(): List<WorkoutTemplateEntity> = listOf(
        beginnerFullBodyTemplate(),
        WorkoutTemplateEntity(
            remoteKey = "tpl-preset-push",
            name = "胸 + 三头",
            subtitle = "推胸 · 上斜 · 夹胸 · 下压",
            symbolName = "figure.strengthtraining.traditional",
            colorToken = "coral",
            itemsJson = WorkoutTemplateEntity.encodeItems(
                listOf(
                    WorkoutTemplateItem(equipmentKey = "eq-chest-press-machine", equipmentName = "坐姿推胸机", categoryKey = "cat-chest", targetSets = 4, defaultReps = 10),
                    WorkoutTemplateItem(equipmentKey = "eq-smith-incline", equipmentName = "史密斯上斜卧推", categoryKey = "cat-chest", targetSets = 4, defaultReps = 10),
                    WorkoutTemplateItem(equipmentKey = "eq-pec-deck", equipmentName = "蝴蝶机夹胸", categoryKey = "cat-chest", targetSets = 3, defaultReps = 12),
                    WorkoutTemplateItem(equipmentKey = "eq-cable-tricep-pushdown", equipmentName = "龙门架绳索下压", categoryKey = "cat-arms", targetSets = 3, defaultReps = 12)
                )
            ),
            sortOrder = 0,
            isPreset = true
        ),
        WorkoutTemplateEntity(
            remoteKey = "tpl-preset-pull",
            name = "背 + 二头",
            subtitle = "高位下拉 · 划船 · 弯举",
            symbolName = "figure.rowing",
            colorToken = "teal",
            itemsJson = WorkoutTemplateEntity.encodeItems(
                listOf(
                    WorkoutTemplateItem(equipmentKey = "eq-lat-pulldown", equipmentName = "高位下拉机", categoryKey = "cat-back", targetSets = 4, defaultReps = 10),
                    WorkoutTemplateItem(equipmentKey = "eq-seated-cable-row", equipmentName = "坐姿绳索划船机", categoryKey = "cat-back", targetSets = 4, defaultReps = 10),
                    WorkoutTemplateItem(equipmentKey = "eq-chest-supported-row", equipmentName = "俯身靠胸划船机", categoryKey = "cat-back", targetSets = 3, defaultReps = 12),
                    WorkoutTemplateItem(equipmentKey = "eq-preacher-curl-machine", equipmentName = "牧师凳弯举机", categoryKey = "cat-arms", targetSets = 3, defaultReps = 12)
                )
            ),
            sortOrder = 1,
            isPreset = true
        ),
        WorkoutTemplateEntity(
            remoteKey = "tpl-preset-legs",
            name = "下肢练腿",
            subtitle = "倒蹬 · 哈克 · 腿屈伸 · 弯举",
            symbolName = "figure.step.training",
            colorToken = "indigo",
            itemsJson = WorkoutTemplateEntity.encodeItems(
                listOf(
                    WorkoutTemplateItem(equipmentKey = "eq-leg-press", equipmentName = "倒蹬机", categoryKey = "cat-legs", targetSets = 4, defaultReps = 10),
                    WorkoutTemplateItem(equipmentKey = "eq-hack-squat", equipmentName = "哈克深蹲机", categoryKey = "cat-legs", targetSets = 4, defaultReps = 10),
                    WorkoutTemplateItem(equipmentKey = "eq-leg-extension", equipmentName = "坐姿腿屈伸机", categoryKey = "cat-legs", targetSets = 3, defaultReps = 12),
                    WorkoutTemplateItem(equipmentKey = "eq-leg-curl", equipmentName = "俯卧/坐姿腿弯举机", categoryKey = "cat-legs", targetSets = 3, defaultReps = 12)
                )
            ),
            sortOrder = 2,
            isPreset = true
        ),
        WorkoutTemplateEntity(
            remoteKey = "tpl-preset-shoulders",
            name = "肩 + 核心",
            subtitle = "推肩 · 侧平举 · 反飞鸟 · 卷腹",
            symbolName = "figure.arms.open",
            colorToken = "amber",
            itemsJson = WorkoutTemplateEntity.encodeItems(
                listOf(
                    WorkoutTemplateItem(equipmentKey = "eq-shoulder-press-machine", equipmentName = "坐姿推肩机", categoryKey = "cat-shoulders", targetSets = 4, defaultReps = 10),
                    WorkoutTemplateItem(equipmentKey = "eq-lateral-raise-machine", equipmentName = "器械侧平举机", categoryKey = "cat-shoulders", targetSets = 4, defaultReps = 15),
                    WorkoutTemplateItem(equipmentKey = "eq-rear-delt-fly", equipmentName = "蝴蝶机反向飞鸟", categoryKey = "cat-shoulders", targetSets = 3, defaultReps = 15),
                    WorkoutTemplateItem(equipmentKey = "eq-ab-crunch-machine", equipmentName = "坐姿卷腹机", categoryKey = "cat-core", targetSets = 3, defaultReps = 15)
                )
            ),
            sortOrder = 3,
            isPreset = true
        ),
        WorkoutTemplateEntity(
            remoteKey = "tpl-preset-cardio",
            name = "减脂有氧",
            subtitle = "爬坡走 30 分钟 · 拉伸放松",
            symbolName = "figure.run",
            colorToken = "sky",
            itemsJson = WorkoutTemplateEntity.encodeItems(
                listOf(
                    WorkoutTemplateItem(equipmentKey = "eq-treadmill", equipmentName = "跑步机", categoryKey = "cat-cardio", phaseRaw = WorkoutPhase.CARDIO.rawValue, targetSets = 1, defaultReps = 1, defaultWeight = 30.0, defaultUnit = "min"),
                    WorkoutTemplateItem(equipmentKey = "eq-stairmaster", equipmentName = "爬楼机", categoryKey = "cat-cardio", phaseRaw = WorkoutPhase.CARDIO.rawValue, targetSets = 1, defaultReps = 1, defaultWeight = 15.0, defaultUnit = "min")
                )
            ),
            sortOrder = 4,
            isPreset = true
        )
    )

    suspend fun seedIfNeeded(templateDao: WorkoutTemplateDao, configStore: ConfigStore) {
        val existing = templateDao.getAllTemplates()
        if (!configStore.isTemplatesSeeded() || existing.isEmpty()) {
            templateDao.insertTemplatesIgnore(starterTemplates())
            configStore.setTemplatesSeeded(true)
            configStore.setBeginnerTemplateSeeded(true)
        } else if (!configStore.isBeginnerTemplateSeeded()) {
            templateDao.insertTemplatesIgnore(listOf(beginnerFullBodyTemplate()))
            configStore.setBeginnerTemplateSeeded(true)
        }
    }
}

enum class TrainingDayState {
    UNPLANNED,
    REST,
    PLANNED,
    IN_PROGRESS,
    COMPLETED,
    LEGACY_RECORDED
}

object WorkoutPlanResolver {
    fun shortBadge(title: String, templateKey: String? = null, isRestDay: Boolean = false): String {
        if (isRestDay) return "休息"
        when (templateKey) {
            "tpl-preset-beginner-fullbody" -> return "全身"
            "tpl-preset-push" -> return "胸臂"
            "tpl-preset-pull" -> return "背臂"
            "tpl-preset-legs" -> return "腿臀"
            "tpl-preset-shoulders" -> return "肩腹"
            "tpl-preset-cardio" -> return "有氧"
        }
        val clean = title
            .replace(" ", "")
            .replace("+", "")
            .replace("训练", "")
            .trim()
        if (clean.isEmpty()) return "—"
        return when {
            clean.contains("全身") -> "全身"
            clean.contains("胸") && clean.contains("三头") -> "胸臂"
            clean.contains("背") && clean.contains("二头") -> "背臂"
            clean.contains("腿") || clean.contains("臀") -> "腿臀"
            clean.contains("肩") -> "肩腹"
            clean.contains("有氧") || clean.contains("跑") -> "有氧"
            clean.contains("拉伸") -> "拉伸"
            else -> clean.take(2)
        }
    }

    fun resolveWeeklyEntry(
        date: LocalDate,
        entries: List<WeeklyPlanEntryEntity>
    ): WeeklyPlanEntryEntity? {
        val weekKey = DayKeyFormatter.weekStartKey(date)
        val weekday = date.dayOfWeek.value

        val exactSingle = entries
            .filter { !it.repeatsWeekly && it.weekStartKey == weekKey && it.weekday == weekday }
            .maxByOrNull { it.updatedAt }
        if (exactSingle != null) {
            return if (exactSingle.isExplicitClear) null else exactSingle
        }

        val latestRepeating = entries
            .filter { it.repeatsWeekly && it.weekday == weekday && it.weekStartKey <= weekKey }
            .sortedWith(compareBy<WeeklyPlanEntryEntity> { it.weekStartKey }.thenBy { it.updatedAt })
            .lastOrNull()
        return if (latestRepeating == null || latestRepeating.isExplicitClear) null else latestRepeating
    }

    fun latestSessionLogs(
        equipmentKey: String,
        phase: WorkoutPhase,
        allLogs: List<WorkoutSetLogEntity>,
        excludingSessionId: String? = null,
        throughDayKey: String? = null
    ): List<WorkoutSetLogEntity> {
        val filtered = allLogs.filter { log ->
            log.equipmentKey == equipmentKey &&
                log.phase == phase &&
                (excludingSessionId == null || log.sessionId != excludingSessionId) &&
                (throughDayKey == null || log.dayKey <= throughDayKey)
        }
        val latest = filtered.maxWithOrNull(compareBy({ it.dayKey }, { it.performedAt })) ?: return emptyList()
        return filtered.filter { it.dayKey == latest.dayKey && it.sessionId == latest.sessionId }
            .sortedWith(compareBy({ it.setIndex }, { it.performedAt }))
    }

    fun buildSessionItems(
        template: WorkoutTemplateEntity,
        allLogs: List<WorkoutSetLogEntity>,
        equipmentsByKey: Map<String, GymEquipmentEntity>
    ): List<WorkoutSessionItem> = template.decodedItems().map { item ->
        val eq = equipmentsByKey[item.equipmentKey]
        val unit = eq?.defaultUnit ?: item.defaultUnit
        val phase = item.phase
        val prevLogs = latestSessionLogs(item.equipmentKey, phase, allLogs)
        val isTimed = unit == "min" || phase != WorkoutPhase.STRENGTH
        val rowCount = if (isTimed) 1 else item.targetSets.coerceAtLeast(1)
        val rows = (0 until rowCount).map { idx ->
            val prev = prevLogs.getOrNull(idx) ?: prevLogs.lastOrNull()
            val defW = prev?.weight ?: when {
                item.defaultWeight > 0.0 -> item.defaultWeight
                isTimed -> 20.0
                eq?.isBodyweight == true -> 0.0
                else -> (eq?.defaultIncrement ?: 2.5) * 4.0
            }
            val defR = if (isTimed) 1 else (prev?.reps ?: item.defaultReps).coerceAtLeast(1)
            WorkoutSessionRow(weight = defW, reps = defR)
        }
        WorkoutSessionItem(
            equipmentKey = item.equipmentKey,
            equipmentName = eq?.name ?: item.equipmentName,
            categoryKey = eq?.categoryKey ?: item.categoryKey,
            phaseRaw = phase.rawValue,
            unit = unit,
            rows = rows
        )
    }

    fun buildSessionItem(
        eq: GymEquipmentEntity,
        allLogs: List<WorkoutSetLogEntity>
    ): WorkoutSessionItem {
        val phase = WorkoutPhase.defaultPhase(eq.categoryKey)
        val prevLogs = latestSessionLogs(eq.remoteKey, phase, allLogs)
        val isTimed = eq.defaultUnit == "min" || phase != WorkoutPhase.STRENGTH
        val rowCount = if (isTimed) 1 else max(3, minOf(4, if (prevLogs.isEmpty()) 3 else prevLogs.size))
        val rows = (0 until rowCount).map { idx ->
            val prev = prevLogs.getOrNull(idx) ?: prevLogs.lastOrNull()
            val defW = when {
                prev != null -> prev.weight
                isTimed && phase == WorkoutPhase.WARMUP -> 8.0
                isTimed && phase == WorkoutPhase.STRETCH -> 10.0
                isTimed -> 20.0
                eq.isBodyweight -> 0.0
                else -> eq.defaultIncrement * 4.0
            }
            val defR = if (isTimed) 1 else (prev?.reps ?: 10).coerceAtLeast(1)
            WorkoutSessionRow(weight = defW, reps = defR)
        }
        return WorkoutSessionItem(
            equipmentKey = eq.remoteKey,
            equipmentName = eq.name,
            categoryKey = eq.categoryKey,
            phaseRaw = phase.rawValue,
            unit = eq.defaultUnit,
            rows = rows
        )
    }

    fun recomputedPRLogs(
        equipmentKey: String,
        unit: String,
        allLogs: List<WorkoutSetLogEntity>
    ): List<WorkoutSetLogEntity> {
        val matching = allLogs
            .filter { it.equipmentKey == equipmentKey && it.phase == WorkoutPhase.STRENGTH && it.unit == unit }
            .sortedWith(compareBy<WorkoutSetLogEntity> { it.performedAt }.thenBy { it.setIndex })
        var runningBest = 0.0
        val changed = mutableListOf<WorkoutSetLogEntity>()
        for (log in matching) {
            val shouldPR = log.weight > 0.0 && runningBest > 0.0 && log.weight > runningBest
            if (log.isPR != shouldPR) {
                changed.add(log.copy(isPR = shouldPR))
            }
            if (log.weight > runningBest) {
                runningBest = log.weight
            }
        }
        return changed
    }
}

// MARK: - Equipment-Aware Cardio Parameter Specs & Scientific Calorie Estimator

enum class CardioMetricKind {
    INCLINE,
    SPEED,
    RESISTANCE,
    DISTANCE,
    CALORIES
}

enum class CardioEquipmentProfile {
    TREADMILL,
    ELLIPTICAL,
    STAIRMASTER,
    ROWING,
    SPIN_BIKE,
    OUTDOOR_RUN_WALK,
    GENERAL_CARDIO
}

data class CardioFieldSpec(
    val kind: CardioMetricKind,
    val shortLabel: String,
    val fullLabel: String,
    val unit: String,
    val placeholder: String,
    val isDecimal: Boolean
) {
    val localizedShortLabel: String get() = L10n.t(shortLabel)
    val localizedFullLabel: String get() = L10n.t(fullLabel)
}

data class CardioEquipmentSpec(
    val profile: CardioEquipmentProfile,
    val fields: List<CardioFieldSpec>,
    val collapsedPrompt: String,
    val resistanceTagPrefix: String
) {
    val localizedCollapsedPrompt: String get() = L10n.t(collapsedPrompt)
    companion object {
        fun resolve(equipmentKey: String, equipmentName: String): CardioEquipmentSpec {
            val key = equipmentKey.trim().lowercase(Locale.ROOT)
            val name = equipmentName.trim().lowercase(Locale.ROOT)

            if (key == "eq-treadmill" || name.contains("跑步机") || name.contains("treadmill") || name.contains("爬坡")) {
                return CardioEquipmentSpec(
                    profile = CardioEquipmentProfile.TREADMILL,
                    fields = listOf(
                        CardioFieldSpec(CardioMetricKind.INCLINE, "坡度 %", "坡度", "%", "如 12", true),
                        CardioFieldSpec(CardioMetricKind.SPEED, "速度 km/h", "速度", "km/h", "如 4.5", true),
                        CardioFieldSpec(CardioMetricKind.DISTANCE, "距离 km", "距离", "km", "如 2.5", true),
                        CardioFieldSpec(CardioMetricKind.CALORIES, "消耗 kcal", "消耗热量", "kcal", "自动估算", false)
                    ),
                    collapsedPrompt = "补充坡度、速度、距离或消耗",
                    resistanceTagPrefix = ""
                )
            }

            if (key == "eq-elliptical" || name.contains("椭圆") || name.contains("elliptical")) {
                return CardioEquipmentSpec(
                    profile = CardioEquipmentProfile.ELLIPTICAL,
                    fields = listOf(
                        CardioFieldSpec(CardioMetricKind.RESISTANCE, "阻尼 档", "阻尼", "档", "如 8", false),
                        CardioFieldSpec(CardioMetricKind.DISTANCE, "距离 km", "距离", "km", "如 3.0", true),
                        CardioFieldSpec(CardioMetricKind.CALORIES, "消耗 kcal", "消耗热量", "kcal", "自动估算", false)
                    ),
                    collapsedPrompt = "补充阻尼、距离或消耗",
                    resistanceTagPrefix = "阻尼 "
                )
            }

            if (key == "eq-stairmaster" || name.contains("爬楼") || name.contains("楼梯") || name.contains("登山") || name.contains("stair") || name.contains("stepper")) {
                return CardioEquipmentSpec(
                    profile = CardioEquipmentProfile.STAIRMASTER,
                    fields = listOf(
                        CardioFieldSpec(CardioMetricKind.RESISTANCE, "速度档", "速度档", "档", "如 8", false),
                        CardioFieldSpec(CardioMetricKind.CALORIES, "消耗 kcal", "消耗热量", "kcal", "自动估算", false)
                    ),
                    collapsedPrompt = "补充速度档或消耗",
                    resistanceTagPrefix = ""
                )
            }

            if (key == "eq-rowing-erg" || name.contains("划船") || name.contains("rowing") || name.contains("concept2")) {
                return CardioEquipmentSpec(
                    profile = CardioEquipmentProfile.ROWING,
                    fields = listOf(
                        CardioFieldSpec(CardioMetricKind.RESISTANCE, "阻尼 档", "阻尼", "档", "如 6", false),
                        CardioFieldSpec(CardioMetricKind.DISTANCE, "距离 km", "距离", "km", "如 3.0", true),
                        CardioFieldSpec(CardioMetricKind.CALORIES, "消耗 kcal", "消耗热量", "kcal", "自动估算", false)
                    ),
                    collapsedPrompt = "补充阻尼、距离或消耗",
                    resistanceTagPrefix = "阻尼 "
                )
            }

            if (key == "eq-spin-bike" || name.contains("单车") || name.contains("健身车") || name.contains("功率车") || name.contains("bike") || name.contains("cycle")) {
                return CardioEquipmentSpec(
                    profile = CardioEquipmentProfile.SPIN_BIKE,
                    fields = listOf(
                        CardioFieldSpec(CardioMetricKind.RESISTANCE, "阻力 档", "阻力", "档", "如 8", false),
                        CardioFieldSpec(CardioMetricKind.SPEED, "速度 km/h", "速度", "km/h", "如 20", true),
                        CardioFieldSpec(CardioMetricKind.DISTANCE, "距离 km", "距离", "km", "如 10", true),
                        CardioFieldSpec(CardioMetricKind.CALORIES, "消耗 kcal", "消耗热量", "kcal", "自动估算", false)
                    ),
                    collapsedPrompt = "补充阻力、速度、距离或消耗",
                    resistanceTagPrefix = "阻力 "
                )
            }

            if (name.contains("户外跑") || name.contains("慢跑") || name.contains("快走") || name.contains("散步") || name.contains("徒步") || name.contains("run") || name.contains("walk")) {
                return CardioEquipmentSpec(
                    profile = CardioEquipmentProfile.OUTDOOR_RUN_WALK,
                    fields = listOf(
                        CardioFieldSpec(CardioMetricKind.SPEED, "速度 km/h", "速度", "km/h", "如 8.0", true),
                        CardioFieldSpec(CardioMetricKind.DISTANCE, "距离 km", "距离", "km", "如 5.0", true),
                        CardioFieldSpec(CardioMetricKind.CALORIES, "消耗 kcal", "消耗热量", "kcal", "自动估算", false)
                    ),
                    collapsedPrompt = "补充速度、距离或消耗",
                    resistanceTagPrefix = ""
                )
            }

            return CardioEquipmentSpec(
                profile = CardioEquipmentProfile.GENERAL_CARDIO,
                fields = listOf(
                    CardioFieldSpec(CardioMetricKind.RESISTANCE, "强度 档", "强度", "档", "如 6", false),
                    CardioFieldSpec(CardioMetricKind.DISTANCE, "距离 km", "距离", "km", "如 2.0", true),
                    CardioFieldSpec(CardioMetricKind.CALORIES, "消耗 kcal", "消耗热量", "kcal", "自动估算", false)
                ),
                collapsedPrompt = "补充强度、距离或消耗",
                resistanceTagPrefix = ""
            )
        }
    }
}

data class DailyWorkoutBurnSummary(
    val totalBurnedKcal: Double = 0.0,
    val cardioKcal: Double = 0.0,
    val strengthKcal: Double = 0.0,
    val otherTimedKcal: Double = 0.0,
    val hasWorkout: Boolean = false
) {
    companion object {
        val EMPTY = DailyWorkoutBurnSummary()
    }
}

/**
 * 1:1 Kotlin port of iOS WorkoutCalorieEstimator (ACSM metabolic equations + Compendium METs).
 */
object WorkoutCalorieEstimator {
    fun effectiveBodyWeightKg(latestRecordedKg: Double?, sex: BodySex): Double {
        if (latestRecordedKg != null && latestRecordedKg in 30.0..250.0) {
            return latestRecordedKg
        }
        return if (sex == BodySex.FEMALE) 58.0 else 70.0
    }

    fun estimateCardioCalories(
        equipmentKey: String,
        equipmentName: String,
        durationMinutes: Double,
        bodyWeightKg: Double,
        inclinePercent: Double = 0.0,
        speedKmh: Double = 0.0,
        resistanceLevel: Int = 0,
        distanceKm: Double = 0.0
    ): Double {
        if (durationMinutes <= 0.0) return 0.0
        val weight = if (bodyWeightKg in 25.0..250.0) bodyWeightKg else 68.0
        val spec = CardioEquipmentSpec.resolve(equipmentKey, equipmentName)
        val lowerName = equipmentName.lowercase(Locale.ROOT)

        val met = when (spec.profile) {
            CardioEquipmentProfile.TREADMILL -> {
                val effSpeed = if (speedKmh > 0.0) speedKmh else if (distanceKm > 0.0) distanceKm / (durationMinutes / 60.0) else 0.0
                if (effSpeed > 0.0) {
                    acsmTreadmillMET(effSpeed, inclinePercent)
                } else {
                    (6.0 + inclinePercent.coerceIn(0.0, 18.0) * 0.22).coerceIn(3.5, 12.0)
                }
            }
            CardioEquipmentProfile.ELLIPTICAL -> {
                if (resistanceLevel > 0) (4.2 + resistanceLevel * 0.28).coerceIn(4.5, 9.5) else 5.5
            }
            CardioEquipmentProfile.STAIRMASTER -> {
                if (resistanceLevel > 0) (5.5 + resistanceLevel * 0.42).coerceIn(6.0, 12.5) else 8.0
            }
            CardioEquipmentProfile.ROWING -> {
                if (resistanceLevel > 0) (5.5 + resistanceLevel * 0.45).coerceIn(6.0, 10.5) else 7.0
            }
            CardioEquipmentProfile.SPIN_BIKE -> {
                when {
                    resistanceLevel > 0 -> (4.8 + resistanceLevel * 0.32).coerceIn(5.0, 10.5)
                    speedKmh > 0.0 -> (3.5 + speedKmh * 0.22).coerceIn(4.5, 10.5)
                    else -> 6.8
                }
            }
            CardioEquipmentProfile.OUTDOOR_RUN_WALK -> {
                val effSpeed = if (speedKmh > 0.0) speedKmh else if (distanceKm > 0.0) distanceKm / (durationMinutes / 60.0) else 0.0
                when {
                    effSpeed > 0.0 -> acsmTreadmillMET(effSpeed, 0.0)
                    lowerName.contains("走") || lowerName.contains("步") || lowerName.contains("walk") -> 4.0
                    else -> 8.5
                }
            }
            CardioEquipmentProfile.GENERAL_CARDIO -> {
                when {
                    lowerName.contains("跳绳") || lowerName.contains("jump") ->
                        if (resistanceLevel > 0) (8.5 + resistanceLevel * 0.3).coerceIn(8.5, 12.5) else 10.0
                    lowerName.contains("游泳") || lowerName.contains("swim") -> 7.0
                    resistanceLevel > 0 -> (4.5 + resistanceLevel * 0.35).coerceIn(4.5, 11.0)
                    else -> 6.5
                }
            }
        }

        return (met * weight * (durationMinutes / 60.0)).roundToInt().toDouble()
    }

    fun estimateTimedPhaseCalories(
        phase: WorkoutPhase,
        equipmentKey: String,
        equipmentName: String,
        durationMinutes: Double,
        bodyWeightKg: Double,
        inclinePercent: Double = 0.0,
        speedKmh: Double = 0.0,
        resistanceLevel: Int = 0,
        distanceKm: Double = 0.0
    ): Double {
        if (durationMinutes <= 0.0) return 0.0
        val weight = if (bodyWeightKg in 25.0..250.0) bodyWeightKg else 68.0
        return when (phase) {
            WorkoutPhase.CARDIO -> estimateCardioCalories(
                equipmentKey = equipmentKey,
                equipmentName = equipmentName,
                durationMinutes = durationMinutes,
                bodyWeightKg = weight,
                inclinePercent = inclinePercent,
                speedKmh = speedKmh,
                resistanceLevel = resistanceLevel,
                distanceKm = distanceKm
            )
            WorkoutPhase.WARMUP -> (3.5 * weight * (durationMinutes / 60.0)).roundToInt().toDouble()
            WorkoutPhase.STRETCH -> (2.3 * weight * (durationMinutes / 60.0)).roundToInt().toDouble()
            WorkoutPhase.STRENGTH -> (4.5 * weight * (durationMinutes / 60.0)).roundToInt().toDouble()
        }
    }

    fun strengthMET(categoryKey: String, equipmentName: String): Double {
        val lower = equipmentName.lowercase(Locale.ROOT)
        if (categoryKey == "cat-legs"
            || lower.contains("深蹲") || lower.contains("硬拉") || lower.contains("腿举")
            || lower.contains("臀推") || lower.contains("弓步") || lower.contains("哈克")
            || lower.contains("squat") || lower.contains("deadlift") || lower.contains("leg press")
        ) {
            return 6.0
        }
        if (categoryKey == "cat-chest" || categoryKey == "cat-back"
            || lower.contains("卧推") || lower.contains("划船") || lower.contains("引体")
            || lower.contains("下拉") || lower.contains("bench") || lower.contains("row") || lower.contains("pull")
        ) {
            return 5.2
        }
        return 4.2
    }

    fun estimateStrengthSetCalories(
        categoryKey: String,
        equipmentName: String,
        weight: Double,
        unit: String,
        reps: Int,
        bodyWeightKg: Double
    ): Double {
        val bw = if (bodyWeightKg in 25.0..250.0) bodyWeightKg else 68.0
        val baseMET = strengthMET(categoryKey, equipmentName)
        val weightKg = when (unit.lowercase(Locale.US)) {
            "kg" -> weight.coerceAtLeast(0.0)
            "lb" -> weight.coerceAtLeast(0.0) * 0.45359237
            else -> 0.0
        }
        val loadFactor = if (weightKg > 0.0) {
            0.90 + 0.16 * min(weightKg / bw, 2.0)
        } else {
            0.95
        }
        val effectiveMET = (baseMET * loadFactor).coerceIn(3.5, 7.5)
        val setMinutes = (1.25 + reps.coerceAtLeast(1) * 0.045).coerceIn(1.4, 2.6)
        return effectiveMET * bw * (setMinutes / 60.0)
    }

    fun dailyBurnSummary(
        logs: List<WorkoutSetLogEntity>,
        sessions: List<WorkoutSessionEntity>,
        bodyWeightKg: Double
    ): DailyWorkoutBurnSummary {
        if (logs.isEmpty()) return DailyWorkoutBurnSummary.EMPTY
        val weight = if (bodyWeightKg in 25.0..250.0) bodyWeightKg else 68.0
        val sessionById = sessions.associateBy { it.id }

        var cardioKcal = 0.0
        var otherTimedKcal = 0.0
        var strengthKcal = 0.0

        val strengthGroups = mutableMapOf<String?, MutableList<WorkoutSetLogEntity>>()
        val timedMinutesBySession = mutableMapOf<String, Double>()

        for (log in logs) {
            when (log.phase) {
                WorkoutPhase.CARDIO -> {
                    val kcal = if (log.caloriesBurned > 0.0) {
                        log.caloriesBurned
                    } else {
                        estimateCardioCalories(
                            equipmentKey = log.equipmentKey,
                            equipmentName = log.equipmentNameSnapshot,
                            durationMinutes = log.durationMinutes,
                            bodyWeightKg = weight,
                            inclinePercent = log.inclinePercent,
                            speedKmh = log.speedKmh,
                            resistanceLevel = log.resistanceLevel,
                            distanceKm = log.distanceKm
                        )
                    }
                    cardioKcal += kcal
                    log.sessionId?.let { sid ->
                        timedMinutesBySession[sid] = (timedMinutesBySession[sid] ?: 0.0) + log.durationMinutes
                    }
                }
                WorkoutPhase.WARMUP, WorkoutPhase.STRETCH -> {
                    val kcal = if (log.caloriesBurned > 0.0) {
                        log.caloriesBurned
                    } else {
                        estimateTimedPhaseCalories(
                            phase = log.phase,
                            equipmentKey = log.equipmentKey,
                            equipmentName = log.equipmentNameSnapshot,
                            durationMinutes = log.durationMinutes,
                            bodyWeightKg = weight
                        )
                    }
                    otherTimedKcal += kcal
                    log.sessionId?.let { sid ->
                        timedMinutesBySession[sid] = (timedMinutesBySession[sid] ?: 0.0) + log.durationMinutes
                    }
                }
                WorkoutPhase.STRENGTH -> {
                    if (log.caloriesBurned > 0.0) {
                        strengthKcal += log.caloriesBurned
                    } else {
                        strengthGroups.getOrPut(log.sessionId) { mutableListOf() }.add(log)
                    }
                }
            }
        }

        for ((sid, groupLogs) in strengthGroups) {
            if (groupLogs.isEmpty()) continue
            val rawSetKcal = groupLogs.sumOf { log ->
                estimateStrengthSetCalories(
                    categoryKey = log.categoryKeySnapshot,
                    equipmentName = log.equipmentNameSnapshot,
                    weight = log.weight,
                    unit = log.unit,
                    reps = log.reps,
                    bodyWeightKg = weight
                )
            }
            val setCount = groupLogs.size.toDouble()
            val baselineMinutes = setCount * 1.8
            val sess = sid?.let { sessionById[it] }
            if (sess != null && sess.durationSeconds >= 60) {
                val rawRem = (sess.durationSeconds / 60.0) - (timedMinutesBySession[sid] ?: 0.0)
                val clampedMins = rawRem.coerceIn(setCount * 1.2, setCount * 3.0)
                val durationScale = (clampedMins / max(1.0, baselineMinutes)).coerceIn(0.8, 1.35)
                strengthKcal += (rawSetKcal * durationScale).roundToInt().toDouble()
            } else {
                strengthKcal += rawSetKcal.roundToInt().toDouble()
            }
        }

        val total = (cardioKcal + otherTimedKcal + strengthKcal).roundToInt().toDouble()
        return DailyWorkoutBurnSummary(
            totalBurnedKcal = total,
            cardioKcal = cardioKcal.roundToInt().toDouble(),
            strengthKcal = strengthKcal.roundToInt().toDouble(),
            otherTimedKcal = otherTimedKcal.roundToInt().toDouble(),
            hasWorkout = true
        )
    }

    private fun acsmTreadmillMET(speedKmh: Double, inclinePercent: Double): Double {
        val clampedSpeed = speedKmh.coerceIn(1.5, 24.0)
        val v = clampedSpeed * 1000.0 / 60.0
        val g = inclinePercent.coerceIn(0.0, 30.0) / 100.0
        val vo2 = if (clampedSpeed < 6.4) {
            0.1 * v + 1.8 * v * g + 3.5
        } else {
            0.2 * v + 0.9 * v * g + 3.5
        }
        return (vo2 / 3.5).coerceIn(2.5, 18.0)
    }
}
