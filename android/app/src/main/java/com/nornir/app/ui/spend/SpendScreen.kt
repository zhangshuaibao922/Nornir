package com.nornir.app.ui.spend

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.NornirTopBarCircleButton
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nornir.app.NornirApplication
import com.nornir.app.data.local.AIConsentPurpose
import com.nornir.app.data.local.ExpenseCategory
import com.nornir.app.data.local.ExpenseRecordEntity
import com.nornir.app.domain.AIVisionClient
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.ExpenseParser
import com.nornir.app.domain.L10n
import com.nornir.app.domain.LocalAppCurrencySymbol
import com.nornir.app.domain.tr
import com.nornir.app.domain.trPick
import com.nornir.app.system.LocalOcrService
import com.nornir.app.system.PaymentNotificationListener
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirIcons
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class SpendStatusTone {
    LOADING,
    SUCCESS,
    WARNING,
    ERROR
}

private data class SpendStatusBannerData(
    val tone: SpendStatusTone,
    val message: String
)

private data class ExpenseDayGroup(
    val dayKey: String,
    val date: LocalDate,
    val items: List<ExpenseRecordEntity>,
    val daySpent: Double
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpendScreen(
    selectedDate: LocalDate,
    onOpenAssistant: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBudgetSettings: () -> Unit = onOpenSettings,
    incomingScreenshotUri: Uri? = null,
    onConsumeIncomingScreenshot: () -> Unit = {},
    incomingSharedText: String? = null,
    onConsumeIncomingText: () -> Unit = {},
    pendingScreenshotPicker: Boolean = false,
    onConsumeScreenshotPicker: () -> Unit = {},
    pendingQuickAdd: Boolean = false,
    onConsumeQuickAdd: () -> Unit = {}
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val config by app.configStore.configFlow.collectAsState()
    val allExpenses by app.database.expenseDao().observeAllExpenses().collectAsState(initial = emptyList())

    var displayedMonth by remember { mutableStateOf(YearMonth.from(selectedDate)) }
    var selectedCategoryFilter by remember { mutableStateOf<ExpenseCategory?>(null) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var showMonthPicker by remember { mutableStateOf(false) }
    var showQuickAdd by remember { mutableStateOf(false) }
    var showAutomationGuide by remember { mutableStateOf(false) }
    var editingExpenseId by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<SpendStatusBannerData?>(null) }
    var pendingScreenshotUriForConsent by remember { mutableStateOf<Uri?>(null) }

    val listenerActive = remember(config.autoNotificationBookkeeping) {
        config.autoNotificationBookkeeping && PaymentNotificationListener.isNotificationAccessEnabled(context)
    }

    fun executeScreenshotParse(uri: Uri, allowAI: Boolean) {
        scope.launch {
            val useAI = allowAI && config.aiSnapshot.isConfigured
            statusBanner = SpendStatusBannerData(
                SpendStatusTone.LOADING,
                if (useAI) "正在使用 OCR + AI 精准识别支付截图…" else "正在本地离线 OCR 识别支付截图…"
            )
            val text = runCatching { LocalOcrService.recognizeText(context, uri) }.getOrDefault("")
            val imageBytes = if (useAI) {
                runCatching { AIVisionClient.compressPhotoFromUri(context, uri, maxDimension = 1280, quality = 78) }.getOrNull()
            } else null
            val parsed = ExpenseParser.parsePaymentScreenshot(
                imageBytes = imageBytes,
                ocrText = text,
                aiConfig = config.aiSnapshot,
                allowRemoteAI = useAI
            )
            if (parsed == null) {
                statusBanner = SpendStatusBannerData(SpendStatusTone.ERROR, "未在图片中识别到有效金额，请换一张完整支付截图。")
                return@launch
            }
            val outcome = ExpenseParser.saveParsedExpense(parsed, app.database.expenseDao())
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val sign = if (outcome.record.isIncome) "+" else "-"
            statusBanner = if (outcome.isDuplicate) {
                SpendStatusBannerData(SpendStatusTone.WARNING, "检测到 5 分钟内重复交易，已跳过：${outcome.record.merchant}")
            } else {
                SpendStatusBannerData(
                    SpendStatusTone.SUCCESS,
                    "截屏识别成功：${outcome.record.merchant} ${sign}¥${formatMoney(outcome.record.amount)}（${outcome.record.category.title}）"
                )
            }
        }
    }

    fun parseScreenshotUri(uri: Uri) {
        val alreadyConsented = config.hasAcceptedConsent(AIConsentPurpose.EXPENSE_TEXT) ||
            config.hasAcceptedConsent(AIConsentPurpose.MEAL_PHOTO)
        if (config.aiSnapshot.isConfigured && !alreadyConsented) {
            pendingScreenshotUriForConsent = uri
            return
        }
        executeScreenshotParse(uri, allowAI = alreadyConsented)
    }

    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) parseScreenshotUri(uri)
    }

    LaunchedEffect(incomingScreenshotUri) {
        if (incomingScreenshotUri != null) {
            parseScreenshotUri(incomingScreenshotUri)
            onConsumeIncomingScreenshot()
        }
    }

    LaunchedEffect(incomingSharedText) {
        if (!incomingSharedText.isNullOrBlank()) {
            val text = incomingSharedText
            onConsumeIncomingText()
            statusBanner = SpendStatusBannerData(SpendStatusTone.LOADING, "正在解析分享内容…")
            val isBank = ExpenseParser.detectSource(text) == com.nornir.app.data.local.PaymentSource.BANK_SMS
            val allowRemote = config.hasAcceptedConsent(AIConsentPurpose.EXPENSE_TEXT)
            val parsed = if (isBank) {
                ExpenseParser.parseBankDebitSMS(text, config.aiSnapshot, allowRemoteAIFallback = allowRemote)
            } else {
                ExpenseParser.parseIntelligently(text, aiConfig = config.aiSnapshot, allowRemoteAIFallback = allowRemote)
            }
            statusBanner = if (parsed != null) {
                val outcome = ExpenseParser.saveParsedExpense(parsed, app.database.expenseDao())
                if (outcome.isDuplicate) {
                    SpendStatusBannerData(SpendStatusTone.WARNING, "检测到重复交易，已跳过：${outcome.record.merchant}")
                } else {
                    SpendStatusBannerData(SpendStatusTone.SUCCESS, "已入账：${outcome.record.merchant} ¥${formatMoney(outcome.record.amount)}（${outcome.record.category.title}）")
                }
            } else {
                SpendStatusBannerData(SpendStatusTone.ERROR, "未在分享文本中识别到支出金额。")
            }
        }
    }

    LaunchedEffect(pendingScreenshotPicker) {
        if (pendingScreenshotPicker) {
            onConsumeScreenshotPicker()
            screenshotPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
    }

    LaunchedEffect(pendingQuickAdd) {
        if (pendingQuickAdd) {
            onConsumeQuickAdd()
            showQuickAdd = true
        }
    }

    val monthPrefix = remember(displayedMonth) { DayKeyFormatter.monthPrefix(displayedMonth) }
    val monthExpenses = remember(allExpenses, monthPrefix) {
        allExpenses.filter { it.dayKey.startsWith(monthPrefix) }
    }
    val filteredMonthExpenses = remember(monthExpenses, selectedCategoryFilter) {
        val filter = selectedCategoryFilter
        if (filter == null) monthExpenses else monthExpenses.filter { it.category == filter }
    }
    val totalSpent = remember(monthExpenses) {
        monthExpenses.filter { !it.isIncome }.sumOf { it.amount }
    }
    val totalIncome = remember(monthExpenses) {
        monthExpenses.filter { it.isIncome }.sumOf { it.amount }
    }
    val availableCategories = remember(monthExpenses) {
        val set = monthExpenses.map { it.category }.toSet()
        ExpenseCategory.entries.filter { it in set }
    }
    val dailyTotals = remember(monthExpenses, displayedMonth) {
        val arr = DoubleArray(displayedMonth.lengthOfMonth())
        for (item in monthExpenses) {
            if (!item.isIncome) {
                val day = item.dayKey.substringAfterLast("-").toIntOrNull()
                if (day != null && day in 1..arr.size) {
                    arr[day - 1] += item.amount
                }
            }
        }
        arr.toList()
    }
    val groupedByDay = remember(filteredMonthExpenses) {
        val order = mutableListOf<String>()
        val bucket = mutableMapOf<String, MutableList<ExpenseRecordEntity>>()
        for (item in filteredMonthExpenses) {
            if (item.dayKey !in bucket) {
                order.add(item.dayKey)
                bucket[item.dayKey] = mutableListOf()
            }
            bucket[item.dayKey]?.add(item)
        }
        order.mapNotNull { key ->
            val items = bucket[key] ?: return@mapNotNull null
            val date = DayKeyFormatter.dateFromDayKey(key) ?: LocalDate.now()
            val spent = items.filter { !it.isIncome }.sumOf { it.amount }
            ExpenseDayGroup(key, date, items, spent)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(tr("账单"), fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    Box(modifier = Modifier.padding(start = 12.dp)) {
                        NornirTopBarCircleButton(
                            icon = Icons.Rounded.CalendarMonth,
                            contentDescription = tr("切换月份"),
                            onClick = { showMonthPicker = true }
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
            // Card A: Monthly Finance Dashboard (Copilot Money + Apple Card Style)
            item(key = "month_dashboard") {
                MonthFinanceDashboardCard(
                    displayedMonth = displayedMonth,
                    totalSpent = totalSpent,
                    totalIncome = totalIncome,
                    monthlyBudget = config.monthlyBudget,
                    dailyTotals = dailyTotals,
                    onShiftMonth = { delta ->
                        displayedMonth = displayedMonth.plusMonths(delta.toLong())
                        selectedCategoryFilter = null
                    },
                    onOpenBudgetSettings = onOpenBudgetSettings,
                    onQuickAdd = { showQuickAdd = true }
                )
            }

            // Card B: Dual Quick Tools Row (Twin of Train's Templates | Equipment Catalog)
            item(key = "spend_tools_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NornirCard(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(14.dp),
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            screenshotPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .background(NornirColors.SpendAccent.copy(alpha = 0.12f), RoundedCornerShape(9.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.DocumentScanner,
                                    contentDescription = null,
                                    tint = NornirColors.SpendAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("截图识账", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("选择支付截图", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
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
                            showAutomationGuide = true
                        }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .background(NornirColors.SpendAccent.copy(alpha = 0.12f), RoundedCornerShape(9.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = NornirColors.SpendAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("自动记账", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(
                                    if (listenerActive) "短信监听中" else "银行短信配置",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (listenerActive) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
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

            // Semantic OCR / Share Feedback Banner
            statusBanner?.let { banner ->
                item(key = "status_banner") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            when (banner.tone) {
                                SpendStatusTone.LOADING -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = NornirColors.SpendAccent)
                                SpendStatusTone.SUCCESS -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NornirColors.TrainAccent, modifier = Modifier.size(18.dp))
                                SpendStatusTone.WARNING -> Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = NornirColors.Amber, modifier = Modifier.size(18.dp))
                                SpendStatusTone.ERROR -> Icon(Icons.Rounded.Error, contentDescription = null, tint = NornirColors.Coral, modifier = Modifier.size(18.dp))
                            }
                            Text(banner.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            if (banner.tone != SpendStatusTone.LOADING) {
                                IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(22.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "关闭提示", modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Section C Header: Transactions + Clean Dropdown Filter
            item(key = "tx_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("账单明细", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (monthExpenses.isNotEmpty()) {
                        Box {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { showFilterMenu = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        selectedCategoryFilter?.title ?: "全部",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selectedCategoryFilter != null) NornirColors.SpendAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Icon(
                                        Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "筛选分类",
                                        tint = if (selectedCategoryFilter != null) NornirColors.SpendAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            DropdownMenu(expanded = showFilterMenu, onDismissRequest = { showFilterMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("全部分类") },
                                    onClick = { showFilterMenu = false; selectedCategoryFilter = null }
                                )
                                availableCategories.forEach { cat ->
                                    DropdownMenuItem(
                                        text = { Text(cat.title) },
                                        onClick = { showFilterMenu = false; selectedCategoryFilter = cat }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (groupedByDay.isEmpty()) {
                item(key = "empty") {
                    val activeFilter = selectedCategoryFilter
                    if (activeFilter != null && monthExpenses.isNotEmpty()) {
                        NornirCard(contentPadding = PaddingValues(16.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "暂无「${activeFilter.title}」分类记录",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { selectedCategoryFilter = null }) {
                                    Text("查看全部", color = NornirColors.SpendAccent, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    } else {
                        val isCurrentDisplayMonth = displayedMonth == YearMonth.now()
                        NornirCard(contentPadding = PaddingValues(16.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    if (isCurrentDisplayMonth) "本月暂无账单" else "${displayedMonth.monthValue}月暂无账单",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "点上方「记一笔」、截图识账，或开启通知栏自动记账。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else {
                items(groupedByDay, key = { it.dayKey }) { group ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                DayKeyFormatter.shortDateTitle(group.date),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.weight(1f))
                            if (group.daySpent > 0.0) {
                                Text(
                                    "支出 ¥${formatMoney(group.daySpent)}",
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        NornirCard(contentPadding = PaddingValues(0.dp)) {
                            group.items.forEachIndexed { idx, item ->
                                ExpenseRow(
                                    item = item,
                                    onClick = { editingExpenseId = item.id },
                                    onDelete = {
                                        scope.launch { app.database.expenseDao().deleteExpense(item) }
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                )
                                if (idx < group.items.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 62.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMonthPicker) {
        SpendMonthPickerSheet(
            displayedMonth = displayedMonth,
            onSelectMonth = { ym ->
                displayedMonth = ym
                selectedCategoryFilter = null
                showMonthPicker = false
            },
            onDismiss = { showMonthPicker = false }
        )
    }

    if (showQuickAdd) {
        val nowYm = YearMonth.now()
        val defaultMillis = when {
            displayedMonth == nowYm -> System.currentTimeMillis()
            displayedMonth.isBefore(nowYm) -> DayKeyFormatter.combineDateWithCurrentTime(displayedMonth.atEndOfMonth())
            else -> DayKeyFormatter.combineDateWithCurrentTime(displayedMonth.atDay(1))
        }
        QuickAddExpenseSheet(
            initialOccurredAtMillis = defaultMillis,
            onDismiss = { showQuickAdd = false }
        )
    }

    if (showAutomationGuide) {
        AutomationGuideSheet(onDismiss = { showAutomationGuide = false })
    }

    val editingExpense = allExpenses.firstOrNull { it.id == editingExpenseId }
    if (editingExpense != null) {
        EditExpenseSheet(
            expense = editingExpense,
            onDismiss = { editingExpenseId = null }
        )
    }

    pendingScreenshotUriForConsent?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingScreenshotUriForConsent = null },
            title = { Text("允许使用 ${config.provider.title} 精准识别支付截图？") },
            text = {
                Text("开启后，微信/支付宝支付截图将直接发送至你配置的第三方 AI（${config.provider.title} · ${config.aiSnapshot.displayHost}）结合本地 OCR 精准识别商户与支出/退款方向；你也可以选择仅使用离线 OCR。")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingScreenshotUriForConsent = null
                    scope.launch { app.configStore.setConsent(AIConsentPurpose.EXPENSE_TEXT, true) }
                    executeScreenshotParse(uri, allowAI = true)
                }) { Text("允许 AI 识别") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingScreenshotUriForConsent = null
                    executeScreenshotParse(uri, allowAI = false)
                }) { Text("仅离线 OCR") }
            }
        )
    }
}

@Composable
private fun MonthFinanceDashboardCard(
    displayedMonth: YearMonth,
    totalSpent: Double,
    totalIncome: Double,
    monthlyBudget: Double,
    dailyTotals: List<Double>,
    onShiftMonth: (Int) -> Unit,
    onOpenBudgetSettings: () -> Unit,
    onQuickAdd: () -> Unit
) {
    val currentYm = remember { YearMonth.now() }
    val isCurrentMonth = displayedMonth == currentYm
    val isPastMonth = displayedMonth.isBefore(currentYm)
    val isFutureMonth = displayedMonth.isAfter(currentYm)
    val daysInMonth = displayedMonth.lengthOfMonth()
    val todayDayOfMonth = remember(currentYm) { LocalDate.now().dayOfMonth }.coerceIn(1, daysInMonth)

    val budget = max(100.0, monthlyBudget)
    val remaining = budget - totalSpent
    val usedRatio = totalSpent / budget
    val timePaceRatio = todayDayOfMonth.toDouble() / daysInMonth.toDouble()
    val isOverBudget = totalSpent > budget
    val isAheadOfPace = isCurrentMonth && totalSpent > 0.0 && !isOverBudget && usedRatio > timePaceRatio + 0.05

    val barFill by animateFloatAsState(
        targetValue = min(1.0, max(0.0, usedRatio)).toFloat(),
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 300f),
        label = "budgetBar"
    )
    val barColor = when {
        isOverBudget -> NornirColors.Coral
        isAheadOfPace -> NornirColors.Amber
        else -> NornirColors.SpendAccent
    }
    val sym = LocalAppCurrencySymbol.current
    val intFmt = remember { NumberFormat.getIntegerInstance(Locale.US) }

    val dailyAvgText = if (isFutureMonth) {
        "—"
    } else {
        val elapsed = if (isCurrentMonth) todayDayOfMonth else daysInMonth
        "$sym${intFmt.format((totalSpent / max(1, elapsed)).roundToInt())}"
    }
    val remainingDaysInclToday = max(1, daysInMonth - todayDayOfMonth + 1)
    val dailySafeToSpend = max(0.0, remaining) / remainingDaysInclToday.toDouble()

    NornirCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onShiftMonth(-1) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = tr("上个月"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    DayKeyFormatter.monthTitle(displayedMonth),
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = { onShiftMonth(1) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = tr("下个月"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenBudgetSettings)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        trPick(
                            zhHans = "预算 $sym${intFmt.format(budget.toInt())}",
                            zhHant = "預算 $sym${intFmt.format(budget.toInt())}",
                            en = "Budget $sym${intFmt.format(budget.toInt())}",
                            ja = "予算 $sym${intFmt.format(budget.toInt())}"
                        ),
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (isCurrentMonth) tr("本月支出") else trPick(
                        zhHans = "${displayedMonth.monthValue}月支出",
                        zhHant = "${displayedMonth.monthValue}月支出",
                        en = "Spent",
                        ja = "${displayedMonth.monthValue}月の支出"
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        sym,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        formatMoney(totalSpent),
                        style = MaterialTheme.typography.displaySmall.tabular(),
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // 3-Column KPI Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SpendKpiColumn(
                    label = if (isOverBudget) trPick("已超支", "已超支", "Over", "超過") else tr("剩余预算"),
                    value = "$sym${intFmt.format(abs(remaining).roundToInt())}",
                    color = if (isOverBudget) NornirColors.Coral else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(26.dp).background(MaterialTheme.colorScheme.outlineVariant))
                SpendKpiColumn(
                    label = tr("日均支出"),
                    value = dailyAvgText,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(26.dp).background(MaterialTheme.colorScheme.outlineVariant))
                SpendKpiColumn(
                    label = tr("本月收入"),
                    value = "$sym${intFmt.format(totalIncome.roundToInt())}",
                    color = if (totalIncome > 0.0) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }

            // Budget Pace Bar + Today Time Marker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val markerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                ) {
                    val trackHeight = 7.dp.toPx()
                    val trackTop = (size.height - trackHeight) / 2f
                    val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                    drawRoundRect(
                        color = NornirColors.SpendAccent.copy(alpha = 0.14f),
                        topLeft = Offset(0f, trackTop),
                        size = Size(size.width, trackHeight),
                        cornerRadius = radius
                    )
                    if (barFill > 0f) {
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(0f, trackTop),
                            size = Size(size.width * barFill, trackHeight),
                            cornerRadius = radius
                        )
                    }
                    if (isCurrentMonth) {
                        val markerW = 2.dp.toPx()
                        val markerX = (size.width * timePaceRatio.toFloat() - markerW / 2f).coerceIn(0f, size.width - markerW)
                        drawRoundRect(
                            color = markerColor,
                            topLeft = Offset(markerX, 0.5.dp.toPx()),
                            size = Size(markerW, size.height - 1.dp.toPx()),
                            cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    val pctText = String.format(Locale.US, "%.1f%%", usedRatio * 100.0)
                    Text(
                        if (isOverBudget) trPick("已超预算（$pctText）", "已超預算（$pctText）", "Over ($pctText)", "超過 ($pctText)")
                        else trPick("预算已用 $pctText", "預算已用 $pctText", "Used $pctText", "使用率 $pctText"),
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = when {
                            isOverBudget -> NornirColors.Coral
                            isAheadOfPace -> NornirColors.Amber
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(Modifier.weight(1f))
                    if (isCurrentMonth) {
                        Text(
                            if (totalSpent > 0.0 && remaining > 0.0) {
                                trPick(
                                    "剩余每天可用 $sym${intFmt.format(dailySafeToSpend.roundToInt())}",
                                    "剩餘每天可用 $sym${intFmt.format(dailySafeToSpend.roundToInt())}",
                                    "$sym${intFmt.format(dailySafeToSpend.roundToInt())}/day left",
                                    "残り1日 $sym${intFmt.format(dailySafeToSpend.roundToInt())}"
                                )
                            } else {
                                trPick(
                                    "本月已过 ${String.format(Locale.US, "%.0f%%", timePaceRatio * 100.0)}",
                                    "本月已過 ${String.format(Locale.US, "%.0f%%", timePaceRatio * 100.0)}",
                                    "${String.format(Locale.US, "%.0f%%", timePaceRatio * 100.0)} of month",
                                    "今月 ${String.format(Locale.US, "%.0f%%", timePaceRatio * 100.0)} 経過"
                                )
                            },
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Interactive Daily Spend Bar Chart (tap or scrub to inspect day spend, matching iOS .chartXSelection)
            if (totalSpent > 0.0 && dailyTotals.isNotEmpty()) {
                val maxDay = dailyTotals.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
                var selectedChartDay by remember(displayedMonth, dailyTotals) { mutableStateOf<Int?>(null) }

                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    selectedChartDay?.let { dayNum ->
                        val amt = dailyTotals.getOrNull(dayNum - 1) ?: 0.0
                        Text(
                            "${displayedMonth.monthValue}月${dayNum}日 · 支出 ¥${formatMoney(amt)}",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = NornirColors.SpendAccent
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .pointerInput(displayedMonth, dailyTotals) {
                                detectTapGestures { offset ->
                                    val n = dailyTotals.size
                                    if (n > 0 && size.width > 0) {
                                        val idx = ((offset.x / size.width.toFloat()) * n).toInt().coerceIn(0, n - 1)
                                        selectedChartDay = if (selectedChartDay == idx + 1) null else idx + 1
                                    }
                                }
                            }
                            .pointerInput(displayedMonth, dailyTotals) {
                                detectHorizontalDragGestures(
                                    onHorizontalDrag = { change, _ ->
                                        val n = dailyTotals.size
                                        if (n > 0 && size.width > 0) {
                                            val idx = ((change.position.x / size.width.toFloat()) * n).toInt().coerceIn(0, n - 1)
                                            selectedChartDay = idx + 1
                                        }
                                    }
                                )
                            }
                    ) {
                        val n = dailyTotals.size
                        val gap = 2.dp.toPx()
                        val barW = ((size.width - gap * (n - 1)) / n).coerceAtLeast(2f)
                        dailyTotals.forEachIndexed { i, amount ->
                            val ratio = (amount / maxDay).toFloat().coerceIn(0f, 1f)
                            val barH = if (amount > 0.0) max(3.dp.toPx(), size.height * ratio) else 1.5.dp.toPx()
                            val x = i * (barW + gap)
                            val isTodayBar = isCurrentMonth && (i + 1) == todayDayOfMonth
                            val isSelectedBar = selectedChartDay == (i + 1)
                            drawRoundRect(
                                color = when {
                                    isSelectedBar -> NornirColors.SpendAccent
                                    amount <= 0.0 -> NornirColors.SpendAccent.copy(alpha = 0.10f)
                                    isTodayBar -> NornirColors.SpendAccent
                                    else -> NornirColors.SpendAccent.copy(alpha = 0.40f)
                                },
                                topLeft = Offset(x, size.height - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("1日", style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("15日", style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${daysInMonth}日", style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Grounded primary CTA inside card
            Button(
                onClick = onQuickAdd,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = NornirColors.SpendFilledAccent, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("记一笔", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SpendKpiColumn(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.titleSmall.tabular(),
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpenseRow(
    item: ExpenseRecordEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val tint = NornirColors.expenseCategoryColor(item.category)
    var menuExpanded by remember(item.id) { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 62.dp)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuExpanded = true }
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    NornirIcons.expenseCategory(item.category),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    item.merchant,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${item.category.title} · ${DayKeyFormatter.timeString(item.occurredAt)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "${if (item.isIncome) "+" else "-"}¥${formatMoney(item.amount)}",
                style = MaterialTheme.typography.bodyLarge.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = if (item.isIncome) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurface
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("编辑 / 改分类") },
                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onClick()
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpendMonthPickerSheet(
    displayedMonth: YearMonth,
    onSelectMonth: (YearMonth) -> Unit,
    onDismiss: () -> Unit
) {
    val currentYm = remember { YearMonth.now() }
    val yearRange = remember(currentYm) { ((currentYm.year - 4)..(currentYm.year + 1)).toList() }
    var selectedYear by remember(displayedMonth) { mutableStateOf(displayedMonth.year) }

    NornirModalSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("选择账单月份", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { onSelectMonth(currentYm) }) {
                    Text("回到本月", color = NornirColors.SpendAccent, fontWeight = FontWeight.SemiBold)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                yearRange.forEach { yr ->
                    val active = yr == selectedYear
                    Surface(
                        color = if (active) NornirColors.SpendFilledAccent else MaterialTheme.colorScheme.surface,
                        shape = CircleShape,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { selectedYear = yr }
                    ) {
                        Text(
                            "${yr}年",
                            style = MaterialTheme.typography.labelLarge.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            NornirCard(contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..12).chunked(4).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { month ->
                                val ym = YearMonth.of(selectedYear, month)
                                val isSel = ym == displayedMonth
                                val isCur = ym == currentYm
                                Surface(
                                    color = when {
                                        isSel -> NornirColors.SpendFilledAccent
                                        isCur -> NornirColors.SpendAccent.copy(alpha = 0.14f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectMonth(ym) }
                                ) {
                                    Text(
                                        "${month}月",
                                        style = MaterialTheme.typography.bodyMedium.tabular(),
                                        fontWeight = if (isSel || isCur) FontWeight.Bold else FontWeight.Medium,
                                        color = when {
                                            isSel -> Color.White
                                            isCur -> NornirColors.SpendAccent
                                            else -> MaterialTheme.colorScheme.onSurface
                                        },
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = 12.dp)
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

internal fun formatMoney(value: Double): String = String.format(Locale.US, "%.2f", value)
