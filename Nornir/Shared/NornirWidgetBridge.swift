import Foundation
#if canImport(WidgetKit)
import WidgetKit
#endif

// MARK: - Nono Mascot Poses & Duolingo-style Streak Tiers

enum NonoMascotPose: String, Codable, CaseIterable, Sendable {
    case hungry = "nono_hungry"
    case workout = "nono_workout"
    case rest = "nono_rest"
    case starter = "nono_starter"
    case fire = "nono_fire"
    case crown = "nono_crown"

    var assetName: String { rawValue }
}

enum NonoMilestoneTier: String, Codable, CaseIterable, Identifiable, Sendable {
    case starter
    case spark
    case fire
    case legend

    var id: String { rawValue }

    static func forTrainingDays(_ totalDays: Int) -> NonoMilestoneTier {
        switch max(0, totalDays) {
        case 0...2: return .starter
        case 3...6: return .spark
        case 7...13: return .fire
        default: return .legend
        }
    }

    var title: String {
        switch self {
        case .starter: return "萌新发芽"
        case .spark: return "元气火花"
        case .fire: return "自律燃脂"
        case .legend: return "诺伦达人"
        }
    }

    var unlockRequirementText: String {
        switch self {
        case .starter: return "累计 0–2 天"
        case .spark: return "累计 3–6 天"
        case .fire: return "累计 7–13 天"
        case .legend: return "累计 14 天以上"
        }
    }

    var minDays: Int {
        switch self {
        case .starter: return 0
        case .spark: return 3
        case .fire: return 7
        case .legend: return 14
        }
    }

    var nextMilestoneDays: Int? {
        switch self {
        case .starter: return 3
        case .spark: return 7
        case .fire: return 14
        case .legend: return nil
        }
    }

    var pose: NonoMascotPose {
        switch self {
        case .starter: return .starter
        case .spark: return .workout
        case .fire: return .fire
        case .legend: return .crown
        }
    }

    var badgeText: String {
        switch self {
        case .starter: return "🌱 萌新起步"
        case .spark: return "⚡ 状态渐佳"
        case .fire: return "🔥 火力全开"
        case .legend: return "👑 自律达人"
        }
    }

    func encouragement(totalDays: Int, trainedThisWeek: Int) -> String {
        if totalDays == 0 {
            return "小诺伦陪你迈出第 1 天，今天动一下吧！"
        }
        switch self {
        case .starter:
            return "已累计锻炼 \(totalDays) 天，再练 \(max(1, 3 - totalDays)) 天解锁举铁造型！"
        case .spark:
            return "本周已练 \(trainedThisWeek) 天，继续保持马上点燃火焰光环！"
        case .fire:
            return "太稳了！已累计 \(totalDays) 天，小诺伦为你燃起自律神火！"
        case .legend:
            return "累计 \(totalDays) 天自律达人，戴上北欧金冠继续破纪录！"
        }
    }
}

// MARK: - Adaptive Mealtime Habit Learner

enum MealtimeSlot: String, Codable, CaseIterable, Identifiable, Sendable {
    case breakfast = "早餐"
    case lunch = "午餐"
    case dinner = "晚餐"

    var id: String { rawValue }

    var defaultMinuteOfDay: Int {
        switch self {
        case .breakfast: return 8 * 60        // 08:00
        case .lunch: return 12 * 60 + 15      // 12:15
        case .dinner: return 18 * 60 + 30     // 18:30
        }
    }

    /// Physiological clock window used to filter outliers when learning from MealRecord timestamps.
    var learningMinuteRange: ClosedRange<Int> {
        switch self {
        case .breakfast: return (5 * 60)...(10 * 60 + 30)
        case .lunch: return (10 * 60 + 31)...(15 * 60 + 30)
        case .dinner: return (16 * 60 + 30)...(22 * 60)
        }
    }

    var nudgeLeadMinutes: Int { 25 }
    var nudgeTailMinutes: Int { 55 }

    var cuteHeadline: String {
        switch self {
        case .breakfast: return "到早餐时间啦"
        case .lunch: return "该吃午饭啦"
        case .dinner: return "晚餐时间到啦"
        }
    }

