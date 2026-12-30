package com.nornir.app.ui.meals

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.style.TextAlign
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.NornirTopBarCircleButton
import java.time.YearMonth
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.res.painterResource
import com.nornir.app.domain.ActiveMealNudge
import com.nornir.app.domain.LearnedMealSchedule
import com.nornir.app.domain.MealTimeSample
import com.nornir.app.domain.MealtimeSlot
import com.nornir.app.domain.NonoMascotPose
import com.nornir.app.widget.NornirAppWidgetProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.AIConsentPurpose
import com.nornir.app.data.local.MealAnalysisStatus
import com.nornir.app.data.local.MealRecordEntity
import com.nornir.app.data.local.MealType
import com.nornir.app.domain.AIVisionClient
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.L10n
import com.nornir.app.domain.WorkoutCalorieEstimator
import com.nornir.app.domain.tr
import com.nornir.app.domain.trPick
import com.nornir.app.system.LocalOcrService
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirIcons
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.io.File
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealsScreen(
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    onOpenAssistant: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAISettings: () -> Unit = onOpenSettings,
    onOpenMealsGoal: () -> Unit = onOpenSettings,
    onOpenTrain: () -> Unit = {},
    pendingQuickCamera: Boolean = false,
    onConsumeQuickCamera: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val config by app.configStore.configFlow.collectAsState()
    val allMeals by app.database.mealDao().observeAllMeals().collectAsState(initial = emptyList())
    val allWorkoutLogs by app.database.workoutDao().observeAllLogs().collectAsState(initial = emptyList())
    val allWorkoutSessions by app.database.workoutDao().observeAllSessions().collectAsState(initial = emptyList())
    val bodyRecords by app.database.bodyMetricDao().observeAllRecords().collectAsState(initial = emptyList())

    var showCameraDialog by remember { mutableStateOf(false) }
    var showManualSheet by remember { mutableStateOf(false) }
    var manualInitialMealType by remember { mutableStateOf<MealType?>(null) }
    var activeMealId by remember { mutableStateOf<String?>(null) }
    var showDateJumpDialog by remember { mutableStateOf(false) }

    var pendingPhotoUriForConsent by remember { mutableStateOf<Uri?>(null) }
    var showPrivacyConsentDialog by remember { mutableStateOf(false) }
    var showMissingKeyDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun openManualFor(type: MealType?) {
        manualInitialMealType = type
        showManualSheet = true
    }

    fun startAsyncMealAnalysis(uri: Uri) {
        val snapshot = config.aiSnapshot
        val mealDateMillis = DayKeyFormatter.combineDateWithCurrentTime(selectedDate)
        scope.launch {
            val jpegBytes = runCatching {
                AIVisionClient.compressPhotoFromUri(context, uri)
            }.getOrElse {
                errorMessage = "图片处理失败，请重新拍摄。"
                return@launch
            }
            val visionUploadBytes = runCatching {
                AIVisionClient.compressPhotoForVision(context, uri)
            }.getOrElse { jpegBytes }
            val savedPath = runCatching {
                AIVisionClient.saveMealPhotoLocally(context, jpegBytes)
            }.getOrNull()

            val pendingMeal = MealRecordEntity(
                occurredAt = mealDateMillis,
                dayKey = DayKeyFormatter.dayKey(selectedDate),
                mealTypeRaw = MealType.suggested().rawValue,
                title = "正在识别餐食…",
                statusRaw = MealAnalysisStatus.PENDING.rawValue,
                aiSummary = "正在由 ${snapshot.provider.title} 结合本地识字精准估算热量",
                photoPath = savedPath
            )
            app.database.mealDao().upsertMeal(pendingMeal)

            try {
                val ocrText = runCatching { LocalOcrService.recognizeText(context, uri) }.getOrDefault("")
                val result = AIVisionClient.analyzeMealPhoto(
                    imageBytes = visionUploadBytes,
                    ocrText = ocrText,
                    config = snapshot
                )
                val existing = app.database.mealDao().getById(pendingMeal.id) ?: return@launch
                val completed = existing.withItems(result.items).copy(
                    title = result.title,
                    baseCalories = result.totalCalories,
                    baseProtein = result.totalProtein,
                    baseCarbs = result.totalCarbs,
                    baseFat = result.totalFat,
                    aiSummary = result.summary,
                    confidenceNote = result.confidenceNote,
                    statusRaw = MealAnalysisStatus.COMPLETED.rawValue
                )
                app.database.mealDao().upsertMeal(completed)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                val synced = app.healthConnectManager.syncMeal(completed, requireSettingEnabled = true)
                if (synced) {
                    app.database.mealDao().upsertMeal(completed.copy(syncedToHealthConnect = true))
                }
            } catch (e: Exception) {
                val existing = app.database.mealDao().getById(pendingMeal.id) ?: return@launch
                app.database.mealDao().upsertMeal(
                    existing.copy(
                        title = "拍照识图失败（点此重试或手动填）",
                        aiSummary = e.message ?: "识别失败，请重试",
                        statusRaw = MealAnalysisStatus.FAILED.rawValue
                    )
                )
            }
        }
    }

    fun handleCapturedUri(uri: Uri) {
        if (!config.aiSnapshot.isConfigured) {
            showMissingKeyDialog = true
            return
        }
        if (!config.hasAcceptedConsent(AIConsentPurpose.MEAL_PHOTO)) {
            pendingPhotoUriForConsent = uri
            showPrivacyConsentDialog = true
            return
        }
        startAsyncMealAnalysis(uri)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) handleCapturedUri(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCameraDialog = true
        } else {
            photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    fun triggerCameraOrPicker() {
        val hasCamera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        if (!hasCamera) {
            photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showCameraDialog = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(pendingQuickCamera) {
        if (pendingQuickCamera) {
            onConsumeQuickCamera()
            if (config.aiSnapshot.isConfigured) triggerCameraOrPicker() else openManualFor(null)
        }
    }

    val today = remember { LocalDate.now() }
    val todayDayKey = remember(today) { DayKeyFormatter.dayKey(today) }
    val selectedDayKey = remember(selectedDate) { DayKeyFormatter.dayKey(selectedDate) }

    LaunchedEffect(allMeals.size) {
        NornirAppWidgetProvider.refreshAll(context)
    }

    val activeMealNudgeNow = remember(allMeals, selectedDate, today, todayDayKey) {
        if (selectedDate != today) null
        else {
            val valid = allMeals.filter { it.status != MealAnalysisStatus.FAILED }
            val schedule = LearnedMealSchedule.learn(valid.map { MealTimeSample(it.mealTypeRaw, it.occurredAt) })
            val loggedToday = valid.filter { it.dayKey == todayDayKey }.map { it.mealTypeRaw }.toSet()
            schedule.activeMealNudge(System.currentTimeMillis(), loggedToday)
        }
    }
    val displayedWeekDates = remember(selectedDate) { DayKeyFormatter.weekDates(selectedDate) }
    val loggedDayKeys = remember(allMeals) { allMeals.map { it.dayKey }.toSet() }
    val weekHasAnyLogs = remember(displayedWeekDates, loggedDayKeys) {
        displayedWeekDates.any { DayKeyFormatter.dayKey(it) in loggedDayKeys }
    }

    val dayMeals = remember(allMeals, selectedDayKey) {
        allMeals.filter { it.dayKey == selectedDayKey }.sortedBy { it.occurredAt }
    }
    val mealsByType = remember(dayMeals) { dayMeals.groupBy { it.mealType } }
    val effectiveDayMeals = remember(dayMeals) {
        dayMeals.filter { it.status == MealAnalysisStatus.COMPLETED || it.status == MealAnalysisStatus.MANUAL }
    }

    val totalCalories = remember(effectiveDayMeals) { effectiveDayMeals.sumOf { it.effectiveCalories } }
    val totalProtein = remember(effectiveDayMeals) { effectiveDayMeals.sumOf { it.effectiveProtein } }
    val totalCarbs = remember(effectiveDayMeals) { effectiveDayMeals.sumOf { it.effectiveCarbs } }
    val totalFat = remember(effectiveDayMeals) { effectiveDayMeals.sumOf { it.effectiveFat } }

    val effectiveBodyWeightKg = remember(bodyRecords, config.bodySex) {
        WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg = bodyRecords.firstOrNull { it.hasWeight }?.weightKg,
            sex = config.bodySex
        )
    }
    val dayWorkoutBurn = remember(allWorkoutLogs, allWorkoutSessions, selectedDayKey, effectiveBodyWeightKg) {
        val dayLogs = allWorkoutLogs.filter { it.dayKey == selectedDayKey }
        val daySessions = allWorkoutSessions.filter { it.dayKey == selectedDayKey }
        WorkoutCalorieEstimator.dailyBurnSummary(dayLogs, daySessions, effectiveBodyWeightKg)
    }

    val frequentMeals = remember(allMeals) {
        val seen = mutableSetOf<String>()
        val list = mutableListOf<MealRecordEntity>()
        for (meal in allMeals) {
            if (meal.status != MealAnalysisStatus.COMPLETED && meal.status != MealAnalysisStatus.MANUAL) continue
            val key = meal.title.trim()
            if (key.isNotEmpty() && meal.effectiveCalories > 0.0 && seen.add(key)) {
                list.add(meal)
                if (list.size >= 6) break
            }
        }
        list
    }

    fun duplicateMeal(sample: MealRecordEntity) {
        val mealDateMillis = DayKeyFormatter.combineDateWithCurrentTime(selectedDate)
        scope.launch {
            val copy = sample.copy(
                id = java.util.UUID.randomUUID().toString(),
                occurredAt = mealDateMillis,
                dayKey = selectedDayKey,
                mealTypeRaw = sample.mealTypeRaw,
                statusRaw = MealAnalysisStatus.MANUAL.rawValue,
                confidenceNote = "复用历史餐食",
                syncedToHealthConnect = false
            )
            app.database.mealDao().upsertMeal(copy)
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(tr("饮食"), fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    Box(modifier = Modifier.padding(start = 12.dp)) {
                        NornirTopBarCircleButton(
                            icon = Icons.Rounded.CalendarMonth,
                            contentDescription = tr("选择日期"),
                            onClick = { showDateJumpDialog = true }
                        )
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
                            contentDescription = tr("打开 AI 助手"),
                            onClick = onOpenAssistant
                        )
                        NornirTopBarCircleButton(
                            icon = Icons.Rounded.Settings,
                            contentDescription = tr("设置"),
                            onClick = onOpenSettings
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Card A: Weekly Meal Calendar (Unified with Train's Weekly Plan Strip)
            item(key = "weekly_calendar") {
                MealWeeklyCalendarCard(
                    selectedDate = selectedDate,
                    today = today,
                    todayDayKey = todayDayKey,
                    displayedWeekDates = displayedWeekDates,
                    loggedDayKeys = loggedDayKeys,
                    weekHasAnyLogs = weekHasAnyLogs,
                    activeMealNudge = activeMealNudgeNow,
                    onTapMealNudge = { slot ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val mapped = when (slot) {
                            MealtimeSlot.BREAKFAST -> MealType.BREAKFAST
                            MealtimeSlot.LUNCH -> MealType.LUNCH
                            MealtimeSlot.DINNER -> MealType.DINNER
                        }
                        openManualFor(mapped)
                    },
                    onSelectDate = { d ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectDate(d)
                    },
                    onJumpToday = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectDate(today)
                    },
                    onShiftWeek = { delta ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectDate(selectedDate.plusDays(delta * 7L))
                    }
                )
            }

            // Card B: Daily Nutrition + Grounded Actions (Zero floating dock over TabBar!)
            item(key = "nutrition_card") {
                DailyNutritionCard(
                    totalCalories = totalCalories,
                    totalProtein = totalProtein,
                    totalCarbs = totalCarbs,
                    totalFat = totalFat,
                    calorieGoal = config.dailyCalorieGoal,
                    proteinGoal = config.dailyProteinGoal,
                    workoutBurnKcal = dayWorkoutBurn.totalBurnedKcal,
                    includeWorkoutCaloriesInBudget = config.includeWorkoutCaloriesInBudget,
                    isAIConfigured = config.aiSnapshot.isConfigured,
                    onOpenMealsGoal = onOpenMealsGoal,
                    onOpenTrain = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenTrain()
                    },
                    onCameraCapture = { triggerCameraOrPicker() },
                    onPhotoLibrary = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onManualAdd = { openManualFor(null) }
                )
            }

            // Card C: Structured 4 Meal Slots (Always Present, Zero Hollow Empty Box!)
            item(key = "meal_slots") {
                NornirCard(contentPadding = PaddingValues(0.dp)) {
                    MealType.entries.forEachIndexed { idx, type ->
                        val slotMeals = mealsByType[type].orEmpty()
                        MealSlotBlock(
                            mealType = type,
                            meals = slotMeals,
                            onAddForSlot = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                openManualFor(type)
                            },
                            onOpenMeal = { activeMealId = it.id },
                            onDuplicateMeal = { duplicateMeal(it) },
                            onDeleteMeal = { meal ->
                                scope.launch {
                                    meal.photoPath?.let { runCatching { File(it).delete() } }
                                    app.database.mealDao().deleteMeal(meal)
                                }
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        )
                        if (idx < MealType.entries.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 52.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                    }
                }
            }

            // Section D: Frequent Meals Quick Repeat
            if (frequentMeals.isNotEmpty()) {
                item(key = "frequent") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = tr("常吃复记"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            frequentMeals.forEach { sample ->
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { duplicateMeal(sample) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.AddCircle,
                                            contentDescription = null,
                                            tint = NornirColors.MealsAccent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = sample.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${sample.effectiveCalories.roundToInt()} kcal",
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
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

    if (showCameraDialog) {
        MealCameraDialog(
            onCaptured = { uri ->
                showCameraDialog = false
                handleCapturedUri(uri)
            },
            onDismiss = { showCameraDialog = false }
        )
    }

    if (showManualSheet) {
        ManualMealSheet(
            targetDate = selectedDate,
            initialMealType = manualInitialMealType,
            onDismiss = {
                showManualSheet = false
                manualInitialMealType = null
            }
        )
    }

    val activeMeal = allMeals.firstOrNull { it.id == activeMealId }
    if (activeMeal != null) {
        MealDetailSheet(
            meal = activeMeal,
            onDismiss = { activeMealId = null }
        )
    }

    if (showDateJumpDialog) {
        MealDatePickerSheet(
            selectedDate = selectedDate,
            loggedDayKeys = loggedDayKeys,
            onSelectDate = { d ->
                onSelectDate(d)
                showDateJumpDialog = false
            },
            onDismiss = { showDateJumpDialog = false }
        )
    }

    if (showPrivacyConsentDialog) {
        AlertDialog(
            onDismissRequest = {
                showPrivacyConsentDialog = false
                pendingPhotoUriForConsent = null
            },
            title = { Text("允许使用 ${config.provider.title} 识别餐食照片？") },
            text = {
                Text(
                    "Nornir 会将你拍摄的餐食照片直接发送至你配置的第三方 AI 服务商（${config.provider.title} · ${config.aiSnapshot.displayHost}）用于估算热量和营养成分，不会经过任何中间服务器。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showPrivacyConsentDialog = false
                    val uri = pendingPhotoUriForConsent
                    pendingPhotoUriForConsent = null
                    scope.launch {
                        app.configStore.setConsent(AIConsentPurpose.MEAL_PHOTO, true)
                    }
                    if (uri != null) startAsyncMealAnalysis(uri)
                }) { Text("允许并继续") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPrivacyConsentDialog = false
                    pendingPhotoUriForConsent = null
                }) { Text("取消") }
            }
        )
    }

    if (showMissingKeyDialog) {
        AlertDialog(
            onDismissRequest = { showMissingKeyDialog = false },
            title = { Text("尚未配置 AI 模型 Key") },
            text = { Text("拍照识图与 AI 助手支持自带 OpenAI、DeepSeek 或豆包 API Key；不填 Key 也可随时手动或扫码记餐。") },
            confirmButton = {
                TextButton(onClick = {
                    showMissingKeyDialog = false
                    onOpenAISettings()
                }) { Text("去设置填写 Key") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showMissingKeyDialog = false
                    openManualFor(null)
                }) { Text("手动 / 扫码记录") }
            }
        )
    }

    if (errorMessage != null) {
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("提示") },
            text = { Text(errorMessage.orEmpty()) },
            confirmButton = { TextButton(onClick = { errorMessage = null }) { Text("知道了") } }
        )
    }
}

@Composable
private fun MealWeeklyCalendarCard(
    selectedDate: LocalDate,
    today: LocalDate,
    todayDayKey: String,
    displayedWeekDates: List<LocalDate>,
    loggedDayKeys: Set<String>,
    weekHasAnyLogs: Boolean,
    activeMealNudge: ActiveMealNudge?,
    onTapMealNudge: (MealtimeSlot) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onJumpToday: () -> Unit,
    onShiftWeek: (Int) -> Unit
) {
    val selectedKey = DayKeyFormatter.dayKey(selectedDate)
    var dragAccum by remember { mutableFloatStateOf(0f) }

    NornirCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("饮食日历"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        DayKeyFormatter.weekRangeFullLabel(selectedDate),
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (selectedDate != today) {
                    Surface(
                        color = NornirColors.MealsAccent.copy(alpha = 0.14f),
                        shape = CircleShape,
                        modifier = Modifier.clip(CircleShape).clickable(onClick = onJumpToday)
                    ) {
                        Text(
                            tr("回到今天"),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = NornirColors.MealsAccent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                } else if (activeMealNudge != null) {
                    Surface(
                        color = NornirColors.MealsAccent.copy(alpha = 0.14f),
                        shape = CircleShape,
                        modifier = Modifier.clip(CircleShape).clickable { onTapMealNudge(activeMealNudge.slot) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Image(
                                painter = painterResource(NonoMascotPose.HUNGRY.drawableRes),
                                contentDescription = null,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                "记${activeMealNudge.slot.title}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = NornirColors.MealsAccent
                            )
                        }
                    }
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
                    val hasLogs = dk in loggedDayKeys

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectDate(date) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                        isSelected -> Modifier.background(NornirColors.MealsFilledAccent)
                                        isToday -> Modifier.border(1.5.dp, NornirColors.MealsAccent, CircleShape)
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
                                    isToday -> NornirColors.MealsAccent
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        if (weekHasAnyLogs) {
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .background(
                                        if (hasLogs) NornirColors.MealsAccent else Color.Transparent,
                                        CircleShape
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyNutritionCard(
    totalCalories: Double,
    totalProtein: Double,
    totalCarbs: Double,
    totalFat: Double,
    calorieGoal: Int,
    proteinGoal: Int,
    workoutBurnKcal: Double,
    includeWorkoutCaloriesInBudget: Boolean,
    isAIConfigured: Boolean,
    onOpenMealsGoal: () -> Unit,
    onOpenTrain: () -> Unit,
    onCameraCapture: () -> Unit,
    onPhotoLibrary: () -> Unit,
    onManualAdd: () -> Unit
) {
    val baseGoal = max(500.0, calorieGoal.toDouble())
    val burnRounded = workoutBurnKcal.roundToInt().coerceAtLeast(0)
    val effectiveGoal = baseGoal + if (includeWorkoutCaloriesInBudget) workoutBurnKcal.coerceAtLeast(0.0) else 0.0
    val targetProgress = min(1.0, totalCalories / effectiveGoal).toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 300f),
        label = "calRing"
    )
    val remaining = (effectiveGoal - totalCalories).roundToInt()
    val isOver = totalCalories > effectiveGoal
    val ringColor = if (isOver) NornirColors.Coral else NornirColors.MealsAccent
    val intFmt = remember { NumberFormat.getIntegerInstance(Locale.US) }

    val headline = when {
        isOver -> trPick(
            zhHans = "已超出 ${intFmt.format(abs(remaining))} kcal",
            zhHant = "已超出 ${intFmt.format(abs(remaining))} kcal",
            en = "Over by ${intFmt.format(abs(remaining))} kcal",
            ja = "${intFmt.format(abs(remaining))} kcal 超過"
        )
        remaining == 0 -> tr("已达到热量目标")
        else -> trPick(
            zhHans = "还可摄入 ${intFmt.format(remaining)} kcal",
            zhHant = "還可攝取 ${intFmt.format(remaining)} kcal",
            en = "${intFmt.format(remaining)} kcal left",
            ja = "あと ${intFmt.format(remaining)} kcal"
        )
    }

    val goalSubtitle = if (burnRounded > 0 && includeWorkoutCaloriesInBudget) {
        trPick(
            zhHans = "基础 ${intFmt.format(calorieGoal)} + 运动 ${intFmt.format(burnRounded)} · 蛋白 ${proteinGoal}g",
            zhHant = "基礎 ${intFmt.format(calorieGoal)} + 運動 ${intFmt.format(burnRounded)} · 蛋白 ${proteinGoal}g",
            en = "Base ${intFmt.format(calorieGoal)} + Active ${intFmt.format(burnRounded)} · ${proteinGoal}g P",
            ja = "基準 ${intFmt.format(calorieGoal)} + 運動 ${intFmt.format(burnRounded)} · P ${proteinGoal}g"
        )
    } else {
        trPick(
            zhHans = "目标 ${intFmt.format(calorieGoal)} kcal · 蛋白 ${proteinGoal}g",
            zhHant = "目標 ${intFmt.format(calorieGoal)} kcal · 蛋白 ${proteinGoal}g",
            en = "Goal ${intFmt.format(calorieGoal)} kcal · ${proteinGoal}g protein",
            ja = "目標 ${intFmt.format(calorieGoal)} kcal · P ${proteinGoal}g"
        )
    }

    NornirCard {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Box(modifier = Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeWidth = 10.dp.toPx()
                        drawArc(
                            color = NornirColors.MealsAccent.copy(alpha = 0.14f),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * animatedProgress,
                            useCenter = false,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = totalCalories.roundToInt().toString(),
                            style = MaterialTheme.typography.headlineSmall.tabular(),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "kcal",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenMealsGoal),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = headline,
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = if (isOver) NornirColors.Coral else MaterialTheme.colorScheme.onSurface
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = goalSubtitle,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                Icons.Rounded.ChevronRight,
                                contentDescription = "调整饮食目标",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MacroBar(tr("蛋白质"), totalProtein, proteinGoal.toDouble(), NornirColors.ProteinColor, Modifier.weight(1f))
                        MacroBar(tr("碳水"), totalCarbs, 220.0, NornirColors.CarbsColor, Modifier.weight(1f))
                        MacroBar(tr("脂肪"), totalFat, 65.0, NornirColors.FatColor, Modifier.weight(1f))
                    }
                }
            }

            if (burnRounded > 0) {
                val netKcal = (totalCalories - workoutBurnKcal).roundToInt()
                Surface(
                    color = NornirColors.TrainAccent.copy(alpha = 0.09f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenTrain)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            tint = NornirColors.TrainAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = trPick(
                                zhHans = "运动消耗 ${intFmt.format(burnRounded)} kcal",
                                zhHant = "運動消耗 ${intFmt.format(burnRounded)} kcal",
                                en = "Workout Burn ${intFmt.format(burnRounded)} kcal",
                                ja = "運動消費 ${intFmt.format(burnRounded)} kcal"
                            ),
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = trPick(
                                zhHans = "净摄入 ${intFmt.format(netKcal)} kcal",
                                zhHant = "淨攝取 ${intFmt.format(netKcal)} kcal",
                                en = "Net ${intFmt.format(netKcal)} kcal",
                                ja = "純摂取 ${intFmt.format(netKcal)} kcal"
                            ),
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // Grounded primary CTA inside card
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isAIConfigured) {
                    Button(
                        onClick = onCameraCapture,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = NornirColors.MealsFilledAccent, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("拍餐算卡"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onPhotoLibrary, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("相册识餐"), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(Modifier.width(1.dp).height(16.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        TextButton(onClick = onManualAdd, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("手动 / 扫码"), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Button(
                        onClick = onManualAdd,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = NornirColors.MealsFilledAccent, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("手动 / 扫码记餐"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MacroBar(
    title: String,
    value: Double,
    goal: Double,
    color: Color,
    modifier: Modifier = Modifier
) {
    val ratio = min(1.0, value / max(1.0, goal)).toFloat()
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("${value.roundToInt()}g", style = MaterialTheme.typography.labelMedium.tabular(), fontWeight = FontWeight.Bold)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.14f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MealSlotBlock(
    mealType: MealType,
    meals: List<MealRecordEntity>,
    onAddForSlot: () -> Unit,
    onOpenMeal: (MealRecordEntity) -> Unit,
    onDuplicateMeal: (MealRecordEntity) -> Unit,
    onDeleteMeal: (MealRecordEntity) -> Unit
) {
    val slotCalories = meals
        .filter { it.status == MealAnalysisStatus.COMPLETED || it.status == MealAnalysisStatus.MANUAL }
        .sumOf { it.effectiveCalories }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                NornirIcons.mealType(mealType),
                contentDescription = null,
                tint = NornirColors.MealsAccent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                mealType.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (slotCalories > 0.0) {
                Text(
                    "${slotCalories.roundToInt()} kcal",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onAddForSlot) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = "添加${mealType.title}",
                    tint = NornirColors.MealsAccent,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (meals.isNotEmpty()) {
            meals.forEachIndexed { idx, meal ->
                if (idx > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 52.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
                val photoFile = remember(meal.photoPath) { meal.photoPath?.let { File(it) }?.takeIf { it.exists() } }
                var rowMenuExpanded by remember(meal.id) { mutableStateOf(false) }
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = { onOpenMeal(meal) },
                                onLongClick = { rowMenuExpanded = true }
                            )
                            .padding(start = if (photoFile != null) 16.dp else 48.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (photoFile != null) {
                            AsyncImage(
                                model = photoFile,
                                contentDescription = meal.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                meal.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            when (meal.status) {
                                MealAnalysisStatus.PENDING -> {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        CircularProgressIndicator(modifier = Modifier.size(11.dp), strokeWidth = 2.dp, color = NornirColors.MealsAccent)
                                        Text("正在识别…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                MealAnalysisStatus.FAILED -> {
                                    Text("识别失败 · 点此重试或手动编辑", style = MaterialTheme.typography.labelSmall, color = NornirColors.Coral)
                                }
                                else -> {
                                    Text(
                                        "蛋白 ${meal.effectiveProtein.roundToInt()}g · 碳水 ${meal.effectiveCarbs.roundToInt()}g · 脂肪 ${meal.effectiveFat.roundToInt()}g",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (meal.status == MealAnalysisStatus.COMPLETED || meal.status == MealAnalysisStatus.MANUAL) {
                            Text(
                                "${meal.effectiveCalories.roundToInt()} kcal",
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = rowMenuExpanded,
                        onDismissRequest = { rowMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("再记一份") },
                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                            onClick = {
                                rowMenuExpanded = false
                                onDuplicateMeal(meal)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = NornirColors.Coral) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = NornirColors.Coral) },
                            onClick = {
                                rowMenuExpanded = false
                                onDeleteMeal(meal)
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MealDatePickerSheet(
    selectedDate: LocalDate,
    loggedDayKeys: Set<String>,
    onSelectDate: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    var displayedMonth by remember(selectedDate) { mutableStateOf(YearMonth.from(selectedDate)) }
    val today = remember { LocalDate.now() }
    val selectedKey = DayKeyFormatter.dayKey(selectedDate)
    val todayKey = DayKeyFormatter.dayKey(today)
    val monthCells = remember(displayedMonth) { DayKeyFormatter.monthDates(displayedMonth) }

    NornirModalSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    DayKeyFormatter.monthTitle(displayedMonth),
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { onSelectDate(today) }) {
                    Text("今天", color = NornirColors.MealsAccent, fontWeight = FontWeight.SemiBold)
                }
                IconButton(onClick = { displayedMonth = displayedMonth.minusMonths(1) }) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "上个月")
                }
                IconButton(onClick = { displayedMonth = displayedMonth.plusMonths(1) }) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "下个月")
                }
            }

            NornirCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("一", "二", "三", "四", "五", "六", "日").forEach { wd ->
                            Text(
                                wd,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    monthCells.chunked(7).forEach { week ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            for (i in 0 until 7) {
                                val cell = week.getOrNull(i)
                                if (cell == null) {
                                    Spacer(Modifier.weight(1f).height(44.dp))
                                } else {
                                    val dk = DayKeyFormatter.dayKey(cell)
                                    val isSel = dk == selectedKey
                                    val isToday = dk == todayKey
                                    val hasLogs = dk in loggedDayKeys
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onSelectDate(cell) },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .then(
                                                    when {
                                                        isSel -> Modifier.background(NornirColors.MealsFilledAccent)
                                                        isToday -> Modifier.border(1.5.dp, NornirColors.MealsAccent, CircleShape)
                                                        else -> Modifier
                                                    }
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                cell.dayOfMonth.toString(),
                                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                                fontWeight = if (isSel || isToday) FontWeight.Bold else FontWeight.Medium,
                                                color = when {
                                                    isSel -> Color.White
                                                    isToday -> NornirColors.MealsAccent
                                                    else -> MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(4.dp)
                                                .background(if (hasLogs) NornirColors.MealsAccent else Color.Transparent, CircleShape)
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
}
