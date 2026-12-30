package com.nornir.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nornir.app.NornirTab
import com.nornir.app.data.local.AIConsentPurpose
import com.nornir.app.data.local.AIProviderPreset
import com.nornir.app.data.local.BodySex
import com.nornir.app.domain.AppCurrency
import com.nornir.app.domain.AppLanguage
import com.nornir.app.domain.L10n
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.net.URI
import java.util.Locale

private val Context.nornirDataStore: DataStore<Preferences> by preferencesDataStore(name = "nornir_settings")

enum class LaunchTabPreference(
    val rawValue: String
) {
    FIRST("first"),
    LAST("last"),
    TRAIN("train"),
    MEALS("meals"),
    SPEND("spend");

    val title: String
        get() = when (this) {
            FIRST -> L10n.t("跟随底部首位")
            LAST -> L10n.t("记住上次选择")
            TRAIN -> L10n.t("训练")
            MEALS -> L10n.t("饮食")
            SPEND -> L10n.t("账单")
        }

    val summaryLabel: String
        get() = title

    fun resolveInitialTab(tabOrder: List<NornirTab>, lastSelectedTab: NornirTab?): NornirTab {
        val normalized = NornirTab.normalizeOrder(tabOrder)
        return when (this) {
            FIRST -> normalized.firstOrNull() ?: NornirTab.TRAIN
            LAST -> lastSelectedTab ?: normalized.firstOrNull() ?: NornirTab.TRAIN
            TRAIN -> NornirTab.TRAIN
            MEALS -> NornirTab.MEALS
            SPEND -> NornirTab.SPEND
        }
    }

    companion object {
        fun fromRaw(raw: String?): LaunchTabPreference =
            entries.firstOrNull { it.rawValue == raw } ?: FIRST
    }
}

enum class SettingsDestination {
    AI_CONFIG,
    AI_PERMISSIONS,
    LANGUAGE,
    NAVIGATION,
    TRAIN_PREFS,
    MEALS_GOAL,
    SPEND_BUDGET,
    DATA_BACKUP,
    DIAGNOSTICS
}

data class NavigationPreferences(
    val tabOrder: List<NornirTab> = NornirTab.defaultOrder,
    val launchPreference: LaunchTabPreference = LaunchTabPreference.FIRST,
    val lastSelectedTab: NornirTab? = null
) {
    val effectiveLaunchTab: NornirTab
        get() = launchPreference.resolveInitialTab(tabOrder, lastSelectedTab)

    val isDefaultOrder: Boolean
        get() = tabOrder == NornirTab.defaultOrder
}

data class AIAssistantDataScope(
    val allowTrain: Boolean = true,
    val allowBody: Boolean = true,
    val allowMeals: Boolean = true,
    val allowSpend: Boolean = true
) {
    val allowedSummary: String
        get() = buildList {
            if (allowTrain) add("训练与周计划")
            if (allowBody) add("身体数据")
            if (allowMeals) add("饮食")
            if (allowSpend) add("账单")
        }.ifEmpty { listOf("无") }.joinToString("、")
}

data class AIConfigurationSnapshot(
    val provider: AIProviderPreset,
    val baseUrl: String,
    val modelName: String,
    val apiKey: String,
    val visionModelName: String = ""
) {
    val effectiveVisionModelName: String
        get() = visionModelName.trim().ifEmpty { modelName }

    fun forVision(): AIConfigurationSnapshot = copy(modelName = effectiveVisionModelName)

    val isConfigured: Boolean
        get() = apiKey.trim().isNotEmpty() &&
            baseUrl.trim().isNotEmpty() &&
            modelName.trim().isNotEmpty()

    val displayHost: String
        get() = ConfigStore.normalizedHost(baseUrl)
}

