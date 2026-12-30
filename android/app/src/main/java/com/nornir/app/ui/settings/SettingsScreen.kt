package com.nornir.app.ui.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import com.nornir.app.BuildConfig
import com.nornir.app.NornirApplication
import com.nornir.app.NornirTab
import com.nornir.app.data.backup.LocalBackupManager
import com.nornir.app.data.local.AIConsentPurpose
import com.nornir.app.data.local.AIProviderPreset
import com.nornir.app.data.prefs.LaunchTabPreference
import com.nornir.app.data.prefs.NornirConfig
import com.nornir.app.data.prefs.SettingsDestination
import com.nornir.app.domain.AICapabilityTestResult
import com.nornir.app.domain.AIVisionClient
import com.nornir.app.domain.AppCurrency
import com.nornir.app.domain.AppLanguage
import com.nornir.app.domain.AssistantConversationStore
import com.nornir.app.domain.DayKeyFormatter
import com.nornir.app.domain.ExpenseParser
import com.nornir.app.domain.L10n
import com.nornir.app.domain.tr
import com.nornir.app.system.NornirLogCategory
import com.nornir.app.system.NornirLogLevel
import com.nornir.app.system.NornirLogStore
import com.nornir.app.system.PaymentNotificationListener
import com.nornir.app.ui.spend.AutomationGuideSheet
import com.nornir.app.ui.theme.NornirCard
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirModalSheet
import com.nornir.app.ui.theme.NornirSettingsIconBadge
import com.nornir.app.ui.theme.rememberSheetBodyScrollBlocker
import com.nornir.app.ui.theme.tabular
import com.nornir.app.ui.train.BodyProfileGoalSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    initialDestination: SettingsDestination? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val scrollBlocker = rememberSheetBodyScrollBlocker()

    val config by app.configStore.configFlow.collectAsState()
    var currentDestination by remember(initialDestination) { mutableStateOf(initialDestination) }
    var showBodyProfileSheet by remember { mutableStateOf(false) }
    var showAutomationGuide by remember { mutableStateOf(false) }
    var logStats by remember { mutableStateOf(NornirLogStore.storageStats()) }
    var calendarAuthNote by remember { mutableStateOf<String?>(null) }
    var isSyncingCalendar by remember { mutableStateOf(false) }
    var healthAuthNote by remember { mutableStateOf<String?>(null) }
    var notifPermissionGranted by remember {
        mutableStateOf(app.autoExpenseNotifier.hasNotificationPermission())
    }
    var didPromptNotifOnce by remember { mutableStateOf(false) }

    val healthAvailable = remember { app.healthConnectManager.isAvailable() }
    val notificationListenerActive = remember(config.autoNotificationBookkeeping) {
        config.autoNotificationBookkeeping && PaymentNotificationListener.isNotificationAccessEnabled(context)
    }

    fun runCalendarBackfill() {
        if (isSyncingCalendar) return
        isSyncingCalendar = true
        scope.launch {
            try {
                val logs = app.database.workoutDao().getAllLogs()
                val sessions = app.database.workoutDao().getAllSessions()
                val result = app.calendarSyncManager.syncAllWorkoutDays(logs, sessions)
                calendarAuthNote = result.statusText
            } finally {
                isSyncingCalendar = false
            }
        }
    }

    val calendarPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.READ_CALENDAR] == true &&
            result[Manifest.permission.WRITE_CALENDAR] == true
        scope.launch { app.configStore.setSyncCalendar(granted) }
        if (granted) {
            runCalendarBackfill()
        } else {
            calendarAuthNote = "未获得日历权限，请在系统设置 → 应用权限中开启日历访问。"
        }
    }

    val healthPermLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        val ok = granted.containsAll(app.healthConnectManager.writeNutritionPermissions)
        scope.launch { app.configStore.setSyncHealthConnect(ok) }
        healthAuthNote = if (ok) {
            "已连接 Health Connect：热量与三大营养素将自动写入。"
        } else {
            "未获得 Health Connect 营养写入权限。"
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifPermissionGranted = granted
    }

    BackHandler(enabled = currentDestination != null) {
        currentDestination = null
        logStats = NornirLogStore.storageStats()
    }

    val headerTitle = when (currentDestination) {
        null -> tr("设置")
        SettingsDestination.AI_CONFIG -> tr("AI 服务配置")
        SettingsDestination.AI_PERMISSIONS -> tr("数据访问权限")
        SettingsDestination.LANGUAGE -> tr("语言")
        SettingsDestination.NAVIGATION -> tr("启动页面与底部导航")
        SettingsDestination.TRAIN_PREFS -> tr("训练偏好")
        SettingsDestination.MEALS_GOAL -> tr("饮食目标")
        SettingsDestination.SPEND_BUDGET -> tr("账单与预算")
        SettingsDestination.DATA_BACKUP -> tr("数据存储与隐私")
        SettingsDestination.DIAGNOSTICS -> tr("诊断日志与分享")
    }

    NornirModalSheet(
        onDismissRequest = onDismiss,
        sheetGesturesEnabled = currentDestination != SettingsDestination.NAVIGATION
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
        ) {
            // Unified Sticky Sheet Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentDestination != null) {
                    IconButton(onClick = {
                        currentDestination = null
                        logStats = NornirLogStore.storageStats()
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回设置")
                    }
                } else {
                    Spacer(Modifier.width(48.dp))
                }
                Text(
                    headerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismiss) {
                    Text(tr("完成"), fontWeight = FontWeight.SemiBold)
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .nestedScroll(scrollBlocker)
            ) {
                when (currentDestination) {
                    null -> SettingsHomeContent(
                        config = config,
                        logUsedKb = logStats.diskUsedKb,
                        healthAvailable = healthAvailable,
                        notificationListenerActive = notificationListenerActive,
                        notifPermissionGranted = notifPermissionGranted,
                        calendarAuthNote = calendarAuthNote,
                        isSyncingCalendar = isSyncingCalendar,
                        healthAuthNote = healthAuthNote,
                        onNavigate = { dest ->
                            if (dest == SettingsDestination.DIAGNOSTICS) {
                                logStats = NornirLogStore.storageStats()
                            }
                            currentDestination = dest
                        },
                        onOpenBodyProfile = { showBodyProfileSheet = true },
                        onOpenAutoBookkeeping = { showAutomationGuide = true },
                        onToggleCalendar = { enabled ->
                            if (enabled) {
                                if (app.calendarSyncManager.hasCalendarPermission()) {
                                    scope.launch { app.configStore.setSyncCalendar(true) }
                                    runCalendarBackfill()
                                } else {
                                    calendarPermLauncher.launch(
                                        arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                                    )
                                }
                            } else {
                                scope.launch { app.configStore.setSyncCalendar(false) }
                                calendarAuthNote = null
                            }
                        },
                        onSyncCalendarNow = { runCalendarBackfill() },
                        onToggleHealth = { enabled ->
                            if (enabled) {
                                scope.launch {
                                    if (app.healthConnectManager.hasWritePermission()) {
                                        app.configStore.setSyncHealthConnect(true)
                                        healthAuthNote = "已连接 Health Connect。"
                                    } else {
                                        healthPermLauncher.launch(app.healthConnectManager.writeNutritionPermissions)
                                    }
                                }
                            } else {
                                scope.launch { app.configStore.setSyncHealthConnect(false) }
                                healthAuthNote = null
                            }
                        },
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionGranted && !didPromptNotifOnce) {
                                didPromptNotifOnce = true
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        }
                                    )
                                }
                            }
                        }
                    )
                    SettingsDestination.AI_CONFIG -> AIConfigSubpage(config = config)
                    SettingsDestination.AI_PERMISSIONS -> AIPermissionsSubpage(config = config)
                    SettingsDestination.LANGUAGE -> LanguageSubpage(config = config)
                    SettingsDestination.NAVIGATION -> NavigationCustomizationSubpage(config = config)
                    SettingsDestination.TRAIN_PREFS -> TrainPrefsSubpage(config = config)
                    SettingsDestination.MEALS_GOAL -> MealsGoalSubpage(config = config)
                    SettingsDestination.SPEND_BUDGET -> SpendBudgetSubpage(config = config)
                    SettingsDestination.DATA_BACKUP -> DataBackupSubpage(config = config)
                    SettingsDestination.DIAGNOSTICS -> DiagnosticLogsSubpage()
                }
            }
        }
    }

    if (showBodyProfileSheet) {
        BodyProfileGoalSheet(
            config = config,
            onDismiss = { showBodyProfileSheet = false }
        )
    }

    if (showAutomationGuide) {
        AutomationGuideSheet(onDismiss = { showAutomationGuide = false })
    }
}

