package com.nornir.app.ui.train

import com.nornir.app.ui.theme.DashboardDateRow
import com.nornir.app.ui.theme.DashboardWeek
import java.time.YearMonth
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.painterResource
import com.nornir.app.domain.NonoMascotPose
import com.nornir.app.domain.NonoMilestoneTier
import com.nornir.app.widget.NornirAppWidgetProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.withTransaction
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.BodyMetricRecordEntity
import com.nornir.app.data.local.WeeklyPlanEntryEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSessionItem
import com.nornir.app.data.local.WorkoutSessionStatus
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.local.WorkoutTemplateEntity
import com.nornir.app.data.local.WorkoutTemplateItem
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.L10n
import com.nornir.app.domain.WorkoutAnalytics
import com.nornir.app.domain.WorkoutCalorieEstimator
import com.nornir.app.domain.WorkoutPlanResolver
import com.nornir.app.domain.tr
import com.nornir.app.domain.trPick
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.R
import com.nornir.app.ui.theme.NornirDashboard
import com.nornir.app.ui.theme.NornirDashboardArt
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private enum class TrainSubTab(private val titleKey: String) {
    WORKOUT("训练"),
    BODY("身体");

    val title: String get() = L10n.t(titleKey)
}

private data class TaskBuilderRequest(
    val targetDate: LocalDate,
    val existingSession: WorkoutSessionEntity? = null
)

internal fun sessionsToConfirm(
    weeklyPreview: WorkoutSessionEntity?,
    confirmed: WorkoutSessionEntity
): List<WorkoutSessionEntity> =
    if (weeklyPreview != null && weeklyPreview.id != confirmed.id) listOf(weeklyPreview, confirmed)
    else listOf(confirmed)

private data class ActiveSessionTarget(
    val session: WorkoutSessionEntity,
    val openPickerOnAppear: Boolean = false
)