data class NornirConfig(
    val provider: AIProviderPreset = AIProviderPreset.OPENAI,
    val baseUrl: String = AIProviderPreset.OPENAI.defaultBaseUrl,
    val modelName: String = AIProviderPreset.OPENAI.defaultModelName,
    val visionModelName: String = "",
    val apiKey: String = "",
    val hasAcceptedAIPrivacyConsent: Boolean = false,
    val acceptedConsentPurposes: Set<AIConsentPurpose> = emptySet(),
    val assistantScope: AIAssistantDataScope = AIAssistantDataScope(),
    val dailyCalorieGoal: Int = 2100,
    val dailyProteinGoal: Int = 130,
    val includeWorkoutCaloriesInBudget: Boolean = false,
    val monthlyBudget: Double = 5000.0,
    val syncCalendar: Boolean = false,
    val syncHealthConnect: Boolean = false,
    val defaultWeightUnit: String = "kg",
    val defaultRestSeconds: Int = 90,
    val bodySex: BodySex = BodySex.MALE,
    val bodyHeightCm: Double = 175.0,
    val targetWeightKg: Double = 0.0,
    val bodyWeightUnit: String = "kg",
    val autoNotificationBookkeeping: Boolean = false,
    val hasAcceptedNotificationDisclosure: Boolean = false,
    val monitoredPackages: Set<String> = ConfigStore.DEFAULT_MONITORED_PACKAGES,
    val navigationPrefs: NavigationPreferences = NavigationPreferences(),
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val appCurrency: AppCurrency = AppCurrency.AUTO
) {
    val resolvedLanguage: AppLanguage get() = appLanguage.resolved()
    val currencySymbol: String get() = appCurrency.resolvedSymbol(resolvedLanguage)
    val aiSnapshot: AIConfigurationSnapshot
        get() = AIConfigurationSnapshot(
            provider = provider,
            baseUrl = baseUrl.trim(),
            modelName = modelName.trim(),
            apiKey = apiKey.trim(),
            visionModelName = visionModelName.trim()
        )

    fun hasAcceptedConsent(purpose: AIConsentPurpose): Boolean = purpose in acceptedConsentPurposes
}

class ConfigStore(context: Context) {
    private val dataStore = context.applicationContext.nornirDataStore
    private val keyStore = SecureKeyStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val keyStoreVersionFlow = MutableStateFlow(0)

    private fun buildConfig(prefs: Preferences): NornirConfig {
        val rawProvider = prefs[KEY_PROVIDER]
        val preset = AIProviderPreset.fromRaw(rawProvider)
        val baseUrl = prefs[KEY_BASE_URL] ?: preset.defaultBaseUrl
        val modelName = prefs[KEY_MODEL_NAME] ?: preset.defaultModelName
        val visionModelName = prefs[KEY_VISION_MODEL_NAME] ?: ""

        // Isolated per-(provider, host) Keystore lookup with one-time legacy migration for existing users
        val scopedAccount = keychainAccount(preset, baseUrl)
        var apiKey = keyStore.load(scopedAccount)
        if (apiKey.isEmpty() && rawProvider != null) {
            val legacyKey = keyStore.load(LEGACY_API_KEY_ACCOUNT)
            if (legacyKey.isNotEmpty()) {
                keyStore.save(scopedAccount, legacyKey)
                keyStore.save(LEGACY_API_KEY_ACCOUNT, "")
                apiKey = legacyKey
            }
        }

        val legacyPhotoConsent = rawProvider != null && (prefs[KEY_PRIVACY_ACCEPTED] == true)
        val acceptedPurposes = AIConsentPurpose.entries.filter { purpose ->
            val scopedKey = consentPrefKey(purpose, preset, baseUrl)
            prefs[scopedKey] ?: (legacyPhotoConsent && (purpose == AIConsentPurpose.MEAL_PHOTO || purpose == AIConsentPurpose.BODY_FAT_PHOTO))
        }.toSet()

        val lang = AppLanguage.fromRaw(prefs[KEY_APP_LANGUAGE])
        val curr = AppCurrency.fromRaw(prefs[KEY_APP_CURRENCY])
        L10n.update(language = lang, currency = curr)

        return NornirConfig(
            provider = preset,
            baseUrl = baseUrl,
            modelName = modelName,
            visionModelName = visionModelName,
            apiKey = apiKey,
            hasAcceptedAIPrivacyConsent = AIConsentPurpose.MEAL_PHOTO in acceptedPurposes,
            acceptedConsentPurposes = acceptedPurposes,
            assistantScope = AIAssistantDataScope(
                allowTrain = prefs[KEY_SCOPE_TRAIN] ?: true,
                allowBody = prefs[KEY_SCOPE_BODY] ?: true,
                allowMeals = prefs[KEY_SCOPE_MEALS] ?: true,
                allowSpend = prefs[KEY_SCOPE_SPEND] ?: true
            ),
            dailyCalorieGoal = (prefs[KEY_DAILY_CALORIES] ?: 2100).coerceIn(500, 10000),
            dailyProteinGoal = (prefs[KEY_DAILY_PROTEIN] ?: 130).coerceIn(20, 500),
            includeWorkoutCaloriesInBudget = prefs[KEY_INCLUDE_WORKOUT_CALORIES] ?: false,
            monthlyBudget = (prefs[KEY_MONTHLY_BUDGET] ?: 5000.0).coerceAtLeast(100.0),
            syncCalendar = prefs[KEY_SYNC_CALENDAR] ?: false,
            syncHealthConnect = prefs[KEY_SYNC_HEALTH_CONNECT] ?: false,
            defaultWeightUnit = prefs[KEY_DEFAULT_UNIT] ?: "kg",
            defaultRestSeconds = (prefs[KEY_DEFAULT_REST_SEC] ?: 90).coerceIn(15, 600),
            bodySex = BodySex.fromRaw(prefs[KEY_BODY_SEX]),
            bodyHeightCm = (prefs[KEY_BODY_HEIGHT_CM] ?: 175.0).coerceIn(100.0, 240.0),
            targetWeightKg = (prefs[KEY_TARGET_WEIGHT_KG] ?: 0.0).coerceAtLeast(0.0),
            bodyWeightUnit = prefs[KEY_BODY_WEIGHT_UNIT] ?: "kg",
            autoNotificationBookkeeping = prefs[KEY_AUTO_NOTIFICATION] ?: false,
            hasAcceptedNotificationDisclosure = prefs[KEY_NOTIFICATION_DISCLOSURE] ?: false,
            monitoredPackages = (prefs[KEY_MONITORED_PACKAGES] ?: DEFAULT_MONITORED_PACKAGES) - BLOCKED_CHAT_PACKAGES,
            navigationPrefs = buildNavigationPrefs(prefs),
            appLanguage = lang,
            appCurrency = curr
        )
    }