    var cutePrompt: String {
        switch self {
        case .breakfast: return "拍张早餐照，小诺伦帮你算热量"
        case .lunch: return "饿饿啦～记得补充优质蛋白"
        case .dinner: return "吃顿轻盈晚餐，顺手记一笔"
        }
    }

    static func formatMinute(_ minuteOfDay: Int) -> String {
        let clamped = max(0, min(23 * 60 + 59, minuteOfDay))
        return String(format: "%02d:%02d", clamped / 60, clamped % 60)
    }
}

struct ActiveMealNudge: Equatable, Sendable {
    let slot: MealtimeSlot
    let typicalMinute: Int
    let isLearned: Bool
    let windowStart: Date
    let windowEnd: Date

    var formattedTypicalTime: String {
        MealtimeSlot.formatMinute(typicalMinute)
    }
}

struct MealTimeSample: Sendable {
    let mealTypeRaw: String
    let occurredAt: Date
}

struct LearnedMealSchedule: Codable, Equatable, Sendable {
    var breakfastMinute: Int = MealtimeSlot.breakfast.defaultMinuteOfDay
    var breakfastSamples: Int = 0
    var lunchMinute: Int = MealtimeSlot.lunch.defaultMinuteOfDay
    var lunchSamples: Int = 0
    var dinnerMinute: Int = MealtimeSlot.dinner.defaultMinuteOfDay
    var dinnerSamples: Int = 0

    static let defaultSchedule = LearnedMealSchedule()

    func minute(for slot: MealtimeSlot) -> Int {
        switch slot {
        case .breakfast: return breakfastMinute
        case .lunch: return lunchMinute
        case .dinner: return dinnerMinute
        }
    }

    func sampleCount(for slot: MealtimeSlot) -> Int {
        switch slot {
        case .breakfast: return breakfastSamples
        case .lunch: return lunchSamples
        case .dinner: return dinnerSamples
        }
    }

    func isLearned(for slot: MealtimeSlot) -> Bool {
        sampleCount(for: slot) >= 2
    }

    /// Learns typical breakfast/lunch/dinner times from recent photo/logged MealRecord timestamps
    /// using robust median filtering so one-off late snacks never skew the user's real habit.
    static func learn(from samples: [MealTimeSample], calendar: Calendar = .current) -> LearnedMealSchedule {
        let sortedRecent = samples.sorted { $0.occurredAt > $1.occurredAt }
        var buckets: [MealtimeSlot: [Int]] = [.breakfast: [], .lunch: [], .dinner: []]
        var seenDaySlots: Set<String> = []
        let dayFmt = DateFormatter()
        dayFmt.calendar = Calendar(identifier: .gregorian)
        dayFmt.locale = Locale(identifier: "en_US_POSIX")
        dayFmt.dateFormat = "yyyy-MM-dd"

        for sample in sortedRecent {
            let comps = calendar.dateComponents([.hour, .minute], from: sample.occurredAt)
            let minuteOfDay = (comps.hour ?? 0) * 60 + (comps.minute ?? 0)

            let matchedSlot: MealtimeSlot? = {
                if let explicit = MealtimeSlot(rawValue: sample.mealTypeRaw),
                   explicit.learningMinuteRange.contains(minuteOfDay) {
                    return explicit
                }
                if sample.mealTypeRaw != "加餐" {
                    return MealtimeSlot.allCases.first { $0.learningMinuteRange.contains(minuteOfDay) }
                }
                return nil
            }()

            if let slot = matchedSlot {
                let dedupKey = "\(dayFmt.string(from: sample.occurredAt))|\(slot.rawValue)"
                guard !seenDaySlots.contains(dedupKey) else { continue }
                if (buckets[slot]?.count ?? 0) < 28 {
                    seenDaySlots.insert(dedupKey)
                    buckets[slot, default: []].append(minuteOfDay)
                }
            }
        }

        func medianMinute(for slot: MealtimeSlot) -> (minute: Int, count: Int) {
            let values = (buckets[slot] ?? []).sorted()
            guard values.count >= 2 else {
                return (slot.defaultMinuteOfDay, values.count)
            }
            let mid = values.count / 2
            let median = values.count % 2 == 1 ? values[mid] : (values[mid - 1] + values[mid]) / 2
            let clamped = max(slot.learningMinuteRange.lowerBound, min(slot.learningMinuteRange.upperBound, median))
            return (clamped, values.count)
        }

        let b = medianMinute(for: .breakfast)
        let l = medianMinute(for: .lunch)
        let d = medianMinute(for: .dinner)
        return LearnedMealSchedule(
            breakfastMinute: b.minute,
            breakfastSamples: b.count,
            lunchMinute: l.minute,
            lunchSamples: l.count,
            dinnerMinute: d.minute,
            dinnerSamples: d.count
        )
    }

