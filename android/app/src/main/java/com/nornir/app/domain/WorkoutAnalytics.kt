package com.nornir.app.domain

import com.nornir.app.data.local.GymEquipmentEntity
import com.nornir.app.data.local.WeeklyPlanEntryEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionItem
import com.nornir.app.data.local.WorkoutSessionRow
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.local.WorkoutTemplateDao
import com.nornir.app.data.local.WorkoutTemplateEntity
import com.nornir.app.data.local.WorkoutTemplateItem
import com.nornir.app.data.prefs.ConfigStore
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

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
            0 -> "未练"
            in 1..3 -> "轻度"
            in 4..8 -> "适中"
            in 9..14 -> "充血"
            else -> "高容量"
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
        beforeDayKey: String? = null
    ): List<WorkoutSetLogEntity> {
        val filtered = allLogs.filter { log ->
            log.equipmentKey == equipmentKey &&
                log.phase == phase &&
                (excludingSessionId == null || log.sessionId != excludingSessionId) &&
                (beforeDayKey == null || log.dayKey < beforeDayKey)
        }
        val latestDay = filtered.maxOfOrNull { it.dayKey } ?: return emptyList()
        return filtered.filter { it.dayKey == latestDay }.sortedBy { it.performedAt }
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
