package com.nornir.app.data.local

import com.nornir.app.domain.L10n
import kotlinx.serialization.Serializable
import java.time.LocalTime
import java.util.UUID

/**
 * Four-stage workout lifecycle supporting flexible free-slot flows:
 * Warm-up -> Strength -> Cardio -> Stretch (any stage may be skipped or jumped to directly).
 */
enum class WorkoutPhase(
    val rawValue: String,
    private val titleKey: String,
    private val shortHintKey: String,
    val symbolName: String,
    val colorToken: String,
    val sortOrder: Int
) {
    WARMUP(
        rawValue = "warmup",
        titleKey = "热身",
        shortHintKey = "关节激活 · 慢走提温",
        symbolName = "flame.fill",
        colorToken = "amber",
        sortOrder = 0
    ),
    STRENGTH(
        rawValue = "strength",
        titleKey = "力量",
        shortHintKey = "抗阻器械 · 重量与次数",
        symbolName = "dumbbell.fill",
        colorToken = "mint",
        sortOrder = 1
    ),
    CARDIO(
        rawValue = "cardio",
        titleKey = "有氧",
        shortHintKey = "爬坡爬楼 · 时长与强度",
        symbolName = "figure.run",
        colorToken = "sky",
        sortOrder = 2
    ),
    STRETCH(
        rawValue = "stretch",
        titleKey = "拉伸",
        shortHintKey = "静态拉伸 · 泡沫轴放松",
        symbolName = "figure.cooldown",
        colorToken = "purple",
        sortOrder = 3
    );

    val title: String get() = L10n.t(titleKey)
    val shortHint: String get() = L10n.t(shortHintKey)

    companion object {
        fun fromRaw(raw: String?): WorkoutPhase? =
            entries.firstOrNull { it.rawValue == raw }

        fun defaultPhase(categoryKey: String): WorkoutPhase = when (categoryKey) {
            "cat-warmup" -> WARMUP
            "cat-cardio" -> CARDIO
            "cat-stretch" -> STRETCH
            else -> STRENGTH
        }
    }
}

enum class ExpenseCategory(val rawValue: String, private val titleKey: String) {
    DINING("dining", "餐饮"),
    TRANSPORT("transport", "交通"),
    GROCERIES("groceries", "日用"),
    SHOPPING("shopping", "购物"),
    FITNESS("fitness", "运动健身"),
    ENTERTAINMENT("entertainment", "娱乐"),
    HOUSING("housing", "居住账单"),
    HEALTH("health", "医疗"),
    INCOME("income", "收入"),
    OTHER("other", "其他");

    val title: String get() = L10n.t(titleKey)

    companion object {
        val expenseOnlyCases: List<ExpenseCategory> = entries.filter { it != INCOME }

        fun fromRaw(raw: String?): ExpenseCategory =
            entries.firstOrNull { it.rawValue == raw } ?: OTHER
    }
}

enum class PaymentSource(val rawValue: String, private val titleKey: String) {
    GOOGLE_WALLET("googleWallet", "Google 钱包"),
    NOTIFICATION_AUTO("notificationAuto", "通知自动记"),
    WECHAT_PAY("wechatPay", "微信支付"),
    ALIPAY("alipay", "支付宝"),
    BANK_SMS("bankSMS", "银行扣款"),
    SCREENSHOT("screenshot", "截屏自动记"),
    VOICE("voice", "快捷语音"),
    CSV_IMPORT("csvImport", "账单导入"),
    MANUAL("manual", "手动记录"),
    APPLE_PAY("applePay", "Apple Pay");

    val title: String get() = L10n.t(titleKey)

    companion object {
        fun fromRaw(raw: String?): PaymentSource =
            entries.firstOrNull { it.rawValue == raw } ?: MANUAL
    }
}

enum class MealType(val rawValue: String, private val titleKey: String) {
    BREAKFAST("breakfast", "早餐"),
    LUNCH("lunch", "午餐"),
    DINNER("dinner", "晚餐"),
    SNACK("snack", "加餐");

    val title: String get() = L10n.t(titleKey)

    companion object {
        fun fromRaw(raw: String?): MealType =
            entries.firstOrNull { it.rawValue == raw } ?: LUNCH

        fun suggested(time: LocalTime = LocalTime.now()): MealType = when (time.hour) {
            in 5..9 -> BREAKFAST
            in 10..14 -> LUNCH
            in 17..21 -> DINNER
            else -> SNACK
        }
    }
}

