import AppIntents
import Foundation
import SwiftData
import UniformTypeIdentifiers

// MARK: - 1. Apple Pay / Automated Direct Transaction Intent

struct LogTransactionIntent: AppIntent {
    static let title: LocalizedStringResource = "自动记录一笔交易"
    static let description = IntentDescription(
        "配合「自动化 → 交易」触发使用，支持直接传入带货币符号的交易金额（如 ¥19.90），商户为空时自动静默记账不弹窗打断。"
    )
    static let openAppWhenRun: Bool = false

    @Parameter(
        title: "金额",
        description: "可直接绑定刷卡「交易 → 金额」（支持 ¥19.90 / CN¥19.90 / 19.9 等格式）"
    )
    var amount: String

    @Parameter(title: "商户名称", default: "")
    var merchant: String?

    @Parameter(title: "卡片或凭证", default: "")
    var cardName: String?

    @Parameter(title: "支付来源", default: "刷卡支付")
    var sourceLabel: String

    @Parameter(title: "备注", default: "")
    var note: String

    static var parameterSummary: some ParameterSummary {
        Summary("自动记录 \(\.$merchant) 的 \(\.$amount) 交易") {
            \.$cardName
            \.$sourceLabel
            \.$note
        }
    }

    static func parseCurrencyAmount(_ raw: String) -> Double? {
        let trimmed = raw
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: ",", with: "")
            .replacingOccurrences(of: "，", with: "")
        guard !trimmed.isEmpty else { return nil }
        if let direct = Double(trimmed), direct > 0 {
            return direct
        }
        // Extract numeric value from localized currency strings like "¥19.90", "CN¥ 35.00", "$12.50", "19.90元"
        guard let range = trimmed.range(of: #"\d+(?:\.\d+)?"#, options: .regularExpression) else {
            return nil
        }
        guard let parsed = Double(trimmed[range]), parsed > 0 else { return nil }
        return parsed
    }

    static func inferApplePayCategory(merchant: String, cardName: String, note: String) -> ExpenseCategory {
        let combined = "\(merchant) \(cardName) \(note)"
        let transitKeywords = ["交通卡", "一卡通", "地铁", "公交", "羊城通", "岭南通", "上海交通", "京津冀", "通卡", "Transit", "Metro"]
        if transitKeywords.contains(where: { combined.localizedCaseInsensitiveContains($0) }) {
            return .transport
        }
        return ExpenseParserService.inferCategory(merchant: merchant, fullText: "\(cardName) \(note)")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        let cleanMerchant = (merchant ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanCard = (cardName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        NornirLogStore.shared.info(
            .shortcut,
            "收到 Apple Pay 交易触发 rawAmount=\(amount) merchant=\(cleanMerchant.isEmpty ? "(空)" : cleanMerchant) card=\(cleanCard.isEmpty ? "(空)" : cleanCard)"
        )

        guard let parsedAmount = Self.parseCurrencyAmount(amount) else {
            NornirLogStore.shared.warn(.shortcut, "Apple Pay 交易金额解析失败 rawAmount=\(amount)")
            return .result(dialog: "未能从「\(amount)」中识别出有效金额，未记账。")
        }

        let resolvedMerchant: String = {
            if !cleanMerchant.isEmpty { return cleanMerchant }
            if !cleanCard.isEmpty { return cleanCard }
            return sourceLabel.isEmpty ? "Apple Pay 消费" : "\(sourceLabel) 消费"
        }()

        let source: PaymentSource = {
            if sourceLabel.contains("微信") { return .wechatPay }
            if sourceLabel.contains("支付宝") { return .alipay }
            if sourceLabel.contains("短信") { return .bankSMS }
            return .applePay
        }()

        let combinedNote: String = {
            if !note.isEmpty { return note }
            if !cleanMerchant.isEmpty && !cleanCard.isEmpty { return "卡片：\(cleanCard)" }
            return ""
        }()

        let parsed = ParsedExpense(
            amount: parsedAmount,
            isIncome: false,
            merchant: resolvedMerchant,
            category: Self.inferApplePayCategory(merchant: resolvedMerchant, cardName: cleanCard, note: combinedNote),
            source: source,
            occurredAt: Date(),
            note: combinedNote,
            rawSnippet: "\(sourceLabel) \(resolvedMerchant) \(amount)"
        )

        let context = NornirModelContainer.shared.mainContext
        let (record, isDup) = ExpenseParserService.saveParsedExpense(parsed, in: context)
        NornirLogStore.shared.info(
            .shortcut,
            "Apple Pay 入账完成 merchant=\(record.merchant) amount=\(String(format: "%.2f", record.amount)) category=\(record.category.rawValue) dup=\(isDup)"
        )

        await NotificationService.shared.notifyAutoLoggedExpense(
            id: record.id,
            merchant: record.merchant,
            amount: record.amount,
            category: record.category,
            isDuplicate: isDup
        )

        if isDup {
            return .result(dialog: "5 分钟内已记录过相同的交易，已自动去重跳过。")
        }
        return .result(dialog: "已记账：\(record.merchant) ¥\(String(format: "%.2f", record.amount))（\(record.category.title)）")
    }
}

// MARK: - 2. Back Tap / Action Button Screenshot Auto-Bookkeeping Intent

struct ParsePaymentScreenshotIntent: AppIntent {
    static let title: LocalizedStringResource = "截屏自动记账"
    static let description = IntentDescription(
        "配合「轻点背面两下」或「操作按钮」快捷指令：自动截屏并识别微信支付、支付宝或小票金额完成记账。"
    )
    static let openAppWhenRun: Bool = false

    @Parameter(
        title: "支付截屏图片",
        supportedContentTypes: [.image]
    )
    var screenshot: IntentFile

    static var parameterSummary: some ParameterSummary {
        Summary("用 Nornir 识别 \(\.$screenshot) 自动记账")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        let imageData = screenshot.data
        guard !imageData.isEmpty else {
            return .result(dialog: "未收到有效截屏图片。")
        }

        let ocrText = (try? await ExpenseParserService.recognizeText(from: imageData)) ?? ""
        guard let parsed = await ExpenseParserService.parsePaymentScreenshot(
            imageData: imageData,
            ocrText: ocrText,
            allowRemoteAI: true
        ) else {
            return .result(dialog: "未在截屏中识别到支付金额，请确认页面显示完整金额。")
        }

        let context = NornirModelContainer.shared.mainContext
        let (record, isDup) = ExpenseParserService.saveParsedExpense(parsed, in: context)
        NornirLogStore.shared.info(
            .shortcut,
            "截屏自动记账完成 merchant=\(record.merchant) amount=\(record.isIncome ? "+" : "-")\(String(format: "%.2f", record.amount)) source=\(record.source.rawValue) category=\(record.category.rawValue) dup=\(isDup)"
        )

        await NotificationService.shared.notifyAutoLoggedExpense(
            id: record.id,
            merchant: record.merchant,
            amount: record.amount,
            isIncome: record.isIncome,
            category: record.category,
            isDuplicate: isDup
        )

        if isDup {
            return .result(dialog: "检测到重复账单，已跳过：\(record.merchant) \(record.isIncome ? "+" : "-")¥\(String(format: "%.2f", record.amount))")
        }
        return .result(dialog: "已自动记账：\(record.merchant) \(record.isIncome ? "+" : "-")¥\(String(format: "%.2f", record.amount))（\(record.category.title)）")
    }
}

// MARK: - 3. Bank / Credit Card SMS Automation Intent

struct ParseBankSMSIntent: AppIntent {
    static let title: LocalizedStringResource = "解析银行动账短信记账"
    static let description = IntentDescription(
        "配合「快捷指令 → 自动化 → 信息」使用：严格校验银行身份与卡号结构，精准识别银行扣款（支出 -）与加款/入账/退款（收入 +），自动过滤私人短信、验证码、信用卡还款、提额与营销短信。"
    )
    static let openAppWhenRun: Bool = false

    @Parameter(title: "短信内容")
    var messageText: String

    static var parameterSummary: some ParameterSummary {
        Summary("解析银行短信 \(\.$messageText) 自动记账")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        guard let parsed = ExpenseParserService.parseBankTransactionSMS(messageText) else {
            // Silently ignore non-bank/non-transaction SMS (personal texts, OTPs, repayments, limit changes, promos).
            return .result(dialog: "非银行动账短信，已严格过滤忽略。")
        }

        let context = NornirModelContainer.shared.mainContext
        let (record, isDup) = ExpenseParserService.saveParsedExpense(parsed, in: context)
        let sign = record.isIncome ? "+" : "-"
        NornirLogStore.shared.info(
            .shortcut,
            "银行短信记账完成 merchant=\(record.merchant) amount=\(sign)\(String(format: "%.2f", record.amount)) category=\(record.category.rawValue) dup=\(isDup)"
        )

        await NotificationService.shared.notifyAutoLoggedExpense(
            id: record.id,
            merchant: record.merchant,
            amount: record.amount,
            isIncome: record.isIncome,
            category: record.category,
            isDuplicate: isDup
        )

        if isDup {
            return .result(dialog: "相同动账已记录，自动去重跳过。")
        }
        return .result(dialog: "银行短信自动记账成功：\(record.merchant) \(sign)¥\(String(format: "%.2f", record.amount))")
    }
}

// MARK: - 4. Siri Natural-Language Quick Voice Expense Intent

struct QuickVoiceExpenseIntent: AppIntent {
    static let title: LocalizedStringResource = "一句话记账"
    static let description = IntentDescription(
        "通过语音或快捷自动化用自然语言快速记一笔（例如：瑞幸咖啡 19.9 元）。"
    )
    static let openAppWhenRun: Bool = false

    @Parameter(title: "消费描述")
    var phrase: String

    static var parameterSummary: some ParameterSummary {
        Summary("一句话记账：\(\.$phrase)")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        guard let parsed = await ExpenseParserService.parseIntelligently(
            rawText: phrase,
            hintSource: .voice,
            allowRemoteAIFallback: true
        ) else {
            return .result(dialog: "没有听清金额，请换种说法，例如“午饭花了 35 元”。")
        }

        let context = NornirModelContainer.shared.mainContext
        let (record, _) = ExpenseParserService.saveParsedExpense(parsed, in: context, skipDuplicateCheck: true)

        return .result(dialog: "已记账：\(record.merchant) ¥\(String(format: "%.2f", record.amount)) · \(record.category.title)")
    }
}

// MARK: - App Shortcuts Registration (Appears automatically in Apple Shortcuts & Siri)

struct NornirShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: ParsePaymentScreenshotIntent(),
            phrases: [
                "用 \(.applicationName) 截屏记账",
                "使用 \(.applicationName) 识别账单截屏"
            ],
            shortTitle: "截屏自动记账",
            systemImageName: "viewfinder"
        )
        AppShortcut(
            intent: QuickVoiceExpenseIntent(),
            phrases: [
                "用 \(.applicationName) 记一笔",
                "在 \(.applicationName) 记账"
            ],
            shortTitle: "一句话记账",
            systemImageName: "waveform"
        )
        AppShortcut(
            intent: LogTransactionIntent(),
            phrases: [
                "在 \(.applicationName) 记录交易"
            ],
            shortTitle: "记录交易",
            systemImageName: "creditcard"
        )
    }
}
