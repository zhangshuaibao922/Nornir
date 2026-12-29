import Foundation
import UIKit

struct MealAnalysisResult: Codable, Sendable {
    let title: String
    let items: [MealFoodItem]
    let summary: String
    let confidenceNote: String

    var totalCalories: Double { items.reduce(0) { $0 + $1.calories } }
    var totalProtein: Double { items.reduce(0) { $0 + $1.proteinGrams } }
    var totalCarbs: Double { items.reduce(0) { $0 + $1.carbsGrams } }
    var totalFat: Double { items.reduce(0) { $0 + $1.fatGrams } }
}

struct BodyFatAnalysisResult: Codable, Sendable {
    let estimatedPercent: Double
    let rangeLow: Double
    let rangeHigh: Double
    let tierIndex: Int
    let tierTitle: String
    let visualObservations: String
    let advice: String
    let confidenceNote: String

    var rangeLabel: String {
        let lowInt = Int(rangeLow.rounded())
        let highInt = Int(rangeHigh.rounded())
        return "\(lowInt)%~\(highInt)%"
    }
}

struct AIChatToolCall: Codable, Hashable, Sendable, Identifiable {
    let id: String
    let name: String
    let argumentsJSON: String
    /// Raw wire dictionary serialized as JSON bytes so vendor-specific fields
    /// (e.g. Gemini `extra_content.google.thought_signature`) survive tool-call round-trips verbatim.
    let rawObjectData: Data?

    init(id: String, name: String, argumentsJSON: String, rawObjectData: Data? = nil) {
        self.id = id
        self.name = name
        self.argumentsJSON = argumentsJSON
        self.rawObjectData = rawObjectData
    }
}

struct AIChatCompletionResult: Sendable {
    let content: String
    let toolCalls: [AIChatToolCall]
    let finishReason: String?
    let reasoningContent: String
    let refusal: String
    let extraContentData: Data?

    init(
        content: String,
        toolCalls: [AIChatToolCall],
        finishReason: String?,
        reasoningContent: String = "",
        refusal: String = "",
        extraContentData: Data? = nil
    ) {
        self.content = content
        self.toolCalls = toolCalls
        self.finishReason = finishReason
        self.reasoningContent = reasoningContent
        self.refusal = refusal
        self.extraContentData = extraContentData
    }
}

struct AICapabilityTestResult: Sendable {
    let textOK: Bool
    let textDetail: String
    let toolsOK: Bool
    let toolsDetail: String
    let visionOK: Bool
    let visionDetail: String
}

enum AIVisionError: LocalizedError, Sendable {
    case missingConfiguration
    case invalidEndpoint
    case imageCompressionFailed
    case visionUnsupported(String)
    case httpError(Int, String)
    case modelRefused(String)
    case tokenLimitExhausted
    case emptyResponse
    case invalidJSON(String)

    var errorDescription: String? {
        switch self {
        case .missingConfiguration:
            return "请先在「设置 → AI 助手与智能识别」中填写你的 API Key。"
        case .invalidEndpoint:
            return "API Base URL 格式不正确，请检查设置。"
        case .imageCompressionFailed:
            return "图片压缩失败，请重试拍摄。"
        case .visionUnsupported(let modelName):
            return "当前模型（\(modelName)）不支持图片输入，请在设置中更换视觉模型，或填写「识图专用模型」。"
        case .httpError(let code, let detail):
            return "模型服务返回错误（HTTP \(code)）：\(detail)"
        case .modelRefused(let reason):
            return "模型拒绝识别此内容：\(reason.prefix(120))"
        case .tokenLimitExhausted:
            return "模型思考长度超限未输出正文，请点击重试，或在设置中更换响应更快的视觉模型。"
        case .emptyResponse:
            return "模型返回了空内容，请重试或检查模型名称与权限。"
        case .invalidJSON(let snippet):
            return "无法解析模型返回结果：\(snippet.prefix(120))"
        }
    }
}

enum AIVisionService {
    /// Compresses a photo to <= 1024px long edge (~100–180 KB) for fast, crisp vision upload and compact storage.
    static func compressPhoto(_ image: UIImage, maxDimension: CGFloat = 1024, quality: CGFloat = 0.78) -> Data? {
        let size = image.size
        guard size.width > 0, size.height > 0 else { return image.jpegData(compressionQuality: quality) }
        let scale = min(1.0, maxDimension / max(size.width, size.height))
        let targetSize = CGSize(width: max(1, floor(size.width * scale)), height: max(1, floor(size.height * scale)))

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        format.opaque = true
        let renderer = UIGraphicsImageRenderer(size: targetSize, format: format)
        let resized = renderer.image { _ in
            UIColor.white.setFill()
            UIRectFill(CGRect(origin: .zero, size: targetSize))
            image.draw(in: CGRect(origin: .zero, size: targetSize))
        }
        return resized.jpegData(compressionQuality: quality)
    }

