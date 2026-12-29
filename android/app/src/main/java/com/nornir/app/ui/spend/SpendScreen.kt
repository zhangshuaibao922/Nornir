package com.nornir.app.ui.spend

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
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
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.ExpenseParser
import com.nornir.app.system.LocalOcrService
import com.nornir.app.system.PaymentNotificationListener
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirEmptyState
import com.nornir.app.ui.theme.NornirFloatingCircleButton
import com.nornir.app.ui.theme.NornirFloatingPill
import com.nornir.app.ui.theme.NornirIcons
import com.nornir.app.ui.theme.tabular
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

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
    var showQuickAdd by remember { mutableStateOf(false) }
    var showAutomationGuide by remember { mutableStateOf(false) }
    var editingExpenseId by remember { mutableStateOf<String?>(null) }
    var statusBanner by remember { mutableStateOf<SpendStatusBannerData?>(null) }

    fun parseScreenshotUri(uri: Uri) {
        scope.launch {
            statusBanner = SpendStatusBannerData(SpendStatusTone.LOADING, "正在本地离线 OCR 识别支付截图…")
            val text = runCatching { LocalOcrService.recognizeText(context, uri) }.getOrDefault("")
            val parsed = if (text.isNotBlank()) {
                ExpenseParser.parseIntelligently(
                    rawText = text,
                    hintSource = null,
                    aiConfig = config.aiSnapshot,
                    allowRemoteAIFallback = config.hasAcceptedConsent(AIConsentPurpose.EXPENSE_TEXT)
                )
            } else {
                null
            }
            if (parsed == null) {
                statusBanner = SpendStatusBannerData(SpendStatusTone.ERROR, "未在图片中识别到有效金额，请换一张完整支付截图。")
                return@launch
            }
            val outcome = ExpenseParser.saveParsedExpense(parsed, app.database.expenseDao())
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            statusBanner = if (outcome.isDuplicate) {
                SpendStatusBannerData(SpendStatusTone.WARNING, "检测到 5 分钟内重复交易，已跳过：${outcome.record.merchant}")
            } else {
                SpendStatusBannerData(SpendStatusTone.SUCCESS, "截屏识别成功：${outcome.record.merchant} ¥${formatMoney(outcome.record.amount)}（${outcome.record.category.title}）")
            }
        }
    }

    val screenshotPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) parseScreenshotUri(uri)
    }

    // Handle external intents (Share screenshot, Share text, Quick Settings Tile, App Shortcut)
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
    val categoryBreakdown = remember(monthExpenses) {
        val map = mutableMapOf<ExpenseCategory, Double>()
        for (item in monthExpenses) {
            if (!item.isIncome) {
                map[item.category] = (map[item.category] ?: 0.0) + item.amount
            }
        }
        map.entries.sortedByDescending { it.value }.map { it.key to it.value }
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
                title = { Text("账单", fontWeight = FontWeight.Bold) },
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
                                    SpendStatusTone.LOADING -> CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = NornirColors.SpendAccent
                                    )
                                    SpendStatusTone.SUCCESS -> Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = NornirColors.TrainAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    SpendStatusTone.WARNING -> Icon(
                                        Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        tint = NornirColors.Amber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    SpendStatusTone.ERROR -> Icon(
                                        Icons.Rounded.Error,
                                        contentDescription = null,
                                        tint = NornirColors.Coral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    banner.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                if (banner.tone != SpendStatusTone.LOADING) {
                                    IconButton(
                                        onClick = { statusBanner = null },
                                        modifier = Modifier.size(22.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "关闭提示", modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "month_summary") {
                    MonthSummaryCard(
                        displayedMonth = displayedMonth,
                        totalSpent = totalSpent,
                        totalIncome = totalIncome,
                        monthlyBudget = config.monthlyBudget,
                        categoryBreakdown = categoryBreakdown,
                        onShiftMonth = { delta ->
                            displayedMonth = displayedMonth.plusMonths(delta.toLong())
                            selectedCategoryFilter = null
                        }
                    )
                }

                if (categoryBreakdown.isNotEmpty()) {
                    item(key = "cat_filter") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SpendFilterChip(
                                title = "全部",
                                activeColor = NornirColors.SpendAccent,
                                selected = selectedCategoryFilter == null,
                                onClick = { selectedCategoryFilter = null }
                            )
                            categoryBreakdown.forEach { (cat, total) ->
                                SpendFilterChip(
                                    title = "${cat.title} ¥${total.toInt()}",
                                    activeColor = NornirColors.expenseCategoryColor(cat),
                                    selected = selectedCategoryFilter == cat,
                                    onClick = { selectedCategoryFilter = cat }
                                )
                            }
                        }
                    }
                }

                if (groupedByDay.isEmpty()) {
                    item(key = "empty") {
                        val activeFilter = selectedCategoryFilter
                        if (activeFilter != null && monthExpenses.isNotEmpty()) {
                            NornirEmptyState(
                                icon = NornirIcons.expenseCategory(activeFilter),
                                tint = NornirColors.expenseCategoryColor(activeFilter),
                                title = "「${activeFilter.title}」分类暂无记录",
                                subtitle = "切换其他分类或查看本月全部账单。",
                                actionTitle = "查看全部",
                                onAction = { selectedCategoryFilter = null }
                            )
                        } else {
                            NornirEmptyState(
                                icon = Icons.Rounded.CreditCard,
                                tint = NornirColors.SpendAccent,
                                title = "本月还没有账单记录",
                                subtitle = "开启通知自动记账后，微信/支付宝/银行扣款即可静默入账；也可以点右下角扫支付截图或手动记一笔。",
                                actionTitle = "查看免手动配置",
                                onAction = { showAutomationGuide = true }
                            )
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
                                        onClick = { editingExpenseId = item.id }
                                    )
                                    if (idx < group.items.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 60.dp),
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Floating bottom-right action bar
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NornirFloatingCircleButton(
                    icon = Icons.Rounded.DocumentScanner,
                    contentDescription = "选支付截图自动记账",
                    onClick = {
                        screenshotPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )
                NornirFloatingPill(
                    label = "记一笔",
                    icon = Icons.Rounded.Add,
                    tint = NornirColors.SpendAccent,
                    onClick = { showQuickAdd = true }
                )
            }
        }
    }

    if (showQuickAdd) {
        QuickAddExpenseSheet(onDismiss = { showQuickAdd = false })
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
}

@Composable
private fun MonthSummaryCard(
    displayedMonth: YearMonth,
    totalSpent: Double,
    totalIncome: Double,
    monthlyBudget: Double,
    categoryBreakdown: List<Pair<ExpenseCategory, Double>>,
    onShiftMonth: (Int) -> Unit
) {
    val budget = max(100.0, monthlyBudget)
    val ratio by animateFloatAsState(
        targetValue = min(1.0, totalSpent / budget).toFloat(),
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 300f),
        label = "budgetBar"
    )

    NornirCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onShiftMonth(-1) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.ChevronLeft, contentDescription = "上个月", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                DayKeyFormatter.monthTitle(displayedMonth),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            IconButton(onClick = { onShiftMonth(1) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.ChevronRight, contentDescription = "下个月", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            if (totalIncome > 0.0) {
                Text(
                    "收入 ¥${formatMoney(totalIncome)}",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    fontWeight = FontWeight.Medium,
                    color = NornirColors.TrainAccent
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                "¥",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                formatMoney(totalSpent),
                style = MaterialTheme.typography.displaySmall.tabular(),
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            Text(
                "预算 ¥${budget.toInt()}",
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
                .background(NornirColors.SpendAccent.copy(alpha = 0.14f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio)
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(if (totalSpent > budget) NornirColors.Coral else NornirColors.SpendAccent)
            )
        }

        val top5 = categoryBreakdown.take(5)
        if (top5.isNotEmpty()) {
            val maxCat = top5.maxOf { it.second }.coerceAtLeast(1.0)
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                top5.forEach { (cat, amount) ->
                    val barRatio = (amount / maxCat).toFloat().coerceIn(0.05f, 1f)
                    val color = NornirColors.expenseCategoryColor(cat)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            cat.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(52.dp),
                            maxLines = 1
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(color.copy(alpha = 0.10f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(barRatio)
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(color)
                            )
                        }
                        Text(
                            "¥${amount.toInt()}",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpendFilterChip(
    title: String,
    activeColor: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (selected) activeColor else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium.tabular(),
            fontWeight = FontWeight.Medium,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ExpenseRow(
    item: ExpenseRecordEntity,
    onClick: () -> Unit
) {
    val tint = NornirColors.expenseCategoryColor(item.category)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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
                "${item.category.title} · ${item.source.title} · ${DayKeyFormatter.timeString(item.occurredAt)}",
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
}

internal fun formatMoney(value: Double): String = String.format(Locale.US, "%.2f", value)
