package com.nornir.app.domain

import com.nornir.app.R
import com.nornir.app.data.local.MealAnalysisStatus
import com.nornir.app.data.local.MealRecordEntity
import com.nornir.app.data.local.WeeklyPlanEntryEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSessionItem
import com.nornir.app.data.local.WorkoutSessionStatus
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.local.WorkoutTemplateEntity
import com.nornir.app.data.local.GymEquipmentEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

enum class NonoMascotPose(val drawableRes: Int) {
    HUNGRY(R.drawable.nono_hungry),
    WORKOUT(R.drawable.nono_workout),
    REST(R.drawable.nono_rest),
    STARTER(R.drawable.nono_starter),
    FIRE(R.drawable.nono_fire),
    CROWN(R.drawable.nono_crown)
}

enum class NonoMilestoneTier(
    val title: String,
    val unlockRequirementText: String,
    val minDays: Int,
    val nextMilestoneDays: Int?,
    val pose: NonoMascotPose,
    val badgeText: String
) {
    STARTER("萌新发芽", "累计 0–2 天", 0, 3, NonoMascotPose.STARTER, "🌱 萌新起步"),
    SPARK("元气火花", "累计 3–6 天", 3, 7, NonoMascotPose.WORKOUT, "⚡ 状态渐佳"),
    FIRE("自律燃脂", "累计 7–13 天", 7, 14, NonoMascotPose.FIRE, "🔥 火力全开"),
    LEGEND("诺伦达人", "累计 14 天以上", 14, null, NonoMascotPose.CROWN, "👑 自律达人");

    fun encouragement(totalDays: Int, trainedThisWeek: Int): String {
        if (totalDays <= 0) return "小诺伦陪你迈出第 1 天，今天动一下吧！"
        return when (this) {
            STARTER -> "已累计锻炼 $totalDays 天，再练 ${max(1, 3 - totalDays)} 天解锁举铁造型！"
            SPARK -> "本周已练 $trainedThisWeek 天，继续保持马上点燃火焰光环！"
            FIRE -> "太稳了！已累计 $totalDays 天，小诺伦为你燃起自律神火！"
            LEGEND -> "累计 $totalDays 天自律达人，戴上北欧金冠继续破纪录！"
        }
    }

    companion object {
        fun forTrainingDays(totalDays: Int): NonoMilestoneTier = when {
            totalDays <= 2 -> STARTER
            totalDays <= 6 -> SPARK
            totalDays <= 13 -> FIRE
            else -> LEGEND
        }
    }
}

enum class MealtimeSlot(
    val title: String,
    val defaultMinuteOfDay: Int,
    val minLearnMinute: Int,
    val maxLearnMinute: Int,
    val cuteHeadline: String,
    val cutePrompt: String
) {
    BREAKFAST("早餐", 8 * 60, 5 * 60, 10 * 60 + 30, "到早餐时间啦", "拍张早餐照，小诺伦帮你算热量"),
    LUNCH("午餐", 12 * 60 + 15, 10 * 60 + 31, 15 * 60 + 30, "该吃午饭啦", "饿饿啦～记得补充优质蛋白"),
    DINNER("晚餐", 18 * 60 + 30, 16 * 60 + 30, 22 * 60, "晚餐时间到啦", "吃顿轻盈晚餐，顺手记一笔");

    val nudgeLeadMinutes: Int get() = 25
    val nudgeTailMinutes: Int get() = 55

    companion object {
        fun fromRaw(raw: String): MealtimeSlot? = entries.firstOrNull { it.title == raw }
        fun formatMinute(minuteOfDay: Int): String {
            val clamped = minuteOfDay.coerceIn(0, 23 * 60 + 59)
            return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
        }
    }
}

data class ActiveMealNudge(
    val slot: MealtimeSlot,
    val typicalMinute: Int,
    val isLearned: Boolean
) {
    val formattedTypicalTime: String get() = MealtimeSlot.formatMinute(typicalMinute)
}

data class MealTimeSample(
    val mealTypeRaw: String,
    val occurredAtMillis: Long
)

