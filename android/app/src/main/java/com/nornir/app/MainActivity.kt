package com.nornir.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.nornir.app.data.prefs.SettingsDestination
import com.nornir.app.ui.assistant.AIAssistantSheet
import com.nornir.app.ui.meals.MealsScreen
import com.nornir.app.ui.settings.SettingsSheet
import com.nornir.app.ui.spend.SpendScreen
import com.nornir.app.ui.theme.NornirColors
import com.nornir.app.ui.theme.NornirTheme
import com.nornir.app.ui.train.TrainScreen
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class NornirTab(
    val rawValue: String,
    val title: String,
    val icon: ImageVector
) {
    TRAIN("train", "训练", Icons.Rounded.FitnessCenter),
    MEALS("meals", "饮食", Icons.Rounded.Restaurant),
    SPEND("spend", "账单", Icons.Rounded.CreditCard);

    val accentColor: Color
        get() = when (this) {
            TRAIN -> NornirColors.TrainAccent
            MEALS -> NornirColors.MealsAccent
            SPEND -> NornirColors.SpendAccent
        }

    companion object {
        val defaultOrder: List<NornirTab> = listOf(TRAIN, MEALS, SPEND)

        fun fromRaw(raw: String?): NornirTab? =
            entries.firstOrNull { it.rawValue == raw?.trim() }

        fun normalizeOrder(tabs: List<NornirTab>): List<NornirTab> {
            val result = mutableListOf<NornirTab>()
            val seen = mutableSetOf<NornirTab>()
            for (tab in tabs) {
                if (seen.add(tab)) result.add(tab)
            }
            for (tab in defaultOrder) {
                if (seen.add(tab)) result.add(tab)
            }
            return result
        }

        fun parseOrder(raw: String?): List<NornirTab> {
            if (raw.isNullOrBlank()) return defaultOrder
            val parsed = raw.split(",").mapNotNull { fromRaw(it) }
            return normalizeOrder(parsed)
        }

        fun serializeOrder(tabs: List<NornirTab>): String =
            normalizeOrder(tabs).joinToString(",") { it.rawValue }
    }
}

class MainActivity : ComponentActivity() {
    private var activeTab by mutableStateOf<NornirTab?>(null)
    private var hasResolvedInitialTab = false
    private var sharedDate by mutableStateOf(LocalDate.now())
    private var showSettings by mutableStateOf(false)
    private var settingsInitialDestination by mutableStateOf<SettingsDestination?>(null)
    private var showAIAssistant by mutableStateOf(false)

    private var incomingScreenshotUri by mutableStateOf<Uri?>(null)
    private var incomingSharedText by mutableStateOf<String?>(null)
    private var pendingScreenshotPicker by mutableStateOf(false)
    private var pendingQuickTrain by mutableStateOf(false)
    private var pendingQuickMeal by mutableStateOf(false)
    private var pendingQuickSpend by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Restore active tab & date across configuration changes (higher priority than launch pref)
        savedInstanceState?.getString(STATE_ACTIVE_TAB)?.let { saved ->
            NornirTab.fromRaw(saved)?.let {
                activeTab = it
                hasResolvedInitialTab = true
            }
        }
        savedInstanceState?.getString(STATE_SHARED_DATE)?.let { raw ->
            runCatching { LocalDate.parse(raw) }.getOrNull()?.let { sharedDate = it }
        }

        handleIncomingIntent(intent)

