package com.nornir.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import androidx.room.withTransaction
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.nornir.app.MainActivity
import com.nornir.app.NornirApplication
import com.nornir.app.R
import com.nornir.app.domain.NornirWidgetSnapshot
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
                intent.data?.let { handleInteractiveAction(context, action, it) }
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, NornirAppWidgetProvider::class.java))
                updateWidgetsInternal(context, mgr, ids)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handleInteractiveAction(context: Context, action: String, target: Uri) {
        val app = NornirApplication.from(context.applicationContext)
        val dao = app.database.workoutDao()
        val config = app.configStore.currentConfig()
        val now = System.currentTimeMillis()
        val today = LocalDate.now()
        val todayKey = DayKeyFormatter.dayKey(today)
        val sessionId = target.getQueryParameter("session")

        val logged = app.database.withTransaction {
            val sessions = dao.getAllSessions()
            if (action == ACTION_START_WORKOUT) {
                if (target.getQueryParameter("day") != todayKey) return@withTransaction null
                val planned = if (sessionId != null) {
                    NornirWidgetSnapshotBuilder.actionSession(sessions, sessionId, todayKey) ?: return@withTransaction null
                } else {
                    // A weekly preview has no persisted session ID yet. Match its exact day and rule.
                    if (sessions.any { it.dayKey == todayKey || it.status == WorkoutSessionStatus.IN_PROGRESS } ||
                        dao.getLogsForDay(todayKey).isNotEmpty()) return@withTransaction null
                    val plan = WorkoutPlanResolver.resolveWeeklyEntry(today, dao.getAllWeeklyPlans()) ?: return@withTransaction null
                    if (plan.id != target.getQueryParameter("weekly") || plan.isRestDay) return@withTransaction null
                    val template = app.database.workoutTemplateDao().getAllTemplates()
                        .firstOrNull { it.remoteKey == plan.templateKey } ?: return@withTransaction null
                    val equipment = app.database.equipmentDao().getAllEquipments().associateBy { it.remoteKey }
                    val items = WorkoutPlanResolver.buildSessionItems(template, dao.getAllLogs(), equipment)
                    WorkoutSessionEntity(
                        dayKey = todayKey, title = plan.title.ifBlank { template.name }, templateKey = template.remoteKey,
                        plannedItemsJson = WorkoutSessionEntity.encodeItems(items)
                    )
                }
                dao.upsertSession(planned.copy(
                    statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
                    startedAt = planned.startedAt ?: now, updatedAt = now
                ))
                return@withTransaction null
            }

            val live = NornirWidgetSnapshotBuilder.actionSession(sessions, sessionId) ?: return@withTransaction null
            if (action != ACTION_COMPLETE_SET) {
                val end = if (action == ACTION_EXTEND_REST) minOf(now + 600_000L, max(now, live.restEndsAt ?: now) + 30_000L) else null
                dao.upsertSession(live.copy(restEndsAt = end, updatedAt = now))
                return@withTransaction null
            }

            val logs = dao.getLogsForDay(live.dayKey).filter { it.sessionId == live.id }
            val exercise = NornirWidgetSnapshotBuilder.mapItems(live.decodedItems(), logs).firstOrNull { !it.isDone }
                ?: return@withTransaction null
            val index = exercise.nextSetIndex ?: return@withTransaction null
            if (exercise.isTimed || exercise.id != target.getQueryParameter("exercise") ||
                index.toString() != target.getQueryParameter("set")) return@withTransaction null
            dao.insertLog(WorkoutSetLogEntity(
                performedAt = now, dayKey = live.dayKey, sessionId = live.id, sessionItemId = exercise.id,
                equipmentKey = exercise.equipmentKey, equipmentNameSnapshot = exercise.equipmentName,
                categoryKeySnapshot = exercise.categoryKey, phaseRaw = exercise.phaseRaw,
                setIndex = index, weight = exercise.targetWeight, unit = exercise.unit, reps = exercise.targetReps
            ))
            app.database.equipmentDao().markEquipmentUsed(exercise.equipmentKey, now)
            val changed = WorkoutPlanResolver.recomputedPRLogs(exercise.equipmentKey, exercise.unit, dao.getAllLogs())
            if (changed.isNotEmpty()) dao.insertLogs(changed)
            dao.upsertSession(live.copy(restEndsAt = now + max(30, config.defaultRestSeconds) * 1000L, updatedAt = now))
            live
        } ?: return

        val date = DayKeyFormatter.dateFromDayKey(logged.dayKey) ?: return
        app.calendarSyncManager.syncWorkoutDay(date, dao.getLogsForDay(logged.dayKey), logged.title.takeIf { it.isNotBlank() })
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
                    views.setOnClickPendingIntent(R.id.btn_secondary, actionPendingIntent(context, ACTION_EXTEND_REST, snapshot))
                    views.setViewVisibility(R.id.btn_tertiary, View.VISIBLE)
                    views.setTextViewText(R.id.btn_tertiary, "跳过休息")
                    views.setOnClickPendingIntent(R.id.btn_tertiary, actionPendingIntent(context, ACTION_SKIP_REST, snapshot))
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
                    views.setOnClickPendingIntent(R.id.btn_secondary, actionPendingIntent(context, ACTION_EXTEND_REST, snapshot))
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
                    val choose = snapshot.needsSessionPicker
                    views.setTextViewText(R.id.tv_subtitle, when {
                        choose -> "打开训练页选择本场"
                        snapshot.exercises.isEmpty() -> "开始后添加动作"
                        else -> "${snapshot.exercises.size} 个动作 · 共 ${snapshot.totalPlannedSets} 组"
                    })
                    views.setViewVisibility(R.id.action_bar, View.VISIBLE)
                    views.setInt(R.id.btn_primary, "setBackgroundResource", R.drawable.widget_btn_primary_train)
                    views.setTextViewText(R.id.btn_primary, if (choose) "选择场次" else "▶ 开始本场")
                    views.setOnClickPendingIntent(R.id.btn_primary,
                        if (choose) openAppPendingIntent(context, "train", widgetId + 1000)
                        else actionPendingIntent(context, ACTION_START_WORKOUT, snapshot)
                    )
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
        snapshot: NornirWidgetSnapshot,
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
                views.setOnClickPendingIntent(R.id.btn_primary, actionPendingIntent(context, ACTION_COMPLETE_SET, snapshot))
            }
            else -> {
                views.setTextViewText(R.id.btn_primary, "继续训练")
                views.setOnClickPendingIntent(R.id.btn_primary, openAppPendingIntent(context, "train_active", widgetId + 2000))
            }
        }
    }

    private fun actionPendingIntent(context: Context, action: String, snapshot: NornirWidgetSnapshot): PendingIntent {
        // Intent extras alone do not distinguish PendingIntents. Keep stale widgets bound to their own session.
        val target = Uri.Builder().scheme("nornir").authority("widget").appendQueryParameter("day", snapshot.dayKey)
        snapshot.sessionId?.let { target.appendQueryParameter("session", it) }
        snapshot.weeklyPlanId?.let { target.appendQueryParameter("weekly", it) }
        if (action == ACTION_COMPLETE_SET) {
            val exercise = snapshot.currentExercise
            target.appendQueryParameter("exercise", exercise?.id)
            target.appendQueryParameter("set", exercise?.nextSetIndex.toString())
        }
        val intent = Intent(context, NornirAppWidgetProvider::class.java).setAction(action).setData(target.build())
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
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