    static func testConnection(config: AIConfigurationSnapshot) async throws -> String {
        guard config.isConfigured else { throw AIVisionError.missingConfiguration }
        let payload: [String: Any] = [
            "model": config.modelName,
            "max_tokens": 128,
            "temperature": 0,
            "messages": [
                ["role": "user", "content": "请仅回复 OK"]
            ]
        ]
        let result = try await executeChatWithCompatibilityRetry(
            payload: payload,
            config: config,
            maxTokens: 128,
            expectJSON: false,
            isVision: false
        )
        return result.content.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Tests text chat, OpenAI Function Calling, and vision input using tiny synthetic data (zero personal data).
    static func testCapabilities(config: AIConfigurationSnapshot) async -> AICapabilityTestResult {
        guard config.isConfigured else {
            return AICapabilityTestResult(
                textOK: false,
                textDetail: AIVisionError.missingConfiguration.localizedDescription,
                toolsOK: false,
                toolsDetail: "未配置 API Key",
                visionOK: false,
                visionDetail: "未配置 API Key"
            )
        }

        let textResult: (Bool, String)
        do {
            let reply = try await testConnection(config: config)
            textResult = (true, "响应正常（\(reply.prefix(24))）")
        } catch {
            return AICapabilityTestResult(
                textOK: false,
                textDetail: error.localizedDescription,
                toolsOK: false,
                toolsDetail: "文本连接失败，跳过工具检测",
                visionOK: false,
                visionDetail: "文本连接失败，跳过识图检测"
            )
        }

        let pingTool: [[String: Any]] = [[
            "type": "function",
            "function": [
                "name": "ping",
                "description": "健康检查工具，无任何个人数据，直接调用即可。",
                "parameters": [
                    "type": "object",
                    "properties": [
                        "echo": ["type": "string"]
                    ],
                    "required": ["echo"],
                    "additionalProperties": false
                ] as [String: Any]
            ] as [String: Any]
        ]]

        let toolsResult: (Bool, String)
        do {
            let payloadData = try buildToolChatPayloadData(
                messages: [
                    ["role": "system", "content": "请直接调用 ping 工具，参数 echo 填 ok。"],
                    ["role": "user", "content": "测试工具调用"]
                ],
                tools: pingTool,
                config: config,
                temperature: 0,
                maxTokens: 512
            )
            let result = try await sendToolChatCompletion(
                payloadData: payloadData,
                config: config,
                maxTokens: 512
            )
            if result.toolCalls.contains(where: { $0.name == "ping" }) {
                toolsResult = (true, "支持 Function Calling（可直接读写记录）")
            } else {
                toolsResult = (false, "模型未触发工具调用，建议选用支持 Function Calling 的模型")
            }
        } catch {
            toolsResult = (false, "当前模型暂不支持工具调用：\(error.localizedDescription)")
        }

        let visionConfig = config.forVision()
        let visionResult: (Bool, String)
        do {
            let probeDataURL = makeTinyVisionProbeDataURL()
            let visionPayload: [String: Any] = [
                "model": visionConfig.modelName,
                "max_tokens": 256,
                "temperature": 0,
                "messages": [
                    [
                        "role": "user",
                        "content": [
                            ["type": "text", "text": "这张纯色图片是什么颜色？用不超过6个字回答。"],
                            ["type": "image_url", "image_url": ["url": probeDataURL]]
                        ]
                    ]
                ]
            ]
            let res = try await executeChatWithCompatibilityRetry(
                payload: visionPayload,
                config: visionConfig,
                maxTokens: 256,
                expectJSON: false,
                isVision: true
            )
            let reply = res.content.trimmingCharacters(in: .whitespacesAndNewlines)
            visionResult = (true, "支持图片识别（\(visionConfig.modelName)：\(reply.prefix(16))）")
        } catch {
            visionResult = (false, error.localizedDescription)
        }

        return AICapabilityTestResult(
            textOK: textResult.0,
            textDetail: textResult.1,
            toolsOK: toolsResult.0,
            toolsDetail: toolsResult.1,
            visionOK: visionResult.0,
            visionDetail: visionResult.1
        )
    }

    static func analyzeMealPhoto(
        imageData: Data,
        extraHint: String = "",
        config: AIConfigurationSnapshot
    ) async throws -> MealAnalysisResult {
        let visionConfig = config.forVision()
        guard visionConfig.isConfigured else { throw AIVisionError.missingConfiguration }

        let safeImageData = ensureReasonableUploadJPEG(imageData)
        NornirLogStore.shared.info(.ai, "开始拍餐识图 host=\(visionConfig.displayHost) model=\(visionConfig.modelName) imageKB=\(safeImageData.count / 1024)")
        let base64 = safeImageData.base64EncodedString()
        let dataURL = "data:image/jpeg;base64,\(base64)"

        var userPrompt = """
        请识别照片中的全部食物与饮品，按常见中餐/西餐份量合理估算每一项的克重、热量（千卡 kcal）及三大营养素（蛋白质、碳水、脂肪，单位克）。
        若照片中拍到了包装食品/饮品的品牌规格或「营养成分表」（能量单位多为千焦 kJ），请优先按包装实际标注与净含量精准换算（1 kcal ≈ 4.184 kJ），不要脱离标签随意估算。
        直接输出一个紧凑的纯 JSON 对象，不要 markdown 代码块或额外解释，字段格式：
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
        """

        let trimmedHint = extraHint.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedHint.isEmpty {
            userPrompt += "\n用户补充说明（请严格纳入估算）：\(trimmedHint)"
        }

        let payload: [String: Any] = [
            "model": visionConfig.modelName,
            "temperature": 0.2,
            "max_tokens": 2400,
            "messages": [
                [
                    "role": "system",
                    "content": "你是严谨的注册营养师与食物视觉估算助手。请直接输出合法 JSON 对象，无需冗长解释。"
                ],
                [
                    "role": "user",
                    "content": [
                        ["type": "text", "text": userPrompt],
                        ["type": "image_url", "image_url": ["url": dataURL]]
                    ]
                ]
            ]
        ]

        let result = try await executeChatWithCompatibilityRetry(
            payload: payload,
            config: visionConfig,
            maxTokens: 2400,
            expectJSON: true,
            isVision: true
        )

        do {
            return try parseMealAnalysis(from: result.content)
        } catch {
            // If output was truncated by length limit, retry once with a larger token budget.
            if result.finishReason == "length" {
                let retryResult = try await executeChatWithCompatibilityRetry(
                    payload: payload,
                    config: visionConfig,
                    maxTokens: 4096,
                    expectJSON: true,
                    isVision: true,
                    forceBudgetOverride: 4096
                )
                return try parseMealAnalysis(from: retryResult.content)
            }
            // Fallback: check reasoningContent if model placed the JSON there.
            if !result.reasoningContent.isEmpty,
               let recovered = try? parseMealAnalysis(from: result.reasoningContent) {
                return recovered
            }
            throw error
        }
    }

    static func analyzeNutritionLabelPhoto(
        imageData: Data,
        barcode: String = "",
        config: AIConfigurationSnapshot
    ) async throws -> MealAnalysisResult {
        var hint = "这是一张包装食品/饮品的营养成分表或包装照片。"
        if !barcode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            hint += "商品条码：\(barcode)。"
        }
        hint += "请严格读取包装印刷的「营养成分表」与「净含量」：能量为千焦(kJ)时必须按 1 kcal = 4.184 kJ 换算为千卡；若看到净含量请换算为整瓶/整袋总量并在 confidenceNote 写明换算公式；未检出或标注 0 的项目必须输出 0，严禁凭空编造数值。"
        return try await analyzeMealPhoto(imageData: imageData, extraHint: hint, config: config)
    }