data class LearnedMealSchedule(
    val breakfastMinute: Int = MealtimeSlot.BREAKFAST.defaultMinuteOfDay,
    val breakfastSamples: Int = 0,
    val lunchMinute: Int = MealtimeSlot.LUNCH.defaultMinuteOfDay,
    val lunchSamples: Int = 0,
    val dinnerMinute: Int = MealtimeSlot.DINNER.defaultMinuteOfDay,
    val dinnerSamples: Int = 0
) {
    fun minuteFor(slot: MealtimeSlot): Int = when (slot) {
        MealtimeSlot.BREAKFAST -> breakfastMinute
        MealtimeSlot.LUNCH -> lunchMinute
        MealtimeSlot.DINNER -> dinnerMinute
    }

    fun isLearned(slot: MealtimeSlot): Boolean = when (slot) {
        MealtimeSlot.BREAKFAST -> breakfastSamples >= 2
        MealtimeSlot.LUNCH -> lunchSamples >= 2
        MealtimeSlot.DINNER -> dinnerSamples >= 2
    }

    fun activeMealNudge(
        nowMillis: Long,
        loggedMealTypesToday: Set<String>,
        zone: ZoneId = ZoneId.systemDefault()
    ): ActiveMealNudge? {
        val zdt = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val currentMinute = zdt.hour * 60 + zdt.minute

        var best: Pair<ActiveMealNudge, Int>? = null
        for (slot in MealtimeSlot.entries) {
            if (slot.title in loggedMealTypesToday) continue
            val center = minuteFor(slot)
            val startMin = (center - slot.nudgeLeadMinutes).coerceAtLeast(0)
            val endMin = (center + slot.nudgeTailMinutes).coerceAtMost(23 * 60 + 59)
            if (currentMinute in startMin..endMin) {
                val dist = abs(currentMinute - center)
                val cand = ActiveMealNudge(slot, center, isLearned(slot))
                if (best == null || dist < best.second) {
                    best = cand to dist
                }
            }
        }
        return best?.first
    }

    companion object {
        fun learn(samples: List<MealTimeSample>, zone: ZoneId = ZoneId.systemDefault()): LearnedMealSchedule {
            val recent = samples.sortedByDescending { it.occurredAtMillis }
            val buckets = mutableMapOf(
                MealtimeSlot.BREAKFAST to mutableListOf<Int>(),
                MealtimeSlot.LUNCH to mutableListOf<Int>(),
                MealtimeSlot.DINNER to mutableListOf<Int>()
            )
            val seenDaySlots = mutableSetOf<String>()

            for (sample in recent) {
                val zdt = Instant.ofEpochMilli(sample.occurredAtMillis).atZone(zone)
                val minuteOfDay = zdt.hour * 60 + zdt.minute
                val explicit = MealtimeSlot.fromRaw(sample.mealTypeRaw)
                val matched = when {
                    explicit != null && minuteOfDay in explicit.minLearnMinute..explicit.maxLearnMinute -> explicit
                    sample.mealTypeRaw != "加餐" -> MealtimeSlot.entries.firstOrNull { minuteOfDay in it.minLearnMinute..it.maxLearnMinute }
                    else -> null
                } ?: continue

                val key = "${zdt.toLocalDate()}|${matched.title}"
                if (key in seenDaySlots) continue
                val list = buckets[matched]!!
                if (list.size < 28) {
                    seenDaySlots.add(key)
                    list.add(minuteOfDay)
                }
            }

            fun median(slot: MealtimeSlot): Pair<Int, Int> {
                val vals = buckets[slot]!!.sorted()
                if (vals.size < 2) return slot.defaultMinuteOfDay to vals.size
                val mid = vals.size / 2
                val med = if (vals.size % 2 == 1) vals[mid] else (vals[mid - 1] + vals[mid]) / 2
                return med.coerceIn(slot.minLearnMinute, slot.maxLearnMinute) to vals.size
            }

            val b = median(MealtimeSlot.BREAKFAST)
            val l = median(MealtimeSlot.LUNCH)
            val d = median(MealtimeSlot.DINNER)
            return LearnedMealSchedule(b.first, b.second, l.first, l.second, d.first, d.second)
        }
    }
}

enum class WidgetWorkoutMode { IN_PROGRESS, PLANNED, COMPLETED, REST_DAY, UNPLANNED }