    func activeMealNudge(
        at date: Date,
        loggedMealTypesToday: Set<String>,
        calendar: Calendar = .current
    ) -> ActiveMealNudge? {
        let startOfDay = calendar.startOfDay(for: date)
        let comps = calendar.dateComponents([.hour, .minute], from: date)
        let currentMinute = (comps.hour ?? 0) * 60 + (comps.minute ?? 0)

        var bestMatch: (nudge: ActiveMealNudge, distance: Int)? = nil
        for slot in MealtimeSlot.allCases {
            if loggedMealTypesToday.contains(slot.rawValue) { continue }
            let center = minute(for: slot)
            let startMin = max(0, center - slot.nudgeLeadMinutes)
            let endMin = min(23 * 60 + 59, center + slot.nudgeTailMinutes)
            if currentMinute >= startMin && currentMinute <= endMin {
                let wStart = calendar.date(byAdding: .minute, value: startMin, to: startOfDay) ?? date
                let wEnd = calendar.date(byAdding: .minute, value: endMin + 1, to: startOfDay) ?? date
                let dist = abs(currentMinute - center)
                let candidate = ActiveMealNudge(
                    slot: slot,
                    typicalMinute: center,
                    isLearned: isLearned(for: slot),
                    windowStart: wStart,
                    windowEnd: wEnd
                )
                if bestMatch == nil || dist < bestMatch!.distance {
                    bestMatch = (candidate, dist)
                }
            }
        }
        return bestMatch?.nudge
    }

    func upcomingTransitionDates(after now: Date, calendar: Calendar = .current) -> [Date] {
        let startOfDay = calendar.startOfDay(for: now)
        var dates: [Date] = []
        for slot in MealtimeSlot.allCases {
            let center = minute(for: slot)
            let startMin = max(0, center - slot.nudgeLeadMinutes)
            let endMin = min(23 * 60 + 59, center + slot.nudgeTailMinutes + 1)
            if let d1 = calendar.date(byAdding: .minute, value: startMin, to: startOfDay), d1 > now {
                dates.append(d1)
            }
            if let d2 = calendar.date(byAdding: .minute, value: endMin, to: startOfDay), d2 > now {
                dates.append(d2)
            }
        }
        if let tomorrow = calendar.date(byAdding: DateComponents(day: 1, minute: 1), to: startOfDay), tomorrow > now {
            dates.append(tomorrow)
        }
        return dates.sorted()
    }
}

// MARK: - Shared Widget Snapshot & Pending Interactive Action Queue

enum WidgetWorkoutMode: String, Codable, Sendable {
    case inProgress
    case planned
    case chooseSession
    case completed
    case restDay
    case unplanned
}

struct WidgetExerciseProgress: Codable, Equatable, Identifiable, Sendable {
    struct Target: Codable, Equatable, Sendable {
        var weight: Double
        var reps: Int
    }

    var id: String
    var equipmentKey: String
    var equipmentName: String
    var categoryKey: String
    var phaseRaw: String
    var unit: String
    var targetWeight: Double
    var targetReps: Int
    var isTimed: Bool
    var completedSets: Int
    var totalSets: Int
    var remainingTargets: [Target]? = nil

    var isDone: Bool { completedSets >= max(1, totalSets) }

