package com.nornir.app.ui.train

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Timer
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.room.withTransaction
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.EquipmentCategoryEntity
import com.nornir.app.data.local.GymEquipmentEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSessionEntity
import com.nornir.app.data.local.WorkoutSessionItem
import com.nornir.app.data.local.WorkoutSessionRow
import com.nornir.app.data.local.WorkoutSessionStatus
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.local.WorkoutTemplateEntity
import com.nornir.app.data.local.WorkoutTemplateItem
import com.nornir.app.domain.CardioEquipmentSpec
import com.nornir.app.domain.CardioMetricKind
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.L10n
import com.nornir.app.domain.WorkoutCalorieEstimator
import com.nornir.app.domain.WorkoutPlanResolver
import com.nornir.app.domain.tr
import com.nornir.app.domain.trPick
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

// MARK: - Live Rest Timer Controller (Persisted via WorkoutSessionEntity.restEndsAt)

@Stable
class RestTimerState(initialDefaultSeconds: Int = 90) {
    var defaultSeconds by mutableIntStateOf(initialDefaultSeconds.coerceIn(15, 600))
    var endTimeMillis by mutableStateOf<Long?>(null)
    var remainingSeconds by mutableIntStateOf(0)

    fun start(seconds: Int = defaultSeconds) {
        val dur = seconds.coerceAtLeast(15)
        endTimeMillis = System.currentTimeMillis() + dur * 1000L
        remainingSeconds = dur
    }

    fun restore(savedEndMillis: Long?) {
        val now = System.currentTimeMillis()
        if (savedEndMillis != null && savedEndMillis > now) {
            endTimeMillis = savedEndMillis
            remainingSeconds = ceil((savedEndMillis - now) / 1000.0).toInt().coerceAtLeast(0)
        } else {
            endTimeMillis = null
            remainingSeconds = 0
        }
    }

    fun adjust(deltaSeconds: Int) {
        val now = System.currentTimeMillis()
        val cur = remainingSeconds
        val next = (cur + deltaSeconds).coerceAtLeast(5)
        endTimeMillis = now + next * 1000L
        remainingSeconds = next
    }

    fun stop() {
        endTimeMillis = null
        remainingSeconds = 0
    }

    fun tick(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val end = endTimeMillis ?: return false
        val prev = remainingSeconds
        val next = ceil((end - nowMillis) / 1000.0).toInt().coerceAtLeast(0)
        remainingSeconds = next
        return prev > 0 && next == 0
    }

    companion object {
        fun formatted(seconds: Int): String = String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
    }
}

@Composable
private fun PinnedRestTimerBar(
    timer: RestTimerState,
    onChanged: (Long?) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(timer.endTimeMillis) {
        while (timer.endTimeMillis != null) {
            if (timer.tick()) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(500L)
        }
    }

    if (timer.endTimeMillis != null) {
        val active = timer.remainingSeconds > 0
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (active) Icons.Rounded.Timer else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (active) NornirColors.TrainAccent else NornirColors.Amber,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (active) "休息中" else "休息结束",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = RestTimerState.formatted(timer.remainingSeconds),
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = if (active) MaterialTheme.colorScheme.onSurface else NornirColors.Amber
                )
                Spacer(Modifier.weight(1f))
                if (active) {
                    RestChip("−15s") { timer.adjust(-15); onChanged(timer.endTimeMillis) }
                    RestChip("+15s") { timer.adjust(15); onChanged(timer.endTimeMillis) }
                    RestChip("跳过") { timer.stop(); onChanged(null) }
                } else {
                    RestChip("再来") { timer.start(); onChanged(timer.endTimeMillis) }
                    RestChip("关闭") { timer.stop(); onChanged(null) }
                }
            }
        }
    }
}

@Composable
private fun RestChip(label: String, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabular(),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
        )
    }
}

// MARK: - Live Active Workout Execution Sheet (Strong / Hevy / Liftin' Style)

private data class ActiveSetRowUI(
    val id: String = UUID.randomUUID().toString(),
    val weightText: String,
    val repsText: String,
    val previousSummary: String,
    val isCompleted: Boolean,
    val savedLogId: String?,
    val isPR: Boolean = false,
    val inclineText: String = "",
    val speedText: String = "",
    val resistanceText: String = "",
    val distanceText: String = "",
    val caloriesText: String = "",
    val isCaloriesManuallyEdited: Boolean = false
)