data class WidgetExerciseProgress(
    val id: String,
    val equipmentKey: String,
    val equipmentName: String,
    val categoryKey: String,
    val phaseRaw: String,
    val unit: String,
    val targetWeight: Double,
    val targetReps: Int,
    val isTimed: Boolean,
    val completedSets: Int,
    val totalSets: Int,
    val nextSetIndex: Int? = null
) {
    val isDone: Boolean get() = completedSets >= max(1, totalSets)
    val formattedTarget: String
        get() {
            val cleanW = WorkoutSetLogEntity.cleanNumber(targetWeight)
            if (isTimed || unit == "min") return "${cleanW} 分钟"
            if (targetWeight <= 0.0) return "自重 × $targetReps"
            return "$cleanW$unit × $targetReps"
        }
}

data class NornirWidgetSnapshot(
    val dayKey: String,
    val mealSchedule: LearnedMealSchedule,
    val loggedMealTypesToday: Set<String>,
    val todayCalories: Int,
    val dailyCalorieGoal: Int,
    val workoutMode: WidgetWorkoutMode,
    val sessionId: String?,
    val planTitle: String,
    val exercises: List<WidgetExerciseProgress>,
    val restEndsAtMillis: Long?,
    val defaultRestSeconds: Int,
    val todayCompletedSets: Int,
    val todayTotalVolumeKg: Int,
    val totalTrainingDays: Int,
    val currentStreakDays: Int,
    val trainedDaysThisWeek: Int,
    val weeklyPlanId: String? = null
) {
    val needsSessionPicker: Boolean get() = workoutMode == WidgetWorkoutMode.PLANNED && sessionId == null && weeklyPlanId == null
    val totalPlannedSets: Int get() = exercises.sumOf { it.totalSets }
    val completedPlannedSets: Int get() = exercises.sumOf { it.completedSets }
    val currentExercise: WidgetExerciseProgress? get() = exercises.firstOrNull { !it.isDone } ?: exercises.lastOrNull()
    val allPlannedSetsCompleted: Boolean get() = exercises.isNotEmpty() && exercises.all { it.isDone }
    val canQuickAddStrengthSet: Boolean
        get() {
            val cur = exercises.firstOrNull { !it.isDone } ?: return false
            return cur.nextSetIndex != null && !cur.isTimed && cur.unit != "min"
        }
    val milestoneTier: NonoMilestoneTier get() = NonoMilestoneTier.forTrainingDays(totalTrainingDays)
}

sealed interface NornirWidgetDisplayKind {
    data class WorkoutResting(val restEndsAtMillis: Long) : NornirWidgetDisplayKind
    data object WorkoutActive : NornirWidgetDisplayKind
    data class MealtimeNudge(val nudge: ActiveMealNudge) : NornirWidgetDisplayKind
    data object WorkoutPlanned : NornirWidgetDisplayKind
    data object WorkoutCompleted : NornirWidgetDisplayKind
    data object RestDay : NornirWidgetDisplayKind
    data class StreakShowcase(val tier: NonoMilestoneTier) : NornirWidgetDisplayKind
}

data class NornirWidgetDisplayState(
    val kind: NornirWidgetDisplayKind,
    val pose: NonoMascotPose,
    val deepLinkTarget: String,
    val snapshot: NornirWidgetSnapshot
) {
    companion object {
        fun resolve(snapshot: NornirWidgetSnapshot, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): NornirWidgetDisplayState {
            if (snapshot.workoutMode == WidgetWorkoutMode.IN_PROGRESS) {
                val restEnd = snapshot.restEndsAtMillis
                if (restEnd != null && restEnd > nowMillis) {
                    return NornirWidgetDisplayState(NornirWidgetDisplayKind.WorkoutResting(restEnd), NonoMascotPose.REST, "train_active", snapshot)
                }
                return NornirWidgetDisplayState(NornirWidgetDisplayKind.WorkoutActive, NonoMascotPose.WORKOUT, "train_active", snapshot)
            }
            val nudge = snapshot.mealSchedule.activeMealNudge(nowMillis, snapshot.loggedMealTypesToday, zone)
            if (nudge != null) {
                return NornirWidgetDisplayState(NornirWidgetDisplayKind.MealtimeNudge(nudge), NonoMascotPose.HUNGRY, "meals", snapshot)
            }
            return when (snapshot.workoutMode) {
                WidgetWorkoutMode.PLANNED -> NornirWidgetDisplayState(NornirWidgetDisplayKind.WorkoutPlanned, NonoMascotPose.WORKOUT, "train", snapshot)
                WidgetWorkoutMode.COMPLETED -> {
                    val pose = if (snapshot.totalTrainingDays >= 14) NonoMascotPose.CROWN else NonoMascotPose.FIRE
                    NornirWidgetDisplayState(NornirWidgetDisplayKind.WorkoutCompleted, pose, "train", snapshot)
                }
                WidgetWorkoutMode.REST_DAY -> NornirWidgetDisplayState(NornirWidgetDisplayKind.RestDay, NonoMascotPose.REST, "train", snapshot)
                else -> {
                    val tier = snapshot.milestoneTier
                    NornirWidgetDisplayState(NornirWidgetDisplayKind.StreakShowcase(tier), tier.pose, "train", snapshot)
                }
            }
        }
    }
}