    private fun buildNavigationPrefs(prefs: Preferences): NavigationPreferences =
        NavigationPreferences(
            tabOrder = NornirTab.parseOrder(prefs[KEY_NAV_ORDER]),
            launchPreference = LaunchTabPreference.fromRaw(prefs[KEY_NAV_LAUNCH]),
            lastSelectedTab = NornirTab.fromRaw(prefs[KEY_NAV_LAST_TAB])
        )

    /**
     * Direct DataStore-backed flow with no fake default placeholder emission,
     * so MainActivity resolves the cold-start tab once without flashing TRAIN first.
     */
    val navigationPrefsFlow: Flow<NavigationPreferences> = dataStore.data
        .map { buildNavigationPrefs(it) }
        .distinctUntilChanged()

    val configFlow: StateFlow<NornirConfig> = combine(dataStore.data, keyStoreVersionFlow) { prefs, _ ->
        buildConfig(prefs)
    }.stateIn(scope, SharingStarted.Eagerly, NornirConfig())

    suspend fun currentConfig(): NornirConfig = buildConfig(dataStore.data.first())

    suspend fun applyPreset(preset: AIProviderPreset) {
        dataStore.edit {
            it[KEY_PROVIDER] = preset.rawValue
            it[KEY_BASE_URL] = preset.defaultBaseUrl
            it[KEY_MODEL_NAME] = preset.defaultModelName
            it[KEY_VISION_MODEL_NAME] = ""
        }
        keyStoreVersionFlow.value += 1
    }

    suspend fun setBaseUrl(url: String) {
        dataStore.edit { it[KEY_BASE_URL] = url }
        keyStoreVersionFlow.value += 1
    }

    suspend fun setModelName(model: String) {
        dataStore.edit { it[KEY_MODEL_NAME] = model }
    }

    suspend fun setVisionModelName(model: String) {
        dataStore.edit { it[KEY_VISION_MODEL_NAME] = model }
    }

    fun setApiKey(key: String, provider: AIProviderPreset? = null, baseUrl: String? = null) {
        val cfg = configFlow.value
        val activeProvider = provider ?: cfg.provider
        val activeBaseUrl = baseUrl ?: cfg.baseUrl
        val account = keychainAccount(activeProvider, activeBaseUrl)
        keyStore.save(account, key.trim())
        keyStoreVersionFlow.value += 1
    }

