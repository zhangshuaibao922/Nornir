import Foundation
import Observation
import SwiftUI

enum NornirTab: String, CaseIterable, Identifiable, Hashable, Codable, Sendable {
    case train
    case meals
    case spend

    var id: String { rawValue }

    static let defaultOrder: [NornirTab] = [.train, .meals, .spend]

    var title: String {
        switch self {
        case .train: return L10n.t("训练")
        case .meals: return L10n.t("饮食")
        case .spend: return L10n.t("账单")
        }
    }

    var systemImage: String {
        switch self {
        case .train: return "dumbbell.fill"
        case .meals: return "fork.knife"
        case .spend: return "creditcard.fill"
        }
    }

    var tint: Color {
        switch self {
        case .train: return NornirTheme.trainAccent
        case .meals: return NornirTheme.mealsAccent
        case .spend: return NornirTheme.spendAccent
        }
    }

    var filledTint: Color {
        switch self {
        case .train: return NornirTheme.trainFilledAccent
        case .meals: return NornirTheme.mealsFilledAccent
        case .spend: return NornirTheme.spendFilledAccent
        }
    }

    static func normalizeOrder(_ tabs: [NornirTab]) -> [NornirTab] {
        var result: [NornirTab] = []
        var seen: Set<NornirTab> = []
        for tab in tabs where seen.insert(tab).inserted {
            result.append(tab)
        }
        for tab in defaultOrder where seen.insert(tab).inserted {
            result.append(tab)
        }
        return result
    }

    static func parseOrder(_ raw: String?) -> [NornirTab] {
        guard let raw, !raw.isEmpty else { return defaultOrder }
        let parsed = raw
            .split(separator: ",")
            .compactMap { NornirTab(rawValue: $0.trimmingCharacters(in: .whitespacesAndNewlines)) }
        return normalizeOrder(parsed)
    }

    static func serializeOrder(_ tabs: [NornirTab]) -> String {
        normalizeOrder(tabs).map(\.rawValue).joined(separator: ",")
    }
}

enum LaunchTabPreference: String, CaseIterable, Identifiable, Hashable, Codable, Sendable {
    case first
    case last
    case train
    case meals
    case spend

    var id: String { rawValue }

    var title: String {
        switch self {
        case .first: return L10n.t("跟随底部首位")
        case .last: return L10n.t("记住上次选择")
        case .train: return L10n.t("训练")
        case .meals: return L10n.t("饮食")
        case .spend: return L10n.t("账单")
        }
    }

    var summaryLabel: String {
        switch self {
        case .first: return L10n.t("跟随底部首位")
        case .last: return L10n.t("记住上次选择")
        case .train: return L10n.t("训练")
        case .meals: return L10n.t("饮食")
        case .spend: return L10n.t("账单")
        }
    }

    func resolveInitialTab(tabOrder: [NornirTab], lastSelectedTab: NornirTab?) -> NornirTab {
        let normalized = NornirTab.normalizeOrder(tabOrder)
        switch self {
        case .first:
            return normalized.first ?? .train
        case .last:
            return lastSelectedTab ?? normalized.first ?? .train
        case .train:
            return .train
        case .meals:
            return .meals
        case .spend:
            return .spend
        }
    }
}

enum SettingsDestination: Hashable, Identifiable, Sendable {
    case aiConfig
    case aiPermissions
    case language
    case navigation
    case trainPreferences
    case mealsGoal
    case spendBudget
    case diagnostics
    case dataPrivacy

    var id: Self { self }
}

enum AIProviderPreset: String, CaseIterable, Identifiable, Codable, Sendable {
    case openai
    case deepseek
    case doubao
    case custom

    var id: String { rawValue }

    var title: String {
        switch self {
        case .openai: return "OpenAI"
        case .deepseek: return "DeepSeek"
        case .doubao: return "豆包 · 火山方舟"
        case .custom: return "自定义 OpenAI 兼容"
        }
    }

    var defaultBaseURL: String {
        switch self {
        case .openai: return "https://api.openai.com/v1"
        case .deepseek: return "https://api.deepseek.com/v1"
        case .doubao: return "https://ark.cn-beijing.volces.com/api/v3"
        case .custom: return "https://api.openai.com/v1"
        }
    }

    var defaultModelName: String {
        switch self {
        case .openai: return "gpt-4.1-mini"
        case .deepseek: return "deepseek-chat"
        case .doubao: return "doubao-1-5-vision-pro-32k-250115"
        case .custom: return "gpt-4.1-mini"
        }
    }