object NornirWidgetSnapshotBuilder {
    fun build(
        allMeals: List<MealRecordEntity>,
        allLogs: List<WorkoutSetLogEntity>,
        allSessions: List<WorkoutSessionEntity>,
        allTemplates: List<WorkoutTemplateEntity>,
        allEquipments: List<GymEquipmentEntity>,
        allWeeklyEntries: List<WeeklyPlanEntryEntity>,
        dailyCalorieGoal: Int,
        defaultRestSeconds: Int,
        nowMillis: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now()
    ): NornirWidgetSnapshot {
        val todayKey = DayKeyFormatter.dayKey(today)
        val validMeals = allMeals.filter { it.status != MealAnalysisStatus.FAILED }
        val schedule = LearnedMealSchedule.learn(validMeals.map { MealTimeSample(it.mealTypeRaw, it.occurredAt) })
        val todayMeals = validMeals.filter { it.dayKey == todayKey }
        val loggedMealTypes = todayMeals.map { it.mealTypeRaw }.toSet()
        val todayCalories = todayMeals.sumOf { it.effectiveCalories }.roundToInt()

        val trainedDayKeys = allLogs.map { it.dayKey }.toSet()
        val totalTrainingDays = trainedDayKeys.size
        val weekDates = DayKeyFormatter.weekDates(today)
        val trainedThisWeek = weekDates.count { DayKeyFormatter.dayKey(it) in trainedDayKeys }
        val streak = computeTrainingStreak(trainedDayKeys, allWeeklyEntries, today)

        val templatesByKey = allTemplates.associateBy { it.remoteKey }
        val equipmentsByKey = allEquipments.associateBy { it.remoteKey }

        val todayLogs = allLogs.filter { it.dayKey == todayKey }
        val todayCompletedSets = todayLogs.count { it.phase == WorkoutPhase.STRENGTH }
        val todayVolumeKg = todayLogs.filter { it.phase == WorkoutPhase.STRENGTH }.sumOf { it.volumeInKg }.roundToInt()

        val activeSession = allSessions.firstOrNull { it.status == WorkoutSessionStatus.IN_PROGRESS }
        val planned = allSessions.filter { it.dayKey == todayKey && it.status == WorkoutSessionStatus.PLANNED }
        val plannedSession = planned.singleOrNull()
        val completedSessions = allSessions.filter { it.dayKey == todayKey && it.status == WorkoutSessionStatus.COMPLETED }
        val weeklyEntry = WorkoutPlanResolver.resolveWeeklyEntry(today, allWeeklyEntries)

        var mode = WidgetWorkoutMode.UNPLANNED
        var sessionId: String? = null
        var weeklyPlanId: String? = null
        var planTitle = ""
        var exercises: List<WidgetExerciseProgress> = emptyList()
        var restEndsAt: Long? = null

        when {
            activeSession != null -> {
                mode = WidgetWorkoutMode.IN_PROGRESS
                sessionId = activeSession.id
                planTitle = activeSession.title.ifBlank { "今日训练" }
                restEndsAt = activeSession.restEndsAt
                val liveLogs = allLogs.filter { it.sessionId == activeSession.id }
                exercises = mapItems(activeSession.decodedItems(), liveLogs)
            }
            planned.size > 1 -> {
                mode = WidgetWorkoutMode.PLANNED
                planTitle = "${planned.size} 场训练待开始"
            }
            plannedSession != null -> {
                mode = WidgetWorkoutMode.PLANNED
                sessionId = plannedSession.id
                planTitle = plannedSession.title.ifBlank { "今日训练计划" }
                exercises = mapItems(plannedSession.decodedItems(), emptyList())
            }
            weeklyEntry != null && !weeklyEntry.isRestDay && completedSessions.isEmpty() && todayLogs.isEmpty() -> {
                mode = WidgetWorkoutMode.PLANNED
                weeklyPlanId = weeklyEntry.id
                val tpl = weeklyEntry.templateKey?.let { templatesByKey[it] }
                planTitle = weeklyEntry.title.ifBlank { tpl?.name ?: "今日训练计划" }
                if (tpl != null) {
                    val items = WorkoutPlanResolver.buildSessionItems(tpl, allLogs, equipmentsByKey)
                    exercises = mapItems(items, emptyList())
                }
            }
            completedSessions.isNotEmpty() || todayLogs.isNotEmpty() -> {
                mode = WidgetWorkoutMode.COMPLETED
                sessionId = completedSessions.singleOrNull()?.id
                planTitle = completedSessions.singleOrNull()?.title?.takeIf { it.isNotBlank() } ?: "今日训练已完成"
            }
            weeklyEntry?.isRestDay == true -> {
                mode = WidgetWorkoutMode.REST_DAY
                planTitle = "今天是休息日"
            }
        }

        return NornirWidgetSnapshot(
            dayKey = todayKey,
            mealSchedule = schedule,
            loggedMealTypesToday = loggedMealTypes,
            todayCalories = todayCalories,
            dailyCalorieGoal = dailyCalorieGoal,
            workoutMode = mode,
            sessionId = sessionId,
            weeklyPlanId = weeklyPlanId,
            planTitle = planTitle,
            exercises = exercises,
            restEndsAtMillis = restEndsAt,
            defaultRestSeconds = defaultRestSeconds,
            todayCompletedSets = todayCompletedSets,
            todayTotalVolumeKg = todayVolumeKg,
            totalTrainingDays = totalTrainingDays,
            currentStreakDays = streak,
            trainedDaysThisWeek = trainedThisWeek
        )
    }

