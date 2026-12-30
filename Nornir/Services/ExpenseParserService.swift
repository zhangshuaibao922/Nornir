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

    /// Payment screenshot pipeline (WeChat Pay / Alipay / Apple Pay / Receipts):
    /// Prefers user-configured BYOK Vision + OCR AI when configured and consented for maximum accuracy
    /// on merchant names & deduction vs. refund signs, and always falls back to offline OCR + deterministic rules.
    static func parsePaymentScreenshot(
        imageData: Data,
        ocrText: String,
        allowRemoteAI: Bool = true
    ) async -> ParsedExpense? {
        if allowRemoteAI {
            let config = AIConfigStore.loadSnapshotFromStorage()
            let hasConsent = AIConfigStore.hasStoredConsent(for: .expenseText, snapshot: config)
                || AIConfigStore.hasStoredConsent(for: .mealPhoto, snapshot: config)
            if config.isConfigured && hasConsent,
               let aiParsed = try? await AIVisionService.extractExpenseFromScreenshot(
                   imageData: imageData,
                   ocrText: ocrText,
                   config: config
               ),
               aiParsed.amount > 0 {
                return aiParsed
            }
        }

        let trimmed = ocrText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        return await parseIntelligently(
            rawText: trimmed,
            hintSource: nil,
            allowRemoteAIFallback: allowRemoteAI
        )
    }

    // MARK: - Bank Transaction SMS Pipeline (Strict 5-Gate Parser for BOTH 扣款 - and 加款 +)

    private static let bankHardNonDebitMarkers: [String] = [
        "消费退款", "消费退货", "消费撤销", "消费返现",
        "退款", "退货", "退回", "撤销", "冲正", "返现",
        "收入", "转入", "存入", "收款", "来账", "汇入",
        "工资", "代发", "结息", "分红", "还款",
        "余额增加", "额度增加", "增加至",
        "获赠", "验证码", "动态码", "校验码", "应还款", "账单已出"
    ]

    private static let bankDebitMarkers: [String] = [
        "支出", "支取", "扣款", "扣费", "消费", "付款", "支付",
        "转出", "取款", "取现", "代扣", "扣划", "扣除",
        "划扣", "刷卡", "缴费", "出账", "购买"
    ]

    private static let smsHardRejectMarkers: [String] = [
        // OTP / security verification
        "验证码", "动态码", "校验码", "动态密码", "短信口令", "支付密码", "授权码", "切勿泄露", "请勿告知", "支付验证",
        // Failed / upcoming (not executed)
        "扣款失败", "支付失败", "交易失败", "付款失败", "转账失败", "余额不足", "未能扣款", "即将扣款", "预约扣款",
        // Bill statements / internal credit-card repayments / credit limit changes / loans
        "账单已出", "本期账单", "电子账单", "应还款", "最低还款", "最后还款日", "还款提醒", "到期还款",
        "信用卡还款", "自动还款", "已还清", "还款人民币", "还款金额", "还款成功",
        "提额", "临时额度", "固定额度", "可用额度增加", "额度调整", "授信额度", "备用金", "贷款额度", "可借额度", "年化利率", "分期申请",
        // Ads / promos / express / telecom
        "退订回", "回复td", "回复t", "回复n", "回复r", "拒收回", "点击申请", "立即申请", "点击领取", "立即领取",
        "最高可享", "最高返现", "满减", "立减金", "优惠券", "大促", "抢购",
        "取件码", "快递", "快件", "驿站", "流量", "话费余额", "通话分钟"
    ]

    private static let bankSenderKeywords: [String] = [
        "银行", "銀行", "招行", "工行", "建行", "农行", "中行", "交行", "邮储", "中信", "浦发",
        "民生", "光大", "平安", "兴业", "广发", "华夏", "浙商", "渤海", "微众", "网商",
        "银联", "云闪付", "农商行", "信用社", "储蓄卡", "信用卡", "借记卡", "贷记卡",
        "bank", "visa", "mastercard", "amex", "chase", "hsbc", "citi", "カード", "クレジット"
    ]

    private static let bankAccountStructureMarkers: [String] = [
        "尾号", "尾號", "账户", "帳戶", "账号", "卡号", "储蓄卡", "信用卡", "借记卡", "贷记卡",
        "活期", "一卡通", "银行卡", "本行", "他行",
        "ending in", "card", "acct", "account", "カード", "口座"
    ]

    private static let smsRefundCreditMarkers: [String] = [
        "消费退款", "消费退货", "消费撤销", "消费返现",
        "退款", "退货", "退回", "冲正", "撤销"
    ]

    private static let smsStrongCreditMarkers: [String] = [
        "工资", "代发", "薪资", "奖金", "报销", "收入", "转入", "存入",
        "他行来账", "来账", "收款", "收到转账", "结息", "分红", "股息", "返现",
        "提现到账", "汇入", "加款", "余额增加"
    ]

    private static let smsWeakCreditMarkers: [String] = ["入账", "到账", "增加"]

    private static let smsStrictDebitMarkers: [String] = [
        "支出", "支取", "扣款", "扣费", "消费", "消費", "付款", "支付",
        "转出", "轉出", "取款", "取现", "代扣", "扣划", "扣除", "划扣",
        "刷卡", "缴费", "出账", "引き落とし", "ご利用", "お支払い", "決済",
        "charged", "spent", "debited", "purchase", "payment", "paid"
    ]

    /// Returns true when a bank SMS represents an inflow, balance increase, refund, repayment, or OTP
    /// rather than an actual outgoing charge.
    static func isNonDebitBankSMS(_ rawText: String) -> Bool {
        let text = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return true }
        let lower = text.lowercased()
        if smsHardRejectMarkers.contains(where: { lower.contains($0) }) {
            return true
        }
        if bankHardNonDebitMarkers.contains(where: { text.contains($0) }) {
            return true
        }
        return !bankDebitMarkers.contains(where: { text.contains($0) })
    }

    /// Strict 5-gate financial SMS parser supporting BOTH outgoing deductions (扣款 -)
    /// and incoming bank credits/refunds/salary (加款 +).
    /// Rejects chats, personal texts, OTPs, credit-card repayments, limit changes, ads, and bare numbers.
    static func parseBankTransactionSMS(
        _ rawText: String,
        senderTitle: String = ""
    ) -> ParsedExpense? {
        let body = rawText
            .replacingOccurrences(of: "￥", with: "¥")
            .replacingOccurrences(of: "，", with: ",")
            .replacingOccurrences(of: "－", with: "-")
            .replacingOccurrences(of: "−", with: "-")
            .replacingOccurrences(of: "＋", with: "+")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let header = senderTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !body.isEmpty else { return nil }

        let combined = header.isEmpty ? body : "\(header)\n\(body)"
        let lowerCombined = combined.lowercased()

        // Gate 1: Hard reject OTPs, failed debits, repayments, bill statements, limit changes, ads, express, telecom
        if smsHardRejectMarkers.contains(where: { lowerCombined.contains($0) }) { return nil }
        let hasCurrencyUnit = combined.contains("元") || combined.contains("¥")
            || combined.contains("人民币") || lowerCombined.contains("rmb") || lowerCombined.contains("cny")
        if combined.contains("积分") && !hasCurrencyUnit { return nil }

        // Gate 2: Verified bank/financial sender + card/account structure
        let compactHeader = header.replacingOccurrences(of: " ", with: "").replacingOccurrences(of: "-", with: "")
        let isShortcode = compactHeader.range(of: #"^(?:1069\d{4,}|95[1356]\d{2,3})$"#, options: .regularExpression) != nil
        let hasBankIdentity = bankSenderKeywords.contains(where: { lowerCombined.contains($0) }) || isShortcode
        let hasMaskedAccount = body.range(of: #"(?:\*{2,}\d{4}|您\d{4}|卡\d{4}|账户\d{4}|[Xx]{2,}\d{4})"#, options: .regularExpression) != nil
        let lowerBody = body.lowercased()
        let hasAccountStructure = bankAccountStructureMarkers.contains(where: { lowerBody.contains($0) }) || hasMaskedAccount
        guard hasBankIdentity && hasAccountStructure else { return nil }

        // Gate 3: Strip balance/limit clauses and require EXPLICIT currency amount (never bare numbers like "80")
        let sanitized = stripBalanceClauses(from: body).trimmingCharacters(in: .whitespacesAndNewlines)
        guard let extracted = extractStrictSMSCurrencyAmount(from: sanitized),
              extracted.amount > 0, extracted.amount < 10_000_000 else {
            return nil
        }

        // Gate 4: Strict direction classification (扣款 - vs 加款 +)
        // Strip parenthetical counterparty/memo and brand noun "支付宝" before checking action verbs
        // so "转入(支付宝提现)" is not misclassified by the substring "支付".
        let actionText = sanitized
            .replacingOccurrences(of: #"[（(][^）)\n]{1,36}[）)]"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: "支付宝", with: " ")
        let lowerAction = actionText.lowercased()
        let isRefund = smsRefundCreditMarkers.contains(where: { sanitized.lowercased().contains($0) })
        let hasStrongCredit = smsStrongCreditMarkers.contains(where: { lowerAction.contains($0) })
        let hasWeakCredit = smsWeakCreditMarkers.contains(where: { lowerAction.contains($0) })
        let hasDebit = smsStrictDebitMarkers.contains(where: { lowerAction.contains($0) })

        let isIncome: Bool
        if isRefund {
            isIncome = true
        } else if extracted.explicitSign < 0 {
            isIncome = false
        } else if extracted.explicitSign > 0 {
            isIncome = true
        } else if hasStrongCredit && !hasDebit {
            isIncome = true
        } else if hasDebit {
            isIncome = false
        } else if hasStrongCredit || hasWeakCredit {
            isIncome = true
        } else {
            return nil
        }

        // Gate 5: Clean bank/merchant extraction
        let merchant = extractBankSMSMerchant(from: sanitized, senderTitle: header, isIncome: isIncome, isRefund: isRefund)
        let category: ExpenseCategory = isIncome ? .income : inferCategory(merchant: merchant, fullText: sanitized)

        return ParsedExpense(
            amount: extracted.amount,
            isIncome: isIncome,
            merchant: merchant,
            category: category,
            source: .bankSMS,
            occurredAt: Date(),
            note: isRefund ? "银行退款" : "",
            rawSnippet: String(body.prefix(240))
        )
    }

    private static func extractStrictSMSCurrencyAmount(from text: String) -> (amount: Double, explicitSign: Int)? {
        let patterns = [
            #"(?:人民币|RMB|CNY|USD|HKD|TWD|JPY|EUR|GBP|NT\$|HK\$)\s*([-+])?\s*[¥￥$€£]?\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*(?:元|円)?"#,
            #"([-+])?\s*(?:HK\$|NT\$|[¥￥$€£])\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"#,
            #"([-+])?\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)\s*(?:元|円)"#
        ]
        for pattern in patterns {
            if let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) {
                let ns = text as NSString
                let matches = regex.matches(in: text, range: NSRange(location: 0, length: ns.length))
                for match in matches where match.numberOfRanges > 2 {
                    let signRange = match.range(at: 1)
                    let sign = signRange.location != NSNotFound ? parseSign(ns.substring(with: signRange)) : 0
                    let rawNum = ns.substring(with: match.range(at: 2)).replacingOccurrences(of: ",", with: "")
                    if let val = Double(rawNum), val > 0, val < 10_000_000 {
                        return (val, sign)
                    }
                }
            }
        }
        return nil
    }

    private static func extractBankSMSMerchant(
        from sanitizedBody: String,
        senderTitle: String,
        isIncome: Bool,
        isRefund: Bool
    ) -> String {
        var bankName: String? = nil
        if let regex = try? NSRegularExpression(pattern: #"[【\[]([^】\]]{2,16})[】\]]"#),
           let match = regex.firstMatch(in: sanitizedBody, range: NSRange(location: 0, length: (sanitizedBody as NSString).length)),
           match.numberOfRanges > 1 {
            bankName = (sanitizedBody as NSString).substring(with: match.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
        } else if bankSenderKeywords.contains(where: { senderTitle.contains($0) }) {
            bankName = senderTitle
        }

        let explicitPatterns = [
            #"(?:收款方|商户全称|商户名称|商品说明|交易对方|商家)\s*[:：]?\s*([^\n,，。]{2,32})"#,
            #"向\s*([^\n,，。支付付款]{2,24})\s*(?:付款|支付)"#,
            #"在\s*([^\n,，。消费支出扣款在]{2,24}?)\s*(?:消费|支出|扣款)"#,
            #"于\s*([^\n,，。消费支出扣款在\d年月日时分:：]{2,24}?)\s*(?:消费|支出|扣款)"#,
            #"(?:支出|消费|扣款|付款|支付|转入|转出|入账|来账)\s*[（(]([^）)\n]{2,26})[）)]"#
        ]
        for pattern in explicitPatterns {
            if let regex = try? NSRegularExpression(pattern: pattern),
               let match = regex.firstMatch(in: sanitizedBody, range: NSRange(location: 0, length: (sanitizedBody as NSString).length)),
               match.numberOfRanges > 1 {
                let candidate = (sanitizedBody as NSString).substring(with: match.range(at: 1))
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                if candidate.count >= 2 && !isSystemNoiseLine(candidate) {
                    return candidate
                }
            }
        }

        if isRefund {
            if let bankName, !bankName.isEmpty { return "\(bankName)退款" }
            return "银行退款"
        }
        if isIncome {
            let tag: String
            if sanitizedBody.contains("工资") || sanitizedBody.contains("代发") || sanitizedBody.contains("薪资") {
                tag = "工资入账"
            } else if sanitizedBody.contains("报销") {
                tag = "报销入账"
            } else if sanitizedBody.contains("结息") {
                tag = "结息入账"
            } else if sanitizedBody.contains("分红") {
                tag = "分红入账"
            } else if sanitizedBody.contains("转入") || sanitizedBody.contains("来账") {
                tag = "转账入账"
            } else if sanitizedBody.contains("存入") {
                tag = "现金存入"
            } else {
                tag = "银行入账"
            }
            if let bankName, !bankName.isEmpty, !tag.hasPrefix("银行") {
                return "\(bankName) · \(tag)"
            }
            return tag
        }

        if let bankName, !bankName.isEmpty { return "\(bankName)扣款" }
        return "银行扣款"
    }

    /// Strict debit-only parser for callers that want outgoing bank deductions only.
    static func parseBankDebitSMS(
        _ rawText: String,
        allowRemoteAIFallback: Bool = true
    ) async -> ParsedExpense? {
        guard !isNonDebitBankSMS(rawText) else { return nil }
        if let tx = parseBankTransactionSMS(rawText) {
            return (!tx.isIncome && tx.amount > 0) ? tx : nil
        }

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
            of: #"(?:当前|活期|账户|卡内|可用|交易后|账面|最新|剩余)?(?:余额|额度)\s*(?:为|增至|增加至|变更为|[:：])?\s*(?:人民币|RMB|CNY|¥|￥)?\s*[-+]?[0-9,]+(?:\.[0-9]{1,2})?\s*元?"#,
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

        guard let extracted = extractAmountWithSign(from: normalized, lines: lines), extracted.amount > 0 else {
            return nil
        }

        let isIncome = detectIsIncome(in: normalized, explicitSign: extracted.explicitSign)
        let merchant = extractMerchant(from: normalized, lines: lines, source: detectedSource)
        let category: ExpenseCategory = isIncome ? .income : inferCategory(merchant: merchant, fullText: normalized)

        return ParsedExpense(
            amount: extracted.amount,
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

    private static func sanitizePaymentPageNoise(from text: String) -> String {
        let uiNoisePhrases = [
            "申请退款", "发起退款", "极速退款", "退款说明", "退款规则", "退款进度", "退款记录", "退款政策",
            "售后/退款", "退换/售后", "联系商户退款", "可申请退款", "联系客服退款", "无理由退货", "7天无理由退货",
            "支持退换", "笔笔返现", "消费金", "立减金", "优惠券", "微信支付有优惠",
            "金币", "蚂蚁积分", "积分", "能量", "芝麻粒", "零钱通", "余额宝", "昨日收益",
            "收款方", "收款商户", "收款人", "商户收款"
        ]
        var cleaned = text
        for phrase in uiNoisePhrases {
            cleaned = cleaned.replacingOccurrences(of: phrase, with: " ")
        }
        return cleaned
    }

    private static func detectIsIncome(in text: String, explicitSign: Int = 0) -> Bool {
        let cleaned = sanitizePaymentPageNoise(from: text)

        // 1. Unambiguous completed refund / reversal status
        let completedRefundMarkers = [
            "消费退款", "消费退货", "消费撤销", "消费返现",
            "已全额退款", "已部分退款", "退款成功", "退款到账", "退款已到账",
            "已退回", "退回零钱", "退回银行卡", "退回账户", "退回原支付方式",
            "已撤销", "冲正"
        ]
        if completedRefundMarkers.contains(where: { cleaned.contains($0) }) {
            return true
        }

        // 2. Explicit negative sign on hero payment amount (e.g. "-¥27.50" or "-27.50") is ALWAYS an expense
        if explicitSign < 0 {
            return false
        }

        // 3. Explicit positive sign on hero payment amount (e.g. "+¥500.00" or "+500.00") is income
        if explicitSign > 0 {
            return true
        }

        // 4. Strong outgoing payment / deduction markers take precedence over incidental words like "到账"/"入账"
        let strongExpenseMarkers = [
            "支付成功", "付款成功", "扣款成功", "扣费成功", "扣费凭证", "扣款通知",
            "自动扣款", "免密支付", "快捷支付", "刷卡消费", "消费支出",
            "付款金额", "支付金额", "实付", "实付款", "扣款金额", "扣费金额",
            "付款方式", "支付方式", "扣款", "扣费", "代扣", "扣划", "划扣", "扣除",
            "支出", "消费", "转出", "取款", "取现", "缴费", "花了", "买了", "付了", "付款"
        ]
        if strongExpenseMarkers.contains(where: { cleaned.contains($0) }) {
            return false
        }

        // 5. Clear income / inflow markers when no outgoing debit marker is present
        let incomeMarkers = [
            "收款成功", "收款到账", "已收款", "已存入零钱", "收到转账", "转账收款",
            "二维码收款", "红包收款", "收到红包", "工资", "代发",
            "收入", "入账", "转入", "存入", "到账", "结息", "分红", "返现", "报销",
            "退回", "退款", "增加"
        ]
        if incomeMarkers.contains(where: { cleaned.contains($0) }) {
            return true
        }

        return false
    }

    private static func isNonTransactionAmountLine(_ line: String) -> Bool {
        let primaryLabels = ["实付", "付款金额", "支付金额", "扣款金额", "扣费金额", "交易金额", "消费金额", "支出金额"]
        if primaryLabels.contains(where: { line.contains($0) }) {
            return false
        }
        let nonTxMarkers = ["余额", "额度", "优惠", "立减", "红包", "满", "折扣", "省", "返现", "金币", "积分", "能量", "芝麻粒", "收益"]
        return nonTxMarkers.contains(where: { line.contains($0) })
    }

    private static func parseSign(_ token: String?) -> Int {
        guard let token else { return 0 }
        let t = token.trimmingCharacters(in: .whitespacesAndNewlines)
        if t == "-" || t == "－" || t == "−" { return -1 }
        if t == "+" || t == "＋" { return 1 }
        return 0
    }

    private static func extractAmountWithSign(from text: String, lines: [String]) -> (amount: Double, explicitSign: Int)? {
        let normalizedSigns = text
            .replacingOccurrences(of: "－", with: "-")
            .replacingOccurrences(of: "−", with: "-")
            .replacingOccurrences(of: "＋", with: "+")
        let normalizedLines = lines.map {
            $0.replacingOccurrences(of: "－", with: "-")
                .replacingOccurrences(of: "−", with: "-")
                .replacingOccurrences(of: "＋", with: "+")
        }

        // Priority 1: Standalone hero signed currency / decimal line (typical WeChat Pay & Alipay hero amount: "-¥27.50", "-27.50", "+¥500.00")
        let heroSignedPatterns = [
            #"^([-+])\s*¥\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)$"#,
            #"^([-+])\s*([0-9]{1,7}(?:,[0-9]{3})*\.[0-9]{2})$"#
        ]
        for line in normalizedLines where !isNonTransactionAmountLine(line) {
            for pattern in heroSignedPatterns {
                if let regex = try? NSRegularExpression(pattern: pattern),
                   let match = regex.firstMatch(in: line, range: NSRange(location: 0, length: (line as NSString).length)),
                   match.numberOfRanges > 2 {
                    let ns = line as NSString
                    let sign = parseSign(ns.substring(with: match.range(at: 1)))
                    let rawNum = ns.substring(with: match.range(at: 2)).replacingOccurrences(of: ",", with: "")
                    if let val = Double(rawNum), val > 0, val < 1_000_000 {
                        return (val, sign)
                    }
                }
            }
        }

        // Strip balance clauses before full-text matching so account balances are never misread as transaction amounts
        let textWithoutBalance = stripBalanceClauses(from: normalizedSigns)
        let nonPromoText = normalizedLines
            .filter { !isNonTransactionAmountLine($0) }
            .joined(separator: "\n")
        let candidateTexts = [stripBalanceClauses(from: nonPromoText), textWithoutBalance]

        // Priority 2: Explicit currency symbol or labeled amount
        let patterns = [
            #"([-+])?\s*¥\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"#,
            #"(?:实付款|实付|付款金额|支付金额|扣款金额|扣费金额|交易金额|消费金额|支出金额|人民币|RMB|CNY|金额|合计|消费|支出|扣款|扣费|代扣|付款|花了|花费)\s*[:：]?\s*([-+])?\s*¥?\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?)"#,
            #"([-+])?\s*([0-9]{1,6}(?:\.[0-9]{1,2})?)\s*(?:元|块|RMB|CNY)"#,
            #"^([-+])?\s*([0-9]{1,6}\.[0-9]{2})$"#
        ]

        for candidate in candidateTexts where !candidate.isEmpty {
            for pattern in patterns {
                if let regex = try? NSRegularExpression(pattern: pattern, options: [.anchorsMatchLines, .caseInsensitive]) {
                    let nsText = candidate as NSString
                    let matches = regex.matches(in: candidate, range: NSRange(location: 0, length: nsText.length))
                    for match in matches where match.numberOfRanges > 2 {
                        let signRange = match.range(at: 1)
                        let sign = signRange.location != NSNotFound ? parseSign(nsText.substring(with: signRange)) : 0
                        let rawNum = nsText.substring(with: match.range(at: 2))
                            .replacingOccurrences(of: ",", with: "")
                        if let val = Double(rawNum), val > 0, val < 1_000_000 {
                            return (val, sign)
                        }
                    }
                }
            }
        }

        // Priority 3: Standalone numeric line on payment screens (e.g. "-38.50" or "25.00")
        for line in normalizedLines where !isNonTransactionAmountLine(line) {
            let sign: Int = line.hasPrefix("-") ? -1 : (line.hasPrefix("+") ? 1 : 0)
            let cleaned = line.replacingOccurrences(of: ",", with: "")
                .replacingOccurrences(of: "-", with: "")
                .replacingOccurrences(of: "+", with: "")
                .trimmingCharacters(in: .whitespaces)
            if let val = Double(cleaned), val > 0, val < 500_000, cleaned.contains(".") {
                return (val, sign)
            }
        }

        // Priority 4: Natural voice phrase trailing number (e.g. "咖啡 19.9" or "打车28")
        if let regex = try? NSRegularExpression(pattern: #"([0-9]{1,5}(?:\.[0-9]{1,2})?)"#) {
            let nsText = textWithoutBalance as NSString
            let matches = regex.matches(in: textWithoutBalance, range: NSRange(location: 0, length: nsText.length))
            if let last = matches.last, last.numberOfRanges > 1 {
                let rawNum = nsText.substring(with: last.range(at: 1))
                if let val = Double(rawNum), val > 0, val < 100_000 {
                    return (val, 0)
                }
            }
        }

        return nil
    }

    private static func extractMerchant(from text: String, lines: [String], source: PaymentSource) -> String {
        // Explicit labeled field in WeChat/Alipay/Receipts
        let labeledPatterns = [
            #"(?:收款方|商户全称|商户名称|商品说明|交易对方|商家)\s*[:：]?\s*([^\n,，。]{2,32})"#,
            #"向\s*([^\n,，。支付付款]{2,24})\s*(?:付款|支付)"#,
            #"在\s*([^\n,，。消费支出扣款在]{2,24}?)\s*(?:消费|支出|扣款)"#,
            #"于\s*([^\n,，。消费支出扣款在\d年月日时分:：]{2,24}?)\s*(?:消费|支出|扣款)"#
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
        @Guide(description: "True ONLY for genuine income/salary received or completed refund; MUST be false for any payment, debit, deduction, purchase, transfer-out, or negative amount (-)")
        var isIncome: Bool
        @Guide(description: "One of: dining, transport, groceries, shopping, fitness, entertainment, housing, health, income, other")
        var categoryKey: String
    }

    private static func parseWithFoundationModels(rawText: String, hintSource: PaymentSource?) async -> ParsedExpense? {
        guard SystemLanguageModel.default.isAvailable else { return nil }
        do {
            let session = LanguageModelSession(instructions: "Extract bookkeeping expense fields from Chinese or English payment text. Any deduction, payment, purchase, or negative amount (-) MUST have isIncome=false. Ignore footer UI buttons like 申请退款/笔笔返现/收款方.")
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