    var modelFieldPlaceholder: String {
        switch self {
        case .openai: return "对话模型（如 gpt-4.1-mini）"
        case .deepseek: return "对话模型（如 deepseek-chat）"
        case .doubao: return "对话模型或接入点 ID（如 ep-xxxx）"
        case .custom: return "对话模型名称（如 gpt-4.1-mini）"
        }
    }

    var setupHint: String {
        switch self {
        case .openai:
            return "填入你的 OpenAI API Key 即可使用 AI 助手（全量读写训练、周计划、身体、饮食、账单）与拍照识别，模型名可随时自由编辑。"
        case .deepseek:
            return "DeepSeek 官方对话模型（deepseek-chat）暂仅支持文本与工具调用；若需拍照识图，建议切换支持视觉的服务商，或通过兼容网关在下方单独填写「识图专用模型」。"
        case .doubao:
            return "使用火山方舟（Volcengine Ark）的 API Key；模型栏请填写支持视觉的推理接入点 ID（如 ep-xxxx），也可为拍照识图单独指定视觉接入点。"
        case .custom:
            return "支持任何兼容 OpenAI Chat Completions 与 Function Calling 格式的服务商或自建代理；如对话模型不支持图片，可在下方单独填「识图专用模型」。"
        }
    }
}

enum AIConsentPurpose: String, CaseIterable, Identifiable, Codable, Sendable {
    case assistantChat
    case mealPhoto
    case bodyFatPhoto
    case expenseText

    var id: String { rawValue }

    var title: String {
        switch self {
        case .assistantChat: return "AI 助手对话与数据读写"
        case .mealPhoto: return "餐食照片热量识别"
        case .bodyFatPhoto: return "体态照片体脂估算"
        case .expenseText: return "账单复杂文本远程解析"
        }
    }
}

struct AIAssistantDataScope: Equatable, Sendable {
    var allowTrain: Bool
    var allowBody: Bool
    var allowMeals: Bool
    var allowSpend: Bool

    var allowedSummary: String {
        var parts: [String] = []
        if allowTrain { parts.append("训练与周计划") }
        if allowBody { parts.append("身体数据") }
        if allowMeals { parts.append("饮食") }
        if allowSpend { parts.append("账单") }
        return parts.isEmpty ? "无" : parts.joined(separator: "、")
    }
}

struct AIConfigurationSnapshot: Sendable {
    let provider: AIProviderPreset
    let baseURL: String
    let modelName: String
    let apiKey: String
    let visionModelName: String

    init(
        provider: AIProviderPreset,
        baseURL: String,
        modelName: String,
        apiKey: String,
        visionModelName: String = ""
    ) {
        self.provider = provider
        self.baseURL = baseURL
        self.modelName = modelName
        self.apiKey = apiKey
        self.visionModelName = visionModelName
    }

    var effectiveVisionModelName: String {
        let v = visionModelName.trimmingCharacters(in: .whitespacesAndNewlines)
        return v.isEmpty ? modelName : v
    }

    func forVision() -> AIConfigurationSnapshot {
        AIConfigurationSnapshot(
            provider: provider,
            baseURL: baseURL,
            modelName: effectiveVisionModelName,
            apiKey: apiKey,
            visionModelName: visionModelName
        )
    }

    var isConfigured: Bool {
        !apiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        !baseURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        !modelName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var displayHost: String {
        AIConfigStore.normalizedHost(from: baseURL)
    }
}

@Observable
@MainActor
final class AIConfigStore {
    static let shared = AIConfigStore()