    suspend fun setConsent(purpose: AIConsentPurpose, accepted: Boolean) {
        val cfg = currentConfig()
        val key = consentPrefKey(purpose, cfg.provider, cfg.baseUrl)
        dataStore.edit {
            it[key] = accepted
            if (purpose == AIConsentPurpose.MEAL_PHOTO) {
                it[KEY_PRIVACY_ACCEPTED] = accepted
            }
        }
    }

    suspend fun revokeAllConsentsForActiveProvider() {
        val cfg = currentConfig()
        dataStore.edit { prefs ->
            for (purpose in AIConsentPurpose.entries) {
                prefs.remove(consentPrefKey(purpose, cfg.provider, cfg.baseUrl))
            }
            prefs.remove(KEY_PRIVACY_ACCEPTED)
        }
    }

    suspend fun setAIPrivacyAccepted(accepted: Boolean) {
        setConsent(AIConsentPurpose.MEAL_PHOTO, accepted)
    }

    suspend fun setAssistantScope(
        allowTrain: Boolean? = null,
        allowBody: Boolean? = null,
        allowMeals: Boolean? = null,
        allowSpend: Boolean? = null
    ) {
        dataStore.edit { prefs ->
            if (allowTrain != null) prefs[KEY_SCOPE_TRAIN] = allowTrain
            if (allowBody != null) prefs[KEY_SCOPE_BODY] = allowBody
            if (allowMeals != null) prefs[KEY_SCOPE_MEALS] = allowMeals
            if (allowSpend != null) prefs[KEY_SCOPE_SPEND] = allowSpend
        }
    }

    suspend fun setDailyCalorieGoal(goal: Int) {
        dataStore.edit { it[KEY_DAILY_CALORIES] = goal.coerceIn(1000, 5000) }
    }

    suspend fun setDailyProteinGoal(goal: Int) {
        dataStore.edit { it[KEY_DAILY_PROTEIN] = goal.coerceIn(40, 300) }
    }

    suspend fun setIncludeWorkoutCaloriesInBudget(enabled: Boolean) {
        dataStore.edit { it[KEY_INCLUDE_WORKOUT_CALORIES] = enabled }
    }

    suspend fun setMonthlyBudget(budget: Double) {
        dataStore.edit { it[KEY_MONTHLY_BUDGET] = budget.coerceAtLeast(100.0) }
    }

    suspend fun setSyncCalendar(enabled: Boolean) {
        dataStore.edit { it[KEY_SYNC_CALENDAR] = enabled }
    }

    suspend fun setSyncHealthConnect(enabled: Boolean) {
        dataStore.edit { it[KEY_SYNC_HEALTH_CONNECT] = enabled }
    }

