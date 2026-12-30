package com.nornir.app.ui.train

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.EquipmentCategoryEntity
import com.nornir.app.data.local.GymEquipmentEntity
import com.nornir.app.data.local.WorkoutPhase
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.domain.CardioEquipmentSpec
import com.nornir.app.domain.CardioMetricKind
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.WorkoutCalorieEstimator
import com.nornir.app.domain.WorkoutFlowAdvisor
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirIcons
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogWorkoutSetSheet(
    targetDate: LocalDate,
    initialPhase: WorkoutPhase = WorkoutPhase.STRENGTH,
    initialEquipment: GymEquipmentEntity? = null,
    categories: List<EquipmentCategoryEntity>,
    equipments: List<GymEquipmentEntity>,
    allLogs: List<WorkoutSetLogEntity>,
    sessionId: String? = null,
    sessionItemId: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val config by app.configStore.configFlow.collectAsState()
    val bodyRecords by app.database.bodyMetricDao().observeAllRecords().collectAsState(initial = emptyList())
    val effectiveBodyWeightKg = remember(bodyRecords, config.bodySex) {
        WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg = bodyRecords.firstOrNull { it.hasWeight }?.weightKg,
            sex = config.bodySex
        )
    }

    var selectedPhase by remember { mutableStateOf(initialPhase) }

    // Strength logger state
    var selectedEquipment by remember {
        mutableStateOf(if (initialPhase == WorkoutPhase.STRENGTH) initialEquipment else null)
    }
    var selectedCategoryKey by remember { mutableStateOf<String?>(null) }
    var searchText by remember { mutableStateOf("") }
    var weight by remember { mutableDoubleStateOf(20.0) }
    var weightText by remember { mutableStateOf("20") }
    var reps by remember { mutableIntStateOf(12) }
    var unit by remember { mutableStateOf("kg") }
    var isBodyweight by remember { mutableStateOf(false) }

    // Warm-up / Stretch light logger state
    var selectedLightItemKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var lightDuration by remember {
        mutableDoubleStateOf(if (initialPhase == WorkoutPhase.STRETCH) 10.0 else 8.0)
    }
    var lightNote by remember { mutableStateOf("") }

    // Cardio logger state
    var selectedCardioEquipment by remember { mutableStateOf<GymEquipmentEntity?>(null) }
    var cardioMinutes by remember { mutableDoubleStateOf(30.0) }
    var cardioMinutesText by remember { mutableStateOf("30") }
    var inclineText by remember { mutableStateOf("") }
    var speedText by remember { mutableStateOf("") }
    var resistanceText by remember { mutableStateOf("") }
    var distanceText by remember { mutableStateOf("") }
    var caloriesText by remember { mutableStateOf("") }
    var isCaloriesManuallyEdited by remember { mutableStateOf(false) }
    var cardioNote by remember { mutableStateOf("") }
    var showCardioOptionalMetrics by remember { mutableStateOf(false) }

    var showQuickAddEquipment by remember { mutableStateOf(false) }
    var showEquipmentHistory by remember { mutableStateOf(false) }

    // Derived collections
    val strengthCategories = remember(categories) { categories.filter { it.isStrengthCategory } }
    val strengthEquipments = remember(equipments, strengthCategories) {
        val catKeys = strengthCategories.map { it.remoteKey }.toSet()
        equipments.filter { it.categoryKey in catKeys }
    }
    val cardioEquipments = remember(equipments) {
        equipments.filter { it.categoryKey == "cat-cardio" }.sortedBy { it.sortOrder }
    }
    val warmupItems = remember(equipments) {
        equipments
            .filter { it.categoryKey == "cat-warmup" && it.remoteKey != "eq-warmup-general" }
            .sortedBy { it.sortOrder }
    }
    val warmupQuickCardioItems = remember(equipments) {
        val byKey = equipments.associateBy { it.remoteKey }
        WorkoutFlowAdvisor.warmupQuickCardioKeys.mapNotNull { byKey[it] }
    }
    val stretchItems = remember(equipments) {
        equipments
            .filter { it.categoryKey == "cat-stretch" && it.remoteKey != "eq-stretch-general" }
            .sortedBy { it.sortOrder }
    }

    val targetDayKey = remember(targetDate) { DayKeyFormatter.dayKey(targetDate) }
    val todayAllLogs = remember(allLogs, targetDayKey) {
        allLogs.filter { it.dayKey == targetDayKey }.sortedBy { it.performedAt }
    }

    fun todayLogs(phase: WorkoutPhase): List<WorkoutSetLogEntity> =
        todayAllLogs.filter { it.phase == phase }

    val recommendedStretchItems = remember(todayAllLogs, stretchItems) {
        val keys = WorkoutFlowAdvisor.recommendedStretchKeys(todayAllLogs)
        val byKey = stretchItems.associateBy { it.remoteKey }
        keys.mapNotNull { byKey[it] }
    }

    fun lastHistoricalSet(eq: GymEquipmentEntity, phase: WorkoutPhase): WorkoutSetLogEntity? =
        allLogs.firstOrNull { it.equipmentKey == eq.remoteKey && it.phase == phase }

    fun clearCardioOptionals() {
        inclineText = ""
        speedText = ""
        resistanceText = ""
        distanceText = ""
        caloriesText = ""
        isCaloriesManuallyEdited = false
        cardioNote = ""
    }

    fun selectCardioMachine(eq: GymEquipmentEntity) {
        selectedCardioEquipment = eq
        isCaloriesManuallyEdited = false
        val last = lastHistoricalSet(eq, WorkoutPhase.CARDIO)
        if (last != null) {
            val mins = if (last.durationMinutes > 0.0) last.durationMinutes else 30.0
            cardioMinutes = mins
            cardioMinutesText = WorkoutSetLogEntity.cleanNumber(mins)
            inclineText = if (last.inclinePercent > 0.0) WorkoutSetLogEntity.cleanNumber(last.inclinePercent) else ""
            speedText = if (last.speedKmh > 0.0) WorkoutSetLogEntity.cleanNumber(last.speedKmh) else ""
            resistanceText = if (last.resistanceLevel > 0) last.resistanceLevel.toString() else ""
            distanceText = if (last.distanceKm > 0.0) WorkoutSetLogEntity.cleanNumber(last.distanceKm) else ""
            val est = WorkoutCalorieEstimator.estimateCardioCalories(
                equipmentKey = eq.remoteKey,
                equipmentName = eq.name,
                durationMinutes = mins,
                bodyWeightKg = effectiveBodyWeightKg,
                inclinePercent = last.inclinePercent,
                speedKmh = last.speedKmh,
                resistanceLevel = last.resistanceLevel,
                distanceKm = last.distanceKm
            )
            caloriesText = when {
                last.caloriesBurned > 0.0 -> last.caloriesBurned.roundToInt().toString()
                est > 0.0 -> est.roundToInt().toString()
                else -> ""
            }
            cardioNote = ""
            showCardioOptionalMetrics = last.cardioMetricsTags.isNotEmpty()
        } else {
            cardioMinutes = 30.0
            cardioMinutesText = "30"
            clearCardioOptionals()
            val est = WorkoutCalorieEstimator.estimateCardioCalories(
                equipmentKey = eq.remoteKey,
                equipmentName = eq.name,
                durationMinutes = 30.0,
                bodyWeightKg = effectiveBodyWeightKg
            )
            if (est > 0.0) caloriesText = est.roundToInt().toString()
            showCardioOptionalMetrics = false
        }
    }

    fun prepareDefaultCardioMachine() {
        val lastUsedCardio = cardioEquipments
            .filter { it.lastUsedAt != null }
            .maxByOrNull { it.lastUsedAt ?: 0L }
        val target = selectedCardioEquipment ?: lastUsedCardio ?: cardioEquipments.firstOrNull()
        if (target != null) {
            selectCardioMachine(target)
        }
    }

    fun selectStrengthMachine(eq: GymEquipmentEntity) {
        selectedEquipment = eq
        val last = lastHistoricalSet(eq, WorkoutPhase.STRENGTH)
        if (last != null) {
            weight = last.weight
            reps = max(1, last.reps)
            unit = last.unit
            isBodyweight = last.weight <= 0.0 && last.unit != "min"
        } else {
            unit = eq.defaultUnit
            isBodyweight = eq.isBodyweight
            weight = when {
                eq.defaultUnit == "min" -> 5.0
                eq.isBodyweight -> 0.0
                else -> eq.defaultIncrement * 4.0
            }
            reps = 12
        }
        weightText = WorkoutSetLogEntity.cleanNumber(weight)
    }

    // Configure initial state once when opened
    LaunchedEffect(Unit) {
        when (initialPhase) {
            WorkoutPhase.STRENGTH -> {
                if (initialEquipment != null) selectStrengthMachine(initialEquipment)
            }
            WorkoutPhase.CARDIO -> {
                if (initialEquipment != null) selectCardioMachine(initialEquipment)
                else prepareDefaultCardioMachine()
            }
            WorkoutPhase.WARMUP -> {
                lightDuration = 8.0
                if (initialEquipment != null) selectedLightItemKeys = listOf(initialEquipment.remoteKey)
            }
            WorkoutPhase.STRETCH -> {
                lightDuration = 10.0
                if (initialEquipment != null) selectedLightItemKeys = listOf(initialEquipment.remoteKey)
            }
        }
    }

    fun switchPhase(newPhase: WorkoutPhase) {
        if (newPhase == selectedPhase) return
        selectedPhase = newPhase
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        when (newPhase) {
            WorkoutPhase.WARMUP -> {
                selectedEquipment = null
                selectedLightItemKeys = emptyList()
                lightDuration = 8.0
                lightNote = ""
            }
            WorkoutPhase.STRETCH -> {
                selectedEquipment = null
                selectedLightItemKeys = emptyList()
                lightDuration = 10.0
                lightNote = ""
            }
            WorkoutPhase.CARDIO -> {
                selectedEquipment = null
                prepareDefaultCardioMachine()
            }
            WorkoutPhase.STRENGTH -> {
                selectedEquipment = null
                selectedCategoryKey = null
            }
        }
    }

    fun deleteLog(item: WorkoutSetLogEntity) {
        scope.launch {
            app.database.workoutDao().deleteLog(item)
            val remaining = app.database.workoutDao().getLogsForDay(targetDayKey)
            app.calendarSyncManager.syncWorkoutDay(targetDate, remaining)
        }
    }

    fun defaultCategoryKeyForCurrentPhase(): String = when (selectedPhase) {
        WorkoutPhase.WARMUP -> "cat-warmup"
        WorkoutPhase.CARDIO -> "cat-cardio"
        WorkoutPhase.STRETCH -> "cat-stretch"
        WorkoutPhase.STRENGTH -> selectedCategoryKey ?: "cat-chest"
    }

    val navigationTitle = when (selectedPhase) {
        WorkoutPhase.WARMUP -> "记录热身"
        WorkoutPhase.STRENGTH -> selectedEquipment?.name ?: "记录力量"
        WorkoutPhase.CARDIO -> "记录有氧"
        WorkoutPhase.STRETCH -> "记录拉伸"
    }

    val showTopPhasePicker = initialEquipment == null &&
        !(selectedPhase == WorkoutPhase.STRENGTH && selectedEquipment != null)

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .nestedScroll(scrollBlocker)
        ) {
            // Sheet header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectedPhase == WorkoutPhase.STRENGTH && selectedEquipment != null && initialEquipment == null) {
                    TextButton(onClick = { selectedEquipment = null }) {
                        Text("重选器械")
                    }
                } else {
                    TextButton(onClick = onDismiss) {
                        Text("完成")
                    }
                }

                Text(
                    text = navigationTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )

                if (selectedPhase == WorkoutPhase.STRENGTH && selectedEquipment != null) {
                    TextButton(onClick = onDismiss) {
                        Text("完成", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    IconButton(onClick = { showQuickAddEquipment = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "新增自定义项目")
                    }
                }
            }

            if (showTopPhasePicker) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    WorkoutPhase.entries.forEachIndexed { idx, phase ->
                        SegmentedButton(
                            selected = selectedPhase == phase,
                            onClick = { switchPhase(phase) },
                            shape = SegmentedButtonDefaults.itemShape(idx, WorkoutPhase.entries.size),
                            label = { Text(phase.title, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }

            when (selectedPhase) {
                WorkoutPhase.WARMUP,
                WorkoutPhase.STRETCH -> {
                    val phase = selectedPhase
                    val accent = NornirColors.categoryColor(phase.colorToken)
                    val pool = if (phase == WorkoutPhase.WARMUP) warmupItems + warmupQuickCardioItems else stretchItems
                    val poolByKey = remember(pool) { pool.associateBy { it.remoteKey } }
                    val selectedLightEquipments = selectedLightItemKeys.mapNotNull { poolByKey[it] }
                    val phaseLogsToday = todayLogs(phase)
                    val presets = if (phase == WorkoutPhase.WARMUP) listOf(0.0, 5.0, 8.0, 10.0, 15.0)
                    else listOf(0.0, 5.0, 10.0, 15.0, 20.0)

                    val durationSuffix = if (lightDuration > 0.0) {
                        "（${WorkoutSetLogEntity.cleanNumber(lightDuration)} 分钟）"
                    } else {
                        "（仅打卡）"
                    }
                    val buttonTitle = when {
                        selectedLightEquipments.isEmpty() -> "一键打卡${phase.title}$durationSuffix"
                        selectedLightEquipments.size == 1 -> "记录「${selectedLightEquipments.first().name}」$durationSuffix"
                        else -> "记录 ${selectedLightEquipments.size} 项${phase.title}$durationSuffix"
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Duration & quick note card
                        NornirCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    NornirIcons.equipment(phase.symbolName),
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${phase.title}时长",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = if (selectedLightEquipments.isEmpty()) "不选动作也能直接打卡"
                                    else "已选 ${selectedLightEquipments.size} 项",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = if (selectedLightEquipments.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else accent
                                )
                            }

                            Spacer(Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalIconButton(
                                    onClick = {
                                        lightDuration = max(0.0, lightDuration - 1.0)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Remove, contentDescription = "减少分钟")
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    if (lightDuration <= 0.0) {
                                        Text(
                                            "仅打卡",
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = accent
                                        )
                                        Text(
                                            "不计入时长",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Text(
                                            WorkoutSetLogEntity.cleanNumber(lightDuration),
                                            style = MaterialTheme.typography.displaySmall.tabular(),
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "分钟",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                FilledTonalIconButton(
                                    onClick = {
                                        lightDuration += 1.0
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "增加分钟")
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                presets.forEach { preset ->
                                    val active = lightDuration == preset
                                    Surface(
                                        shape = CircleShape,
                                        color = if (active) accent else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(CircleShape)
                                            .clickable {
                                                lightDuration = preset
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                    ) {
                                        Text(
                                            text = if (preset == 0.0) "仅打卡" else "${preset.toInt()}分",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center,
                                            color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 12.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )

                            OutlinedTextField(
                                value = lightNote,
                                onValueChange = { lightNote = it },
                                placeholder = {
                                    Text(
                                        if (phase == WorkoutPhase.WARMUP) "备注（选填，如：慢走坡度 3 + 肩袖激活）"
                                        else "备注（选填，如：重点放松胸小肌与股四头肌）",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Selectable item chips card (2-column grid)
                        NornirCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (phase == WorkoutPhase.WARMUP) "选择热身内容（选填，可多选）"
                                    else "选择拉伸部位（选填，可多选）",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.weight(1f))
                                if (selectedLightItemKeys.isNotEmpty()) {
                                    TextButton(
                                        onClick = {
                                            selectedLightItemKeys = emptyList()
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("清空", color = accent, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            val onToggleItem: (String) -> Unit = { key ->
                                selectedLightItemKeys = if (key in selectedLightItemKeys) {
                                    selectedLightItemKeys - key
                                } else {
                                    selectedLightItemKeys + key
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }

                            if (phase == WorkoutPhase.STRETCH && recommendedStretchItems.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        "根据今日训练推荐",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = accent
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                LightItemTwoColumnGrid(
                                    items = recommendedStretchItems,
                                    selectedKeys = selectedLightItemKeys,
                                    accent = accent,
                                    onToggle = onToggleItem
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 12.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                            }

                            if (phase == WorkoutPhase.WARMUP) {
                                LightItemTwoColumnGrid(
                                    items = warmupItems,
                                    selectedKeys = selectedLightItemKeys,
                                    accent = accent,
                                    onToggle = onToggleItem
                                )
                                if (warmupQuickCardioItems.isNotEmpty()) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 12.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant
                                    )
                                    Text(
                                        "轻有氧热身（建议 5–10 分钟）",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    LightItemTwoColumnGrid(
                                        items = warmupQuickCardioItems,
                                        selectedKeys = selectedLightItemKeys,
                                        accent = accent,
                                        onToggle = onToggleItem
                                    )
                                }
                            } else {
                                val recSet = recommendedStretchItems.map { it.remoteKey }.toSet()
                                val remaining = stretchItems.filter { it.remoteKey !in recSet }
                                LightItemTwoColumnGrid(
                                    items = remaining,
                                    selectedKeys = selectedLightItemKeys,
                                    accent = accent,
                                    onToggle = onToggleItem
                                )
                            }
                        }

                        // Primary 1-tap save button
                        Button(
                            onClick = {
                                val performedAt = DayKeyFormatter.combineDateWithCurrentTime(targetDate)
                                val trimmedNote = lightNote.trim()
                                val categoryKey = if (phase == WorkoutPhase.WARMUP) "cat-warmup" else "cat-stretch"
                                val (eqKey, displayName) = when {
                                    selectedLightEquipments.isEmpty() -> {
                                        if (phase == WorkoutPhase.WARMUP) "eq-warmup-general" to "综合热身打卡"
                                        else "eq-stretch-general" to "全身拉伸打卡"
                                    }
                                    selectedLightEquipments.size == 1 -> {
                                        val only = selectedLightEquipments.first()
                                        only.remoteKey to only.name
                                    }
                                    else -> {
                                        selectedLightEquipments.first().remoteKey to
                                            selectedLightEquipments.joinToString(" · ") { it.name }
                                    }
                                }

                                val newLog = WorkoutSetLogEntity(
                                    dayKey = targetDayKey,
                                    performedAt = performedAt,
                                    equipmentKey = eqKey,
                                    equipmentNameSnapshot = displayName,
                                    categoryKeySnapshot = categoryKey,
                                    phaseRaw = phase.rawValue,
                                    setIndex = phaseLogsToday.size + 1,
                                    weight = max(0.0, lightDuration),
                                    unit = "min",
                                    reps = 1,
                                    note = trimmedNote,
                                    isPR = false,
                                    sessionId = sessionId,
                                    sessionItemId = sessionItemId
                                )

                                scope.launch {
                                    app.database.workoutDao().insertLog(newLog)
                                    val now = System.currentTimeMillis()
                                    selectedLightEquipments.forEach { eq ->
                                        app.database.equipmentDao().markEquipmentUsed(eq.remoteKey, now)
                                    }
                                    val updatedDayLogs = app.database.workoutDao().getLogsForDay(targetDayKey)
                                    app.calendarSyncManager.syncWorkoutDay(targetDate, updatedDayLogs)
                                }

                                selectedLightItemKeys = emptyList()
                                lightNote = ""
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                buttonTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (phaseLogsToday.isNotEmpty()) {
                            NornirCard {
                                Text(
                                    "今日已记${phase.title}（${phaseLogsToday.size} 项）",
                                    style = MaterialTheme.typography.titleSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))
                                phaseLogsToday.forEachIndexed { idx, item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            item.equipmentNameSnapshot,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            item.formattedWeight,
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            fontWeight = FontWeight.SemiBold,
                                            color = accent
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        IconButton(
                                            onClick = { deleteLog(item) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "删除${item.equipmentNameSnapshot}",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    if (idx < phaseLogsToday.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                WorkoutPhase.CARDIO -> {
                    val accent = NornirColors.categoryColor(WorkoutPhase.CARDIO.colorToken)
                    val activeMachine = selectedCardioEquipment ?: cardioEquipments.firstOrNull()
                    val lastCardio = activeMachine?.let { lastHistoricalSet(it, WorkoutPhase.CARDIO) }
                    val todayCardio = todayLogs(WorkoutPhase.CARDIO)
                    val cardioSpec = remember(activeMachine?.remoteKey, activeMachine?.name) {
                        CardioEquipmentSpec.resolve(activeMachine?.remoteKey ?: "", activeMachine?.name ?: "")
                    }
                    val estimatedCardioKcal = remember(
                        activeMachine?.remoteKey,
                        activeMachine?.name,
                        cardioMinutes,
                        inclineText,
                        speedText,
                        resistanceText,
                        distanceText,
                        effectiveBodyWeightKg
                    ) {
                        if (activeMachine == null) 0.0
                        else WorkoutCalorieEstimator.estimateCardioCalories(
                            equipmentKey = activeMachine.remoteKey,
                            equipmentName = activeMachine.name,
                            durationMinutes = cardioMinutes,
                            bodyWeightKg = effectiveBodyWeightKg,
                            inclinePercent = parsePositiveDouble(inclineText),
                            speedKmh = parsePositiveDouble(speedText),
                            resistanceLevel = parsePositiveInt(resistanceText),
                            distanceKm = parsePositiveDouble(distanceText)
                        )
                    }
                    LaunchedEffect(estimatedCardioKcal, isCaloriesManuallyEdited) {
                        if (!isCaloriesManuallyEdited) {
                            caloriesText = if (estimatedCardioKcal > 0.0) estimatedCardioKcal.roundToInt().toString() else ""
                        }
                    }
                    val filledOptionalCount = cardioSpec.fields.count { field ->
                        when (field.kind) {
                            CardioMetricKind.INCLINE -> inclineText.isNotBlank()
                            CardioMetricKind.SPEED -> speedText.isNotBlank()
                            CardioMetricKind.RESISTANCE -> resistanceText.isNotBlank()
                            CardioMetricKind.DISTANCE -> distanceText.isNotBlank()
                            CardioMetricKind.CALORIES -> caloriesText.isNotBlank()
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "有氧项目",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                cardioEquipments.forEach { eq ->
                                    val selected = eq.remoteKey == activeMachine?.remoteKey
                                    Surface(
                                        shape = CircleShape,
                                        color = if (selected) accent else MaterialTheme.colorScheme.surface,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable {
                                                selectCardioMachine(eq)
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                NornirIcons.equipment(eq.symbolName),
                                                contentDescription = null,
                                                tint = if (selected) Color.White else accent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                eq.localizedName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (lastCardio != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "上次记录：${lastCardio.formattedSummary}",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    DayKeyFormatter.shortDateTitle(targetDate),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Required duration card
                        NornirCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "时长（必填）",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.weight(1f))
                                if (activeMachine != null) {
                                    Text(
                                        activeMachine.localizedName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = accent
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                FilledTonalIconButton(
                                    onClick = {
                                        cardioMinutes = max(1.0, cardioMinutes - 5.0)
                                        cardioMinutesText = WorkoutSetLogEntity.cleanNumber(cardioMinutes)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Remove, contentDescription = "减少 5 分钟")
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    OutlinedTextField(
                                        value = cardioMinutesText,
                                        onValueChange = { raw ->
                                            cardioMinutesText = raw
                                            raw.toDoubleOrNull()?.let { cardioMinutes = max(0.0, it) }
                                        },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.headlineMedium.tabular().copy(
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                            fontSize = 32.sp
                                        ),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        text = if (estimatedCardioKcal > 0.0) {
                                            val shown = caloriesText.trim().replace(',', '.').toDoubleOrNull()?.roundToInt() ?: estimatedCardioKcal.roundToInt()
                                            "分钟 · 预计消耗 $shown kcal"
                                        } else {
                                            "分钟"
                                        },
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = if (estimatedCardioKcal > 0.0) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                FilledTonalIconButton(
                                    onClick = {
                                        cardioMinutes += 5.0
                                        cardioMinutesText = WorkoutSetLogEntity.cleanNumber(cardioMinutes)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = "增加 5 分钟")
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(15, 20, 30, 40, 45, 60).forEach { preset ->
                                    val active = cardioMinutes.toInt() == preset
                                    Surface(
                                        shape = CircleShape,
                                        color = if (active) accent else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(CircleShape)
                                            .clickable {
                                                cardioMinutes = preset.toDouble()
                                                cardioMinutesText = preset.toString()
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                    ) {
                                        Text(
                                            preset.toString(),
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center,
                                            color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Collapsible optional cardio metrics card
                        NornirCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showCardioOptionalMetrics = !showCardioOptionalMetrics },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "强度与数据（全部选填）",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = if (filledOptionalCount > 0) "已填 $filledOptionalCount 项" else "不填可直接保存",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = if (filledOptionalCount > 0) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = if (showCardioOptionalMetrics) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (showCardioOptionalMetrics) "收起" else "展开",
                                    tint = accent
                                )
                            }

                            AnimatedVisibility(visible = showCardioOptionalMetrics) {
                                Column(
                                    modifier = Modifier.padding(top = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    cardioSpec.fields.chunked(2).forEach { pair ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            pair.forEach { field ->
                                                val fieldLabel = "${field.localizedFullLabel} (${field.unit})"
                                                val currentVal = when (field.kind) {
                                                    CardioMetricKind.INCLINE -> inclineText
                                                    CardioMetricKind.SPEED -> speedText
                                                    CardioMetricKind.RESISTANCE -> resistanceText
                                                    CardioMetricKind.DISTANCE -> distanceText
                                                    CardioMetricKind.CALORIES -> caloriesText
                                                }
                                                val hint = if (field.kind == CardioMetricKind.CALORIES && estimatedCardioKcal > 0.0) {
                                                    "~${estimatedCardioKcal.roundToInt()}"
                                                } else {
                                                    field.placeholder
                                                }
                                                OptionalMetricField(
                                                    label = fieldLabel,
                                                    placeholder = hint,
                                                    value = currentVal,
                                                    onValueChange = { v ->
                                                        when (field.kind) {
                                                            CardioMetricKind.INCLINE -> inclineText = v
                                                            CardioMetricKind.SPEED -> speedText = v
                                                            CardioMetricKind.RESISTANCE -> resistanceText = v
                                                            CardioMetricKind.DISTANCE -> distanceText = v
                                                            CardioMetricKind.CALORIES -> {
                                                                caloriesText = v
                                                                isCaloriesManuallyEdited = v.isNotBlank()
                                                            }
                                                        }
                                                    },
                                                    decimal = field.isDecimal,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            if (pair.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = cardioNote,
                                        onValueChange = { cardioNote = it },
                                        placeholder = { Text("备注（选填，如：心率 135 区间二爬坡）", style = MaterialTheme.typography.bodySmall) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )

                                    if (filledOptionalCount > 0 || cardioNote.isNotEmpty()) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            TextButton(
                                                onClick = {
                                                    clearCardioOptionals()
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            ) {
                                                Text("清空选填参数", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 1-tap cardio record button
                        Button(
                            enabled = activeMachine != null && cardioMinutes > 0.0,
                            onClick = {
                                val machine = activeMachine ?: return@Button
                                val performedAt = DayKeyFormatter.combineDateWithCurrentTime(targetDate)
                                val newLog = WorkoutSetLogEntity(
                                    dayKey = targetDayKey,
                                    performedAt = performedAt,
                                    equipmentKey = machine.remoteKey,
                                    equipmentNameSnapshot = machine.name,
                                    categoryKeySnapshot = machine.categoryKey,
                                    phaseRaw = WorkoutPhase.CARDIO.rawValue,
                                    setIndex = todayCardio.size + 1,
                                    weight = max(1.0, cardioMinutes),
                                    unit = "min",
                                    reps = 1,
                                    note = cardioNote.trim(),
                                    isPR = false,
                                    inclinePercent = parsePositiveDouble(inclineText),
                                    speedKmh = parsePositiveDouble(speedText),
                                    resistanceLevel = parsePositiveInt(resistanceText),
                                    distanceKm = parsePositiveDouble(distanceText),
                                    caloriesBurned = caloriesText.trim().replace(",", ".").toDoubleOrNull()?.coerceAtLeast(0.0)
                                        ?: estimatedCardioKcal,
                                    sessionId = sessionId,
                                    sessionItemId = sessionItemId
                                )
                                scope.launch {
                                    app.database.workoutDao().insertLog(newLog)
                                    app.database.equipmentDao().markEquipmentUsed(machine.remoteKey, System.currentTimeMillis())
                                    val updatedDayLogs = app.database.workoutDao().getLogsForDay(targetDayKey)
                                    app.calendarSyncManager.syncWorkoutDay(targetDate, updatedDayLogs)
                                }
                                cardioNote = ""
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "记录有氧（${WorkoutSetLogEntity.cleanNumber(max(0.0, cardioMinutes))} 分钟）",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (todayCardio.isNotEmpty()) {
                            NornirCard {
                                Text(
                                    "今日已记有氧（${todayCardio.size} 项）",
                                    style = MaterialTheme.typography.titleSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))
                                todayCardio.forEachIndexed { idx, item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.equipmentNameSnapshot, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                item.formattedSummary,
                                                style = MaterialTheme.typography.labelSmall.tabular(),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { deleteLog(item) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "删除${item.equipmentNameSnapshot}",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    if (idx < todayCardio.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
                }

                WorkoutPhase.STRENGTH -> {
                    val currentEq = selectedEquipment
                    if (currentEq == null) {
                        // Strength Equipment Picker
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            placeholder = { Text("搜索器械（如：高位下拉、史密斯）") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = selectedCategoryKey == null,
                                onClick = { selectedCategoryKey = null },
                                label = { Text("全部部位") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = NornirColors.TrainAccent,
                                    selectedLabelColor = Color.White
                                )
                            )
                            strengthCategories.forEach { cat ->
                                val color = NornirColors.categoryColor(cat.colorToken)
                                FilterChip(
                                    selected = selectedCategoryKey == cat.remoteKey,
                                    onClick = { selectedCategoryKey = cat.remoteKey },
                                    label = { Text(cat.name) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = color,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }

                        val recent = remember(strengthEquipments) {
                            strengthEquipments.filter { it.lastUsedAt != null }
                                .sortedByDescending { it.lastUsedAt ?: 0L }
                                .take(6)
                        }
                        val filtered = remember(equipments, strengthEquipments, selectedCategoryKey, searchText) {
                            val q = searchText.trim().lowercase()
                            val source = if (q.isEmpty()) strengthEquipments else equipments
                            source.filter { eq ->
                                val catOk = selectedCategoryKey == null || eq.categoryKey == selectedCategoryKey
                                val textOk = q.isEmpty() ||
                                    eq.name.lowercase().contains(q) ||
                                    eq.aliases.lowercase().contains(q)
                                catOk && textOk
                            }
                        }
                        val catMap = remember(categories) { categories.associateBy { it.remoteKey } }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (searchText.isBlank() && selectedCategoryKey == null && recent.isNotEmpty()) {
                                item {
                                    Text(
                                        "最近常用",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                items(recent, key = { "recent_${it.id}" }) { eq ->
                                    EquipmentPickerRow(
                                        eq = eq,
                                        category = catMap[eq.categoryKey],
                                        lastLog = lastHistoricalSet(eq, WorkoutPhase.STRENGTH),
                                        onClick = {
                                            selectStrengthMachine(eq)
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    )
                                }
                            }

                            item {
                                Text(
                                    text = if (selectedCategoryKey == null) "力量器械"
                                    else catMap[selectedCategoryKey]?.name ?: "器械",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            items(filtered, key = { it.id }) { eq ->
                                EquipmentPickerRow(
                                    eq = eq,
                                    category = catMap[eq.categoryKey],
                                    lastLog = lastHistoricalSet(eq, WorkoutPhase.STRENGTH),
                                    onClick = {
                                        selectStrengthMachine(eq)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                )
                            }
                        }
                    } else {
                        // Strength Fast Weight & Reps Logger
                        val setsToday = remember(todayAllLogs, currentEq.remoteKey) {
                            todayAllLogs.filter {
                                it.phase == WorkoutPhase.STRENGTH && it.equipmentKey == currentEq.remoteKey
                            }
                        }
                        val last = remember(allLogs, currentEq.remoteKey) {
                            lastHistoricalSet(currentEq, WorkoutPhase.STRENGTH)
                        }
                        val increment = max(0.5, currentEq.defaultIncrement)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (last != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "上次记录：${last.formattedSummary}",
                                        style = MaterialTheme.typography.labelMedium.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        text = "历史进度 >",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = NornirColors.TrainAccent,
                                        modifier = Modifier.clickable { showEquipmentHistory = true }
                                    )
                                }
                            }

                            NornirCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (unit == "min") "时长" else "重量",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.weight(1f))
                                    val units = listOf("kg" to "kg", "lb" to "lb", "片" to "片", "min" to "分钟")
                                    SingleChoiceSegmentedButtonRow {
                                        units.forEachIndexed { idx, (code, label) ->
                                            SegmentedButton(
                                                selected = unit == code,
                                                onClick = { unit = code },
                                                shape = SegmentedButtonDefaults.itemShape(idx, units.size),
                                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                    }
                                }

                                if (unit != "min") {
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("自重（不加负重）", style = MaterialTheme.typography.bodyMedium)
                                        Spacer(Modifier.weight(1f))
                                        Switch(
                                            checked = isBodyweight,
                                            onCheckedChange = { isBodyweight = it },
                                            colors = SwitchDefaults.colors(checkedTrackColor = NornirColors.TrainAccent)
                                        )
                                    }
                                }

                                if (!isBodyweight || unit == "min") {
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        FilledTonalIconButton(
                                            onClick = {
                                                weight = max(0.0, weight - increment)
                                                weightText = WorkoutSetLogEntity.cleanNumber(weight)
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Remove, contentDescription = "减少重量")
                                        }

                                        Column(
                                            modifier = Modifier.weight(1f),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            OutlinedTextField(
                                                value = weightText,
                                                onValueChange = { raw ->
                                                    weightText = raw
                                                    raw.toDoubleOrNull()?.let { weight = max(0.0, it) }
                                                },
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.headlineMedium.tabular().copy(
                                                    fontWeight = FontWeight.Bold,
                                                    textAlign = TextAlign.Center,
                                                    fontSize = 32.sp
                                                ),
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            Text(
                                                text = if (unit == "min") "分钟" else unit,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        FilledTonalIconButton(
                                            onClick = {
                                                weight += increment
                                                weightText = WorkoutSetLogEntity.cleanNumber(weight)
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = "增加重量")
                                        }
                                    }

                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        listOf(increment, increment * 2).forEachIndexed { i, delta ->
                                            if (i > 0) Spacer(Modifier.width(10.dp))
                                            OutlinedButton(
                                                onClick = {
                                                    weight += delta
                                                    weightText = WorkoutSetLogEntity.cleanNumber(weight)
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                },
                                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    "+${WorkoutSetLogEntity.cleanNumber(delta)}",
                                                    color = NornirColors.TrainAccent,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (unit != "min") {
                                NornirCard {
                                    Text(
                                        text = "本次数量（次数）",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        FilledTonalIconButton(
                                            onClick = {
                                                reps = max(1, reps - 1)
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Remove, contentDescription = "减少次数")
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = reps.toString(),
                                                style = MaterialTheme.typography.displaySmall.tabular(),
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = "次",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        FilledTonalIconButton(
                                            onClick = {
                                                reps += 1
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Add, contentDescription = "增加次数")
                                        }
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(6, 8, 10, 12, 15, 20).forEach { preset ->
                                            val active = reps == preset
                                            Surface(
                                                shape = CircleShape,
                                                color = if (active) NornirColors.TrainAccent
                                                else MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        reps = preset
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                            ) {
                                                Text(
                                                    text = preset.toString(),
                                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                                    fontWeight = FontWeight.SemiBold,
                                                    textAlign = TextAlign.Center,
                                                    color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(vertical = 8.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    val effectiveWeight = if (isBodyweight && unit != "min") 0.0 else max(0.0, weight)
                                    val prevBest = allLogs
                                        .filter {
                                            it.equipmentKey == currentEq.remoteKey &&
                                                it.phase == WorkoutPhase.STRENGTH &&
                                                it.unit == unit
                                        }
                                        .maxOfOrNull { it.weight } ?: 0.0
                                    val isNewPR = unit != "min" && effectiveWeight > 0.0 && prevBest > 0.0 && effectiveWeight > prevBest

                                    val performedAt = DayKeyFormatter.combineDateWithCurrentTime(targetDate)
                                    val newLog = WorkoutSetLogEntity(
                                        dayKey = targetDayKey,
                                        performedAt = performedAt,
                                        equipmentKey = currentEq.remoteKey,
                                        equipmentNameSnapshot = currentEq.name,
                                        categoryKeySnapshot = currentEq.categoryKey,
                                        phaseRaw = WorkoutPhase.STRENGTH.rawValue,
                                        setIndex = setsToday.size + 1,
                                        weight = effectiveWeight,
                                        unit = unit,
                                        reps = if (unit == "min") 1 else max(1, reps),
                                        isPR = isNewPR,
                                        sessionId = sessionId,
                                        sessionItemId = sessionItemId
                                    )

                                    scope.launch {
                                        app.database.workoutDao().insertLog(newLog)
                                        app.database.equipmentDao().markEquipmentUsed(currentEq.remoteKey, System.currentTimeMillis())
                                        val updatedDayLogs = app.database.workoutDao().getLogsForDay(targetDayKey)
                                        app.calendarSyncManager.syncWorkoutDay(targetDate, updatedDayLogs)
                                    }
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainAccent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "记录第 ${setsToday.size + 1} 组",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            if (setsToday.isNotEmpty()) {
                                NornirCard {
                                    Text(
                                        text = "今日已记（${setsToday.size} 组）",
                                        style = MaterialTheme.typography.titleSmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    setsToday.forEachIndexed { idx, item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "第 ${idx + 1} 组",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.width(52.dp)
                                            )
                                            Text(
                                                item.formattedSummary,
                                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (item.isPR) {
                                                Spacer(Modifier.width(6.dp))
                                                Icon(
                                                    Icons.Rounded.EmojiEvents,
                                                    contentDescription = "新 PR",
                                                    tint = NornirColors.Amber,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    "新 PR",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = NornirColors.Amber
                                                )
                                            }
                                            Spacer(Modifier.weight(1f))
                                            IconButton(
                                                onClick = { deleteLog(item) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = "删除",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        if (idx < setsToday.lastIndex) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showQuickAddEquipment) {
        AddEquipmentDialog(
            categories = categories,
            defaultCategoryKey = defaultCategoryKeyForCurrentPhase(),
            onDismiss = { showQuickAddEquipment = false }
        )
    }

    if (showEquipmentHistory && selectedEquipment != null) {
        val eq = selectedEquipment!!
        val cat = categories.firstOrNull { it.remoteKey == eq.categoryKey }
        ExerciseHistorySheet(
            equipmentKey = eq.remoteKey,
            equipmentName = eq.name,
            accentColor = NornirColors.categoryColor(cat?.colorToken ?: "mint"),
            allLogs = allLogs,
            onDismiss = { showEquipmentHistory = false }
        )
    }
}

@Composable
private fun LightItemTwoColumnGrid(
    items: List<GymEquipmentEntity>,
    selectedKeys: List<String>,
    accent: Color,
    onToggle: (String) -> Unit
) {
    val rows = items.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { item ->
                    val isSelected = item.remoteKey in selectedKeys
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = if (isSelected) accent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(11.dp))
                            .clickable { onToggle(item.remoteKey) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (isSelected) Icons.Rounded.CheckCircle
                                else NornirIcons.equipment(item.symbolName),
                                contentDescription = null,
                                tint = if (isSelected) Color.White else accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun OptionalMetricField(
    label: String,
    placeholder: String,
    value: String,
    onValueChange: (String) -> Unit,
    decimal: Boolean,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        placeholder = { Text(placeholder, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.tabular().copy(fontWeight = FontWeight.SemiBold),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number
        ),
        modifier = modifier
    )
}

private fun parsePositiveDouble(text: String): Double {
    val cleaned = text.trim().replace(",", ".")
    return cleaned.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0
}

private fun parsePositiveInt(text: String): Int {
    return text.trim().toIntOrNull()?.takeIf { it > 0 } ?: 0
}

@Composable
private fun EquipmentPickerRow(
    eq: GymEquipmentEntity,
    category: EquipmentCategoryEntity?,
    lastLog: WorkoutSetLogEntity?,
    onClick: () -> Unit
) {
    val tint = NornirColors.categoryColor(category?.colorToken ?: "mint")
    NornirCard(
        contentPadding = PaddingValues(12.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(tint.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = NornirIcons.equipment(eq.symbolName),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(eq.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (lastLog != null) {
                    Text(
                        "上次：${lastLog.formattedSummary}",
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (eq.aliases.isNotBlank()) {
                    Text(
                        eq.aliases,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
    }
}