    private enum Keys {
        static let provider = "nornir.ai.provider"
        static let baseURL = "nornir.ai.baseURL"
        static let modelName = "nornir.ai.modelName"
        static let visionModelName = "nornir.ai.visionModelName"
        static let legacyAPIKeyAccount = "nornir.ai.apiKey"
        static let legacyPrivacyAccepted = "nornir.ai.privacyAccepted"
        static let allowTrain = "nornir.ai.scope.train"
        static let allowBody = "nornir.ai.scope.body"
        static let allowMeals = "nornir.ai.scope.meals"
        static let allowSpend = "nornir.ai.scope.spend"
        static let dailyCalories = "nornir.goal.dailyCalories"
        static let dailyProtein = "nornir.goal.dailyProtein"
        static let includeWorkoutCalories = "nornir.goal.includeWorkoutCalories"
        static let monthlyBudget = "nornir.goal.monthlyBudget"
        static let syncCalendar = "nornir.sync.appleCalendar"
        static let syncHealthKit = "nornir.sync.healthKit"
        static let defaultWeightUnit = "nornir.train.defaultUnit"
        static let defaultRestSeconds = "nornir.train.defaultRestSeconds"
        static let bodySex = "nornir.body.sex"
        static let bodyHeightCm = "nornir.body.heightCm"
        static let targetWeightKg = "nornir.body.targetWeightKg"
        static let bodyWeightUnit = "nornir.body.weightUnit"
        static let navOrder = "nornir.nav.order"
        static let navLaunch = "nornir.nav.launch"
        static let navLastTab = "nornir.nav.lastTab"
        static let appLanguage = "nornir.app.language"
        static let appCurrency = "nornir.spend.currency"
    }

    private var isLoadingScopedKey = false
    private var lastLoadedKeyAccount: String = ""

    var provider: AIProviderPreset {
        didSet {
            UserDefaults.standard.set(provider.rawValue, forKey: Keys.provider)
            if !isLoadingScopedKey {
                reloadScopedAPIKey()
            }
        }
    }

    var baseURL: String {
        didSet {
            UserDefaults.standard.set(baseURL, forKey: Keys.baseURL)
            if !isLoadingScopedKey {
                let targetAccount = Self.keychainAccount(for: provider, baseURL: baseURL)
                if targetAccount != lastLoadedKeyAccount {
                    reloadScopedAPIKey()
                }
            }
        }
    }

    var modelName: String {
        didSet { UserDefaults.standard.set(modelName, forKey: Keys.modelName) }
    }

    var visionModelName: String {
        didSet { UserDefaults.standard.set(visionModelName, forKey: Keys.visionModelName) }
    }

    var apiKey: String {
        didSet {
            guard !isLoadingScopedKey else { return }
            let account = Self.keychainAccount(for: provider, baseURL: baseURL)
            lastLoadedKeyAccount = account
            KeychainStore.save(
                apiKey.trimmingCharacters(in: .whitespacesAndNewlines),
                account: account,
                synchronizable: false
            )
        }
    }

    /// Bumped whenever consent state changes so SwiftUI views observing AIConfigStore refresh.
    private(set) var consentVersion: Int = 0

    var allowAssistantTrain: Bool {
        didSet { UserDefaults.standard.set(allowAssistantTrain, forKey: Keys.allowTrain) }
    }

    var allowAssistantBody: Bool {
        didSet { UserDefaults.standard.set(allowAssistantBody, forKey: Keys.allowBody) }
    }

    var allowAssistantMeals: Bool {
        didSet { UserDefaults.standard.set(allowAssistantMeals, forKey: Keys.allowMeals) }
    }

    var allowAssistantSpend: Bool {
        didSet { UserDefaults.standard.set(allowAssistantSpend, forKey: Keys.allowSpend) }
    }

    var assistantScope: AIAssistantDataScope {
        AIAssistantDataScope(
            allowTrain: allowAssistantTrain,
            allowBody: allowAssistantBody,
            allowMeals: allowAssistantMeals,
            allowSpend: allowAssistantSpend
        )
    }

    /// Compatibility accessor backed by mealPhoto consent for the active provider & endpoint.
    var hasAcceptedAIPrivacyConsent: Bool {
        get { hasAcceptedConsent(for: .mealPhoto) }
        set { setConsent(newValue, for: .mealPhoto) }
    }

    var dailyCalorieGoal: Int {
        didSet { UserDefaults.standard.set(dailyCalorieGoal, forKey: Keys.dailyCalories) }
    }

    var dailyProteinGoal: Int {
        didSet { UserDefaults.standard.set(dailyProteinGoal, forKey: Keys.dailyProtein) }
    }

    var includeWorkoutCaloriesInBudget: Bool {
        didSet { UserDefaults.standard.set(includeWorkoutCaloriesInBudget, forKey: Keys.includeWorkoutCalories) }
    }

    var monthlyBudget: Double {
        didSet { UserDefaults.standard.set(monthlyBudget, forKey: Keys.monthlyBudget) }
    }

    var syncAppleCalendar: Bool {
        didSet { UserDefaults.standard.set(syncAppleCalendar, forKey: Keys.syncCalendar) }
    }

