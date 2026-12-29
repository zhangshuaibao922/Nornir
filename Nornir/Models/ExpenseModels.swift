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
        case .dining: return "餐饮"
        case .transport: return "交通"
        case .groceries: return "日用"
        case .shopping: return "购物"
        case .fitness: return "运动健身"
        case .entertainment: return "娱乐"
        case .housing: return "居住账单"
        case .health: return "医疗"
        case .income: return "收入"
        case .other: return "其他"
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
        case .applePay: return "Apple Pay"
        case .wechatPay: return "微信支付"
        case .alipay: return "支付宝"
        case .bankSMS: return "银行短信"
        case .screenshot: return "截屏自动记"
        case .voice: return "Siri 语音"
        case .csvImport: return "账单导入"
        case .manual: return "手动记录"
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