    suspend fun setAutoNotificationBookkeeping(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_NOTIFICATION] = enabled }
    }

    suspend fun setNotificationDisclosureAccepted(accepted: Boolean) {
        dataStore.edit { it[KEY_NOTIFICATION_DISCLOSURE] = accepted }
    }

    suspend fun toggleMonitoredPackage(packageName: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = (prefs[KEY_MONITORED_PACKAGES] ?: DEFAULT_MONITORED_PACKAGES).toMutableSet()
            if (enabled) current.add(packageName) else current.remove(packageName)
            prefs[KEY_MONITORED_PACKAGES] = current
        }
    }

    suspend fun getLastSeededCatalogVersion(): Int =
        dataStore.data.map { it[KEY_SEED_VERSION] ?: 0 }.first()

    suspend fun setLastSeededCatalogVersion(version: Int) {
        dataStore.edit { it[KEY_SEED_VERSION] = version }
    }

    suspend fun setDefaultRestSeconds(seconds: Int) {
        dataStore.edit { it[KEY_DEFAULT_REST_SEC] = seconds.coerceIn(15, 600) }
    }

    suspend fun setDefaultWeightUnit(unit: String) {
        val clean = if (unit == "lb") "lb" else "kg"
        dataStore.edit { it[KEY_DEFAULT_UNIT] = clean }
    }

    suspend fun setTabOrder(tabs: List<NornirTab>) {
        val serialized = NornirTab.serializeOrder(tabs)
        dataStore.edit { it[KEY_NAV_ORDER] = serialized }
    }

    suspend fun setAppLanguage(language: AppLanguage, context: Context? = null) {
        L10n.update(language = language)
        dataStore.edit { it[KEY_APP_LANGUAGE] = language.rawValue }
        if (context != null) {
            L10n.applySystemPerAppLocale(context, language)
        }
    }

    suspend fun setAppCurrency(currency: AppCurrency) {
        L10n.update(currency = currency)
        dataStore.edit { it[KEY_APP_CURRENCY] = currency.rawValue }
    }

    suspend fun resetTabOrder() {
        dataStore.edit { it[KEY_NAV_ORDER] = NornirTab.serializeOrder(NornirTab.defaultOrder) }
    }

    suspend fun setLaunchTabPreference(preference: LaunchTabPreference) {
        dataStore.edit { it[KEY_NAV_LAUNCH] = preference.rawValue }
    }

    suspend fun recordManualTabSelection(tab: NornirTab) {
        dataStore.edit { it[KEY_NAV_LAST_TAB] = tab.rawValue }
    }

    suspend fun setBodySex(sex: BodySex) {
        dataStore.edit { it[KEY_BODY_SEX] = sex.rawValue }
    }

    suspend fun setBodyHeightCm(heightCm: Double) {
        dataStore.edit { it[KEY_BODY_HEIGHT_CM] = heightCm.coerceIn(100.0, 240.0) }
    }

    suspend fun setTargetWeightKg(weightKg: Double) {
        dataStore.edit { it[KEY_TARGET_WEIGHT_KG] = weightKg.coerceAtLeast(0.0) }
    }

    suspend fun setBodyWeightUnit(unit: String) {
        dataStore.edit { it[KEY_BODY_WEIGHT_UNIT] = if (unit == "jin") "jin" else "kg" }
    }

    suspend fun isTemplatesSeeded(): Boolean =
        dataStore.data.map { it[KEY_TEMPLATES_SEEDED] ?: false }.first()

    suspend fun setTemplatesSeeded(seeded: Boolean) {
        dataStore.edit { it[KEY_TEMPLATES_SEEDED] = seeded }
    }

    suspend fun isBeginnerTemplateSeeded(): Boolean =
        dataStore.data.map { it[KEY_BEGINNER_TEMPLATE_SEEDED] ?: false }.first()

    suspend fun setBeginnerTemplateSeeded(seeded: Boolean) {
        dataStore.edit { it[KEY_BEGINNER_TEMPLATE_SEEDED] = seeded }
    }

    companion object {
        private const val LEGACY_API_KEY_ACCOUNT = "nornir.ai.apiKey"

        private val KEY_PROVIDER = stringPreferencesKey("nornir.ai.provider")
        private val KEY_BASE_URL = stringPreferencesKey("nornir.ai.baseURL")
        private val KEY_MODEL_NAME = stringPreferencesKey("nornir.ai.modelName")
        private val KEY_VISION_MODEL_NAME = stringPreferencesKey("nornir.ai.visionModelName")
        private val KEY_PRIVACY_ACCEPTED = booleanPreferencesKey("nornir.ai.privacyAccepted")
        private val KEY_SCOPE_TRAIN = booleanPreferencesKey("nornir.ai.scope.train")
        private val KEY_SCOPE_BODY = booleanPreferencesKey("nornir.ai.scope.body")
        private val KEY_SCOPE_MEALS = booleanPreferencesKey("nornir.ai.scope.meals")
        private val KEY_SCOPE_SPEND = booleanPreferencesKey("nornir.ai.scope.spend")
        private val KEY_DAILY_CALORIES = intPreferencesKey("nornir.goal.dailyCalories")
        private val KEY_DAILY_PROTEIN = intPreferencesKey("nornir.goal.dailyProtein")
        private val KEY_INCLUDE_WORKOUT_CALORIES = booleanPreferencesKey("nornir.goal.includeWorkoutCalories")
        private val KEY_MONTHLY_BUDGET = doublePreferencesKey("nornir.goal.monthlyBudget")
        private val KEY_SYNC_CALENDAR = booleanPreferencesKey("nornir.sync.calendar")
        private val KEY_SYNC_HEALTH_CONNECT = booleanPreferencesKey("nornir.sync.healthConnect")
        private val KEY_DEFAULT_UNIT = stringPreferencesKey("nornir.train.defaultUnit")
        private val KEY_DEFAULT_REST_SEC = intPreferencesKey("nornir.train.defaultRestSeconds")
        private val KEY_BODY_SEX = stringPreferencesKey("nornir.body.sex")
        private val KEY_BODY_HEIGHT_CM = doublePreferencesKey("nornir.body.heightCm")
        private val KEY_TARGET_WEIGHT_KG = doublePreferencesKey("nornir.body.targetWeightKg")
        private val KEY_BODY_WEIGHT_UNIT = stringPreferencesKey("nornir.body.weightUnit")
        private val KEY_TEMPLATES_SEEDED = booleanPreferencesKey("nornir.templates.seededV1")
        private val KEY_BEGINNER_TEMPLATE_SEEDED = booleanPreferencesKey("nornir.templates.beginnerV2")
        private val KEY_AUTO_NOTIFICATION = booleanPreferencesKey("nornir.spend.autoNotification")
        private val KEY_NOTIFICATION_DISCLOSURE = booleanPreferencesKey("nornir.spend.notificationDisclosure")
        private val KEY_MONITORED_PACKAGES = stringSetPreferencesKey("nornir.spend.monitoredPackages")
        private val KEY_SEED_VERSION = intPreferencesKey("nornir.catalog.seedVersion")
        private val KEY_NAV_ORDER = stringPreferencesKey("nornir.nav.order")
        private val KEY_NAV_LAUNCH = stringPreferencesKey("nornir.nav.launch")
        private val KEY_NAV_LAST_TAB = stringPreferencesKey("nornir.nav.lastTab")
        private val KEY_APP_LANGUAGE = stringPreferencesKey("nornir.app.language")
        private val KEY_APP_CURRENCY = stringPreferencesKey("nornir.spend.currency")

        fun normalizedHost(baseUrl: String): String {
            val trimmed = baseUrl.trim()
            if (trimmed.isEmpty()) return "default"
            val host = runCatching { URI(trimmed).host }.getOrNull()
            return (host?.takeIf { it.isNotBlank() } ?: trimmed).lowercase(Locale.US)
        }

        fun keychainAccount(provider: AIProviderPreset, baseUrl: String): String =
            "nornir.ai.apiKey.${provider.rawValue}.${normalizedHost(baseUrl)}"

        fun consentPrefKey(
            purpose: AIConsentPurpose,
            provider: AIProviderPreset,
            baseUrl: String
        ) = booleanPreferencesKey("nornir.ai.consent.${purpose.rawValue}.${provider.rawValue}.${normalizedHost(baseUrl)}")

        /** Chat apps are permanently excluded so friend/group messages are never misread as expenses. */
        val BLOCKED_CHAT_PACKAGES: Set<String> = setOf(
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.tencent.wework",
            "com.alibaba.android.rimet",
            "com.ss.android.lark",
            "org.telegram.messenger",
            "com.whatsapp"
        )

        val SMS_APP_PACKAGES: Set<String> = setOf(
            "com.android.mms",
            "com.meizu.mms",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.hihonor.mms",
            "com.huawei.mms",
            "com.coloros.mms",
            "com.oplus.mms",
            "com.vivo.message",
            "com.miui.mms"
        )

        val MONITORED_APP_CATALOG: List<Pair<String, String>> = listOf(
            "com.android.mms" to "系统短信（魅族 / 小米 / 华为等银行短信）",
            "com.meizu.mms" to "魅族信息（银行扣款 / 加款短信）",
            "com.google.android.apps.messaging" to "Google 信息（银行扣款 / 加款短信）",
            "com.samsung.android.messaging" to "三星信息（银行扣款 / 加款短信）",
            "com.hihonor.mms" to "荣耀信息（银行扣款 / 加款短信）",
            "com.huawei.mms" to "华为信息（银行扣款 / 加款短信）",
            "com.coloros.mms" to "OPPO / 一加信息（银行扣款 / 加款短信）",
            "com.oplus.mms" to "真我 / Oplus 信息（银行扣款 / 加款短信）",
            "com.vivo.message" to "vivo / iQOO 信息（银行扣款 / 加款短信）",
            "com.miui.mms" to "小米信息（银行扣款 / 加款短信）",
            "cmb.pb" to "招商银行 App（可选）",
            "com.icbc" to "中国工商银行 App（可选）",
            "com.chinamworld.main" to "中国建设银行 App（可选）",
            "com.chinamworld.bocmbci" to "中国银行 App（可选）",
            "com.android.bankabc" to "中国农业银行 App（可选）",
            "com.bankcomm.Bankcomm" to "交通银行 App（可选）"
        )

        /** Default to SMS apps only — zero chat app listening, zero false positives. */
        val DEFAULT_MONITORED_PACKAGES: Set<String> = SMS_APP_PACKAGES
    }
}