    static func analyzeBodyFatPhoto(
        imageData: Data,
        sex: BodySex,
        heightCm: Double = 0,
        weightKg: Double = 0,
        extraHint: String = "",
        config: AIConfigurationSnapshot
    ) async throws -> BodyFatAnalysisResult {
        let visionConfig = config.forVision()
        guard visionConfig.isConfigured else { throw AIVisionError.missingConfiguration }

        let safeImageData = ensureReasonableUploadJPEG(imageData)
        NornirLogStore.shared.info(.ai, "开始体脂识图 host=\(visionConfig.displayHost) model=\(visionConfig.modelName) imageKB=\(safeImageData.count / 1024)")
        let base64 = safeImageData.base64EncodedString()
        let dataURL = "data:image/jpeg;base64,\(base64)"
        let tiers = BodyCompositionAdvisor.tiers(for: sex)
        let tierReference = tiers
            .map { "\($0.index): \($0.rangeLabel) \($0.title)（\($0.visualTraits)）" }
            .joined(separator: "\n")

        var profileParts: [String] = ["性别：\(sex.title)"]
        if heightCm > 0 { profileParts.append("身高：\(Int(heightCm.rounded()))cm") }
        if weightKg > 0 { profileParts.append(String(format: "近期体重：%.1fkg", weightKg)) }
        let trimmedHint = extraHint.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedHint.isEmpty { profileParts.append("用户补充：\(trimmedHint)") }

        let userPrompt = """
        请根据这张健身/体型参考照片（主要是腰腹部与躯干皮下脂肪视觉特征），对照下方 9 档体脂率对照标准，客观给出大致的视觉体脂率估算。
        用户信息：\(profileParts.joined(separator: "，"))

        9 档对照标准（tierIndex 为 0~8）：
        \(tierReference)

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
        """

        let payload: [String: Any] = [
            "model": visionConfig.modelName,
            "temperature": 0.2,
            "max_tokens": 2048,
            "messages": [
                [
                    "role": "system",
                    "content": "你是客观、专业且注重隐私尊重的体态与健身视觉估算助手。请直接返回合法 JSON。"
                ],
                [
                    "role": "user",
                    "content": [
                        ["type": "text", "text": userPrompt],
                        ["type": "image_url", "image_url": ["url": dataURL]]
                    ]
                ]
            ]
        ]

        let result = try await executeChatWithCompatibilityRetry(
            payload: payload,
            config: visionConfig,
            maxTokens: 2048,
            expectJSON: true,
            isVision: true
        )

        do {
            return try parseBodyFatAnalysis(from: result.content, sex: sex)
        } catch {
            if result.finishReason == "length" {
                let retryResult = try await executeChatWithCompatibilityRetry(
                    payload: payload,
                    config: visionConfig,
                    maxTokens: 4096,
                    expectJSON: true,
                    isVision: true,
                    forceBudgetOverride: 4096
                )
                return try parseBodyFatAnalysis(from: retryResult.content, sex: sex)
            }
            if !result.reasoningContent.isEmpty,
               let recovered = try? parseBodyFatAnalysis(from: result.reasoningContent, sex: sex) {
                return recovered
            }
            throw error
        }
    }

