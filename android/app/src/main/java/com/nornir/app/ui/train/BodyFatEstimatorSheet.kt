package com.nornir.app.ui.train

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.AIConsentPurpose
import com.nornir.app.data.local.BodyFatEstimationMethod
import com.nornir.app.data.local.BodyMetricRecordEntity
import com.nornir.app.data.local.BodySex
import com.nornir.app.data.local.WorkoutSetLogEntity
import com.nornir.app.data.prefs.NornirConfig
import com.nornir.app.domain.AIVisionClient
import com.nornir.app.domain.BodyCompositionAdvisor
import com.nornir.app.domain.BodyFatAnalysisResult
import com.nornir.app.domain.BodyFatTier
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.ui.meals.MealCameraDialog
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlin.math.max
import kotlin.math.round

private enum class BodyFatEstimatorMode(val title: String) {
    AI_PHOTO("拍照 AI"),
    VISUAL_CHART("对照图"),
    NAVY_FORMULA("围度法")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyFatEstimatorSheet(
    targetDate: LocalDate,
    latestWeightKg: Double,
    config: NornirConfig,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var mode by remember { mutableStateOf(BodyFatEstimatorMode.AI_PHOTO) }
    var sex by remember { mutableStateOf(config.bodySex) }

    // AI Photo state
    var savedPhotoPath by remember { mutableStateOf<String?>(null) }
    var photoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var aiResult by remember { mutableStateOf<BodyFatAnalysisResult?>(null) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var extraHint by remember { mutableStateOf("") }
    var showCamera by remember { mutableStateOf(false) }
    var pendingPhotoUriForConsent by remember { mutableStateOf<Uri?>(null) }
    var showConsentDialog by remember { mutableStateOf(false) }
    var showMissingKeyDialog by remember { mutableStateOf(false) }

    // Shared fine-tune state
    val tiers = remember(sex) { BodyCompositionAdvisor.tiers(sex) }
    var selectedTierIdx by remember { mutableIntStateOf(3) }
    var adjustedPercent by remember(sex) { mutableDoubleStateOf(tiers[selectedTierIdx.coerceIn(tiers.indices)].midpoint) }
    var optionalWeightText by remember {
        mutableStateOf(if (latestWeightKg > 0.0) String.format(Locale.US, "%.1f", latestWeightKg) else "")
    }
    var noteText by remember { mutableStateOf("") }

    // Navy formula inputs
    var heightText by remember { mutableStateOf(WorkoutSetLogEntity.cleanNumber(config.bodyHeightCm)) }
    var neckText by remember { mutableStateOf("38") }
    var waistText by remember { mutableStateOf("82") }
    var hipText by remember { mutableStateOf("94") }

    fun syncTier(idx: Int) {
        val clamped = idx.coerceIn(tiers.indices)
        selectedTierIdx = clamped
        adjustedPercent = tiers[clamped].midpoint
    }

    fun runAIAnalysis(bytes: ByteArray) {
        isAnalyzing = true
        aiError = null
        scope.launch {
            try {
                val weightVal = optionalWeightText.replace(',', '.').toDoubleOrNull() ?: latestWeightKg
                val res = AIVisionClient.analyzeBodyFatPhoto(
                    imageBytes = bytes,
                    sex = sex,
                    heightCm = config.bodyHeightCm,
                    weightKg = weightVal,
                    extraHint = extraHint,
                    config = config.aiSnapshot
                )
                aiResult = res
                selectedTierIdx = res.tierIndex
                adjustedPercent = res.estimatedPercent
            } catch (e: Exception) {
                aiError = e.message ?: "估算失败，请重试。"
            } finally {
                isAnalyzing = false
            }
        }
    }

    fun handlePhotoUri(uri: Uri) {
        scope.launch {
            val bytes = runCatching { AIVisionClient.compressPhotoFromUri(context, uri) }.getOrNull()
            if (bytes == null) {
                aiError = "图片读取失败，请重试。"
                return@launch
            }
            photoBytes = bytes
            savedPhotoPath = runCatching { AIVisionClient.saveBodyPhotoLocally(context, bytes) }.getOrNull()
            aiError = null

            if (!config.aiSnapshot.isConfigured) {
                showMissingKeyDialog = true
                return@launch
            }
            if (!config.hasAcceptedConsent(AIConsentPurpose.BODY_FAT_PHOTO)) {
                pendingPhotoUriForConsent = uri
                showConsentDialog = true
                return@launch
            }
            runAIAnalysis(bytes)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) handlePhotoUri(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showCamera = true
        else photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun launchCamera() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) showCamera = true
        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    fun saveRecord(
        method: BodyFatEstimationMethod,
        percent: Double,
        tier: BodyFatTier,
        observations: String,
        waist: Double = 0.0,
        neck: Double = 0.0,
        hip: Double = 0.0
    ) {
        val parsedW = optionalWeightText.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val ts = DayKeyFormatter.combineDateWithCurrentTime(targetDate)
        val record = BodyMetricRecordEntity(
            recordedAt = ts,
            dayKey = DayKeyFormatter.dayKey(targetDate),
            weightKg = parsedW,
            bodyFatPercent = percent,
            bodyFatRangeLabel = if (method == BodyFatEstimationMethod.AI_PHOTO && aiResult != null) aiResult!!.rangeLabel else tier.rangeLabel,
            bodyFatTierTitle = if (method == BodyFatEstimationMethod.AI_PHOTO && aiResult != null) aiResult!!.tierTitle else tier.title,
            estimationMethodRaw = method.rawValue,
            visualObservations = observations,
            note = noteText.trim(),
            heightCm = config.bodyHeightCm,
            waistCm = waist,
            neckCm = neck,
            hipCm = hip,
            photoPath = if (method == BodyFatEstimationMethod.AI_PHOTO) savedPhotoPath else null
        )
        scope.launch {
            app.database.bodyMetricDao().upsertRecord(record)
            onDismiss()
        }
    }

    val scrollBlocker = rememberSheetBodyScrollBlocker()

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.94f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("关闭") }
                Text(
                    "体脂率估算",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.width(56.dp))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    BodyFatEstimatorMode.entries.forEachIndexed { idx, item ->
                        SegmentedButton(
                            selected = mode == item,
                            onClick = { mode = item },
                            shape = SegmentedButtonDefaults.itemShape(idx, BodyFatEstimatorMode.entries.size),
                            icon = {}
                        ) {
                            Text(item.title, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("参考标准", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.width(136.dp)) {
                        BodySex.entries.forEachIndexed { idx, s ->
                            SegmentedButton(
                                selected = sex == s,
                                onClick = {
                                    sex = s
                                    scope.launch { app.configStore.setBodySex(s) }
                                },
                                shape = SegmentedButtonDefaults.itemShape(idx, BodySex.entries.size),
                                icon = {}
                            ) {
                                Text(s.title, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("仅供健身参考", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (mode) {
                    BodyFatEstimatorMode.AI_PHOTO -> {
                        NornirCard(contentPadding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(18.dp))
                                    Text("隐私优先 · 可不露脸拍摄腰腹", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                }
                                Text(
                                    "自然站立、光线均匀、放松腹部拍摄最准。照片仅存本机，直连你配置的模型，不经中间服务器。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                val previewFile = savedPhotoPath?.let { File(it) }?.takeIf { it.exists() }
                                if (previewFile != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(210.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                    ) {
                                        AsyncImage(
                                            model = previewFile,
                                            contentDescription = "待估算照片",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxWidth().height(210.dp)
                                        )
                                        if (!isAnalyzing) {
                                            IconButton(
                                                onClick = {
                                                    savedPhotoPath?.let { runCatching { File(it).delete() } }
                                                    savedPhotoPath = null
                                                    photoBytes = null
                                                    aiResult = null
                                                    aiError = null
                                                },
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(8.dp)
                                                    .size(30.dp)
                                                    .background(Color.Black.copy(alpha = 0.52f), CircleShape)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    contentDescription = "清除照片",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        if (isAnalyzing) {
                                            Box(
                                                modifier = Modifier
                                                    .matchParentSize()
                                                    .background(Color.Black.copy(alpha = 0.45f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    CircularProgressIndicator(color = Color.White)
                                                    Text("正在由 ${config.provider.title} 分析体态…", color = Color.White, style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = { launchCamera() },
                                        enabled = !isAnalyzing,
                                        modifier = Modifier.weight(1f),
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = NornirColors.Sky)
                                    ) {
                                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (previewFile == null) "拍照估体脂" else "重新拍摄")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                        enabled = !isAnalyzing,
                                        modifier = Modifier.weight(1f),
                                        shape = CircleShape
                                    ) {
                                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("相册选图")
                                    }
                                }

                                OutlinedTextField(
                                    value = extraHint,
                                    onValueChange = { extraHint = it },
                                    label = { Text("补充说明（选填，如：早起空腹 / 刚练完充血）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (photoBytes != null && !isAnalyzing) {
                                    OutlinedButton(
                                        onClick = { photoBytes?.let { runAIAnalysis(it) } },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = CircleShape
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (aiResult == null) "开始 AI 估脂" else "按补充说明重算")
                                    }
                                }
                            }
                        }

                        if (aiError != null) {
                            NornirCard(contentPadding = PaddingValues(14.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("估算未成功", style = MaterialTheme.typography.titleSmall, color = NornirColors.Amber, fontWeight = FontWeight.SemiBold)
                                    Text(aiError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = { mode = BodyFatEstimatorMode.VISUAL_CHART }) {
                                        Text("切换到「九宫格对照图」手动估算")
                                    }
                                }
                            }
                        }

                        val res = aiResult
                        if (res != null) {
                            val matched = tiers[res.tierIndex.coerceIn(tiers.indices)]
                            val accent = NornirColors.categoryColor(matched.colorToken)
                            NornirCard {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("AI 视觉估算区间", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(
                                                    String.format(Locale.US, "%.1f%%", adjustedPercent),
                                                    style = MaterialTheme.typography.headlineLarge.tabular(),
                                                    fontWeight = FontWeight.Bold,
                                                    color = accent
                                                )
                                                Surface(color = accent.copy(alpha = 0.14f), shape = CircleShape) {
                                                    Text(
                                                        res.rangeLabel,
                                                        style = MaterialTheme.typography.labelMedium.tabular(),
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = accent,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            Text(res.tierTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                        BodyFatTorsoCanvas(
                                            tier = matched,
                                            sex = sex,
                                            accentColor = accent,
                                            isSelected = true,
                                            modifier = Modifier.size(width = 64.dp, height = 80.dp)
                                        )
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    Text(res.visualObservations, style = MaterialTheme.typography.bodyMedium)
                                    if (res.advice.isNotBlank()) {
                                        Text("建议：${res.advice}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(res.confidenceNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                                    FineTuneAndSaveBlock(
                                        targetDate = targetDate,
                                        adjustedPercent = adjustedPercent,
                                        sex = sex,
                                        optionalWeightText = optionalWeightText,
                                        noteText = noteText,
                                        onAdjust = { delta ->
                                            adjustedPercent = round((adjustedPercent + delta).coerceIn(5.0, 50.0) * 10.0) / 10.0
                                            selectedTierIdx = BodyCompositionAdvisor.matchedTier(adjustedPercent, sex).index
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        },
                                        onWeightChange = { optionalWeightText = it },
                                        onNoteChange = { noteText = it },
                                        onSave = {
                                            val matchedNow = BodyCompositionAdvisor.matchedTier(adjustedPercent, sex)
                                            saveRecord(BodyFatEstimationMethod.AI_PHOTO, adjustedPercent, matchedNow, res.visualObservations)
                                        }
                                    )
                                }
                            }
                        }

                        // Compact 9-tier visual chart reference
                        NornirCard(contentPadding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${sex.title}肚子体脂率 9 档对照表", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.weight(1f))
                                    TextButton(onClick = { mode = BodyFatEstimatorMode.VISUAL_CHART }) { Text("展开自选") }
                                }
                                NineTierReferenceGrid(
                                    tiers = tiers,
                                    sex = sex,
                                    selectedIdx = selectedTierIdx,
                                    onSelect = { idx ->
                                        syncTier(idx)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                )
                            }
                        }
                    }

                    BodyFatEstimatorMode.VISUAL_CHART -> {
                        val activeTier = tiers[selectedTierIdx.coerceIn(tiers.indices)]
                        val accent = NornirColors.categoryColor(activeTier.colorToken)
                        NornirCard(contentPadding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("${sex.title}肚子体脂率对照表", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "对照腰腹部线条与脂肪堆积点选最接近的一档（完全离线可用，无需 API Key）。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                NineTierReferenceGrid(
                                    tiers = tiers,
                                    sex = sex,
                                    selectedIdx = selectedTierIdx,
                                    onSelect = { idx ->
                                        syncTier(idx)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                )
                            }
                        }

                        NornirCard {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${activeTier.rangeLabel} · ${activeTier.title}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = accent
                                        )
                                        Text(activeTier.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(
                                        String.format(Locale.US, "%.1f%%", adjustedPercent),
                                        style = MaterialTheme.typography.headlineSmall.tabular(),
                                        fontWeight = FontWeight.Bold,
                                        color = accent
                                    )
                                }
                                Text(activeTier.visualTraits, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                FineTuneAndSaveBlock(
                                    targetDate = targetDate,
                                    adjustedPercent = adjustedPercent,
                                    sex = sex,
                                    optionalWeightText = optionalWeightText,
                                    noteText = noteText,
                                    onAdjust = { delta ->
                                        adjustedPercent = round((adjustedPercent + delta).coerceIn(5.0, 50.0) * 10.0) / 10.0
                                        selectedTierIdx = BodyCompositionAdvisor.matchedTier(adjustedPercent, sex).index
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    },
                                    onWeightChange = { optionalWeightText = it },
                                    onNoteChange = { noteText = it },
                                    onSave = {
                                        val matchedNow = BodyCompositionAdvisor.matchedTier(adjustedPercent, sex)
                                        saveRecord(BodyFatEstimationMethod.VISUAL_MATCH, adjustedPercent, matchedNow, matchedNow.visualTraits)
                                    }
                                )
                            }
                        }
                    }

                    BodyFatEstimatorMode.NAVY_FORMULA -> {
                        val h = heightText.replace(',', '.').toDoubleOrNull() ?: 0.0
                        val n = neckText.replace(',', '.').toDoubleOrNull() ?: 0.0
                        val w = waistText.replace(',', '.').toDoubleOrNull() ?: 0.0
                        val hip = hipText.replace(',', '.').toDoubleOrNull() ?: 0.0
                        val computed = BodyCompositionAdvisor.navyBodyFatPercent(sex, h, n, w, hip)
                        val matched = computed?.let { BodyCompositionAdvisor.matchedTier(it, sex) }

                        NornirCard {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("美国海军围度估脂法（纯本地计算）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text("软尺贴皮肤自然测量（不吸腹、不勒紧），可与拍照估脂交叉验证。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = heightText,
                                        onValueChange = { heightText = it },
                                        label = { Text("身高 (cm)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = neckText,
                                        onValueChange = { neckText = it },
                                        label = { Text("颈围 (cm)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = waistText,
                                        onValueChange = { waistText = it },
                                        label = { Text("腰围 (cm)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (sex == BodySex.FEMALE) {
                                        OutlinedTextField(
                                            value = hipText,
                                            onValueChange = { hipText = it },
                                            label = { Text("臀围 (cm)") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        if (computed != null && matched != null) {
                            val accent = NornirColors.categoryColor(matched.colorToken)
                            NornirCard {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("海军公式估算结果", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(
                                                    String.format(Locale.US, "%.1f%%", computed),
                                                    style = MaterialTheme.typography.headlineLarge.tabular(),
                                                    fontWeight = FontWeight.Bold,
                                                    color = accent
                                                )
                                                Text(matched.title, style = MaterialTheme.typography.titleSmall, color = accent, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        BodyFatTorsoCanvas(
                                            tier = matched,
                                            sex = sex,
                                            accentColor = accent,
                                            isSelected = true,
                                            modifier = Modifier.size(width = 58.dp, height = 72.dp)
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            if (h in 100.0..240.0) {
                                                scope.launch { app.configStore.setBodyHeightCm(h) }
                                            }
                                            saveRecord(
                                                method = BodyFatEstimationMethod.NAVY_FORMULA,
                                                percent = computed,
                                                tier = matched,
                                                observations = "海军公式计算：身高 ${h.toInt()}cm · 颈围 ${n.toInt()}cm · 腰围 ${w.toInt()}cm",
                                                waist = w,
                                                neck = n,
                                                hip = if (sex == BodySex.FEMALE) hip else 0.0
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = accent)
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("保存体脂记录（${String.format(Locale.US, "%.1f%%", computed)}）")
                                    }
                                }
                            }
                        } else {
                            NornirCard {
                                Text(
                                    "请输入有效的身高、颈围与腰围（腰围需大于颈围 5 cm 以上）即可实时计算。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showCamera) {
        MealCameraDialog(
            onCaptured = { uri ->
                showCamera = false
                handlePhotoUri(uri)
            },
            onDismiss = { showCamera = false }
        )
    }

    if (showConsentDialog) {
        AlertDialog(
            onDismissRequest = {
                showConsentDialog = false
                pendingPhotoUriForConsent = null
            },
            title = { Text("允许使用 ${config.provider.title} 估算体脂？") },
            text = {
                Text("Nornir 会将这张照片直接发送至你配置的第三方视觉 AI（${config.provider.title} · ${config.aiSnapshot.displayHost}）用于估算体脂区间，不会经过任何中间服务器。建议仅拍摄腰腹不露脸。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showConsentDialog = false
                    scope.launch {
                        app.configStore.setConsent(AIConsentPurpose.BODY_FAT_PHOTO, true)
                        photoBytes?.let { runAIAnalysis(it) }
                    }
                }) { Text("允许并继续") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showConsentDialog = false
                    pendingPhotoUriForConsent = null
                    mode = BodyFatEstimatorMode.VISUAL_CHART
                }) { Text("改用离线对照图") }
            }
        )
    }

    if (showMissingKeyDialog) {
        AlertDialog(
            onDismissRequest = { showMissingKeyDialog = false },
            title = { Text("尚未配置 AI 模型 Key") },
            text = {
                Text("拍照 AI 估脂复用你在设置中自带的豆包/DeepSeek 视觉 Key；无 Key 也可直接用「对照图」或「围度法」免费离线估算。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showMissingKeyDialog = false
                    onDismiss()
                    onOpenSettings()
                }) { Text("去设置填写") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showMissingKeyDialog = false
                    mode = BodyFatEstimatorMode.VISUAL_CHART
                }) { Text("用九宫格对照图") }
            }
        )
    }
}

@Composable
private fun FineTuneAndSaveBlock(
    targetDate: LocalDate,
    adjustedPercent: Double,
    sex: BodySex,
    optionalWeightText: String,
    noteText: String,
    onAdjust: (Double) -> Unit,
    onWeightChange: (String) -> Unit,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit
) {
    val tier = BodyCompositionAdvisor.matchedTier(adjustedPercent, sex)
    val accent = NornirColors.categoryColor(tier.colorToken)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("微调体脂估值", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onAdjust(-0.5) }) {
                Icon(Icons.Rounded.Remove, contentDescription = "减 0.5%")
            }
            Text(
                String.format(Locale.US, "%.1f%%", adjustedPercent),
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = { onAdjust(0.5) }) {
                Icon(Icons.Rounded.Add, contentDescription = "加 0.5%", tint = accent)
            }
        }

        OutlinedTextField(
            value = optionalWeightText,
            onValueChange = onWeightChange,
            label = { Text("同步记录体重（选填 kg）") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = noteText,
            onValueChange = onNoteChange,
            label = { Text("备注（选填，如：晨起空腹正面照）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = onSave,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = accent)
        ) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            val saveLabel = if (targetDate == LocalDate.now()) {
                "保存到今日身体记录"
            } else {
                "保存到 ${DayKeyFormatter.shortDateTitle(targetDate)} 身体记录"
            }
            Text(saveLabel, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun NineTierReferenceGrid(
    tiers: List<BodyFatTier>,
    sex: BodySex,
    selectedIdx: Int,
    onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiers.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { tier ->
                    val isSelected = tier.index == selectedIdx
                    val accent = NornirColors.categoryColor(tier.colorToken)
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(tier.index) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        border = if (isSelected) BorderStroke(1.5.dp, accent) else null
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            BodyFatTorsoCanvas(
                                tier = tier,
                                sex = sex,
                                accentColor = accent,
                                isSelected = isSelected,
                                modifier = Modifier.fillMaxWidth().height(58.dp)
                            )
                            Text(
                                text = tier.rangeLabel,
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = tier.title,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BodyFatTorsoCanvas(
    tier: BodyFatTier,
    sex: BodySex,
    accentColor: Color,
    isSelected: Boolean,
    modifier: Modifier = Modifier
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val fullness = tier.waistFullness
        val absDef = tier.absDefinition

        val shoulderHalf = w * (if (sex == BodySex.MALE) 0.34f else 0.28f)
        val chestHalf = w * (if (sex == BodySex.MALE) 0.28f else 0.25f) + fullness * w * 0.05f
        val waistHalf = w * (if (sex == BodySex.MALE) 0.20f else 0.17f) + fullness * w * 0.20f
        val hipHalf = w * (if (sex == BodySex.MALE) 0.23f else 0.27f) + fullness * w * 0.13f

        val topY = h * 0.08f
        val chestY = h * 0.28f
        val waistY = h * 0.56f
        val shortsTopY = h * 0.71f
        val bottomY = h * 0.94f

        val torso = Path().apply {
            moveTo(cx - shoulderHalf * 0.38f, topY)
            lineTo(cx + shoulderHalf * 0.38f, topY)
            quadraticTo(cx + shoulderHalf * 0.85f, topY + h * 0.03f, cx + shoulderHalf, h * 0.19f)
            cubicTo(cx + chestHalf, chestY, cx + waistHalf * (1f + fullness * 0.12f), h * 0.44f, cx + waistHalf, waistY)
            quadraticTo(cx + max(waistHalf, hipHalf) * 1.04f, h * 0.65f, cx + hipHalf, shortsTopY)
            lineTo(cx - hipHalf, shortsTopY)
            quadraticTo(cx - max(waistHalf, hipHalf) * 1.04f, h * 0.65f, cx - waistHalf, waistY)
            cubicTo(cx - waistHalf * (1f + fullness * 0.12f), h * 0.44f, cx - chestHalf, chestY, cx - shoulderHalf, h * 0.19f)
            quadraticTo(cx - shoulderHalf * 0.85f, topY + h * 0.03f, cx - shoulderHalf * 0.38f, topY)
            close()
        }

        val skinFill = if (isSelected) accentColor.copy(alpha = 0.26f) else mutedColor.copy(alpha = 0.16f)
        val contourStroke = if (isSelected) accentColor.copy(alpha = 0.85f) else mutedColor.copy(alpha = 0.45f)

        drawPath(torso, color = skinFill)
        drawPath(torso, color = contourStroke, style = Stroke(width = 2.5f))

        val shorts = Path().apply {
            moveTo(cx - hipHalf, shortsTopY)
            lineTo(cx + hipHalf, shortsTopY)
            lineTo(cx + hipHalf * 0.96f, bottomY)
            lineTo(cx + w * 0.03f, bottomY)
            lineTo(cx, h * 0.84f)
            lineTo(cx - w * 0.03f, bottomY)
            lineTo(cx - hipHalf * 0.96f, bottomY)
            close()
        }
        drawPath(shorts, color = accentColor.copy(alpha = if (isSelected) 0.85f else 0.48f))

        if (absDef > 0.2f) {
            val lineColor = contourStroke.copy(alpha = absDef * 0.85f)
            drawLine(lineColor, Offset(cx, h * 0.34f), Offset(cx, h * 0.62f), strokeWidth = 2f)
            val absHalf = waistHalf * 0.46f
            for (row in 0..2) {
                val y = h * (0.38f + row * 0.085f)
                drawLine(lineColor.copy(alpha = lineColor.alpha * 0.7f), Offset(cx - absHalf, y), Offset(cx + absHalf, y), strokeWidth = 1.8f)
            }
        } else if (fullness > 0.58f) {
            val arcW = waistHalf * (0.55f + fullness * 0.2f)
            val bellyArc = Path().apply {
                moveTo(cx - arcW, h * 0.56f)
                quadraticTo(cx, h * (0.62f + fullness * 0.07f), cx + arcW, h * 0.56f)
            }
            drawPath(bellyArc, color = contourStroke.copy(alpha = fullness * 0.65f), style = Stroke(width = 2f))
        }

        drawCircle(
            color = contourStroke.copy(alpha = 0.6f),
            radius = 2.6f,
            center = Offset(cx, h * (0.55f + fullness * 0.03f))
        )
    }
}