private data class CompletedExerciseLine(
    val id: String,
    val equipmentKey: String,
    val name: String,
    val isPR: Boolean,
    val summary: String,
    val isStrength: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainScreen(
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    onOpenAssistant: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAISettings: () -> Unit = onOpenSettings,
    pendingQuickLog: Boolean = false,
    onConsumeQuickLog: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val config by app.configStore.configFlow.collectAsState()
    val categories by app.database.equipmentDao().observeCategories().collectAsState(initial = emptyList())
    val equipments by app.database.equipmentDao().observeEquipments().collectAsState(initial = emptyList())
    val allLogs by app.database.workoutDao().observeAllLogs().collectAsState(initial = emptyList())
    val templates by app.database.workoutTemplateDao().observeAllTemplates().collectAsState(initial = emptyList())
    val allSessions by app.database.workoutDao().observeAllSessions().collectAsState(initial = emptyList())
    val weeklyPlanEntries by app.database.workoutDao().observeAllWeeklyPlans().collectAsState(initial = emptyList())
    val bodyRecords by app.database.bodyMetricDao().observeAllRecords().collectAsState(initial = emptyList())
    val allMeals by app.database.mealDao().observeAllMeals().collectAsState(initial = emptyList())
    val totalTrainingDays = remember(allLogs) { allLogs.map { it.dayKey }.toSet().size }

    LaunchedEffect(allLogs.size, allSessions.size, weeklyPlanEntries.size) {
        NornirAppWidgetProvider.refreshAll(context)
    }

    var activeSubTab by remember { mutableStateOf(TrainSubTab.WORKOUT) }
    var showMascotGallery by remember { mutableStateOf(false) }
    val activeEquipmentCount = remember(equipments) { equipments.count { !it.isArchived } }

    var taskBuilderRequest by remember { mutableStateOf<TaskBuilderRequest?>(null) }
    var activeSessionTarget by remember { mutableStateOf<ActiveSessionTarget?>(null) }
    var editingCompletedSession by remember { mutableStateOf<WorkoutSessionEntity?>(null) }
    var showWeeklyPlanEditor by remember { mutableStateOf(false) }
    var showMonthlyHistory by remember { mutableStateOf(false) }
    var showInsightsSheet by remember { mutableStateOf(false) }
    var showCatalogSheet by remember { mutableStateOf(false) }
    var showTemplateManager by remember { mutableStateOf(false) }
    var editingTemplate by remember { mutableStateOf<WorkoutTemplateEntity?>(null) }
    var showCreateTemplate by remember { mutableStateOf(false) }
    var historyTarget by remember { mutableStateOf<Triple<String, String, Color>?>(null) }

    var saveTemplateSource by remember { mutableStateOf<WorkoutSessionEntity?>(null) }
    var saveTemplateName by remember { mutableStateOf("") }
    var sessionPendingDelete by remember { mutableStateOf<WorkoutSessionEntity?>(null) }
    var showDeletePlannedConfirm by remember { mutableStateOf(false) }
    var showDeleteLegacyConfirm by remember { mutableStateOf(false) }
    var calendarSyncMessage by remember { mutableStateOf<String?>(null) }

    // Per-session independent expand/collapse state
    var expandedSessionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isLegacyExpanded by remember { mutableStateOf(false) }

    // Body subtab modal state
    var showLogWeightSheet by remember { mutableStateOf(false) }
    var editingWeight by remember { mutableStateOf<BodyMetricRecordEntity?>(null) }
    var showBodyFatSheet by remember { mutableStateOf(false) }
    var showBodyProfileSheet by remember { mutableStateOf(false) }
    var detailBodyRecord by remember { mutableStateOf<BodyMetricRecordEntity?>(null) }

    val equipmentByKey = remember(equipments) { equipments.associateBy { it.remoteKey } }
    val templateByKey = remember(templates) { templates.associateBy { it.remoteKey } }

    val today = remember { LocalDate.now() }
    val selectedDayKey = remember(selectedDate) { DayKeyFormatter.dayKey(selectedDate) }
    val activeInProgressSession = remember(allSessions) {
        allSessions.firstOrNull { it.status == WorkoutSessionStatus.IN_PROGRESS }
    }

    val selectedDaySessions = remember(allSessions, selectedDayKey) {
        allSessions.filter { it.dayKey == selectedDayKey }.sortedBy { it.startedAt ?: it.updatedAt }
    }
    val selectedDayInProgressList = remember(selectedDaySessions) {
        selectedDaySessions.filter { it.status == WorkoutSessionStatus.IN_PROGRESS }
    }
    val selectedDayPlannedList = remember(selectedDaySessions) {
        selectedDaySessions.filter { it.status == WorkoutSessionStatus.PLANNED }.sortedBy { it.updatedAt }
    }
    val selectedDayCompletedList = remember(selectedDaySessions) {
        selectedDaySessions.filter { it.status == WorkoutSessionStatus.COMPLETED }.sortedBy { it.startedAt ?: it.updatedAt }
    }

    val selectedDayLogs = remember(allLogs, selectedDayKey) {
        allLogs.filter { it.dayKey == selectedDayKey }.sortedBy { it.performedAt }
    }
    val selectedDayLegacyLogs = remember(selectedDayLogs) {
        selectedDayLogs.filter { it.sessionId == null }
    }
    val resolvedWeeklyPlan = remember(selectedDate, weeklyPlanEntries) {
        WorkoutPlanResolver.resolveWeeklyEntry(selectedDate, weeklyPlanEntries)
    }

    // A weekly plan is a preview until the user explicitly saves or starts a session.
    val weeklyPreview = remember(selectedDate, selectedDaySessions, selectedDayLegacyLogs, resolvedWeeklyPlan, templateByKey, allLogs, equipmentByKey) {
        val plan = resolvedWeeklyPlan ?: return@remember null
        if (selectedDaySessions.isNotEmpty() || selectedDayLegacyLogs.isNotEmpty() || plan.isRestDay) return@remember null
        val template = plan.templateKey?.let(templateByKey::get)
        val items = template?.let { WorkoutPlanResolver.buildSessionItems(it, allLogs, equipmentByKey) }.orEmpty()
        WorkoutSessionEntity(
            dayKey = selectedDayKey,
            title = plan.title.ifBlank { template?.name ?: "今日训练" },
            templateKey = plan.templateKey,
            plannedItemsJson = WorkoutSessionEntity.encodeItems(items)
        )
    }
    val plans = if (weeklyPreview == null) selectedDayPlannedList else listOf(weeklyPreview)
    val selectedDayCardCount = selectedDayInProgressList.size + plans.size + selectedDayCompletedList.size +
        if (selectedDayLegacyLogs.isNotEmpty()) 1 else 0
    val isMultiSessionDay = selectedDayCardCount >= 2
    val hasGlobalActiveWorkout = activeInProgressSession != null

    val calendarWeekLoads = remember(allLogs, selectedDate) {
        WorkoutAnalytics.calendarWeekMuscleLoad(allLogs, selectedDate)
    }
    val completedDayKeys = remember(allSessions) {
        allSessions.filter { it.status == WorkoutSessionStatus.COMPLETED }.map { it.dayKey }.toSet()
    }
    val legacyDayKeys = remember(allLogs) {
        allLogs.filter { it.sessionId == null }.map { it.dayKey }.toSet()
    }

    fun openNewTaskBuilder() {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        taskBuilderRequest = TaskBuilderRequest(selectedDate)
    }

    fun confirmSession(session: WorkoutSessionEntity) {
        val start = session.status == WorkoutSessionStatus.IN_PROGRESS
        scope.launch {
            val dao = app.database.workoutDao()
            val saved = app.database.withTransaction {
                if (start && dao.getAllSessions().any { it.status == WorkoutSessionStatus.IN_PROGRESS }) return@withTransaction false
                if (weeklyPreview != null) {
                    dao.upsertWeeklyPlan(DayPlanDraft().entry(selectedDate, false, weeklyPlanEntries))
                }
                dao.upsertSessions(sessionsToConfirm(weeklyPreview, session))
                true
            }
            if (!saved) return@launch
            taskBuilderRequest = null
            if (start) activeSessionTarget = ActiveSessionTarget(session, openPickerOnAppear = session.decodedItems().isEmpty())
        }
    }

    LaunchedEffect(pendingQuickLog) {
        if (pendingQuickLog) {
            onConsumeQuickLog()
            activeSubTab = TrainSubTab.WORKOUT
            val live = activeInProgressSession
            if (live != null) {
                activeSessionTarget = ActiveSessionTarget(live)
            } else {
                openNewTaskBuilder()
            }
        }
    }

    val isWorkout = activeSubTab == TrainSubTab.WORKOUT
    NornirDashboard(
        title = activeSubTab.title,
        shortcut = if (isWorkout) TrainSubTab.BODY.title else TrainSubTab.WORKOUT.title,
        onShortcut = {
            activeSubTab = if (isWorkout) TrainSubTab.BODY else TrainSubTab.WORKOUT
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        },
        onOpenAssistant = onOpenAssistant,
        onOpenSettings = onOpenSettings
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 108.dp
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "date_strip") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DashboardDateRow(
                            month = YearMonth.from(selectedDate),
                            onPickDate = { showMonthlyHistory = true },
                            action = if (isWorkout) trPick("周计划", "週計畫", "Weekly plan", "週間プラン") else tr("身体目标"),
                            onAction = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (isWorkout) showWeeklyPlanEditor = true else showBodyProfileSheet = true
                            },
                            onToday = if (selectedDate == today) null else ({
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectDate(today)
                            })
                        )
                        if (isWorkout) {
                            DashboardWeek(selectedDate, today, NornirColors.TrainFilledAccent, onSelectDate) { date ->
                                val key = DayKeyFormatter.dayKey(date)
                                val sessions = allSessions.filter { it.dayKey == key }
                                val legacy = key in legacyDayKeys
                                val plan = WorkoutPlanResolver.resolveWeeklyEntry(date, weeklyPlanEntries)
                                val planned = sessions.any { it.status == WorkoutSessionStatus.PLANNED } ||
                                    (sessions.isEmpty() && !legacy && plan != null && !plan.isRestDay && (plan.title.isNotBlank() || plan.templateKey != null))
                                val session = sessions.firstOrNull { it.status != WorkoutSessionStatus.PLANNED } ?: sessions.firstOrNull()
                                val badge = when {
                                    sessions.size > 1 -> trPick("${sessions.size}场", "${sessions.size}場", "${sessions.size}×", "${sessions.size}件")
                                    session != null -> WorkoutPlanResolver.shortBadge(session.title, session.templateKey)
                                    legacy -> trPick("自由", "自由", "Free", "自由")
                                    plan != null -> WorkoutPlanResolver.shortBadge(plan.title, plan.templateKey, plan.isRestDay)
                                    else -> ""
                                }
                                val label = when (badge) {
                                    "全身" -> trPick(badge, badge, "Full", "全身")
                                    "胸臂" -> trPick(badge, badge, "Push", "胸腕")
                                    "背臂" -> trPick(badge, badge, "Pull", "背腕")
                                    "肩腹" -> trPick(badge, badge, "Sh/Abs", "肩腹")
                                    "腿臀" -> trPick(badge, badge, "Legs", "脚")
                                    "有氧" -> trPick(badge, badge, "Cardio", "有酸素")
                                    "拉伸" -> trPick(badge, badge, "Flex", "伸展")
                                    else -> tr(badge)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (label.isNotBlank() && label != "—") {
                                        Text(
                                            label, fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f, fill = false), maxLines = 1
                                        )
                                    }
                                    when {
                                        sessions.any { it.status == WorkoutSessionStatus.IN_PROGRESS } ->
                                            Box(Modifier.size(9.dp).border(2.dp, NornirColors.TrainAccent, CircleShape))
                                        planned && date < today ->
                                            Box(Modifier.size(6.dp).border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
                                        planned -> Box(Modifier.size(5.dp).background(NornirColors.TrainAccent, CircleShape))
                                        legacy || sessions.any { it.status == WorkoutSessionStatus.COMPLETED } ->
                                            Icon(Icons.Rounded.Check, tr("已完成"), Modifier.size(12.dp), tint = NornirColors.TrainAccent)
                                    }
                                }
                            }
                        }
                    }
                }
                if (activeSubTab == TrainSubTab.WORKOUT) {
                    if (activeInProgressSession != null && activeInProgressSession.dayKey != selectedDayKey) {
                        item(key = "live_other_day") {
                            NornirCard(
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                onClick = { activeSessionTarget = ActiveSessionTarget(activeInProgressSession) }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(16.dp))
                                    Text(
                                        "${tr("进行中")} · ${tr(activeInProgressSession.title.ifBlank { "训练" })}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(tr("继续训练"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    // Section 2: Composable Day Workout Area ("One Summary per Day, One Card per Session")
                    item(key = "hero_task_card") {
                        fun triggerCalendarSync() {
                            scope.launch {
                                if (!app.calendarSyncManager.hasCalendarPermission()) {
                                    calendarSyncMessage = "请先在「设置 → 系统联动 → 训练同步到系统日历」中授予日历权限。"
                                } else {
                                    val ok = app.calendarSyncManager.syncWorkoutDay(
                                        date = selectedDate,
                                        logs = selectedDayLogs
                                    )
                                    calendarSyncMessage = if (ok) {
                                        "已同步 ${DayKeyFormatter.monthDayLabel(selectedDate)} 的训练记录到系统日历。"
                                    } else {
                                        "同步失败，请检查系统日历权限或本地日历账户。"
                                    }
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (selectedDayCardCount > 0) {
                                WorkoutDayHeader(selectedDate, today, selectedDayCardCount, ::openNewTaskBuilder)
                            }
                            if (!isMultiSessionDay && selectedDayCompletedList.isEmpty() && selectedDayLegacyLogs.isEmpty()) {
                                NornirDashboardArt(
                                    R.drawable.nornir_train,
                                    if (selectedDayCardCount == 0) Modifier else Modifier.height(145.dp)
                                )
                            }
                            if (selectedDayCardCount == 0) {
                                val weekly = resolvedWeeklyPlan
                                when {
                                    weekly?.isRestDay == true -> {
                                        val nextHint = remember(selectedDate, weeklyPlanEntries, templateByKey) {
                                            (1L..7L).firstNotNullOfOrNull { offset ->
                                                val nextDate = selectedDate.plusDays(offset)
                                                val entry = WorkoutPlanResolver.resolveWeeklyEntry(nextDate, weeklyPlanEntries)
                                                if (entry != null && !entry.isRestDay && (entry.title.isNotBlank() || entry.templateKey != null)) {
                                                    val wd = DayKeyFormatter.weekdayFullLabel(nextDate.dayOfWeek.value)
                                                    val name = entry.title.ifBlank { entry.templateKey?.let { templateByKey[it]?.name } ?: "训练" }
                                                    L10n.pick("下一次训练 · $wd，$name", "下次訓練 · $wd，$name", "Next · $wd, ${L10n.t(name)}", "次回 · $wd、${L10n.t(name)}")
                                                } else null
                                            }
                                        }
                                        EmptyWorkoutDay(
                                            dateKicker = dateKicker(selectedDate, today),
                                            isToday = selectedDate == today,
                                            isRest = true,
                                            totalTrainingDays = totalTrainingDays,
                                            hint = nextHint ?: trPick("给肌肉充分恢复的时间，随时也可以临时加练。", "讓肌肉充分恢復，也可以臨時加練。", "Take time to recover, or add an extra session.", "しっかり休んで、必要ならトレーニングを追加できます。"),
                                            onOpenMascot = { showMascotGallery = true },
                                            onCreateTask = ::openNewTaskBuilder
                                        )
                                    }
                                    else -> {
                                        EmptyWorkoutDay(
                                            dateKicker = dateKicker(selectedDate, today),
                                            isToday = selectedDate == today,
                                            isRest = false,
                                            totalTrainingDays = totalTrainingDays,
                                            hint = trPick("从模板导入，或自由选择要练的动作。", "從範本匯入，或自由選擇要練的動作。", "Choose a template or pick your own exercises.", "テンプレートから読み込むか、種目を選べます。"),
                                            onOpenMascot = { showMascotGallery = true },
                                            onCreateTask = ::openNewTaskBuilder
                                        )
                                    }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    // 1. In-Progress sessions pinned on top
                                    selectedDayInProgressList.forEach { live ->
                                        InProgressTaskCard(
                                            session = live,
                                            allLogs = allLogs,
                                            onContinue = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                activeSessionTarget = ActiveSessionTarget(live)
                                            },
                                            onDeleteSession = { sessionPendingDelete = live }
                                        )
                                    }

                                    // 2. Planned sessions next
                                    plans.forEach { planned ->
                                        val template = planned.templateKey?.let(templateByKey::get)
                                        val items = remember(planned, template, allLogs, equipmentByKey) {
                                            planned.decodedItems().ifEmpty {
                                                template?.let { WorkoutPlanResolver.buildSessionItems(it, allLogs, equipmentByKey) }.orEmpty()
                                            }
                                        }
                                        val title = planned.title.ifBlank { template?.name ?: tr("训练") }
                                        fun prepared() = planned.copy(
                                            title = title,
                                            plannedItemsJson = WorkoutSessionEntity.encodeItems(items)
                                        )
                                        PlannedTaskCard(
                                            title = title,
                                            items = items,
                                            isMultiSession = isMultiSessionDay,
                                            hasGlobalActiveWorkout = hasGlobalActiveWorkout,
                                            isExpanded = planned.id in expandedSessionIds,
                                            onToggleExpand = {
                                                expandedSessionIds = if (planned.id in expandedSessionIds) expandedSessionIds - planned.id
                                                else expandedSessionIds + planned.id
                                            },
                                            onAdjust = { taskBuilderRequest = TaskBuilderRequest(selectedDate, prepared()) },
                                            onDeletePlan = {
                                                if (planned.id == weeklyPreview?.id) showDeletePlannedConfirm = true
                                                else sessionPendingDelete = planned
                                            },
                                            onStartImmediately = {
                                                val now = System.currentTimeMillis()
                                                confirmSession(prepared().copy(
                                                    statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
                                                    startedAt = now, updatedAt = now
                                                ))
                                            }
                                        )
                                    }

                                    // 3. Completed sessions in chronological order, each its own independent card
                                    val effectiveBodyWeightKg = WorkoutCalorieEstimator.effectiveBodyWeightKg(
                                        latestRecordedKg = bodyRecords.firstOrNull { it.hasWeight }?.weightKg,
                                        sex = config.bodySex
                                    )
                                    selectedDayCompletedList.forEach { completed ->
                                        CompletedSessionReceiptCard(
                                            selectedDate = selectedDate,
                                            today = today,
                                            totalTrainingDays = totalTrainingDays,
                                            session = completed,
                                            dayLogs = selectedDayLogs,
                                            effectiveBodyWeightKg = effectiveBodyWeightKg,
                                            isMultiSession = isMultiSessionDay,
                                            isExpanded = completed.id in expandedSessionIds,
                                            onToggleExpand = {
                                                expandedSessionIds = if (completed.id in expandedSessionIds) {
                                                    expandedSessionIds - completed.id
                                                } else {
                                                    expandedSessionIds + completed.id
                                                }
                                            },
                                            onOpenMascot = { showMascotGallery = true },
                                            onOpenExerciseHistory = { key, name ->
                                                historyTarget = Triple(key, name, NornirColors.TrainAccent)
                                            },
                                            onReviewSession = { editingCompletedSession = completed },
                                            onSaveAsTemplate = {
                                                saveTemplateName = completed.title.ifBlank { "我的训练模板" }
                                                saveTemplateSource = completed
                                            },
                                            onSyncToCalendar = { triggerCalendarSync() },
                                            onDeleteSession = { sessionPendingDelete = completed }
                                        )
                                    }

                                    // 4. Legacy pre-session free logs cleanly separated at bottom
                                    if (selectedDayLegacyLogs.isNotEmpty()) {
                                        LegacyRecordedTaskCard(
                                            isToday = selectedDate == today,
                                            isMultiSession = isMultiSessionDay,
                                            totalTrainingDays = totalTrainingDays,
                                            logs = selectedDayLegacyLogs,
                                            isExpanded = isLegacyExpanded,
                                            onToggleExpand = { isLegacyExpanded = !isLegacyExpanded },
                                            onOpenMascot = { showMascotGallery = true },
                                            onOpenExerciseHistory = { key, name ->
                                                historyTarget = Triple(key, name, NornirColors.TrainAccent)
                                            },
                                            onSyncToCalendar = { triggerCalendarSync() },
                                            onDeleteDayLogs = { showDeleteLegacyConfirm = true }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isMultiSessionDay && selectedDate == today) {
                        item(key = "training_milestones") {
                            TextButton(onClick = { showMascotGallery = true }, modifier = Modifier.fillMaxWidth()) {
                                Image(painterResource(NonoMilestoneTier.forTrainingDays(totalTrainingDays).pose.drawableRes), null, Modifier.size(30.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("小诺伦成长档案"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    // Section 2.5: Quick Access Row (Templates & Equipment Catalog)
                    item(key = "workout_tools_row") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            NornirCard(
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showTemplateManager = true
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .background(NornirColors.TrainAccent.copy(alpha = 0.12f), RoundedCornerShape(9.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.ViewList,
                                            contentDescription = null,
                                            tint = NornirColors.TrainAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            tr("训练模板"),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            trPick("${templates.size} 个模板", "${templates.size} 個範本", "${templates.size} saved", "${templates.size} 件"),
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            NornirCard(
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 14.dp),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showCatalogSheet = true
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .background(NornirColors.TrainAccent.copy(alpha = 0.12f), RoundedCornerShape(9.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.FitnessCenter,
                                            contentDescription = null,
                                            tint = NornirColors.TrainAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            tr("器械库"),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            trPick("$activeEquipmentCount 项器械", "$activeEquipmentCount 項器械", "$activeEquipmentCount items", "$activeEquipmentCount 件"),
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Section 3: Unified NornirCard Weekly Heatmap Entry
                    item(key = "weekly_heatmap_entry") {
                        val covered = calendarWeekLoads.count { it.setsCount > 0 }
                        val totalSets = calendarWeekLoads.sumOf { it.setsCount }
                        NornirCard(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showInsightsSheet = true
                            }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.BarChart, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(20.dp))
                                Text(tr("本周肌群热力图"), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                if (totalSets > 0) {
                                    Text(trPick("$covered/6 肌群 · $totalSets 组", "$covered/6 肌群 · $totalSets 組", "$covered/6 · $totalSets sets", "$covered/6 部位 · $totalSets セット"), style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                } else {
                    item(key = "body_metrics_section") {
                        BodyMetricsSection(
                            selectedDate = selectedDate,
                            allRecords = bodyRecords,
                            config = config,
                            onToggleWeightUnit = {
                                scope.launch {
                                    app.configStore.setBodyWeightUnit(if (config.bodyWeightUnit == "kg") "jin" else "kg")
                                }
                            },
                            onOpenLogWeight = { showLogWeightSheet = true },
                            onEditWeight = { editingWeight = it },
                            onOpenBodyFatEstimator = { showBodyFatSheet = true },
                            onOpenProfileGoal = { showBodyProfileSheet = true },
                            onSelectRecordDetail = { detailBodyRecord = it }
                        )
                    }
                }
            }
        }
    }

    // Sheets
    taskBuilderRequest?.let { req ->
        WorkoutTaskBuilderSheet(
            targetDate = req.targetDate,
            existingSession = req.existingSession,
            hasActiveSessionElsewhere = hasGlobalActiveWorkout,
            categories = categories,
            equipments = equipments,
            allLogs = allLogs,
            templates = templates,
            onConfirm = ::confirmSession,
            onDismiss = { taskBuilderRequest = null }
        )
    }

    activeSessionTarget?.let { target ->
        ActiveWorkoutSessionSheet(
            session = target.session,
            categories = categories,
            equipments = equipments,
            allLogs = allLogs,
            defaultRestSeconds = config.defaultRestSeconds,
            openPickerOnAppear = target.openPickerOnAppear,
            onDismiss = { activeSessionTarget = null }
        )
    }

    editingCompletedSession?.let { completed ->
        CompletedWorkoutEditorSheet(
            session = completed,
            allLogs = allLogs,
            onDismiss = { editingCompletedSession = null }
        )
    }

    if (showWeeklyPlanEditor) {
        WeeklyPlanEditorSheet(
            referenceDate = selectedDate,
            templates = templates,
            existingEntries = weeklyPlanEntries,
            allSessions = allSessions,
            allLogs = allLogs,
            onDismiss = { showWeeklyPlanEditor = false }
        )
    }

    if (showMonthlyHistory) {
        MonthlyHistorySheet(
            selectedDate = selectedDate,
            completedDayKeys = completedDayKeys,
            legacyDayKeys = legacyDayKeys,
            onSelectDate = onSelectDate,
            onDismiss = { showMonthlyHistory = false }
        )
    }

    if (showInsightsSheet) {
        WorkoutInsightsSheet(
            referenceDate = selectedDate,
            allLogs = allLogs,
            loads = calendarWeekLoads,
            onOpenExerciseHistory = { key, name, accent -> historyTarget = Triple(key, name, accent) },
            onDismiss = { showInsightsSheet = false }
        )
    }

    if (showCatalogSheet) {
        EquipmentCatalogSheet(
            categories = categories,
            equipments = equipments,
            allLogs = allLogs,
            onDismiss = { showCatalogSheet = false }
        )
    }

    if (showTemplateManager) {
        TemplateManagerSheet(
            templates = templates,
            onCreateTemplate = { showCreateTemplate = true },
            onEditTemplate = { editingTemplate = it },
            onDismiss = { showTemplateManager = false }
        )
    }

    if (showCreateTemplate) {
        WorkoutTemplateEditorSheet(
            existingTemplate = null,
            categories = categories,
            equipments = equipments,
            allLogs = allLogs,
            onDismiss = { showCreateTemplate = false }
        )
    }

    editingTemplate?.let { tpl ->
        WorkoutTemplateEditorSheet(
            existingTemplate = tpl,
            categories = categories,
            equipments = equipments,
            allLogs = allLogs,
            onDismiss = { editingTemplate = null }
        )
    }

    historyTarget?.let { (eqKey, eqName, accent) ->
        ExerciseHistorySheet(
            equipmentKey = eqKey,
            equipmentName = eqName,
            accentColor = accent,
            allLogs = allLogs,
            onDismiss = { historyTarget = null }
        )
    }

    saveTemplateSource?.let { source ->
        AlertDialog(
            onDismissRequest = { saveTemplateSource = null },
            title = { Text(tr("存为训练模板")) },
            text = {
                OutlinedTextField(
                    value = saveTemplateName,
                    onValueChange = { saveTemplateName = it },
                    label = { Text("模板名称") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = saveTemplateName.trim().isNotEmpty(),
                    onClick = {
                        val clean = saveTemplateName.trim()
                        val tItems = source.decodedItems().map { item ->
                            WorkoutTemplateItem(
                                equipmentKey = item.equipmentKey,
                                equipmentName = item.equipmentName,
                                categoryKey = item.categoryKey,
                                phaseRaw = item.phaseRaw,
                                targetSets = item.targetSetsCount,
                                defaultReps = item.rows.firstOrNull()?.reps ?: 10,
                                defaultWeight = item.rows.firstOrNull()?.weight ?: 0.0,
                                defaultUnit = item.unit
                            )
                        }
                        if (tItems.isNotEmpty()) {
                            val tpl = WorkoutTemplateEntity(
                                name = clean,
                                subtitle = tItems.take(4).joinToString(" · ") { it.equipmentName },
                                symbolName = "dumbbell.fill",
                                colorToken = "mint",
                                itemsJson = WorkoutTemplateEntity.encodeItems(tItems),
                                sortOrder = 60,
                                isPreset = false
                            )
                            scope.launch { app.database.workoutTemplateDao().upsertTemplate(tpl) }
                        }
                        saveTemplateSource = null
                    }
                ) { Text("保存", fontWeight = FontWeight.Bold, color = NornirColors.TrainAccent) }
            },
            dismissButton = {
                TextButton(onClick = { saveTemplateSource = null }) { Text("取消") }
            }
        )
    }

    sessionPendingDelete?.let { target ->
        val linkedCount = remember(allLogs, target.id) { allLogs.count { it.sessionId == target.id } }
        val titleLabel = target.title.ifBlank { "训练记录" }
        val slotPrefix = sessionTimestampHeader(target)?.let { "$it · " } ?: ""
        AlertDialog(
            onDismissRequest = { sessionPendingDelete = null },
            title = { Text(if (target.status == WorkoutSessionStatus.PLANNED) "确认删除本场计划？" else "确认删除这场训练？") },
            text = {
                Text(
                    if (target.status == WorkoutSessionStatus.PLANNED) {
                        "将删除计划场次「$titleLabel」，不影响当天其他训练或训练模板。"
                    } else {
                        "将删除「$slotPrefix$titleLabel」及关联的 $linkedCount 条训练记录，并自动重新计算个人纪录与同步日历。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val toDelete = target
                    sessionPendingDelete = null
                    scope.launch {
                        val linked = allLogs.filter { it.sessionId == toDelete.id }
                        val affected = linked.filter { it.phase == WorkoutPhase.STRENGTH }.map { it.equipmentKey to it.unit }.toSet()
                        app.database.withTransaction {
                            linked.forEach { app.database.workoutDao().deleteLog(it) }
                            app.database.workoutDao().deleteSession(toDelete)
                            val remaining = app.database.workoutDao().getAllLogs()
                            val prChanges = affected.flatMap { (k, u) -> WorkoutPlanResolver.recomputedPRLogs(k, u, remaining) }
                            if (prChanges.isNotEmpty()) app.database.workoutDao().insertLogs(prChanges)
                        }
                        DayKeyFormatter.dateFromDayKey(toDelete.dayKey)?.let { d ->
                            app.calendarSyncManager.syncWorkoutDay(d, app.database.workoutDao().getLogsForDay(toDelete.dayKey))
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }) { Text("删除训练", color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { sessionPendingDelete = null }) { Text("取消") }
            }
        )
    }

    if (showDeletePlannedConfirm) {
        AlertDialog(
            onDismissRequest = { showDeletePlannedConfirm = false },
            title = { Text("删除当日训练计划？") },
            text = { Text("仅移除 ${DayKeyFormatter.monthDayLabel(selectedDate)} 的训练安排，不会影响其他日期或训练模板。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeletePlannedConfirm = false
                    scope.launch {
                        app.database.workoutDao().upsertWeeklyPlan(DayPlanDraft().entry(selectedDate, false, weeklyPlanEntries))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }) { Text("删除计划", color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeletePlannedConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showDeleteLegacyConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteLegacyConfirm = false },
            title = { Text("删除当日全部训练记录？") },
            text = { Text("将删除 ${DayKeyFormatter.monthDayLabel(selectedDate)} 的 ${selectedDayLegacyLogs.size} 条训练日志并重算个人纪录。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteLegacyConfirm = false
                    scope.launch {
                        val targets = selectedDayLegacyLogs
                        val affected = targets.filter { it.phase == WorkoutPhase.STRENGTH }.map { it.equipmentKey to it.unit }.toSet()
                        app.database.withTransaction {
                            targets.forEach { app.database.workoutDao().deleteLog(it) }
                            val remaining = app.database.workoutDao().getAllLogs()
                            val prChanges = affected.flatMap { (k, u) -> WorkoutPlanResolver.recomputedPRLogs(k, u, remaining) }
                            if (prChanges.isNotEmpty()) app.database.workoutDao().insertLogs(prChanges)
                        }
                        app.calendarSyncManager.syncWorkoutDay(selectedDate, app.database.workoutDao().getLogsForDay(selectedDayKey))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }) { Text("删除记录", color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteLegacyConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showLogWeightSheet || editingWeight != null) {
        LogWeightSheet(
            targetDate = selectedDate,
            initialWeightKg = bodyRecords.firstOrNull { it.hasWeight }?.weightKg ?: 70.0,
            editingRecord = editingWeight,
            config = config,
            onDismiss = {
                showLogWeightSheet = false
                editingWeight = null
            }
        )
    }
    if (showBodyFatSheet) {
        BodyFatEstimatorSheet(
            targetDate = selectedDate,
            latestWeightKg = bodyRecords.firstOrNull { it.hasWeight }?.weightKg ?: 0.0,
            config = config,
            onOpenSettings = onOpenAISettings,
            onDismiss = { showBodyFatSheet = false }
        )
    }
    if (showBodyProfileSheet) {
        BodyProfileGoalSheet(config = config, onDismiss = { showBodyProfileSheet = false })
    }
    if (showMascotGallery) {
        LittleNornGallerySheet(
            allLogs = allLogs,
            allMeals = allMeals,
            weeklyEntries = weeklyPlanEntries,
            onDismiss = { showMascotGallery = false }
        )
    }
    calendarSyncMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { calendarSyncMessage = null },
            title = { Text("系统日历同步") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { calendarSyncMessage = null }) { Text("好的") } }
        )
    }
    detailBodyRecord?.let { rec ->
        BodyMetricDetailSheet(
            record = rec,
            config = config,
            onEditWeight = {
                detailBodyRecord = null
                editingWeight = rec
            },
            onDelete = { scope.launch { app.database.bodyMetricDao().deleteRecord(rec) } },
            onDismiss = { detailBodyRecord = null }
        )
    }
}

// MARK: - Section 2: Composable Day Workout Cards ("One Summary per Day, One Card per Session")

@Composable
private fun WorkoutDayHeader(selectedDate: LocalDate, today: LocalDate, count: Int, onNew: () -> Unit) {
    val date = DayKeyFormatter.monthDayLabel(selectedDate)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (selectedDate == today) tr("今日训练") else trPick("${date}训练", "${date}訓練", date, "${date}のトレーニング"),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                trPick("$count 场", "$count 場", if (count == 1) "1 session" else "$count sessions", "$count 件"),
                style = MaterialTheme.typography.labelLarge.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(
            onClick = onNew,
            colors = ButtonDefaults.textButtonColors(
                containerColor = NornirColors.TrainAccent.copy(alpha = 0.12f),
                contentColor = NornirColors.TrainAccent
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Text(tr("新建训练"), fontWeight = FontWeight.SemiBold)
        }
    }
}

internal fun workoutSessionProgress(
    session: WorkoutSessionEntity,
    items: List<WorkoutSessionItem>,
    logs: List<WorkoutSetLogEntity>
): Map<String, Int> {
    val sets = logs.filter { it.sessionId == session.id }.groupBy { it.sessionItemId }
    return items.associate { item ->
        val done = sets[item.id].orEmpty().map { it.setIndex }.toSet()
        item.id to (1..item.targetSetsCount).count { it in done }
    }
}

@Composable
private fun InProgressTaskCard(
    session: WorkoutSessionEntity,
    allLogs: List<WorkoutSetLogEntity>,
    onContinue: () -> Unit,
    onDeleteSession: () -> Unit
) {
    val items = remember(session.plannedItemsJson) { session.decodedItems() }
    val progress = remember(session, items, allLogs) { workoutSessionProgress(session, items, allLogs) }
    val completed = items.count { progress.getValue(it.id) == it.targetSetsCount }
    val strength = items.filterNot { it.isTimed }
    val targetSets = strength.sumOf { it.targetSetsCount }
    val doneSets = strength.sumOf { progress.getValue(it.id) }
    val next = items.firstOrNull { progress.getValue(it.id) < it.targetSetsCount }
    var menu by remember(session.id) { mutableStateOf(false) }
    var elapsed by remember(session.id) { mutableLongStateOf(0L) }
    LaunchedEffect(session.id, session.startedAt) {
        val start = session.startedAt ?: System.currentTimeMillis()
        while (true) {
            elapsed = ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }
    NornirCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), onClick = onContinue) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr(session.title.ifBlank { "自由训练" }), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(tr("进行中"), style = MaterialTheme.typography.labelMedium, color = NornirColors.TrainAccent)
                Text(DayKeyFormatter.formatDurationMMSS(elapsed.toInt()), style = MaterialTheme.typography.titleMedium.tabular(), fontWeight = FontWeight.Bold)
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, trPick("本场训练操作", "本場訓練操作", "Workout options", "トレーニングの操作"))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(tr("删除本场训练"), color = NornirColors.Coral) }, onClick = { menu = false; onDeleteSession() })
                    }
                }
            }
            if (items.isNotEmpty()) {
                val done = progress.values.sum().toFloat() / items.sumOf { it.targetSetsCount }
                Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(NornirColors.TrainAccent.copy(alpha = 0.14f))) {
                    Box(Modifier.fillMaxWidth(done).fillMaxHeight().background(NornirColors.TrainAccent))
                }
                Text(
                    trPick("动作", "動作", "Exercises", "種目") + " $completed/${items.size}" +
                        if (targetSets > 0) " · ${trPick("力量组", "力量組", "Sets", "セット")} $doneSets/$targetSets" else "",
                    style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    if (next != null) L10n.equipmentName(next.equipmentKey, next.equipmentName)
                    else trPick("动作已完成，可进入结束训练", "動作已完成，可結束訓練", "All done. Resume to finish.", "全種目完了"),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium
                )
            }
            Button(
                onClick = onContinue, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White)
            ) {
                Text(tr("继续训练"), fontWeight = FontWeight.SemiBold)
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun CompletedSessionReceiptCard(
    selectedDate: LocalDate,
    today: LocalDate,
    totalTrainingDays: Int,
    session: WorkoutSessionEntity,
    dayLogs: List<WorkoutSetLogEntity>,
    effectiveBodyWeightKg: Double,
    isMultiSession: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenMascot: () -> Unit,
    onOpenExerciseHistory: (String, String) -> Unit,
    onReviewSession: () -> Unit,
    onSaveAsTemplate: () -> Unit,
    onSyncToCalendar: () -> Unit,
    onDeleteSession: () -> Unit
) {
    val sLogs = remember(dayLogs, session.id) { dayLogs.filter { it.sessionId == session.id } }
    val durationSec = session.durationSeconds.coerceAtLeast(0)
    val strengthLogs = sLogs.filter { it.phase == WorkoutPhase.STRENGTH }
    val cardioLogs = sLogs.filter { it.phase == WorkoutPhase.CARDIO }
    val totalVol = strengthLogs.sumOf { it.volumeInKg }
    val totalDist = sLogs.sumOf { max(0.0, it.distanceKm) }
    val totalKcal = remember(sLogs, session, effectiveBodyWeightKg) {
        WorkoutCalorieEstimator.dailyBurnSummary(sLogs, listOf(session), effectiveBodyWeightKg).totalBurnedKcal
    }
    val totalTimed = sLogs.filter { it.unit == "min" }.sumOf { it.durationMinutes }
    val isPureCardio = strengthLogs.isEmpty() && cardioLogs.isNotEmpty()
    val isOnlyWarmupOrStretch = strengthLogs.isEmpty() && cardioLogs.isEmpty()
    val lines = remember(sLogs) { buildCompletedLines(sLogs) }
    val defaultLimit = if (isMultiSession) 2 else 5
    val visibleLines = if (isExpanded) lines else lines.take(defaultLimit)
    val hiddenCount = (lines.size - defaultLimit).coerceAtLeast(0)
    val timeHeader = sessionTimestampHeader(session)
    val isToday = selectedDate == today
    val sessionTitle = tr(session.title.trim().ifEmpty { "已完成场次" })
    var menuExpanded by remember { mutableStateOf(false) }

    NornirCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (isMultiSession) {
                    Text(
                        timeHeader ?: tr("已完成场次"),
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(15.dp))
                        Text(tr("已完成"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(18.dp))
                        Text(
                            if (isToday) tr("今日训练已完成") else "${DayKeyFormatter.monthDayLabel(selectedDate)} · ${tr("已完成")}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = NornirColors.TrainAccent
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = trPick("本场训练操作", "訓練操作", "Workout options", "トレーニングの操作"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text(tr("编辑训练记录")) }, onClick = { menuExpanded = false; onReviewSession() })
                        if (session.decodedItems().isNotEmpty() || sLogs.isNotEmpty()) {
                            DropdownMenuItem(text = { Text(tr("存为训练模板")) }, onClick = { menuExpanded = false; onSaveAsTemplate() })
                        }
                        DropdownMenuItem(text = { Text(trPick("同步当天训练到系统日历", "同步到系統行事曆", "Sync day to calendar", "カレンダーに同期")) }, onClick = { menuExpanded = false; onSyncToCalendar() })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text(tr("删除本场训练"), color = NornirColors.Coral) }, onClick = { menuExpanded = false; onDeleteSession() })
                    }
                }
            }

            if (isMultiSession) {
                Text(
                    sessionTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            sessionTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (timeHeader != null) {
                            Text(timeHeader, style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (isToday) {
                        val pose = if (totalTrainingDays >= 14) NonoMascotPose.CROWN else NonoMascotPose.FIRE
                        Image(
                            painter = painterResource(pose.drawableRes),
                            contentDescription = tr("小诺伦成长档案"),
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onOpenMascot)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val useCompactKpi = isMultiSession || (!isPureCardio && !isOnlyWarmupOrStretch && totalKcal > 0.0)
                ReceiptKpi(DayKeyFormatter.formatDurationMMSS(durationSec), tr("训练时长"), Modifier.weight(1f), compact = useCompactKpi)
                Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(26.dp).background(MaterialTheme.colorScheme.outlineVariant))
                when {
                    isPureCardio -> {
                        if (totalDist > 0.0) {
                            ReceiptKpi(WorkoutSetLogEntity.cleanNumber(totalDist), tr("距离 km"), Modifier.weight(1f), compact = isMultiSession)
                        } else {
                            ReceiptKpi(WorkoutSetLogEntity.cleanNumber(totalTimed), tr("计时分钟"), Modifier.weight(1f), compact = isMultiSession)
                        }
                        if (totalKcal > 0.0) {
                            Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(26.dp).background(MaterialTheme.colorScheme.outlineVariant))
                            ReceiptKpi(totalKcal.roundToInt().toString(), tr("消耗 kcal"), Modifier.weight(1f), compact = isMultiSession)
                        }
                    }
                    isOnlyWarmupOrStretch -> {
                        ReceiptKpi(lines.size.toString(), tr("完成动作"), Modifier.weight(1f), compact = isMultiSession)
                        if (totalKcal > 0.0) {
                            Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(26.dp).background(MaterialTheme.colorScheme.outlineVariant))
                            ReceiptKpi(totalKcal.roundToInt().toString(), tr("消耗 kcal"), Modifier.weight(1f), compact = isMultiSession)
                        }
                    }
                    else -> {
                        ReceiptKpi(strengthLogs.size.toString(), tr("力量组数"), Modifier.weight(1f), compact = useCompactKpi)
                        Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(26.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        ReceiptKpi(
                            if (totalVol > 0.0) NumberFormat.getIntegerInstance(Locale.US).format(totalVol.roundToInt()) else lines.size.toString(),
                            if (totalVol > 0.0) tr("容量 kg") else tr("完成动作"),
                            Modifier.weight(1f),
                            compact = useCompactKpi
                        )
                        if (totalKcal > 0.0) {
                            Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(26.dp).background(MaterialTheme.colorScheme.outlineVariant))
                            ReceiptKpi(totalKcal.roundToInt().toString(), tr("消耗 kcal"), Modifier.weight(1f), compact = useCompactKpi)
                        }
                    }
                }
            }

            if (lines.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    visibleLines.forEachIndexed { idx, line ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenExerciseHistory(line.equipmentKey, line.name) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(line.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (line.isPR) {
                                Surface(color = NornirColors.TrainAccent.copy(alpha = 0.14f), shape = CircleShape) {
                                    Text(
                                        "PR",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = NornirColors.TrainAccent,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text(line.summary, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (hiddenCount > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onToggleExpand)
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (isExpanded) tr("收起动作") else "展开其余 $hiddenCount 个动作",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = NornirColors.TrainAccent
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = NornirColors.TrainAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlannedTaskCard(
    title: String,
    items: List<WorkoutSessionItem>,
    isMultiSession: Boolean,
    hasGlobalActiveWorkout: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onAdjust: () -> Unit,
    onDeletePlan: () -> Unit,
    onStartImmediately: () -> Unit
) {
    val limit = if (isMultiSession) 2 else 5
    val visible = if (isExpanded) items else items.take(limit)
    var menu by remember { mutableStateOf(false) }
    NornirCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                Text(
                    tr("待开始"), style = MaterialTheme.typography.labelMedium, color = NornirColors.TrainAccent,
                    modifier = Modifier.background(NornirColors.TrainAccent.copy(alpha = 0.10f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Row(
                    modifier = Modifier.clip(CircleShape).clickable(onClick = onAdjust).padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Rounded.Edit, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(tr("调整"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, trPick("本场训练操作", "本場訓練操作", "Workout options", "トレーニングの操作"))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(tr("删除本场训练"), color = NornirColors.Coral) }, onClick = { menu = false; onDeletePlan() })
                    }
                }
            }
            Text(
                workoutTaskSummary(items), style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (items.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                visible.forEach { item ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            L10n.equipmentName(item.equipmentKey, item.equipmentName),
                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                        Text(item.compactTargetLabel, style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (items.size > limit) {
                    val rest = items.size - limit
                    Row(
                        Modifier.fillMaxWidth().clip(CircleShape).clickable(onClick = onToggleExpand).padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (isExpanded) tr("收起动作") else trPick("其余 $rest 个动作", "其餘 $rest 個動作", "$rest more", "他 $rest 種目"),
                            style = MaterialTheme.typography.labelMedium, color = NornirColors.TrainAccent
                        )
                        Icon(if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(16.dp), tint = NornirColors.TrainAccent)
                    }
                }
            }
            if (!hasGlobalActiveWorkout) {
                Button(
                    onClick = onStartImmediately, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(trPick("开始本场", "開始本場", "Start session", "この回を開始"), fontWeight = FontWeight.SemiBold)
                }
            } else {
                Text(
                    trPick("结束当前训练后可开始本场", "結束目前訓練後可開始本場", "Finish the active session to start this one.", "現在のトレーニングを終了してから開始できます。"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyWorkoutDay(
    dateKicker: String,
    isToday: Boolean,
    isRest: Boolean,
    totalTrainingDays: Int,
    hint: String,
    onOpenMascot: () -> Unit,
    onCreateTask: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        if (!isToday) {
            Text(dateKicker, style = MaterialTheme.typography.titleMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            when {
                isRest -> if (isToday) tr("今天休息") else tr("休息日")
                isToday -> trPick("今天练什么？", "今天練什麼？", "What’s the plan?", "今日は何を鍛える？")
                else -> trPick("这天练什么？", "這天練什麼？", "Plan your workout", "何を鍛える？")
            },
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Button(
            onClick = onCreateTask,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (isRest) tr("临时加练") else tr("新建训练"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        if (isToday) {
            val pose = if (isRest) NonoMascotPose.REST else NonoMilestoneTier.forTrainingDays(totalTrainingDays).pose
            Row(
                modifier = Modifier.clip(CircleShape).clickable(onClick = onOpenMascot).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(painterResource(pose.drawableRes), contentDescription = null, modifier = Modifier.size(38.dp))
                Text(
                    if (totalTrainingDays > 0) trPick("累计训练 $totalTrainingDays 天", "累計訓練 $totalTrainingDays 天", "$totalTrainingDays active days", "累計 $totalTrainingDays 日") else tr("小诺伦成长档案"),
                    style = MaterialTheme.typography.labelLarge.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LegacyRecordedTaskCard(
    isToday: Boolean,
    isMultiSession: Boolean,
    totalTrainingDays: Int,
    logs: List<WorkoutSetLogEntity>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenMascot: () -> Unit,
    onOpenExerciseHistory: (String, String) -> Unit,
    onSyncToCalendar: () -> Unit,
    onDeleteDayLogs: () -> Unit
) {
    val strengthLogs = logs.filter { it.phase == WorkoutPhase.STRENGTH }
    val totalVol = strengthLogs.sumOf { it.volumeInKg }
    val lines = remember(logs) { buildCompletedLines(logs) }
    val defaultLimit = if (isMultiSession) 2 else 5
    val visibleLines = if (isExpanded) lines else lines.take(defaultLimit)
    val hiddenCount = (lines.size - defaultLimit).coerceAtLeast(0)
    var menuExpanded by remember { mutableStateOf(false) }

    NornirCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (isMultiSession) {
                    Text("自由训练记录", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(15.dp))
                        Text("已记录", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(18.dp))
                        Text("自由训练 · 已完成", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            shape = CircleShape
                        ) {
                            Text(
                                "计划外",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text("同步到系统日历") }, onClick = { menuExpanded = false; onSyncToCalendar() })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("删除自由记录", color = NornirColors.Coral) }, onClick = { menuExpanded = false; onDeleteDayLogs() })
                    }
                }
            }
            if (isMultiSession) {
                Text("自由训练记录", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            } else if (isToday) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("自由训练", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    val pose = if (totalTrainingDays >= 14) NonoMascotPose.CROWN else NonoMascotPose.FIRE
                    Image(
                        painter = painterResource(pose.drawableRes),
                        contentDescription = tr("小诺伦成长档案"),
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenMascot)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReceiptKpi(lines.size.toString(), "记录动作", Modifier.weight(1f), compact = isMultiSession)
                Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(28.dp).background(MaterialTheme.colorScheme.outlineVariant))
                ReceiptKpi(strengthLogs.size.toString(), "力量组数", Modifier.weight(1f), compact = isMultiSession)
                if (totalVol > 0.0) {
                    Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(28.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    ReceiptKpi(NumberFormat.getIntegerInstance(Locale.US).format(totalVol.roundToInt()), "容量 kg", Modifier.weight(1f), compact = isMultiSession)
                }
            }
            if (lines.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    visibleLines.forEachIndexed { idx, line ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenExerciseHistory(line.equipmentKey, line.name) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(line.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                            Text(line.summary, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (hiddenCount > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onToggleExpand)
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (isExpanded) tr("收起动作") else "展开其余 $hiddenCount 个动作",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = NornirColors.TrainAccent
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = NornirColors.TrainAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceiptKpi(value: String, label: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = value,
            style = TextStyle(
                fontSize = if (compact) 19.sp else 22.sp,
                lineHeight = if (compact) 24.sp else 26.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun dateKicker(selected: LocalDate, today: LocalDate): String {
    val md = DayKeyFormatter.monthDayLabel(selected)
    return when (selected) {
        today -> "${L10n.t("今天")} · $md"
        today.minusDays(1) -> "${L10n.t("昨天")} · $md"
        else -> DayKeyFormatter.shortDateTitle(selected, today)
    }
}

private fun sessionTimestampHeader(session: WorkoutSessionEntity): String? {
    val ts = session.startedAt ?: return null
    val zdt = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
    val slot = when {
        zdt.hour < 12 -> L10n.pick("早间", "早間", "Morning", "朝")
        zdt.hour < 18 -> L10n.pick("午后", "午後", "Afternoon", "午後")
        else -> L10n.pick("晚间", "晚間", "Evening", "夜")
    }
    return "$slot · ${DayKeyFormatter.timeString(ts)}"
}

private fun buildCompletedLines(logs: List<WorkoutSetLogEntity>): List<CompletedExerciseLine> {
    val order = LinkedHashSet<String>()
    val grouped = mutableMapOf<String, MutableList<WorkoutSetLogEntity>>()
    for (log in logs) {
        val key = log.sessionItemId ?: "${log.phaseRaw}-${log.equipmentKey}"
        order.add(key)
        grouped.getOrPut(key) { mutableListOf() }.add(log)
    }
    return order.mapNotNull { key ->
        val items = grouped[key] ?: return@mapNotNull null
        val first = items.firstOrNull() ?: return@mapNotNull null
        val isStrength = first.phase == WorkoutPhase.STRENGTH && first.unit != "min"
        val hasPR = items.any { it.isPR }
        val summary = if (isStrength) {
            val maxW = items.maxOfOrNull { it.weight } ?: 0.0
            val wText = if (maxW > 0.0) "${WorkoutSetLogEntity.cleanNumber(maxW)} ${first.unit}" else L10n.t("自重")
            "${items.size} ${L10n.t("组")} · $wText"
        } else {
            val mins = items.sumOf { it.durationMinutes }
            if (mins > 0.0) "${WorkoutSetLogEntity.cleanNumber(mins)} ${L10n.t("分钟")}" else L10n.t("已打卡")
        }
        CompletedExerciseLine(key, first.equipmentKey, first.localizedEquipmentName, hasPR, summary, isStrength)
    }
}
