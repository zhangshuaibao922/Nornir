import Foundation
import SwiftData
import SwiftUI

enum ExpenseCategory: String, CaseIterable, Codable, Identifiable, Sendable {
    case dining
    case transport
    case groceries
    case shopping
    case fitness
    case entertainment
    case housing
    case health
    case income
    case other

    var id: String { rawValue }

    var title: String {
        switch self {
        case .dining: return L10n.t("餐饮")
        case .transport: return L10n.t("交通")
        case .groceries: return L10n.t("日用")
        case .shopping: return L10n.t("购物")
        case .fitness: return L10n.t("运动健身")
        case .entertainment: return L10n.t("娱乐")
        case .housing: return L10n.t("居住账单")
        case .health: return L10n.t("医疗")
        case .income: return L10n.t("收入")
        case .other: return L10n.t("其他")
        }
    }

    var symbolName: String {
        switch self {
        case .dining: return "fork.knife"
        case .transport: return "tram.fill"
        case .groceries: return "basket.fill"
        case .shopping: return "bag.fill"
        case .fitness: return "dumbbell.fill"
        case .entertainment: return "film.fill"
        case .housing: return "house.fill"
        case .health: return "cross.case.fill"
        case .income: return "arrow.down.circle.fill"
        case .other: return "square.grid.2x2.fill"
        }
    }

    var tintColor: Color {
        switch self {
        case .dining: return .orange
        case .transport: return .blue
        case .groceries: return .teal
        case .shopping: return .pink
        case .fitness: return NornirTheme.trainAccent
        case .entertainment: return .purple
        case .housing: return .indigo
        case .health: return .red
        case .income: return .green
        case .other: return .gray
        }
    }

    static var expenseOnlyCases: [ExpenseCategory] {
        allCases.filter { $0 != .income }
    }
}

enum PaymentSource: String, CaseIterable, Codable, Sendable {
    case applePay
    case wechatPay
    case alipay
    case bankSMS
    case screenshot
    case voice
    case csvImport
    case manual

    var title: String {
        switch self {
        case .applePay: return L10n.t("Apple Pay")
        case .wechatPay: return L10n.t("微信支付")
        case .alipay: return L10n.t("支付宝")
        case .bankSMS: return L10n.t("银行扣款")
        case .screenshot: return L10n.t("截屏自动记")
        case .voice: return L10n.t("Siri 语音")
        case .csvImport: return L10n.t("账单导入")
        case .manual: return L10n.t("手动记录")
        }
    }

    var symbolName: String {
        switch self {
        case .applePay: return "apple.logo"
        case .wechatPay: return "message.fill"
        case .alipay: return "creditcard.fill"
        case .bankSMS: return "envelope.badge.fill"
        case .screenshot: return "viewfinder"
        case .voice: return "waveform"
        case .csvImport: return "doc.text.fill"
        case .manual: return "pencil"
        }
    }
}

@Model
final class ExpenseRecord {
    var id: UUID = UUID()
    var amount: Double = 0
    var isIncome: Bool = false
    var merchant: String = ""
    var categoryRaw: String = ExpenseCategory.dining.rawValue
    var sourceRaw: String = PaymentSource.manual.rawValue
    var occurredAt: Date = Date()
    var dayKey: String = ""
    var note: String = ""
    var rawSnippet: String = ""
    var dedupFingerprint: String = ""

    init(
        id: UUID = UUID(),
        amount: Double,
        isIncome: Bool = false,
        merchant: String,
        category: ExpenseCategory = .dining,
        source: PaymentSource = .manual,
        occurredAt: Date = Date(),
        note: String = "",
        rawSnippet: String = "",
        dedupFingerprint: String = ""
    ) {
        self.id = id
        self.amount = abs(amount)
        self.isIncome = isIncome
        self.merchant = merchant
        self.categoryRaw = category.rawValue
        self.sourceRaw = source.rawValue
        self.occurredAt = occurredAt
        self.dayKey = DayKeyFormatter.dayKey(for: occurredAt)
        self.note = note
        self.rawSnippet = rawSnippet
        self.dedupFingerprint = dedupFingerprint
    }

    var category: ExpenseCategory {
        get { ExpenseCategory(rawValue: categoryRaw) ?? .other }
        set { categoryRaw = newValue.rawValue }
    }

    var source: PaymentSource {
        get { PaymentSource(rawValue: sourceRaw) ?? .manual }
        set { sourceRaw = newValue.rawValue }
    }
}

@Model
final class MerchantCategoryRule {
    var id: UUID = UUID()
    var normalizedMerchant: String = ""
    var categoryRaw: String = ExpenseCategory.other.rawValue
    var updatedAt: Date = Date()

    init(normalizedMerchant: String, category: ExpenseCategory) {
        self.id = UUID()
        self.normalizedMerchant = normalizedMerchant
        self.categoryRaw = category.rawValue
        self.updatedAt = Date()
    }

    var category: ExpenseCategory {
        get { ExpenseCategory(rawValue: categoryRaw) ?? .other }
        set { categoryRaw = newValue.rawValue }
    }
}
