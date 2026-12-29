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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirEmptyState
import com.nornir.app.ui.theme.NornirFloatingCircleButton
import com.nornir.app.ui.theme.NornirFloatingPill
import com.nornir.app.ui.theme.NornirFloatingSecondaryPill
import com.nornir.app.ui.theme.NornirIcons
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealsScreen(
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    onOpenAssistant: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAISettings: () -> Unit = onOpenSettings,
    onOpenMealsGoal: () -> Unit = onOpenSettings,
    pendingQuickCamera: Boolean = false,
    onConsumeQuickCamera: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val config by app.configStore.configFlow.collectAsState()
    val allMeals by app.database.mealDao().observeAllMeals().collectAsState(initial = emptyList())

    var showCameraDialog by remember { mutableStateOf(false) }
    var showManualSheet by remember { mutableStateOf(false) }
    var activeMealId by remember { mutableStateOf<String?>(null) }

    var pendingPhotoUriForConsent by remember { mutableStateOf<Uri?>(null) }
    var showPrivacyConsentDialog by remember { mutableStateOf(false) }
    var showMissingKeyDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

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
            val savedPath = runCatching {
                AIVisionClient.saveMealPhotoLocally(context, jpegBytes)
            }.getOrNull()

            // Optimistic immediate insert so user never waits on a blocking spinner
            val pendingMeal = MealRecordEntity(
                occurredAt = mealDateMillis,
                dayKey = DayKeyFormatter.dayKey(selectedDate),
                mealTypeRaw = MealType.suggested().rawValue,
                title = "正在识别餐食…",
                statusRaw = MealAnalysisStatus.PENDING.rawValue,
                aiSummary = "正在由 ${snapshot.provider.title} 分析菜品与份量",
                photoPath = savedPath
            )
            app.database.mealDao().upsertMeal(pendingMeal)

            try {
                val result = AIVisionClient.analyzeMealPhoto(
                    imageBytes = jpegBytes,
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
            // Gracefully fall back to Photo Picker when camera permission denied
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
            triggerCameraOrPicker()
        }
    }

    val selectedDayKey = remember(selectedDate) { DayKeyFormatter.dayKey(selectedDate) }
    val dayMeals = remember(allMeals, selectedDayKey) {
        allMeals.filter { it.dayKey == selectedDayKey }.sortedBy { it.occurredAt }
    }

    val totalCalories = remember(dayMeals) { dayMeals.sumOf { it.effectiveCalories } }
    val totalProtein = remember(dayMeals) { dayMeals.sumOf { it.effectiveProtein } }
    val totalCarbs = remember(dayMeals) { dayMeals.sumOf { it.effectiveCarbs } }
    val totalFat = remember(dayMeals) { dayMeals.sumOf { it.effectiveFat } }

    val frequentMeals = remember(allMeals) {
        val seen = mutableSetOf<String>()
        val list = mutableListOf<MealRecordEntity>()
        for (meal in allMeals) {
            if (meal.status != MealAnalysisStatus.COMPLETED && meal.status != MealAnalysisStatus.MANUAL) continue
            val key = meal.title.trim()
            if (key.isNotEmpty() && meal.effectiveCalories > 0.0 && seen.add(key)) {
                list.add(meal)
                if (list.size >= 5) break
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
                mealTypeRaw = MealType.suggested().rawValue,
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
                title = { Text("饮食", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                actions = {
                    IconButton(onClick = onOpenAssistant) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = "打开 AI 助手",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "设置",
                            tint = MaterialTheme.colorScheme.onBackground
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(key = "day_switcher") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { onSelectDate(selectedDate.minusDays(1)) }) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "前一天")
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = DayKeyFormatter.shortDateTitle(selectedDate),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { onSelectDate(selectedDate.plusDays(1)) }) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "后一天")
                        }
                    }
                }

                item(key = "nutrition_card") {
                    DailyNutritionCard(
                        totalCalories = totalCalories,
                        totalProtein = totalProtein,
                        totalCarbs = totalCarbs,
                        totalFat = totalFat,
                        calorieGoal = config.dailyCalorieGoal,
                        proteinGoal = config.dailyProteinGoal,
                        onOpenMealsGoal = onOpenMealsGoal
                    )
                }

                if (frequentMeals.isNotEmpty()) {
                    item(key = "frequent") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "常吃一键复记",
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
                                                text = "${sample.effectiveCalories.toInt()} kcal",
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

                if (dayMeals.isEmpty()) {
                    item(key = "empty") {
                        if (config.aiSnapshot.isConfigured) {
                            NornirEmptyState(
                                icon = Icons.Rounded.CameraAlt,
                                tint = NornirColors.MealsAccent,
                                title = "拍一张照，记录这一餐的热量",
                                subtitle = "点右下角「拍餐算卡」后台自动拆解菜品与蛋白质，也可随时手动输入或扫条形码。",
                                onAction = { triggerCameraOrPicker() }
                            )
                        } else {
                            NornirEmptyState(
                                icon = Icons.Rounded.Restaurant,
                                tint = NornirColors.MealsAccent,
                                title = "记录今天的第一餐",
                                subtitle = "支持手动输入与扫条形码，无需配置 AI Key 即可使用；填入 Key 后还支持拍照自动算卡。",
                                actionTitle = "手动 / 扫码记餐",
                                onAction = { showManualSheet = true }
                            )
                        }
                    }
                } else {
                    items(dayMeals, key = { it.id }) { meal ->
                        MealRowCard(
                            meal = meal,
                            onClick = { activeMealId = meal.id },
                            onDuplicate = { duplicateMeal(meal) },
                            onDelete = {
                                scope.launch {
                                    meal.photoPath?.let { runCatching { File(it).delete() } }
                                    app.database.mealDao().deleteMeal(meal)
                                }
                            }
                        )
                    }
                }
            }

            // Floating bottom-right action bar
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NornirFloatingSecondaryPill(
                    label = "手动/扫码",
                    icon = Icons.Rounded.QrCodeScanner,
                    onClick = { showManualSheet = true }
                )
                NornirFloatingCircleButton(
                    icon = Icons.Rounded.PhotoLibrary,
                    contentDescription = "从相册选择餐食照片",
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )
                NornirFloatingPill(
                    label = "拍餐算卡",
                    icon = Icons.Rounded.CameraAlt,
                    tint = NornirColors.MealsAccent,
                    onClick = { triggerCameraOrPicker() }
                )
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
            onDismiss = { showManualSheet = false }
        )
    }

    val activeMeal = allMeals.firstOrNull { it.id == activeMealId }
    if (activeMeal != null) {
        MealDetailSheet(
            meal = activeMeal,
            onDismiss = { activeMealId = null }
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
                }) {
                    Text("允许并继续")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPrivacyConsentDialog = false
                    pendingPhotoUriForConsent = null
                }) {
                    Text("取消")
                }
            }
        )
    }

    if (showMissingKeyDialog) {
        AlertDialog(
            onDismissRequest = { showMissingKeyDialog = false },
            title = { Text("尚未配置 AI 模型 Key") },
            text = {
                Text("拍照识图与 AI 助手支持你自带 OpenAI、DeepSeek 或豆包 API Key，配好后即可直连识别。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showMissingKeyDialog = false
                    onOpenAISettings()
                }) { Text("去设置填写 Key") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showMissingKeyDialog = false
                    showManualSheet = true
                }) { Text("先手动/扫码记录") }
            }
        )
    }

    if (errorMessage != null) {
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("提示") },
            text = { Text(errorMessage.orEmpty()) },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) { Text("知道了") }
            }
        )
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
    onOpenMealsGoal: () -> Unit
) {
    val goal = max(500.0, calorieGoal.toDouble())
    val targetProgress = min(1.0, totalCalories / goal).toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 300f),
        label = "calRing"
    )
    val remaining = (goal - totalCalories).toInt()
    val ringColor = if (totalCalories > goal) NornirColors.Coral else NornirColors.MealsAccent

    NornirCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(modifier = Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 10.dp.toPx()
                    drawArc(
                        color = NornirColors.MealsAccent.copy(alpha = 0.15f),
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
                        text = totalCalories.toInt().toString(),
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
                        text = if (remaining >= 0) "今日还可摄入 $remaining kcal" else "今日已超出 ${abs(remaining)} kcal",
                        style = MaterialTheme.typography.titleSmall.tabular(),
                        fontWeight = FontWeight.SemiBold,
                        color = if (remaining >= 0) MaterialTheme.colorScheme.onSurface else NornirColors.Coral
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "目标 $calorieGoal kcal · 蛋白目标 ${proteinGoal}g",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    MacroBar("蛋白质", totalProtein, proteinGoal.toDouble(), NornirColors.ProteinColor, Modifier.weight(1f))
                    MacroBar("碳水", totalCarbs, 220.0, NornirColors.CarbsColor, Modifier.weight(1f))
                    MacroBar("脂肪", totalFat, 65.0, NornirColors.FatColor, Modifier.weight(1f))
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
        Text("${value.toInt()}g", style = MaterialTheme.typography.labelMedium.tabular(), fontWeight = FontWeight.Bold)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.16f))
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

