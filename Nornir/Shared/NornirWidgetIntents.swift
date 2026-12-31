import AppIntents
import Foundation

// MARK: - Interactive Home Screen Widget Intents (Zero App-Launch Instant Actions)

struct WidgetStartPlannedWorkoutIntent: AppIntent {
    static let title: LocalizedStringResource = "在桌面开始今日训练"
    static let description = IntentDescription("从桌面组件直接开始今日的训练计划。")
    static let isDiscoverable: Bool = false

    @Parameter(title: "训练场次") var sessionId: String?

    init() {}
    init(sessionId: String?) { self.sessionId = sessionId }

    func perform() async throws -> some IntentResult {
        _ = NornirWidgetStore.applyStartPlannedWorkout(sessionId: sessionId)
        return .result()
    }
}

struct WidgetCompleteNextSetIntent: AppIntent {
    static let title: LocalizedStringResource = "在桌面加一组训练"
    static let description = IntentDescription("一键记录完成当前动作的下一组，并自动启动组间休息计时。")
    static let isDiscoverable: Bool = false

    @Parameter(title: "训练场次") var sessionId: String?

    init() {}
    init(sessionId: String?) { self.sessionId = sessionId }

    func perform() async throws -> some IntentResult {
        _ = NornirWidgetStore.applyCompleteNextSet(sessionId: sessionId)
        return .result()
    }
}

struct WidgetExtendRestIntent: AppIntent {
    static let title: LocalizedStringResource = "在桌面延长休息时间"
    static let description = IntentDescription("为当前组间休息倒计时一键增加休息秒数。")
    static let isDiscoverable: Bool = false

    @Parameter(title: "增加秒数", default: 30)
    var addedSeconds: Int
    @Parameter(title: "训练场次") var sessionId: String?

    init() {
        self.addedSeconds = 30
    }

    init(addedSeconds: Int, sessionId: String?) {
        self.addedSeconds = addedSeconds
        self.sessionId = sessionId
    }

    func perform() async throws -> some IntentResult {
        _ = NornirWidgetStore.applyExtendRest(addedSeconds: addedSeconds, sessionId: sessionId)
        return .result()
    }
}

struct WidgetSkipRestIntent: AppIntent {
    static let title: LocalizedStringResource = "在桌面跳过休息"
    static let description = IntentDescription("立即结束当前组间休息倒计时，回到训练进度。")
    static let isDiscoverable: Bool = false

    @Parameter(title: "训练场次") var sessionId: String?

    init() {}
    init(sessionId: String?) { self.sessionId = sessionId }

    func perform() async throws -> some IntentResult {
        _ = NornirWidgetStore.applySkipRest(sessionId: sessionId)
        return .result()
    }
}
