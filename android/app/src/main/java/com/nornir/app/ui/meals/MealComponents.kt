package com.nornir.app.ui.meals

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.AIConsentPurpose
import com.nornir.app.data.local.MealAnalysisStatus
import com.nornir.app.data.local.MealFoodItem
import com.nornir.app.data.local.MealRecordEntity
import com.nornir.app.data.local.MealType
import com.nornir.app.domain.AIVisionClient
import com.nornir.app.domain.BarcodeFoodLookup
import com.nornir.app.domain.BarcodeLookupOutcome
import com.nornir.app.domain.BarcodeLookupSource
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.system.LocalOcrService
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirIcons
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

// MARK: - Meal Detail & Portion Micro-Adjustment Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MealDetailSheet(
    meal: MealRecordEntity,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    val config by app.configStore.configFlow.collectAsState()
    var title by remember(meal.id) { mutableStateOf(meal.title) }
    var mealType by remember(meal.id) { mutableStateOf(meal.mealType) }
    var portionMultiplier by remember(meal.id, meal.portionMultiplier) { mutableDoubleStateOf(meal.portionMultiplier) }
    var baseCaloriesText by remember(meal.id, meal.baseCalories) { mutableStateOf(formatCleanNutrition(meal.baseCalories)) }
    var baseProteinText by remember(meal.id, meal.baseProtein) { mutableStateOf(formatCleanNutrition(meal.baseProtein)) }
    var baseCarbsText by remember(meal.id, meal.baseCarbs) { mutableStateOf(formatCleanNutrition(meal.baseCarbs)) }
    var baseFatText by remember(meal.id, meal.baseFat) { mutableStateOf(formatCleanNutrition(meal.baseFat)) }
    var showManualNutritionEditor by remember(meal.id) { mutableStateOf(false) }
    var showLabelCalibrationCamera by remember(meal.id) { mutableStateOf(false) }
    var extraHint by remember { mutableStateOf("") }
    var isReanalyzing by remember { mutableStateOf(false) }
    var reanalyzeError by remember { mutableStateOf<String?>(null) }

    val items = remember(meal.itemsJson) { meal.decodedItems() }
    val multipliers = listOf(0.5, 0.75, 1.0, 1.25, 1.5)
    val healthAvailable = remember { app.healthConnectManager.isAvailable() }

    val liveBaseCal = parseNonNegative(baseCaloriesText)
    val liveBaseProt = parseNonNegative(baseProteinText)
    val liveBaseCarbs = parseNonNegative(baseCarbsText)
    val liveBaseFat = parseNonNegative(baseFatText)

    val effectiveCal = liveBaseCal * portionMultiplier
    val effectiveProt = liveBaseProt * portionMultiplier
    val effectiveCarbs = liveBaseCarbs * portionMultiplier
    val effectiveFat = liveBaseFat * portionMultiplier

    fun persistAndDismiss() {
        scope.launch {
            app.database.mealDao().upsertMeal(
                meal.copy(
                    title = title.trim().ifEmpty { meal.title },
                    mealTypeRaw = mealType.rawValue,
                    portionMultiplier = portionMultiplier,
                    baseCalories = liveBaseCal,
                    baseProtein = liveBaseProt,
                    baseCarbs = liveBaseCarbs,
                    baseFat = liveBaseFat
                )
            )
        }
        onDismiss()
    }

    NornirModalSheet(
        onDismissRequest = { persistAndDismiss() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(48.dp))
                Text(
                    "餐食详情",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { persistAndDismiss() }) { Text("完成", fontWeight = FontWeight.SemiBold) }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (meal.status == MealAnalysisStatus.FAILED) {
                    NornirCard {
                        Text(
                            "上次拍照识图未成功",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = NornirColors.Coral
                        )
                        if (meal.aiSummary.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                meal.aiSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val retryFile = meal.photoPath?.let { File(it) }?.takeIf { it.exists() }
                            if (retryFile != null) {
                                Button(
                                    enabled = !isReanalyzing,
                                    onClick = {
                                        scope.launch {
                                            val snapshot = app.configStore.currentConfig().aiSnapshot
                                            if (!snapshot.isConfigured) {
                                                reanalyzeError = "请先在设置中配置 API Key。"
                                                return@launch
                                            }
                                            isReanalyzing = true
                                            reanalyzeError = null
                                            runCatching {
                                                AIVisionClient.analyzeMealPhoto(
                                                    imageBytes = retryFile.readBytes(),
                                                    extraHint = extraHint,
                                                    config = snapshot
                                                )
                                            }.onSuccess { result ->
                                                val updated = meal.copy(
                                                    title = result.title,
                                                    statusRaw = MealAnalysisStatus.COMPLETED.rawValue,
                                                    baseCalories = result.totalCalories,
                                                    baseProtein = result.totalProtein,
                                                    baseCarbs = result.totalCarbs,
                                                    baseFat = result.totalFat,
                                                    portionMultiplier = 1.0,
                                                    itemsJson = MealRecordEntity.encodeItems(result.items),
                                                    aiSummary = result.summary,
                                                    confidenceNote = result.confidenceNote
                                                )
                                                app.database.mealDao().upsertMeal(updated)
                                                title = result.title
                                                portionMultiplier = 1.0
                                                baseCaloriesText = formatCleanNutrition(result.totalCalories)
                                                baseProteinText = formatCleanNutrition(result.totalProtein)
                                                baseCarbsText = formatCleanNutrition(result.totalCarbs)
                                                baseFatText = formatCleanNutrition(result.totalFat)
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }.onFailure { err ->
                                                reanalyzeError = err.message ?: "重新识别失败"
                                            }
                                            isReanalyzing = false
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NornirColors.MealsAccent),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (isReanalyzing) "正在识别…" else "重新识图", fontWeight = FontWeight.SemiBold)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (title.contains("拍照识图失败")) {
                                        title = "${mealType.title}记录"
                                    }
                                    showManualNutritionEditor = true
                                    scope.launch {
                                        app.database.mealDao().upsertMeal(
                                            meal.copy(title = title, statusRaw = MealAnalysisStatus.MANUAL.rawValue)
                                        )
                                    }
                                }
                            ) {
                                Text("改用手动填")
                            }
                        }
                        reanalyzeError?.let { err ->
                            Spacer(Modifier.height(6.dp))
                            Text(err, style = MaterialTheme.typography.labelSmall, color = NornirColors.Coral)
                        }
                    }
                }

                val photoFile = remember(meal.photoPath) { meal.photoPath?.let { File(it) }?.takeIf { it.exists() } }
                if (photoFile != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(22.dp))
                    ) {
                        AsyncImage(
                            model = photoFile,
                            contentDescription = title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.45f),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    NornirIcons.mealType(mealType),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    mealType.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                // Hero summary + portion multiplier
                NornirCard {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("餐食名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(10.dp))

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        MealType.entries.forEachIndexed { idx, type ->
                            SegmentedButton(
                                selected = mealType == type,
                                onClick = { mealType = type },
                                shape = SegmentedButtonDefaults.itemShape(idx, MealType.entries.size),
                                label = { Text(type.title, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = effectiveCal.toInt().toString(),
                            style = MaterialTheme.typography.displaySmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = NornirColors.MealsAccent
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "kcal",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MacroBadge("蛋白", effectiveProt, NornirColors.ProteinColor)
                            MacroBadge("碳水", effectiveCarbs, NornirColors.CarbsColor)
                            MacroBadge("脂肪", effectiveFat, NornirColors.FatColor)
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("份量快速微调", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${formatMultiplier(portionMultiplier)}× 份",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            fontWeight = FontWeight.Bold,
                            color = NornirColors.MealsAccent
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        multipliers.forEach { m ->
                            val active = abs(portionMultiplier - m) < 0.01
                            Surface(
                                shape = CircleShape,
                                color = if (active) NornirColors.MealsAccent else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .clickable {
                                        portionMultiplier = m
                                        scope.launch {
                                            app.database.mealDao().upsertMeal(meal.copy(portionMultiplier = m))
                                        }
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                            ) {
                                Text(
                                    "${formatMultiplier(m)}×",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                        }
                    }

                    if (meal.confidenceNote.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = NornirColors.MealsAccent,
                                    modifier = Modifier.size(14.dp).padding(top = 2.dp)
                                )
                                Text(
                                    "估算依据：${meal.confidenceNote}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (meal.aiSummary.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            meal.aiSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showManualNutritionEditor = !showManualNutritionEditor }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            if (showManualNutritionEditor) Icons.Rounded.ExpandLess else Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = NornirColors.MealsAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            if (showManualNutritionEditor) "收起手动热量编辑" else "手动微调热量与营养素",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = NornirColors.MealsAccent
                        )
                    }

                    if (showManualNutritionEditor) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = baseCaloriesText,
                                onValueChange = { baseCaloriesText = it },
                                label = { Text("基础热量 (kcal)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = baseProteinText,
                                onValueChange = { baseProteinText = it },
                                label = { Text("蛋白质 (g)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = baseCarbsText,
                                onValueChange = { baseCarbsText = it },
                                label = { Text("碳水 (g)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = baseFatText,
                                onValueChange = { baseFatText = it },
                                label = { Text("脂肪 (g)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Dish breakdown
                if (items.isNotEmpty()) {
                    NornirCard {
                        Text(
                            "菜品拆解明细",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        items.forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "约 ${(item.estimatedGrams * portionMultiplier).toInt()}g · 蛋白 ${(item.proteinGrams * portionMultiplier).toInt()}g",
                                        style = MaterialTheme.typography.labelSmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    "${(item.calories * portionMultiplier).toInt()} kcal",
                                    style = MaterialTheme.typography.bodyMedium.tabular(),
                                    fontWeight = FontWeight.SemiBold
                                )
                                IconButton(
                                    onClick = {
                                        val updatedList = items.filterNot { it.id == item.id }
                                        scope.launch {
                                            app.database.mealDao().upsertMeal(meal.withItems(updatedList))
                                        }
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = "删除菜品",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (idx < items.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }

                // AI re-estimate with user hint or nutrition-label calibration
                if (photoFile != null || config.aiSnapshot.isConfigured) {
                    NornirCard {
                        Text(
                            "觉得估得不准？精准校准热量",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (photoFile != null) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = extraHint,
                                    onValueChange = { extraHint = it },
                                    placeholder = { Text("补充克重/吃法，如：单个只有60g") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    enabled = !isReanalyzing,
                                    colors = ButtonDefaults.buttonColors(containerColor = NornirColors.MealsAccent),
                                    onClick = {
                                        scope.launch {
                                            val cfg = app.configStore.currentConfig().aiSnapshot
                                            if (!cfg.isConfigured) {
                                                reanalyzeError = "请先在「设置 → AI 模型」中填写 API Key。"
                                                return@launch
                                            }
                                            isReanalyzing = true
                                            reanalyzeError = null
                                            try {
                                                val result = AIVisionClient.analyzeMealPhoto(
                                                    imageBytes = photoFile.readBytes(),
                                                    extraHint = extraHint,
                                                    config = cfg
                                                )
                                                val updated = meal.withItems(result.items).copy(
                                                    title = result.title,
                                                    baseCalories = result.totalCalories,
                                                    baseProtein = result.totalProtein,
                                                    baseCarbs = result.totalCarbs,
                                                    baseFat = result.totalFat,
                                                    portionMultiplier = 1.0,
                                                    aiSummary = result.summary,
                                                    confidenceNote = result.confidenceNote,
                                                    statusRaw = MealAnalysisStatus.COMPLETED.rawValue
                                                )
                                                app.database.mealDao().upsertMeal(updated)
                                                title = result.title
                                                portionMultiplier = 1.0
                                                baseCaloriesText = formatCleanNutrition(result.totalCalories)
                                                baseProteinText = formatCleanNutrition(result.totalProtein)
                                                baseCarbsText = formatCleanNutrition(result.totalCarbs)
                                                baseFatText = formatCleanNutrition(result.totalFat)
                                                extraHint = ""
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            } catch (e: Exception) {
                                                reanalyzeError = e.message ?: "重算失败"
                                            } finally {
                                                isReanalyzing = false
                                            }
                                        }
                                    }
                                ) {
                                    if (isReanalyzing) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                    } else {
                                        Text("重算")
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            enabled = !isReanalyzing,
                            onClick = { showLabelCalibrationCamera = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.DocumentScanner, contentDescription = null, tint = NornirColors.MealsAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("拍包装「营养成分表」精准校准", color = NornirColors.MealsAccent)
                        }
                        if (reanalyzeError != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(reanalyzeError.orEmpty(), style = MaterialTheme.typography.labelSmall, color = NornirColors.Coral)
                        }
                    }
                }

                if (showLabelCalibrationCamera) {
                    MealCameraDialog(
                        onCaptured = { uri ->
                            showLabelCalibrationCamera = false
                            scope.launch {
                                val cfg = app.configStore.currentConfig().aiSnapshot
                                if (!cfg.isConfigured) {
                                    reanalyzeError = "请先在「设置 → AI 模型」中填写 API Key。"
                                    return@launch
                                }
                                isReanalyzing = true
                                reanalyzeError = null
                                runCatching {
                                    val bytes = AIVisionClient.compressPhotoForVision(context, uri)
                                    val ocr = runCatching { LocalOcrService.recognizeText(context, uri) }.getOrDefault("")
                                    AIVisionClient.analyzeNutritionLabelPhoto(bytes, meal.barcode, ocr, cfg)
                                }.onSuccess { result ->
                                    val resolvedTitle = if (title.isBlank() || title.contains("失败")) result.title else title
                                    val updated = meal.withItems(result.items).copy(
                                        title = resolvedTitle,
                                        baseCalories = result.totalCalories,
                                        baseProtein = result.totalProtein,
                                        baseCarbs = result.totalCarbs,
                                        baseFat = result.totalFat,
                                        portionMultiplier = 1.0,
                                        aiSummary = result.summary,
                                        confidenceNote = result.confidenceNote.ifBlank { "已按包装营养成分表校准" },
                                        statusRaw = MealAnalysisStatus.COMPLETED.rawValue
                                    )
                                    app.database.mealDao().upsertMeal(updated)
                                    title = resolvedTitle
                                    portionMultiplier = 1.0
                                    baseCaloriesText = formatCleanNutrition(result.totalCalories)
                                    baseProteinText = formatCleanNutrition(result.totalProtein)
                                    baseCarbsText = formatCleanNutrition(result.totalCarbs)
                                    baseFatText = formatCleanNutrition(result.totalFat)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }.onFailure { err ->
                                    reanalyzeError = err.message ?: "营养表校准失败"
                                }
                                isReanalyzing = false
                            }
                        },
                        onDismiss = { showLabelCalibrationCamera = false }
                    )
                }

                // Health Connect sync + Delete
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (healthAvailable) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val synced = app.healthConnectManager.syncMeal(
                                        meal.copy(portionMultiplier = portionMultiplier),
                                        requireSettingEnabled = false
                                    )
                                    if (synced) {
                                        app.database.mealDao().upsertMeal(meal.copy(syncedToHealthConnect = true))
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                if (meal.syncedToHealthConnect) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = null,
                                tint = Color(0xFFEC4899),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (meal.syncedToHealthConnect) "已同步健康" else "同步 Health Connect")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                meal.photoPath?.let { runCatching { File(it).delete() } }
                                app.database.mealDao().deleteMeal(meal)
                            }
                            onDismiss()
                        }
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = NornirColors.Coral, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("删除记录", color = NornirColors.Coral)
                    }
                }
            }
        }
    }
}

@Composable
private fun MacroBadge(title: String, grams: Double, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${grams.toInt()}g", style = MaterialTheme.typography.labelMedium.tabular(), fontWeight = FontWeight.Bold, color = color)
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatMultiplier(m: Double): String =
    if (m % 1.0 == 0.0) m.toInt().toString() else String.format(Locale.US, "%.2g", m)

private sealed class ManualBarcodeBannerState {
    data object Idle : ManualBarcodeBannerState()
    data class Loading(val barcode: String) : ManualBarcodeBannerState()
    data class Found(val sourceTitle: String, val detail: String) : ManualBarcodeBannerState()
    data class NotFound(val barcode: String) : ManualBarcodeBannerState()
    data class Error(val message: String) : ManualBarcodeBannerState()
}

private fun parseNonNegative(text: String): Double =
    max(0.0, text.trim().replace(",", ".").toDoubleOrNull() ?: 0.0)

private fun formatCleanNutrition(value: Double): String {
    if (value <= 0.0) return "0"
    val rounded = kotlin.math.round(value)
    return if (abs(rounded - value) < 0.05) {
        rounded.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}

// MARK: - Manual & Barcode Meal Entry Sheet (Zero-Key Usable!)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualMealSheet(
    targetDate: LocalDate,
    initialMealType: MealType? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val config by app.configStore.configFlow.collectAsState()
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    var mealType by remember(initialMealType) { mutableStateOf(initialMealType ?: MealType.suggested()) }
    var title by remember { mutableStateOf("") }
    // NEVER pre-fill fabricated calories/macros — keep empty until user enters or real lookup succeeds
    var caloriesText by remember { mutableStateOf("") }
    var proteinText by remember { mutableStateOf("") }
    var carbsText by remember { mutableStateOf("") }
    var fatText by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf("") }
    var barcodeBanner by remember { mutableStateOf<ManualBarcodeBannerState>(ManualBarcodeBannerState.Idle) }
    var showBarcodeScanner by remember { mutableStateOf(false) }

    // Nutrition label AI capture
    var showLabelCamera by remember { mutableStateOf(false) }
    var isAnalyzingLabel by remember { mutableStateOf(false) }
    var labelError by remember { mutableStateOf<String?>(null) }
    var pendingLabelUriForConsent by remember { mutableStateOf<Uri?>(null) }
    var showLabelConsentDialog by remember { mutableStateOf(false) }
    var pendingCameraAction by remember { mutableStateOf("barcode") }

    // Offline per-100g/100ml nutrition label converter (supports kJ -> kcal)
    var showLabelCalculator by remember { mutableStateOf(false) }
    var per100EnergyText by remember { mutableStateOf("") }
    var energyIsKj by remember { mutableStateOf(true) }
    var per100ProteinText by remember { mutableStateOf("") }
    var per100CarbsText by remember { mutableStateOf("") }
    var per100FatText by remember { mutableStateOf("") }
    var netAmountText by remember { mutableStateOf("100") }

    fun runLabelPhotoAnalysis(uri: Uri) {
        scope.launch {
            val snapshot = app.configStore.currentConfig().aiSnapshot
            if (!snapshot.isConfigured) {
                labelError = "请先在设置中配置 AI API Key。"
                return@launch
            }
            isAnalyzingLabel = true
            labelError = null
            runCatching {
                val bytes = AIVisionClient.compressPhotoForVision(context, uri)
                val ocr = runCatching { LocalOcrService.recognizeText(context, uri) }.getOrDefault("")
                AIVisionClient.analyzeNutritionLabelPhoto(
                    imageBytes = bytes,
                    barcode = barcode,
                    ocrText = ocr,
                    config = snapshot
                )
            }.onSuccess { result ->
                if (title.isBlank() || title.startsWith("包装食品 (")) {
                    title = result.title
                }
                caloriesText = formatCleanNutrition(result.totalCalories)
                proteinText = formatCleanNutrition(result.totalProtein)
                carbsText = formatCleanNutrition(result.totalCarbs)
                fatText = formatCleanNutrition(result.totalFat)
                val note = result.confidenceNote.ifBlank { result.summary }.ifBlank { "请核对上方数值后点击保存" }
                barcodeBanner = ManualBarcodeBannerState.Found("已按营养成分表识别填入", note)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }.onFailure { err ->
                labelError = err.message ?: "营养成分表识别失败，请重试或手动填写。"
            }
            isAnalyzingLabel = false
        }
    }

    fun handleLabelCaptured(uri: Uri) {
        if (!config.aiSnapshot.isConfigured) {
            labelError = "请先在设置中配置 AI API Key。"
            return
        }
        if (!config.hasAcceptedConsent(AIConsentPurpose.MEAL_PHOTO)) {
            pendingLabelUriForConsent = uri
            showLabelConsentDialog = true
            return
        }
        runLabelPhotoAnalysis(uri)
    }

    fun handleScannedBarcode(code: String) {
        val trimmed = code.trim()
        if (trimmed.isEmpty()) return
        barcode = trimmed
        labelError = null
        barcodeBanner = ManualBarcodeBannerState.Loading(trimmed)
        scope.launch {
            val outcome = BarcodeFoodLookup.lookup(trimmed) { b ->
                app.database.mealDao().findLatestByBarcode(b)
            }
            when (outcome) {
                is BarcodeLookupOutcome.Found -> {
                    val p = outcome.product
                    title = p.name
                    caloriesText = formatCleanNutrition(p.calories)
                    proteinText = formatCleanNutrition(p.proteinGrams)
                    carbsText = formatCleanNutrition(p.carbsGrams)
                    fatText = formatCleanNutrition(p.fatGrams)
                    barcodeBanner = ManualBarcodeBannerState.Found(
                        sourceTitle = if (p.source == BarcodeLookupSource.LOCAL_HISTORY) "已从本地条码记录匹配" else "已从公共条码库匹配",
                        detail = p.basisLabel
                    )
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                is BarcodeLookupOutcome.NotFound -> {
                    barcodeBanner = ManualBarcodeBannerState.NotFound(outcome.barcode)
                    showLabelCalculator = true
                }
                is BarcodeLookupOutcome.NetworkError -> {
                    barcodeBanner = ManualBarcodeBannerState.Error(outcome.message)
                    showLabelCalculator = true
                }
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingCameraAction == "label") showLabelCamera = true else showBarcodeScanner = true
        }
    }

    fun requestCameraAndRun(action: String) {
        pendingCameraAction = action
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (action == "label") showLabelCamera = true else showBarcodeScanner = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
        ) {
            // Sticky Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Text(
                    "手动 / 扫码记餐",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    enabled = title.trim().isNotEmpty(),
                    onClick = {
                        val cal = parseNonNegative(caloriesText)
                        val prot = parseNonNegative(proteinText)
                        val carb = parseNonNegative(carbsText)
                        val fat = parseNonNegative(fatText)
                        val foodName = title.trim()
                        val item = MealFoodItem(
                            name = foodName,
                            estimatedGrams = 100,
                            calories = cal,
                            proteinGrams = prot,
                            carbsGrams = carb,
                            fatGrams = fat
                        )
                        val record = MealRecordEntity(
                            occurredAt = DayKeyFormatter.combineDateWithCurrentTime(targetDate),
                            dayKey = DayKeyFormatter.dayKey(targetDate),
                            mealTypeRaw = mealType.rawValue,
                            title = foodName,
                            statusRaw = MealAnalysisStatus.MANUAL.rawValue,
                            baseCalories = cal,
                            baseProtein = prot,
                            baseCarbs = carb,
                            baseFat = fat,
                            itemsJson = MealRecordEntity.encodeItems(listOf(item)),
                            barcode = barcode
                        )
                        scope.launch {
                            app.database.mealDao().upsertMeal(record)
                            val synced = app.healthConnectManager.syncMeal(record, requireSettingEnabled = true)
                            if (synced) {
                                app.database.mealDao().upsertMeal(record.copy(syncedToHealthConnect = true))
                            }
                        }
                        onDismiss()
                    }
                ) { Text("保存", fontWeight = FontWeight.SemiBold) }
            }

            // Scrollable Body (Isolated from sheet swipe-to-dismiss)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 6.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                NornirCard {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        MealType.entries.forEachIndexed { idx, type ->
                            SegmentedButton(
                                selected = mealType == type,
                                onClick = { mealType = type },
                                shape = SegmentedButtonDefaults.itemShape(idx, MealType.entries.size),
                                icon = {},
                                label = { Text(type.title, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("食物名称（如：名仁柠檬苏打水 / 鸡胸肉沙拉）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { requestCameraAndRun("barcode") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (barcode.isEmpty()) "扫描包装食品条形码" else "重扫条码（当前：$barcode）")
                    }

                    // Honest barcode lookup feedback banner
                    when (val state = barcodeBanner) {
                        is ManualBarcodeBannerState.Idle -> Unit
                        is ManualBarcodeBannerState.Loading -> {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = NornirColors.MealsAccent)
                                Text(
                                    "正在查询条码 ${state.barcode}…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        is ManualBarcodeBannerState.Found -> {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = NornirColors.TrainAccent.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(15.dp))
                                        Text(state.sourceTitle, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                                    }
                                    Text(state.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        is ManualBarcodeBannerState.NotFound -> {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = NornirColors.MealsAccent.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.Info, contentDescription = null, tint = NornirColors.MealsAccent, modifier = Modifier.size(15.dp))
                                        Text("公共条码库暂未收录（${state.barcode}）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = NornirColors.MealsAccent)
                                    }
                                    Text(
                                        "不会自动填入估算值。可拍包装「营养成分表」让 AI 精准换算，或用下方换算器对照标签填入（保存后下次扫同一条码会自动记住）。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        is ManualBarcodeBannerState.Error -> {
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = NornirColors.Amber, modifier = Modifier.size(15.dp))
                                Text(state.message, style = MaterialTheme.typography.labelSmall, color = NornirColors.Amber)
                            }
                        }
                    }

                    if (config.aiSnapshot.isConfigured) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            enabled = !isAnalyzingLabel,
                            onClick = { requestCameraAndRun("label") },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isAnalyzingLabel) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = NornirColors.MealsAccent)
                                Spacer(Modifier.width(8.dp))
                                Text("正在读取营养成分表…")
                            } else {
                                Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp), tint = NornirColors.MealsAccent)
                                Spacer(Modifier.width(8.dp))
                                Text("拍包装「营养成分表」AI 精准换算", color = NornirColors.MealsAccent)
                            }
                        }
                    }

                    if (labelError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(labelError.orEmpty(), style = MaterialTheme.typography.labelSmall, color = NornirColors.Coral)
                    }
                }

                NornirCard {
                    Text(
                        "热量与营养素（按实际摄入总量）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = caloriesText,
                            onValueChange = { caloriesText = it },
                            label = { Text("热量 (kcal)") },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = proteinText,
                            onValueChange = { proteinText = it },
                            label = { Text("蛋白质 (g)") },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = carbsText,
                            onValueChange = { carbsText = it },
                            label = { Text("碳水 (g)") },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = fatText,
                            onValueChange = { fatText = it },
                            label = { Text("脂肪 (g)") },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (barcode.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "保存后将记住条码 $barcode 对应的真实营养数据，下次扫码自动填充。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Offline per-100g / per-100mL nutrition label calculator (supports Chinese kJ -> kcal)
                NornirCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showLabelCalculator = !showLabelCalculator }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("营养成分表换算器", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("每 100g / 100mL 换算总量 · 支持千焦 kJ → kcal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(
                            if (showLabelCalculator) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (showLabelCalculator) {
                        Spacer(Modifier.height(10.dp))
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = energyIsKj,
                                onClick = { energyIsKj = true },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                                icon = {},
                                label = { Text("千焦 (kJ)") }
                            )
                            SegmentedButton(
                                selected = !energyIsKj,
                                onClick = { energyIsKj = false },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                                icon = {},
                                label = { Text("千卡 (kcal)") }
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = per100EnergyText,
                                onValueChange = { per100EnergyText = it },
                                label = { Text(if (energyIsKj) "每100 能量(kJ)" else "每100 热量(kcal)") },
                                placeholder = { Text("0") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = netAmountText,
                                onValueChange = { netAmountText = it },
                                label = { Text("净含量 (g/mL)") },
                                placeholder = { Text("100") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = per100ProteinText,
                                onValueChange = { per100ProteinText = it },
                                label = { Text("蛋白/100") },
                                placeholder = { Text("0") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = per100CarbsText,
                                onValueChange = { per100CarbsText = it },
                                label = { Text("碳水/100") },
                                placeholder = { Text("0") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = per100FatText,
                                onValueChange = { per100FatText = it },
                                label = { Text("脂肪/100") },
                                placeholder = { Text("0") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val totals = BarcodeFoodLookup.computeFromNutritionLabel(
                                    energyPer100 = parseNonNegative(per100EnergyText),
                                    energyIsKj = energyIsKj,
                                    proteinPer100 = parseNonNegative(per100ProteinText),
                                    carbsPer100 = parseNonNegative(per100CarbsText),
                                    fatPer100 = parseNonNegative(per100FatText),
                                    netAmount = parseNonNegative(netAmountText)
                                )
                                caloriesText = formatCleanNutrition(totals.calories)
                                proteinText = formatCleanNutrition(totals.proteinGrams)
                                carbsText = formatCleanNutrition(totals.carbsGrams)
                                fatText = formatCleanNutrition(totals.fatGrams)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = NornirColors.MealsFilledAccent, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("按净含量换算并填入上方", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }

    if (showBarcodeScanner) {
        BarcodeScannerDialog(
            onScan = { code ->
                showBarcodeScanner = false
                handleScannedBarcode(code)
            },
            onDismiss = { showBarcodeScanner = false }
        )
    }

    if (showLabelCamera) {
        MealCameraDialog(
            onCaptured = { uri ->
                showLabelCamera = false
                handleLabelCaptured(uri)
            },
            onDismiss = { showLabelCamera = false }
        )
    }

    if (showLabelConsentDialog) {
        AlertDialog(
            onDismissRequest = {
                showLabelConsentDialog = false
                pendingLabelUriForConsent = null
            },
            title = { Text("允许使用 ${config.provider.title} 识别营养成分表？") },
            text = {
                Text("Nornir 会将包装营养成分表照片直连发送至你配置的第三方 AI 服务商（${config.provider.title} · ${config.aiSnapshot.displayHost}），不经过开发者服务器。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showLabelConsentDialog = false
                    val uri = pendingLabelUriForConsent
                    pendingLabelUriForConsent = null
                    scope.launch { app.configStore.setConsent(AIConsentPurpose.MEAL_PHOTO, true) }
                    if (uri != null) runLabelPhotoAnalysis(uri)
                }) { Text("允许并继续") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showLabelConsentDialog = false
                    pendingLabelUriForConsent = null
                }) { Text("取消") }
            }
        )
    }
}

// MARK: - Full-Screen CameraX Photo Capture Dialog

@Composable
fun MealCameraDialog(
    onCaptured: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx)
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    providerFuture.addListener({
                        val provider = providerFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                imageCapture
                            )
                        }
                    }, mainExecutor)
                    previewView
                }
            )

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭相机", tint = Color.White)
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 36.dp)
                    .size(74.dp)
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable {
                        val file = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
                        val output = ImageCapture.OutputFileOptions.Builder(file).build()
                        imageCapture.takePicture(
                            output,
                            mainExecutor,
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                    onCaptured(Uri.fromFile(file))
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    onDismiss()
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.CameraAlt, contentDescription = "拍摄", tint = NornirColors.MealsAccent)
            }
        }
    }
}

// MARK: - Full-Screen CameraX + ML Kit Barcode Scanner Dialog

@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun BarcodeScannerDialog(
    onScan: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    val scanned = remember { AtomicBoolean(false) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { scanner.close() }
            analysisExecutor.shutdown()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx)
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    providerFuture.addListener({
                        val provider = providerFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()

                        analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                            val mediaImage = imageProxy.image
                            if (mediaImage == null || scanned.get()) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                            scanner.process(input)
                                .addOnSuccessListener { barcodes ->
                                    val code = barcodes.firstOrNull()?.rawValue
                                    if (!code.isNullOrBlank() && scanned.compareAndSet(false, true)) {
                                        mainExecutor.execute { onScan(code) }
                                    }
                                }
                                .addOnCompleteListener { imageProxy.close() }
                        }

                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                        }
                    }, mainExecutor)
                    previewView
                }
            )

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.5f), CircleShape)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭扫码", tint = Color.White)
            }

            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 42.dp)
            ) {
                Text(
                    "将食品包装条形码对准取景框",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }
    }
}
