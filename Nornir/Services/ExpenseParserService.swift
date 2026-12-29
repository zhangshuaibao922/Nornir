import Foundation
import SwiftData
import Vision

#if canImport(FoundationModels)
import FoundationModels
#endif

struct ParsedExpense: Sendable, Equatable {
    var amount: Double
    var isIncome: Bool
    var merchant: String
    var category: ExpenseCategory
    var source: PaymentSource
    var occurredAt: Date
    var note: String
    var rawSnippet: String
}

enum ExpenseParserService {

    // MARK: - On-Device Vision OCR (100% Free, Offline, Zero Key Required)

    static func recognizeText(from imageData: Data) async throws -> String {
        try await Task.detached(priority: .userInitiated) {
            let request = VNRecognizeTextRequest()
            request.recognitionLevel = .accurate
            request.recognitionLanguages = ["zh-Hans", "zh-Hant", "en-US"]
            request.usesLanguageCorrection = true

            let handler = VNImageRequestHandler(data: imageData, options: [:])
            try handler.perform([request])

            let lines = (request.results ?? []).compactMap { observation in
                observation.topCandidates(1).first?.string
            }
            return lines.joined(separator: "\n")
        }.value
    }

    // MARK: - Hybrid Smart Pipeline (Local Deterministic -> FoundationModels -> Optional BYOK AI)

    static func parseIntelligently(
        rawText: String,
        hintSource: PaymentSource? = nil,
        allowRemoteAIFallback: Bool = true
    ) async -> ParsedExpense? {
        // 1. Fast, zero-latency deterministic Chinese receipt/SMS/voice parser
        if let local = parsePaymentText(rawText, hintSource: hintSource) {
            return local
        }

        // 2. iOS 26 on-device Apple Intelligence FoundationModels (free, private, offline)
        #if canImport(FoundationModels)
        if let onDevice = await parseWithFoundationModels(rawText: rawText, hintSource: hintSource) {
            return onDevice
        }
        #endif

        // 3. Optional user-configured BYOK AI fallback (only when user explicitly granted remote expense consent)
        if allowRemoteAIFallback {
            let config = AIConfigStore.loadSnapshotFromStorage()
            if config.isConfigured,
               AIConfigStore.hasStoredConsent(for: .expenseText, snapshot: config),
               var remote = try? await AIVisionService.extractExpenseFromText(rawText, config: config) {
                if let hintSource { remote.source = hintSource }
                return remote
            }
        }

        return nil
    }

    // MARK: - Bank Debit-Only SMS Pipeline (Ignores Income / Refunds / Increases / OTPs)

    private static let bankNonDebitMarkers: [String] = [
        "消费退款", "消费退货", "消费撤销", "消费返现",
        "退款", "退货", "退回", "撤销", "冲正", "返现",
        "入账", "收入", "转入", "存入", "到账", "收款",
        "工资", "代发", "结息", "分红", "还款", "增加",
        "获赠", "验证码", "动态码", "校验码", "应还款", "账单已出"
    ]

    private static let bankDebitMarkers: [String] = [
        "支出", "扣款", "扣费", "消费", "付款", "支付",
        "转出", "取款", "取现", "代扣", "扣划", "扣除",
        "划扣", "刷卡", "缴费", "购买"
    ]

