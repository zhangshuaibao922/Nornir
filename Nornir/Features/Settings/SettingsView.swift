import SwiftData
import SwiftUI
import UIKit
import UniformTypeIdentifiers
import UserNotifications

struct SettingsView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.modelContext) private var modelContext

    let initialDestination: SettingsDestination?

    @State private var config = AIConfigStore.shared
    @State private var navPath: [SettingsDestination] = []
    @State private var didApplyInitialDestination = false

    @State private var showBodyProfileSheet = false
    @State private var showAutomationGuide = false
    @State private var calendarAuthNote: String? = nil
    @State private var isSyncingCalendar = false
    @State private var healthAuthNote: String? = nil
    @State private var notificationStatus: UNAuthorizationStatus = .notDetermined
    @State private var logDiskUsedKB: Int = NornirLogStore.shared.storageStats().diskUsedKB

    init(initialDestination: SettingsDestination? = nil) {
        self.initialDestination = initialDestination
    }

    private var aiStatusSummary: String {
        config.snapshot.isConfigured ? "\(config.provider.title) · 已配置" : "未配置"
    }

    private var allowedModulesCount: Int {
        [
            config.allowAssistantTrain,
            config.allowAssistantBody,
            config.allowAssistantMeals,
            config.allowAssistantSpend
        ].filter { $0 }.count
    }

    private var bodySummaryText: String {
        let unitLabel = config.bodyWeightUnit == "jin" ? "斤" : "kg"
        if config.targetWeightKg > 0 {
            let value = config.bodyWeightUnit == "jin" ? config.targetWeightKg * 2.0 : config.targetWeightKg
            return String(format: "目标 %.1f %@", value, unitLabel)
        }
        return unitLabel
    }

    private var notificationStatusLabel: String {
        switch notificationStatus {
        case .authorized, .provisional, .ephemeral: return "已开启"
        case .denied: return "已关闭"
        case .notDetermined: return "去开启"
        @unknown default: return "去开启"
        }
    }

    private var appVersionText: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "1.0.0"
    }

    var body: some View {
        NavigationStack(path: $navPath) {
            List {
                // 1. AI & Intelligent Recognition
                Section("AI 与智能识别") {
                    NavigationLink(value: SettingsDestination.aiConfig) {
                        SettingsRowLabel(
                            title: "AI 服务配置",
                            value: aiStatusSummary,
                            symbol: "sparkles",
                            tint: .purple
                        )
                    }

                    NavigationLink(value: SettingsDestination.aiPermissions) {
                        SettingsRowLabel(
                            title: "数据访问权限",
                            value: "\(allowedModulesCount) 个模块",
                            symbol: "hand.raised.fill",
                            tint: .indigo
                        )
                    }
                }

                // 2. Appearance & Navigation (Language + Launch Tab + Custom Bottom Tab Order)
                Section("外观与导航") {
                    NavigationLink(value: SettingsDestination.language) {
                        SettingsRowLabel(
                            title: "语言",
                            value: config.appLanguage.shortSummaryLabel,
                            symbol: "globe",
                            tint: .cyan
                        )
                    }

                    NavigationLink(value: SettingsDestination.navigation) {
                        SettingsRowLabel(
                            title: "启动页面与底部导航",
                            value: config.launchTabPreference.summaryLabel,
                            symbol: "rectangle.split.3x1.fill",
                            tint: .blue
                        )
                    }
                }

                // 3. Personal Preferences
                Section("个人偏好") {
                    NavigationLink(value: SettingsDestination.trainPreferences) {
                        SettingsRowLabel(
                            title: "训练偏好",
                            value: "\(config.defaultRestSeconds) 秒 · \(config.defaultWeightUnit)",
                            symbol: "dumbbell.fill",
                            tint: NornirTheme.trainAccent
                        )
                    }

                    Button {
                        showBodyProfileSheet = true
                    } label: {
                        HStack(spacing: 12) {
                            NornirSettingsIconBadge(systemName: "figure.stand", color: .teal)
                            Text("身体档案与目标")
                                .foregroundStyle(.primary)
                            Spacer(minLength: 8)
                            Text(bodySummaryText)
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                                .multilineTextAlignment(.trailing)
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.tertiary)
                        }
                        .frame(minHeight: 34)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    NavigationLink(value: SettingsDestination.mealsGoal) {
                        SettingsRowLabel(
                            title: "饮食目标",
                            value: "\(config.dailyCalorieGoal.formatted()) kcal",
                            symbol: "fork.knife",
                            tint: NornirTheme.mealsAccent
                        )
                    }

                    NavigationLink(value: SettingsDestination.spendBudget) {
                        SettingsRowLabel(
                            title: "账单与预算",
                            value: "\(config.currencySymbol)\(Int(config.monthlyBudget).formatted())",
                            symbol: "creditcard.fill",
                            tint: NornirTheme.spendAccent
                        )
                    }

                    Button {
                        showAutomationGuide = true
                    } label: {
                        HStack(spacing: 12) {
                            NornirSettingsIconBadge(systemName: "bolt.fill", color: Color(red: 0.92, green: 0.62, blue: 0.14))
                            Text("自动记账")
                                .foregroundStyle(.primary)
                            Spacer(minLength: 8)
                            Text("配置向导")
                                .foregroundStyle(.secondary)
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.tertiary)
                        }
                        .frame(minHeight: 34)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }

                // 4. Ecosystem Sync
                Section("系统联动") {
                    VStack(alignment: .leading, spacing: 6) {
                        Toggle(isOn: Binding(
                            get: { config.syncAppleCalendar },
                            set: { newValue in
                                config.syncAppleCalendar = newValue
                                if newValue {
                                    syncAllWorkoutsToAppleCalendar(revertToggleOnAuthFailure: true)
                                } else {
                                    calendarAuthNote = nil
                                }
                            }
                        )) {
                            HStack(spacing: 12) {
                                NornirSettingsIconBadge(systemName: "calendar", color: .red)
                                Text("训练同步到 Apple 日历")
                            }
                        }

                        if config.syncAppleCalendar {
                            Button {
                                syncAllWorkoutsToAppleCalendar(revertToggleOnAuthFailure: false)
                            } label: {
                                HStack(spacing: 6) {
                                    if isSyncingCalendar {
                                        ProgressView()
                                            .controlSize(.mini)
                                    } else {
                                        Image(systemName: "arrow.triangle.2.circlepath")
                                            .font(.caption.weight(.semibold))
                                    }
                                    Text(isSyncingCalendar ? "正在同步已有训练记录…" : "立即同步已有训练到日历")
                                        .font(.caption.weight(.medium))
                                }
                                .foregroundStyle(NornirTheme.trainAccent)
                                .padding(.leading, 42)
                                .padding(.top, 2)
                            }
                            .buttonStyle(.plain)
                            .disabled(isSyncingCalendar)
                        }

                        if let calendarAuthNote {
                            Text(calendarAuthNote)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .padding(.leading, 42)
                        }
                    }

                    if HealthKitSyncService.shared.isAvailable {
                        VStack(alignment: .leading, spacing: 6) {
                            Toggle(isOn: Binding(
                                get: { config.syncHealthKit },
                                set: { newValue in
                                    config.syncHealthKit = newValue
                                    if newValue {
                                        Task {
                                            let result = await HealthKitSyncService.shared.requestAuthorizationWithDetail()
                                            healthAuthNote = result.statusNote
                                            if result != .authorized {
                                                config.syncHealthKit = false
                                            }
                                        }
                                    } else {
                                        healthAuthNote = nil
                                    }
                                }
                            )) {
                                HStack(spacing: 12) {
                                    NornirSettingsIconBadge(systemName: "heart.fill", color: .pink)
                                    Text("餐食与身体同步到 Apple 健康")
                                }
                            }

                            if let healthAuthNote {
                                Text(healthAuthNote)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .padding(.leading, 42)
                            }
                        }
                    }

                    Button {
                        handleNotificationButtonTap()
                    } label: {
                        HStack(spacing: 12) {
                            NornirSettingsIconBadge(systemName: "bell.badge.fill", color: .orange)
                            Text("记账结果通知")
                                .foregroundStyle(.primary)
                            Spacer(minLength: 8)
                            Text(notificationStatusLabel)
                                .foregroundStyle(notificationStatus == .authorized ? NornirTheme.trainAccent : .secondary)
                            Image(systemName: "chevron.right")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.tertiary)
                        }
                        .frame(minHeight: 34)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }

                // 5. Data, Diagnostics & Privacy
                Section("数据与隐私") {
                    NavigationLink(value: SettingsDestination.diagnostics) {
                        SettingsRowLabel(
                            title: "诊断日志与分享",
                            value: "\(logDiskUsedKB) KB",
                            symbol: "doc.text.magnifyingglass",
                            tint: Color(.systemGray)
                        )
                    }

                    NavigationLink(value: SettingsDestination.dataPrivacy) {
                        SettingsRowLabel(
                            title: "数据存储与隐私",
                            value: "仅本机",
                            symbol: "lock.shield.fill",
                            tint: Color(red: 0.36, green: 0.44, blue: 0.56)
                        )
                    }

                    HStack(spacing: 12) {
                        NornirSettingsIconBadge(systemName: "info.circle.fill", color: Color(.systemGray2))
                        Text("关于诺伦")
                        Spacer(minLength: 8)
                        Text(appVersionText)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                    }
                    .frame(minHeight: 34)
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .navigationDestination(for: SettingsDestination.self) { destination in
                switch destination {
                case .aiConfig:
                    AIConfigDetailView()
                case .aiPermissions:
                    AIDataPermissionsView()
                case .language:
                    LanguageSettingsView()
                case .navigation:
                    NavigationCustomizationView()
                case .trainPreferences:
                    TrainPreferencesView()
                case .mealsGoal:
                    MealsGoalView()
                case .spendBudget:
                    SpendBudgetView()
                case .diagnostics:
                    DiagnosticLogsView()
                case .dataPrivacy:
                    DataPrivacyDetailView()
                }
            }
            .sheet(isPresented: $showBodyProfileSheet) {
                BodyProfileGoalSheet()
            }
            .sheet(isPresented: $showAutomationGuide) {
                AutomationGuideSheet()
            }
            .task {
                await refreshNotificationStatus()
                logDiskUsedKB = NornirLogStore.shared.storageStats().diskUsedKB
            }
            .onAppear {
                logDiskUsedKB = NornirLogStore.shared.storageStats().diskUsedKB
                if !didApplyInitialDestination, let target = initialDestination {
                    didApplyInitialDestination = true
                    navPath = [target]
                }
            }
        }
    }

    private func syncAllWorkoutsToAppleCalendar(revertToggleOnAuthFailure: Bool) {
        guard !isSyncingCalendar else { return }
        isSyncingCalendar = true
        let logs = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? []
        let sessions = (try? modelContext.fetch(FetchDescriptor<WorkoutSession>())) ?? []

        Task {
            defer { isSyncingCalendar = false }
            let result = await CalendarSyncService.shared.syncAllWorkoutDays(logs: logs, sessions: sessions)
            calendarAuthNote = result.statusText
            if revertToggleOnAuthFailure && result.calendarName == nil {
                config.syncAppleCalendar = false
            }
        }
    }

    private func refreshNotificationStatus() async {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        notificationStatus = settings.authorizationStatus
    }

    private func handleNotificationButtonTap() {
        if notificationStatus == .denied, let url = URL(string: UIApplication.openSettingsURLString) {
            openURL(url)
            return
        }
        Task {
            await NotificationService.shared.requestPermissionIfNeeded()
            await refreshNotificationStatus()
        }
    }
}

private struct SettingsRowLabel: View {
    let title: String
    let value: String
    let symbol: String
    let tint: Color

    var body: some View {
        HStack(spacing: 12) {
            NornirSettingsIconBadge(systemName: symbol, color: tint)
            Text(title)
                .foregroundStyle(.primary)
            Spacer(minLength: 8)
            Text(value)
                .foregroundStyle(.secondary)
                .monospacedDigit()
                .multilineTextAlignment(.trailing)
        }
        .frame(minHeight: 34)
    }
}

// MARK: - 1. Navigation & Startup Tab Customization

private struct NavigationCustomizationView: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var config = AIConfigStore.shared
    @State private var hapticTick = 0

    private var previewLaunchTab: NornirTab {
        config.effectiveLaunchTab
    }

    var body: some View {
        List {
            // Live Bottom Bar Preview
            Section {
                VStack(spacing: 12) {
                    HStack(spacing: 4) {
                        ForEach(config.tabOrder) { tab in
                            let isLaunchTarget = tab == previewLaunchTab
                            VStack(spacing: 4) {
                                Image(systemName: tab.systemImage)
                                    .font(.system(size: 18, weight: .semibold))
                                Text(tab.title)
                                    .font(.caption2.weight(.semibold))
                            }
                            .foregroundStyle(isLaunchTarget ? tab.tint : .secondary)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 8)
                            .background {
                                if isLaunchTarget {
                                    Capsule()
                                        .fill(tab.tint.opacity(0.14))
                                }
                            }
                        }
                    }
                    .padding(6)
                    .background(Color(.tertiarySystemGroupedBackground), in: Capsule())
                    .animation(NornirMotion.snappy(reduceMotion: reduceMotion), value: config.tabOrder)
                    .animation(NornirMotion.snappy(reduceMotion: reduceMotion), value: previewLaunchTab)

                    Text("下次打开 App 时将首先展示「\(previewLaunchTab.title)」")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .center)
                }
                .padding(.vertical, 4)
            } header: {
                Text("导航预览")
            }

            // Bottom Tab Bar Reorder List (placed right beneath live preview so users see preview update while dragging!)
            Section {
                ForEach(Array(config.tabOrder.enumerated()), id: \.element.id) { index, tab in
                    HStack(spacing: 12) {
                        NornirSettingsIconBadge(systemName: tab.systemImage, color: tab.tint)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(tab.title)
                                .font(.body.weight(.medium))
                            if index == 0 {
                                Text("底部首位")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        Spacer()
                    }
                    .frame(minHeight: 36)
                    .deleteDisabled(true)
                    .accessibilityHint("拖动右侧手柄可调整底部标签顺序")
                    .accessibilityAction(named: "上移") {
                        if index > 0 {
                            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                config.moveTab(tab, direction: -1)
                            }
                            hapticTick += 1
                        }
                    }
                    .accessibilityAction(named: "下移") {
                        if index < config.tabOrder.count - 1 {
                            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                config.moveTab(tab, direction: 1)
                            }
                            hapticTick += 1
                        }
                    }
                }
                .onMove { source, destination in
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                        config.moveTabs(from: source, to: destination)
                    }
                    hapticTick += 1
                }
            } header: {
                Text("底部导航顺序")
            } footer: {
                Text("拖动右侧手柄即可实时调整底部标签顺序，调整不会切换你当前正在浏览的页面。")
            }

            // Startup Tab Strategy
            Section {
                ForEach(LaunchTabPreference.allCases) { option in
                    let isSelected = config.launchTabPreference == option
                    Button {
                        withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                            config.launchTabPreference = option
                        }
                        hapticTick += 1
                    } label: {
                        HStack(spacing: 12) {
                            Text(option.title)
                                .foregroundStyle(.primary)
                            Spacer()
                            if isSelected {
                                Image(systemName: "checkmark")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(previewLaunchTab.tint)
                            }
                        }
                        .frame(minHeight: 32)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(isSelected ? [.isSelected] : [])
                }
            } header: {
                Text("启动页面")
            } footer: {
                Text("选择「跟随底部首位」将自动使用上方排在第一位的标签；选择「记住上次选择」会回到你上次手动切换的页面。仅在冷启动 App 时生效，切换后台不会打断当前浏览。")
            }

            // Reset Order Only
            Section {
                Button("恢复默认顺序（训练 · 饮食 · 账单）") {
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                        config.resetTabOrder()
                    }
                    hapticTick += 1
                }
                .frame(maxWidth: .infinity, alignment: .center)
                .disabled(config.isDefaultTabOrder)
            }
        }
        .listStyle(.insetGrouped)
        .environment(\.editMode, .constant(.active))
        .navigationTitle("启动页面与底部导航")
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
    }
}

