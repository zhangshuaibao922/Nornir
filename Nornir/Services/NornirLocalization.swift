import Foundation

/// Supported app display languages for global release (zh-Hans, zh-Hant, en, ja + System Default).
enum AppLanguage: String, CaseIterable, Identifiable, Codable, Sendable {
    case system = "system"
    case zhHans = "zh-Hans"
    case zhHant = "zh-Hant"
    case en = "en"
    case ja = "ja"

    var id: String { rawValue }

    /// Resolves `.system` into one of the 4 concrete supported languages.
    func resolved(preferredLanguages: [String] = Locale.preferredLanguages) -> AppLanguage {
        if self != .system { return self }
        for tag in preferredLanguages {
            let lower = tag.lowercased()
            if lower.hasPrefix("ja") { return .ja }
            if lower.hasPrefix("zh-hant") || lower.hasPrefix("zh-tw") || lower.hasPrefix("zh-hk") || lower.hasPrefix("zh-mo") {
                return .zhHant
            }
            if lower.hasPrefix("zh") { return .zhHans }
            if lower.hasPrefix("en") { return .en }
        }
        return .en
    }

    var localeIdentifier: String {
        switch resolved() {
        case .zhHans: return "zh-Hans"
        case .zhHant: return "zh-Hant"
        case .en: return "en"
        case .ja: return "ja"
        case .system: return "en"
        }
    }

    var locale: Locale {
        Locale(identifier: localeIdentifier)
    }

    var pickerLabel: String {
        switch self {
        case .system: return L10n.t("跟随系统")
        case .zhHans: return "简体中文"
        case .zhHant: return "繁體中文"
        case .en: return "English"
        case .ja: return "日本語"
        }
    }

    var shortSummaryLabel: String {
        switch self {
        case .system: return L10n.t("跟随系统")
        case .zhHans: return "简体中文"
        case .zhHant: return "繁體中文"
        case .en: return "English"
        case .ja: return "日本語"
        }
    }

    var aiResponseInstruction: String {
        switch resolved() {
        case .zhHans: return "请使用简体中文输出名称、总结与建议。"
        case .zhHant: return "請使用繁體中文輸出名稱、總結與建議。"
        case .en: return "Respond strictly in natural, concise English for all names, summaries, and notes."
        case .ja: return "料理名・要約・メモは自然で簡潔な日本語で出力してください。"
        case .system: return "Respond strictly in natural, concise English."
        }
    }

    var speechLocaleIdentifier: String {
        switch resolved() {
        case .zhHans: return "zh-CN"
        case .zhHant: return "zh-TW"
        case .en: return "en-US"
        case .ja: return "ja-JP"
        case .system: return "en-US"
        }
    }
}

/// Supported display currencies for global Spend tracking.
enum AppCurrency: String, CaseIterable, Identifiable, Codable, Sendable {
    case auto = "auto"
    case cny = "CNY"
    case usd = "USD"
    case hkd = "HKD"
    case twd = "TWD"
    case jpy = "JPY"
    case eur = "EUR"
    case gbp = "GBP"

    var id: String { rawValue }

    var fixedSymbol: String {
        switch self {
        case .auto: return ""
        case .cny: return "¥"
        case .usd: return "$"
        case .hkd: return "HK$"
        case .twd: return "NT$"
        case .jpy: return "¥"
        case .eur: return "€"
        case .gbp: return "£"
        }
    }

    func resolvedSymbol(
        language: AppLanguage = L10n.currentLanguage,
        regionCode: String? = Locale.current.region?.identifier
    ) -> String {
        if self != .auto { return fixedSymbol }
        if let region = regionCode?.uppercased() {
            switch region {
            case "HK", "MO": return "HK$"
            case "TW": return "NT$"
            case "CN", "JP": return "¥"
            case "GB": return "£"
            case "DE", "FR", "IT", "ES", "NL", "BE", "AT", "IE", "FI", "PT", "GR": return "€"
            case "US", "CA", "AU", "NZ", "SG": return "$"
            default: break
            }
        }
        switch language.resolved() {
        case .zhHans, .ja: return "¥"
        case .zhHant: return "NT$"
        case .en, .system: return "$"
        }
    }