    var syncHealthKit: Bool {
        didSet { UserDefaults.standard.set(syncHealthKit, forKey: Keys.syncHealthKit) }
    }

    var defaultWeightUnit: String {
        didSet { UserDefaults.standard.set(defaultWeightUnit, forKey: Keys.defaultWeightUnit) }
    }

    var defaultRestSeconds: Int {
        didSet { UserDefaults.standard.set(defaultRestSeconds, forKey: Keys.defaultRestSeconds) }
    }

    var bodySex: BodySex {
        didSet { UserDefaults.standard.set(bodySex.rawValue, forKey: Keys.bodySex) }
    }

    var bodyHeightCm: Double {
        didSet { UserDefaults.standard.set(bodyHeightCm, forKey: Keys.bodyHeightCm) }
    }

    var targetWeightKg: Double {
        didSet { UserDefaults.standard.set(targetWeightKg, forKey: Keys.targetWeightKg) }
    }

    var bodyWeightUnit: String {
        didSet { UserDefaults.standard.set(bodyWeightUnit, forKey: Keys.bodyWeightUnit) }
    }

    var tabOrder: [NornirTab] {
        didSet {
            let normalized = NornirTab.normalizeOrder(tabOrder)
            if normalized != tabOrder {
                tabOrder = normalized
                return
            }
            UserDefaults.standard.set(NornirTab.serializeOrder(normalized), forKey: Keys.navOrder)
        }
    }

    var launchTabPreference: LaunchTabPreference {
        didSet { UserDefaults.standard.set(launchTabPreference.rawValue, forKey: Keys.navLaunch) }
    }

    var lastSelectedTab: NornirTab? {
        didSet {
            if let lastSelectedTab {
                UserDefaults.standard.set(lastSelectedTab.rawValue, forKey: Keys.navLastTab)
            } else {
                UserDefaults.standard.removeObject(forKey: Keys.navLastTab)
            }
        }
    }

    var appLanguage: AppLanguage {
        didSet {
            UserDefaults.standard.set(appLanguage.rawValue, forKey: Keys.appLanguage)
            L10n.update(language: appLanguage)
        }
    }

    var appCurrency: AppCurrency {
        didSet {
            UserDefaults.standard.set(appCurrency.rawValue, forKey: Keys.appCurrency)
            L10n.update(currency: appCurrency)
        }
    }

    var resolvedLanguage: AppLanguage {
        appLanguage.resolved()
    }

    var resolvedLocale: Locale {
        appLanguage.locale
    }

    var currencySymbol: String {
        appCurrency.resolvedSymbol(language: resolvedLanguage)
    }

    var effectiveLaunchTab: NornirTab {
        launchTabPreference.resolveInitialTab(tabOrder: tabOrder, lastSelectedTab: lastSelectedTab)
    }

    var isDefaultTabOrder: Bool {
        tabOrder == NornirTab.defaultOrder
    }

    func recordManualTabSelection(_ tab: NornirTab) {
        if lastSelectedTab != tab {
            lastSelectedTab = tab
        }
    }

    func moveTabs(from source: IndexSet, to destination: Int) {
        var updated = tabOrder
        updated.move(fromOffsets: source, toOffset: destination)
        tabOrder = NornirTab.normalizeOrder(updated)
    }

    func moveTab(_ tab: NornirTab, direction: Int) {
        var updated = tabOrder
        guard let idx = updated.firstIndex(of: tab) else { return }
        let target = idx + direction
        guard target >= 0, target < updated.count else { return }
        updated.swapAt(idx, target)
        tabOrder = updated
    }

    func resetTabOrder() {
        tabOrder = NornirTab.defaultOrder
    }