// MARK: - 2. AI Service Configuration Sub-page

private struct AIConfigDetailView: View {
    @State private var config = AIConfigStore.shared
    @State private var isTestingAI = false
    @State private var capabilityResult: AICapabilityTestResult? = nil
    @State private var showAdvancedEndpoint = false

    var body: some View {
        Form {
            Section {
                Picker("AI 服务商", selection: Binding(
                    get: { config.provider },
                    set: { newProvider in
                        capabilityResult = nil
                        config.applyPreset(newProvider)
                        if newProvider == .custom {
                            showAdvancedEndpoint = true
                        }
                    }
                )) {
                    ForEach(AIProviderPreset.allCases) { preset in
                        Text(preset.title).tag(preset)
                    }
                }

                SecureField("粘贴你的 API Key（存于系统钥匙串）", text: $config.apiKey)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()

                TextField(config.provider.modelFieldPlaceholder, text: $config.modelName)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()

                TextField("识图专用模型（可选，留空复用上方模型）", text: $config.visionModelName)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()

                DisclosureGroup("高级接口地址（Base URL）", isExpanded: $showAdvancedEndpoint) {
                    TextField("API Base URL", text: $config.baseURL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                }
            } header: {
                Text("自带 API Key 配置")
            } footer: {
                Text(config.provider.setupHint + " 密钥按服务商与地址独立保存在本机系统钥匙串中，不经过任何开发者中转服务器。")
            }

            Section {
                Button {
                    Task { await testAIConnection() }
                } label: {
                    HStack {
                        Label("测试对话、工具调用与识图", systemImage: "checkmark.shield")
                        Spacer()
                        if isTestingAI {
                            ProgressView()
                        }
                    }
                }
                .disabled(isTestingAI || !config.snapshot.isConfigured)

                if let res = capabilityResult {
                    VStack(alignment: .leading, spacing: 6) {
                        capabilityRow(title: "文本对话", ok: res.textOK, detail: res.textDetail)
                        capabilityRow(title: "工具调用", ok: res.toolsOK, detail: res.toolsDetail)
                        capabilityRow(title: "视觉识图", ok: res.visionOK, detail: res.visionDetail)
                    }
                    .padding(.vertical, 4)
                }
            } header: {
                Text("连通性检测")
            }
        }
        .navigationTitle("AI 服务配置")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if config.provider == .custom || config.baseURL != config.provider.defaultBaseURL {
                showAdvancedEndpoint = true
            }
        }
    }

