package com.nornir.app.domain

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Supported app display languages for global release (zh-Hans, zh-Hant, en, ja + System Default).
 * 1:1 Kotlin twin of iOS AppLanguage.
 */
enum class AppLanguage(val rawValue: String) {
    SYSTEM("system"),
    ZH_HANS("zh-Hans"),
    ZH_HANT("zh-Hant"),
    EN("en"),
    JA("ja");

    fun resolved(systemLocale: Locale = Locale.getDefault()): AppLanguage {
        if (this != SYSTEM) return this
        val tag = systemLocale.toLanguageTag().lowercase(Locale.ROOT)
        val lang = systemLocale.language.lowercase(Locale.ROOT)
        val country = systemLocale.country.uppercase(Locale.ROOT)
        return when {
            lang == "ja" -> JA
            tag.startsWith("zh-hant") || (lang == "zh" && country in setOf("TW", "HK", "MO")) -> ZH_HANT
            lang == "zh" -> ZH_HANS
            else -> EN
        }
    }

    fun toLocale(): Locale = when (resolved()) {
        ZH_HANS -> Locale.SIMPLIFIED_CHINESE
        ZH_HANT -> Locale.TRADITIONAL_CHINESE
        JA -> Locale.JAPANESE
        EN, SYSTEM -> Locale.ENGLISH
    }

    val languageTag: String
        get() = when (resolved()) {
            ZH_HANS -> "zh-CN"
            ZH_HANT -> "zh-TW"
            JA -> "ja"
            EN, SYSTEM -> "en"
        }

    val pickerLabel: String
        get() = when (this) {
            SYSTEM -> L10n.t("跟随系统")
            ZH_HANS -> "简体中文"
            ZH_HANT -> "繁體中文"
            EN -> "English"
            JA -> "日本語"
        }

    val aiResponseInstruction: String
        get() = when (resolved()) {
            ZH_HANS -> "请使用简体中文输出名称、总结与建议。"
            ZH_HANT -> "請使用繁體中文輸出名稱、總結與建議。"
            EN, SYSTEM -> "Respond strictly in natural, concise English for all names, summaries, and notes."
            JA -> "料理名・要約・メモは自然で簡潔な日本語で出力してください。"
        }

    val speechLocaleTag: String
        get() = when (resolved()) {
            ZH_HANS -> "zh-CN"
            ZH_HANT -> "zh-TW"
            JA -> "ja-JP"
            EN, SYSTEM -> "en-US"
        }

    companion object {
        fun fromRaw(raw: String?): AppLanguage =
            entries.firstOrNull { it.rawValue == raw } ?: SYSTEM
    }
}

enum class AppCurrency(val rawValue: String, val fixedSymbol: String) {
    AUTO("auto", ""),
    CNY("CNY", "¥"),
    USD("USD", "$"),
    HKD("HKD", "HK$"),
    TWD("TWD", "NT$"),
    JPY("JPY", "¥"),
    EUR("EUR", "€"),
    GBP("GBP", "£");

    fun resolvedSymbol(
        language: AppLanguage = L10n.currentLanguage,
        countryCode: String = Locale.getDefault().country
    ): String {
        if (this != AUTO) return fixedSymbol
        when (countryCode.uppercase(Locale.ROOT)) {
            "HK", "MO" -> return "HK$"
            "TW" -> return "NT$"
            "CN", "JP" -> return "¥"
            "GB" -> return "£"
            "DE", "FR", "IT", "ES", "NL", "BE", "AT", "IE", "FI", "PT", "GR" -> return "€"
            "US", "CA", "AU", "NZ", "SG" -> return "$"
        }
        return when (language.resolved()) {
            AppLanguage.ZH_HANS, AppLanguage.JA -> "¥"
            AppLanguage.ZH_HANT -> "NT$"
            AppLanguage.EN, AppLanguage.SYSTEM -> "$"
        }
    }

    val displayName: String
        get() = when (this) {
            AUTO -> L10n.t("自动（随地区）")
            CNY -> "CNY ¥"
            USD -> "USD $"
            HKD -> "HKD HK$"
            TWD -> "TWD NT$"
            JPY -> "JPY ¥"
            EUR -> "EUR €"
            GBP -> "GBP £"
        }

    companion object {
        fun fromRaw(raw: String?): AppCurrency =
            entries.firstOrNull { it.rawValue == raw } ?: AUTO
    }
}

@Serializable
private data class NornirL10nPayload(
    val version: Int = 1,
    val strings: Map<String, Map<String, String>> = emptyMap(),
    val categories: Map<String, Map<String, String>> = emptyMap(),
    val equipments: Map<String, Map<String, String>> = emptyMap()
)