    private init() {
        let savedProviderRaw = UserDefaults.standard.string(forKey: Keys.provider)
        let preset = savedProviderRaw.flatMap(AIProviderPreset.init(rawValue:)) ?? .openai
        let savedBaseURL = UserDefaults.standard.string(forKey: Keys.baseURL) ?? preset.defaultBaseURL
        let savedModelName = UserDefaults.standard.string(forKey: Keys.modelName) ?? preset.defaultModelName
        let savedVisionModelName = UserDefaults.standard.string(forKey: Keys.visionModelName) ?? ""

        self.provider = preset
        self.baseURL = savedBaseURL
        self.modelName = savedModelName
        self.visionModelName = savedVisionModelName

        // Load isolated key for (provider, host); one-time migrate legacy single key for existing installs.
        let scopedAccount = Self.keychainAccount(for: preset, baseURL: savedBaseURL)
        self.lastLoadedKeyAccount = scopedAccount
        if let scoped = KeychainStore.load(account: scopedAccount), !scoped.isEmpty {
            self.apiKey = scoped
        } else if savedProviderRaw != nil,
                  let legacy = KeychainStore.load(account: Keys.legacyAPIKeyAccount),
                  !legacy.isEmpty {
            self.apiKey = legacy
            KeychainStore.save(legacy, account: scopedAccount, synchronizable: false)
            KeychainStore.delete(account: Keys.legacyAPIKeyAccount)
        } else {
            self.apiKey = ""
        }

        // One-time migrate legacy global photo consent for existing provider only (never carries across providers).
        if savedProviderRaw != nil && UserDefaults.standard.bool(forKey: Keys.legacyPrivacyAccepted) {
            UserDefaults.standard.set(true, forKey: Self.consentStorageKey(purpose: .mealPhoto, provider: preset, baseURL: savedBaseURL))
            UserDefaults.standard.set(true, forKey: Self.consentStorageKey(purpose: .bodyFatPhoto, provider: preset, baseURL: savedBaseURL))
            UserDefaults.standard.removeObject(forKey: Keys.legacyPrivacyAccepted)
        }

        let defaults = UserDefaults.standard
        self.allowAssistantTrain = defaults.object(forKey: Keys.allowTrain) as? Bool ?? true
        self.allowAssistantBody = defaults.object(forKey: Keys.allowBody) as? Bool ?? true
        self.allowAssistantMeals = defaults.object(forKey: Keys.allowMeals) as? Bool ?? true
        self.allowAssistantSpend = defaults.object(forKey: Keys.allowSpend) as? Bool ?? true

        let savedCalories = defaults.integer(forKey: Keys.dailyCalories)
        self.dailyCalorieGoal = savedCalories > 0 ? savedCalories : 2100

        let savedProtein = defaults.integer(forKey: Keys.dailyProtein)
        self.dailyProteinGoal = savedProtein > 0 ? savedProtein : 130
        self.includeWorkoutCaloriesInBudget = defaults.object(forKey: Keys.includeWorkoutCalories) as? Bool ?? false

        let savedBudget = defaults.double(forKey: Keys.monthlyBudget)
        self.monthlyBudget = savedBudget > 0 ? savedBudget : 5000

        self.syncAppleCalendar = defaults.bool(forKey: Keys.syncCalendar)
        self.syncHealthKit = defaults.bool(forKey: Keys.syncHealthKit)
        self.defaultWeightUnit = defaults.string(forKey: Keys.defaultWeightUnit) ?? "kg"

        let savedRest = defaults.integer(forKey: Keys.defaultRestSeconds)
        self.defaultRestSeconds = savedRest > 0 ? savedRest : 90

        let rawSex = defaults.string(forKey: Keys.bodySex) ?? BodySex.male.rawValue
        self.bodySex = BodySex(rawValue: rawSex) ?? .male

        let savedHeight = defaults.double(forKey: Keys.bodyHeightCm)
        self.bodyHeightCm = savedHeight > 0 ? savedHeight : 175

        self.targetWeightKg = max(0, defaults.double(forKey: Keys.targetWeightKg))
        self.bodyWeightUnit = defaults.string(forKey: Keys.bodyWeightUnit) ?? "kg"

        self.tabOrder = NornirTab.parseOrder(defaults.string(forKey: Keys.navOrder))
        let rawLaunch = defaults.string(forKey: Keys.navLaunch)
        self.launchTabPreference = rawLaunch.flatMap(LaunchTabPreference.init(rawValue:)) ?? .first
        self.lastSelectedTab = defaults.string(forKey: Keys.navLastTab).flatMap(NornirTab.init(rawValue:))

        let savedLang = defaults.string(forKey: Keys.appLanguage).flatMap(AppLanguage.init(rawValue:)) ?? .system
        self.appLanguage = savedLang
        let savedCurr = defaults.string(forKey: Keys.appCurrency).flatMap(AppCurrency.init(rawValue:)) ?? .auto
        self.appCurrency = savedCurr
        L10n.update(language: savedLang, currency: savedCurr)
    }

