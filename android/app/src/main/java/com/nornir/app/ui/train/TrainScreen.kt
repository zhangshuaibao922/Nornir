package com.nornir.app.ui.train

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MonitorWeight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.res.painterResource
import com.nornir.app.domain.NonoMascotPose
import com.nornir.app.domain.NonoMilestoneTier
import com.nornir.app.widget.NornirAppWidgetProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import com.nornir.app.domain.TrainingDayState
import com.nornir.app.domain.WorkoutAnalytics
import com.nornir.app.domain.WorkoutPlanResolver
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirFloatingPill
import com.nornir.app.ui.theme.NornirSegmentedPill
import com.nornir.app.ui.theme.NornirTopBarCircleButton
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

private enum class TrainSubTab(val title: String) {
    WORKOUT("训练"),
    BODY("身体")
}

private data class TaskBuilderRequest(
    val id: String = UUID.randomUUID().toString(),
    val targetDate: LocalDate,
    val existingSession: WorkoutSessionEntity?,
    val prefillTitle: String,
    val prefillTemplateKey: String?,
    val prefillItems: List<WorkoutSessionItem>,
    val isAdditionalSessionToday: Boolean
)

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

    // Body subtab modal state
    var showLogWeightSheet by remember { mutableStateOf(false) }
    var showBodyFatSheet by remember { mutableStateOf(false) }
    var showBodyProfileSheet by remember { mutableStateOf(false) }
    var detailBodyRecord by remember { mutableStateOf<BodyMetricRecordEntity?>(null) }

    val equipmentByKey = remember(equipments) { equipments.associateBy { it.remoteKey } }
    val templateByKey = remember(templates) { templates.associateBy { it.remoteKey } }

    val today = remember { LocalDate.now() }
    val todayDayKey = remember(today) { DayKeyFormatter.dayKey(today) }
    val selectedDayKey = remember(selectedDate) { DayKeyFormatter.dayKey(selectedDate) }
    val displayedWeekDates = remember(selectedDate) { DayKeyFormatter.weekDates(selectedDate) }
    val isViewingCurrentWeek = remember(selectedDate, today) {
        DayKeyFormatter.weekStartKey(selectedDate) == DayKeyFormatter.weekStartKey(today)
    }

    val activeInProgressSession = remember(allSessions) {
        allSessions.firstOrNull { it.status == WorkoutSessionStatus.IN_PROGRESS }
    }

    val selectedDaySessions = remember(allSessions, selectedDayKey) {
        allSessions.filter { it.dayKey == selectedDayKey }.sortedBy { it.startedAt ?: it.updatedAt }
    }
    val selectedDayInProgress = remember(selectedDaySessions) {
        selectedDaySessions.firstOrNull { it.status == WorkoutSessionStatus.IN_PROGRESS }
    }
    val selectedDayCompleted = remember(selectedDaySessions) {
        selectedDaySessions.filter { it.status == WorkoutSessionStatus.COMPLETED }
    }
    val selectedDayPlanned = remember(selectedDaySessions) {
        selectedDaySessions.firstOrNull { it.status == WorkoutSessionStatus.PLANNED }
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

    val selectedDayState = remember(
        selectedDayInProgress,
        selectedDayCompleted,
        selectedDayLegacyLogs,
        selectedDayPlanned,
        resolvedWeeklyPlan
    ) {
        when {
            selectedDayInProgress != null -> TrainingDayState.IN_PROGRESS
            selectedDayCompleted.isNotEmpty() -> TrainingDayState.COMPLETED
            selectedDayLegacyLogs.isNotEmpty() -> TrainingDayState.LEGACY_RECORDED
            selectedDayPlanned != null -> TrainingDayState.PLANNED
            resolvedWeeklyPlan?.isRestDay == true -> TrainingDayState.REST
            resolvedWeeklyPlan != null && (resolvedWeeklyPlan.title.isNotEmpty() || resolvedWeeklyPlan.templateKey != null) -> TrainingDayState.PLANNED
            else -> TrainingDayState.UNPLANNED
        }
    }

    val calendarWeekLoads = remember(allLogs, selectedDate) {
        WorkoutAnalytics.calendarWeekMuscleLoad(allLogs, selectedDate)
    }
    val completedDayKeys = remember(allSessions) {
        allSessions.filter { it.status == WorkoutSessionStatus.COMPLETED }.map { it.dayKey }.toSet()
    }
    val legacyDayKeys = remember(allLogs) {
        allLogs.filter { it.sessionId == null }.map { it.dayKey }.toSet()
    }

    fun openNewTaskBuilder(isAdditional: Boolean) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        taskBuilderRequest = TaskBuilderRequest(
            targetDate = selectedDate,
            existingSession = null,
            prefillTitle = "",
            prefillTemplateKey = null,
            prefillItems = emptyList(),
            isAdditionalSessionToday = isAdditional
        )
    }

    LaunchedEffect(pendingQuickLog) {
        if (pendingQuickLog) {
            onConsumeQuickLog()
            activeSubTab = TrainSubTab.WORKOUT
            val live = activeInProgressSession
            if (live != null) {
                activeSessionTarget = ActiveSessionTarget(live)
            } else {
                openNewTaskBuilder(isAdditional = selectedDayState == TrainingDayState.COMPLETED)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    NornirSegmentedPill(
                        options = TrainSubTab.entries,
                        selected = activeSubTab,
                        labelFor = { it.title },
                        onSelect = { tab ->
                            activeSubTab = tab
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        modifier = Modifier.width(152.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    Box(modifier = Modifier.padding(start = 12.dp)) {
                        if (activeSubTab == TrainSubTab.WORKOUT) {
                            NornirTopBarCircleButton(
                                icon = Icons.Rounded.CalendarMonth,
                                contentDescription = "月历记录",
                                onClick = { showMonthlyHistory = true }
                            )
                        } else {
                            NornirTopBarCircleButton(
                                icon = Icons.Rounded.Tune,
                                contentDescription = "身体目标",
                                onClick = { showBodyProfileSheet = true }
                            )
                        }
                    }
                },
                actions = {
                    Row(
                        modifier = Modifier.padding(end = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NornirTopBarCircleButton(
                            icon = Icons.Rounded.AutoAwesome,
                            contentDescription = "打开 AI 助手",
                            onClick = onOpenAssistant
                        )
                        NornirTopBarCircleButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = "设置",
                            onClick = onOpenSettings
                        )
                    }
                }
            )
        }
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
                                        "进行中：${activeInProgressSession.title.ifBlank { "训练任务" }}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("返回继续", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    // Section 1: Unified Material 3 Weekly Plan Card
                    item(key = "weekly_plan_strip") {
                        WeeklyPlanCard(
                            selectedDate = selectedDate,
                            todayDayKey = todayDayKey,
                            displayedWeekDates = displayedWeekDates,
                            isViewingCurrentWeek = isViewingCurrentWeek,
                            allSessions = allSessions,
                            weeklyPlanEntries = weeklyPlanEntries,
                            legacyDayKeys = legacyDayKeys,
                            onSelectDate = { date ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectDate(date)
                            },
                            onJumpToday = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectDate(today)
                            },
                            onShiftWeek = { deltaWeeks ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectDate(selectedDate.plusDays(deltaWeeks * 7L))
                            },
                            onEditWeeklyPlan = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showWeeklyPlanEditor = true
                            }
                        )
                    }

                    // Section 2: Unified NornirCard Task Area (All 6 States)
                    item(key = "hero_task_card") {
                        when (selectedDayState) {
                            TrainingDayState.IN_PROGRESS -> {
                                val live = selectedDayInProgress
                                if (live != null) {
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
                            }
                            TrainingDayState.COMPLETED -> {
                                CompletedReceiptCard(
                                    selectedDate = selectedDate,
                                    today = today,
                                    totalTrainingDays = totalTrainingDays,
                                    sessions = selectedDayCompleted,
                                    dayLogs = selectedDayLogs,
                                    onOpenMascot = { showMascotGallery = true },
                                    onOpenExerciseHistory = { key, name ->
                                        historyTarget = Triple(key, name, NornirColors.TrainAccent)
                                    },
                                    onReviewSession = { sess ->
                                        editingCompletedSession = sess
                                    },
                                    onSaveAsTemplate = { sess ->
                                        saveTemplateName = sess.title.ifBlank { "我的训练模板" }
                                        saveTemplateSource = sess
                                    },
                                    onSyncToCalendar = {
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
                                    },
                                    onAddExtraSession = { openNewTaskBuilder(isAdditional = true) },
                                    onDeleteSession = { sess -> sessionPendingDelete = sess }
                                )
                            }
                            TrainingDayState.LEGACY_RECORDED -> {
                                LegacyRecordedTaskCard(
                                    isToday = selectedDate == today,
                                    totalTrainingDays = totalTrainingDays,
                                    logs = selectedDayLegacyLogs,
                                    onOpenMascot = { showMascotGallery = true },
                                    onOpenExerciseHistory = { key, name ->
                                        historyTarget = Triple(key, name, NornirColors.TrainAccent)
                                    },
                                    onSyncToCalendar = {
                                        scope.launch {
                                            if (!app.calendarSyncManager.hasCalendarPermission()) {
                                                calendarSyncMessage = "请先在「设置 → 系统联动 → 训练同步到系统日历」中授予日历权限。"
                                            } else {
                                                val ok = app.calendarSyncManager.syncWorkoutDay(
                                                    date = selectedDate,
                                                    logs = selectedDayLegacyLogs
                                                )
                                                calendarSyncMessage = if (ok) {
                                                    "已同步 ${DayKeyFormatter.monthDayLabel(selectedDate)} 的训练记录到系统日历。"
                                                } else {
                                                    "同步失败，请检查系统日历权限或本地日历账户。"
                                                }
                                            }
                                        }
                                    },
                                    onAddExtraSession = { openNewTaskBuilder(isAdditional = true) },
                                    onDeleteDayLogs = { showDeleteLegacyConfirm = true }
                                )
                            }
                            TrainingDayState.PLANNED -> {
                                val planned = selectedDayPlanned
                                val weekly = resolvedWeeklyPlan
                                val template = (planned?.templateKey ?: weekly?.templateKey)?.let { templateByKey[it] }
                                val displayTitle = planned?.title?.takeIf { it.isNotBlank() }
                                    ?: weekly?.title?.takeIf { it.isNotBlank() }
                                    ?: template?.name
                                    ?: "今日训练"
                                val previewItems = remember(planned, template, allLogs, equipmentByKey) {
                                    planned?.decodedItems()
                                        ?: template?.let { WorkoutPlanResolver.buildSessionItems(it, allLogs, equipmentByKey) }
                                        ?: emptyList()
                                }
                                PlannedTaskCard(
                                    dateKicker = dateKicker(selectedDate, today),
                                    isToday = selectedDate == today,
                                    title = displayTitle,
                                    items = previewItems,
                                    onAdjust = {
                                        taskBuilderRequest = TaskBuilderRequest(
                                            targetDate = selectedDate,
                                            existingSession = planned,
                                            prefillTitle = displayTitle,
                                            prefillTemplateKey = planned?.templateKey ?: weekly?.templateKey,
                                            prefillItems = previewItems,
                                            isAdditionalSessionToday = false
                                        )
                                    },
                                    onDeletePlan = { showDeletePlannedConfirm = true },
                                    onStartImmediately = {
                                        val now = System.currentTimeMillis()
                                        val entity = planned?.copy(
                                            statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
                                            startedAt = planned.startedAt ?: now,
                                            plannedItemsJson = if (planned.decodedItems().isEmpty() && previewItems.isNotEmpty()) {
                                                WorkoutSessionEntity.encodeItems(previewItems)
                                            } else planned.plannedItemsJson,
                                            updatedAt = now
                                        ) ?: WorkoutSessionEntity(
                                            dayKey = selectedDayKey,
                                            title = displayTitle,
                                            templateKey = planned?.templateKey ?: weekly?.templateKey,
                                            statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
                                            plannedItemsJson = WorkoutSessionEntity.encodeItems(previewItems),
                                            startedAt = now,
                                            updatedAt = now
                                        )
                                        scope.launch {
                                            app.database.workoutDao().upsertSession(entity)
                                            activeSessionTarget = ActiveSessionTarget(entity, openPickerOnAppear = previewItems.isEmpty())
                                        }
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                )
                            }
                            TrainingDayState.REST -> {
                                val nextHint = remember(selectedDate, weeklyPlanEntries, templateByKey) {
                                    (1L..7L).firstNotNullOfOrNull { offset ->
                                        val nextDate = selectedDate.plusDays(offset)
                                        val entry = WorkoutPlanResolver.resolveWeeklyEntry(nextDate, weeklyPlanEntries)
                                        if (entry != null && !entry.isRestDay && (entry.title.isNotBlank() || entry.templateKey != null)) {
                                            val wd = DayKeyFormatter.weekdayFullLabel(nextDate.dayOfWeek.value)
                                            val name = entry.title.ifBlank { entry.templateKey?.let { templateByKey[it]?.name } ?: "训练" }
                                            "下一次训练 · $wd，$name"
                                        } else null
                                    }
                                }
                                RestDayTaskCard(
                                    dateKicker = dateKicker(selectedDate, today),
                                    isToday = selectedDate == today,
                                    nextWorkoutHint = nextHint,
                                    onOpenMascot = { showMascotGallery = true },
                                    onCreateTask = { openNewTaskBuilder(isAdditional = false) }
                                )
                            }
                            TrainingDayState.UNPLANNED -> {
                                UnplannedTaskCard(
                                    dateKicker = dateKicker(selectedDate, today),
                                    isToday = selectedDate == today,
                                    totalTrainingDays = totalTrainingDays,
                                    onOpenMascot = { showMascotGallery = true },
                                    onCreateTask = { openNewTaskBuilder(isAdditional = false) }
                                )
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
                                contentPadding = PaddingValues(14.dp),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showTemplateManager = true
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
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
                                            "训练模板",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${templates.size} 个模板",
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
                                contentPadding = PaddingValues(14.dp),
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showCatalogSheet = true
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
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
                                            "器械库",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "$activeEquipmentCount 项器械",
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
                                Text("本周肌群热力图", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                if (totalSets > 0) {
                                    Text("$covered/6 肌群 · $totalSets 组", style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            prefillTitle = req.prefillTitle,
            prefillTemplateKey = req.prefillTemplateKey,
            prefillItems = req.prefillItems,
            isAdditionalSessionToday = req.isAdditionalSessionToday,
            categories = categories,
            equipments = equipments,
            allLogs = allLogs,
            templates = templates,
            onStartSession = { started -> activeSessionTarget = ActiveSessionTarget(started) },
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
            title = { Text("存为训练模板") },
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
        AlertDialog(
            onDismissRequest = { sessionPendingDelete = null },
            title = { Text("确认删除这场训练？") },
            text = { Text("将删除「${target.title.ifBlank { "训练记录" }}」及关联的 $linkedCount 条训练记录，并自动重新计算个人纪录与同步日历。") },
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
                        app.database.withTransaction {
                            selectedDayPlanned?.let { app.database.workoutDao().deleteSession(it) }
                            val weekKey = DayKeyFormatter.weekStartKey(selectedDate)
                            val wd = selectedDate.dayOfWeek.value
                            val existingSingle = weeklyPlanEntries.firstOrNull { !it.repeatsWeekly && it.weekStartKey == weekKey && it.weekday == wd }
                            if (existingSingle != null) {
                                app.database.workoutDao().upsertWeeklyPlan(existingSingle.copy(title = "", templateKey = null, isRestDay = false, updatedAt = System.currentTimeMillis()))
                            } else if (resolvedWeeklyPlan != null) {
                                app.database.workoutDao().upsertWeeklyPlan(
                                    WeeklyPlanEntryEntity(weekStartKey = weekKey, weekday = wd, title = "", templateKey = null, isRestDay = false, repeatsWeekly = false)
                                )
                            }
                        }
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

    if (showLogWeightSheet) {
        LogWeightSheet(
            targetDate = selectedDate,
            initialWeightKg = bodyRecords.firstOrNull { it.hasWeight }?.weightKg ?: 70.0,
            config = config,
            onDismiss = { showLogWeightSheet = false }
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
            onDelete = { scope.launch { app.database.bodyMetricDao().deleteRecord(rec) } },
            onDismiss = { detailBodyRecord = null }
        )
    }
}

// MARK: - Section 1: Unified Material 3 Weekly Plan Card

@Composable
private fun WeeklyPlanCard(
    selectedDate: LocalDate,
    todayDayKey: String,
    displayedWeekDates: List<LocalDate>,
    isViewingCurrentWeek: Boolean,
    allSessions: List<WorkoutSessionEntity>,
    weeklyPlanEntries: List<com.nornir.app.data.local.WeeklyPlanEntryEntity>,
    legacyDayKeys: Set<String>,
    onSelectDate: (LocalDate) -> Unit,
    onJumpToday: () -> Unit,
    onShiftWeek: (Int) -> Unit,
    onEditWeeklyPlan: () -> Unit
) {
    val selectedKey = DayKeyFormatter.dayKey(selectedDate)
    var dragAccum by remember { mutableFloatStateOf(0f) }
    val weekHasAnyPlanOrLog = remember(displayedWeekDates, allSessions, weeklyPlanEntries, legacyDayKeys) {
        displayedWeekDates.any { date ->
            val dk = DayKeyFormatter.dayKey(date)
            if (allSessions.any { it.dayKey == dk }) return@any true
            if (dk in legacyDayKeys) return@any true
            val plan = WorkoutPlanResolver.resolveWeeklyEntry(date, weeklyPlanEntries)
            plan != null && (plan.isRestDay || plan.title.isNotBlank() || plan.templateKey != null)
        }
    }

    NornirCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("周计划", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        if (!isViewingCurrentWeek) {
                            Surface(
                                color = NornirColors.TrainAccent.copy(alpha = 0.14f),
                                shape = CircleShape,
                                modifier = Modifier.clip(CircleShape).clickable(onClick = onJumpToday)
                            ) {
                                Text(
                                    "回到今天",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NornirColors.TrainAccent,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                    Text(DayKeyFormatter.weekRangeFullLabel(selectedDate), style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onEditWeeklyPlan)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(15.dp))
                    Text("编辑", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(selectedDate) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragAccum = 0f },
                            onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                            onDragEnd = {
                                if (dragAccum < -90f) onShiftWeek(1)
                                else if (dragAccum > 90f) onShiftWeek(-1)
                                dragAccum = 0f
                            }
                        )
                    },
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                displayedWeekDates.forEachIndexed { idx, date ->
                    val dk = DayKeyFormatter.dayKey(date)
                    val isSelected = dk == selectedKey
                    val isToday = dk == todayDayKey
                    val isPast = dk < todayDayKey
                    val daySessions = allSessions.filter { it.dayKey == dk }
                    val isInProgress = daySessions.any { it.status == WorkoutSessionStatus.IN_PROGRESS }
                    val isCompleted = daySessions.any { it.status == WorkoutSessionStatus.COMPLETED }
                    val hasLegacy = !isCompleted && dk in legacyDayKeys
                    val plannedSess = daySessions.firstOrNull { it.status == WorkoutSessionStatus.PLANNED }
                    val weeklyPlan = WorkoutPlanResolver.resolveWeeklyEntry(date, weeklyPlanEntries)

                    val badge = when {
                        daySessions.any { it.status == WorkoutSessionStatus.IN_PROGRESS || it.status == WorkoutSessionStatus.COMPLETED } -> {
                            val s = daySessions.first { it.status == WorkoutSessionStatus.IN_PROGRESS || it.status == WorkoutSessionStatus.COMPLETED }
                            WorkoutPlanResolver.shortBadge(s.title, s.templateKey, false)
                        }
                        hasLegacy -> "自由练"
                        plannedSess != null -> WorkoutPlanResolver.shortBadge(plannedSess.title, plannedSess.templateKey, false)
                        weeklyPlan != null -> WorkoutPlanResolver.shortBadge(weeklyPlan.title, weeklyPlan.templateKey, weeklyPlan.isRestDay)
                        else -> "—"
                    }
                    val hasPlanned = plannedSess != null || (weeklyPlan != null && !weeklyPlan.isRestDay)

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectDate(date) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            DayKeyFormatter.weekdayShortLabel(idx + 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .then(
                                    when {
                                        isSelected -> Modifier.background(NornirColors.TrainFilledAccent)
                                        isToday -> Modifier.border(1.5.dp, NornirColors.TrainAccent, CircleShape)
                                        else -> Modifier
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                date.dayOfMonth.toString(),
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    isSelected -> Color.White
                                    isToday -> NornirColors.TrainAccent
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        if (weekHasAnyPlanOrLog) {
                            Text(
                                badge,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = when {
                                    badge == "—" || badge == "休息" -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1
                            )
                            Box(modifier = Modifier.height(12.dp), contentAlignment = Alignment.Center) {
                                when {
                                    isCompleted || hasLegacy -> Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "已完成",
                                        tint = NornirColors.TrainAccent,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    isInProgress -> Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .border(2.dp, NornirColors.TrainAccent, CircleShape)
                                    )
                                    hasPlanned && isPast -> Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .border(1.2.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f), CircleShape)
                                    )
                                    hasPlanned -> Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .background(NornirColors.TrainAccent.copy(alpha = 0.65f), CircleShape)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// MARK: - Section 2: Unified NornirCard Task Area (All 6 States)

@Composable
private fun InProgressTaskCard(
    session: WorkoutSessionEntity,
    allLogs: List<WorkoutSetLogEntity>,
    onContinue: () -> Unit,
    onDeleteSession: () -> Unit
) {
    val items = remember(session.plannedItemsJson) { session.decodedItems() }
    val sLogs = remember(allLogs, session.id) { allLogs.filter { it.sessionId == session.id } }
    val completedIds = remember(items, sLogs) {
        items.filter { item -> sLogs.count { it.sessionItemId == item.id } >= item.targetSetsCount }.map { it.id }.toSet()
    }
    val totalSets = items.filter { !it.isTimed }.sumOf { it.targetSetsCount }
    val doneSets = sLogs.count { it.phase == WorkoutPhase.STRENGTH }
    val progress = run {
        val denom = max(1, items.sumOf { it.targetSetsCount })
        (minOf(denom, sLogs.size).toFloat() / denom.toFloat()).coerceIn(0f, 1f)
    }
    val nextExercise = items.firstOrNull { it.id !in completedIds }
    var menuExpanded by remember { mutableStateOf(false) }

    var elapsedSec by remember(session.id, session.startedAt) {
        mutableLongStateOf(session.startedAt?.let { ((System.currentTimeMillis() - it) / 1000L).coerceAtLeast(0L) } ?: 0L)
    }
    LaunchedEffect(session.id, session.startedAt) {
        val start = session.startedAt ?: System.currentTimeMillis()
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    NornirCard(contentPadding = PaddingValues(18.dp), onClick = onContinue) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(16.dp))
                    Text("训练进行中", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                }
                Spacer(Modifier.weight(1f))
                Text(session.title.ifBlank { "自由训练" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "进行中训练操作", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text("删除本次训练", color = NornirColors.Coral) }, onClick = { menuExpanded = false; onDeleteSession() })
                    }
                }
            }

            Text(
                text = DayKeyFormatter.formatDurationMMSS(elapsedSec.toInt()),
                style = TextStyle(fontSize = 44.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp, fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface
            )

            Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(NornirColors.TrainAccent.copy(alpha = 0.16f))) {
                Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(progress.coerceAtLeast(0.04f)).clip(CircleShape).background(NornirColors.TrainAccent))
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (totalSets > 0) "已完成 ${completedIds.size}/${items.size} 动作 · $doneSets/$totalSets 组"
                    else "已完成 ${completedIds.size}/${items.size} 项",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (nextExercise != null) {
                    Text("当前 · ${nextExercise.equipmentName}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                } else if (items.isNotEmpty()) {
                    Text("计划动作已全部完成 · 进入可结束训练", style = MaterialTheme.typography.bodySmall, color = NornirColors.TrainAccent)
                }
            }

            Button(
                onClick = onContinue,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("继续训练", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun CompletedReceiptCard(
    selectedDate: LocalDate,
    today: LocalDate,
    totalTrainingDays: Int,
    sessions: List<WorkoutSessionEntity>,
    dayLogs: List<WorkoutSetLogEntity>,
    onOpenMascot: () -> Unit,
    onOpenExerciseHistory: (String, String) -> Unit,
    onReviewSession: (WorkoutSessionEntity) -> Unit,
    onSaveAsTemplate: (WorkoutSessionEntity) -> Unit,
    onSyncToCalendar: () -> Unit,
    onAddExtraSession: () -> Unit,
    onDeleteSession: (WorkoutSessionEntity) -> Unit
) {
    val primary = sessions.lastOrNull()
    val sessionIds = remember(sessions) { sessions.map { it.id }.toSet() }
    val sessionLogs = remember(dayLogs, sessionIds) { dayLogs.filter { it.sessionId != null && it.sessionId in sessionIds } }

    val totalDuration = sessions.sumOf { it.durationSeconds.coerceAtLeast(0) }
    val strengthLogs = sessionLogs.filter { it.phase == WorkoutPhase.STRENGTH }
    val totalVol = strengthLogs.sumOf { it.volumeInKg }
    val totalDist = sessionLogs.sumOf { max(0.0, it.distanceKm) }
    val totalKcal = sessionLogs.sumOf { max(0.0, it.caloriesBurned) }
    val totalTimed = sessionLogs.filter { it.unit == "min" }.sumOf { it.durationMinutes }
    val isPureCardio = strengthLogs.isEmpty()
    val lines = remember(sessionLogs) { buildCompletedLines(sessionLogs) }
    var menuExpanded by remember { mutableStateOf(false) }

    NornirCard(contentPadding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(18.dp))
                    Text(
                        if (selectedDate == today) "今日训练已完成" else "${DayKeyFormatter.monthDayLabel(selectedDate)} · 已完成",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = NornirColors.TrainAccent
                    )
                }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "已完成训练操作", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        if (sessions.size > 1) {
                            sessions.forEach { sess ->
                                DropdownMenuItem(text = { Text("修正：${sessionTimeLabel(sess)}") }, onClick = { menuExpanded = false; onReviewSession(sess) })
                            }
                        } else if (primary != null) {
                            DropdownMenuItem(text = { Text("修正重量 / 次数") }, onClick = { menuExpanded = false; onReviewSession(primary) })
                        }
                        if (primary != null && primary.decodedItems().isNotEmpty()) {
                            DropdownMenuItem(text = { Text("存为训练模板") }, onClick = { menuExpanded = false; onSaveAsTemplate(primary) })
                        }
                        DropdownMenuItem(text = { Text("同步到系统日历") }, onClick = { menuExpanded = false; onSyncToCalendar() })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("新建一场训练") }, onClick = { menuExpanded = false; onAddExtraSession() })
                        HorizontalDivider()
                        if (sessions.size > 1) {
                            sessions.forEach { sess ->
                                DropdownMenuItem(text = { Text("删除：${sessionTimeLabel(sess)}", color = NornirColors.Coral) }, onClick = { menuExpanded = false; onDeleteSession(sess) })
                            }
                        } else if (primary != null) {
                            DropdownMenuItem(text = { Text("删除本次训练", color = NornirColors.Coral) }, onClick = { menuExpanded = false; onDeleteSession(primary) })
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (sessions.size > 1) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("今天共完成 ${sessions.size} 场训练", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            sessions.joinToString(" · ") { sessionTimeLabel(it) },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        primary?.title?.ifBlank { "训练完成" } ?: "训练完成",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (selectedDate == today) {
                    val pose = if (totalTrainingDays >= 14) NonoMascotPose.CROWN else NonoMascotPose.FIRE
                    Image(
                        painter = painterResource(pose.drawableRes),
                        contentDescription = "查看小诺伦成长档案",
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
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReceiptKpi(DayKeyFormatter.formatDurationMMSS(totalDuration), "训练时长", Modifier.weight(1f))
                Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(30.dp).background(MaterialTheme.colorScheme.outlineVariant))
                if (isPureCardio) {
                    if (totalDist > 0.0) {
                        ReceiptKpi(WorkoutSetLogEntity.cleanNumber(totalDist), "距离 km", Modifier.weight(1f))
                    } else {
                        ReceiptKpi(WorkoutSetLogEntity.cleanNumber(totalTimed), "计时分钟", Modifier.weight(1f))
                    }
                    if (totalKcal > 0.0) {
                        Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(30.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        ReceiptKpi(totalKcal.roundToInt().toString(), "消耗 kcal", Modifier.weight(1f))
                    }
                } else {
                    ReceiptKpi(strengthLogs.size.toString(), "力量组数", Modifier.weight(1f))
                    Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(30.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    ReceiptKpi(
                        if (totalVol > 0.0) NumberFormat.getIntegerInstance(Locale.US).format(totalVol.roundToInt()) else lines.size.toString(),
                        if (totalVol > 0.0) "容量 kg" else "完成动作",
                        Modifier.weight(1f)
                    )
                }
            }

            if (lines.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    lines.forEachIndexed { idx, line ->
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
                }
            }
        }
    }
}

@Composable
private fun PlannedTaskCard(
    dateKicker: String,
    isToday: Boolean,
    title: String,
    items: List<WorkoutSessionItem>,
    onAdjust: () -> Unit,
    onDeletePlan: () -> Unit,
    onStartImmediately: () -> Unit
) {
    val totalSets = items.filter { !it.isTimed }.sumOf { it.targetSetsCount }
    val totalMins = items.filter { it.isTimed }.sumOf { it.targetMinutes }
    val subtitle = buildList {
        if (items.isNotEmpty()) add("${items.size} 个动作")
        if (totalSets > 0) add("$totalSets 组")
        if (totalMins > 0.0) add("${WorkoutSetLogEntity.cleanNumber(totalMins)} 分钟")
    }.ifEmpty { listOf("点击调整添加动作") }.joinToString(" · ")
    var menuExpanded by remember { mutableStateOf(false) }

    NornirCard(contentPadding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(7.dp).background(NornirColors.TrainAccent, CircleShape))
                    Text(dateKicker, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier.clip(CircleShape).clickable(onClick = onAdjust).padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("调整", style = MaterialTheme.typography.bodyMedium, color = NornirColors.TrainAccent, fontWeight = FontWeight.Medium)
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(16.dp))
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "计划操作", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text("删除当日计划", color = NornirColors.Coral) }, onClick = { menuExpanded = false; onDeletePlan() })
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (items.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    items.take(5).forEachIndexed { idx, item ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(item.equipmentName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(item.compactTargetLabel, style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (items.size > 5) {
                        Text("还有 ${items.size - 5} 个动作…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }

            Button(
                onClick = onStartImmediately,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isToday) "开始今日训练" else "开始这场训练", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun RestDayTaskCard(
    dateKicker: String,
    isToday: Boolean,
    nextWorkoutHint: String?,
    onOpenMascot: () -> Unit,
    onCreateTask: () -> Unit
) {
    NornirCard(contentPadding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(15.dp))
                        Text(dateKicker, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(if (isToday) "今天休息" else "休息日", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(nextWorkoutHint ?: "给肌肉充分恢复的时间，随时也可以临时加练。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isToday) {
                    Image(
                        painter = painterResource(NonoMascotPose.REST.drawableRes),
                        contentDescription = "查看小诺伦成长档案",
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenMascot)
                    )
                }
            }
            Button(
                onClick = onCreateTask,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = NornirColors.TrainAccent.copy(alpha = 0.14f),
                    contentColor = NornirColors.TrainAccent
                ),
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("临时加练", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun UnplannedTaskCard(
    dateKicker: String,
    isToday: Boolean,
    totalTrainingDays: Int,
    onOpenMascot: () -> Unit,
    onCreateTask: () -> Unit
) {
    val tier = NonoMilestoneTier.forTrainingDays(totalTrainingDays)
    NornirCard(contentPadding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isToday && totalTrainingDays > 0) "$dateKicker · 累计 $totalTrainingDays 天" else dateKicker,
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = if (isToday && totalTrainingDays > 0) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(if (isToday) "今天还没安排" else "这一天还没安排", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text("从模板导入，或自由选择今天要练的动作。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isToday) {
                    Image(
                        painter = painterResource(tier.pose.drawableRes),
                        contentDescription = "查看小诺伦成长档案",
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenMascot)
                    )
                }
            }
            Button(
                onClick = onCreateTask,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("新建训练", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LegacyRecordedTaskCard(
    isToday: Boolean,
    totalTrainingDays: Int,
    logs: List<WorkoutSetLogEntity>,
    onOpenMascot: () -> Unit,
    onOpenExerciseHistory: (String, String) -> Unit,
    onSyncToCalendar: () -> Unit,
    onAddExtraSession: () -> Unit,
    onDeleteDayLogs: () -> Unit
) {
    val strengthLogs = logs.filter { it.phase == WorkoutPhase.STRENGTH }
    val totalVol = strengthLogs.sumOf { it.volumeInKg }
    val lines = remember(logs) { buildCompletedLines(logs) }
    var menuExpanded by remember { mutableStateOf(false) }

    NornirCard(contentPadding = PaddingValues(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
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
                if (isToday) {
                    val pose = if (totalTrainingDays >= 14) NonoMascotPose.CROWN else NonoMascotPose.FIRE
                    Image(
                        painter = painterResource(pose.drawableRes),
                        contentDescription = "查看小诺伦成长档案",
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenMascot)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(text = { Text("同步到系统日历") }, onClick = { menuExpanded = false; onSyncToCalendar() })
                        DropdownMenuItem(text = { Text("追加一场新训练") }, onClick = { menuExpanded = false; onAddExtraSession() })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("删除当日记录", color = NornirColors.Coral) }, onClick = { menuExpanded = false; onDeleteDayLogs() })
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReceiptKpi(lines.size.toString(), "记录动作", Modifier.weight(1f))
                Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(30.dp).background(MaterialTheme.colorScheme.outlineVariant))
                ReceiptKpi(strengthLogs.size.toString(), "力量组数", Modifier.weight(1f))
                if (totalVol > 0.0) {
                    Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(30.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    ReceiptKpi(NumberFormat.getIntegerInstance(Locale.US).format(totalVol.roundToInt()), "容量 kg", Modifier.weight(1f))
                }
            }
            if (lines.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column {
                    lines.forEachIndexed { idx, line ->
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
                }
            }
        }
    }
}

@Composable
private fun ReceiptKpi(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = value,
            style = TextStyle(fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun dateKicker(selected: LocalDate, today: LocalDate): String {
    val md = DayKeyFormatter.monthDayLabel(selected)
    return when (selected) {
        today -> "今天 · $md"
        today.minusDays(1) -> "昨天 · $md"
        else -> "${DayKeyFormatter.weekdayFullLabel(selected.dayOfWeek.value)} · $md"
    }
}

private fun sessionTimeLabel(session: WorkoutSessionEntity): String {
    val ts = session.startedAt ?: session.updatedAt
    val hour = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).hour
    val slot = when {
        hour < 12 -> "早间"
        hour < 18 -> "午后"
        else -> "晚间"
    }
    return "$slot · ${session.title.ifBlank { "训练" }}"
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
            val wText = if (maxW > 0.0) "${WorkoutSetLogEntity.cleanNumber(maxW)} ${first.unit}" else "自重"
            "${items.size} 组 · $wText"
        } else {
            val mins = items.sumOf { it.durationMinutes }
            if (mins > 0.0) "${WorkoutSetLogEntity.cleanNumber(mins)} 分钟" else "已打卡"
        }
        CompletedExerciseLine(key, first.equipmentKey, first.equipmentNameSnapshot, hasPR, summary, isStrength)
    }
}