    private func capabilityRow(title: String, ok: Bool, detail: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Image(systemName: ok ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                .font(.caption)
                .foregroundStyle(ok ? .green : .orange)
                .padding(.top, 2)
            VStack(alignment: .leading, spacing: 1) {
                Text(title)
                    .font(.caption.weight(.semibold))
                Text(detail)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private func testAIConnection() async {
        isTestingAI = true
        capabilityResult = nil
        defer { isTestingAI = false }
        capabilityResult = await AIVisionService.testCapabilities(config: config.snapshot)
    }
}

// MARK: - 3. AI Data Permissions Sub-page

private struct AIDataPermissionsView: View {
    @State private var config = AIConfigStore.shared
    @State private var showClearHistoryConfirm = false
    @State private var statusMessage: String? = nil

    var body: some View {
        Form {
            Section {
                Toggle("训练、周计划与模板", isOn: $config.allowAssistantTrain)
                Toggle("体重、体脂与围度", isOn: $config.allowAssistantBody)
                Toggle("饮食与热量记录", isOn: $config.allowAssistantMeals)
                Toggle("账单与收支统计", isOn: $config.allowAssistantSpend)
            } header: {
                Text("AI 助手可访问模块")
            } footer: {
                Text("关闭某一模块后，AI 助手将无法读取或写入该模块的数据。")
            }

            Section {
                ForEach(AIConsentPurpose.allCases) { purpose in
                    Toggle(purpose.title, isOn: Binding(
                        get: { config.hasAcceptedConsent(for: purpose) },
                        set: { config.setConsent($0, for: purpose) }
                    ))
                }
                Button("重置当前服务商的全部授权", role: .destructive) {
                    config.revokeAllConsentsForActiveProvider()
                    statusMessage = "已重置当前服务商的全部上传授权。"
                }
            } header: {
                Text("当前服务商授权（\(config.provider.title) · \(config.snapshot.displayHost)）")
            } footer: {
                Text("授权按服务商与地址独立保存，切换服务商或自定义地址后需重新确认。")
            }

            Section("对话历史") {
                Button("清除 AI 对话记录", role: .destructive) {
                    showClearHistoryConfirm = true
                }
            }

            if let statusMessage {
                Section {
                    Text(statusMessage)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
        }
        .navigationTitle("数据访问权限")
        .navigationBarTitleDisplayMode(.inline)
        .confirmationDialog(
            "清除本机 AI 对话记录？",
            isPresented: $showClearHistoryConfirm,
            titleVisibility: .visible
        ) {
            Button("清除对话记录", role: .destructive) {
                AssistantConversationStore.shared.clearConversation()
                statusMessage = "已清除本机 AI 对话记录，业务数据不受影响。"
            }
            Button("取消", role: .cancel) {}
        } message: {
            Text("仅清除 AI 聊天窗口里的历史消息，已保存的训练、饮食、身体和账单数据不会被删除。")
        }
    }
}

// MARK: - 4. Train Preferences Sub-page

private struct TrainPreferencesView: View {
    @State private var config = AIConfigStore.shared
    private let restPresets = [60, 90, 120, 150, 180]

    var body: some View {
        Form {
            Section {
                Picker("默认组间休息时间", selection: $config.defaultRestSeconds) {
                    ForEach(restPresets, id: \.self) { secs in
                        Text("\(secs) 秒").tag(secs)
                    }
                }
                .monospacedDigit()
            } header: {
                Text("训练计时")
            } footer: {
                Text("完成一组力量训练后，组间休息计时条将默认按该时长倒计时，训练中仍可随时快捷增减。")
            }

            Section {
                Picker("新建力量器械默认单位", selection: $config.defaultWeightUnit) {
                    Text("千克 (kg)").tag("kg")
                    Text("磅 (lb)").tag("lb")
                }
                .pickerStyle(.segmented)
            } header: {
                Text("器械单位")
            } footer: {
                Text("仅用于新增自定义力量器械时的默认单位，历史训练记录与热身/有氧/拉伸计时项目保持原单位不变。")
            }
        }
        .navigationTitle("训练偏好")
        .navigationBarTitleDisplayMode(.inline)
    }
}

// MARK: - 2.5 Language Settings Sub-page (zh-Hans / zh-Hant / English / 日本語)

private struct LanguageSettingsView: View {
    @State private var config = AIConfigStore.shared
    @State private var hapticCount = 0

    var body: some View {
        Form {
            Section {
                ForEach(AppLanguage.allCases) { lang in
                    Button {
                        config.appLanguage = lang
                        hapticCount += 1
                    } label: {
                        HStack {
                            Text(lang.pickerLabel)
                                .foregroundStyle(.primary)
                            Spacer()
                            if config.appLanguage == lang {
                                Image(systemName: "checkmark")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(NornirTheme.trainAccent)
                            }
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            } header: {
                Text("应用语言")
            } footer: {
                Text("切换语言后立即生效，器械名称、界面与 AI 回复语言将自动同步。")
            }
        }
        .navigationTitle("语言")
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticCount)
    }
}

// MARK: - 5. Meals Goal Sub-page

private struct MealsGoalView: View {
    @State private var config = AIConfigStore.shared

    var body: some View {
        Form {
            Section {
                Stepper(
                    "每日热量目标：\(config.dailyCalorieGoal) kcal",
                    value: $config.dailyCalorieGoal,
                    in: 1000...5000,
                    step: 100
                )
                .monospacedDigit()

                Stepper(
                    "每日蛋白质目标：\(config.dailyProteinGoal) g",
                    value: $config.dailyProteinGoal,
                    in: 40...300,
                    step: 10
                )
                .monospacedDigit()
            } header: {
                Text("每日营养目标")
            } footer: {
                Text("用于饮食首页的今日热量圆环和蛋白质进度条计算。")
            }

            Section {
                Toggle("运动消耗计入饮食预算", isOn: $config.includeWorkoutCaloriesInBudget)
            } header: {
                Text("训练与饮食联动")
            } footer: {
                Text("开启后，当日训练消耗的热量（有氧与力量估算）会自动折算进饮食可摄入额度，并在饮食页同步显示运动消耗与净摄入热量。")
            }
        }
        .navigationTitle("饮食目标")
        .navigationBarTitleDisplayMode(.inline)
    }
}

// MARK: - 6. Spend Budget & CSV Import Sub-page

private struct SpendBudgetView: View {
    @Environment(\.modelContext) private var modelContext
    @State private var config = AIConfigStore.shared
    @State private var showCSVImporter = false
    @State private var importResultMessage: String? = nil
    @State private var importSucceeded = true
    @State private var hapticCount = 0

    var body: some View {
        Form {
            Section {
                Picker("货币单位", selection: $config.appCurrency) {
                    ForEach(AppCurrency.allCases) { curr in
                        Text(curr.displayName).tag(curr)
                    }
                }

                HStack {
                    Text("\(L10n.t("月度预算")) (\(config.currencySymbol))")
                    Spacer()
                    TextField("5000", value: $config.monthlyBudget, format: .number)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .monospacedDigit()
                }
            } header: {
                Text("月度预算")
            } footer: {
                Text("用于账单首页月度总览的预算进度条提醒。")
            }

            Section {
                Button {
                    showCSVImporter = true
                } label: {
                    Label("导入微信 / 支付宝账单 CSV", systemImage: "doc.badge.plus")
                }

                if let importResultMessage {
                    HStack(spacing: 8) {
                        Image(systemName: importSucceeded ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                            .foregroundStyle(importSucceeded ? .green : .orange)
                        Text(importResultMessage)
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }
                }
            } header: {
                Text("历史账单导入")
            } footer: {
                Text("支持直接选择微信支付或支付宝导出的 CSV 账单文件，导入时自动去重并保留商户分类记忆。")
            }
        }
        .navigationTitle("账单与预算")
        .navigationBarTitleDisplayMode(.inline)
        .fileImporter(
            isPresented: $showCSVImporter,
            allowedContentTypes: [.commaSeparatedText, .plainText],
            allowsMultipleSelection: false
        ) { result in
            if case .success(let urls) = result, let url = urls.first {
                importBillCSV(from: url)
            }
        }
        .sensoryFeedback(.success, trigger: hapticCount)
    }

    private func importBillCSV(from url: URL) {
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }

        guard let data = try? Data(contentsOf: url),
              let text = String(data: data, encoding: .utf8)
                ?? String(data: data, encoding: String.Encoding(rawValue: CFStringConvertEncodingToNSStringEncoding(CFStringEncoding(CFStringEncodings.GB_18030_2000.rawValue)))) else {
            importSucceeded = false
            importResultMessage = "读取 CSV 账单文件失败，请确认文件格式为微信或支付宝导出账单。"
            return
        }

        let parsedItems = ExpenseParserService.parseBillCSV(text)
        var added = 0
        var skipped = 0
        for item in parsedItems {
            let (_, isDup) = ExpenseParserService.saveParsedExpense(item, in: modelContext)
            if isDup { skipped += 1 } else { added += 1 }
        }
        importSucceeded = true
        hapticCount += 1
        importResultMessage = "导入完成：新增 \(added) 笔，去重跳过 \(skipped) 笔。"
    }
}

// MARK: - 7. Data Storage & Privacy Sub-page

private struct DataPrivacyDetailView: View {
    @State private var config = AIConfigStore.shared

    var body: some View {
        Form {
            Section("本地存储与架构") {
                LabeledContent("个人数据存储", value: CloudKitAvailability.isEnabledInBuild ? "本机 + 个人私有 iCloud" : "本机 SwiftData")
                LabeledContent("云端器械库", value: "Apple CloudKit 公共库")
                LabeledContent("API Key 存储", value: "iOS 系统钥匙串")
                LabeledContent("当前 AI 直连地址", value: config.snapshot.displayHost)
            }

            Section("隐私说明") {
                Text("你的全部账单、餐食、身体与健身记录仅保存在本机及你的个人私有 iCloud（未登录 iCloud 时仅存本机）。未配置任何 AI Key 时，训练、周计划、身体趋势、手动/扫码记餐与离线记账均可完整使用。\n\n当你主动触发 AI 助手、拍照识餐或拍照估体脂时，仅完成该请求所需的消息或图片会由本机直连你配置的第三方 AI 服务商，不经过任何开发者中转服务器。\n\n餐食热量、营养素与体脂估算结果仅供日常个人健康记录参考，不构成医疗诊断或治疗建议。")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
            }
        }
        .navigationTitle("数据存储与隐私")
        .navigationBarTitleDisplayMode(.inline)
    }
}