val LocalAppLanguage = compositionLocalOf { AppLanguage.ZH_HANS }
val LocalAppCurrencySymbol = compositionLocalOf { "¥" }

/**
 * Shared runtime localization manager backed by synced `assets/NornirL10n.json`.
 */
object L10n {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var payload: NornirL10nPayload = loadJvmFallbackPayload()

    @Volatile
    var preferredLanguage: AppLanguage = AppLanguage.SYSTEM
        private set

    @Volatile
    var preferredCurrency: AppCurrency = AppCurrency.AUTO
        private set

    val currentLanguage: AppLanguage
        get() = preferredLanguage.resolved()

    val currencySymbol: String
        get() = preferredCurrency.resolvedSymbol(currentLanguage)

    val isChineseUI: Boolean
        get() = currentLanguage == AppLanguage.ZH_HANS || currentLanguage == AppLanguage.ZH_HANT

    fun init(context: Context) {
        val raw = runCatching {
            context.assets.open("NornirL10n.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull() ?: return
        runCatching {
            payload = json.decodeFromString<NornirL10nPayload>(raw)
        }
    }

    fun update(language: AppLanguage? = null, currency: AppCurrency? = null) {
        if (language != null) preferredLanguage = language
        if (currency != null) preferredCurrency = currency
    }

    /**
     * Syncs Android 13+ system Per-App Language so widgets, Quick Settings Tile, and OS App Info stay aligned.
     */
    fun applySystemPerAppLocale(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val lm = context.getSystemService(LocaleManager::class.java)
                lm?.applicationLocales = if (language == AppLanguage.SYSTEM) {
                    LocaleList.getEmptyLocaleList()
                } else {
                    LocaleList.forLanguageTags(language.languageTag)
                }
            }
        }
    }

    fun t(zhHans: String, lang: AppLanguage = currentLanguage): String {
        val resolved = lang.resolved()
        if (resolved == AppLanguage.ZH_HANS) return zhHans
        return payload.strings[resolved.rawValue]?.get(zhHans)?.takeIf { it.isNotEmpty() } ?: zhHans
    }

    fun pick(
        zhHans: String,
        zhHant: String,
        en: String,
        ja: String,
        lang: AppLanguage = currentLanguage
    ): String = when (lang.resolved()) {
        AppLanguage.ZH_HANS -> zhHans
        AppLanguage.ZH_HANT -> zhHant
        AppLanguage.EN, AppLanguage.SYSTEM -> en
        AppLanguage.JA -> ja
    }

    fun equipmentName(key: String, fallback: String, lang: AppLanguage = currentLanguage): String {
        val resolved = lang.resolved()
        return payload.equipments[key]?.get(resolved.rawValue)?.takeIf { it.isNotEmpty() }
            ?: t(fallback, resolved)
    }

    fun categoryName(key: String, fallback: String, lang: AppLanguage = currentLanguage): String {
        val resolved = lang.resolved()
        return payload.categories[key]?.get(resolved.rawValue)?.takeIf { it.isNotEmpty() }
            ?: t(fallback, resolved)
    }

    fun formatMoney(amount: Double, signed: Boolean = false, isIncome: Boolean = false, symbol: String = currencySymbol): String {
        val sign = if (signed) (if (isIncome) "+" else "-") else ""
        return "$sign$symbol${String.format(Locale.US, "%.2f", amount)}"
    }

    fun formatWholeMoney(amount: Double, symbol: String = currencySymbol): String {
        val fmt = NumberFormat.getIntegerInstance(Locale.US)
        return "$symbol${fmt.format(amount.roundToInt())}"
    }

    private fun loadJvmFallbackPayload(): NornirL10nPayload {
        val candidates = listOf(
            File("../Nornir/Resources/NornirL10n.json"),
            File("../../Nornir/Resources/NornirL10n.json"),
            File("Nornir/Resources/NornirL10n.json")
        )
        for (file in candidates) {
            if (file.isFile) {
                val decoded = runCatching {
                    json.decodeFromString<NornirL10nPayload>(file.readText(Charsets.UTF_8))
                }.getOrNull()
                if (decoded != null) return decoded
            }
        }
        return NornirL10nPayload()
    }
}

@Composable
fun tr(zhHans: String): String {
    val lang = LocalAppLanguage.current
    return L10n.t(zhHans, lang)
}

@Composable
fun trPick(zhHans: String, zhHant: String, en: String, ja: String): String {
    val lang = LocalAppLanguage.current
    return L10n.pick(zhHans, zhHant, en, ja, lang)
}