@Composable
private fun MealRowCard(
    meal: MealRecordEntity,
    onClick: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    NornirCard(contentPadding = PaddingValues(12.dp), onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val photoFile = remember(meal.photoPath) { meal.photoPath?.let { File(it) }?.takeIf { it.exists() } }
            if (photoFile != null) {
                AsyncImage(
                    model = photoFile,
                    contentDescription = meal.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .background(NornirColors.MealsAccent.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Restaurant,
                        contentDescription = null,
                        tint = NornirColors.MealsAccent,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        NornirIcons.mealType(meal.mealType),
                        contentDescription = null,
                        tint = NornirColors.MealsAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        meal.mealType.title,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = NornirColors.MealsAccent
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        DayKeyFormatter.timeString(meal.occurredAt),
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.weight(1f))
                    when (meal.status) {
                        MealAnalysisStatus.PENDING -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 2.dp,
                                    color = NornirColors.MealsAccent
                                )
                                Text("识别中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        MealAnalysisStatus.FAILED -> {
                            Text("识别失败", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = NornirColors.Coral)
                        }
                        else -> Unit
                    }
                }

                Text(
                    text = meal.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (meal.status == MealAnalysisStatus.COMPLETED || meal.status == MealAnalysisStatus.MANUAL) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "${meal.effectiveCalories.toInt()} kcal",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = NornirColors.MealsAccent
                        )
                        Text(
                            "蛋白 ${meal.effectiveProtein.toInt()}g · 碳水 ${meal.effectiveCarbs.toInt()}g",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (meal.aiSummary.isNotBlank()) {
                    Text(
                        meal.aiSummary,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box {
                IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = "更多操作",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("再记一份") },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onDuplicate()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("删除", color = NornirColors.Coral) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = NornirColors.Coral) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        }
                    )
                }
            }
        }
    }
}
