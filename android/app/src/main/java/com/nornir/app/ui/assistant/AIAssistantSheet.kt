package com.nornir.app.ui.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.ui.meals.MealCameraDialog
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nornir.app.NornirApplication
import com.nornir.app.NornirTab
import com.nornir.app.data.local.AIConsentPurpose
import com.nornir.app.data.local.AIProviderPreset
import com.nornir.app.domain.AIVisionClient
import com.nornir.app.domain.AssistantActionCard
import com.nornir.app.domain.AssistantChatMessage
import com.nornir.app.domain.AssistantChatRole
import com.nornir.app.domain.AssistantConversationStore
import com.nornir.app.domain.AssistantModuleAccent
import com.nornir.app.domain.AssistantToolStep
import com.nornir.app.domain.AssistantToolStepStatus
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.system.AndroidSpeechInputController
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.time.LocalDate

private data class StarterPrompt(val icon: ImageVector, val tint: Color, val text: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AIAssistantSheet(
    activeTab: NornirTab,
    selectedDate: LocalDate,
    onJumpToTarget: (NornirTab, LocalDate?) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    val config by app.configStore.configFlow.collectAsState()
    val convState by AssistantConversationStore.state.collectAsState()

    val speechController = remember(context) { AndroidSpeechInputController(context) }
    val speechState by speechController.state.collectAsState()
    DisposableEffect(Unit) {
        onDispose { speechController.release() }
    }

    var draftText by remember { mutableStateOf("") }
    var attachedImageBytes by remember { mutableStateOf<ByteArray?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    var attachMenuExpanded by remember { mutableStateOf(false) }
    var showCameraDialog by remember { mutableStateOf(false) }
    var micPermissionDenied by remember { mutableStateOf(false) }
    var pendingForConsent by remember { mutableStateOf<Pair<String, ByteArray?>?>(null) }
    var showConsentDialog by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val activeAccent = when (activeTab) {
        NornirTab.TRAIN -> NornirColors.TrainAccent
        NornirTab.MEALS -> NornirColors.MealsAccent
        NornirTab.SPEND -> NornirColors.SpendAccent
    }
    val activeFilledAccent = when (activeTab) {
        NornirTab.TRAIN -> NornirColors.TrainFilledAccent
        NornirTab.MEALS -> NornirColors.MealsFilledAccent
        NornirTab.SPEND -> NornirColors.SpendFilledAccent
    }

    fun attachUri(uri: Uri) {
        scope.launch {
            runCatching { AIVisionClient.compressPhotoFromUri(context, uri) }
                .onSuccess { bytes ->
                    attachedImageBytes = bytes
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) attachUri(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showCameraDialog = true
    }

    // Fallback system voice Activity when inline SpeechRecognizer isn't available on certain ROMs
    val fallbackVoiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty().trim()
            if (spoken.isNotEmpty()) {
                draftText = if (draftText.trim().isEmpty()) spoken else "${draftText.trim()} $spoken"
            }
        }
    }

    fun startVoiceCapture() {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (speechController.isAvailable()) {
            speechController.startListening(draftText) { updated ->
                draftText = updated
            }
        } else {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "请口述你想记录的内容")
            }
            runCatching { fallbackVoiceLauncher.launch(intent) }
        }
    }

    val recordAudioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionDenied = false
            startVoiceCapture()
        } else {
            micPermissionDenied = true
        }
    }

    fun toggleVoiceInput() {
        if (speechState.isRecording) {
            val finalText = speechController.stopListening()
            if (finalText.isNotEmpty()) draftText = finalText
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            return
        }
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            startVoiceCapture()
        } else {
            recordAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val starters = remember {
        listOf(
            StarterPrompt(Icons.Rounded.FitnessCenter, NornirColors.TrainAccent, "今天练了60分钟，坐姿推胸50kg 4组10次，跑步机20分钟"),
            StarterPrompt(Icons.Rounded.CalendarMonth, NornirColors.TrainAccent, "帮我安排下周的三分化周计划"),
            StarterPrompt(Icons.Rounded.Restaurant, NornirColors.MealsAccent, "记一笔午饭鸡胸肉沙拉大约520大卡，花了38元"),
            StarterPrompt(Icons.Rounded.BarChart, NornirColors.SpendAccent, "总结我这周的训练、饮食和开销")
        )
    }

    fun dispatchSend(text: String, imageBytes: ByteArray?) {
        draftText = ""
        attachedImageBytes = null
        scope.launch {
            AssistantConversationStore.sendMessage(text, imageBytes, activeTab, selectedDate, app)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    fun attemptSend() {
        if (speechState.isRecording) {
            val spoken = speechController.stopListening()
            if (spoken.isNotEmpty()) draftText = spoken
        }
        val text = draftText.trim()
        val img = attachedImageBytes
        if ((text.isEmpty() && img == null) || convState.isSending) return
        if (!config.hasAcceptedConsent(AIConsentPurpose.ASSISTANT_CHAT)) {
            pendingForConsent = text to img
            showConsentDialog = true
            return
        }
        dispatchSend(text, img)
    }

    NornirModalSheet(
        onDismissRequest = {
            speechController.stopListening()
            onDismiss()
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { speechController.stopListening(); onDismiss() }) { Text("关闭") }
                Text(
                    "AI 助手",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Rounded.MoreHoriz, contentDescription = "助手选项")
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("新对话") },
                            leadingIcon = { Icon(Icons.Rounded.EditNote, contentDescription = null) },
                            onClick = { menuExpanded = false; speechController.stopListening(); AssistantConversationStore.clearConversation() }
                        )
                        if (convState.messages.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("清除对话记录", color = NornirColors.Coral) },
                                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = NornirColors.Coral) },
                                onClick = { menuExpanded = false; showClearConfirm = true }
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("AI 设置") },
                            leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                            onClick = { menuExpanded = false; speechController.stopListening(); onDismiss(); onOpenSettings() }
                        )
                    }
                }
            }

            if (!config.aiSnapshot.isConfigured) {
                // Unconfigured BYOK Gate
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .background(activeAccent.copy(alpha = 0.12f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = activeAccent, modifier = Modifier.size(36.dp))
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("开启 AI 助手", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "填入你自己的 OpenAI 或兼容服务商 API Key，支持语音口述或发照片，一句话记录训练、排周计划、记餐与记账。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(22.dp))
                    Button(
                        onClick = {
                            scope.launch { app.configStore.applyPreset(AIProviderPreset.OPENAI) }
                            onDismiss()
                            onOpenSettings()
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = activeFilledAccent),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text("去设置配置 OpenAI Key", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { onDismiss(); onOpenSettings() }) {
                        Text("选择其他服务商（DeepSeek / 豆包 / 自定义）", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(
                        "无 Key 时，训练、周计划、手动/扫码记餐与离线记账仍可完整使用。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                val listState = rememberLazyListState()
                LaunchedEffect(convState.messages.size, convState.messages.lastOrNull()?.toolSteps?.size) {
                    if (convState.messages.isNotEmpty()) {
                        listState.animateScrollToItem(convState.messages.lastIndex)
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .nestedScroll(scrollBlocker),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (convState.messages.isEmpty()) {
                        item(key = "starter") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Spacer(Modifier.height(8.dp))
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = activeAccent, modifier = Modifier.size(32.dp))
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("今天想记录什么？", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    Text("支持语音口述、文字输入或直接发餐食/账单照片。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                }

                                NornirCard(contentPadding = PaddingValues(0.dp)) {
                                    starters.forEachIndexed { idx, item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { draftText = item.text }
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Icon(item.icon, contentDescription = null, tint = item.tint, modifier = Modifier.size(20.dp))
                                            Text(
                                                item.text,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Icon(Icons.Rounded.NorthWest, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(16.dp))
                                        }
                                        if (idx < starters.lastIndex) {
                                            HorizontalDivider(modifier = Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                        }
                                    }
                                }

                                Text(
                                    "当前日期 · ${DayKeyFormatter.monthDayLabel(selectedDate)} · ${config.provider.title} (${config.modelName})",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(convState.messages, key = { it.id }) { msg ->
                            AssistantMessageBlock(
                                message = msg,
                                activeAccent = activeAccent,
                                onJump = { card ->
                                    val targetDate = card.targetDayKey?.let { DayKeyFormatter.dateFromDayKey(it) }
                                    onJumpToTarget(card.targetTab, targetDate)
                                    onDismiss()
                                },
                                onUndo = { card ->
                                    scope.launch {
                                        AssistantConversationStore.undoAction(card.id, app)
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }
                            )
                        }
                    }
                }

                // Bottom Input Area (Speech Error + Photo Preview + Live Voice Bar + Input Row)
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val effectiveSpeechError = speechState.errorMessage
                            ?: if (micPermissionDenied) "未获得麦克风权限，无法进行语音口述。" else null
                        effectiveSpeechError?.let { err ->
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.MicOff, contentDescription = null, tint = NornirColors.Amber, modifier = Modifier.size(16.dp))
                                    Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                    if (micPermissionDenied) {
                                        TextButton(
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(
                                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                            Uri.fromParts("package", context.packageName, null)
                                                        )
                                                    )
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text("去设置", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = activeAccent)
                                        }
                                    }
                                }
                            }
                        }

                        attachedImageBytes?.let { bytes ->
                            val previewBmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (previewBmp != null) {
                                        Image(
                                            bitmap = previewBmp,
                                            contentDescription = "已附加照片",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("已附加照片", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                        Text("使用模型：${config.aiSnapshot.effectiveVisionModelName}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { attachedImageBytes = null }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "移除图片", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                        if (speechState.isRecording) {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                                        val factors = listOf(0.45f, 0.85f, 1.0f, 0.78f, 0.52f)
                                        factors.forEach { f ->
                                            val h = (5f + speechState.audioLevel * 18f * f).coerceIn(5f, 22f)
                                            Box(
                                                modifier = Modifier
                                                    .width(3.dp)
                                                    .height(h.dp)
                                                    .clip(CircleShape)
                                                    .background(NornirColors.Coral)
                                            )
                                        }
                                    }
                                    Text("正在听你说话（中文）…", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    TextButton(
                                        onClick = { draftText = speechController.cancelListening() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) { Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    Surface(
                                        color = activeFilledAccent,
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(enabled = draftText.trim().isNotEmpty() || attachedImageBytes != null) { attemptSend() }
                                    ) {
                                        Text(
                                            "说完发送",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box {
                                    IconButton(
                                        enabled = !convState.isSending,
                                        onClick = { attachMenuExpanded = true },
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.AddPhotoAlternate,
                                            contentDescription = "添加照片",
                                            tint = if (attachedImageBytes == null) MaterialTheme.colorScheme.onSurfaceVariant else activeAccent
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = attachMenuExpanded,
                                        onDismissRequest = { attachMenuExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("拍摄照片") },
                                            leadingIcon = { Icon(Icons.Rounded.CameraAlt, contentDescription = null) },
                                            onClick = {
                                                attachMenuExpanded = false
                                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                                    PackageManager.PERMISSION_GRANTED
                                                if (granted) showCameraDialog = true
                                                else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("从相册选择") },
                                            leadingIcon = { Icon(Icons.Rounded.PhotoLibrary, contentDescription = null) },
                                            onClick = {
                                                attachMenuExpanded = false
                                                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                            }
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 4.dp, vertical = 9.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (draftText.isEmpty()) {
                                        Text(
                                            if (speechState.isRecording) "正在聆听，请直接说话…" else "输入消息或点麦克风口述…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = draftText,
                                        onValueChange = { draftText = it },
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            color = MaterialTheme.colorScheme.onSurface
                                        ),
                                        cursorBrush = SolidColor(activeAccent),
                                        maxLines = 4,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions = KeyboardActions(onSend = { attemptSend() }),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                IconButton(
                                    enabled = !convState.isSending,
                                    onClick = { toggleVoiceInput() },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        if (speechState.isRecording) Icons.Rounded.StopCircle else Icons.Rounded.Mic,
                                        contentDescription = if (speechState.isRecording) "停止语音输入" else "开始语音输入",
                                        tint = if (speechState.isRecording) NornirColors.Coral else activeAccent,
                                        modifier = Modifier.size(if (speechState.isRecording) 26.dp else 22.dp)
                                    )
                                }

                                val canSend = !convState.isSending && (draftText.trim().isNotEmpty() || attachedImageBytes != null)
                                IconButton(
                                    onClick = { attemptSend() },
                                    enabled = canSend,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (canSend) activeFilledAccent else MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    if (convState.isSending) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                    } else {
                                        Icon(
                                            Icons.Rounded.ArrowUpward,
                                            contentDescription = "发送",
                                            tint = if (canSend) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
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
                attachUri(uri)
            },
            onDismiss = { showCameraDialog = false }
        )
    }

    if (showConsentDialog) {
        AlertDialog(
            onDismissRequest = {
                showConsentDialog = false
                pendingForConsent = null
            },
            title = { Text("允许使用 ${config.provider.title} 处理你的数据？") },
            text = {
                Text("为完成你的请求，Nornir 会将你发送的消息、图片及所需的训练、饮食、身体或账单数据直接发送至 ${config.provider.title}（${config.aiSnapshot.displayHost}）。你可以随时在设置中调整访问权限。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showConsentDialog = false
                    val pending = pendingForConsent
                    pendingForConsent = null
                    scope.launch { app.configStore.setConsent(AIConsentPurpose.ASSISTANT_CHAT, true) }
                    if (pending != null) dispatchSend(pending.first, pending.second)
                }) { Text("允许并继续", fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showConsentDialog = false
                    pendingForConsent = null
                }) { Text("取消") }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清除本机 AI 对话记录？") },
            text = { Text("仅清除聊天记录，已保存的训练、饮食、身体和账单数据不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    AssistantConversationStore.clearConversation()
                }) { Text("清除对话记录", color = NornirColors.Coral, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }

    convState.activePendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { AssistantConversationStore.cancelNextDelete() },
            title = { Text(pending.title) },
            text = { Text(pending.detail) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        AssistantConversationStore.confirmNextDelete(app)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }) { Text(pending.destructiveButtonTitle, color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { AssistantConversationStore.cancelNextDelete() }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun AssistantMessageBlock(
    message: AssistantChatMessage,
    activeAccent: Color,
    onJump: (AssistantActionCard) -> Unit,
    onUndo: (AssistantActionCard) -> Unit
) {
    if (message.role == AssistantChatRole.USER) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                message.imageBytes?.let { bytes ->
                    val bmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "用户照片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 168.dp, height = 128.dp).clip(RoundedCornerShape(16.dp))
                        )
                    }
                }
                if (message.text.isNotEmpty()) {
                    val userBubbleColor = when (activeAccent) {
                        NornirColors.TrainAccent -> NornirColors.TrainFilledAccent
                        NornirColors.MealsAccent -> NornirColors.MealsFilledAccent
                        else -> NornirColors.SpendFilledAccent
                    }
                    Surface(
                        color = userBubbleColor,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) {
                        Text(
                            message.text,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            message.toolSteps.forEach { step ->
                AssistantToolStepPill(step, activeAccent)
            }
            if (message.isStreaming && message.text.isEmpty() && message.toolSteps.isEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Text("正在思考…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (message.text.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp)) {
                    SelectionContainer {
                        Text(
                            message.text,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                        )
                    }
                }
            }
            message.actionCards.forEach { card ->
                AssistantActionReceiptCard(card, activeAccent, onJump = { onJump(card) }, onUndo = { onUndo(card) })
            }
        }
    }
}

@Composable
private fun AssistantToolStepPill(step: AssistantToolStep, fallbackAccent: Color) {
    val tint = moduleAccent(step.module, fallbackAccent)
    Surface(color = MaterialTheme.colorScheme.surface, shape = CircleShape) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            when (step.status) {
                AssistantToolStepStatus.RUNNING -> CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = tint)
                AssistantToolStepStatus.AWAITING_CONFIRMATION -> Icon(Icons.Rounded.PanTool, contentDescription = null, tint = NornirColors.Amber, modifier = Modifier.size(14.dp))
                AssistantToolStepStatus.COMPLETED -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                AssistantToolStepStatus.FAILED -> Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = NornirColors.Coral, modifier = Modifier.size(14.dp))
                AssistantToolStepStatus.UNDONE -> Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            }
            Text(step.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}

@Composable
private fun AssistantActionReceiptCard(
    card: AssistantActionCard,
    fallbackAccent: Color,
    onJump: () -> Unit,
    onUndo: () -> Unit
) {
    val tint = moduleAccent(card.module, fallbackAccent)
    NornirCard(
        modifier = Modifier.alpha(if (card.isUndone) 0.65f else 1f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (card.isUndone) Icons.AutoMirrored.Rounded.Undo else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (card.isUndone) MaterialTheme.colorScheme.onSurfaceVariant else tint,
                    modifier = Modifier.size(19.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (card.isUndone) "${card.title}（已撤销）" else card.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (card.isUndone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    )
                    if (card.subtitle.isNotEmpty()) {
                        Text(card.subtitle, style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (card.metrics.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        card.metrics.forEach { m ->
                            Column(modifier = Modifier.weight(1f)) {
                                Text(m.value, style = MaterialTheme.typography.titleSmall.tabular(), fontWeight = FontWeight.Bold)
                                Text(m.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            if (card.detailLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    card.detailLines.forEach { line ->
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(line.left, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(line.right, style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            card.footerNote?.takeIf { it.isNotBlank() }?.let { note ->
                Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onJump, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                    val label = when (card.module) {
                        AssistantModuleAccent.TRAIN -> "查看训练"
                        AssistantModuleAccent.BODY -> "查看身体"
                        AssistantModuleAccent.MEALS -> "查看饮食"
                        AssistantModuleAccent.SPEND -> "查看账单"
                        AssistantModuleAccent.NEUTRAL -> "查看详情"
                    }
                    Text(label, color = tint, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.weight(1f))
                if (card.undoPayload != null && !card.isUndone) {
                    TextButton(onClick = onUndo, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)) {
                        Text("撤销", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun moduleAccent(module: AssistantModuleAccent, fallback: Color): Color = when (module) {
    AssistantModuleAccent.TRAIN, AssistantModuleAccent.BODY -> NornirColors.TrainAccent
    AssistantModuleAccent.MEALS -> NornirColors.MealsAccent
    AssistantModuleAccent.SPEND -> NornirColors.SpendAccent
    AssistantModuleAccent.NEUTRAL -> fallback
}