    static func extractExpenseFromText(
        _ rawText: String,
        config: AIConfigurationSnapshot
    ) async throws -> ParsedExpense {
        guard config.isConfigured else { throw AIVisionError.missingConfiguration }

        let prompt = """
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
        \(rawText)
        """

        let payload: [String: Any] = [
            "model": config.modelName,
            "temperature": 0.0,
            "max_tokens": 1024,
            "messages": [
                ["role": "system", "content": "你是精准的中文财务记账解析器，只返回合法 JSON。"],
                ["role": "user", "content": prompt]
            ]
        ]

        let result = try await executeChatWithCompatibilityRetry(
            payload: payload,
            config: config,
            maxTokens: 1024,
            expectJSON: true,
            isVision: false
        )
        return try parseExpenseResult(from: result.content, rawSnippet: String(rawText.prefix(240)))
    }

    // MARK: - OpenAI-Compatible Transport (Shared Chat, Vision & Function Calling)

    static func buildToolChatPayloadData(
        messages: [[String: Any]],
        tools: [[String: Any]],
        config: AIConfigurationSnapshot,
        temperature: Double = 0.2,
        maxTokens: Int = 3072
    ) throws -> Data {
        var payload: [String: Any] = [
            "model": config.modelName,
            "messages": messages,
            "temperature": temperature,
            "max_tokens": maxTokens
        ]
        if !tools.isEmpty {
            payload["tools"] = tools
            payload["tool_choice"] = "auto"
            payload["parallel_tool_calls"] = false
        }
        return try JSONSerialization.data(withJSONObject: payload)
    }

    static func sendToolChatCompletion(
        payloadData: Data,
        config: AIConfigurationSnapshot,
        maxTokens: Int = 3072,
        isVision: Bool = false
    ) async throws -> AIChatCompletionResult {
        guard config.isConfigured else { throw AIVisionError.missingConfiguration }
        guard let dict = (try? JSONSerialization.jsonObject(with: payloadData)) as? [String: Any] else {
            return try await executeRawChatCompletion(bodyData: payloadData, config: config, isVision: isVision)
        }
        return try await executeChatWithCompatibilityRetry(
            payload: dict,
            config: config,
            maxTokens: maxTokens,
            expectJSON: false,
            isVision: isVision,
            allowToolCallsWithoutContent: true
        )
    }