    internal fun actionSession(
        sessions: List<WorkoutSessionEntity>,
        sessionId: String?,
        startOnDay: String? = null
    ): WorkoutSessionEntity? {
        if (startOnDay == null) return sessions.firstOrNull { it.id == sessionId && it.status == WorkoutSessionStatus.IN_PROGRESS }
        if (sessions.any { it.status == WorkoutSessionStatus.IN_PROGRESS }) return null
        return sessions.singleOrNull { it.dayKey == startOnDay && it.status == WorkoutSessionStatus.PLANNED }
            ?.takeIf { it.id == sessionId }
    }

    internal fun mapItems(items: List<WorkoutSessionItem>, sessionLogs: List<WorkoutSetLogEntity>): List<WidgetExerciseProgress> =
        items.map { item ->
            val total = item.targetSetsCount
            val done = sessionLogs.filter {
                it.sessionItemId == item.id || (it.sessionItemId == null && it.equipmentKey == item.equipmentKey)
            }.map { it.setIndex }.filter { it in 1..total }.toSet()
            val next = item.rows.indices.firstOrNull { it + 1 !in done }
            val nextRow = next?.let { item.rows[it] } ?: item.rows.lastOrNull()
            WidgetExerciseProgress(
                id = item.id,
                equipmentKey = item.equipmentKey,
                equipmentName = item.equipmentName,
                categoryKey = item.categoryKey,
                phaseRaw = item.phaseRaw,
                unit = item.unit,
                targetWeight = nextRow?.weight ?: 0.0,
                targetReps = nextRow?.reps ?: 10,
                isTimed = item.isTimed,
                completedSets = done.size,
                totalSets = total,
                nextSetIndex = next?.plus(1)
            )
        }

    fun computeTrainingStreak(
        trainedDayKeys: Set<String>,
        weeklyEntries: List<WeeklyPlanEntryEntity>,
        today: LocalDate
    ): Int {
        if (trainedDayKeys.isEmpty()) return 0
        var streak = 0
        var cursor = today
        var consecutiveRest = 0
        for (offset in 0 until 365) {
            val dk = DayKeyFormatter.dayKey(cursor)
            if (dk in trainedDayKeys) {
                streak += 1
                consecutiveRest = 0
            } else if (offset > 0) {
                val entry = WorkoutPlanResolver.resolveWeeklyEntry(cursor, weeklyEntries)
                if (entry?.isRestDay == true && consecutiveRest < 3) {
                    consecutiveRest += 1
                } else {
                    break
                }
            }
            cursor = cursor.minusDays(1)
        }
        return streak
    }
}