// MARK: - Settings Home (Grouped Material 3 Hub)

@Composable
private fun SettingsHomeContent(
    config: NornirConfig,
    logUsedKb: Int,
    healthAvailable: Boolean,
    notificationListenerActive: Boolean,
    notifPermissionGranted: Boolean,
    calendarAuthNote: String?,
    isSyncingCalendar: Boolean,
    healthAuthNote: String?,
    onNavigate: (SettingsDestination) -> Unit,
    onOpenBodyProfile: () -> Unit,
    onOpenAutoBookkeeping: () -> Unit,
    onToggleCalendar: (Boolean) -> Unit,
    onSyncCalendarNow: () -> Unit,
    onToggleHealth: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val aiSummary = if (config.aiSnapshot.isConfigured) "${config.provider.title} · 已配置" else "未配置"
    val allowedCount = listOf(
        config.assistantScope.allowTrain,
        config.assistantScope.allowBody,
        config.assistantScope.allowMeals,
        config.assistantScope.allowSpend
    ).count { it }
    val bodySummary = run {
        val unitLabel = if (config.bodyWeightUnit == "jin") "斤" else "kg"
        if (config.targetWeightKg > 0.0) {
            val v = if (config.bodyWeightUnit == "jin") config.targetWeightKg * 2.0 else config.targetWeightKg
            String.format(Locale.US, "目标 %.1f %s", v, unitLabel)
        } else {
            unitLabel
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // 1. AI & Intelligent Recognition
        item(key = "sec_ai") {
            SettingsSectionGroup(title = tr("AI 与智能识别")) {
                SettingsNavRow(
                    icon = Icons.Rounded.AutoAwesome,
                    badgeColor = NornirColors.Purple,
                    title = tr("AI 服务配置"),
                    summary = aiSummary,
                    onClick = { onNavigate(SettingsDestination.AI_CONFIG) }
                )
                SettingsRowDivider()
                SettingsNavRow(
                    icon = Icons.Rounded.Shield,
                    badgeColor = NornirColors.Indigo,
                    title = tr("数据访问权限"),
                    summary = "$allowedCount",
                    onClick = { onNavigate(SettingsDestination.AI_PERMISSIONS) }
                )
            }
        }

        // 2. Appearance & Navigation
        item(key = "sec_nav") {
            SettingsSectionGroup(title = tr("外观与导航")) {
                SettingsNavRow(
                    icon = Icons.Rounded.Language,
                    badgeColor = NornirColors.Teal,
                    title = tr("语言"),
                    summary = config.appLanguage.pickerLabel,
                    onClick = { onNavigate(SettingsDestination.LANGUAGE) }
                )
                SettingsRowDivider()
                SettingsNavRow(
                    icon = Icons.Rounded.SpaceDashboard,
                    badgeColor = NornirColors.Sky,
                    title = tr("启动页面与底部导航"),
                    summary = config.navigationPrefs.launchPreference.summaryLabel,
                    onClick = { onNavigate(SettingsDestination.NAVIGATION) }
                )
            }
        }

        // 3. Personal Preferences
        item(key = "sec_prefs") {
            SettingsSectionGroup(title = tr("个人偏好")) {
                SettingsNavRow(
                    icon = Icons.Rounded.FitnessCenter,
                    badgeColor = NornirColors.TrainAccent,
                    title = tr("训练偏好"),
                    summary = "${config.defaultRestSeconds}s · ${config.defaultWeightUnit}",
                    onClick = { onNavigate(SettingsDestination.TRAIN_PREFS) }
                )
                SettingsRowDivider()
                SettingsNavRow(
                    icon = Icons.Rounded.AccessibilityNew,
                    badgeColor = NornirColors.Teal,
                    title = tr("身体档案与目标"),
                    summary = bodySummary,
                    onClick = onOpenBodyProfile
                )
                SettingsRowDivider()
                SettingsNavRow(
                    icon = Icons.Rounded.Restaurant,
                    badgeColor = NornirColors.MealsAccent,
                    title = tr("饮食目标"),
                    summary = "${NumberFormat.getIntegerInstance(Locale.US).format(config.dailyCalorieGoal)} kcal",
                    onClick = { onNavigate(SettingsDestination.MEALS_GOAL) }
                )
                SettingsRowDivider()
                SettingsNavRow(
                    icon = Icons.Rounded.CreditCard,
                    badgeColor = NornirColors.SpendAccent,
                    title = tr("账单与预算"),
                    summary = "${config.currencySymbol}${NumberFormat.getIntegerInstance(Locale.US).format(config.monthlyBudget.toInt())}",
                    onClick = { onNavigate(SettingsDestination.SPEND_BUDGET) }
                )
                SettingsRowDivider()
                SettingsNavRow(
                    icon = Icons.Rounded.Bolt,
                    badgeColor = NornirColors.Amber,
                    title = tr("自动记账"),
                    summary = if (notificationListenerActive) tr("监听中") else tr("去配置"),
                    summaryColor = if (notificationListenerActive) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onOpenAutoBookkeeping
                )
            }
        }

        // 4. System Ecosystem Sync
        item(key = "sec_sync") {
            SettingsSectionGroup(title = "系统联动") {
                SettingsToggleRow(
                    icon = Icons.Rounded.CalendarMonth,
                    badgeColor = NornirColors.Coral,
                    title = "训练同步到系统日历",
                    subtitle = calendarAuthNote ?: "写入「Nornir 健身记录」日历全天摘要",
                    checked = config.syncCalendar,
                    onCheckedChange = onToggleCalendar
                )
                if (config.syncCalendar) {
                    TextButton(
                        onClick = onSyncCalendarNow,
                        enabled = !isSyncingCalendar,
                        modifier = Modifier.padding(start = 52.dp, bottom = 4.dp)
                    ) {
                        if (isSyncingCalendar) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = NornirColors.TrainAccent
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            if (isSyncingCalendar) "正在同步已有训练记录…" else "立即同步已有训练到日历",
                            style = MaterialTheme.typography.labelMedium,
                            color = NornirColors.TrainAccent
                        )
                    }
                }
                if (healthAvailable) {
                    SettingsRowDivider()
                    SettingsToggleRow(
                        icon = Icons.Rounded.Favorite,
                        badgeColor = Color(0xFFEC4899),
                        title = "餐食同步到 Health Connect",
                        subtitle = healthAuthNote ?: "仅写入热量与三大营养素",
                        checked = config.syncHealthConnect,
                        onCheckedChange = onToggleHealth
                    )
                }
                SettingsRowDivider()
                SettingsNavRow(
                    icon = Icons.Rounded.NotificationsActive,
                    badgeColor = NornirColors.MealsAccent,
                    title = "记账结果通知",
                    summary = if (notifPermissionGranted) "已开启" else "去开启",
                    summaryColor = if (notifPermissionGranted) NornirColors.TrainAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onRequestNotificationPermission
                )
            }
        }

        // 5. Data & Privacy
        item(key = "sec_data") {
            SettingsSectionGroup(title = "数据与隐私") {
                SettingsNavRow(
                    icon = Icons.Rounded.Storage,
                    badgeColor = Color(0xFF5C708F),
                    title = "数据存储与备份",
                    summary = "仅本机",
                    onClick = { onNavigate(SettingsDestination.DATA_BACKUP) }
                )
                SettingsRowDivider()
                SettingsNavRow(
                    icon = Icons.Rounded.Description,
                    badgeColor = Color(0xFF6B7280),
                    title = "诊断日志与分享",
                    summary = "$logUsedKb KB",
                    onClick = { onNavigate(SettingsDestination.DIAGNOSTICS) }
                )
                SettingsRowDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NornirSettingsIconBadge(icon = Icons.Rounded.Info, color = Color(0xFF8E8E93))
                    Text(
                        "关于诺伦",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        BuildConfig.VERSION_NAME,
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionGroup(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp)
        )
        NornirCard(contentPadding = PaddingValues(0.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    summary: String,
    summaryColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NornirSettingsIconBadge(icon = icon, color = badgeColor)
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            maxLines = 2
        )
        Text(
            text = summary,
            style = MaterialTheme.typography.bodyMedium.tabular(),
            color = summaryColor,
            textAlign = TextAlign.End
        )
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NornirSettingsIconBadge(icon = icon, color = badgeColor)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 62.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

// MARK: - 1. Startup Tab & Bottom Tab Bar Order Sub-page

@Composable
private fun NavigationCustomizationSubpage(config: NornirConfig) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    val navPrefs = config.navigationPrefs
    var orderedTabs by remember(navPrefs.tabOrder) { mutableStateOf(navPrefs.tabOrder) }
    var draggingTab by remember { mutableStateOf<NornirTab?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    val previewLaunchTab = navPrefs.launchPreference.resolveInitialTab(orderedTabs, navPrefs.lastSelectedTab)
    val rowHeightPx = with(density) { 64.dp.toPx() }

    fun persistOrder(newOrder: List<NornirTab>) {
        val normalized = NornirTab.normalizeOrder(newOrder)
        orderedTabs = normalized
        scope.launch { app.configStore.setTabOrder(normalized) }
    }

    fun swapTabs(fromIdx: Int, toIdx: Int) {
        if (fromIdx !in orderedTabs.indices || toIdx !in orderedTabs.indices || fromIdx == toIdx) return
        val mutable = orderedTabs.toMutableList()
        val item = mutable.removeAt(fromIdx)
        mutable.add(toIdx, item)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        persistOrder(mutable)
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Live Mini Bottom Bar Preview
        item(key = "nav_preview") {
            SettingsSectionGroup(title = "导航预览") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            orderedTabs.forEach { tab ->
                                val isLaunchTarget = tab == previewLaunchTab
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(
                                            if (isLaunchTarget) tab.accentColor.copy(alpha = 0.16f)
                                            else Color.Transparent
                                        )
                                        .padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = null,
                                        tint = if (isLaunchTarget) tab.accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = tab.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isLaunchTarget) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (isLaunchTarget) tab.accentColor else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        "下次打开 App 时将首先展示「${previewLaunchTab.title}」",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // Custom Tab Order (directly below live preview so users see preview update while dragging!)
        item(key = "nav_order") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionGroup(title = "底部导航顺序") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        orderedTabs.forEachIndexed { idx, tab ->
                            val isDragging = draggingTab == tab
                            val offsetY = if (isDragging) dragOffsetY.roundToInt() else 0

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 60.dp)
                                    .zIndex(if (isDragging) 2f else 0f)
                                    .offset { IntOffset(0, offsetY) }
                                    .background(
                                        if (isDragging) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                NornirSettingsIconBadge(icon = tab.icon, color = tab.accentColor)
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        tab.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (idx == 0) {
                                        Text(
                                            "底部首位",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { swapTabs(idx, idx - 1) },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = "上移 ${tab.title}",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                IconButton(
                                    onClick = { swapTabs(idx, idx + 1) },
                                    enabled = idx < orderedTabs.lastIndex,
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "下移 ${tab.title}",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .pointerInput(tab) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    draggingTab = tab
                                                    dragOffsetY = 0f
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDragEnd = {
                                                    draggingTab = null
                                                    dragOffsetY = 0f
                                                },
                                                onDragCancel = {
                                                    draggingTab = null
                                                    dragOffsetY = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY += dragAmount.y
                                                    val currentIndex = orderedTabs.indexOf(tab)
                                                    if (currentIndex >= 0) {
                                                        if (dragOffsetY > rowHeightPx * 0.55f && currentIndex < orderedTabs.lastIndex) {
                                                            swapTabs(currentIndex, currentIndex + 1)
                                                            dragOffsetY -= rowHeightPx
                                                        } else if (dragOffsetY < -rowHeightPx * 0.55f && currentIndex > 0) {
                                                            swapTabs(currentIndex, currentIndex - 1)
                                                            dragOffsetY += rowHeightPx
                                                        }
                                                    }
                                                }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.DragHandle,
                                        contentDescription = "拖动调整 ${tab.title} 顺序",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (idx < orderedTabs.lastIndex) {
                                SettingsRowDivider()
                            }
                        }
                    }
                }
                Text(
                    "拖动右侧手柄或点击上下箭头即可实时调整底栏顺序，不会切换当前浏览页面。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
        }

        // Launch Tab Strategy
        item(key = "nav_launch") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionGroup(title = "启动页面") {
                    LaunchTabPreference.entries.forEachIndexed { idx, option ->
                        val selected = navPrefs.launchPreference == option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch { app.configStore.setLaunchTabPreference(option) }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                option.title,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "已选中",
                                    tint = previewLaunchTab.accentColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (idx < LaunchTabPreference.entries.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                    }
                }
                Text(
                    "选择「跟随底部首位」将自动使用上方排在第一位的标签；选择「记住上次选择」会回到你上次手动切换的页面。仅在冷启动时生效。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
        }

        // Reset Default Order Only
        item(key = "nav_reset") {
            OutlinedButton(
                enabled = orderedTabs != NornirTab.defaultOrder,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    orderedTabs = NornirTab.defaultOrder
                    scope.launch { app.configStore.resetTabOrder() }
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("恢复默认顺序（训练 · 饮食 · 账单）")
            }
        }
    }
}

// MARK: - 2. AI Service Configuration Sub-page

@Composable
private fun AIConfigSubpage(config: NornirConfig) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()

    var baseUrlInput by remember(config.baseUrl) { mutableStateOf(config.baseUrl) }
    var modelNameInput by remember(config.modelName) { mutableStateOf(config.modelName) }
    var visionModelInput by remember(config.visionModelName) { mutableStateOf(config.visionModelName) }
    var apiKeyInput by remember(config.apiKey) { mutableStateOf(config.apiKey) }
    var showApiKey by remember { mutableStateOf(false) }
    var showAdvancedEndpoint by remember(config.provider, config.baseUrl) {
        mutableStateOf(config.provider == AIProviderPreset.CUSTOM || config.baseUrl != config.provider.defaultBaseUrl)
    }
    var isTestingAI by remember { mutableStateOf(false) }
    var capabilityResult by remember { mutableStateOf<AICapabilityTestResult?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        NornirCard {
            Text("AI 服务商", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                AIProviderPreset.entries.forEachIndexed { idx, preset ->
                    val shortTitle = when (preset) {
                        AIProviderPreset.OPENAI -> "OpenAI"
                        AIProviderPreset.DEEPSEEK -> "DeepSeek"
                        AIProviderPreset.DOUBAO -> "豆包"
                        AIProviderPreset.CUSTOM -> "自定义"
                    }
                    SegmentedButton(
                        selected = config.provider == preset,
                        onClick = {
                            capabilityResult = null
                            scope.launch { app.configStore.applyPreset(preset) }
                            baseUrlInput = preset.defaultBaseUrl
                            modelNameInput = preset.defaultModelName
                            visionModelInput = ""
                            if (preset == AIProviderPreset.CUSTOM) showAdvancedEndpoint = true
                        },
                        shape = SegmentedButtonDefaults.itemShape(idx, AIProviderPreset.entries.size),
                        icon = {},
                        label = { Text(shortTitle, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = {
                    apiKeyInput = it
                    app.configStore.setApiKey(it, config.provider, baseUrlInput)
                },
                label = { Text("API Key（按服务商隔离 · 硬件 Keystore 加密）") },
                singleLine = true,
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showApiKey = !showApiKey }) {
                        Icon(
                            if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showApiKey) "隐藏 Key" else "显示 Key"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = modelNameInput,
                onValueChange = {
                    modelNameInput = it
                    scope.launch { app.configStore.setModelName(it) }
                },
                label = { Text(config.provider.modelPlaceholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = visionModelInput,
                onValueChange = {
                    visionModelInput = it
                    scope.launch { app.configStore.setVisionModelName(it) }
                },
                label = { Text("识图专用模型（可选，留空复用上方模型）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showAdvancedEndpoint = !showAdvancedEndpoint }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "高级接口地址（Base URL）",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    if (showAdvancedEndpoint) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (showAdvancedEndpoint) {
                OutlinedTextField(
                    value = baseUrlInput,
                    onValueChange = {
                        baseUrlInput = it
                        scope.launch { app.configStore.setBaseUrl(it) }
                    },
                    label = { Text("API Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "${config.provider.setupHint} 密钥按服务商与地址独立通过 Android Keystore 硬件加密保存于本机（不纳入云备份），不经过任何开发者中转服务器。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        NornirCard {
            Text("连通性检测", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                enabled = !isTestingAI && config.aiSnapshot.isConfigured,
                onClick = {
                    scope.launch {
                        isTestingAI = true
                        capabilityResult = null
                        capabilityResult = AIVisionClient.testCapabilities(app.configStore.currentConfig().aiSnapshot)
                        isTestingAI = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isTestingAI) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text("测试对话、工具调用与识图")
            }

            capabilityResult?.let { res ->
                Spacer(Modifier.height(10.dp))
                Text(
                    "${if (res.textOk) "✓" else "⚠"} 文本对话：${res.textDetail}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (res.textOk) NornirColors.TrainAccent else NornirColors.Coral
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "${if (res.toolsOk) "✓" else "⚠"} 工具调用：${res.toolsDetail}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (res.toolsOk) NornirColors.TrainAccent else NornirColors.Amber
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "${if (res.visionOk) "✓" else "⚠"} 视觉识图：${res.visionDetail}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (res.visionOk) NornirColors.TrainAccent else NornirColors.Coral
                )
            }
        }
    }
}

// MARK: - 3. AI Data Permissions Sub-page

@Composable
private fun AIPermissionsSubpage(config: NornirConfig) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        NornirCard {
            Text("AI 助手可访问模块", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            PermissionToggleRow("训练、周计划与模板", config.assistantScope.allowTrain) {
                scope.launch { app.configStore.setAssistantScope(allowTrain = it) }
            }
            PermissionToggleRow("体重、体脂与围度", config.assistantScope.allowBody) {
                scope.launch { app.configStore.setAssistantScope(allowBody = it) }
            }
            PermissionToggleRow("饮食与热量记录", config.assistantScope.allowMeals) {
                scope.launch { app.configStore.setAssistantScope(allowMeals = it) }
            }
            PermissionToggleRow("账单与收支统计", config.assistantScope.allowSpend) {
                scope.launch { app.configStore.setAssistantScope(allowSpend = it) }
            }
        }

        NornirCard {
            Text(
                "当前服务商授权（${config.provider.title} · ${config.aiSnapshot.displayHost}）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            AIConsentPurpose.entries.forEach { purpose ->
                PermissionToggleRow(purpose.title, config.hasAcceptedConsent(purpose)) {
                    scope.launch { app.configStore.setConsent(purpose, it) }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = {
                    scope.launch {
                        app.configStore.revokeAllConsentsForActiveProvider()
                        statusMessage = "已重置当前服务商的全部上传授权。"
                    }
                }) {
                    Text("重置当前服务商授权", color = NornirColors.Coral)
                }
                TextButton(onClick = { showClearConfirm = true }) {
                    Text("清除对话记录", color = NornirColors.Coral)
                }
            }
        }

        statusMessage?.let { msg ->
            Text(
                msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清除本机 AI 对话记录？") },
            text = { Text("仅清除 AI 聊天窗口里的历史消息，已保存的训练、饮食、身体和账单数据不会被删除。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    AssistantConversationStore.clearConversation()
                    statusMessage = "已清除本机 AI 对话记录，业务数据不受影响。"
                }) { Text("清除对话记录", color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }
}

// MARK: - 4. Train Preferences Sub-page

@Composable
private fun TrainPrefsSubpage(config: NornirConfig) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val restPresets = listOf(60, 90, 120, 150, 180)
    val unitPresets = listOf("kg" to "千克 (kg)", "lb" to "磅 (lb)")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        NornirCard {
            Text("默认组间休息时间", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                restPresets.forEachIndexed { idx, sec ->
                    SegmentedButton(
                        selected = config.defaultRestSeconds == sec,
                        onClick = { scope.launch { app.configStore.setDefaultRestSeconds(sec) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, restPresets.size),
                        icon = {},
                        label = { Text("${sec}s", style = MaterialTheme.typography.labelSmall.tabular()) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "完成一组力量训练后，组间休息计时条将默认按该时长倒计时，训练中仍可随时快捷增减。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        NornirCard {
            Text("新建力量器械默认单位", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                unitPresets.forEachIndexed { idx, (code, label) ->
                    SegmentedButton(
                        selected = config.defaultWeightUnit == code,
                        onClick = { scope.launch { app.configStore.setDefaultWeightUnit(code) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, unitPresets.size),
                        icon = {},
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "仅用于新增自定义力量器械时的默认单位，历史训练记录与热身/有氧/拉伸计时项目保持原单位不变。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// MARK: - 5. Meals Goal Sub-page

@Composable
private fun MealsGoalSubpage(config: NornirConfig) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        NornirCard {
            Text("每日营养目标", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))

            GoalStepperRow(
                label = "每日热量目标",
                valueText = "${config.dailyCalorieGoal} kcal",
                onDecrease = { scope.launch { app.configStore.setDailyCalorieGoal(config.dailyCalorieGoal - 100) } },
                onIncrease = { scope.launch { app.configStore.setDailyCalorieGoal(config.dailyCalorieGoal + 100) } }
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)

            GoalStepperRow(
                label = "每日蛋白质目标",
                valueText = "${config.dailyProteinGoal} g",
                onDecrease = { scope.launch { app.configStore.setDailyProteinGoal(config.dailyProteinGoal - 10) } },
                onIncrease = { scope.launch { app.configStore.setDailyProteinGoal(config.dailyProteinGoal + 10) } }
            )
        }

        NornirCard {
            Text("训练与饮食联动", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("运动消耗计入饮食预算", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "开启后，当日训练消耗的热量（有氧与力量估算）会自动折算进饮食可摄入额度，并在饮食页同步显示运动消耗与净摄入热量。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = config.includeWorkoutCaloriesInBudget,
                    onCheckedChange = { enabled ->
                        scope.launch { app.configStore.setIncludeWorkoutCaloriesInBudget(enabled) }
                    }
                )
            }
        }
    }
}

// MARK: - 2.5 Language Settings Sub-page (zh-Hans / zh-Hant / English / 日本語)

@Composable
private fun LanguageSubpage(config: NornirConfig) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        NornirCard {
            Text(tr("应用语言"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            AppLanguage.entries.forEachIndexed { idx, lang ->
                val selected = config.appLanguage == lang
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            scope.launch { app.configStore.setAppLanguage(lang, context) }
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = lang.pickerLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    if (selected) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            tint = NornirColors.TrainAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                if (idx < AppLanguage.entries.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                tr("切换语言后立即生效，器械名称、界面与 AI 回复语言将自动同步。"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// MARK: - 6. Spend Budget & CSV Import Sub-page

@Composable
private fun SpendBudgetSubpage(config: NornirConfig) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var budgetInput by remember(config.monthlyBudget) { mutableStateOf(config.monthlyBudget.toInt().toString()) }
    var importStatus by remember { mutableStateOf<String?>(null) }

    val csvImporterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null) {
                importStatus = "读取 CSV 账单文件失败。"
                return@launch
            }
            val text = ExpenseParser.decodeCsvBytes(bytes)
            val parsedItems = ExpenseParser.parseBillCSV(text)
            var added = 0
            var skipped = 0
            for (item in parsedItems) {
                val outcome = ExpenseParser.saveParsedExpense(item, app.database.expenseDao())
                if (outcome.isDuplicate) skipped++ else added++
            }
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            importStatus = "导入完成：新增 $added 笔，去重跳过 $skipped 笔。"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        NornirCard {
            Text(tr("货币单位"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppCurrency.entries.forEach { curr ->
                    val selected = config.appCurrency == curr
                    Surface(
                        shape = CircleShape,
                        color = if (selected) NornirColors.SpendFilledAccent else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                scope.launch { app.configStore.setAppCurrency(curr) }
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                    ) {
                        Text(
                            text = curr.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        NornirCard {
            Text(tr("月度预算"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = budgetInput,
                onValueChange = { raw ->
                    budgetInput = raw
                    raw.toDoubleOrNull()?.let { v ->
                        if (v >= 100.0) scope.launch { app.configStore.setMonthlyBudget(v) }
                    }
                },
                label = { Text("${tr("月度预算")} (${config.currencySymbol})") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                tr("用于账单首页月度总览的预算进度条提醒。"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        NornirCard {
            Text("历史账单导入", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    csvImporterLauncher.launch(arrayOf("text/*", "application/csv", "application/octet-stream"))
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("导入微信 / 支付宝账单 CSV")
            }
            if (importStatus != null) {
                Spacer(Modifier.height(8.dp))
                Text(importStatus.orEmpty(), style = MaterialTheme.typography.labelSmall, color = NornirColors.TrainAccent)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "支持直接选择微信支付或支付宝导出的 CSV 账单文件，导入时自动去重并保留商户分类记忆。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// MARK: - 7. Data Storage & Backup Sub-page

@Composable
private fun DataBackupSubpage(config: NornirConfig) {
    val context = LocalContext.current
    val app = remember(context) { NornirApplication.from(context) }
    val scope = rememberCoroutineScope()
    var backupStatus by remember { mutableStateOf<String?>(null) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    LocalBackupManager.exportToStream(app.database, stream)
                }
            }.onSuccess { payload ->
                if (payload != null) {
                    backupStatus = "备份导出成功：训练 ${payload.workouts.size} 组、餐食 ${payload.meals.size} 条、账单 ${payload.expenses.size} 笔（不含 API Key）。"
                }
            }.onFailure {
                backupStatus = "导出失败：${it.message}"
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    LocalBackupManager.importFromStream(app.database, stream)
                }
            }.onSuccess { summary ->
                if (summary != null) {
                    backupStatus = "恢复完成：合并训练 ${summary.workoutsCount} 组、餐食 ${summary.mealsCount} 条、账单 ${summary.expensesCount} 笔。"
                }
            }.onFailure {
                backupStatus = "恢复失败，请确认选择的是 Nornir 导出的 JSON 备份文件。"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        NornirCard {
            Text("本机数据与换机备份", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text("个人数据存储", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text("本机 SQLite (Room)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text("器械库更新", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text("随 App 版本本地增量更新", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text("当前 AI 直连地址", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(config.aiSnapshot.displayHost, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val fileName = "nornir-backup-${DayKeyFormatter.dayKey(LocalDate.now())}.json"
                        exportBackupLauncher.launch(fileName)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("导出备份")
                }
                OutlinedButton(
                    onClick = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("导入恢复")
                }
            }

            if (backupStatus != null) {
                Spacer(Modifier.height(8.dp))
                Text(backupStatus.orEmpty(), style = MaterialTheme.typography.labelSmall, color = NornirColors.TrainAccent)
            }
        }

        NornirCard {
            Text("隐私说明", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "你的全部账单、餐食、身体与健身记录默认仅保存在本机私有存储内。未配置任何 AI Key 时，训练、周计划、身体趋势、手动/扫码记餐与离线记账均可完整使用。\n\n当你主动触发 AI 助手或 AI 拍照识别时，仅完成该请求所需的消息或图片会由本机直连你配置的第三方 AI 服务商（当前：${config.aiSnapshot.displayHost}），不经过任何开发者服务器。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// MARK: - 8. Diagnostic Logs Sub-page

@Composable
private fun DiagnosticLogsSubpage() {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(NornirLogStore.recentEntries()) }
    var stats by remember { mutableStateOf(NornirLogStore.storageStats()) }
    var selectedCategory by remember { mutableStateOf<NornirLogCategory?>(null) }
    var errorsOnly by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    fun refresh() {
        copiedFeedback = false
        stats = NornirLogStore.storageStats()
        entries = NornirLogStore.recentEntries()
    }

    val filtered = remember(entries, selectedCategory, errorsOnly) {
        entries.asReversed().filter { e ->
            (!errorsOnly || e.level.priority >= NornirLogLevel.WARNING.priority) &&
                (selectedCategory == null || e.category == selectedCategory)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "budget") {
            NornirCard {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("磁盘占用（双文件循环上限）", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text("${stats.diskUsedKb} KB / ${stats.diskLimitKb} KB", style = MaterialTheme.typography.labelLarge.tabular(), fontWeight = FontWeight.SemiBold, color = NornirColors.TrainAccent)
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (stats.diskBytesUsed.toFloat() / stats.diskBytesLimit.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f) },
                    color = NornirColors.TrainAccent,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("内存环形缓冲", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text("${stats.memoryEntryCount} / ${stats.memoryEntryLimit} 条", style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconButton(onClick = { refresh() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新日志", modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "日志存于应用 cache 目录，单文件 256 KB 自动轮转覆盖（硬盘总上限 512 KB），7 天自动清理，导出前自动脱敏 API Key 与图片数据。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        val intent = NornirLogStore.buildShareIntent(context)
                        if (intent != null) {
                            context.startActivity(Intent.createChooser(intent, "分享 Nornir 诊断日志"))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NornirColors.TrainFilledAccent),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("一键分享诊断日志文件", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val text = filtered.take(60).joinToString("\n") { it.formattedLine }.ifEmpty { "（当前无匹配日志）" }
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Nornir Logs", text))
                            copiedFeedback = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (copiedFeedback) "已复制 ✓" else "复制日志")
                    }
                    OutlinedButton(
                        onClick = { showClearConfirm = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = NornirColors.Coral),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("清空日志")
                    }
                }
            }
        }

        item(key = "filter") {
            NornirCard {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("仅看警告与错误", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = errorsOnly, onCheckedChange = { errorsOnly = it })
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val chips: List<Pair<String, NornirLogCategory?>> = listOf("全部" to null) + NornirLogCategory.entries.map { it.title to it }
                    chips.forEach { (label, cat) ->
                        val active = selectedCategory == cat
                        Surface(
                            color = if (active) NornirColors.TrainFilledAccent else MaterialTheme.colorScheme.surfaceVariant,
                            shape = CircleShape,
                            modifier = Modifier.clip(CircleShape).clickable { selectedCategory = cat }
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty") {
                Text("当前筛选条件下暂无日志记录。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
        } else {
            items(filtered.take(150), key = { it.id }) { entry ->
                val lvlColor = when (entry.level) {
                    NornirLogLevel.ERROR -> NornirColors.Coral
                    NornirLogLevel.WARNING -> NornirColors.Amber
                    NornirLogLevel.INFO -> NornirColors.TrainAccent
                    NornirLogLevel.DEBUG -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                NornirCard(contentPadding = PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(7.dp).background(lvlColor, CircleShape))
                        Text(entry.category.title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(entry.level.tag, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = lvlColor)
                        Spacer(Modifier.weight(1f))
                        Text(NornirLogStore.formatTimestamp(entry.timestampMs).takeLast(12), style = MaterialTheme.typography.labelSmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(4.dp))
                    SelectionContainer {
                        Text(entry.message, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空全部诊断日志？") },
            text = { Text("将清空内存缓冲并删除磁盘上的全部日志文件，释放至 0 KB。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    NornirLogStore.clearAllLogs()
                    refresh()
                }) { Text("立即清空", color = NornirColors.Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun PermissionToggleRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun GoalStepperRow(
    label: String,
    valueText: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                valueText,
                style = MaterialTheme.typography.labelLarge.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        FilledTonalIconButton(onClick = onDecrease, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.Remove, contentDescription = "减少", modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton(onClick = onIncrease, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.Add, contentDescription = "增加", modifier = Modifier.size(18.dp))
        }
    }
}
