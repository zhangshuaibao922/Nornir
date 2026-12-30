package com.nornir.app.ui.spend

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.nornir.app.system.LocalOcrService
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import com.nornir.app.ui.theme.tabular
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.ExpenseCategory
import com.nornir.app.data.local.ExpenseRecordEntity
import com.nornir.app.data.local.PaymentSource
import com.nornir.app.data.prefs.ConfigStore
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.ExpenseParser
import com.nornir.app.domain.ParsedExpense
import com.nornir.app.system.PaymentNotificationListener
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import kotlinx.coroutines.launch

// MARK: - Google Play Compliant Zero-Manual Automation Guide & Live Sandbox

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationGuideSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    val config by app.configStore.configFlow.collectAsState()
    var listenerGranted by remember { mutableStateOf(PaymentNotificationListener.isNotificationAccessEnabled(context)) }
    var notifGranted by remember { mutableStateOf(app.autoExpenseNotifier.hasNotificationPermission()) }
    var showDisclosureDialog by remember { mutableStateOf(false) }

    var sampleText by remember {
        mutableStateOf("【招商银行】您尾号8821的信用卡在瑞幸咖啡消费人民币19.90元。")
    }
    var testFeedback by remember { mutableStateOf<String?>(null) }

    val ocrSandboxPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val useAI = config.aiSnapshot.isConfigured &&
                (config.hasAcceptedConsent(com.nornir.app.data.local.AIConsentPurpose.EXPENSE_TEXT) ||
                    config.hasAcceptedConsent(com.nornir.app.data.local.AIConsentPurpose.MEAL_PHOTO))
            testFeedback = if (useAI) "正在使用 OCR + AI 精准识别截屏…" else "正在离线 OCR 识别截屏…"
            val text = runCatching { LocalOcrService.recognizeText(context, uri) }.getOrDefault("")
            val imageBytes = if (useAI) {
                runCatching { com.nornir.app.domain.AIVisionClient.compressPhotoFromUri(context, uri, maxDimension = 1280, quality = 78) }.getOrNull()
            } else null
            val parsed = ExpenseParser.parsePaymentScreenshot(
                imageBytes = imageBytes,
                ocrText = text,
                aiConfig = config.aiSnapshot,
                allowRemoteAI = useAI
            )
            testFeedback = if (parsed != null) {
                val outcome = ExpenseParser.saveParsedExpense(parsed, app.database.expenseDao(), skipDuplicateCheck = true)
                val sign = if (outcome.record.isIncome) "+" else "-"
                "截屏试跑成功并入账：${outcome.record.merchant} ${sign}¥${formatMoney(outcome.record.amount)} · ${outcome.record.category.title}"
            } else {
                "未从该截屏识别出有效交易金额，请换一张完整付款截图试试。"
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                listenerGranted = PaymentNotificationListener.isNotificationAccessEnabled(context)
                notifGranted = app.autoExpenseNotifier.hasNotificationPermission()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
    }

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
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.width(48.dp))
                Text(
                    "免手动自动记账向导",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismiss) { Text("完成", fontWeight = FontWeight.SemiBold) }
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
                // Solution 1: Notification Listener (Google Play safe primary path)
                NornirCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = NornirColors.TrainAccent)
                        Text(
                            "方案 1（主力全自动）：银行短信通知记账",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "仅在本地解析系统短信中的银行扣款（支出 -）与加款/入账/退款（收入 +）；彻底屏蔽微信等聊天通知，严格过滤私人短信、验证码、信用卡还款、提额、账单提醒与营销广告，并弹出带「撤销这笔记录」的确认通知。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("1. 系统通知使用权", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                if (listenerGranted) "已授权" else "未授权（点击前往系统开启）",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (listenerGranted) NornirColors.TrainAccent else NornirColors.Amber
                            )
                        }
                        if (listenerGranted) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = "已授权", tint = NornirColors.TrainAccent)
                        } else {
                            OutlinedButton(onClick = {
                                if (config.hasAcceptedNotificationDisclosure) {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                } else {
                                    showDisclosureDialog = true
                                }
                            }) {
                                Text("去授权")
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("2. 启用支付通知自动记账", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("仅在本地处理，绝不上传通知内容", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = config.autoNotificationBookkeeping,
                            onCheckedChange = { enabled ->
                                if (enabled && !listenerGranted) {
                                    showDisclosureDialog = true
                                } else {
                                    scope.launch { app.configStore.setAutoNotificationBookkeeping(enabled) }
                                }
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = NornirColors.SpendAccent)
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("3. 记账确认与一键撤销通知", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                if (notifGranted) "已允许通知" else "开启后记错可在通知栏一键撤销",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (notifGranted) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = "已允许", tint = NornirColors.TrainAccent)
                        } else {
                            OutlinedButton(onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        }
                                    )
                                }
                            }) { Text("开启通知") }
                        }
                    }
                }

                // Monitored app allowlist
                NornirCard {
                    Text("监听来源（默认仅系统短信，绝不监听微信聊天）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    ConfigStore.MONITORED_APP_CATALOG.forEach { (pkg, label) ->
                        val checked = pkg in config.monitoredPackages
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch { app.configStore.toggleMonitoredPackage(pkg, !checked) }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { enabled ->
                                    scope.launch { app.configStore.toggleMonitoredPackage(pkg, enabled) }
                                }
                            )
                            Text(label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                // Solution 2: Share Screenshot / Quick Settings Tile + Battery Optimization
                NornirCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Share, contentDescription = null, tint = NornirColors.SpendAccent)
                        Text("方案 2（微信 / 支付宝推荐）：截屏 1 秒记账（OCR + AI）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "• 微信/支付宝付完款截屏后，点系统截屏浮窗「分享 → Nornir」，即可精准提取商户、金额与支出/退款方向。\n" +
                            "• 也可在系统下拉控制中心添加「截屏记账」快捷磁贴：点一下直达系统选图器，首张即为刚截好的图（100% 符合 Google Play 零敏感权限规范）。\n" +
                            "• 已配置 AI Key 并授权后优先走「截屏视觉 + OCR」双重识别，未配置或离线时自动回退本地离线 OCR。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            context.startActivity(intent)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.BatterySaver, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("国产机型防杀后台：前往应用电池设置选「无限制」")
                    }
                }

                // Live Sandbox
                NornirCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = NornirColors.MealsAccent)
                        Text("现场测试智能解析（立即入账体验）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sampleText,
                        onValueChange = { sampleText = it },
                        label = { Text("粘贴银行短信或输入如：打车花了28元") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                val isBank = ExpenseParser.detectSource(sampleText) == PaymentSource.BANK_SMS
                                val parsed = if (isBank) {
                                    ExpenseParser.parseBankTransactionSMS(sampleText)
                                } else {
                                    ExpenseParser.parseIntelligently(sampleText, aiConfig = config.aiSnapshot)
                                }
                                testFeedback = when {
                                    parsed != null -> {
                                        val outcome = ExpenseParser.saveParsedExpense(
                                            parsed,
                                            app.database.expenseDao(),
                                            skipDuplicateCheck = true
                                        )
                                        val sign = if (outcome.record.isIncome) "+" else "-"
                                        app.autoExpenseNotifier.notifyAutoLoggedExpense(
                                            expenseId = outcome.record.id,
                                            merchant = outcome.record.merchant,
                                            amount = outcome.record.amount,
                                            isIncome = outcome.record.isIncome,
                                            category = outcome.record.category,
                                            isDuplicate = false
                                        )
                                        "已成功入账：${outcome.record.merchant} ${sign}¥${formatMoney(outcome.record.amount)} · ${outcome.record.category.title}"
                                    }
                                    isBank -> "检测到非动账短信（如验证码、还款提醒、账单通知、提额或营销广告），已严格过滤忽略。"
                                    else -> "未识别出有效交易金额，请换一段包含金额的文本试试。"
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NornirColors.SpendFilledAccent),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("测试解析并试记一笔") }

                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            ocrSandboxPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("从相册选一张微信/支付宝付款截屏试跑")
                    }

                    if (testFeedback != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(testFeedback.orEmpty(), style = MaterialTheme.typography.labelMedium, color = NornirColors.TrainAccent)
                    }
                }
            }
        }
    }

    if (showDisclosureDialog) {
        AlertDialog(
            onDismissRequest = { showDisclosureDialog = false },
            title = { Text("通知使用权隐私说明") },
            text = {
                Text(
                    "为实现免手动自动记账，Nornir 需要读取系统短信中来自银行的动账通知（扣款与加款）。\n\n" +
                        "• 全部解析严格在你的设备本地离线完成；\n" +
                        "• 彻底不监听微信等聊天软件，仅识别具备银行与卡号结构的扣款/加款短信，严格过滤私人短信、验证码、还款提醒与广告；\n" +
                        "• 不会将任何通知内容上传至任何服务器，你可随时在系统设置中关闭。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDisclosureDialog = false
                    scope.launch {
                        app.configStore.setNotificationDisclosureAccepted(true)
                        app.configStore.setAutoNotificationBookkeeping(true)
                    }
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }) { Text("同意并前往系统授权") }
            },
            dismissButton = {
                TextButton(onClick = { showDisclosureDialog = false }) { Text("暂不开启") }
            }
        )
    }
}