    func applyPreset(_ preset: AIProviderPreset) {
        isLoadingScopedKey = true
        provider = preset
        baseURL = preset.defaultBaseURL
        modelName = preset.defaultModelName
        visionModelName = ""
        let account = Self.keychainAccount(for: preset, baseURL: preset.defaultBaseURL)
        lastLoadedKeyAccount = account
        apiKey = KeychainStore.load(account: account) ?? ""
        isLoadingScopedKey = false
        consentVersion += 1
    }

    private func reloadScopedAPIKey() {
        isLoadingScopedKey = true
        let account = Self.keychainAccount(for: provider, baseURL: baseURL)
        lastLoadedKeyAccount = account
        apiKey = KeychainStore.load(account: account) ?? ""
        isLoadingScopedKey = false
        consentVersion += 1
    }

    func hasAcceptedConsent(for purpose: AIConsentPurpose) -> Bool {
        _ = consentVersion
        return UserDefaults.standard.bool(
            forKey: Self.consentStorageKey(purpose: purpose, provider: provider, baseURL: baseURL)
        )
    }

    func setConsent(_ accepted: Bool, for purpose: AIConsentPurpose) {
        UserDefaults.standard.set(
            accepted,
            forKey: Self.consentStorageKey(purpose: purpose, provider: provider, baseURL: baseURL)
        )
        consentVersion += 1
    }

    func revokeAllConsentsForActiveProvider() {
        for purpose in AIConsentPurpose.allCases {
            UserDefaults.standard.removeObject(
                forKey: Self.consentStorageKey(purpose: purpose, provider: provider, baseURL: baseURL)
            )
        }
        consentVersion += 1
    }

    var snapshot: AIConfigurationSnapshot {
        AIConfigurationSnapshot(
            provider: provider,
            baseURL: baseURL.trimmingCharacters(in: .whitespacesAndNewlines),
            modelName: modelName.trimmingCharacters(in: .whitespacesAndNewlines),
            apiKey: apiKey.trimmingCharacters(in: .whitespacesAndNewlines),
            visionModelName: visionModelName.trimmingCharacters(in: .whitespacesAndNewlines)
        )
    }

    nonisolated static func normalizedHost(from baseURL: String) -> String {
        let trimmed = baseURL.trimmingCharacters(in: .whitespacesAndNewlines)
        if let url = URL(string: trimmed), let host = url.host, !host.isEmpty {
            return host.lowercased()
        }
        return trimmed.isEmpty ? "default" : trimmed.lowercased()
    }

    nonisolated static func keychainAccount(for provider: AIProviderPreset, baseURL: String) -> String {
        "nornir.ai.apiKey.\(provider.rawValue).\(normalizedHost(from: baseURL))"
    }

    nonisolated static func consentStorageKey(
        purpose: AIConsentPurpose,
        provider: AIProviderPreset,
        baseURL: String
    ) -> String {
        "nornir.ai.consent.\(purpose.rawValue).\(provider.rawValue).\(normalizedHost(from: baseURL))"
    }

    nonisolated static func hasStoredConsent(
        for purpose: AIConsentPurpose,
        snapshot: AIConfigurationSnapshot
    ) -> Bool {
        UserDefaults.standard.bool(
            forKey: consentStorageKey(purpose: purpose, provider: snapshot.provider, baseURL: snapshot.baseURL)
        )
    }

    nonisolated static func loadSnapshotFromStorage() -> AIConfigurationSnapshot {
        let rawProvider = UserDefaults.standard.string(forKey: Keys.provider) ?? AIProviderPreset.openai.rawValue
        let preset = AIProviderPreset(rawValue: rawProvider) ?? .openai
        let baseURL = UserDefaults.standard.string(forKey: Keys.baseURL) ?? preset.defaultBaseURL
        let modelName = UserDefaults.standard.string(forKey: Keys.modelName) ?? preset.defaultModelName
        let visionModelName = UserDefaults.standard.string(forKey: Keys.visionModelName) ?? ""
        let account = keychainAccount(for: preset, baseURL: baseURL)
        let apiKey = KeychainStore.load(account: account) ?? ""
        return AIConfigurationSnapshot(
            provider: preset,
            baseURL: baseURL.trimmingCharacters(in: .whitespacesAndNewlines),
            modelName: modelName.trimmingCharacters(in: .whitespacesAndNewlines),
            apiKey: apiKey.trimmingCharacters(in: .whitespacesAndNewlines),
            visionModelName: visionModelName.trimmingCharacters(in: .whitespacesAndNewlines)
        )
    }
}