    var displayName: String {
        switch self {
        case .auto: return L10n.t("自动（随地区）")
        case .cny: return "CNY ¥"
        case .usd: return "USD $"
        case .hkd: return "HKD HK$"
        case .twd: return "TWD NT$"
        case .jpy: return "JPY ¥"
        case .eur: return "EUR €"
        case .gbp: return "GBP £"
        }
    }
}

private struct NornirL10nPayload: Decodable {
    let strings: [String: [String: String]]
    let categories: [String: [String: String]]
    let equipments: [String: [String: String]]
}

/// Thread-safe runtime localization service backed by the shared `NornirL10n.json` catalog
/// (kept 1:1 synchronized with `.lproj/Localizable.strings` and Android assets).
enum L10n {
    private static let lock = NSLock()
    private static nonisolated(unsafe) var cachedPreference: AppLanguage = {
        let raw = UserDefaults.standard.string(forKey: "nornir.app.language") ?? AppLanguage.system.rawValue
        return AppLanguage(rawValue: raw) ?? .system
    }()
    private static nonisolated(unsafe) var cachedCurrency: AppCurrency = {
        let raw = UserDefaults.standard.string(forKey: "nornir.spend.currency") ?? AppCurrency.auto.rawValue
        return AppCurrency(rawValue: raw) ?? .auto
    }()

    private static let catalog: NornirL10nPayload = {
        if let url = Bundle.main.url(forResource: "NornirL10n", withExtension: "json"),
           let data = try? Data(contentsOf: url),
           let decoded = try? JSONDecoder().decode(NornirL10nPayload.self, from: data) {
            return decoded
        }
        return NornirL10nPayload(strings: [:], categories: [:], equipments: [:])
    }()

    static var preferredLanguage: AppLanguage {
        lock.lock()
        defer { lock.unlock() }
        return cachedPreference
    }

    static var currentLanguage: AppLanguage {
        preferredLanguage.resolved()
    }

    static var preferredCurrency: AppCurrency {
        lock.lock()
        defer { lock.unlock() }
        return cachedCurrency
    }

    static var currencySymbol: String {
        preferredCurrency.resolvedSymbol(language: currentLanguage)
    }

    static var isChineseUI: Bool {
        let lang = currentLanguage
        return lang == .zhHans || lang == .zhHant
    }

    static func update(language: AppLanguage? = nil, currency: AppCurrency? = nil) {
        lock.lock()
        defer { lock.unlock() }
        if let language { cachedPreference = language }
        if let currency { cachedCurrency = currency }
    }

    /// Translates a Simplified Chinese base UI key into the active app language.
    static func t(_ zhHans: String) -> String {
        let lang = currentLanguage
        if lang == .zhHans { return zhHans }
        if let mapped = catalog.strings[lang.rawValue]?[zhHans], !mapped.isEmpty {
            return mapped
        }
        return zhHans
    }

    /// Inline 4-language selector for dynamic interpolated strings.
    static func pick(zhHans: String, zhHant: String, en: String, ja: String) -> String {
        switch currentLanguage {
        case .zhHans: return zhHans
        case .zhHant: return zhHant
        case .en, .system: return en
        case .ja: return ja
        }
    }

    static func equipmentName(key: String, fallback: String) -> String {
        let lang = currentLanguage
        if let entry = catalog.equipments[key], let localized = entry[lang.rawValue], !localized.isEmpty {
            return localized
        }
        return t(fallback)
    }

    static func categoryName(key: String, fallback: String) -> String {
        let lang = currentLanguage
        if let entry = catalog.categories[key], let localized = entry[lang.rawValue], !localized.isEmpty {
            return localized
        }
        return t(fallback)
    }

    static func formatMoney(_ amount: Double, signed: Bool = false, isIncome: Bool = false) -> String {
        let sym = currencySymbol
        let sign = signed ? (isIncome ? "+" : "-") : ""
        return "\(sign)\(sym)\(String(format: "%.2f", amount))"
    }

    static func formatWholeMoney(_ amount: Int) -> String {
        let sym = currencySymbol
        return "\(sym)\(amount.formatted())"
    }
}