private data class ActiveExerciseBlockUI(
    val id: String,
    val equipmentKey: String,
    val equipmentName: String,
    val categoryKey: String,
    val phase: WorkoutPhase,
    val unit: String,
    val rows: List<ActiveSetRowUI>,
    val isExpanded: Boolean = true,
    val showCardioExtras: Boolean = false
) {
    val isTimed: Boolean get() = unit == "min" || phase != WorkoutPhase.STRENGTH
    val completedCount: Int get() = rows.count { it.isCompleted }
    val isAllCompleted: Boolean get() = rows.isNotEmpty() && completedCount == rows.size
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveWorkoutSessionSheet(
    session: WorkoutSessionEntity,
    categories: List<EquipmentCategoryEntity>,
    equipments: List<GymEquipmentEntity>,
    allLogs: List<WorkoutSetLogEntity>,
    defaultRestSeconds: Int,
    openPickerOnAppear: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val sessionDate = remember(session.dayKey) { DayKeyFormatter.dateFromDayKey(session.dayKey) ?: LocalDate.now() }
    val config by app.configStore.configFlow.collectAsState()
    val bodyRecords by app.database.bodyMetricDao().observeAllRecords().collectAsState(initial = emptyList())
    val effectiveBodyWeightKg = remember(bodyRecords, config.bodySex) {
        WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg = bodyRecords.firstOrNull { it.hasWeight }?.weightKg,
            sex = config.bodySex
        )
    }
    var currentSession by remember(session.id) { mutableStateOf(session) }
    val restTimer = remember(session.id) { RestTimerState(defaultRestSeconds) }

    val blocks = remember(session.id) { mutableStateListOf<ActiveExerciseBlockUI>() }
    var initialized by remember(session.id) { mutableStateOf(false) }

    fun estimateCardioRowKcal(equipmentKey: String, equipmentName: String, row: ActiveSetRowUI): Double {
        val mins = (row.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        return WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey = equipmentKey,
            equipmentName = equipmentName,
            durationMinutes = mins,
            bodyWeightKg = effectiveBodyWeightKg,
            inclinePercent = (row.inclineText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            speedKmh = (row.speedText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            resistanceLevel = (row.resistanceText.trim().toIntOrNull() ?: 0).coerceAtLeast(0),
            distanceKm = (row.distanceText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        )
    }

    fun withAutoCardioCalories(
        equipmentKey: String,
        equipmentName: String,
        phase: WorkoutPhase,
        row: ActiveSetRowUI
    ): ActiveSetRowUI {
        if (phase != WorkoutPhase.CARDIO || row.isCaloriesManuallyEdited) return row
        val est = estimateCardioRowKcal(equipmentKey, equipmentName, row)
        return row.copy(caloriesText = if (est > 0.0) est.roundToInt().toString() else "")
    }

    var showAddExercisePicker by remember { mutableStateOf(false) }
    var restPresetMenuExpanded by remember { mutableStateOf(false) }
    var historyTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showPartialFinishDialog by remember { mutableStateOf(false) }
    var showEmptyExitDialog by remember { mutableStateOf(false) }

    var elapsedSec by remember(currentSession.id, currentSession.startedAt) {
        mutableLongStateOf(
            currentSession.startedAt?.let { ((System.currentTimeMillis() - it) / 1000L).coerceAtLeast(0L) } ?: 0L
        )
    }

    LaunchedEffect(currentSession.id, currentSession.startedAt) {
        val start = currentSession.startedAt ?: System.currentTimeMillis()
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - start) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    fun formatPrevious(log: WorkoutSetLogEntity?): String {
        if (log == null) return "—"
        if (log.unit == "min") return "${WorkoutSetLogEntity.cleanNumber(log.weight)}分"
        if (log.weight <= 0.0) return "自重×${log.reps}"
        return "${WorkoutSetLogEntity.cleanNumber(log.weight)}×${log.reps}"
    }

    fun reloadBlocks(sourceLogs: List<WorkoutSetLogEntity>) {
        val planned = currentSession.decodedItems()
        val sLogs = sourceLogs.filter { it.sessionId == currentSession.id }.sortedBy { it.performedAt }
        val built = mutableListOf<ActiveExerciseBlockUI>()

        for (item in planned) {
            val itemLogs = sLogs.filter { it.sessionItemId == item.id }
            val byIndex = itemLogs.groupBy { it.setIndex }
            val prevSets = WorkoutPlanResolver.latestSessionLogs(
                equipmentKey = item.equipmentKey,
                phase = item.phase,
                allLogs = sourceLogs,
                excludingSessionId = currentSession.id,
                throughDayKey = currentSession.dayKey
            )
            val maxLogged = itemLogs.maxOfOrNull { it.setIndex } ?: 0
            val count = max(max(1, item.rows.size), maxLogged)
            val rowsUI = (0 until count).map { idx ->
                val setNum = idx + 1
                val matched = byIndex[setNum]?.lastOrNull()
                val draft = item.rows.getOrNull(idx) ?: item.rows.lastOrNull()
                val prevRef = prevSets.getOrNull(idx) ?: prevSets.lastOrNull()
                if (matched != null) {
                    val baseRow = ActiveSetRowUI(
                        weightText = WorkoutSetLogEntity.cleanNumber(matched.weight),
                        repsText = matched.reps.toString(),
                        previousSummary = formatPrevious(prevRef),
                        isCompleted = true,
                        savedLogId = matched.id,
                        isPR = matched.isPR,
                        inclineText = if (matched.inclinePercent > 0.0) WorkoutSetLogEntity.cleanNumber(matched.inclinePercent) else "",
                        speedText = if (matched.speedKmh > 0.0) WorkoutSetLogEntity.cleanNumber(matched.speedKmh) else "",
                        resistanceText = if (matched.resistanceLevel > 0) matched.resistanceLevel.toString() else "",
                        distanceText = if (matched.distanceKm > 0.0) WorkoutSetLogEntity.cleanNumber(matched.distanceKm) else "",
                        caloriesText = if (matched.caloriesBurned > 0.0) matched.caloriesBurned.roundToInt().toString() else ""
                    )
                    if (item.phase == WorkoutPhase.CARDIO) {
                        val autoEst = estimateCardioRowKcal(item.equipmentKey, item.equipmentName, baseRow)
                        val isCustom = matched.caloriesBurned > 0.0 && abs(matched.caloriesBurned - autoEst) > 2.0
                        val resolved = baseRow.copy(isCaloriesManuallyEdited = isCustom)
                        if (matched.caloriesBurned > 0.0) resolved else withAutoCardioCalories(item.equipmentKey, item.equipmentName, item.phase, resolved)
                    } else {
                        baseRow
                    }
                } else {
                    val w = draft?.weight ?: if (item.isTimed) 15.0 else 20.0
                    val r = draft?.reps ?: if (item.isTimed) 1 else 10
                    val prevCardio = if (item.phase == WorkoutPhase.CARDIO) prevRef else null
                    val rawRow = ActiveSetRowUI(
                        weightText = WorkoutSetLogEntity.cleanNumber(w),
                        repsText = r.coerceAtLeast(1).toString(),
                        previousSummary = formatPrevious(prevRef),
                        isCompleted = false,
                        savedLogId = null,
                        inclineText = prevCardio?.takeIf { it.inclinePercent > 0.0 }?.let { WorkoutSetLogEntity.cleanNumber(it.inclinePercent) } ?: "",
                        speedText = prevCardio?.takeIf { it.speedKmh > 0.0 }?.let { WorkoutSetLogEntity.cleanNumber(it.speedKmh) } ?: "",
                        resistanceText = prevCardio?.takeIf { it.resistanceLevel > 0 }?.resistanceLevel?.toString() ?: ""
                    )
                    withAutoCardioCalories(item.equipmentKey, item.equipmentName, item.phase, rawRow)
                }
            }
            built.add(
                ActiveExerciseBlockUI(
                    id = item.id,
                    equipmentKey = item.equipmentKey,
                    equipmentName = item.equipmentName,
                    categoryKey = item.categoryKey,
                    phase = item.phase,
                    unit = item.unit,
                    rows = rowsUI,
                    isExpanded = true
                )
            )
        }
        blocks.clear()
        blocks.addAll(built)
    }

    LaunchedEffect(session.id) {
        if (!initialized) {
            initialized = true
            val now = System.currentTimeMillis()
            if (currentSession.status != WorkoutSessionStatus.IN_PROGRESS || currentSession.startedAt == null) {
                val started = currentSession.copy(
                    statusRaw = WorkoutSessionStatus.IN_PROGRESS.rawValue,
                    startedAt = currentSession.startedAt ?: now,
                    updatedAt = now
                )
                currentSession = started
                app.database.workoutDao().upsertSession(started)
            }
            restTimer.restore(currentSession.restEndsAt)
            reloadBlocks(allLogs)
            if (openPickerOnAppear && blocks.isEmpty()) showAddExercisePicker = true
        }
    }

    LaunchedEffect(effectiveBodyWeightKg) {
        if (!initialized) return@LaunchedEffect
        for (i in blocks.indices) {
            val b = blocks[i]
            if (b.phase == WorkoutPhase.CARDIO) {
                val updatedRows = b.rows.map { r ->
                    withAutoCardioCalories(b.equipmentKey, b.equipmentName, b.phase, r)
                }
                if (updatedRows != b.rows) {
                    blocks[i] = b.copy(rows = updatedRows)
                }
            }
        }
    }

    fun buildPersistedItemsJson(completedOnly: Boolean = false): String {
        val list = blocks.mapNotNull { block ->
            val srcRows = if (completedOnly) block.rows.filter { it.isCompleted } else block.rows
            if (completedOnly && srcRows.isEmpty()) return@mapNotNull null
            WorkoutSessionItem(
                id = block.id,
                equipmentKey = block.equipmentKey,
                equipmentName = block.equipmentName,
                categoryKey = block.categoryKey,
                phaseRaw = block.phase.rawValue,
                unit = block.unit,
                rows = srcRows.map { r ->
                    WorkoutSessionRow(
                        weight = (r.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        reps = if (block.isTimed) 1 else (r.repsText.toIntOrNull() ?: 10).coerceAtLeast(1)
                    )
                }
            )
        }
        return WorkoutSessionEntity.encodeItems(list)
    }

    fun persistDraftItems(newRestEndsAt: Long? = restTimer.endTimeMillis) {
        val updated = currentSession.copy(
            plannedItemsJson = buildPersistedItemsJson(),
            restEndsAt = newRestEndsAt,
            updatedAt = System.currentTimeMillis()
        )
        currentSession = updated
        scope.launch { app.database.workoutDao().upsertSession(updated) }
    }

    suspend fun recomputePRInDb(equipmentKey: String, unit: String) {
        val freshAll = app.database.workoutDao().getAllLogs()
        val changed = WorkoutPlanResolver.recomputedPRLogs(equipmentKey, unit, freshAll)
        if (changed.isNotEmpty()) app.database.workoutDao().insertLogs(changed)
    }

    fun toggleSetComplete(blockIdx: Int, rowIdx: Int) {
        val block = blocks.getOrNull(blockIdx) ?: return
        val row = block.rows.getOrNull(rowIdx) ?: return

        if (row.isCompleted) {
            val savedId = row.savedLogId
            val updatedRows = block.rows.toMutableList()
            updatedRows[rowIdx] = row.copy(isCompleted = false, savedLogId = null, isPR = false)
            blocks[blockIdx] = block.copy(rows = updatedRows)
            persistDraftItems()
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (savedId != null) {
                scope.launch {
                    val existing = app.database.workoutDao().getLogsForDay(currentSession.dayKey).firstOrNull { it.id == savedId }
                    if (existing != null) {
                        app.database.workoutDao().deleteLog(existing)
                        recomputePRInDb(block.equipmentKey, block.unit)
                    }
                }
            }
            return
        }

        val weightVal = (row.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val repsVal = if (block.isTimed) 1 else (row.repsText.toIntOrNull() ?: 10).coerceAtLeast(1)
        val inclineVal = (row.inclineText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val speedVal = (row.speedText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val resistanceVal = (row.resistanceText.trim().toIntOrNull() ?: 0).coerceAtLeast(0)
        val distanceVal = (row.distanceText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val explicitKcal = row.caloriesText.trim().replace(',', '.').toDoubleOrNull()
        val resolvedCalories = when {
            explicitKcal != null && explicitKcal >= 0.0 -> explicitKcal
            block.isTimed -> WorkoutCalorieEstimator.estimateTimedPhaseCalories(
                phase = block.phase,
                equipmentKey = block.equipmentKey,
                equipmentName = block.equipmentName,
                durationMinutes = weightVal,
                bodyWeightKg = effectiveBodyWeightKg,
                inclinePercent = inclineVal,
                speedKmh = speedVal,
                resistanceLevel = resistanceVal,
                distanceKm = distanceVal
            )
            else -> 0.0
        }
        val newLog = WorkoutSetLogEntity(
            dayKey = currentSession.dayKey,
            performedAt = DayKeyFormatter.combineDateWithCurrentTime(sessionDate),
            equipmentKey = block.equipmentKey,
            equipmentNameSnapshot = block.equipmentName,
            categoryKeySnapshot = block.categoryKey,
            phaseRaw = block.phase.rawValue,
            setIndex = rowIdx + 1,
            weight = weightVal,
            unit = block.unit,
            reps = repsVal,
            inclinePercent = inclineVal,
            speedKmh = speedVal,
            resistanceLevel = resistanceVal,
            distanceKm = distanceVal,
            caloriesBurned = resolvedCalories,
            sessionId = currentSession.id,
            sessionItemId = block.id
        )

        val updatedRows = block.rows.toMutableList()
        updatedRows[rowIdx] = row.copy(
            isCompleted = true,
            savedLogId = newLog.id,
            caloriesText = if (block.phase == WorkoutPhase.CARDIO && row.caloriesText.isBlank() && resolvedCalories > 0.0) {
                resolvedCalories.roundToInt().toString()
            } else {
                row.caloriesText
            }
        )
        blocks[blockIdx] = block.copy(rows = updatedRows)

        if (block.phase == WorkoutPhase.STRENGTH && !block.isTimed) {
            restTimer.start()
        }
        persistDraftItems(restTimer.endTimeMillis)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)

        scope.launch {
            app.database.workoutDao().insertLog(newLog)
            app.database.equipmentDao().markEquipmentUsed(block.equipmentKey, System.currentTimeMillis())
            recomputePRInDb(block.equipmentKey, block.unit)
            val refreshed = app.database.workoutDao().getLogsForDay(currentSession.dayKey).firstOrNull { it.id == newLog.id }
            if (refreshed?.isPR == true) {
                val curBlock = blocks.getOrNull(blockIdx)
                if (curBlock != null && rowIdx in curBlock.rows.indices && curBlock.rows[rowIdx].savedLogId == newLog.id) {
                    val m = curBlock.rows.toMutableList()
                    m[rowIdx] = m[rowIdx].copy(isPR = true)
                    blocks[blockIdx] = curBlock.copy(rows = m)
                }
            }
        }
    }

    fun updatePersistedSet(blockIdx: Int, rowIdx: Int) {
        val block = blocks.getOrNull(blockIdx) ?: return
        val row = block.rows.getOrNull(rowIdx) ?: return
        val logId = row.savedLogId ?: return
        val w = (row.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val r = if (block.isTimed) 1 else (row.repsText.toIntOrNull() ?: 10).coerceAtLeast(1)
        val inclineVal = (row.inclineText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val speedVal = (row.speedText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val resistanceVal = (row.resistanceText.trim().toIntOrNull() ?: 0).coerceAtLeast(0)
        val distanceVal = (row.distanceText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val explicitKcal = row.caloriesText.trim().replace(',', '.').toDoubleOrNull()
        val resolvedCalories = when {
            explicitKcal != null && explicitKcal >= 0.0 -> explicitKcal
            block.isTimed -> WorkoutCalorieEstimator.estimateTimedPhaseCalories(
                phase = block.phase,
                equipmentKey = block.equipmentKey,
                equipmentName = block.equipmentName,
                durationMinutes = w,
                bodyWeightKg = effectiveBodyWeightKg,
                inclinePercent = inclineVal,
                speedKmh = speedVal,
                resistanceLevel = resistanceVal,
                distanceKm = distanceVal
            )
            else -> 0.0
        }
        scope.launch {
            val existing = app.database.workoutDao().getLogsForDay(currentSession.dayKey).firstOrNull { it.id == logId }
            if (existing != null) {
                app.database.workoutDao().insertLog(
                    existing.copy(
                        weight = w,
                        reps = r,
                        inclinePercent = inclineVal,
                        speedKmh = speedVal,
                        resistanceLevel = resistanceVal,
                        distanceKm = distanceVal,
                        caloriesBurned = resolvedCalories
                    )
                )
                recomputePRInDb(block.equipmentKey, block.unit)
            }
        }
    }

    fun completeSessionAndClose() {
        val now = System.currentTimeMillis()
        val duration = currentSession.startedAt?.let { ((now - it) / 1000L).toInt().coerceAtLeast(1) }
            ?: elapsedSec.toInt().coerceAtLeast(1)
        val finished = currentSession.copy(
            statusRaw = WorkoutSessionStatus.COMPLETED.rawValue,
            plannedItemsJson = buildPersistedItemsJson(completedOnly = true),
            endedAt = now,
            durationSeconds = duration,
            restEndsAt = null,
            updatedAt = now
        )
        currentSession = finished
        restTimer.stop()
        scope.launch {
            app.database.workoutDao().upsertSession(finished)
            val updatedLogs = app.database.workoutDao().getLogsForDay(finished.dayKey)
            app.calendarSyncManager.syncWorkoutDay(sessionDate, updatedLogs)
            onDismiss()
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun revertToPlannedAndClose() {
        val reverted = currentSession.copy(
            statusRaw = WorkoutSessionStatus.PLANNED.rawValue,
            plannedItemsJson = buildPersistedItemsJson(),
            startedAt = null,
            endedAt = null,
            durationSeconds = 0,
            restEndsAt = null,
            updatedAt = System.currentTimeMillis()
        )
        currentSession = reverted
        restTimer.stop()
        scope.launch {
            app.database.workoutDao().upsertSession(reverted)
            onDismiss()
        }
    }

    val totalExercises = blocks.size
    val completedExercises = blocks.count { it.isAllCompleted }
    val totalStrengthSets = blocks.filter { !it.isTimed }.sumOf { it.rows.size }
    val doneStrengthSets = blocks.filter { !it.isTimed }.sumOf { it.completedCount }
    val totalActualDone = blocks.sumOf { it.completedCount }
    val liveCompletedBurnKcal = blocks.sumOf { block ->
        block.rows.filter { it.isCompleted }.sumOf { row ->
            if (block.isTimed) {
                val explicit = row.caloriesText.trim().replace(',', '.').toDoubleOrNull()
                if (explicit != null && explicit > 0.0) explicit
                else WorkoutCalorieEstimator.estimateTimedPhaseCalories(
                    phase = block.phase,
                    equipmentKey = block.equipmentKey,
                    equipmentName = block.equipmentName,
                    durationMinutes = (row.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                    bodyWeightKg = effectiveBodyWeightKg,
                    inclinePercent = (row.inclineText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                    speedKmh = (row.speedText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                    resistanceLevel = (row.resistanceText.trim().toIntOrNull() ?: 0).coerceAtLeast(0),
                    distanceKm = (row.distanceText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                )
            } else {
                WorkoutCalorieEstimator.estimateStrengthSetCalories(
                    categoryKey = block.categoryKey,
                    equipmentName = block.equipmentName,
                    weight = (row.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                    unit = block.unit,
                    reps = (row.repsText.trim().toIntOrNull() ?: 10).coerceAtLeast(1),
                    bodyWeightKg = effectiveBodyWeightKg
                )
            }
        }
    }.roundToInt()
    val completionFraction = run {
        val denom = max(1, blocks.sumOf { max(1, it.rows.size) })
        (totalActualDone.toFloat() / denom.toFloat()).coerceIn(0f, 1f)
    }

    val scrollBlocker = rememberSheetBodyScrollBlocker()
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showDeleteSessionConfirm by remember { mutableStateOf(false) }

    NornirModalSheet(
        onDismissRequest = {
            persistDraftItems()
            onDismiss()
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.95f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { persistDraftItems(); onDismiss() }) {
                    Text(tr("收起"), color = MaterialTheme.colorScheme.onSurface)
                }
                Text(
                    text = currentSession.title.ifBlank { tr("训练执行中") },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showAddExercisePicker = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(18.dp))
                    Text(tr("动作"), color = NornirColors.TrainAccent, fontWeight = FontWeight.SemiBold)
                }
                Box {
                    IconButton(onClick = { showOverflowMenu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多操作", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    DropdownMenu(expanded = showOverflowMenu, onDismissRequest = { showOverflowMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(tr("删除本场训练"), color = NornirColors.Coral) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = NornirColors.Coral) },
                            onClick = {
                                showOverflowMenu = false
                                showDeleteSessionConfirm = true
                            }
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Compact Live Header Card
                NornirCard(contentPadding = PaddingValues(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = DayKeyFormatter.formatDurationMMSS(elapsedSec.toInt()),
                            style = TextStyle(fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.weight(1f))
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (totalStrengthSets > 0) "$completedExercises/$totalExercises 动作 · $doneStrengthSets/$totalStrengthSets 组" else "$completedExercises/$totalExercises 项",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (liveCompletedBurnKcal > 0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.LocalFireDepartment,
                                        contentDescription = null,
                                        tint = NornirColors.TrainAccent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "约 $liveCompletedBurnKcal kcal",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        fontWeight = FontWeight.SemiBold,
                                        color = NornirColors.TrainAccent
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Box {
                            Surface(
                                shape = CircleShape,
                                color = NornirColors.TrainAccent.copy(alpha = 0.12f),
                                modifier = Modifier.clip(CircleShape).clickable { restPresetMenuExpanded = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Rounded.Timer, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(14.dp))
                                    Text("${restTimer.defaultSeconds}s", style = MaterialTheme.typography.labelSmall.tabular(), color = NornirColors.TrainAccent, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            DropdownMenu(expanded = restPresetMenuExpanded, onDismissRequest = { restPresetMenuExpanded = false }) {
                                listOf(60, 90, 120, 150, 180).forEach { sec ->
                                    DropdownMenuItem(
                                        text = { Text("组间休息 $sec 秒") },
                                        onClick = {
                                            restPresetMenuExpanded = false
                                            restTimer.defaultSeconds = sec
                                            restTimer.start(sec)
                                            scope.launch { app.configStore.setDefaultRestSeconds(sec) }
                                            persistDraftItems(restTimer.endTimeMillis)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(NornirColors.TrainAccent.copy(alpha = 0.16f))) {
                        Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(completionFraction.coerceAtLeast(0.03f)).clip(CircleShape).background(NornirColors.TrainAccent))
                    }
                }

                if (blocks.isEmpty()) {
                    NornirCard(contentPadding = PaddingValues(24.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("还没有添加动作", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("点右上角「+ 动作」随时添加力量器械、有氧、热身或拉伸。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                            Button(
                                onClick = { showAddExercisePicker = true },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("新增动作", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                } else {
                    blocks.forEachIndexed { idx, block ->
                        LiveExerciseCard(
                            block = block,
                            effectiveBodyWeightKg = effectiveBodyWeightKg,
                            onToggleExpand = { blocks[idx] = block.copy(isExpanded = !block.isExpanded) },
                            onToggleCardioExtras = { blocks[idx] = block.copy(showCardioExtras = !block.showCardioExtras) },
                            onWeightChange = { rIdx, newVal ->
                                val m = block.rows.toMutableList()
                                val updated = m[rIdx].copy(weightText = newVal)
                                m[rIdx] = withAutoCardioCalories(block.equipmentKey, block.equipmentName, block.phase, updated)
                                blocks[idx] = block.copy(rows = m)
                                if (m[rIdx].isCompleted) updatePersistedSet(idx, rIdx)
                                persistDraftItems()
                            },
                            onRepsChange = { rIdx, newVal ->
                                val m = block.rows.toMutableList()
                                m[rIdx] = m[rIdx].copy(repsText = newVal)
                                blocks[idx] = block.copy(rows = m)
                                if (m[rIdx].isCompleted) updatePersistedSet(idx, rIdx)
                                persistDraftItems()
                            },
                            onCardioExtraChange = { rIdx, updater ->
                                val m = block.rows.toMutableList()
                                val updated = updater(m[rIdx])
                                m[rIdx] = withAutoCardioCalories(block.equipmentKey, block.equipmentName, block.phase, updated)
                                blocks[idx] = block.copy(rows = m)
                                if (m[rIdx].isCompleted) updatePersistedSet(idx, rIdx)
                            },
                            onToggleComplete = { rIdx -> toggleSetComplete(idx, rIdx) },
                            onAddSet = {
                                val last = block.rows.lastOrNull()
                                val extra = ActiveSetRowUI(
                                    weightText = last?.weightText ?: "20",
                                    repsText = last?.repsText ?: "10",
                                    previousSummary = last?.previousSummary ?: "—",
                                    isCompleted = false,
                                    savedLogId = null
                                )
                                blocks[idx] = block.copy(rows = block.rows + extra)
                                persistDraftItems()
                            },
                            onRemoveLastSet = {
                                if (block.rows.size > 1 && !block.rows.last().isCompleted) {
                                    blocks[idx] = block.copy(rows = block.rows.dropLast(1))
                                    persistDraftItems()
                                }
                            },
                            onOpenHistory = { historyTarget = block.equipmentKey to block.equipmentName },
                            onRemoveBlock = {
                                blocks.removeAt(idx)
                                persistDraftItems()
                                scope.launch {
                                    app.database.workoutDao().deleteLogsForSessionItem(currentSession.id, block.id)
                                    recomputePRInDb(block.equipmentKey, block.unit)
                                }
                            }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // Pinned Bottom Area: Rest Timer + Finish Button (Zero List Jumping)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PinnedRestTimerBar(timer = restTimer) { newEnd -> persistDraftItems(newEnd) }
                Button(
                    onClick = {
                        persistDraftItems()
                        when {
                            totalActualDone == 0 -> showEmptyExitDialog = true
                            blocks.isNotEmpty() && completedExercises < totalExercises -> showPartialFinishDialog = true
                            else -> completeSessionAndClose()
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp)
                        .height(52.dp)
                ) {
                    Text(trPick("结束本场训练", "結束本場訓練", "Finish session", "この回を終了"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showDeleteSessionConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteSessionConfirm = false },
            title = { Text("确认删除本场训练？") },
            text = { Text("将删除「${currentSession.title.ifBlank { "本场训练" }}」及已打卡的所有组数记录，并自动重算个人纪录。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteSessionConfirm = false
                    scope.launch {
                        val linked = app.database.workoutDao().getLogsForDay(currentSession.dayKey)
                            .filter { it.sessionId == currentSession.id }
                        val affected = linked.filter { it.phase == WorkoutPhase.STRENGTH }
                            .map { it.equipmentKey to it.unit }
                            .toSet()
                        app.database.withTransaction {
                            linked.forEach { app.database.workoutDao().deleteLog(it) }
                            app.database.workoutDao().deleteSession(currentSession)
                            val remaining = app.database.workoutDao().getAllLogs()
                            val prChanges = affected.flatMap { (k, u) -> WorkoutPlanResolver.recomputedPRLogs(k, u, remaining) }
                            if (prChanges.isNotEmpty()) app.database.workoutDao().insertLogs(prChanges)
                        }
                        DayKeyFormatter.dateFromDayKey(currentSession.dayKey)?.let { d ->
                            app.calendarSyncManager.syncWorkoutDay(d, app.database.workoutDao().getLogsForDay(currentSession.dayKey))
                        }
                        onDismiss()
                    }
                }) { Text("删除训练", color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSessionConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showPartialFinishDialog) {
        AlertDialog(
            onDismissRequest = { showPartialFinishDialog = false },
            title = { Text(trPick("结束本场训练？", "結束本場訓練？", "Finish session?", "この回を終了しますか？")) },
            text = { Text("已完成 $completedExercises/$totalExercises 个动作${if (totalStrengthSets > 0) "，共 $doneStrengthSets 组" else ""}。仅保存已完成的记录，结束后将锁定项目清单。") },
            confirmButton = {
                TextButton(onClick = { showPartialFinishDialog = false; completeSessionAndClose() }) {
                    Text("保存并结束", fontWeight = FontWeight.Bold, color = NornirColors.TrainAccent)
                }
            },
            dismissButton = { TextButton(onClick = { showPartialFinishDialog = false }) { Text("返回训练") } }
        )
    }

    if (showEmptyExitDialog) {
        AlertDialog(
            onDismissRequest = { showEmptyExitDialog = false },
            title = { Text("还没有训练记录") },
            text = { Text(trPick("退出后，本场训练将恢复为待开始。", "退出後，本場訓練會恢復為待開始。", "This session will return to your planned workouts.", "この回は未開始に戻ります。")) },
            confirmButton = {
                TextButton(onClick = { showEmptyExitDialog = false; revertToPlannedAndClose() }) {
                    Text("退出训练", fontWeight = FontWeight.Bold, color = NornirColors.Coral)
                }
            },
            dismissButton = { TextButton(onClick = { showEmptyExitDialog = false }) { Text("返回训练") } }
        )
    }

    if (showAddExercisePicker) {
        SessionExercisePickerSheet(
            categories = categories.filter { !it.isArchived },
            equipments = equipments.filter { !it.isArchived },
            allLogs = allLogs,
            allowsMultiSelect = true,
            onSelectMultiple = { chosen ->
                chosen.forEach { eq ->
                    val item = WorkoutPlanResolver.buildSessionItem(eq, allLogs)
                    val prev = WorkoutPlanResolver.latestSessionLogs(eq.remoteKey, item.phase, allLogs, currentSession.id, currentSession.dayKey)
                    val rowsUI = item.rows.mapIndexed { rIdx, r ->
                        val prevRef = prev.getOrNull(rIdx) ?: prev.lastOrNull()
                        val prevCardio = if (item.phase == WorkoutPhase.CARDIO) prevRef else null
                        val raw = ActiveSetRowUI(
                            weightText = WorkoutSetLogEntity.cleanNumber(r.weight),
                            repsText = r.reps.toString(),
                            previousSummary = formatPrevious(prevRef),
                            isCompleted = false,
                            savedLogId = null,
                            inclineText = prevCardio?.takeIf { it.inclinePercent > 0.0 }?.let { WorkoutSetLogEntity.cleanNumber(it.inclinePercent) } ?: "",
                            speedText = prevCardio?.takeIf { it.speedKmh > 0.0 }?.let { WorkoutSetLogEntity.cleanNumber(it.speedKmh) } ?: "",
                            resistanceText = prevCardio?.takeIf { it.resistanceLevel > 0 }?.resistanceLevel?.toString() ?: ""
                        )
                        withAutoCardioCalories(item.equipmentKey, item.equipmentName, item.phase, raw)
                    }
                    blocks.add(
                        ActiveExerciseBlockUI(
                            id = item.id,
                            equipmentKey = item.equipmentKey,
                            equipmentName = item.equipmentName,
                            categoryKey = item.categoryKey,
                            phase = item.phase,
                            unit = item.unit,
                            rows = rowsUI,
                            isExpanded = true
                        )
                    )
                }
                persistDraftItems()
                showAddExercisePicker = false
            },
            onDismiss = { showAddExercisePicker = false }
        )
    }

    historyTarget?.let { (eqKey, eqName) ->
        ExerciseHistorySheet(
            equipmentKey = eqKey,
            equipmentName = eqName,
            accentColor = NornirColors.TrainAccent,
            allLogs = allLogs,
            onDismiss = { historyTarget = null }
        )
    }
}

@Composable
private fun LiveExerciseCard(
    block: ActiveExerciseBlockUI,
    effectiveBodyWeightKg: Double,
    onToggleExpand: () -> Unit,
    onToggleCardioExtras: () -> Unit,
    onWeightChange: (Int, String) -> Unit,
    onRepsChange: (Int, String) -> Unit,
    onCardioExtraChange: (Int, (ActiveSetRowUI) -> ActiveSetRowUI) -> Unit,
    onToggleComplete: (Int) -> Unit,
    onAddSet: () -> Unit,
    onRemoveLastSet: () -> Unit,
    onOpenHistory: () -> Unit,
    onRemoveBlock: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val cardioSpec = remember(block.equipmentKey, block.equipmentName) {
        CardioEquipmentSpec.resolve(block.equipmentKey, block.equipmentName)
    }

    NornirCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f).clickable(onClick = onToggleExpand),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = if (block.isAllCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = if (block.isAllCompleted) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(L10n.equipmentName(block.equipmentKey, block.equipmentName), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!block.isTimed) {
                        val blockKcal = block.rows.filter { it.isCompleted }.sumOf { row ->
                            WorkoutCalorieEstimator.estimateStrengthSetCalories(
                                categoryKey = block.categoryKey,
                                equipmentName = block.equipmentName,
                                weight = (row.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                                unit = block.unit,
                                reps = (row.repsText.trim().toIntOrNull() ?: 10).coerceAtLeast(1),
                                bodyWeightKg = effectiveBodyWeightKg
                            )
                        }.roundToInt()
                        if (blockKcal > 0) {
                            Text(
                                "~$blockKcal kcal",
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = NornirColors.TrainAccent
                            )
                        }
                    }
                    if (!block.isExpanded) {
                        Text(
                            if (block.isTimed) (if (block.isAllCompleted) "已完成" else "${block.rows.firstOrNull()?.weightText ?: "15"}分")
                            else "${block.completedCount}/${block.rows.size}",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "更多", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        if (!block.isTimed) {
                            DropdownMenuItem(text = { Text("历史进步曲线") }, onClick = { menuExpanded = false; onOpenHistory() })
                        }
                        DropdownMenuItem(text = { Text(if (block.isExpanded) "收起动作" else "展开动作") }, onClick = { menuExpanded = false; onToggleExpand() })
                        DropdownMenuItem(text = { Text("移除该动作", color = NornirColors.Coral) }, onClick = { menuExpanded = false; onRemoveBlock() })
                    }
                }
            }

            if (block.isExpanded) {
                if (block.isTimed) {
                    val row = block.rows.firstOrNull() ?: ActiveSetRowUI(weightText = "15", repsText = "1", previousSummary = "—", isCompleted = false, savedLogId = null)
                    val autoEstimatedKcal = remember(
                        block.equipmentKey,
                        block.equipmentName,
                        block.phase,
                        row.weightText,
                        row.inclineText,
                        row.speedText,
                        row.resistanceText,
                        row.distanceText,
                        effectiveBodyWeightKg
                    ) {
                        val mins = (row.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                        WorkoutCalorieEstimator.estimateTimedPhaseCalories(
                            phase = block.phase,
                            equipmentKey = block.equipmentKey,
                            equipmentName = block.equipmentName,
                            durationMinutes = mins,
                            bodyWeightKg = effectiveBodyWeightKg,
                            inclinePercent = (row.inclineText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            speedKmh = (row.speedText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                            resistanceLevel = (row.resistanceText.trim().toIntOrNull() ?: 0).coerceAtLeast(0),
                            distanceKm = (row.distanceText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                        ).roundToInt()
                    }
                    val displayKcal = row.caloriesText.trim().replace(',', '.').toDoubleOrNull()?.roundToInt() ?: autoEstimatedKcal

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (row.isCompleted) NornirColors.TrainAccent.copy(alpha = 0.10f) else Color.Transparent)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(block.phase.title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (displayKcal > 0) {
                                    Text(
                                        text = if (row.isCaloriesManuallyEdited) "消耗 $displayKcal kcal" else "约 $displayKcal kcal",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        fontWeight = FontWeight.Medium,
                                        color = NornirColors.TrainAccent
                                    )
                                }
                            }
                            Text(tr("时长（分钟）"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        }
                        CompactNumericCell(value = row.weightText, isDecimal = true, onValueChange = { onWeightChange(0, it) }, modifier = Modifier.width(84.dp))
                        SetCheckTile(isCompleted = row.isCompleted, isPR = false, onClick = { onToggleComplete(0) })
                    }

                    if (block.phase == WorkoutPhase.CARDIO) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onToggleCardioExtras)
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                if (block.showCardioExtras) tr("收起有氧参数") else cardioSpec.localizedCollapsedPrompt,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Icon(if (block.showCardioExtras) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        }

                        if (block.showCardioExtras) {
                            cardioSpec.fields.chunked(2).forEach { pair ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { field ->
                                        val currentValue = when (field.kind) {
                                            CardioMetricKind.INCLINE -> row.inclineText
                                            CardioMetricKind.SPEED -> row.speedText
                                            CardioMetricKind.RESISTANCE -> row.resistanceText
                                            CardioMetricKind.DISTANCE -> row.distanceText
                                            CardioMetricKind.CALORIES -> row.caloriesText
                                        }
                                        val hint = if (field.kind == CardioMetricKind.CALORIES && autoEstimatedKcal > 0) {
                                            "~$autoEstimatedKcal"
                                        } else {
                                            "—"
                                        }
                                        InlineExtraInput(
                                            label = field.localizedShortLabel,
                                            value = currentValue,
                                            placeholder = hint,
                                            isDecimal = field.isDecimal,
                                            onValueChange = { v ->
                                                onCardioExtraChange(0) { cur ->
                                                    when (field.kind) {
                                                        CardioMetricKind.INCLINE -> cur.copy(inclineText = v)
                                                        CardioMetricKind.SPEED -> cur.copy(speedText = v)
                                                        CardioMetricKind.RESISTANCE -> cur.copy(resistanceText = v)
                                                        CardioMetricKind.DISTANCE -> cur.copy(distanceText = v)
                                                        CardioMetricKind.CALORIES -> cur.copy(
                                                            caloriesText = v,
                                                            isCaloriesManuallyEdited = v.isNotBlank()
                                                        )
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (pair.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("组"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(24.dp))
                        Text(tr("上次"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(62.dp))
                        Text(block.unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                        Text(tr("次数"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(64.dp))
                        Text(tr("完成"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(42.dp))
                    }

                    block.rows.forEachIndexed { rIdx, row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (row.isCompleted) NornirColors.TrainAccent.copy(alpha = 0.10f) else Color.Transparent)
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "${rIdx + 1}",
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = if (row.isCompleted) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(24.dp)
                            )
                            Text(
                                row.previousSummary,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.width(62.dp)
                            )
                            CompactNumericCell(value = row.weightText, isDecimal = true, onValueChange = { onWeightChange(rIdx, it) }, modifier = Modifier.weight(1f))
                            CompactNumericCell(value = row.repsText, isDecimal = false, onValueChange = { onRepsChange(rIdx, it) }, modifier = Modifier.width(64.dp))
                            SetCheckTile(isCompleted = row.isCompleted, isPR = row.isPR, onClick = { onToggleComplete(rIdx) })
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            color = NornirColors.TrainAccent.copy(alpha = 0.10f),
                            shape = CircleShape,
                            modifier = Modifier.clip(CircleShape).clickable(onClick = onAddSet)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(14.dp))
                                Text(tr("加一组"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                            }
                        }
                        if (block.rows.size > 1 && !block.rows.last().isCompleted) {
                            TextButton(onClick = onRemoveLastSet, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                                Text(tr("删尾组"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineExtraInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "—",
    isDecimal: Boolean = true
) {
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                focusRequester.requestFocus()
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isDecimal) KeyboardType.Decimal else KeyboardType.Number
                ),
                cursorBrush = SolidColor(NornirColors.TrainAccent),
                textStyle = MaterialTheme.typography.bodySmall.tabular().copy(
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                decorationBox = { inner ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                maxLines = 1
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
            )
        }
    }
}

@Composable
private fun CompactNumericCell(
    value: String,
    isDecimal: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f))
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                focusRequester.requestFocus()
            }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (isDecimal) KeyboardType.Decimal else KeyboardType.Number),
            cursorBrush = SolidColor(NornirColors.TrainAccent),
            textStyle = MaterialTheme.typography.bodyMedium.tabular().copy(
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
        )
    }
}

@Composable
private fun SetCheckTile(isCompleted: Boolean, isPR: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 34.dp, height = 32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (isCompleted) NornirColors.TrainFilledAccent else MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isCompleted && isPR) Icons.Rounded.EmojiEvents else Icons.Rounded.Check,
                contentDescription = if (isCompleted) "已完成" else "完成",
                tint = if (isCompleted) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// MARK: - Dedicated Structure-Locked Completed Workout Editor (Weight/Reps/Duration ONLY — Zero Add Items!)

private data class CompletedEditRow(
    val logId: String,
    val setIndex: Int,
    val weightText: String,
    val repsText: String,
    val inclineText: String = "",
    val speedText: String = "",
    val resistanceText: String = "",
    val distanceText: String = "",
    val caloriesText: String = "",
    val isCaloriesManuallyEdited: Boolean = false
)

private data class CompletedEditGroup(
    val id: String,
    val equipmentKey: String,
    val equipmentName: String,
    val phase: WorkoutPhase,
    val unit: String,
    val rows: List<CompletedEditRow>
) {
    val isTimed: Boolean get() = unit == "min" || phase != WorkoutPhase.STRENGTH
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompletedWorkoutEditorSheet(
    session: WorkoutSessionEntity,
    allLogs: List<WorkoutSetLogEntity>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sessionDate = remember(session.dayKey) { DayKeyFormatter.dateFromDayKey(session.dayKey) ?: LocalDate.now() }
    val config by app.configStore.configFlow.collectAsState()
    val bodyRecords by app.database.bodyMetricDao().observeAllRecords().collectAsState(initial = emptyList())
    val effectiveBodyWeightKg = remember(bodyRecords, config.bodySex) {
        WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg = bodyRecords.firstOrNull { it.hasWeight }?.weightKg,
            sex = config.bodySex
        )
    }

    var durationMinutes by remember(session.id) {
        mutableIntStateOf(max(1, (session.durationSeconds / 60.0).roundToInt()))
    }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    fun recomputeEditCardioKcal(group: CompletedEditGroup, row: CompletedEditRow): CompletedEditRow {
        if (group.phase != WorkoutPhase.CARDIO || row.isCaloriesManuallyEdited) return row
        val mins = (row.weightText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val est = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey = group.equipmentKey,
            equipmentName = group.equipmentName,
            durationMinutes = mins,
            bodyWeightKg = effectiveBodyWeightKg,
            inclinePercent = (row.inclineText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            speedKmh = (row.speedText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            resistanceLevel = (row.resistanceText.trim().toIntOrNull() ?: 0).coerceAtLeast(0),
            distanceKm = (row.distanceText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        )
        return row.copy(caloriesText = if (est > 0.0) est.roundToInt().toString() else "")
    }

    val groups = remember(session.id) {
        val recorded = allLogs
            .filter { it.sessionId == session.id }
            .sortedWith(compareBy<WorkoutSetLogEntity> { it.performedAt }.thenBy { it.setIndex })
        val order = LinkedHashSet<String>()
        val bucket = mutableMapOf<String, MutableList<WorkoutSetLogEntity>>()
        for (log in recorded) {
            val key = log.sessionItemId ?: "${log.phaseRaw}-${log.equipmentKey}"
            order.add(key)
            bucket.getOrPut(key) { mutableListOf() }.add(log)
        }
        mutableStateListOf<CompletedEditGroup>().apply {
            order.forEach { key ->
                val list = bucket[key].orEmpty()
                val first = list.firstOrNull() ?: return@forEach
                add(
                    CompletedEditGroup(
                        id = key,
                        equipmentKey = first.equipmentKey,
                        equipmentName = first.equipmentNameSnapshot,
                        phase = first.phase,
                        unit = first.unit,
                        rows = list.mapIndexed { idx, log ->
                            val autoEst = if (first.phase == WorkoutPhase.CARDIO) {
                                WorkoutCalorieEstimator.estimateCardioCalories(
                                    equipmentKey = first.equipmentKey,
                                    equipmentName = first.equipmentNameSnapshot,
                                    durationMinutes = log.durationMinutes,
                                    bodyWeightKg = effectiveBodyWeightKg,
                                    inclinePercent = log.inclinePercent,
                                    speedKmh = log.speedKmh,
                                    resistanceLevel = log.resistanceLevel,
                                    distanceKm = log.distanceKm
                                )
                            } else 0.0
                            val isCustom = log.caloriesBurned > 0.0 && abs(log.caloriesBurned - autoEst) > 2.0
                            CompletedEditRow(
                                logId = log.id,
                                setIndex = idx + 1,
                                weightText = WorkoutSetLogEntity.cleanNumber(log.weight),
                                repsText = log.reps.toString(),
                                inclineText = if (log.inclinePercent > 0.0) WorkoutSetLogEntity.cleanNumber(log.inclinePercent) else "",
                                speedText = if (log.speedKmh > 0.0) WorkoutSetLogEntity.cleanNumber(log.speedKmh) else "",
                                resistanceText = if (log.resistanceLevel > 0) log.resistanceLevel.toString() else "",
                                distanceText = if (log.distanceKm > 0.0) WorkoutSetLogEntity.cleanNumber(log.distanceKm) else "",
                                caloriesText = when {
                                    log.caloriesBurned > 0.0 -> log.caloriesBurned.roundToInt().toString()
                                    autoEst > 0.0 -> autoEst.roundToInt().toString()
                                    else -> ""
                                },
                                isCaloriesManuallyEdited = isCustom
                            )
                        }
                    )
                )
            }
        }
    }

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消", color = MaterialTheme.colorScheme.onSurface) }
                Text("修正训练记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = {
                        scope.launch {
                            val affectedPairs = mutableSetOf<Pair<String, String>>()
                            app.database.withTransaction {
                                val existingById = app.database.workoutDao().getLogsForDay(session.dayKey).associateBy { it.id }
                                val toUpdate = mutableListOf<WorkoutSetLogEntity>()
                                for (g in groups) {
                                    for (r in g.rows) {
                                        val orig = existingById[r.logId] ?: continue
                                        val w = (r.weightText.replace(',', '.').toDoubleOrNull() ?: orig.weight).coerceAtLeast(0.0)
                                        val reps = if (g.isTimed) 1 else (r.repsText.toIntOrNull() ?: orig.reps).coerceAtLeast(1)
                                        if (g.phase == WorkoutPhase.CARDIO) {
                                            val inc = (r.inclineText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                                            val spd = (r.speedText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                                            val res = (r.resistanceText.trim().toIntOrNull() ?: 0).coerceAtLeast(0)
                                            val dist = (r.distanceText.replace(',', '.').toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                                            val explicitKcal = r.caloriesText.trim().replace(',', '.').toDoubleOrNull()
                                            val kcal = explicitKcal?.coerceAtLeast(0.0)
                                                ?: WorkoutCalorieEstimator.estimateCardioCalories(
                                                    equipmentKey = g.equipmentKey,
                                                    equipmentName = g.equipmentName,
                                                    durationMinutes = w,
                                                    bodyWeightKg = effectiveBodyWeightKg,
                                                    inclinePercent = inc,
                                                    speedKmh = spd,
                                                    resistanceLevel = res,
                                                    distanceKm = dist
                                                )
                                            toUpdate.add(
                                                orig.copy(
                                                    weight = w,
                                                    reps = reps,
                                                    inclinePercent = inc,
                                                    speedKmh = spd,
                                                    resistanceLevel = res,
                                                    distanceKm = dist,
                                                    caloriesBurned = kcal
                                                )
                                            )
                                        } else {
                                            toUpdate.add(orig.copy(weight = w, reps = reps))
                                        }
                                        if (g.phase == WorkoutPhase.STRENGTH) affectedPairs.add(g.equipmentKey to g.unit)
                                    }
                                }
                                if (toUpdate.isNotEmpty()) app.database.workoutDao().insertLogs(toUpdate)
                                app.database.workoutDao().upsertSession(
                                    session.copy(
                                        durationSeconds = max(60, durationMinutes * 60),
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                                val allFresh = app.database.workoutDao().getAllLogs()
                                val prChanges = mutableListOf<WorkoutSetLogEntity>()
                                for ((k, u) in affectedPairs) {
                                    prChanges.addAll(WorkoutPlanResolver.recomputedPRLogs(k, u, allFresh))
                                }
                                if (prChanges.isNotEmpty()) app.database.workoutDao().insertLogs(prChanges)
                            }
                            app.calendarSyncManager.syncWorkoutDay(sessionDate, app.database.workoutDao().getLogsForDay(session.dayKey))
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDismiss()
                        }
                    }
                ) {
                    Text("保存", fontWeight = FontWeight.Bold, color = NornirColors.TrainAccent)
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NornirCard(contentPadding = PaddingValues(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(session.title.ifBlank { "已完成训练" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${session.dayKey} · 已锁定项目结构", style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("训练总时长", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = CircleShape) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    enabled = durationMinutes > 5,
                                    onClick = { durationMinutes = (durationMinutes - 5).coerceAtLeast(1) },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Rounded.Remove, contentDescription = "减少", modifier = Modifier.size(16.dp)) }
                                Text("$durationMinutes 分钟", style = MaterialTheme.typography.labelLarge.tabular(), fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent, modifier = Modifier.padding(horizontal = 6.dp))
                                IconButton(
                                    enabled = durationMinutes < 360,
                                    onClick = { durationMinutes = (durationMinutes + 5).coerceAtMost(360) },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Rounded.Add, contentDescription = "增加", modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                }

                groups.forEachIndexed { gIdx, group ->
                    NornirCard(contentPadding = PaddingValues(14.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(group.equipmentName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(if (group.isTimed) group.phase.title else "${group.rows.size} 组", style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (group.isTimed) {
                                val cardioSpec = remember(group.equipmentKey, group.equipmentName) {
                                    CardioEquipmentSpec.resolve(group.equipmentKey, group.equipmentName)
                                }
                                group.rows.forEachIndexed { rIdx, row ->
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text("时长（分钟）", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                            CompactNumericCell(
                                                value = row.weightText,
                                                isDecimal = true,
                                                onValueChange = { v ->
                                                    val m = group.rows.toMutableList()
                                                    m[rIdx] = recomputeEditCardioKcal(group, row.copy(weightText = v))
                                                    groups[gIdx] = group.copy(rows = m)
                                                },
                                                modifier = Modifier.width(86.dp)
                                            )
                                        }
                                        if (group.phase == WorkoutPhase.CARDIO) {
                                            cardioSpec.fields.chunked(2).forEach { pair ->
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    pair.forEach { field ->
                                                        val curVal = when (field.kind) {
                                                            CardioMetricKind.INCLINE -> row.inclineText
                                                            CardioMetricKind.SPEED -> row.speedText
                                                            CardioMetricKind.RESISTANCE -> row.resistanceText
                                                            CardioMetricKind.DISTANCE -> row.distanceText
                                                            CardioMetricKind.CALORIES -> row.caloriesText
                                                        }
                                                        InlineExtraInput(
                                                            label = field.shortLabel,
                                                            value = curVal,
                                                            isDecimal = field.isDecimal,
                                                            onValueChange = { v ->
                                                                val m = group.rows.toMutableList()
                                                                val updated = when (field.kind) {
                                                                    CardioMetricKind.INCLINE -> row.copy(inclineText = v)
                                                                    CardioMetricKind.SPEED -> row.copy(speedText = v)
                                                                    CardioMetricKind.RESISTANCE -> row.copy(resistanceText = v)
                                                                    CardioMetricKind.DISTANCE -> row.copy(distanceText = v)
                                                                    CardioMetricKind.CALORIES -> row.copy(caloriesText = v, isCaloriesManuallyEdited = v.isNotBlank())
                                                                }
                                                                m[rIdx] = recomputeEditCardioKcal(group, updated)
                                                                groups[gIdx] = group.copy(rows = m)
                                                            },
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                    }
                                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text("组", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(30.dp))
                                    Text("重量（${group.unit}）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                                    Text("次数", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(84.dp))
                                }
                                group.rows.forEachIndexed { rIdx, row ->
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("${row.setIndex}", style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(30.dp))
                                        CompactNumericCell(
                                            value = row.weightText,
                                            isDecimal = true,
                                            onValueChange = { v ->
                                                val m = group.rows.toMutableList()
                                                m[rIdx] = row.copy(weightText = v)
                                                groups[gIdx] = group.copy(rows = m)
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                        CompactNumericCell(
                                            value = row.repsText,
                                            isDecimal = false,
                                            onValueChange = { v ->
                                                val m = group.rows.toMutableList()
                                                m[rIdx] = row.copy(repsText = v)
                                                groups[gIdx] = group.copy(rows = m)
                                            },
                                            modifier = Modifier.width(84.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Text(
                    "已完成训练不支持新增项目或增删组数，仅支持修正已记录的重量、次数与时长。如需继续练其他项目，请返回首页新建一场新的训练计划。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
                )

                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NornirColors.Coral),
                    border = BorderStroke(1.dp, NornirColors.Coral.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("删除这场训练", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("确认删除这场训练？") },
            text = { Text("将删除「${session.title.ifBlank { "已完成训练" }}」及关联的全部组记录，并自动重新计算个人纪录与同步日历。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    scope.launch {
                        val linked = allLogs.filter { it.sessionId == session.id }
                        val affected = linked.filter { it.phase == WorkoutPhase.STRENGTH }.map { it.equipmentKey to it.unit }.toSet()
                        app.database.withTransaction {
                            linked.forEach { app.database.workoutDao().deleteLog(it) }
                            app.database.workoutDao().deleteSession(session)
                            val remaining = app.database.workoutDao().getAllLogs()
                            val prChanges = affected.flatMap { (k, u) -> WorkoutPlanResolver.recomputedPRLogs(k, u, remaining) }
                            if (prChanges.isNotEmpty()) app.database.workoutDao().insertLogs(prChanges)
                        }
                        app.calendarSyncManager.syncWorkoutDay(sessionDate, app.database.workoutDao().getLogsForDay(session.dayKey))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onDismiss()
                    }
                }) { Text("删除训练", color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }
}

// MARK: - Unified Multi-Select Exercise Picker (Muscle-Group Filter + Thumb-Reachable Bottom CTA)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionExercisePickerSheet(
    categories: List<EquipmentCategoryEntity>,
    equipments: List<GymEquipmentEntity>,
    allLogs: List<WorkoutSetLogEntity>,
    allowsMultiSelect: Boolean = true,
    onSelectMultiple: (List<GymEquipmentEntity>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedCategoryKey by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    val selectedKeys = remember { mutableStateListOf<String>() }

    val activeEqs = remember(equipments) {
        equipments.filter { !it.isArchived && it.remoteKey != "eq-warmup-general" && it.remoteKey != "eq-stretch-general" }
    }

    val recentEqs = remember(activeEqs) {
        activeEqs.filter { it.lastUsedAt != null }.sortedByDescending { it.lastUsedAt ?: 0L }.take(5)
    }

    val filtered = remember(activeEqs, selectedCategoryKey, search) {
        val q = search.trim().lowercase()
        activeEqs.filter { eq ->
            val catOk = selectedCategoryKey == null || eq.categoryKey == selectedCategoryKey
            val textOk = q.isEmpty() || eq.name.lowercase().contains(q) || eq.aliases.lowercase().contains(q)
            catOk && textOk
        }
    }

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消", color = MaterialTheme.colorScheme.onSurface) }
                Text("选择动作", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(56.dp))
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("搜索动作或器械") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CategoryFilterChip("全部", selectedCategoryKey == null) { selectedCategoryKey = null }
                    categories.forEach { cat ->
                        CategoryFilterChip(cat.name, selectedCategoryKey == cat.remoteKey) { selectedCategoryKey = cat.remoteKey }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(
                modifier = Modifier.weight(1f).nestedScroll(scrollBlocker).padding(horizontal = 16.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (search.isBlank() && selectedCategoryKey == null && recentEqs.isNotEmpty()) {
                    item(key = "hdr_recent") {
                        Text("最近使用", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                    }
                    items(recentEqs, key = { "rec_${it.id}" }) { eq ->
                        PickerEquipmentRow(
                            eq = eq,
                            lastLog = allLogs.firstOrNull { it.equipmentKey == eq.remoteKey },
                            isSelected = eq.remoteKey in selectedKeys,
                            allowsMultiSelect = allowsMultiSelect
                        ) {
                            if (allowsMultiSelect) {
                                if (eq.remoteKey in selectedKeys) selectedKeys.remove(eq.remoteKey) else selectedKeys.add(eq.remoteKey)
                            } else {
                                onSelectMultiple(listOf(eq))
                            }
                        }
                    }
                }

                categories.forEach { cat ->
                    val catItems = filtered.filter { it.categoryKey == cat.remoteKey }
                    if (catItems.isNotEmpty()) {
                        item(key = "hdr_${cat.remoteKey}") {
                            Text(cat.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                        }
                        items(catItems, key = { it.id }) { eq ->
                            PickerEquipmentRow(
                                eq = eq,
                                lastLog = allLogs.firstOrNull { it.equipmentKey == eq.remoteKey },
                                isSelected = eq.remoteKey in selectedKeys,
                                allowsMultiSelect = allowsMultiSelect
                            ) {
                                if (allowsMultiSelect) {
                                    if (eq.remoteKey in selectedKeys) selectedKeys.remove(eq.remoteKey) else selectedKeys.add(eq.remoteKey)
                                } else {
                                    onSelectMultiple(listOf(eq))
                                }
                            }
                        }
                    }
                }
            }

            if (allowsMultiSelect) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .navigationBarsPadding()
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Button(
                        enabled = selectedKeys.isNotEmpty(),
                        onClick = {
                            val byKey = activeEqs.associateBy { it.remoteKey }
                            onSelectMultiple(selectedKeys.mapNotNull { byKey[it] })
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NornirColors.TrainFilledAccent,
                            contentColor = Color.White,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .height(50.dp)
                    ) {
                        Text(
                            if (selectedKeys.isEmpty()) "请勾选要添加的动作" else "添加 ${selectedKeys.size} 个动作",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterChip(title: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) NornirColors.TrainFilledAccent else MaterialTheme.colorScheme.surface,
        shape = CircleShape,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun PickerEquipmentRow(
    eq: GymEquipmentEntity,
    lastLog: WorkoutSetLogEntity?,
    isSelected: Boolean,
    allowsMultiSelect: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(eq.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                if (lastLog != null) {
                    Text("上次 ${lastLog.formattedSummary}", style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (allowsMultiSelect) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isSelected) NornirColors.TrainAccent else MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                Icon(Icons.Rounded.Add, contentDescription = "添加", tint = NornirColors.TrainAccent)
            }
        }
    }
}

// MARK: - Create / Edit Reusable Workout Template Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutTemplateEditorSheet(
    existingTemplate: WorkoutTemplateEntity?,
    categories: List<EquipmentCategoryEntity>,
    equipments: List<GymEquipmentEntity>,
    allLogs: List<WorkoutSetLogEntity>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember { mutableStateOf(existingTemplate?.name ?: "") }
    val items = remember {
        mutableStateListOf<WorkoutTemplateItem>().apply {
            existingTemplate?.decodedItems()?.let { addAll(it) }
        }
    }
    var showPicker by remember { mutableStateOf(false) }

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("取消", color = MaterialTheme.colorScheme.onSurface) }
                Text(
                    if (existingTemplate == null) "新建训练模板" else "编辑模板",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    enabled = name.trim().isNotEmpty() && items.isNotEmpty(),
                    onClick = {
                        val clean = name.trim()
                        val subtitle = items.take(4).joinToString(" · ") { it.equipmentName }
                        val entity = existingTemplate?.copy(
                            name = clean,
                            subtitle = subtitle,
                            itemsJson = WorkoutTemplateEntity.encodeItems(items.toList()),
                            updatedAt = System.currentTimeMillis()
                        ) ?: WorkoutTemplateEntity(
                            name = clean,
                            subtitle = subtitle,
                            colorToken = "mint",
                            itemsJson = WorkoutTemplateEntity.encodeItems(items.toList()),
                            sortOrder = 50,
                            isPreset = false
                        )
                        scope.launch {
                            app.database.workoutTemplateDao().upsertTemplate(entity)
                            onDismiss()
                        }
                    }
                ) {
                    Text("保存", fontWeight = FontWeight.Bold, color = NornirColors.TrainAccent)
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("模板名称（如：胸 + 三头）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Text("包含动作（${items.size}）", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

            LazyColumn(
                modifier = Modifier.weight(1f).nestedScroll(scrollBlocker),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(items.size) { idx ->
                    val item = items[idx]
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.equipmentName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                                Text(if (item.defaultUnit == "min") "计时项目" else "默认 ${item.targetSets} 组", style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (item.defaultUnit != "min") {
                                IconButton(
                                    onClick = { if (item.targetSets > 1) items[idx] = item.copy(targetSets = item.targetSets - 1) },
                                    modifier = Modifier.size(28.dp)
                                ) { Icon(Icons.Rounded.Remove, contentDescription = "减少组数", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp)) }
                                Text("${item.targetSets}", style = MaterialTheme.typography.bodyMedium.tabular(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                                IconButton(
                                    onClick = { if (item.targetSets < 10) items[idx] = item.copy(targetSets = item.targetSets + 1) },
                                    modifier = Modifier.size(28.dp)
                                ) { Icon(Icons.Rounded.Add, contentDescription = "增加组数", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp)) }
                            }
                            IconButton(
                                enabled = idx > 0,
                                onClick = {
                                    if (idx > 0) {
                                        val moved = items.removeAt(idx)
                                        items.add(idx - 1, moved)
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "上移", tint = if (idx > 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f), modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                enabled = idx < items.lastIndex,
                                onClick = {
                                    if (idx < items.lastIndex) {
                                        val moved = items.removeAt(idx)
                                        items.add(idx + 1, moved)
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "下移", tint = if (idx < items.lastIndex) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f), modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { items.removeAt(idx) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "移除", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                item {
                    Button(
                        onClick = { showPicker = true },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加动作到模板", fontWeight = FontWeight.SemiBold)
                    }
                }

                if (existingTemplate != null) {
                    item {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    app.database.workoutTemplateDao().deleteTemplate(existingTemplate)
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("删除该模板", color = NornirColors.Coral)
                        }
                    }
                }
            }
        }
    }

    if (showPicker) {
        SessionExercisePickerSheet(
            categories = categories.filter { !it.isArchived },
            equipments = equipments.filter { !it.isArchived },
            allLogs = allLogs,
            allowsMultiSelect = true,
            onSelectMultiple = { selected ->
                selected.forEach { eq ->
                    val phase = WorkoutPhase.defaultPhase(eq.categoryKey)
                    val isTimed = eq.defaultUnit == "min" || phase != WorkoutPhase.STRENGTH
                    items.add(
                        WorkoutTemplateItem(
                            equipmentKey = eq.remoteKey,
                            equipmentName = eq.name,
                            categoryKey = eq.categoryKey,
                            phaseRaw = phase.rawValue,
                            targetSets = if (isTimed) 1 else 3,
                            defaultReps = if (isTimed) 1 else 12,
                            defaultWeight = if (isTimed) 20.0 else 0.0,
                            defaultUnit = eq.defaultUnit
                        )
                    )
                }
                showPicker = false
            },
            onDismiss = { showPicker = false }
        )
    }
}