        setContent {
            val app = remember { NornirApplication.from(this) }
            val scope = rememberCoroutineScope()
            val navPrefs by app.configStore.navigationPrefsFlow.collectAsState(initial = null)

            // Resolve cold-start launch preference exactly once after real DataStore prefs arrive
            LaunchedEffect(navPrefs) {
                val prefs = navPrefs ?: return@LaunchedEffect
                if (!hasResolvedInitialTab) {
                    activeTab = prefs.effectiveLaunchTab
                    hasResolvedInitialTab = true
                }
            }

            val currentTab = activeTab
            val accent = currentTab?.accentColor ?: NornirColors.TrainAccent

            NornirTheme(accentColor = accent) {
                if (currentTab == null) {
                    // Brief themed canvas (~2-5ms) until DataStore emits real launch preference; zero tab flash
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {}
                } else {
                    val orderedTabs = navPrefs?.tabOrder ?: NornirTab.defaultOrder

                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        bottomBar = {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                orderedTabs.forEach { tab ->
                                    key(tab.rawValue) {
                                        val selected = currentTab == tab
                                        NavigationBarItem(
                                            selected = selected,
                                            onClick = {
                                                activeTab = tab
                                                hasResolvedInitialTab = true
                                                scope.launch { app.configStore.recordManualTabSelection(tab) }
                                            },
                                            icon = { Icon(tab.icon, contentDescription = tab.title) },
                                            label = { Text(tab.title) },
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = accent,
                                                selectedTextColor = accent,
                                                indicatorColor = accent.copy(alpha = 0.14f)
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = innerPadding.calculateBottomPadding())
                        ) {
                            when (currentTab) {
                                NornirTab.TRAIN -> TrainScreen(
                                    selectedDate = sharedDate,
                                    onSelectDate = { sharedDate = it },
                                    onOpenAssistant = { showAIAssistant = true },
                                    onOpenSettings = { openSettings(null) },
                                    onOpenAISettings = { openSettings(SettingsDestination.AI_CONFIG) },
                                    pendingQuickLog = pendingQuickTrain,
                                    onConsumeQuickLog = { pendingQuickTrain = false }
                                )
                                NornirTab.MEALS -> MealsScreen(
                                    selectedDate = sharedDate,
                                    onSelectDate = { sharedDate = it },
                                    onOpenAssistant = { showAIAssistant = true },
                                    onOpenSettings = { openSettings(null) },
                                    onOpenAISettings = { openSettings(SettingsDestination.AI_CONFIG) },
                                    onOpenMealsGoal = { openSettings(SettingsDestination.MEALS_GOAL) },
                                    pendingQuickCamera = pendingQuickMeal,
                                    onConsumeQuickCamera = { pendingQuickMeal = false }
                                )
                                NornirTab.SPEND -> SpendScreen(
                                    selectedDate = sharedDate,
                                    onOpenAssistant = { showAIAssistant = true },
                                    onOpenSettings = { openSettings(null) },
                                    onOpenBudgetSettings = { openSettings(SettingsDestination.SPEND_BUDGET) },
                                    incomingScreenshotUri = incomingScreenshotUri,
                                    onConsumeIncomingScreenshot = { incomingScreenshotUri = null },
                                    incomingSharedText = incomingSharedText,
                                    onConsumeIncomingText = { incomingSharedText = null },
                                    pendingScreenshotPicker = pendingScreenshotPicker,
                                    onConsumeScreenshotPicker = { pendingScreenshotPicker = false },
                                    pendingQuickAdd = pendingQuickSpend,
                                    onConsumeQuickAdd = { pendingQuickSpend = false }
                                )
                            }
                        }

                        if (showSettings) {
                            SettingsSheet(
                                initialDestination = settingsInitialDestination,
                                onDismiss = {
                                    showSettings = false
                                    settingsInitialDestination = null
                                }
                            )
                        }

                        if (showAIAssistant) {
                            AIAssistantSheet(
                                activeTab = currentTab,
                                selectedDate = sharedDate,
                                onJumpToTarget = { tab, date ->
                                    // Assistant jump does NOT overwrite manual lastSelectedTab
                                    activeTab = tab
                                    hasResolvedInitialTab = true
                                    if (date != null) sharedDate = date
                                },
                                onOpenSettings = { openSettings(SettingsDestination.AI_CONFIG) },
                                onDismiss = { showAIAssistant = false }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        activeTab?.let { outState.putString(STATE_ACTIVE_TAB, it.rawValue) }
        outState.putString(STATE_SHARED_DATE, sharedDate.toString())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun openSettings(destination: SettingsDestination?) {
        settingsInitialDestination = destination
        showSettings = true
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val widgetTarget = intent.getStringExtra(com.nornir.app.widget.NornirAppWidgetProvider.EXTRA_WIDGET_TARGET)
        if (!widgetTarget.isNullOrBlank()) {
            sharedDate = LocalDate.now()
            when (widgetTarget) {
                "meals" -> {
                    activeTab = NornirTab.MEALS
                    hasResolvedInitialTab = true
                }
                "train_active" -> {
                    activeTab = NornirTab.TRAIN
                    hasResolvedInitialTab = true
                    pendingQuickTrain = true
                }
                "train" -> {
                    activeTab = NornirTab.TRAIN
                    hasResolvedInitialTab = true
                }
            }
            return
        }
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val type = intent.type.orEmpty()
                if (type.startsWith("image/")) {
                    val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    if (uri != null) {
                        activeTab = NornirTab.SPEND
                        hasResolvedInitialTab = true
                        incomingScreenshotUri = uri
                    }
                } else if (type == "text/plain") {
                    val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (!text.isNullOrBlank()) {
                        activeTab = NornirTab.SPEND
                        hasResolvedInitialTab = true
                        incomingSharedText = text
                    }
                }
            }
            ACTION_SCREENSHOT_OCR -> {
                activeTab = NornirTab.SPEND
                hasResolvedInitialTab = true
                pendingScreenshotPicker = true
            }
            ACTION_QUICK_TRAIN -> {
                activeTab = NornirTab.TRAIN
                hasResolvedInitialTab = true
                pendingQuickTrain = true
            }
            ACTION_QUICK_MEAL -> {
                activeTab = NornirTab.MEALS
                hasResolvedInitialTab = true
                pendingQuickMeal = true
            }
            ACTION_QUICK_SPEND -> {
                activeTab = NornirTab.SPEND
                hasResolvedInitialTab = true
                pendingQuickSpend = true
            }
            ACTION_OPEN_SPEND -> {
                activeTab = NornirTab.SPEND
                hasResolvedInitialTab = true
            }
        }
    }

    companion object {
        private const val STATE_ACTIVE_TAB = "nornir.state.activeTab"
        private const val STATE_SHARED_DATE = "nornir.state.sharedDate"

        const val ACTION_SCREENSHOT_OCR = "com.nornir.app.ACTION_SCREENSHOT_OCR"
        const val ACTION_QUICK_TRAIN = "com.nornir.app.ACTION_QUICK_TRAIN"
        const val ACTION_QUICK_MEAL = "com.nornir.app.ACTION_QUICK_MEAL"
        const val ACTION_QUICK_SPEND = "com.nornir.app.ACTION_QUICK_SPEND"
        const val ACTION_OPEN_SPEND = "com.nornir.app.ACTION_OPEN_SPEND"
    }
}
