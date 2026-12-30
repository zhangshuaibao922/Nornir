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
    private static let kjPerKcal: Double = 4.184

    /// Compresses a photo to <= 1024px long edge (~100–180 KB) for compact local/CloudKit storage.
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

    /// Higher-clarity JPEG (<= 1536px @ 0.84) for Vision AI upload so small nutrition tables and food textures stay crisp.
    static func compressPhotoForVision(_ image: UIImage) -> Data? {
        compressPhoto(image, maxDimension: 1536, quality: 0.84)
    }

    /// Extracts on-device OCR text (free, offline) from a full-resolution or compressed meal/label image.
    static func extractMealOCRText(from image: UIImage) async -> String {
        guard let highResData = compressPhoto(image, maxDimension: 2048, quality: 0.90) ?? image.jpegData(compressionQuality: 0.90) else {
            return ""
        }
        return (try? await ExpenseParserService.recognizeText(from: highResData)) ?? ""
    }

    static func extractMealOCRText(from imageData: Data) async -> String {
        (try? await ExpenseParserService.recognizeText(from: imageData)) ?? ""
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
        ocrText: String = "",
        config: AIConfigurationSnapshot
    ) async throws -> MealAnalysisResult {
        let visionConfig = config.forVision()
        guard visionConfig.isConfigured else { throw AIVisionError.missingConfiguration }

        let safeImageData = ensureReasonableUploadJPEG(imageData)
        let resolvedOCR: String
        if !ocrText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            resolvedOCR = ocrText
        } else {
            resolvedOCR = await extractMealOCRText(from: safeImageData)
        }
        let ocrSummary = NutritionLabelOCRParser.parse(resolvedOCR)

        NornirLogStore.shared.info(
            .ai,
            "开始拍餐识图 host=\(visionConfig.displayHost) model=\(visionConfig.modelName) imageKB=\(safeImageData.count / 1024) ocrChars=\(ocrSummary.rawText.count) hasLabel=\(ocrSummary.hasNutritionTable)"
        )
        let base64 = safeImageData.base64EncodedString()
        let dataURL = "data:image/jpeg;base64,\(base64)"

        let langDirective = L10n.currentLanguage.aiResponseInstruction
        var userPrompt = """
        \(langDirective)
        请识别照片中的全部食物与饮品，估算每一项实际可食用克重、热量（严格使用千卡 kcal）及三大营养素（蛋白质、碳水、脂肪，单位克）。

        精准估算规则（务必遵守）：
        1. 【单位严禁混淆】calories 字段必须是千卡 (kcal)，绝对不能把千焦 (kJ) 直接当千卡输出！若营养表标千焦，必须严格按 1 kcal = 4.184 kJ 换算。
        2. 【包装食品与营养成分表】若拍到「营养成分表」（通常为每100g/100mL或每份），切勿直接照抄每100g数值当整份热量！必须结合净含量、单包/单个规格或画面实际食用量折算，并在 confidenceNote 写明换算公式（例如：营养表 1480kJ/100g ≈ 354kcal，按单个 65g 折算 = 230kcal）。
        3. 【未拍到营养表的包装/烘焙食品】根据常见商品规格与画面比例估算实际单份克重（例如单个面包/餐包通常 50~80g，不要盲目默认 100g），并在 confidenceNote 说明估算克重及建议拍背面营养表校准。
        4. 【现做中餐/西餐/外卖】按可食部净重估算（去除骨头、外壳与未喝完的汤底），合理计入中餐炒菜烹调油、酱汁、芝士/奶油夹心与糖分。
        5. 【能量自洽校验】每一项必须大致满足 calories ≈ proteinGrams×4 + carbsGrams×4 + fatGrams×9（允许 ±15% 合理误差，酒精饮品除外）。

        直接输出一个紧凑的纯 JSON 对象，不要 markdown 代码块或额外解释，字段格式：
        {
          "title": "简短餐食总称（如：高钙水牛乳豆乳餐包）",
          "energyUnit": "kcal",
          "summary": "一句20字以内的客观营养点评",
          "confidenceNote": "写明估算克重依据或营养表换算公式（如：按单个约65g估算；或 1480kJ/100g×65g）",
          "items": [
            {
              "name": "菜品、饮品或包装食品名称",
              "estimatedGrams": 65,
              "calories": 230,
              "proteinGrams": 5.5,
              "carbsGrams": 31.2,
              "fatGrams": 9.1
            }
          ]
        }
        """

        if !ocrSummary.promptReference.isEmpty {
            userPrompt += "\n\n\(ocrSummary.promptReference)"
        }

        let trimmedHint = extraHint.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedHint.isEmpty {
            userPrompt += "\n\n用户补充说明（请严格优先采纳）：\(trimmedHint)"
        }

        let payload: [String: Any] = [
            "model": visionConfig.modelName,
            "temperature": 0.15,
            "max_tokens": 2400,
            "messages": [
                [
                    "role": "system",
                    "content": "你是严谨的注册营养师与食品标签核验助手。严格区分千卡(kcal)与千焦(kJ)、每100g与实际食用量，确保三大营养素热值自洽，直接输出合法 JSON 对象。"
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

        let parsed: MealAnalysisResult
        do {
            parsed = try parseMealAnalysis(from: result.content)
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
                parsed = try parseMealAnalysis(from: retryResult.content)
            } else if !result.reasoningContent.isEmpty,
                      let recovered = try? parseMealAnalysis(from: result.reasoningContent) {
                parsed = recovered
            } else {
                throw error
            }
        }

        NornirLogStore.shared.info(
            .ai,
            "拍餐识图完成 title=\(parsed.title) kcal=\(Int(parsed.totalCalories.rounded())) P=\(Int(parsed.totalProtein.rounded()))g C=\(Int(parsed.totalCarbs.rounded()))g F=\(Int(parsed.totalFat.rounded()))g items=\(parsed.items.count)"
        )
        return parsed
    }

    static func analyzeNutritionLabelPhoto(
        imageData: Data,
        barcode: String = "",
        ocrText: String = "",
        config: AIConfigurationSnapshot
    ) async throws -> MealAnalysisResult {
        var hint = "这是一张包装食品/饮品的营养成分表或包装照片。"
        if !barcode.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            hint += "商品条码：\(barcode)。"
        }
        hint += "请严格读取包装印刷的「营养成分表」与「净含量」：能量为千焦(kJ)时必须按 1 kcal = 4.184 kJ 换算为千卡；若看到净含量请换算为整瓶/整袋（或明确标注单小包克重时的单份）总量并在 confidenceNote 写明换算公式；未检出或标注 0 的项目必须输出 0，严禁凭空编造数值。"
        return try await analyzeMealPhoto(imageData: imageData, extraHint: hint, ocrText: ocrText, config: config)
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

        let langDirective = L10n.currentLanguage.aiResponseInstruction
        let prompt = """
        \(langDirective)
        从以下支付截图 OCR 文本、扣款短信或语音文本中提取消费记账信息。
        重要规则：
        - 凡是消费、支出、扣款、扣费、付款、支付成功、代扣、刷卡、转出或金额带负号（-）的记录，isIncome 必须为 false（支出）。
        - 仅当文本明确表示工资、收入、收款成功、转入、已全额退款/退款到账时，isIncome 才为 true（收入）。
        - 忽略支付页面底部的干扰按钮或活动文案（如“申请退款”“笔笔返现”“积分到账”“收款方”“零钱通转入”），不要据此误判为收入。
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

    /// Multimodal Vision + OCR payment screenshot parser (WeChat Pay / Alipay / Apple Pay / Receipts).
    /// Falls back cleanly to text-only `extractExpenseFromText` if the configured model does not accept images.
    static func extractExpenseFromScreenshot(
        imageData: Data,
        ocrText: String,
        config: AIConfigurationSnapshot
    ) async throws -> ParsedExpense {
        let visionConfig = config.forVision()
        guard visionConfig.isConfigured else { throw AIVisionError.missingConfiguration }
        let trimmedOCR = ocrText.trimmingCharacters(in: .whitespacesAndNewlines)

        let preparedData: Data = {
            if let img = UIImage(data: imageData) {
                return compressPhoto(img, maxDimension: 1280, quality: 0.78) ?? imageData
            }
            return imageData
        }()
        let base64 = preparedData.base64EncodedString()

        let ocrBlock = trimmedOCR.isEmpty ? "" : "\n\n【设备离线 OCR 辅助文本（仅供参考，请以截图主视觉为准）】\n\(String(trimmedOCR.prefix(1200)))"
        let langDirective = L10n.currentLanguage.aiResponseInstruction
        let prompt = """
        \(langDirective)
        请结合这张支付截图（微信支付、支付宝、Apple Pay、银行账单或购物小票）提取核心交易信息。
        严格规则：
        1. 重点看页面中央的主金额（通常字号最大、带 - 或 + 号），忽略页面底部的干扰按钮、活动、余额、积分、优惠券（如「申请退款」「笔笔返现」「金币/积分到账」「收款方」「零钱通转入」）。
        2. 凡是付款、消费、支出、扣款、支付成功、向商户转账或主金额带负号（-），isIncome 必须为 false。
        3. 仅当页面明确为「收款成功」「收到转账」「已全额退款/退款已到账」「工资入账」或主金额明确带正号（+）时，isIncome 才为 true。
        4. merchant 提取真实商户或对方简称（不要写「微信支付」「支付成功」「付款方式」等系统词）。
        直接返回纯 JSON（不要 markdown）：
        {
          "amount": 27.50,
          "isIncome": false,
          "merchant": "瑞幸咖啡",
          "category": "dining|transport|groceries|shopping|fitness|entertainment|housing|health|income|other",
          "note": "简短备注（可为空）"
        }\(ocrBlock)
        """

        let payload: [String: Any] = [
            "model": visionConfig.modelName,
            "temperature": 0.0,
            "max_tokens": 1024,
            "messages": [
                ["role": "system", "content": "你是精准的支付截图财务解析器，严格区分消费支出与真实收入，只返回合法 JSON。"],
                [
                    "role": "user",
                    "content": [
                        ["type": "text", "text": prompt],
                        ["type": "image_url", "image_url": ["url": "data:image/jpeg;base64,\(base64)"]]
                    ]
                ]
            ]
        ]

        do {
            let result = try await executeChatWithCompatibilityRetry(
                payload: payload,
                config: visionConfig,
                maxTokens: 1024,
                expectJSON: true,
                isVision: true
            )
            var parsed = try parseExpenseResult(from: result.content, rawSnippet: String(trimmedOCR.prefix(240)))
            if !trimmedOCR.isEmpty {
                parsed.source = ExpenseParserService.detectSource(in: trimmedOCR)
            } else {
                parsed.source = .screenshot
            }
            return parsed
        } catch {
            if !trimmedOCR.isEmpty {
                var fallback = try await extractExpenseFromText(trimmedOCR, config: config)
                fallback.source = ExpenseParserService.detectSource(in: trimmedOCR)
                return fallback
            }
            throw error
        }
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

        let topUnitRaw = (stringVal(dict["energyUnit"]) ?? stringVal(dict["energy_unit"]) ?? "").lowercased()
        let topUnitIsKj = topUnitRaw.contains("kj") || topUnitRaw.contains("千焦")

        let rawItems = (dict["items"] as? [[String: Any]])
            ?? (dict["foods"] as? [[String: Any]])
            ?? (dict["dishes"] as? [[String: Any]])
            ?? []

        var didAutoFixKj = false
        var didReconcileMacros = false

        func sanitizeCalories(
            name: String,
            rawCalories: Double,
            rawCaloriesString: String?,
            itemUnitIsKj: Bool,
            protein: Double,
            carbs: Double,
            fat: Double
        ) -> Double {
            var cal = max(0, rawCalories)
            let strLower = (rawCaloriesString ?? "").lowercased()
            let explicitKj = itemUnitIsKj || topUnitIsKj || strLower.contains("kj") || strLower.contains("千焦")
            if explicitKj && cal > 0 {
                cal = (cal / kjPerKcal).rounded()
                didAutoFixKj = true
            }

            let macroKcal = protein * 4.0 + carbs * 4.0 + fat * 9.0
            if cal <= 0 && macroKcal >= 10 {
                return macroKcal.rounded()
            }

            // Detect classic kJ-written-as-kcal mistake (~4.184x Atwater macro sum)
            if macroKcal >= 25 && cal > 0 {
                let ratio = cal / macroKcal
                if ratio >= 3.5 && ratio <= 4.8 {
                    let converted = (cal / kjPerKcal).rounded()
                    NornirLogStore.shared.warn(.ai, "检测到餐食热量疑似误报千焦(\(Int(cal)))，已自动换算为 \(Int(converted)) kcal (\(name))")
                    didAutoFixKj = true
                    return converted
                }
                // Reconcile glaring >1.85x or <0.52x mismatch against Atwater sum (skipping alcoholic beverages)
                if !isAlcoholicFood(name) && (ratio > 1.85 || ratio < 0.52) {
                    let reconciled = macroKcal.rounded()
                    NornirLogStore.shared.warn(.ai, "餐食热量(\(Int(cal)))与营养素热值(\(Int(reconciled)))偏差过大，已自洽校准 (\(name))")
                    didReconcileMacros = true
                    return reconciled
                }
            }
            return cal
        }

        var parsedItems: [MealFoodItem] = rawItems.compactMap { item in
            let name = (stringVal(item["name"]) ?? stringVal(item["food"]) ?? stringVal(item["title"]) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let grams = max(1, Int((numberVal(item["estimatedGrams"]) ?? numberVal(item["estimated_grams"]) ?? numberVal(item["grams"]) ?? numberVal(item["weight_g"]) ?? 100).rounded()))
            let itemUnitRaw = (stringVal(item["energyUnit"]) ?? stringVal(item["energy_unit"]) ?? "").lowercased()
            let itemUnitIsKj = itemUnitRaw.contains("kj") || itemUnitRaw.contains("千焦")
            let rawCalAny = item["calories"] ?? item["kcal"] ?? item["energy_kcal"] ?? item["energy"]
            let rawCalories = max(0, numberVal(rawCalAny) ?? 0)
            let protein = max(0, numberVal(item["proteinGrams"]) ?? numberVal(item["protein_grams"]) ?? numberVal(item["protein"]) ?? 0)
            let carbs = max(0, numberVal(item["carbsGrams"]) ?? numberVal(item["carbs_grams"]) ?? numberVal(item["carbs"]) ?? numberVal(item["carbohydrates"]) ?? 0)
            let fat = max(0, numberVal(item["fatGrams"]) ?? numberVal(item["fat_grams"]) ?? numberVal(item["fat"]) ?? 0)
            let calories = sanitizeCalories(
                name: name.isEmpty ? "餐食条目" : name,
                rawCalories: rawCalories,
                rawCaloriesString: rawCalAny as? String,
                itemUnitIsKj: itemUnitIsKj,
                protein: protein,
                carbs: carbs,
                fat: fat
            )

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
            let rawTopCalAny = dict["calories"] ?? dict["totalCalories"] ?? dict["total_calories"] ?? dict["kcal"] ?? dict["energy"]
            let rawTopCal = max(0, numberVal(rawTopCalAny) ?? 0)
            let topProtein = max(0, numberVal(dict["proteinGrams"]) ?? numberVal(dict["protein"]) ?? 0)
            let topCarbs = max(0, numberVal(dict["carbsGrams"]) ?? numberVal(dict["carbs"]) ?? 0)
            let topFat = max(0, numberVal(dict["fatGrams"]) ?? numberVal(dict["fat"]) ?? 0)
            let topName = rawTitle.isEmpty ? "餐食记录" : rawTitle
            let topCal = sanitizeCalories(
                name: topName,
                rawCalories: rawTopCal,
                rawCaloriesString: rawTopCalAny as? String,
                itemUnitIsKj: topUnitIsKj,
                protein: topProtein,
                carbs: topCarbs,
                fat: topFat
            )
            if topCal > 0 {
                parsedItems = [
                    MealFoodItem(
                        name: topName,
                        estimatedGrams: max(1, Int((numberVal(dict["estimatedGrams"]) ?? numberVal(dict["grams"]) ?? 250).rounded())),
                        calories: topCal,
                        proteinGrams: topProtein,
                        carbsGrams: topCarbs,
                        fatGrams: topFat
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
        var confidence = (stringVal(dict["confidenceNote"]) ?? stringVal(dict["confidence_note"]) ?? "按照片常规份量估算").trimmingCharacters(in: .whitespacesAndNewlines)
        if didAutoFixKj && !confidence.contains("千焦") {
            confidence += "（已自动将千焦换算为千卡）"
        } else if didReconcileMacros && !confidence.contains("校准") {
            confidence += "（已按三大营养素热值自洽校准）"
        }

        return MealAnalysisResult(
            title: finalTitle,
            items: parsedItems,
            summary: summary,
            confidenceNote: confidence
        )
    }

    private static func isAlcoholicFood(_ name: String) -> Bool {
        let lower = name.lowercased()
        let markers = ["啤酒", "红酒", "白酒", "葡萄酒", "清酒", "梅酒", "威士忌", "鸡尾酒", "米酒", "黄酒", "伏特加", "酒", "beer", "wine", "whisky", "whiskey", "vodka", "cocktail", "sake"]
        return markers.contains { lower.contains($0) }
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

        let rawCategory = ExpenseCategory(rawValue: stringVal(dict["category"]) ?? "other") ?? .other
        let isIncome = (dict["isIncome"] as? Bool) ?? (dict["is_income"] as? Bool) ?? (rawCategory == .income)
        let category: ExpenseCategory = isIncome ? .income : (rawCategory == .income ? .other : rawCategory)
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
        // Re-compress only if raw data is unexpectedly huge (> 1.2 MB) so 1536px vision uploads keep label text crisp.
        guard data.count > 1_200_000, let img = UIImage(data: data), let recompressed = compressPhotoForVision(img) else {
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

// MARK: - On-Device Nutrition Label OCR Pre-Parser (Exact kJ -> kcal & Net Weight Math)

struct NutritionLabelOCRSummary: Sendable, Equatable {
    let rawText: String
    let basisAmount: Double?
    let basisIsPerServing: Bool
    let netWeightAmount: Double?
    let singleUnitAmount: Double?
    let energyValue: Double?
    let energyIsKj: Bool
    let proteinPerBasis: Double?
    let carbsPerBasis: Double?
    let fatPerBasis: Double?

    var hasNutritionTable: Bool {
        energyValue != nil || (proteinPerBasis != nil && (carbsPerBasis != nil || fatPerBasis != nil))
    }

    var kcalPerBasis: Double? {
        guard let energyValue else { return nil }
        return energyIsKj ? (energyValue / 4.184) : energyValue
    }

    var promptReference: String {
        let cleanRaw = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanRaw.isEmpty else { return "" }

        var blocks: [String] = []
        blocks.append("【本机高分辨率 OCR 识字结果（可用于看清包装商品名、净含量与营养成分表小字）】\n\(String(cleanRaw.prefix(600)))")

        var mathLines: [String] = []
        let basis = basisAmount ?? 100.0
        let basisTag = basisIsPerServing ? "每份(\(cleanNum(basis))g/mL)" : "每\(cleanNum(basis))g/mL"

        if let kcalBase = kcalPerBasis, let energyVal = energyValue {
            var line = "• 营养表 \(basisTag) 能量：\(cleanNum(energyVal)) \(energyIsKj ? "kJ ÷ 4.184 = " : "kcal = ")\(Int(kcalBase.rounded())) kcal"
            var macroParts: [String] = []
            if let p = proteinPerBasis { macroParts.append("蛋白 \(cleanNum(p))g") }
            if let c = carbsPerBasis { macroParts.append("碳水 \(cleanNum(c))g") }
            if let f = fatPerBasis { macroParts.append("脂肪 \(cleanNum(f))g") }
            if !macroParts.isEmpty { line += "（\(macroParts.joined(separator: " · "))）" }
            mathLines.append(line)

            if let single = singleUnitAmount, single > 0, abs(single - basis) > 0.5 {
                let factor = single / basis
                let scaledKcal = Int((kcalBase * factor).rounded())
                mathLines.append("• 若食用单小份/单个(\(cleanNum(single))g/mL)：约 \(scaledKcal) kcal")
            }
            if let net = netWeightAmount, net > 0, abs(net - basis) > 0.5 {
                let factor = net / basis
                let scaledKcal = Int((kcalBase * factor).rounded())
                var scaledMacros: [String] = []
                if let p = proteinPerBasis { scaledMacros.append("蛋白 \(cleanNum(p * factor))g") }
                if let c = carbsPerBasis { scaledMacros.append("碳水 \(cleanNum(c * factor))g") }
                if let f = fatPerBasis { scaledMacros.append("脂肪 \(cleanNum(f * factor))g") }
                let macroSuffix = scaledMacros.isEmpty ? "" : "（\(scaledMacros.joined(separator: " · "))）"
                mathLines.append("• 若食用整包/整瓶净含量(\(cleanNum(net))g/mL)：约 \(scaledKcal) kcal\(macroSuffix)")
            }
        } else {
            if let single = singleUnitAmount, single > 0 {
                mathLines.append("• 检测到包装单小份规格：\(cleanNum(single))g/mL")
            }
            if let net = netWeightAmount, net > 0 {
                mathLines.append("• 检测到包装总净含量：\(cleanNum(net))g/mL（请区分用户是否只吃单个还是整包）")
            }
        }

        if !mathLines.isEmpty {
            blocks.append("【本机精确核验换算参考（请严格核对，勿算错 kJ÷4.184 或错把每100g当整份）】\n" + mathLines.joined(separator: "\n"))
        }

        return blocks.joined(separator: "\n")
    }

    private func cleanNum(_ v: Double) -> String {
        if abs(v.rounded() - v) < 0.05 { return "\(Int(v.rounded()))" }
        return String(format: "%.1f", v)
    }
}

enum NutritionLabelOCRParser {
    static func parse(_ rawText: String) -> NutritionLabelOCRSummary {
        let normalized = rawText
            .replacingOccurrences(of: "：", with: ":")
            .replacingOccurrences(of: "（", with: "(")
            .replacingOccurrences(of: "）", with: ")")
            .replacingOccurrences(of: "×", with: "x")
            .replacingOccurrences(of: "*", with: "x")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        guard !normalized.isEmpty else {
            return NutritionLabelOCRSummary(
                rawText: "",
                basisAmount: nil,
                basisIsPerServing: false,
                netWeightAmount: nil,
                singleUnitAmount: nil,
                energyValue: nil,
                energyIsKj: true,
                proteinPerBasis: nil,
                carbsPerBasis: nil,
                fatPerBasis: nil
            )
        }

        // 1. Detect nutrition table basis: 每100g/mL vs 每份(xxg/mL)
        var basisAmount: Double? = nil
        var basisIsPerServing = false
        if let servingAmt = firstNumber(in: normalized, pattern: #"每份\s*\(?\s*([0-9]+(?:\.[0-9]+)?)\s*(?:g|克|ml|mL|毫升)\)?"#) {
            basisAmount = servingAmt
            basisIsPerServing = true
        } else if normalized.range(of: #"每\s*100\s*(?:g|克|ml|mL|毫升)"#, options: [.regularExpression, .caseInsensitive]) != nil {
            basisAmount = 100.0
            basisIsPerServing = false
        }

        // 2. Detect multi-pack single unit & total net weight (e.g. 净含量: 360g (60gx6) or 净含量 65克)
        var singleUnitAmount: Double? = nil
        var netWeightAmount: Double? = nil

        if let multiMatch = firstMatchGroups(in: normalized, pattern: #"([0-9]+(?:\.[0-9]+)?)\s*(?:g|克|ml|mL|毫升)\s*[xX]\s*([0-9]{1,3})"#),
           multiMatch.count >= 2,
           let unitW = Double(multiMatch[0]),
           let count = Double(multiMatch[1]),
           unitW > 0, count >= 1 {
            singleUnitAmount = unitW
            netWeightAmount = unitW * count
        }

        if let explicitNet = firstNumber(in: normalized, pattern: #"(?:净含量|净重|规格|含量)\s*[:：]?\s*([0-9]+(?:\.[0-9]+)?)\s*(?:g|克|ml|mL|毫升)"#) {
            if explicitNet > 0 && explicitNet < 10_000 {
                netWeightAmount = explicitNet
            }
        } else if let explicitKg = firstNumber(in: normalized, pattern: #"(?:净含量|净重|规格)\s*[:：]?\s*([0-9]+(?:\.[0-9]+)?)\s*(?:kg|千克|升|L)\b"#) {
            if explicitKg > 0 && explicitKg < 20 {
                netWeightAmount = explicitKg * 1000.0
            }
        }

        // 3. Detect Energy (prefer explicit kJ or kcal near 能量/热量)
        var energyValue: Double? = nil
        var energyIsKj = true

        if let kjVal = firstNumber(in: normalized, pattern: #"(?:能量|Energy)\s*[^0-9\n]{0,8}([0-9]+(?:\.[0-9]+)?)\s*(?:kJ|千焦)"#) {
            energyValue = kjVal
            energyIsKj = true
        } else if let kcalVal = firstNumber(in: normalized, pattern: #"(?:能量|热量|Energy|Calories)\s*[^0-9\n]{0,8}([0-9]+(?:\.[0-9]+)?)\s*(?:kcal|千卡|大卡)"#) {
            energyValue = kcalVal
            energyIsKj = false
        } else if let standaloneKj = firstNumber(in: normalized, pattern: #"([0-9]{2,5}(?:\.[0-9]+)?)\s*(?:kJ|千焦)"#) {
            energyValue = standaloneKj
            energyIsKj = true
        }

        // 4. Detect Protein / Carbs / Fat
        let protein = firstNumber(in: normalized, pattern: #"(?:蛋白质|Protein)\s*[^0-9\n]{0,8}([0-9]+(?:\.[0-9]+)?)\s*(?:g|克)"#)
        let carbs = firstNumber(in: normalized, pattern: #"(?:碳水化合物|碳水|Carbohydrate[s]?)\s*[^0-9\n]{0,8}([0-9]+(?:\.[0-9]+)?)\s*(?:g|克)"#)
        let fat = firstNumber(in: normalized, pattern: #"(?:脂肪|Fat)\s*[^0-9\n]{0,8}([0-9]+(?:\.[0-9]+)?)\s*(?:g|克)"#)

        if basisAmount == nil && (energyValue != nil || protein != nil) {
            basisAmount = 100.0
        }

        return NutritionLabelOCRSummary(
            rawText: normalized,
            basisAmount: basisAmount,
            basisIsPerServing: basisIsPerServing,
            netWeightAmount: netWeightAmount,
            singleUnitAmount: singleUnitAmount,
            energyValue: energyValue,
            energyIsKj: energyIsKj,
            proteinPerBasis: protein,
            carbsPerBasis: carbs,
            fatPerBasis: fat
        )
    }

    private static func firstNumber(in text: String, pattern: String) -> Double? {
        guard let groups = firstMatchGroups(in: text, pattern: pattern), let first = groups.first else {
            return nil
        }
        return Double(first)
    }

    private static func firstMatchGroups(in text: String, pattern: String) -> [String]? {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else {
            return nil
        }
        let ns = text as NSString
        guard let match = regex.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)),
              match.numberOfRanges > 1 else {
            return nil
        }
        var result: [String] = []
        for idx in 1..<match.numberOfRanges {
            let range = match.range(at: idx)
            if range.location != NSNotFound {
                result.append(ns.substring(with: range))
            }
        }
        return result
    }
}