// MARK: - Quick Add & Smart Paste Sheet

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickAddExpenseSheet(
    initialOccurredAtMillis: Long = System.currentTimeMillis(),
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    var smartInput by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(ExpenseCategory.DINING) }
    var isIncome by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var occurredAtMillis by remember(initialOccurredAtMillis) { mutableStateOf(initialOccurredAtMillis) }
    var parsedStatus by remember { mutableStateOf<String?>(null) }

    val parsedAmount = amountText.toDoubleOrNull() ?: 0.0

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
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
                    "记一笔",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    enabled = parsedAmount > 0.0,
                    onClick = {
                        val resolvedCat = if (isIncome) ExpenseCategory.INCOME else category
                        val parsed = ParsedExpense(
                            amount = parsedAmount,
                            isIncome = isIncome,
                            merchant = merchant.trim().ifEmpty { resolvedCat.title },
                            category = resolvedCat,
                            source = PaymentSource.MANUAL,
                            occurredAt = occurredAtMillis,
                            note = note.trim(),
                            rawSnippet = smartInput.trim()
                        )
                        scope.launch {
                            ExpenseParser.saveParsedExpense(
                                parsed,
                                app.database.expenseDao(),
                                skipDuplicateCheck = true
                            )
                        }
                        onDismiss()
                    }
                ) { Text("保存", fontWeight = FontWeight.SemiBold) }
            }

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
                Text("一句话 / 粘贴短信快速识别", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = smartInput,
                        onValueChange = { smartInput = it },
                        placeholder = { Text("如：瑞幸咖啡 19.9") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = smartInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = NornirColors.SpendAccent),
                        onClick = {
                            scope.launch {
                                val cfg = app.configStore.currentConfig().aiSnapshot
                                val parsed = ExpenseParser.parseIntelligently(smartInput, aiConfig = cfg)
                                if (parsed != null) {
                                    amountText = formatMoney(parsed.amount)
                                    merchant = parsed.merchant
                                    isIncome = parsed.isIncome
                                    category = parsed.category
                                    parsedStatus = "已自动填入：${parsed.merchant} ¥${formatMoney(parsed.amount)} · ${parsed.category.title}"
                                } else {
                                    parsedStatus = "未识别出金额，请在下方直接填写。"
                                }
                            }
                        }
                    ) { Text("识别") }
                }
                if (parsedStatus != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(parsedStatus.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            NornirCard {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !isIncome,
                        onClick = { isIncome = false },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        label = { Text("支出") }
                    )
                    SegmentedButton(
                        selected = isIncome,
                        onClick = { isIncome = true },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        label = { Text("收入") }
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("金额 (¥)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("商户 / 项目名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isIncome) {
                    Spacer(Modifier.height(10.dp))
                    Text("分类", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExpenseCategory.expenseOnlyCases.forEach { cat ->
                            val active = category == cat
                            val color = NornirColors.expenseCategoryColor(cat)
                            Surface(
                                shape = CircleShape,
                                color = if (active) color else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { category = cat }
                            ) {
                                Text(
                                    cat.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                DateTimePickerRow(
                    label = "消费时间",
                    epochMillis = occurredAtMillis,
                    onUpdateMillis = { occurredAtMillis = it }
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            }
        }
    }
}

// MARK: - Edit Expense & Learn Merchant Rule

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditExpenseSheet(
    expense: ExpenseRecordEntity,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    var amountText by remember(expense.id) { mutableStateOf(formatMoney(expense.amount)) }
    var isIncome by remember(expense.id) { mutableStateOf(expense.isIncome) }
    var merchant by remember(expense.id) { mutableStateOf(expense.merchant) }
    var category by remember(expense.id) {
        mutableStateOf(
            if (!expense.isIncome && expense.category == ExpenseCategory.INCOME) {
                ExpenseParser.inferCategory(expense.merchant, expense.note)
            } else {
                expense.category
            }
        )
    }
    var note by remember(expense.id) { mutableStateOf(expense.note) }
    var occurredAtMillis by remember(expense.id) { mutableStateOf(expense.occurredAt) }
    var rememberMerchantRule by remember { mutableStateOf(true) }

    NornirModalSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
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
                    "编辑账单",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = {
                    val updatedAmount = amountText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: expense.amount
                    val resolvedCategory = if (isIncome) {
                        ExpenseCategory.INCOME
                    } else if (category == ExpenseCategory.INCOME) {
                        ExpenseParser.inferCategory(merchant.trim().ifEmpty { expense.merchant }, note.trim())
                    } else {
                        category
                    }
                    val updated = expense.copy(
                        amount = updatedAmount,
                        isIncome = isIncome,
                        merchant = merchant.trim().ifEmpty { expense.merchant },
                        categoryRaw = resolvedCategory.rawValue,
                        note = note.trim(),
                        occurredAt = occurredAtMillis,
                        dayKey = DayKeyFormatter.dayKey(occurredAtMillis)
                    )
                    scope.launch {
                        app.database.expenseDao().upsertExpense(updated)
                        if (rememberMerchantRule && !updated.isIncome) {
                            ExpenseParser.rememberMerchantCategory(
                                merchant = updated.merchant,
                                category = updated.category,
                                expenseDao = app.database.expenseDao()
                            )
                        }
                    }
                    onDismiss()
                }) { Text("完成", fontWeight = FontWeight.SemiBold) }
            }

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
                    SegmentedButton(
                        selected = !isIncome,
                        onClick = {
                            isIncome = false
                            if (category == ExpenseCategory.INCOME) {
                                category = ExpenseParser.inferCategory(merchant, note)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        label = { Text("支出") }
                    )
                    SegmentedButton(
                        selected = isIncome,
                        onClick = {
                            isIncome = true
                            category = ExpenseCategory.INCOME
                        },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        label = { Text("收入") }
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("金额 (¥)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = merchant,
                    onValueChange = { merchant = it },
                    label = { Text("商户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isIncome) {
                    Spacer(Modifier.height(10.dp))
                    Text("分类", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ExpenseCategory.expenseOnlyCases.forEach { cat ->
                            val active = category == cat
                            val color = NornirColors.expenseCategoryColor(cat)
                            Surface(
                                shape = CircleShape,
                                color = if (active) color else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { category = cat }
                            ) {
                                Text(
                                    cat.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("记住该商户分类，下次自动归类", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = rememberMerchantRule, onCheckedChange = { rememberMerchantRule = it })
                    }
                }
                Spacer(Modifier.height(10.dp))
                DateTimePickerRow(
                    label = "消费时间",
                    epochMillis = occurredAtMillis,
                    onUpdateMillis = { occurredAtMillis = it }
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            NornirCard {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text("记录来源", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(expense.source.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
            }

            OutlinedButton(
                onClick = {
                    scope.launch { app.database.expenseDao().deleteExpense(expense) }
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = NornirColors.Coral)
                Spacer(Modifier.width(6.dp))
                Text("删除这笔账单", color = NornirColors.Coral)
            }
            }
        }
    }
}

@Composable
internal fun DateTimePickerRow(
    label: String,
    epochMillis: Long,
    onUpdateMillis: (Long) -> Unit
) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val dateTime = remember(epochMillis) {
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDateTime()
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = CircleShape,
            modifier = Modifier
                .clip(CircleShape)
                .clickable {
                    DatePickerDialog(
                        context,
                        { _, year, month, dayOfMonth ->
                            val updated = LocalDateTime.of(year, month + 1, dayOfMonth, dateTime.hour, dateTime.minute)
                            onUpdateMillis(updated.atZone(zone).toInstant().toEpochMilli())
                        },
                        dateTime.year,
                        dateTime.monthValue - 1,
                        dateTime.dayOfMonth
                    ).show()
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(14.dp))
                Text(
                    DayKeyFormatter.dayKey(dateTime.toLocalDate()),
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    fontWeight = FontWeight.Medium
                )
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = CircleShape,
            modifier = Modifier
                .clip(CircleShape)
                .clickable {
                    TimePickerDialog(
                        context,
                        { _, hour, minute ->
                            val updated = dateTime.withHour(hour).withMinute(minute).withSecond(0)
                            onUpdateMillis(updated.atZone(zone).toInstant().toEpochMilli())
                        },
                        dateTime.hour,
                        dateTime.minute,
                        true
                    ).show()
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.AccessTime, contentDescription = null, modifier = Modifier.size(14.dp))
                Text(
                    DayKeyFormatter.timeString(epochMillis),
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