    var formattedTarget: String {
        let cleanW: String = {
            if targetWeight.truncatingRemainder(dividingBy: 1) == 0 { return String(Int(targetWeight)) }
            return String(format: "%.1f", targetWeight)
        }()
        if isTimed || unit == "min" { return "\(cleanW) 分钟" }
        if targetWeight <= 0 { return "自重 × \(targetReps)" }
        return "\(cleanW)\(unit) × \(targetReps)"
    }
}

struct NornirWidgetSnapshot: Codable, Equatable, Sendable {
    var updatedAt: Date
    var dayKey: String

    // Learned mealtime habits & today's meal state
    var mealSchedule: LearnedMealSchedule
    var loggedMealTypesToday: [String]
    var todayCalories: Int
    var dailyCalorieGoal: Int

    // Today's workout plan & active execution state
    var workoutMode: WidgetWorkoutMode
    var sessionId: String?
    var planTitle: String
    var exercises: [WidgetExerciseProgress]
    var restEndsAt: Date?
    var defaultRestSeconds: Int
    var todayCompletedSets: Int
    var todayTotalVolumeKg: Int

    // Streak & training day history (Duolingo-style progression)
    var totalTrainingDays: Int
    var currentStreakDays: Int
    var trainedDaysThisWeek: Int
    var trainedWeekdaysMask: Int // bit 0 = Mon ... bit 6 = Sun

    var totalPlannedSets: Int {
        exercises.reduce(0) { $0 + max(1, $1.totalSets) }
    }

    var completedPlannedSets: Int {
        exercises.reduce(0) { $0 + $1.completedSets }
    }

    var currentExercise: WidgetExerciseProgress? {
        exercises.first { !$0.isDone } ?? exercises.last
    }

    var nextExerciseAfterCurrent: WidgetExerciseProgress? {
        guard let idx = exercises.firstIndex(where: { !$0.isDone }) else { return nil }
        let nextIdx = idx + 1
        return exercises.indices.contains(nextIdx) ? exercises[nextIdx] : nil
    }

    var allPlannedSetsCompleted: Bool {
        !exercises.isEmpty && exercises.allSatisfy(\.isDone)
    }

    var canQuickAddStrengthSet: Bool {
        guard let cur = exercises.first(where: { !$0.isDone }) else { return false }
        return !cur.isTimed && cur.unit != "min"
    }

    var milestoneTier: NonoMilestoneTier {
        NonoMilestoneTier.forTrainingDays(totalTrainingDays)
    }

    static func placeholder(now: Date = Date()) -> NornirWidgetSnapshot {
        let fmt = DateFormatter()
        fmt.calendar = Calendar(identifier: .gregorian)
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.dateFormat = "yyyy-MM-dd"
        return NornirWidgetSnapshot(
            updatedAt: now,
            dayKey: fmt.string(from: now),
            mealSchedule: .defaultSchedule,
            loggedMealTypesToday: [],
            todayCalories: 0,
            dailyCalorieGoal: 2100,
            workoutMode: .unplanned,
            sessionId: nil,
            planTitle: "",
            exercises: [],
            restEndsAt: nil,
            defaultRestSeconds: 90,
            todayCompletedSets: 0,
            todayTotalVolumeKg: 0,
            totalTrainingDays: 5,
            currentStreakDays: 3,
            trainedDaysThisWeek: 3,
            trainedWeekdaysMask: 0b0010101
        )
    }
}

enum PendingWidgetActionKind: Codable, Equatable, Sendable {
    case startPlannedWorkout
    case completeSet(
        itemId: String,
        equipmentKey: String,
        equipmentName: String,
        categoryKey: String,
        phaseRaw: String,
        weight: Double,
        unit: String,
        reps: Int
    )
    case extendRest(addedSeconds: Int, newRestEndsAt: Date)
    case skipRest
}

struct PendingWidgetAction: Codable, Equatable, Identifiable, Sendable {
    var id: UUID = UUID()
    var createdAt: Date = Date()
    var dayKey: String
    var sessionId: String?
    var kind: PendingWidgetActionKind
}

// MARK: - Deterministic Widget Display State Resolver