    /// Unified compatibility & reasoning-model resilience layer for all chat, vision, and tool calls.
    private static func executeChatWithCompatibilityRetry(
        payload: [String: Any],
        config: AIConfigurationSnapshot,
        maxTokens: Int,
        expectJSON: Bool,
        isVision: Bool,
        allowToolCallsWithoutContent: Bool = false,
        forceBudgetOverride: Int? = nil
    ) async throws -> AIChatCompletionResult {
        guard config.isConfigured else { throw AIVisionError.missingConfiguration }

        var currentPayload = payload
        var activeMaxTokens = forceBudgetOverride ?? maxTokens
        if let override = forceBudgetOverride {
            if currentPayload["max_completion_tokens"] != nil {
                currentPayload["max_completion_tokens"] = override
            } else {
                currentPayload["max_tokens"] = override
            }
        }

        var didRetryForLength = false
        var compatibilityAttempts = 0

        while true {
            let bodyData = try JSONSerialization.data(withJSONObject: currentPayload)
            do {
                let result = try await executeRawChatCompletion(
                    bodyData: bodyData,
                    config: config,
                    isVision: isVision
                )

                let trimmedContent = result.content.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmedContent.isEmpty || (allowToolCallsWithoutContent && !result.toolCalls.isEmpty) {
                    return result
                }

                // Surface explicit refusal directly instead of generic empty response
                if !result.refusal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    throw AIVisionError.modelRefused(result.refusal)
                }

                // If JSON is expected and reasoning_content already contains a valid JSON object, recover immediately
                if expectJSON && !result.reasoningContent.isEmpty {
                    let candidate = extractJSONObject(from: result.reasoningContent)
                    if let d = candidate.data(using: .utf8),
                       (try? JSONSerialization.jsonObject(with: d)) is [String: Any] {
                        return AIChatCompletionResult(
                            content: candidate,
                            toolCalls: result.toolCalls,
                            finishReason: result.finishReason,
                            reasoningContent: result.reasoningContent,
                            refusal: result.refusal
                        )
                    }
                }

                // Reasoning/thinking models often spend all tokens in `reasoning_content` and return empty `content`
                // with `finish_reason == "length"`. Retry once with a higher token budget + concise reminder.
                if !didRetryForLength && (result.finishReason == "length" || !result.reasoningContent.isEmpty) {
                    NornirLogStore.shared.warn(.ai, "空正文自动扩额重试 model=\(config.modelName) finish=\(result.finishReason ?? "nil") reasoningChars=\(result.reasoningContent.count) nextMax=\(max(4096, activeMaxTokens * 2))")
                    didRetryForLength = true
                    activeMaxTokens = max(4096, activeMaxTokens * 2)
                    if currentPayload["max_completion_tokens"] != nil {
                        currentPayload["max_completion_tokens"] = activeMaxTokens
                    } else {
                        currentPayload["max_tokens"] = activeMaxTokens
                    }
                    if var msgs = currentPayload["messages"] as? [[String: Any]], !msgs.isEmpty {
                        msgs.insert(
                            ["role": "system", "content": "请直接输出最终结果，避免冗长思考过程。"],
                            at: 0
                        )
                        currentPayload["messages"] = msgs
                    }
                    continue
                }

                if result.finishReason == "length" || !result.reasoningContent.isEmpty {
                    throw AIVisionError.tokenLimitExhausted
                }
                throw AIVisionError.emptyResponse
            } catch let AIVisionError.httpError(code, detail) where (code == 400 || code == 422) && compatibilityAttempts < 3 {
                let lower = detail.lowercased()

                // Detect text-only models rejecting image_url immediately with an actionable message
                if isVision && isVisionUnsupportedError(lower) {
                    throw AIVisionError.visionUnsupported(config.modelName)
                }

                var adjusted = false
                if (lower.contains("max_tokens") || lower.contains("max_completion_tokens")) && currentPayload["max_tokens"] != nil {
                    currentPayload.removeValue(forKey: "max_tokens")
                    currentPayload["max_completion_tokens"] = activeMaxTokens
                    adjusted = true
                }
                if lower.contains("temperature") && currentPayload["temperature"] != nil {
                    currentPayload.removeValue(forKey: "temperature")
                    adjusted = true
                }
                if lower.contains("parallel_tool_calls") && currentPayload["parallel_tool_calls"] != nil {
                    currentPayload.removeValue(forKey: "parallel_tool_calls")
                    adjusted = true
                }
                if lower.contains("response_format") && currentPayload["response_format"] != nil {
                    currentPayload.removeValue(forKey: "response_format")
                    adjusted = true
                }
                if lower.contains("reasoning_effort") && currentPayload["reasoning_effort"] != nil {
                    currentPayload.removeValue(forKey: "reasoning_effort")
                    adjusted = true
                }
                // Some proxies cap max_tokens below 4096 on retry; fall back to 2048 if they complain about max_tokens range
                if !adjusted && (lower.contains("max_tokens") || lower.contains("max_completion_tokens")) && activeMaxTokens > 2048 {
                    activeMaxTokens = 2048
                    if currentPayload["max_completion_tokens"] != nil {
                        currentPayload["max_completion_tokens"] = activeMaxTokens
                    } else {
                        currentPayload["max_tokens"] = activeMaxTokens
                    }
                    adjusted = true
                }

                if adjusted {
                    NornirLogStore.shared.warn(.ai, "HTTP \(code) 参数兼容自动重试 #\(compatibilityAttempts + 1) model=\(config.modelName)")
                    compatibilityAttempts += 1
                    continue
                }
                NornirLogStore.shared.error(.ai, "HTTP \(code) 请求失败 model=\(config.modelName) detail=\(detail.prefix(160))")
                throw AIVisionError.httpError(code, detail)
            }
        }
    }

    private static func executeRawChatCompletion(
        bodyData: Data,
        config: AIConfigurationSnapshot,
        isVision: Bool
    ) async throws -> AIChatCompletionResult {
        let normalizedBase = config.baseURL.hasSuffix("/")
            ? String(config.baseURL.dropLast())
            : config.baseURL
        let endpointString = normalizedBase.hasSuffix("/chat/completions")
            ? normalizedBase
            : "\(normalizedBase)/chat/completions"

        guard let url = URL(string: endpointString) else {
            throw AIVisionError.invalidEndpoint
        }

        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 90
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("Bearer \(config.apiKey)", forHTTPHeaderField: "Authorization")
        request.httpBody = bodyData

        let (data, response) = try await URLSession.shared.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw AIVisionError.emptyResponse
        }

        guard (200..<300).contains(http.statusCode) else {
            let cleanErr = extractAPIErrorMessage(from: data)
            if isVision && isVisionUnsupportedError(cleanErr.lowercased()) {
                throw AIVisionError.visionUnsupported(config.modelName)
            }
            throw AIVisionError.httpError(http.statusCode, cleanErr)
        }

        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw AIVisionError.emptyResponse
        }

        // Some gateways return HTTP 200 with an embedded {"error": {"message": ...}} body
        if let errObj = root["error"] as? [String: Any],
           let errMsg = errObj["message"] as? String, !errMsg.isEmpty {
            if isVision && isVisionUnsupportedError(errMsg.lowercased()) {
                throw AIVisionError.visionUnsupported(config.modelName)
            }
            throw AIVisionError.httpError(http.statusCode, String(errMsg.prefix(240)))
        }

        guard let choices = root["choices"] as? [[String: Any]],
              let firstChoice = choices.first,
              let message = firstChoice["message"] as? [String: Any] else {
            throw AIVisionError.emptyResponse
        }

        let finishReason = firstChoice["finish_reason"] as? String
        let refusal = (message["refusal"] as? String) ?? ""
        let reasoningContent = (message["reasoning_content"] as? String)
            ?? (message["reasoning"] as? String)
            ?? ""

        let contentText: String
        if let str = message["content"] as? String {
            contentText = str
        } else if let parts = message["content"] as? [[String: Any]] {
            contentText = parts.compactMap { part in
                (part["text"] as? String)
                    ?? (part["content"] as? String)
            }.joined(separator: "\n")
        } else {
            contentText = ""
        }

        var parsedToolCalls: [AIChatToolCall] = []
        if let rawCalls = message["tool_calls"] as? [[String: Any]] {
            for call in rawCalls {
                let callID = (call["id"] as? String) ?? "call_\(UUID().uuidString.prefix(8))"
                if let fn = call["function"] as? [String: Any],
                   let name = fn["name"] as? String {
                    let argsString: String
                    if let s = fn["arguments"] as? String {
                        argsString = s
                    } else if let dict = fn["arguments"],
                              let d = try? JSONSerialization.data(withJSONObject: dict),
                              let s = String(data: d, encoding: .utf8) {
                        argsString = s
                    } else {
                        argsString = "{}"
                    }
                    var normalizedCall = call
                    normalizedCall["id"] = callID
                    normalizedCall["type"] = (call["type"] as? String) ?? "function"
                    var normalizedFn = fn
                    normalizedFn["name"] = name
                    normalizedFn["arguments"] = argsString
                    normalizedCall["function"] = normalizedFn
                    let rawData = try? JSONSerialization.data(withJSONObject: normalizedCall)
                    parsedToolCalls.append(
                        AIChatToolCall(
                            id: callID,
                            name: name,
                            argumentsJSON: argsString,
                            rawObjectData: rawData
                        )
                    )
                }
            }
        }

        let extraContentData: Data? = {
            guard let extra = message["extra_content"],
                  JSONSerialization.isValidJSONObject(extra) else { return nil }
            return try? JSONSerialization.data(withJSONObject: extra)
        }()

        return AIChatCompletionResult(
            content: contentText,
            toolCalls: parsedToolCalls,
            finishReason: finishReason,
            reasoningContent: reasoningContent,
            refusal: refusal,
            extraContentData: extraContentData
        )
    }

    // MARK: - Bulletproof JSON Extraction & Lenient Decoding

    /// Strips optional ```json fences and isolates a balanced top-level JSON object `{...}`.
    static func extractJSONObject(from text: String) -> String {
        let cleaned = text
            .replacingOccurrences(of: "```json", with: "", options: .caseInsensitive)
            .replacingOccurrences(of: "```", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        // Scan for balanced `{ ... }` objects respecting quoted strings & escapes.
        var candidates: [String] = []
        var depth = 0
        var inString = false
        var escaped = false
        var startIdx: String.Index? = nil

        for idx in cleaned.indices {
            let ch = cleaned[idx]
            if inString {
                if escaped {
                    escaped = false
                } else if ch == "\\" {
                    escaped = true
                } else if ch == "\"" {
                    inString = false
                }
                continue
            }

            if ch == "\"" {
                inString = true
            } else if ch == "{" {
                if depth == 0 {
                    startIdx = idx
                }
                depth += 1
            } else if ch == "}" {
                if depth > 0 {
                    depth -= 1
                    if depth == 0, let s = startIdx {
                        candidates.append(String(cleaned[s...idx]))
                        startIdx = nil
                    }
                }
            }
        }

        // Prefer the last valid JSON object (in case reasoning or prose had an earlier `{...}`)
        for candidate in candidates.reversed() {
            if let d = candidate.data(using: .utf8),
               (try? JSONSerialization.jsonObject(with: d)) is [String: Any] {
                return candidate
            }
        }
        if let first = candidates.first {
            return first
        }
        return cleaned
    }

    static func parseMealAnalysis(from rawText: String) throws -> MealAnalysisResult {
        let jsonString = extractJSONObject(from: rawText)
        guard let data = jsonString.data(using: .utf8),
              let dict = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            throw AIVisionError.invalidJSON(rawText)
        }

        let rawItems = (dict["items"] as? [[String: Any]])
            ?? (dict["foods"] as? [[String: Any]])
            ?? (dict["dishes"] as? [[String: Any]])
            ?? []

        var parsedItems: [MealFoodItem] = rawItems.compactMap { item in
            let name = (stringVal(item["name"]) ?? stringVal(item["food"]) ?? stringVal(item["title"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let grams = max(1, Int((numberVal(item["estimatedGrams"]) ?? numberVal(item["estimated_grams"]) ?? numberVal(item["grams"]) ?? numberVal(item["weight_g"]) ?? 100).rounded()))
            let calories = max(0, numberVal(item["calories"]) ?? numberVal(item["kcal"]) ?? numberVal(item["energy_kcal"]) ?? 0)
            let protein = max(0, numberVal(item["proteinGrams"]) ?? numberVal(item["protein_grams"]) ?? numberVal(item["protein"]) ?? 0)
            let carbs = max(0, numberVal(item["carbsGrams"]) ?? numberVal(item["carbs_grams"]) ?? numberVal(item["carbs"]) ?? numberVal(item["carbohydrates"]) ?? 0)
            let fat = max(0, numberVal(item["fatGrams"]) ?? numberVal(item["fat_grams"]) ?? numberVal(item["fat"]) ?? 0)

            guard !name.isEmpty || calories > 0 else { return nil }
            return MealFoodItem(
                name: name.isEmpty ? "餐食条目" : name,
                estimatedGrams: grams,
                calories: calories,
                proteinGrams: protein,
                carbsGrams: carbs,
                fatGrams: fat
            )
        }

        let rawTitle = (stringVal(dict["title"]) ?? stringVal(dict["meal_name"]) ?? stringVal(dict["name"]) ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        // Fallback if model returned top-level calories without an items array
        if parsedItems.isEmpty {
            let topCal = max(0, numberVal(dict["calories"]) ?? numberVal(dict["totalCalories"]) ?? numberVal(dict["total_calories"]) ?? numberVal(dict["kcal"]) ?? 0)
            if topCal > 0 {
                parsedItems = [
                    MealFoodItem(
                        name: rawTitle.isEmpty ? "餐食记录" : rawTitle,
                        estimatedGrams: max(1, Int((numberVal(dict["estimatedGrams"]) ?? numberVal(dict["grams"]) ?? 250).rounded())),
                        calories: topCal,
                        proteinGrams: max(0, numberVal(dict["proteinGrams"]) ?? numberVal(dict["protein"]) ?? 0),
                        carbsGrams: max(0, numberVal(dict["carbsGrams"]) ?? numberVal(dict["carbs"]) ?? 0),
                        fatGrams: max(0, numberVal(dict["fatGrams"]) ?? numberVal(dict["fat"]) ?? 0)
                    )
                ]
            }
        }

        guard !parsedItems.isEmpty else {
            throw AIVisionError.invalidJSON("模型未识别出具体食物条目")
        }

        let finalTitle = !rawTitle.isEmpty
            ? rawTitle
            : parsedItems.prefix(2).map(\.name).joined(separator: "、")
        let summary = (stringVal(dict["summary"]) ?? stringVal(dict["comment"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let confidence = (stringVal(dict["confidenceNote"]) ?? stringVal(dict["confidence_note"]) ?? "按照片常规份量估算").trimmingCharacters(in: .whitespacesAndNewlines)

        return MealAnalysisResult(
            title: finalTitle,
            items: parsedItems,
            summary: summary,
            confidenceNote: confidence
        )
    }

    static func parseBodyFatAnalysis(from rawText: String, sex: BodySex) throws -> BodyFatAnalysisResult {
        let jsonString = extractJSONObject(from: rawText)
        guard let data = jsonString.data(using: .utf8),
              let dict = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let rawPercent = numberVal(dict["estimatedPercent"]) ?? numberVal(dict["estimated_percent"]) ?? numberVal(dict["bodyFatPercent"]) ?? numberVal(dict["body_fat_percent"]) else {
            throw AIVisionError.invalidJSON(rawText)
        }

        let tiers = BodyCompositionAdvisor.tiers(for: sex)
        let clamped = min(55.0, max(5.0, (rawPercent * 10.0).rounded() / 10.0))
        let matched = BodyCompositionAdvisor.matchedTier(for: clamped, sex: sex)
        let rawIdx = (numberVal(dict["tierIndex"]) ?? numberVal(dict["tier_index"])).map { Int($0.rounded()) }
        let idx = (rawIdx != nil && (0..<tiers.count).contains(rawIdx!)) ? rawIdx! : matched.index
        let tier = tiers[idx]
        let low = numberVal(dict["rangeLow"]) ?? numberVal(dict["range_low"]) ?? tier.low
        let high = numberVal(dict["rangeHigh"]) ?? numberVal(dict["range_high"]) ?? tier.high

        return BodyFatAnalysisResult(
            estimatedPercent: clamped,
            rangeLow: min(low, high),
            rangeHigh: max(low, high),
            tierIndex: idx,
            tierTitle: (stringVal(dict["tierTitle"]) ?? stringVal(dict["tier_title"])).flatMap { $0.isEmpty ? nil : $0 } ?? tier.title,
            visualObservations: (stringVal(dict["visualObservations"]) ?? stringVal(dict["visual_observations"])).flatMap { $0.isEmpty ? nil : $0 } ?? tier.visualTraits,
            advice: (stringVal(dict["advice"])).flatMap { $0.isEmpty ? nil : $0 } ?? "结合体重 7 日趋势与围度变化持续观察，更有参考价值。",
            confidenceNote: (stringVal(dict["confidenceNote"]) ?? stringVal(dict["confidence_note"])).flatMap { $0.isEmpty ? nil : $0 } ?? "视觉估脂受光线、姿势与肌肉量影响，仅供日常健身参考。"
        )
    }

    static func parseExpenseResult(from rawText: String, rawSnippet: String) throws -> ParsedExpense {
        let jsonString = extractJSONObject(from: rawText)
        guard let data = jsonString.data(using: .utf8),
              let dict = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let amount = numberVal(dict["amount"]) else {
            throw AIVisionError.invalidJSON(rawText)
        }

        let category = ExpenseCategory(rawValue: stringVal(dict["category"]) ?? "other") ?? .other
        let isIncome = (dict["isIncome"] as? Bool) ?? (dict["is_income"] as? Bool) ?? (category == .income)
        let merchant = (stringVal(dict["merchant"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let note = (stringVal(dict["note"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)

        return ParsedExpense(
            amount: abs(amount),
            isIncome: isIncome,
            merchant: merchant.isEmpty ? "未知消费" : merchant,
            category: category,
            source: .screenshot,
            occurredAt: Date(),
            note: note,
            rawSnippet: rawSnippet
        )
    }

    // MARK: - Private Helpers

    private static func isVisionUnsupportedError(_ lower: String) -> Bool {
        let markers = [
            "image_url",
            "does not support image",
            "not support image",
            "vision",
            "multimodal",
            "unknown variant `image_url`",
            "invalid content type",
            "only support text"
        ]
        return markers.contains { lower.contains($0) }
    }

    private static func extractAPIErrorMessage(from data: Data) -> String {
        if let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            if let err = root["error"] as? [String: Any], let msg = err["message"] as? String, !msg.isEmpty {
                return String(msg.prefix(240))
            }
            if let msg = root["message"] as? String, !msg.isEmpty {
                return String(msg.prefix(240))
            }
        }
        let raw = String(data: data, encoding: .utf8) ?? "Unknown error"
        return String(raw.prefix(240))
    }

    private static func ensureReasonableUploadJPEG(_ data: Data) -> Data {
        // Re-compress only if raw data is unexpectedly huge (> 600 KB) or non-JPEG.
        guard data.count > 600_000, let img = UIImage(data: data), let recompressed = compressPhoto(img) else {
            return data
        }
        return recompressed
    }

    private static func makeTinyVisionProbeDataURL() -> String {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        format.opaque = true
        let img = UIGraphicsImageRenderer(size: CGSize(width: 32, height: 32), format: format).image { ctx in
            UIColor.systemOrange.setFill()
            ctx.fill(CGRect(x: 0, y: 0, width: 32, height: 32))
        }
        let data = img.jpegData(compressionQuality: 0.8) ?? Data()
        return "data:image/jpeg;base64,\(data.base64EncodedString())"
    }

    private static func stringVal(_ raw: Any?) -> String? {
        if let s = raw as? String { return s }
        if let n = raw as? NSNumber { return n.stringValue }
        return nil
    }

    private static func numberVal(_ raw: Any?) -> Double? {
        if let d = raw as? Double { return d }
        if let i = raw as? Int { return Double(i) }
        if let n = raw as? NSNumber { return n.doubleValue }
        if let s = raw as? String {
            let trimmed = s.trimmingCharacters(in: .whitespacesAndNewlines)
                .replacingOccurrences(of: ",", with: "")
            if let direct = Double(trimmed) { return direct }
            // Extract first signed decimal number inside strings like "240 kcal", "约180g", "17.5%"
            if let range = trimmed.range(of: #"-?\d+(\.\d+)?"#, options: .regularExpression) {
                return Double(trimmed[range])
            }
        }
        return nil
    }
}