enum class MealAnalysisStatus(val rawValue: String) {
    PENDING("pending"),
    COMPLETED("completed"),
    FAILED("failed"),
    MANUAL("manual");

    companion object {
        fun fromRaw(raw: String?): MealAnalysisStatus =
            entries.firstOrNull { it.rawValue == raw } ?: COMPLETED
    }
}

@Serializable
data class MealFoodItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "未知食物",
    val estimatedGrams: Int = 100,
    val calories: Double = 0.0,
    val proteinGrams: Double = 0.0,
    val carbsGrams: Double = 0.0,
    val fatGrams: Double = 0.0
)

enum class AIProviderPreset(
    val rawValue: String,
    val title: String,
    val defaultBaseUrl: String,
    val defaultModelName: String,
    val modelPlaceholder: String,
    val setupHint: String
) {
    OPENAI(
        rawValue = "openai",
        title = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModelName = "gpt-4.1-mini",
        modelPlaceholder = "模型名称（如 gpt-4.1-mini）",
        setupHint = "填入你的 OpenAI API Key 即可使用 AI 助手（全量读写训练、周计划、身体、饮食、账单）与拍照识别，模型名可自由编辑。"
    ),
    DEEPSEEK(
        rawValue = "deepseek",
        title = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModelName = "deepseek-chat",
        modelPlaceholder = "对话模型（如 deepseek-chat）",
        setupHint = "DeepSeek 官方对话模型（deepseek-chat）暂仅支持文本与工具调用；若需拍照识图，建议切换支持视觉的服务商，或通过兼容网关在下方单独填写「识图专用模型」。"
    ),
    DOUBAO(
        rawValue = "doubao",
        title = "豆包 · 火山方舟",
        defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
        defaultModelName = "doubao-1-5-vision-pro-32k-250115",
        modelPlaceholder = "模型名或接入点 ID（如 ep-xxxx）",
        setupHint = "使用火山方舟（Volcengine Ark）的 API Key；模型栏请填写你在方舟控制台创建的模型名称或推理接入点 ID（如 ep-xxxx）。"
    ),
    CUSTOM(
        rawValue = "custom",
        title = "自定义 OpenAI 兼容",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModelName = "gpt-4.1-mini",
        modelPlaceholder = "模型名称（如 gpt-4.1-mini）",
        setupHint = "支持任何兼容 OpenAI Chat Completions 与 Function Calling 格式的服务商或自建代理。"
    );

    companion object {
        fun fromRaw(raw: String?): AIProviderPreset =
            entries.firstOrNull { it.rawValue == raw } ?: OPENAI
    }
}

enum class AIConsentPurpose(val rawValue: String, val title: String) {
    ASSISTANT_CHAT("assistantChat", "AI 助手对话与数据读写"),
    MEAL_PHOTO("mealPhoto", "餐食照片热量识别"),
    BODY_FAT_PHOTO("bodyFatPhoto", "体态照片体脂估算"),
    EXPENSE_TEXT("expenseText", "账单复杂文本远程解析")
}

enum class BodySex(val rawValue: String, val title: String) {
    MALE("male", "男生"),
    FEMALE("female", "女生");

    companion object {
        fun fromRaw(raw: String?): BodySex =
            entries.firstOrNull { it.rawValue == raw } ?: MALE
    }
}

enum class BodyFatEstimationMethod(
    val rawValue: String,
    val title: String,
    val badgeText: String
) {
    MANUAL("manual", "手动记录", "手动"),
    AI_PHOTO("aiPhoto", "AI 拍照估脂", "AI 拍照"),
    VISUAL_MATCH("visualMatch", "对照图估算", "对照图"),
    NAVY_FORMULA("navyFormula", "围度公式", "围度法");

    companion object {
        fun fromRaw(raw: String?): BodyFatEstimationMethod =
            entries.firstOrNull { it.rawValue == raw } ?: MANUAL
    }
}

@Serializable
data class WorkoutTemplateItem(
    val id: String = UUID.randomUUID().toString(),
    val equipmentKey: String,
    val equipmentName: String,
    val categoryKey: String,
    val phaseRaw: String = WorkoutPhase.STRENGTH.rawValue,
    val targetSets: Int = 4,
    val defaultReps: Int = 10,
    val defaultWeight: Double = 0.0,
    val defaultUnit: String = "kg"
) {
    val phase: WorkoutPhase
        get() = WorkoutPhase.fromRaw(phaseRaw) ?: WorkoutPhase.defaultPhase(categoryKey)
}
