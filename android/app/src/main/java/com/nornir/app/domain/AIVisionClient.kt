package com.nornir.app.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.exifinterface.media.ExifInterface
import com.nornir.app.data.local.BodySex
import com.nornir.app.data.local.ExpenseCategory
import com.nornir.app.data.local.MealFoodItem
import com.nornir.app.data.local.PaymentSource
import com.nornir.app.data.prefs.AIConfigurationSnapshot
import com.nornir.app.system.NornirLogCategory
import com.nornir.app.system.NornirLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Serializable
data class MealAnalysisResult(
    val title: String = "餐食记录",
    val items: List<MealFoodItem> = emptyList(),
    val summary: String = "",
    val confidenceNote: String = ""
) {
    val totalCalories: Double get() = items.sumOf { it.calories }
    val totalProtein: Double get() = items.sumOf { it.proteinGrams }
    val totalCarbs: Double get() = items.sumOf { it.carbsGrams }
    val totalFat: Double get() = items.sumOf { it.fatGrams }
}

@Serializable
data class BodyFatAnalysisResult(
    val estimatedPercent: Double,
    val rangeLow: Double,
    val rangeHigh: Double,
    val tierIndex: Int,
    val tierTitle: String,
    val visualObservations: String,
    val advice: String,
    val confidenceNote: String
) {
    val rangeLabel: String
        get() = "${kotlin.math.round(rangeLow).toInt()}%~${kotlin.math.round(rangeHigh).toInt()}%"
}

data class AIChatToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val rawToolCallJson: JsonObject? = null
)

data class AIChatCompletionResult(
    val content: String,
    val toolCalls: List<AIChatToolCall>,
    val finishReason: String? = null,
    val reasoningContent: String = "",
    val refusal: String = "",
    val extraContentJson: JsonElement? = null
)

data class AICapabilityTestResult(
    val textOk: Boolean,
    val textDetail: String,
    val toolsOk: Boolean,
    val toolsDetail: String,
    val visionOk: Boolean = false,
    val visionDetail: String = ""
)

sealed class AIVisionException(message: String) : Exception(message) {
    class MissingConfiguration :
        AIVisionException("请先在「设置 → AI 助手与智能识别」中填写你的 API Key。")

    class InvalidEndpoint :
        AIVisionException("API Base URL 格式不正确，请检查设置。")

    class ImageCompressionFailed :
        AIVisionException("图片压缩失败，请重试拍摄。")

    class VisionUnsupported(modelName: String) :
        AIVisionException("当前模型（$modelName）不支持图片输入，请在设置中更换视觉模型，或填写「识图专用模型」。")

    class HttpError(val code: Int, val detail: String) :
        AIVisionException("模型服务返回错误（HTTP $code）：$detail")

    class ModelRefused(reason: String) :
        AIVisionException("模型拒绝识别此内容：${reason.take(120)}")

    class TokenLimitExhausted :
        AIVisionException("模型思考长度超限未输出正文，请点击重试，或在设置中更换响应更快的视觉模型。")

    class EmptyResponse :
        AIVisionException("模型返回了空内容，请重试或检查模型名称与权限。")

    class InvalidJson(snippet: String) :
        AIVisionException("无法解析模型返回结果：${snippet.take(120)}")
}

/**
 * 1:1 Kotlin port of iOS AIVisionService.swift with full reasoning-model & compatibility resilience.
 * Connects directly from device to user-configured OpenAI-compatible Vision/Chat endpoints.
 */
object AIVisionClient {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(35, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val numberRegex = Regex("""-?\d+(\.\d+)?""")

    /**
     * Compresses a photo URI to <= 1024px long edge JPEG (quality 78) respecting EXIF orientation.
     */
    suspend fun compressPhotoFromUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = 1024,
        quality: Int = 78
    ): ByteArray = withContext(Dispatchers.IO) {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val maxOrig = max(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (maxOrig / (sampleSize * 2) >= maxDimension) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw AIVisionException.ImageCompressionFailed()

        val rotated = rotateBitmapIfNeeded(decoded, orientation)
        compressBitmap(rotated, maxDimension, quality)
    }

    fun compressBitmap(
        bitmap: Bitmap,
        maxDimension: Int = 1024,
        quality: Int = 78
    ): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val target = if (w > 0 && h > 0 && max(w, h) > maxDimension) {
            val scale = min(1.0, maxDimension.toDouble() / max(w, h).toDouble())
            Bitmap.createScaledBitmap(
                bitmap,
                max(1, floor(w * scale).toInt()),
                max(1, floor(h * scale).toInt()),
                true
            )
        } else {
            bitmap
        }

        val out = ByteArrayOutputStream()
        val ok = target.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (target !== bitmap) target.recycle()
        if (!ok) throw AIVisionException.ImageCompressionFailed()
        return out.toByteArray()
    }