    /// Returns true when a bank SMS represents an inflow, balance increase, refund, repayment, or OTP
    /// rather than an actual outgoing charge.
    static func isNonDebitBankSMS(_ rawText: String) -> Bool {
        let text = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return true }
        if bankNonDebitMarkers.contains(where: { text.contains($0) }) {
            return true
        }
        return !bankDebitMarkers.contains(where: { text.contains($0) })
    }

    /// Strict debit-only parser for bank SMS automation:
    /// only records outgoing deductions and silently returns `nil` for inflows/increases/refunds/OTPs.
    static func parseBankDebitSMS(
        _ rawText: String,
        allowRemoteAIFallback: Bool = true
    ) async -> ParsedExpense? {
        guard !isNonDebitBankSMS(rawText) else { return nil }

        // Strip trailing balance / credit-limit clauses so we never misread account balance as expense.
        let sanitized = stripBalanceClauses(from: rawText)
        guard let parsed = await parseIntelligently(
            rawText: sanitized,
            hintSource: .bankSMS,
            allowRemoteAIFallback: allowRemoteAIFallback
        ) else {
            return nil
        }

        guard !parsed.isIncome, parsed.amount > 0 else { return nil }
        return parsed
    }

    private static func stripBalanceClauses(from text: String) -> String {
        text.replacingOccurrences(
            of: #"(?:当前|活期|账户|卡内|可用)?(?:余额|额度)\s*(?:为|[:：])?\s*(?:人民币|RMB|CNY|¥|￥)?\s*[0-9,]+(?:\.[0-9]{1,2})?\s*元?"#,
            with: "",
            options: .regularExpression
        )
    }

    // MARK: - Deterministic Chinese Payment Receipt, Bank SMS & Voice Parser

    static func parsePaymentText(_ rawText: String, hintSource: PaymentSource? = nil) -> ParsedExpense? {
        let normalized = rawText
            .replacingOccurrences(of: "￥", with: "¥")
            .replacingOccurrences(of: "，", with: ",")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        guard !normalized.isEmpty else { return nil }

        let lines = normalized
            .components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        let detectedSource = hintSource ?? detectSource(in: normalized)
        let isIncome = detectIsIncome(in: normalized)

        guard let amount = extractAmount(from: normalized, lines: lines), amount > 0 else {
            return nil
        }

        let merchant = extractMerchant(from: normalized, lines: lines, source: detectedSource)
        let category: ExpenseCategory = isIncome ? .income : inferCategory(merchant: merchant, fullText: normalized)

        return ParsedExpense(
            amount: amount,
            isIncome: isIncome,
            merchant: merchant,
            category: category,
            source: detectedSource,
            occurredAt: Date(),
            note: "",
            rawSnippet: String(normalized.prefix(240))
        )
    }

    static func detectSource(in text: String) -> PaymentSource {
        if text.contains("支付宝") || text.contains("花呗") || text.contains("余额宝") {
            return .alipay
        }
        if text.contains("微信支付") || text.contains("零钱") || text.contains("微信零钱") {
            return .wechatPay
        }
        if text.contains("Apple Pay") || text.contains("ApplePay") {
            return .applePay
        }
        if text.contains("银行") || text.contains("尾号") || text.contains("信用卡") {
            return .bankSMS
        }
        if text.contains("收款方") {
            return .wechatPay
        }
        return .screenshot
    }

    private static func detectIsIncome(in text: String) -> Bool {
        let strictRefundOrIncomeMarkers = [
            "消费退款", "消费退货", "消费撤销", "消费返现",
            "收款成功", "已存入零钱", "入账", "收入", "工资",
            "退款", "退回", "转入", "存入", "到账", "增加", "返现", "结息"
        ]
        if strictRefundOrIncomeMarkers.contains(where: { text.contains($0) }) { return true }
        let expenseMarkers = ["支付成功", "付款成功", "消费", "支出", "扣款", "扣费", "代扣", "花了", "买了"]
        if expenseMarkers.contains(where: { text.contains($0) }) { return false }
        return false
    }

    private static func extractAmount(from text: String, lines: [String]) -> Double? {
        // Priority 1: Explicit currency symbol or minus-amount line (typical WeChat / Alipay hero number)
        let patterns = [
            #"(?:[-+]\s*)?¥\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"#,
            #"(?:人民币|RMB|CNY|金额|实付|合计|消费|支出|扣款|付款|花了|花费)\s*[:：]?\s*¥?\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"#,
            #"([0-9]{1,6}(?:\.[0-9]{1,2})?)\s*(?:元|块|RMB|CNY)"#,
            #"^[-+]?\s*([0-9]{1,6}\.[0-9]{2})$"#
        ]

        for pattern in patterns {
            if let regex = try? NSRegularExpression(pattern: pattern, options: [.anchorsMatchLines, .caseInsensitive]) {
                let nsText = text as NSString
                let matches = regex.matches(in: text, range: NSRange(location: 0, length: nsText.length))
                for match in matches where match.numberOfRanges > 1 {
                    let rawNum = nsText.substring(with: match.range(at: 1))
                        .replacingOccurrences(of: ",", with: "")
                    if let val = Double(rawNum), val > 0, val < 1_000_000 {
                        return val
                    }
                }
            }
        }

        // Priority 2: Standalone numeric line on payment screens (e.g. "-38.50" or "25.00")
        for line in lines {
            let cleaned = line.replacingOccurrences(of: ",", with: "")
                .replacingOccurrences(of: "-", with: "")
                .replacingOccurrences(of: "+", with: "")
                .trimmingCharacters(in: .whitespaces)
            if let val = Double(cleaned), val > 0, val < 500_000, cleaned.contains(".") {
                return val
            }
        }

        // Priority 3: Natural voice phrase trailing number (e.g. "咖啡 19.9" or "打车28")
        if let regex = try? NSRegularExpression(pattern: #"([0-9]{1,5}(?:\.[0-9]{1,2})?)"#) {
            let nsText = text as NSString
            let matches = regex.matches(in: text, range: NSRange(location: 0, length: nsText.length))
            if let last = matches.last, last.numberOfRanges > 1 {
                let rawNum = nsText.substring(with: last.range(at: 1))
                if let val = Double(rawNum), val > 0, val < 100_000 {
                    return val
                }
            }
        }

        return nil
    }

    private static func extractMerchant(from text: String, lines: [String], source: PaymentSource) -> String {
        // Explicit labeled field in WeChat/Alipay/Receipts
        let labeledPatterns = [
            #"(?:收款方|商户全称|商户名称|商品说明|交易对方|商家)\s*[:：]?\s*([^\n]{2,32})"#,
            #"向\s*([^\n支付付款]{2,24})\s*(?:付款|支付)"#,
            #"(?:在|于)\s*([^\n消费支出]{2,24}?)\s*(?:消费|支出|扣款)"#
        ]
        for pattern in labeledPatterns {
            if let regex = try? NSRegularExpression(pattern: pattern),
               let match = regex.firstMatch(in: text, range: NSRange(location: 0, length: (text as NSString).length)),
               match.numberOfRanges > 1 {
                let candidate = (text as NSString).substring(with: match.range(at: 1))
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                if candidate.count >= 2 && !isSystemNoiseLine(candidate) {
                    return candidate
                }
            }
        }

        // Look for the clean merchant line right after "支付成功"/"付款成功"
        let noiseWords: Set<String> = [
            "支付成功", "付款成功", "微信支付", "支付宝", "完成", "账单详情",
            "付款方式", "当前状态", "支付时间", "交易单号", "商户单号", "零钱", "花呗", "优惠"
        ]
        for line in lines {
            if isSystemNoiseLine(line) || noiseWords.contains(line) { continue }
            if line.count >= 2 && line.count <= 26 {
                // Remove trailing amount for natural voice text like "瑞幸咖啡 19.9元"
                let stripped = line.replacingOccurrences(
                    of: #"(?:花了|花费|消费|付了)?\s*¥?\s*[0-9]+(?:\.[0-9]{1,2})?\s*(?:元|块)?"#,
                    with: "",
                    options: .regularExpression
                ).trimmingCharacters(in: .whitespacesAndNewlines)
                if stripped.count >= 2 {
                    return stripped
                }
            }
        }

        return source.title
    }

    private static func isSystemNoiseLine(_ line: String) -> Bool {
        if line.contains("¥") || line.contains("交易单号") || line.contains("商户单号") { return true }
        if line.range(of: #"^\d{2}:\d{2}$"#, options: .regularExpression) != nil { return true }
        if line.range(of: #"^[-+]?\d+(?:\.\d{1,2})?$"#, options: .regularExpression) != nil { return true }
        if line.contains("5G") || line.contains("4G") || line.contains("100%") { return true }
        return false
    }

    static func inferCategory(merchant: String, fullText: String = "") -> ExpenseCategory {
        let hay = "\(merchant) \(fullText)".lowercased()

        let rules: [(ExpenseCategory, [String])] = [
            (.dining, ["咖啡", "瑞幸", "星巴克", "luckin", "starbucks", "奶茶", "喜茶", "霸王茶姬", "麦当劳", "肯德基", "美团", "饿了么", "餐", "饭", "面", "粉", "烧烤", "火锅", "早餐", "午饭", "午餐", "晚饭", "晚餐", "外卖", "食堂", "便利店", "7-11", "全家", "罗森", "盒马"]),
            (.transport, ["滴滴", "打车", "地铁", "公交", "高铁", "12306", "出行", "加油", "中石化", "中石油", "充电", "停车", "高速", "航空", "机票", "单车", "哈啰", "青桔", "uber", "transit"]),
            (.fitness, ["健身", "乐刻", "超级猩猩", "蛋白粉", "肌酸", "迪卡侬", "lululemon", "nike", "gym", "私教", "游泳", "羽毛球", "网球"]),
            (.groceries, ["超市", "山姆", "沃尔玛", "永辉", "叮咚", "买菜", "菜市场", "水果", "生鲜", "日用", "屈臣氏"]),
            (.shopping, ["淘宝", "天猫", "京东", "拼多多", "苹果", "apple store", "优衣库", "服饰", "鞋", "数码", "百货", "商场", "亚马逊"]),
            (.entertainment, ["电影", "猫眼", "淘票票", "steam", "游戏", "spotify", "音乐", "视频", "会员", "ktv", "演出", "酒吧", "咖啡馆"]),
            (.housing, ["房租", "物业", "水费", "电费", "燃气", "宽带", "话费", "联通", "移动", "电信"]),
            (.health, ["医院", "药房", "大药房", "诊所", "体检", "牙科", "挂号", "医疗"])
        ]

        for (category, keywords) in rules {
            if keywords.contains(where: { hay.contains($0) }) {
                return category
            }
        }
        return .other
    }

    // MARK: - Persistence Helper with Merchant Memory & 5-Min Deduplication

    static func makeDedupFingerprint(amount: Double, merchant: String, at date: Date) -> String {
        let bucket = Int(date.timeIntervalSince1970 / 300) // 5-minute window
        let normMerchant = normalizeMerchant(merchant)
        return "\(String(format: "%.2f", abs(amount)))|\(normMerchant)|\(bucket)"
    }

    static func normalizeMerchant(_ merchant: String) -> String {
        merchant
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
    }

    @MainActor
    static func saveParsedExpense(
        _ parsed: ParsedExpense,
        in context: ModelContext,
        skipDuplicateCheck: Bool = false
    ) -> (record: ExpenseRecord, isDuplicate: Bool) {
        let fingerprint = makeDedupFingerprint(amount: parsed.amount, merchant: parsed.merchant, at: parsed.occurredAt)

        if !skipDuplicateCheck {
            let descriptor = FetchDescriptor<ExpenseRecord>(
                predicate: #Predicate { $0.dedupFingerprint == fingerprint }
            )
            if let existing = try? context.fetch(descriptor).first {
                return (existing, true)
            }
        }

        // Apply learned merchant category rule if available
        let normMerchant = normalizeMerchant(parsed.merchant)
        var resolvedCategory = parsed.category
        if !parsed.isIncome, !normMerchant.isEmpty {
            let ruleDescriptor = FetchDescriptor<MerchantCategoryRule>(
                predicate: #Predicate { $0.normalizedMerchant == normMerchant }
            )
            if let rule = try? context.fetch(ruleDescriptor).first {
                resolvedCategory = rule.category
            }
        }

        let record = ExpenseRecord(
            amount: parsed.amount,
            isIncome: parsed.isIncome,
            merchant: parsed.merchant,
            category: resolvedCategory,
            source: parsed.source,
            occurredAt: parsed.occurredAt,
            note: parsed.note,
            rawSnippet: parsed.rawSnippet,
            dedupFingerprint: fingerprint
        )
        context.insert(record)
        try? context.save()
        return (record, false)
    }

    @MainActor
    static func rememberMerchantCategory(merchant: String, category: ExpenseCategory, in context: ModelContext) {
        let norm = normalizeMerchant(merchant)
        guard !norm.isEmpty, category != .income else { return }
        let descriptor = FetchDescriptor<MerchantCategoryRule>(
            predicate: #Predicate { $0.normalizedMerchant == norm }
        )
        if let existing = try? context.fetch(descriptor).first {
            existing.category = category
            existing.updatedAt = Date()
        } else {
            context.insert(MerchantCategoryRule(normalizedMerchant: norm, category: category))
        }
        try? context.save()
    }

    // MARK: - WeChat / Alipay CSV Bill Import

    static func parseBillCSV(_ content: String) -> [ParsedExpense] {
        let lines = content.components(separatedBy: .newlines)
        var results: [ParsedExpense] = []
        let dateFmt = DateFormatter()
        dateFmt.dateFormat = "yyyy-MM-dd HH:mm:ss"

        for line in lines {
            let cols = line.split(separator: ",", omittingEmptySubsequences: false)
                .map { $0.trimmingCharacters(in: CharacterSet(charactersIn: " \"¥\t\r")) }
            guard cols.count >= 6 else { continue }
            guard let date = dateFmt.date(from: cols[0]) else { continue }

            // Works with both WeChat Pay CSV (交易时间,交易类型,交易对方,商品,收/支,金额(元))
            // and Alipay CSV (交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额)
            let direction = cols.first(where: { $0 == "支出" || $0 == "收入" })
            guard let direction else { continue }
            let isIncome = (direction == "收入")

            // Find numeric amount column right after direction or any column matching number
            guard let dirIdx = cols.firstIndex(of: direction),
                  dirIdx + 1 < cols.count,
                  let amount = Double(cols[dirIdx + 1].replacingOccurrences(of: "¥", with: "")),
                  amount > 0 else {
                continue
            }

            let merchant = cols.count > 2 && !cols[2].isEmpty ? cols[2] : "账单交易"
            let note = cols.count > 3 ? cols[3] : ""
            let category: ExpenseCategory = isIncome ? .income : inferCategory(merchant: merchant, fullText: note)

            results.append(ParsedExpense(
                amount: amount,
                isIncome: isIncome,
                merchant: merchant,
                category: category,
                source: .csvImport,
                occurredAt: date,
                note: note,
                rawSnippet: String(line.prefix(180))
            ))
        }
        return results
    }

    // MARK: - Optional iOS 26 On-Device FoundationModels Extraction

    #if canImport(FoundationModels)
    @Generable
    struct OnDeviceExpenseExtraction {
        @Guide(description: "Numeric transaction amount in RMB")
        var amount: Double
        @Guide(description: "Merchant or store name in Chinese or English")
        var merchant: String
        @Guide(description: "True only if this is income/refund; false for expense")
        var isIncome: Bool
        @Guide(description: "One of: dining, transport, groceries, shopping, fitness, entertainment, housing, health, income, other")
        var categoryKey: String
    }

    private static func parseWithFoundationModels(rawText: String, hintSource: PaymentSource?) async -> ParsedExpense? {
        guard SystemLanguageModel.default.isAvailable else { return nil }
        do {
            let session = LanguageModelSession(instructions: "Extract bookkeeping expense fields from Chinese or English payment text.")
            let response = try await session.respond(
                to: "Extract amount, merchant, isIncome, categoryKey from:\n\(rawText)",
                generating: OnDeviceExpenseExtraction.self
            )
            let extracted = response.content
            guard extracted.amount > 0 else { return nil }
            let category = ExpenseCategory(rawValue: extracted.categoryKey) ?? inferCategory(merchant: extracted.merchant, fullText: rawText)
            return ParsedExpense(
                amount: abs(extracted.amount),
                isIncome: extracted.isIncome,
                merchant: extracted.merchant.isEmpty ? "消费记录" : extracted.merchant,
                category: extracted.isIncome ? .income : category,
                source: hintSource ?? detectSource(in: rawText),
                occurredAt: Date(),
                note: "",
                rawSnippet: String(rawText.prefix(240))
            )
        } catch {
            return nil
        }
    }
    #endif
}