enum NornirWidgetDisplayKind: Equatable, Sendable {
    case workoutResting(restEndsAt: Date)
    case workoutActive
    case mealtimeNudge(ActiveMealNudge)
    case workoutPlanned
    case workoutCompleted
    case restDay
    case streakShowcase(NonoMilestoneTier)
}

struct NornirWidgetDisplayState: Equatable, Sendable {
    let kind: NornirWidgetDisplayKind
    let pose: NonoMascotPose
    let deepLinkURL: URL
    let snapshot: NornirWidgetSnapshot

    static func resolve(snapshot: NornirWidgetSnapshot, at now: Date, calendar: Calendar = .current) -> NornirWidgetDisplayState {
        // Check if snapshot is from a previous calendar day (e.g. midnight rollover before app opens)
        let fmt = DateFormatter()
        fmt.calendar = Calendar(identifier: .gregorian)
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.dateFormat = "yyyy-MM-dd"
        let todayKey = fmt.string(from: now)
        let isSameDay = snapshot.dayKey == todayKey

        let effectiveLoggedMeals = isSameDay ? Set(snapshot.loggedMealTypesToday) : Set<String>()
        let effectiveMode: WidgetWorkoutMode = isSameDay ? snapshot.workoutMode : .unplanned

        // Priority 1 & 2: Actively working out (never interrupt mid-workout sets or live rest timer!)
        if effectiveMode == .inProgress {
            if let restEnd = snapshot.restEndsAt, restEnd > now {
                return NornirWidgetDisplayState(
                    kind: .workoutResting(restEndsAt: restEnd),
                    pose: .rest,
                    deepLinkURL: URL(string: "nornir://train/active")!,
                    snapshot: snapshot
                )
            }
            return NornirWidgetDisplayState(
                kind: .workoutActive,
                pose: .workout,
                deepLinkURL: URL(string: "nornir://train/active")!,
                snapshot: snapshot
            )
        }

        // Priority 3: Learned mealtime nudge (auto-dismissed once that meal slot is logged today!)
        if let nudge = snapshot.mealSchedule.activeMealNudge(
            at: now,
            loggedMealTypesToday: effectiveLoggedMeals,
            calendar: calendar
        ) {
            return NornirWidgetDisplayState(
                kind: .mealtimeNudge(nudge),
                pose: .hungry,
                deepLinkURL: URL(string: "nornir://meals")!,
                snapshot: snapshot
            )
        }

        // Priority 4: Today has a scheduled workout plan ready to start
        if effectiveMode == .planned || effectiveMode == .chooseSession {
            return NornirWidgetDisplayState(
                kind: .workoutPlanned,
                pose: .workout,
                deepLinkURL: URL(string: effectiveMode == .chooseSession ? "nornir://train/active" : "nornir://train")!,
                snapshot: snapshot
            )
        }

        // Priority 5: Today's workout is completed — celebrate!
        if effectiveMode == .completed {
            let tier = snapshot.milestoneTier
            let celebPose: NonoMascotPose = (tier == .legend || snapshot.totalTrainingDays >= 14) ? .crown : .fire
            return NornirWidgetDisplayState(
                kind: .workoutCompleted,
                pose: celebPose,
                deepLinkURL: URL(string: "nornir://train")!,
                snapshot: snapshot
            )
        }

        // Priority 6: Explicit Rest Day
        if effectiveMode == .restDay {
            return NornirWidgetDisplayState(
                kind: .restDay,
                pose: .rest,
                deepLinkURL: URL(string: "nornir://train")!,
                snapshot: snapshot
            )
        }

        // Priority 7: No workout plan today — Duolingo-style training days & milestone mascot!
        let tier = snapshot.milestoneTier
        return NornirWidgetDisplayState(
            kind: .streakShowcase(tier),
            pose: tier.pose,
            deepLinkURL: URL(string: "nornir://train")!,
            snapshot: snapshot
        )
    }
}

// MARK: - App Group Shared Store + Optimistic Widget Mutations

enum NornirWidgetStore {
    static let appGroupID = "group.com.nornir.app"
    static let widgetKind = "NornirDailyCompanionWidget"