    fun saveMealPhotoLocally(context: Context, jpegBytes: ByteArray): String {
        val dir = File(context.filesDir, "meal_photos").apply { mkdirs() }
        val file = File(dir, "meal_${UUID.randomUUID()}.jpg")
        file.writeBytes(jpegBytes)
        return file.absolutePath
    }

    fun saveBodyPhotoLocally(context: Context, jpegBytes: ByteArray): String {
        val dir = File(context.filesDir, "body_photos").apply { mkdirs() }
        val file = File(dir, "body_${UUID.randomUUID()}.jpg")
        file.writeBytes(jpegBytes)
        return file.absolutePath
    }

    private fun rotateBitmapIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    suspend fun testConnection(config: AIConfigurationSnapshot): String {
        if (!config.isConfigured) throw AIVisionException.MissingConfiguration()
        val payload = buildJsonObject {
            put("model", config.modelName)
            put("max_tokens", 128)
            put("temperature", 0)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "请仅回复 OK")
                })
            })
        }
        return executeWithCompatibilityRetry(
            initialPayload = payload,
            config = config,
            initialMaxTokens = 128,
            expectJson = false,
            isVision = false
        ).content.trim()
    }

    suspend fun testCapabilities(config: AIConfigurationSnapshot): AICapabilityTestResult {
        if (!config.isConfigured) {
            return AICapabilityTestResult(
                textOk = false,
                textDetail = AIVisionException.MissingConfiguration().message.orEmpty(),
                toolsOk = false,
                toolsDetail = "未配置 API Key",
                visionOk = false,
                visionDetail = "未配置 API Key"
            )
        }

        val textPair = runCatching {
            val reply = testConnection(config)
            true to "响应正常（${reply.take(24)}）"
        }.getOrElse { err ->
            return AICapabilityTestResult(
                textOk = false,
                textDetail = err.message ?: "连接失败",
                toolsOk = false,
                toolsDetail = "文本连接失败，跳过工具检测",
                visionOk = false,
                visionDetail = "文本连接失败，跳过识图检测"
            )
        }

        val pingTools = buildJsonArray {
            add(buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", "ping")
                    put("description", "健康检查工具，无任何个人数据，直接调用即可。")
                    put("parameters", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("echo", buildJsonObject { put("type", "string") })
                        })
                        put("required", buildJsonArray { add(JsonPrimitive("echo")) })
                        put("additionalProperties", false)
                    })
                })
            })
        }

        val messages = buildJsonArray {
            add(buildJsonObject {
                put("role", "system")
                put("content", "请直接调用 ping 工具，参数 echo 填 ok。")
            })
            add(buildJsonObject {
                put("role", "user")
                put("content", "测试工具调用")
            })
        }

        val toolsPair = runCatching {
            val result = sendToolChatCompletion(
                messages = messages,
                tools = pingTools,
                config = config,
                temperature = 0.0,
                maxTokens = 512
            )
            if (result.toolCalls.any { it.name == "ping" }) {
                true to "支持 Function Calling（可直接读写记录）"
            } else {
                false to "模型未触发工具调用，建议选用支持 Function Calling 的模型"
            }
        }.getOrElse { err ->
            false to "当前模型暂不支持工具调用：${err.message ?: "未知错误"}"
        }

        val visionConfig = config.forVision()
        val visionPair = runCatching {
            val probeDataUrl = makeTinyVisionProbeDataUrl()
            val vPayload = buildJsonObject {
                put("model", visionConfig.modelName)
                put("max_tokens", 256)
                put("temperature", 0)
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            add(buildJsonObject {
                                put("type", "text")
                                put("text", "这张纯色图片是什么颜色？用不超过6个字回答。")
                            })
                            add(buildJsonObject {
                                put("type", "image_url")
                                put("image_url", buildJsonObject { put("url", probeDataUrl) })
                            })
                        })
                    })
                })
            }
            val res = executeWithCompatibilityRetry(
                initialPayload = vPayload,
                config = visionConfig,
                initialMaxTokens = 256,
                expectJson = false,
                isVision = true
            )
            true to "支持图片识别（${visionConfig.modelName}：${res.content.trim().take(16)}）"
        }.getOrElse { err ->
            false to (err.message ?: "图片识别测试失败")
        }

        return AICapabilityTestResult(
            textOk = textPair.first,
            textDetail = textPair.second,
            toolsOk = toolsPair.first,
            toolsDetail = toolsPair.second,
            visionOk = visionPair.first,
            visionDetail = visionPair.second
        )
    }

    suspend fun sendToolChatCompletion(
        messages: JsonArray,
        tools: JsonArray,
        config: AIConfigurationSnapshot,
        temperature: Double = 0.2,
        maxTokens: Int = 3072,
        isVision: Boolean = false
    ): AIChatCompletionResult {
        if (!config.isConfigured) throw AIVisionException.MissingConfiguration()

        val payload = buildJsonObject {
            put("model", config.modelName)
            put("messages", messages)
            put("temperature", temperature)
            put("max_tokens", maxTokens)
            if (tools.isNotEmpty()) {
                put("tools", tools)
                put("tool_choice", "auto")
                put("parallel_tool_calls", false)
            }
        }

        return executeWithCompatibilityRetry(
            initialPayload = payload,
            config = config,
            initialMaxTokens = maxTokens,
            expectJson = false,
            isVision = isVision,
            allowToolCallsWithoutContent = true
        )
    }

    suspend fun analyzeMealPhoto(
        imageBytes: ByteArray,
        extraHint: String = "",
        config: AIConfigurationSnapshot
    ): MealAnalysisResult {
        val visionConfig = config.forVision()
        if (!visionConfig.isConfigured) throw AIVisionException.MissingConfiguration()
        NornirLogStore.info(NornirLogCategory.AI, "开始体脂识图 host=${visionConfig.displayHost} model=${visionConfig.modelName} imageKB=${imageBytes.size / 1024}")

        val base64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
        val dataUrl = "data:image/jpeg;base64,$base64"

        var userPrompt = """
            请识别照片中的全部食物与饮品，按常见中餐/西餐份量合理估算每一项的克重、热量（千卡 kcal）及三大营养素（蛋白质、碳水、脂肪，单位克）。
            若照片中拍到了包装食品/饮品的品牌规格或「营养成分表」（能量单位多为千焦 kJ），请优先按包装实际标注与净含量精准换算（1 kcal ≈ 4.184 kJ），不要脱离标签随意估算。
            直接输出一个紧凑的纯 JSON 对象，不要包含 markdown 代码块或额外解释，字段格式：
            {
              "title": "简短餐食总称（如：红烧牛肉面）",
              "summary": "一句20字以内的客观营养点评",
              "confidenceNote": "估算说明（如：按常规一人份估算）",
              "items": [
                {
                  "name": "菜品或主食名称",
                  "estimatedGrams": 180,
                  "calories": 240,
                  "proteinGrams": 26,
                  "carbsGrams": 12,
                  "fatGrams": 8
                }
              ]
            }
        """.trimIndent()

        val trimmedHint = extraHint.trim()
        if (trimmedHint.isNotEmpty()) {
            userPrompt += "\n用户补充说明（请严格纳入估算）：$trimmedHint"
        }

        val payload = buildJsonObject {
            put("model", visionConfig.modelName)
            put("temperature", 0.2)
            put("max_tokens", 2400)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "你是严谨的注册营养师与食物视觉估算助手。请直接输出合法 JSON 对象，无需冗长解释。")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", buildJsonArray {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", userPrompt)
                        })
                        add(buildJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject {
                                put("url", dataUrl)
                            })
                        })
                    })
                })
            })
        }

        val result = executeWithCompatibilityRetry(
            initialPayload = payload,
            config = visionConfig,
            initialMaxTokens = 2400,
            expectJson = true,
            isVision = true
        )

        return runCatching { parseMealAnalysis(result.content) }.getOrElse { err ->
            if (result.finishReason == "length") {
                val retry = executeWithCompatibilityRetry(
                    initialPayload = payload,
                    config = visionConfig,
                    initialMaxTokens = 4096,
                    expectJson = true,
                    isVision = true,
                    forceBudgetOverride = 4096
                )
                return parseMealAnalysis(retry.content)
            }
            if (result.reasoningContent.isNotBlank()) {
                runCatching { parseMealAnalysis(result.reasoningContent) }.getOrNull()?.let { return it }
            }
            throw err
        }
    }

    suspend fun analyzeNutritionLabelPhoto(
        imageBytes: ByteArray,
        barcode: String = "",
        config: AIConfigurationSnapshot
    ): MealAnalysisResult {
        val hint = buildString {
            append("这是一张包装食品/饮品的营养成分表或包装照片。")
            if (barcode.isNotBlank()) append("商品条码：$barcode。")
            append("请严格读取包装印刷的「营养成分表」与「净含量」：能量为千焦(kJ)时必须按 1 kcal = 4.184 kJ 换算为千卡；若看到净含量请换算为整瓶/整袋总量并在 confidenceNote 写明换算公式；未检出或标注 0 的项目必须输出 0，严禁凭空编造数值。")
        }
        return analyzeMealPhoto(imageBytes = imageBytes, extraHint = hint, config = config)
    }

    suspend fun analyzeBodyFatPhoto(
        imageBytes: ByteArray,
        sex: BodySex,
        heightCm: Double = 0.0,
        weightKg: Double = 0.0,
        extraHint: String = "",
        config: AIConfigurationSnapshot
    ): BodyFatAnalysisResult {
        val visionConfig = config.forVision()
        if (!visionConfig.isConfigured) throw AIVisionException.MissingConfiguration()
        NornirLogStore.info(NornirLogCategory.AI, "开始体脂识图 host=${visionConfig.displayHost} model=${visionConfig.modelName} imageKB=${imageBytes.size / 1024}")

        val base64 = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
        val dataUrl = "data:image/jpeg;base64,$base64"
        val tiers = BodyCompositionAdvisor.tiers(sex)
        val tierRef = tiers.joinToString("\n") { "${it.index}: ${it.rangeLabel} ${it.title}（${it.visualTraits}）" }

        val profileParts = mutableListOf("性别：${sex.title}")
        if (heightCm > 0.0) profileParts.add("身高：${kotlin.math.round(heightCm).toInt()}cm")
        if (weightKg > 0.0) profileParts.add(String.format(Locale.US, "近期体重：%.1fkg", weightKg))
        if (extraHint.isNotBlank()) profileParts.add("用户补充：${extraHint.trim()}")

        val userPrompt = """
            请根据这张健身/体型参考照片（主要是腰腹部与躯干皮下脂肪视觉特征），对照下方 9 档体脂率对照标准，客观给出大致的视觉体脂率估算。
            用户信息：${profileParts.joinToString("，")}

            9 档对照标准（tierIndex 为 0~8）：
            $tierRef

            直接返回一个纯 JSON 对象，不要 markdown 代码块或额外解释：
            {
              "estimatedPercent": 17.5,
              "rangeLow": 16,
              "rangeHigh": 18,
              "tierIndex": 3,
              "tierTitle": "健康理想状态",
              "visualObservations": "35字以内，客观描述腹部线条、腰腹脂肪分布等视觉依据",
              "advice": "30字以内，给出一句务实的训练或饮食建议",
              "confidenceNote": "简短说明光线/角度对视觉估算的影响，并提示结果仅供健身参考"
            }
        """.trimIndent()

        val payload = buildJsonObject {
            put("model", visionConfig.modelName)
            put("temperature", 0.2)
            put("max_tokens", 2048)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "你是客观、专业且注重隐私尊重的体态与健身视觉估算助手。请直接返回合法 JSON。")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", buildJsonArray {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", userPrompt)
                        })
                        add(buildJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject {
                                put("url", dataUrl)
                            })
                        })
                    })
                })
            })
        }

        val result = executeWithCompatibilityRetry(
            initialPayload = payload,
            config = visionConfig,
            initialMaxTokens = 2048,
            expectJson = true,
            isVision = true
        )

        return runCatching { parseBodyFatAnalysis(result.content, sex) }.getOrElse { err ->
            if (result.finishReason == "length") {
                val retry = executeWithCompatibilityRetry(
                    initialPayload = payload,
                    config = visionConfig,
                    initialMaxTokens = 4096,
                    expectJson = true,
                    isVision = true,
                    forceBudgetOverride = 4096
                )
                return parseBodyFatAnalysis(retry.content, sex)
            }
            if (result.reasoningContent.isNotBlank()) {
                runCatching { parseBodyFatAnalysis(result.reasoningContent, sex) }.getOrNull()?.let { return it }
            }
            throw err
        }
    }

    suspend fun extractExpenseFromText(
        rawText: String,
        config: AIConfigurationSnapshot
    ): ParsedExpense {
        if (!config.isConfigured) throw AIVisionException.MissingConfiguration()

        val prompt = """
            从以下支付截图 OCR 文本、扣款短信或语音文本中提取消费记账信息。
            直接返回一个纯 JSON 对象（不要 markdown）：
            {
              "amount": 19.9,
              "isIncome": false,
              "merchant": "商户名称",
              "category": "dining|transport|groceries|shopping|fitness|entertainment|housing|health|income|other",
              "note": "简短备注（可为空）"
            }
            原始文本：
            $rawText
        """.trimIndent()

        val payload = buildJsonObject {
            put("model", config.modelName)
            put("temperature", 0.0)
            put("max_tokens", 1024)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", "你是精准的中文财务记账解析器，只返回合法 JSON。")
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt)
                })
            })
        }

        val result = executeWithCompatibilityRetry(
            initialPayload = payload,
            config = config,
            initialMaxTokens = 1024,
            expectJson = true,
            isVision = false
        )
        return parseExpenseResult(result.content, rawText.take(240))
    }

    // MARK: - Unified Compatibility & Reasoning-Model Resilience Engine

    private suspend fun executeWithCompatibilityRetry(
        initialPayload: JsonObject,
        config: AIConfigurationSnapshot,
        initialMaxTokens: Int,
        expectJson: Boolean,
        isVision: Boolean,
        allowToolCallsWithoutContent: Boolean = false,
        forceBudgetOverride: Int? = null
    ): AIChatCompletionResult {
        if (!config.isConfigured) throw AIVisionException.MissingConfiguration()

        val fields = initialPayload.toMutableMap()
        var activeMaxTokens = forceBudgetOverride ?: initialMaxTokens
        if (forceBudgetOverride != null) {
            if (fields.containsKey("max_completion_tokens")) {
                fields["max_completion_tokens"] = JsonPrimitive(forceBudgetOverride)
            } else {
                fields["max_tokens"] = JsonPrimitive(forceBudgetOverride)
            }
        }

        var didRetryForLength = false
        var compatAttempts = 0

        while (true) {
            try {
                val result = executeRawChatCompletion(JsonObject(fields), config, isVision)
                if (result.content.trim().isNotEmpty() || (allowToolCallsWithoutContent && result.toolCalls.isNotEmpty())) {
                    return result
                }

                if (result.refusal.trim().isNotEmpty()) {
                    throw AIVisionException.ModelRefused(result.refusal)
                }

                if (expectJson && result.reasoningContent.isNotBlank()) {
                    val candidate = extractJsonObject(result.reasoningContent)
                    if (runCatching { json.parseToJsonElement(candidate).jsonObject }.isSuccess) {
                        return result.copy(content = candidate)
                    }
                }

                if (!didRetryForLength && (result.finishReason == "length" || result.reasoningContent.isNotBlank())) {
                    NornirLogStore.warn(NornirLogCategory.AI, "空正文自动扩额重试 model=${config.modelName} finish=${result.finishReason} reasoningChars=${result.reasoningContent.length}")
                    didRetryForLength = true
                    activeMaxTokens = max(4096, activeMaxTokens * 2)
                    if (fields.containsKey("max_completion_tokens")) {
                        fields["max_completion_tokens"] = JsonPrimitive(activeMaxTokens)
                    } else {
                        fields["max_tokens"] = JsonPrimitive(activeMaxTokens)
                    }
                    val existingMsgs = runCatching { fields["messages"]?.jsonArray }.getOrNull()
                    if (existingMsgs != null) {
                        fields["messages"] = buildJsonArray {
                            add(buildJsonObject {
                                put("role", "system")
                                put("content", "请直接输出最终结果，避免冗长思考过程。")
                            })
                            existingMsgs.forEach { add(it) }
                        }
                    }
                    continue
                }

                if (result.finishReason == "length" || result.reasoningContent.isNotBlank()) {
                    throw AIVisionException.TokenLimitExhausted()
                }
                throw AIVisionException.EmptyResponse()
            } catch (err: AIVisionException.HttpError) {
                if ((err.code != 400 && err.code != 422) || compatAttempts >= 3) throw err
                val lower = err.detail.lowercase(Locale.US)

                if (isVision && isVisionUnsupportedError(lower)) {
                    throw AIVisionException.VisionUnsupported(config.modelName)
                }

                var adjusted = false
                if ((lower.contains("max_tokens") || lower.contains("max_completion_tokens")) && fields.containsKey("max_tokens")) {
                    fields.remove("max_tokens")
                    fields["max_completion_tokens"] = JsonPrimitive(activeMaxTokens)
                    adjusted = true
                }
                if (lower.contains("temperature") && fields.containsKey("temperature")) {
                    fields.remove("temperature")
                    adjusted = true
                }
                if (lower.contains("parallel_tool_calls") && fields.containsKey("parallel_tool_calls")) {
                    fields.remove("parallel_tool_calls")
                    adjusted = true
                }
                if (lower.contains("response_format") && fields.containsKey("response_format")) {
                    fields.remove("response_format")
                    adjusted = true
                }
                if (lower.contains("reasoning_effort") && fields.containsKey("reasoning_effort")) {
                    fields.remove("reasoning_effort")
                    adjusted = true
                }
                if (!adjusted && (lower.contains("max_tokens") || lower.contains("max_completion_tokens")) && activeMaxTokens > 2048) {
                    activeMaxTokens = 2048
                    if (fields.containsKey("max_completion_tokens")) {
                        fields["max_completion_tokens"] = JsonPrimitive(activeMaxTokens)
                    } else {
                        fields["max_tokens"] = JsonPrimitive(activeMaxTokens)
                    }
                    adjusted = true
                }

                if (adjusted) {
                    NornirLogStore.warn(NornirLogCategory.AI, "HTTP ${err.code} 参数兼容重试 #${compatAttempts + 1} model=${config.modelName}")
                    compatAttempts += 1
                    continue
                }
                NornirLogStore.error(NornirLogCategory.AI, "HTTP ${err.code} 请求失败 model=${config.modelName} detail=${err.detail.take(160)}")
                throw err
            }
        }
    }

    private suspend fun executeRawChatCompletion(
        payload: JsonObject,
        config: AIConfigurationSnapshot,
        isVision: Boolean
    ): AIChatCompletionResult = withContext(Dispatchers.IO) {
        val normalizedBase = config.baseUrl.trim().trimEnd('/')
        val endpoint = if (normalizedBase.endsWith("/chat/completions")) {
            normalizedBase
        } else {
            "$normalizedBase/chat/completions"
        }

        val request = runCatching {
            Request.Builder()
                .url(endpoint)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer ${config.apiKey.trim()}")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
        }.getOrElse {
            throw AIVisionException.InvalidEndpoint()
        }

        client.newCall(request).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val cleanErr = extractApiErrorMessage(bodyString)
                if (isVision && isVisionUnsupportedError(cleanErr.lowercase(Locale.US))) {
                    throw AIVisionException.VisionUnsupported(config.modelName)
                }
                throw AIVisionException.HttpError(response.code, cleanErr)
            }

            val root = runCatching { json.parseToJsonElement(bodyString).jsonObject }.getOrNull()
                ?: throw AIVisionException.EmptyResponse()

            val embeddedErr = runCatching {
                root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            if (!embeddedErr.isNullOrBlank()) {
                if (isVision && isVisionUnsupportedError(embeddedErr.lowercase(Locale.US))) {
                    throw AIVisionException.VisionUnsupported(config.modelName)
                }
                throw AIVisionException.HttpError(response.code, embeddedErr.take(240))
            }

            val firstChoice = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: throw AIVisionException.EmptyResponse()
            val finishReason = firstChoice["finish_reason"]?.jsonPrimitive?.contentOrNull
            val message = firstChoice["message"]?.jsonObject
                ?: throw AIVisionException.EmptyResponse()

            val refusal = message["refusal"]?.let { elem ->
                if (elem is JsonPrimitive && elem !is JsonNull) elem.contentOrNull.orEmpty() else ""
            }.orEmpty()

            val reasoningContent = (
                message["reasoning_content"]?.let { if (it is JsonPrimitive) it.contentOrNull else null }
                    ?: message["reasoning"]?.let { if (it is JsonPrimitive) it.contentOrNull else null }
                ).orEmpty()

            val contentElem: JsonElement? = message["content"]
            val contentText = when (contentElem) {
                is JsonPrimitive -> contentElem.contentOrNull.orEmpty()
                is JsonArray -> contentElem.mapNotNull { part ->
                    runCatching {
                        part.jsonObject["text"]?.jsonPrimitive?.contentOrNull
                            ?: part.jsonObject["content"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                }.joinToString("\n")
                else -> ""
            }

            val parsedCalls = mutableListOf<AIChatToolCall>()
            val rawCalls = runCatching { message["tool_calls"]?.jsonArray }.getOrNull()
            if (rawCalls != null) {
                for (elem in rawCalls) {
                    val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
                    val callId = obj["id"]?.jsonPrimitive?.contentOrNull ?: "call_${UUID.randomUUID().toString().take(8)}"
                    val fnObj = runCatching { obj["function"]?.jsonObject }.getOrNull() ?: continue
                    val fnName = fnObj["name"]?.jsonPrimitive?.contentOrNull ?: continue
                    val argsElem = fnObj["arguments"]
                    val argsStr = when (argsElem) {
                        is JsonPrimitive -> argsElem.contentOrNull ?: "{}"
                        is JsonObject -> argsElem.toString()
                        else -> "{}"
                    }
                    // Preserve full raw tool_call object (including Gemini extra_content / thought_signature)
                    val preservedRaw = buildJsonObject {
                        obj.forEach { (k, v) -> put(k, v) }
                        put("id", callId)
                        put("type", obj["type"]?.jsonPrimitive?.contentOrNull ?: "function")
                        put("function", buildJsonObject {
                            fnObj.forEach { (k, v) -> put(k, v) }
                            put("name", fnName)
                            put("arguments", argsStr)
                        })
                    }
                    parsedCalls.add(
                        AIChatToolCall(
                            id = callId,
                            name = fnName,
                            argumentsJson = argsStr,
                            rawToolCallJson = preservedRaw
                        )
                    )
                }
            }

            AIChatCompletionResult(
                content = contentText,
                toolCalls = parsedCalls,
                finishReason = finishReason,
                reasoningContent = reasoningContent,
                refusal = refusal,
                extraContentJson = message["extra_content"]
            )
        }
    }

    // MARK: - Bulletproof Balanced-Brace JSON Extraction & Lenient Decoding

    fun extractJsonObject(text: String): String {
        val cleaned = text
            .replace(Regex("```json", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()

        val candidates = mutableListOf<String>()
        var depth = 0
        var inString = false
        var escaped = false
        var startIdx = -1

        for (i in cleaned.indices) {
            val ch = cleaned[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) startIdx = i
                    depth += 1
                }
                '}' -> if (depth > 0) {
                    depth -= 1
                    if (depth == 0 && startIdx >= 0) {
                        candidates.add(cleaned.substring(startIdx, i + 1))
                        startIdx = -1
                    }
                }
            }
        }

        for (c in candidates.asReversed()) {
            if (runCatching { json.parseToJsonElement(c).jsonObject }.isSuccess) {
                return c
            }
        }
        return candidates.firstOrNull() ?: cleaned
    }

    fun parseMealAnalysis(rawText: String): MealAnalysisResult {
        val jsonStr = extractJsonObject(rawText)
        val root = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull()
            ?: throw AIVisionException.InvalidJson(rawText)

        val rawArray = runCatching {
            (root["items"] ?: root["foods"] ?: root["dishes"])?.jsonArray
        }.getOrNull().orEmpty()

        val parsedItems = mutableListOf<MealFoodItem>()
        for (elem in rawArray) {
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
            val name = (strVal(obj["name"]) ?: strVal(obj["food"]) ?: strVal(obj["title"])).orEmpty().trim()
            val grams = max(1, (numVal(obj["estimatedGrams"]) ?: numVal(obj["estimated_grams"]) ?: numVal(obj["grams"]) ?: numVal(obj["weight_g"]) ?: 100.0).roundToInt())
            val calories = max(0.0, numVal(obj["calories"]) ?: numVal(obj["kcal"]) ?: numVal(obj["energy_kcal"]) ?: 0.0)
            val protein = max(0.0, numVal(obj["proteinGrams"]) ?: numVal(obj["protein_grams"]) ?: numVal(obj["protein"]) ?: 0.0)
            val carbs = max(0.0, numVal(obj["carbsGrams"]) ?: numVal(obj["carbs_grams"]) ?: numVal(obj["carbs"]) ?: numVal(obj["carbohydrates"]) ?: 0.0)
            val fat = max(0.0, numVal(obj["fatGrams"]) ?: numVal(obj["fat_grams"]) ?: numVal(obj["fat"]) ?: 0.0)
            if (name.isEmpty() && calories <= 0.0) continue
            parsedItems.add(
                MealFoodItem(
                    name = name.ifEmpty { "餐食条目" },
                    estimatedGrams = grams,
                    calories = calories,
                    proteinGrams = protein,
                    carbsGrams = carbs,
                    fatGrams = fat
                )
            )
        }

        val rawTitle = (strVal(root["title"]) ?: strVal(root["meal_name"]) ?: strVal(root["name"])).orEmpty().trim()
        if (parsedItems.isEmpty()) {
            val topCal = max(0.0, numVal(root["calories"]) ?: numVal(root["totalCalories"]) ?: numVal(root["total_calories"]) ?: numVal(root["kcal"]) ?: 0.0)
            if (topCal > 0.0) {
                parsedItems.add(
                    MealFoodItem(
                        name = rawTitle.ifEmpty { "餐食记录" },
                        estimatedGrams = max(1, (numVal(root["estimatedGrams"]) ?: numVal(root["grams"]) ?: 250.0).roundToInt()),
                        calories = topCal,
                        proteinGrams = max(0.0, numVal(root["proteinGrams"]) ?: numVal(root["protein"]) ?: 0.0),
                        carbsGrams = max(0.0, numVal(root["carbsGrams"]) ?: numVal(root["carbs"]) ?: 0.0),
                        fatGrams = max(0.0, numVal(root["fatGrams"]) ?: numVal(root["fat"]) ?: 0.0)
                    )
                )
            }
        }

        if (parsedItems.isEmpty()) {
            throw AIVisionException.InvalidJson("模型未识别出具体食物条目")
        }

        val finalTitle = rawTitle.ifEmpty { parsedItems.take(2).joinToString("、") { it.name } }
        val summary = (strVal(root["summary"]) ?: strVal(root["comment"])).orEmpty().trim()
        val confidence = (strVal(root["confidenceNote"]) ?: strVal(root["confidence_note"]) ?: "按照片常规份量估算").trim()

        return MealAnalysisResult(
            title = finalTitle,
            items = parsedItems,
            summary = summary,
            confidenceNote = confidence
        )
    }

    fun parseBodyFatAnalysis(rawText: String, sex: BodySex): BodyFatAnalysisResult {
        val jsonStr = extractJsonObject(rawText)
        val root = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull()
            ?: throw AIVisionException.InvalidJson(rawText)
        val rawPercent = numVal(root["estimatedPercent"])
            ?: numVal(root["estimated_percent"])
            ?: numVal(root["bodyFatPercent"])
            ?: numVal(root["body_fat_percent"])
            ?: throw AIVisionException.InvalidJson(rawText)

        val tiers = BodyCompositionAdvisor.tiers(sex)
        val clamped = kotlin.math.round(rawPercent.coerceIn(5.0, 55.0) * 10.0) / 10.0
        val matched = BodyCompositionAdvisor.matchedTier(clamped, sex)
        val rawIdx = (numVal(root["tierIndex"]) ?: numVal(root["tier_index"]))?.roundToInt()
        val idx = rawIdx?.takeIf { it in tiers.indices } ?: matched.index
        val tier = tiers[idx]
        val low = numVal(root["rangeLow"]) ?: numVal(root["range_low"]) ?: tier.low
        val high = numVal(root["rangeHigh"]) ?: numVal(root["range_high"]) ?: tier.high

        return BodyFatAnalysisResult(
            estimatedPercent = clamped,
            rangeLow = min(low, high),
            rangeHigh = max(low, high),
            tierIndex = idx,
            tierTitle = (strVal(root["tierTitle"]) ?: strVal(root["tier_title"]))?.takeIf { it.isNotBlank() } ?: tier.title,
            visualObservations = (strVal(root["visualObservations"]) ?: strVal(root["visual_observations"]))?.takeIf { it.isNotBlank() } ?: tier.visualTraits,
            advice = strVal(root["advice"])?.takeIf { it.isNotBlank() } ?: "结合体重 7 日趋势与围度变化持续观察，更有参考价值。",
            confidenceNote = (strVal(root["confidenceNote"]) ?: strVal(root["confidence_note"]))?.takeIf { it.isNotBlank() } ?: "视觉估脂受光线、姿势与肌肉量影响，仅供日常健身参考。"
        )
    }

    fun parseExpenseResult(rawText: String, rawSnippet: String): ParsedExpense {
        val jsonStr = extractJsonObject(rawText)
        val root = runCatching { json.parseToJsonElement(jsonStr).jsonObject }.getOrNull()
            ?: throw AIVisionException.InvalidJson(rawText)
        val amount = numVal(root["amount"]) ?: throw AIVisionException.InvalidJson(rawText)
        val category = ExpenseCategory.fromRaw(strVal(root["category"]))
        val isIncome = (root["isIncome"] as? JsonPrimitive)?.booleanOrNull
            ?: (root["is_income"] as? JsonPrimitive)?.booleanOrNull
            ?: (category == ExpenseCategory.INCOME)
        val merchant = strVal(root["merchant"]).orEmpty().trim()
        val note = strVal(root["note"]).orEmpty().trim()

        return ParsedExpense(
            amount = abs(amount),
            isIncome = isIncome,
            merchant = merchant.ifEmpty { "未知消费" },
            category = category,
            source = PaymentSource.SCREENSHOT,
            occurredAt = System.currentTimeMillis(),
            note = note,
            rawSnippet = rawSnippet
        )
    }

    private fun isVisionUnsupportedError(lower: String): Boolean {
        val markers = listOf(
            "image_url",
            "does not support image",
            "not support image",
            "vision",
            "multimodal",
            "unknown variant `image_url`",
            "invalid content type",
            "only support text"
        )
        return markers.any { lower.contains(it) }
    }

    private fun extractApiErrorMessage(raw: String): String {
        val parsed = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
        val msg = parsed?.get("error")?.let { runCatching { it.jsonObject["message"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
            ?: parsed?.get("message")?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        return (msg?.takeIf { it.isNotBlank() } ?: raw.ifBlank { "Unknown error" }).take(240)
    }

    private fun makeTinyVisionProbeDataUrl(): String {
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(255, 149, 0))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
        bmp.recycle()
        return "data:image/jpeg;base64,${Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)}"
    }

    private fun strVal(elem: JsonElement?): String? {
        if (elem == null || elem is JsonNull) return null
        return (elem as? JsonPrimitive)?.contentOrNull
    }

    private fun numVal(elem: JsonElement?): Double? {
        if (elem == null || elem is JsonNull) return null
        val p = elem as? JsonPrimitive ?: return null
        p.doubleOrNull?.let { return it }
        val s = p.contentOrNull?.trim()?.replace(",", "") ?: return null
        s.toDoubleOrNull()?.let { return it }
        return numberRegex.find(s)?.value?.toDoubleOrNull()
    }
}
