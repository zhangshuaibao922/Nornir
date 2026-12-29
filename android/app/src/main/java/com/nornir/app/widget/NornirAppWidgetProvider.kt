package com.nornir.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.nornir.app.MainActivity
import com.nornir.app.NornirApplication
import com.nornir.app.R
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSessionStatus
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.NonoMilestoneTier
import com.nornir.app.domain.NornirWidgetDisplayKind
import com.nornir.app.domain.NornirWidgetDisplayState
import com.nornir.app.domain.NornirWidgetSnapshotBuilder
import com.nornir.app.domain.WorkoutPlanResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.max

/**
 * Interactive Home Screen Widget for Nornir (Android AppWidget + Room + Native Chronometer).
 * Supports one-tap "+1组", "+30秒", "跳过休息", "开始训练", learned mealtime nudges,
 * and Duolingo-style Little Norn streak milestones.
 */
class NornirAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        scope.launch {
            try {
                updateWidgetsInternal(context, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action !in INTERACTIVE_ACTIONS) return

        // 400ms rapid double-tap debounce
        val nowElapsed = SystemClock.elapsedRealtime()
        if (action == lastAction && nowElapsed - lastActionElapsedMs < 400L) return
        lastAction = action
        lastActionElapsedMs = nowElapsed

        val pendingResult = goAsync()
        scope.launch {
            try {
                handleInteractiveAction(context, action)
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, NornirAppWidgetProvider::class.java))
                updateWidgetsInternal(context, mgr, ids)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleInteractiveAction(context: Context, action: String) {
        val app = NornirApplication.from(context.applicationContext)
        val dao = app.database.workoutDao()
        val config = app.configStore.currentConfig()
        val now = System.currentTimeMillis()
        val today = LocalDate.now()
        val todayKey = DayKeyFormatter.dayKey(today)

        val allSessions = dao.getAllSessions()
        val allLogs = dao.getAllLogs()
        val allTemplates = app.database.workoutTemplateDao().getAllTemplates()
        val allEquipments = app.database.equipmentDao().getAllEquipments()
        val allEntries = dao.getAllWeeklyPlans()

        suspend fun resolveOrStartActiveSession(): WorkoutSessionEntity? {
            allSessions.firstOrNull { it.status == WorkoutSessionStatus.IN_PROGRESS }?.let { return it }
            allSessions.firstOrNull { it.dayKey == todayKey && it.status == WorkoutSessionStatus.PLANNED }?.let { planned ->
                val started = planned.copy(
                    statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
                    startedAt = planned.startedAt ?: now,
                    updatedAt = now
                )
                dao.upsertSession(started)
                return started
            }
            val weekly = WorkoutPlanResolver.resolveWeeklyEntry(today, allEntries) ?: return null
            if (weekly.isRestDay) return null
            val tpl = weekly.templateKey?.let { key -> allTemplates.firstOrNull { it.remoteKey == key } } ?: return null
            val eqMap = allEquipments.associateBy { it.remoteKey }
            val items = WorkoutPlanResolver.buildSessionItems(tpl, allLogs, eqMap)
            val created = WorkoutSessionEntity(
                dayKey = todayKey,
                title = weekly.title.ifBlank { tpl.name },
                templateKey = tpl.remoteKey,
                statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
                startedAt = now,
                updatedAt = now,
                plannedItemsJson = WorkoutSessionEntity.encodeItems(items)
            )
            dao.upsertSession(created)
            return created
        }

        when (action) {
            ACTION_START_WORKOUT -> {
                resolveOrStartActiveSession()
            }
            ACTION_COMPLETE_SET -> {
                val sess = resolveOrStartActiveSession() ?: return
                val sessLogs = dao.getLogsForDay(sess.dayKey).filter { it.sessionId == sess.id }
                val items = sess.decodedItems()
                val targetItem = items.firstOrNull { item ->
                    val done = sessLogs.count {
                        it.sessionItemId == item.id || (it.sessionItemId == null && it.equipmentKey == item.equipmentKey)
                    }
                    done < max(1, item.rows.size)
                } ?: return
                if (targetItem.isTimed || targetItem.unit == "min") return

                val doneForItem = sessLogs.count {
                    it.sessionItemId == targetItem.id || (it.sessionItemId == null && it.equipmentKey == targetItem.equipmentKey)
                }
                val row = targetItem.rows.getOrNull(doneForItem) ?: targetItem.rows.lastOrNull()
                val newLog = WorkoutSetLogEntity(
                    performedAt = now,
                    dayKey = sess.dayKey,
                    equipmentKey = targetItem.equipmentKey,
                    equipmentNameSnapshot = targetItem.equipmentName,
                    categoryKeySnapshot = targetItem.categoryKey,
                    phaseRaw = targetItem.phaseRaw,
                    setIndex = doneForItem + 1,
                    weight = max(0.0, row?.weight ?: 0.0),
                    unit = targetItem.unit,
                    reps = max(1, row?.reps ?: 10),
                    note = "",
                    isPR = false,
                    sessionId = sess.id,
                    sessionItemId = targetItem.id
                )
                dao.insertLog(newLog)
                app.database.equipmentDao().markEquipmentUsed(targetItem.equipmentKey, now)

                if (targetItem.phase == WorkoutPhase.STRENGTH) {
                    val sameEquip = dao.getAllLogs()
                        .filter { it.equipmentKey == targetItem.equipmentKey && it.unit == targetItem.unit && it.phase == WorkoutPhase.STRENGTH }
                        .sortedBy { it.performedAt }
                    var runningMax = 0.0
                    val changed = mutableListOf<WorkoutSetLogEntity>()
                    for (entry in sameEquip) {
                        val expectedPR = entry.weight > 0.0 && runningMax > 0.0 && entry.weight > runningMax
                        if (entry.weight > runningMax) runningMax = entry.weight
                        if (entry.isPR != expectedPR) {
                            changed.add(entry.copy(isPR = expectedPR))
                        }
                    }
                    if (changed.isNotEmpty()) dao.insertLogs(changed)
                }

                val restSec = max(30, config.defaultRestSeconds)
                dao.upsertSession(sess.copy(restEndsAt = now + restSec * 1000L, updatedAt = now))
                app.calendarSyncManager.syncWorkoutDay(today, dao.getLogsForDay(sess.dayKey), sess.title.takeIf { it.isNotBlank() })
            }
            ACTION_EXTEND_REST -> {
                val live = allSessions.firstOrNull { it.status == WorkoutSessionStatus.IN_PROGRESS } ?: return
                val base = max(now, live.restEndsAt ?: now)
                val newEnd = minOf(now + 600_000L, base + 30_000L)
                dao.upsertSession(live.copy(restEndsAt = newEnd, updatedAt = now))
            }
            ACTION_SKIP_REST -> {
                val live = allSessions.firstOrNull { it.status == WorkoutSessionStatus.IN_PROGRESS } ?: return
                dao.upsertSession(live.copy(restEndsAt = null, updatedAt = now))
            }
        }
    }

    private suspend fun updateWidgetsInternal(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val app = NornirApplication.from(context.applicationContext)
        val config = app.configStore.currentConfig()
        val now = System.currentTimeMillis()
        val snapshot = NornirWidgetSnapshotBuilder.build(
            allMeals = app.database.mealDao().getAllMeals(),
            allLogs = app.database.workoutDao().getAllLogs(),
            allSessions = app.database.workoutDao().getAllSessions(),
            allTemplates = app.database.workoutTemplateDao().getAllTemplates(),
            allEquipments = app.database.equipmentDao().getAllEquipments(),
            allWeeklyEntries = app.database.workoutDao().getAllWeeklyPlans(),
            dailyCalorieGoal = config.dailyCalorieGoal,
            defaultRestSeconds = config.defaultRestSeconds,
            nowMillis = now
        )
        val state = NornirWidgetDisplayState.resolve(snapshot, now)
        val intFmt = NumberFormat.getIntegerInstance(Locale.US)

        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.widget_nornir_companion)
            views.setImageViewResource(R.id.iv_mascot, state.pose.drawableRes)
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context, state.deepLinkTarget, widgetId))

            views.setViewVisibility(R.id.chronometer_rest, View.GONE)
            views.setViewVisibility(R.id.action_bar, View.GONE)
            views.setViewVisibility(R.id.btn_secondary, View.GONE)
            views.setViewVisibility(R.id.btn_tertiary, View.GONE)

            when (val kind = state.kind) {
                is NornirWidgetDisplayKind.WorkoutResting -> {
                    views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_rest)
                    views.setTextColor(R.id.tv_kicker, Color.parseColor("#FF3854C2"))
                    val exName = snapshot.currentExercise?.equipmentName ?: snapshot.planTitle
                    views.setTextViewText(R.id.tv_kicker, "$exName · ${snapshot.completedPlannedSets}/${max(1, snapshot.totalPlannedSets)} 组")
                    views.setTextViewText(R.id.tv_title, "组间休息中")
                    views.setTextViewText(R.id.tv_subtitle, snapshot.currentExercise?.formattedTarget ?: "准备下一组")

                    val remainMs = max(0L, kind.restEndsAtMillis - now)
                    val baseElapsed = SystemClock.elapsedRealtime() + remainMs
                    views.setViewVisibility(R.id.chronometer_rest, View.VISIBLE)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        views.setChronometerCountDown(R.id.chronometer_rest, true)
                    }
                    views.setChronometer(R.id.chronometer_rest, baseElapsed, null, true)

                    views.setViewVisibility(R.id.action_bar, View.VISIBLE)
                    configurePrimaryWorkoutButton(context, views, snapshot, R.drawable.widget_btn_primary_rest, widgetId)
                    views.setViewVisibility(R.id.btn_secondary, View.VISIBLE)
                    views.setTextViewText(R.id.btn_secondary, "+30秒")
                    views.setTextColor(R.id.btn_secondary, Color.parseColor("#FF3854C2"))
                    views.setOnClickPendingIntent(R.id.btn_secondary, actionPendingIntent(context, ACTION_EXTEND_REST, 102))
                    views.setViewVisibility(R.id.btn_tertiary, View.VISIBLE)
                    views.setTextViewText(R.id.btn_tertiary, "跳过休息")
                    views.setOnClickPendingIntent(R.id.btn_tertiary, actionPendingIntent(context, ACTION_SKIP_REST, 103))
                }

                is NornirWidgetDisplayKind.WorkoutActive -> {
                    views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_train)
                    views.setTextColor(R.id.tv_kicker, Color.parseColor("#FF147357"))
                    views.setTextViewText(R.id.tv_kicker, "${snapshot.planTitle.ifBlank { "训练进行中" }} · ${snapshot.completedPlannedSets}/${max(1, snapshot.totalPlannedSets)} 组")
                    val cur = snapshot.currentExercise
                    views.setTextViewText(
                        R.id.tv_title,
                        if (snapshot.allPlannedSetsCompleted) "计划组数全部完成！" else (cur?.equipmentName ?: "训练进行中")
                    )
                    views.setTextViewText(R.id.tv_subtitle, cur?.formattedTarget ?: "点击继续记录")

                    views.setViewVisibility(R.id.action_bar, View.VISIBLE)
                    configurePrimaryWorkoutButton(context, views, snapshot, R.drawable.widget_btn_primary_train, widgetId)
                    views.setViewVisibility(R.id.btn_secondary, View.VISIBLE)
                    views.setTextViewText(R.id.btn_secondary, "+30秒休息")
                    views.setTextColor(R.id.btn_secondary, Color.parseColor("#FF147357"))
                    views.setOnClickPendingIntent(R.id.btn_secondary, actionPendingIntent(context, ACTION_EXTEND_REST, 102))
                }

                is NornirWidgetDisplayKind.MealtimeNudge -> {
                    val nudge = kind.nudge
                    views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_meals)
                    views.setTextColor(R.id.tv_kicker, Color.parseColor("#FFAB4C05"))
                    val timeHint = if (nudge.isLearned) "常在 ${nudge.formattedTypicalTime}" else "参考 ${nudge.formattedTypicalTime}"
                    views.setTextViewText(R.id.tv_kicker, "🍽️ ${nudge.slot.title}时间 · $timeHint")
                    views.setTextViewText(R.id.tv_title, nudge.slot.cuteHeadline)
                    val remKcal = max(0, snapshot.dailyCalorieGoal - snapshot.todayCalories)
                    views.setTextViewText(R.id.tv_subtitle, "${nudge.slot.cutePrompt} · 还可摄入 ${intFmt.format(remKcal)} kcal")

                    views.setViewVisibility(R.id.action_bar, View.VISIBLE)
                    views.setInt(R.id.btn_primary, "setBackgroundResource", R.drawable.widget_btn_primary_meals)
                    views.setTextViewText(R.id.btn_primary, "去记${nudge.slot.title}")
                    views.setOnClickPendingIntent(R.id.btn_primary, openAppPendingIntent(context, "meals", widgetId + 1000))
                }

                is NornirWidgetDisplayKind.WorkoutPlanned -> {
                    views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_train)
                    views.setTextColor(R.id.tv_kicker, Color.parseColor("#FF147357"))
                    views.setTextViewText(R.id.tv_kicker, "今日训练计划")
                    views.setTextViewText(R.id.tv_title, snapshot.planTitle.ifBlank { "准备开练" })
                    views.setTextViewText(R.id.tv_subtitle, "${max(1, snapshot.exercises.size)} 个动作 · 共 ${max(1, snapshot.totalPlannedSets)} 组")

                    views.setViewVisibility(R.id.action_bar, View.VISIBLE)
                    views.setInt(R.id.btn_primary, "setBackgroundResource", R.drawable.widget_btn_primary_train)
                    views.setTextViewText(R.id.btn_primary, "▶ 开始训练")
                    views.setOnClickPendingIntent(R.id.btn_primary, actionPendingIntent(context, ACTION_START_WORKOUT, 100))
                }

                is NornirWidgetDisplayKind.WorkoutCompleted -> {
                    views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_legend)
                    views.setTextColor(R.id.tv_kicker, Color.parseColor("#FF9E6300"))
                    views.setTextViewText(R.id.tv_kicker, snapshot.milestoneTier.badgeText)
                    views.setTextViewText(R.id.tv_title, "今日训练已完成")
                    views.setTextViewText(
                        R.id.tv_subtitle,
                        "完成 ${snapshot.todayCompletedSets} 组 · 容量 ${intFmt.format(snapshot.todayTotalVolumeKg)} kg · 累计 ${snapshot.totalTrainingDays} 天"
                    )
                }

                is NornirWidgetDisplayKind.RestDay -> {
                    views.setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_rest)
                    views.setTextColor(R.id.tv_kicker, Color.parseColor("#FF3854C2"))
                    views.setTextViewText(R.id.tv_kicker, "休息充电日")
                    views.setTextViewText(R.id.tv_title, "今天是休息日")
                    views.setTextViewText(R.id.tv_subtitle, "累计锻炼 ${snapshot.totalTrainingDays} 天 · 本周已练 ${snapshot.trainedDaysThisWeek} 天")
                }

                is NornirWidgetDisplayKind.StreakShowcase -> {
                    val tier = kind.tier
                    val bgRes = when (tier) {
                        NonoMilestoneTier.FIRE -> R.drawable.widget_bg_meals
                        NonoMilestoneTier.LEGEND -> R.drawable.widget_bg_legend
                        else -> R.drawable.widget_bg_train
                    }
                    val accentHex = when (tier) {
                        NonoMilestoneTier.FIRE -> "#FFAB4C05"
                        NonoMilestoneTier.LEGEND -> "#FF9E6300"
                        else -> "#FF147357"
                    }
                    views.setInt(R.id.widget_root, "setBackgroundResource", bgRes)
                    views.setTextColor(R.id.tv_kicker, Color.parseColor(accentHex))
                    views.setTextViewText(R.id.tv_kicker, tier.badgeText)
                    views.setTextViewText(R.id.tv_title, "累计锻炼 ${snapshot.totalTrainingDays} 天")
                    views.setTextViewText(
                        R.id.tv_subtitle,
                        tier.encouragement(snapshot.totalTrainingDays, snapshot.trainedDaysThisWeek)
                    )
                }
            }

            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    private fun configurePrimaryWorkoutButton(
        context: Context,
        views: RemoteViews,
        snapshot: com.nornir.app.domain.NornirWidgetSnapshot,
        bgRes: Int,
        widgetId: Int
    ) {
        views.setInt(R.id.btn_primary, "setBackgroundResource", bgRes)
        when {
            snapshot.allPlannedSetsCompleted -> {
                views.setTextViewText(R.id.btn_primary, "去结束训练")
                views.setOnClickPendingIntent(R.id.btn_primary, openAppPendingIntent(context, "train_active", widgetId + 2000))
            }
            snapshot.canQuickAddStrengthSet -> {
                views.setTextViewText(R.id.btn_primary, "+1 组")
                views.setOnClickPendingIntent(R.id.btn_primary, actionPendingIntent(context, ACTION_COMPLETE_SET, 101))
            }
            else -> {
                views.setTextViewText(R.id.btn_primary, "继续训练")
                views.setOnClickPendingIntent(R.id.btn_primary, openAppPendingIntent(context, "train_active", widgetId + 2000))
            }
        }
    }

    private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, NornirAppWidgetProvider::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openAppPendingIntent(context: Context, target: String, reqCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_WIDGET_TARGET, target)
        }
        return PendingIntent.getActivity(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val EXTRA_WIDGET_TARGET = "nornir_widget_target"
        const val ACTION_START_WORKOUT = "com.nornir.app.widget.ACTION_START_WORKOUT"
        const val ACTION_COMPLETE_SET = "com.nornir.app.widget.ACTION_COMPLETE_SET"
        const val ACTION_EXTEND_REST = "com.nornir.app.widget.ACTION_EXTEND_REST"
        const val ACTION_SKIP_REST = "com.nornir.app.widget.ACTION_SKIP_REST"

        private val INTERACTIVE_ACTIONS = setOf(
            ACTION_START_WORKOUT,
            ACTION_COMPLETE_SET,
            ACTION_EXTEND_REST,
            ACTION_SKIP_REST
        )

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var lastAction: String? = null
        @Volatile private var lastActionElapsedMs: Long = 0L

        fun refreshAll(context: Context) {
            val appCtx = context.applicationContext
            val mgr = AppWidgetManager.getInstance(appCtx)
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, NornirAppWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val intent = Intent(appCtx, NornirAppWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            appCtx.sendBroadcast(intent)
        }
    }
}