    private static let snapshotKey = "nornir.widget.snapshot.v1"
    private static let pendingActionsKey = "nornir.widget.pendingActions.v1"
    private static let lastActionStampKey = "nornir.widget.lastActionStamp.v1"
    private static let lastActionTagKey = "nornir.widget.lastActionTag.v1"

    private static func isRapidDuplicate(tag: String, now: Date, in store: UserDefaults) -> Bool {
        let lastTag = store.string(forKey: lastActionTagKey)
        let lastTime = store.double(forKey: lastActionStampKey)
        if lastTag == tag && lastTime > 0 && abs(now.timeIntervalSince1970 - lastTime) < 0.40 {
            return true
        }
        store.set(tag, forKey: lastActionTagKey)
        store.set(now.timeIntervalSince1970, forKey: lastActionStampKey)
        return false
    }

    static var defaults: UserDefaults {
        UserDefaults(suiteName: appGroupID) ?? .standard
    }

    static func loadSnapshot(from store: UserDefaults = defaults) -> NornirWidgetSnapshot {
        guard let data = store.data(forKey: snapshotKey),
              let decoded = try? JSONDecoder().decode(NornirWidgetSnapshot.self, from: data) else {
            return .placeholder()
        }
        return decoded
    }

    static func saveSnapshot(_ snapshot: NornirWidgetSnapshot, to store: UserDefaults = defaults, reloadWidgets: Bool = true) {
        if let data = try? JSONEncoder().encode(snapshot) {
            store.set(data, forKey: snapshotKey)
        }
        if reloadWidgets {
            #if canImport(WidgetKit)
            WidgetCenter.shared.reloadAllTimelines()
            #endif
        }
    }

    static func loadPendingActions(from store: UserDefaults = defaults) -> [PendingWidgetAction] {
        guard let data = store.data(forKey: pendingActionsKey),
              let decoded = try? JSONDecoder().decode([PendingWidgetAction].self, from: data) else {
            return []
        }
        return decoded
    }

    static func savePendingActions(_ actions: [PendingWidgetAction], to store: UserDefaults = defaults) {
        if let data = try? JSONEncoder().encode(actions) {
            store.set(data, forKey: pendingActionsKey)
        }
    }

    static func clearPendingActions(in store: UserDefaults = defaults) {
        store.removeObject(forKey: pendingActionsKey)
    }

    private static func appendAction(_ action: PendingWidgetAction, in store: UserDefaults) {
        var queue = loadPendingActions(from: store)
        queue.append(action)
        // Safety cap to avoid unbounded queue if widget tapped offline for weeks
        if queue.count > 120 {
            queue.removeFirst(queue.count - 120)
        }
        savePendingActions(queue, to: store)
    }

    // MARK: - Interactive Widget Optimistic Mutations (Instant < 100ms feedback!)

    @discardableResult
    static func applyStartPlannedWorkout(sessionId: String?, now: Date = Date(), in store: UserDefaults = defaults, reloadWidgets: Bool = true) -> NornirWidgetSnapshot {
        var snap = loadSnapshot(from: store)
        guard snap.sessionId == sessionId, snap.workoutMode == .planned,
              !isRapidDuplicate(tag: "start", now: now, in: store) else { return snap }
        snap.workoutMode = .inProgress
        snap.updatedAt = now
        saveSnapshot(snap, to: store, reloadWidgets: reloadWidgets)
        appendAction(
            PendingWidgetAction(createdAt: now, dayKey: snap.dayKey, sessionId: snap.sessionId, kind: .startPlannedWorkout),
            in: store
        )
        return snap
    }

    @discardableResult
    static func applyCompleteNextSet(sessionId: String?, now: Date = Date(), in store: UserDefaults = defaults, reloadWidgets: Bool = true) -> NornirWidgetSnapshot {
        var snap = loadSnapshot(from: store)
        guard snap.sessionId == sessionId, snap.workoutMode == .inProgress || snap.workoutMode == .planned,
              !isRapidDuplicate(tag: "completeSet", now: now, in: store) else { return snap }
        guard let idx = snap.exercises.firstIndex(where: { !$0.isDone }) else { return snap }
        let ex = snap.exercises[idx]
        guard !ex.isTimed && ex.unit != "min" else { return snap }

        if snap.workoutMode == .planned {
            snap.workoutMode = .inProgress
            appendAction(
                PendingWidgetAction(createdAt: now, dayKey: snap.dayKey, sessionId: snap.sessionId, kind: .startPlannedWorkout),
                in: store
            )
        }

        let wasEmptyBeforeToday = snap.todayCompletedSets == 0
        snap.exercises[idx].completedSets += 1
        if ex.remainingTargets?.isEmpty == false {
            snap.exercises[idx].remainingTargets?.removeFirst()
            if let next = snap.exercises[idx].remainingTargets?.first {
                snap.exercises[idx].targetWeight = next.weight
                snap.exercises[idx].targetReps = next.reps
            }
        }
        snap.todayCompletedSets += 1
        let weightKg = ex.unit.lowercased() == "lb" ? ex.targetWeight * 0.45359237 : ex.targetWeight
        snap.todayTotalVolumeKg += Int((weightKg * Double(max(1, ex.targetReps))).rounded())
        if wasEmptyBeforeToday {
            snap.totalTrainingDays += 1
        }

        // Start rest timer using user's default rest duration (even on final set so cooldown rest is visible)
        let restSec = max(30, snap.defaultRestSeconds)
        snap.restEndsAt = now.addingTimeInterval(TimeInterval(restSec))
        snap.updatedAt = now
        saveSnapshot(snap, to: store, reloadWidgets: reloadWidgets)

        appendAction(
            PendingWidgetAction(
                createdAt: now,
                dayKey: snap.dayKey,
                sessionId: snap.sessionId,
                kind: .completeSet(
                    itemId: ex.id,
                    equipmentKey: ex.equipmentKey,
                    equipmentName: ex.equipmentName,
                    categoryKey: ex.categoryKey,
                    phaseRaw: ex.phaseRaw,
                    weight: ex.targetWeight,
                    unit: ex.unit,
                    reps: max(1, ex.targetReps)
                )
            ),
            in: store
        )
        return snap
    }

    @discardableResult
    static func applyExtendRest(addedSeconds: Int = 30, sessionId: String?, now: Date = Date(), in store: UserDefaults = defaults, reloadWidgets: Bool = true) -> NornirWidgetSnapshot {
        var snap = loadSnapshot(from: store)
        guard snap.sessionId == sessionId, snap.workoutMode == .inProgress,
              !isRapidDuplicate(tag: "extendRest", now: now, in: store) else { return snap }
        let baseDate: Date = {
            if let existing = snap.restEndsAt, existing > now {
                return existing
            }
            return now
        }()
        let clampedAdd = max(15, min(300, addedSeconds))
        let newEnd = min(now.addingTimeInterval(600), baseDate.addingTimeInterval(TimeInterval(clampedAdd)))
        snap.restEndsAt = newEnd
        snap.updatedAt = now
        saveSnapshot(snap, to: store, reloadWidgets: reloadWidgets)
        appendAction(
            PendingWidgetAction(
                createdAt: now,
                dayKey: snap.dayKey,
                sessionId: snap.sessionId,
                kind: .extendRest(addedSeconds: clampedAdd, newRestEndsAt: newEnd)
            ),
            in: store
        )
        return snap
    }

    @discardableResult
    static func applySkipRest(sessionId: String?, now: Date = Date(), in store: UserDefaults = defaults, reloadWidgets: Bool = true) -> NornirWidgetSnapshot {
        var snap = loadSnapshot(from: store)
        guard snap.sessionId == sessionId, snap.workoutMode == .inProgress,
              !isRapidDuplicate(tag: "skipRest", now: now, in: store) else { return snap }
        snap.restEndsAt = nil
        snap.updatedAt = now
        saveSnapshot(snap, to: store, reloadWidgets: reloadWidgets)
        appendAction(
            PendingWidgetAction(createdAt: now, dayKey: snap.dayKey, sessionId: snap.sessionId, kind: .skipRest),
            in: store
        )
        return snap
    }
}
