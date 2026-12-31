import Foundation
import SwiftData

/// Four-stage workout lifecycle supporting flexible free-slot flows:
/// - Standard strength day: Warm-up -> Strength -> Stretch
/// - Hybrid strength + cardio day: Warm-up -> Strength -> Cardio -> Stretch
/// - Cardio-only day: Warm-up -> Cardio -> Stretch
enum WorkoutPhase: String, CaseIterable, Identifiable, Codable, Sendable {
    case warmup = "warmup"
    case strength = "strength"
    case cardio = "cardio"
    case stretch = "stretch"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .warmup: return L10n.t("热身")
        case .strength: return L10n.t("力量")
        case .cardio: return L10n.t("有氧")
        case .stretch: return L10n.t("拉伸")
        }
    }

    var shortHint: String {
        switch self {
        case .warmup: return L10n.t("关节激活 · 慢走提温")
        case .strength: return L10n.t("抗阻器械 · 重量与次数")
        case .cardio: return L10n.t("爬坡爬楼 · 时长与强度")
        case .stretch: return L10n.t("静态拉伸 · 泡沫轴放松")
        }
    }

    var symbolName: String {
        switch self {
        case .warmup: return "flame.fill"
        case .strength: return "dumbbell.fill"
        case .cardio: return "figure.run"
        case .stretch: return "figure.cooldown"
        }
    }

    var colorToken: String {
        switch self {
        case .warmup: return "amber"
        case .strength: return "mint"
        case .cardio: return "sky"
        case .stretch: return "purple"
        }
    }

    var sortOrder: Int {
        switch self {
        case .warmup: return 0
        case .strength: return 1
        case .cardio: return 2
        case .stretch: return 3
        }
    }

    /// Infer default phase from an equipment category when no explicit phase was stored.
    static func defaultPhase(forCategoryKey categoryKey: String) -> WorkoutPhase {
        switch categoryKey {
        case "cat-warmup": return .warmup
        case "cat-cardio": return .cardio
        case "cat-stretch": return .stretch
        default: return .strength
        }
    }
}

/// Pure domain helper for smart phase progression and post-workout stretch recommendations.
enum WorkoutFlowAdvisor {
    static let warmupQuickCardioKeys: [String] = [
        "eq-treadmill",
        "eq-elliptical",
        "eq-rowing-erg",
        "eq-spin-bike"
    ]

    /// Suggests the most natural next phase along Warm-up -> Strength -> Cardio -> Stretch
    /// while never locking the user out of skipping or jumping to any phase.
    static func suggestedNextPhase(for dayLogs: [WorkoutSetLog]) -> WorkoutPhase {
        guard !dayLogs.isEmpty else { return .warmup }
        let ordered = dayLogs.sorted { $0.performedAt < $1.performedAt }
        let phasesPresent = Set(ordered.map(\.phase))

        // Only warmup done -> natural next step is Strength
        if phasesPresent == [.warmup] {
            return .strength
        }
        // User already reached stretch -> keep offering stretch if they add another
        if phasesPresent.contains(.stretch) {
            return .stretch
        }
        // User just logged cardio and hasn't stretched yet -> natural finish is Stretch
        if ordered.last?.phase == .cardio {
            return .stretch
        }
        // Mid strength workout -> stay on Strength so multi-machine logging stays effortless
        return .strength
    }

    /// Recommends relevant stretching item keys based on muscle groups & cardio trained today.
    static func recommendedStretchKeys(for dayLogs: [WorkoutSetLog]) -> [String] {
        var result: [String] = []
        var seen: Set<String> = []

        func appendUnique(_ key: String) {
            if seen.insert(key).inserted {
                result.append(key)
            }
        }

        for log in dayLogs where log.phase == .strength || log.phase == .cardio {
            switch log.categoryKeySnapshot {
            case "cat-chest":
                appendUnique("eq-stretch-chest")
                appendUnique("eq-stretch-shoulder")
            case "cat-back":
                appendUnique("eq-stretch-back")
                appendUnique("eq-stretch-shoulder")
            case "cat-legs":
                appendUnique("eq-stretch-legs")
                appendUnique("eq-stretch-hips")
                appendUnique("eq-stretch-calves")
                appendUnique("eq-stretch-foam-roller")
            case "cat-shoulders":
                appendUnique("eq-stretch-shoulder")
            case "cat-arms":
                appendUnique("eq-stretch-arms")
                appendUnique("eq-stretch-chest")
            case "cat-core":
                appendUnique("eq-stretch-core")
                appendUnique("eq-stretch-back")
            case "cat-cardio":
                appendUnique("eq-stretch-legs")
                appendUnique("eq-stretch-calves")
                appendUnique("eq-stretch-hips")
                appendUnique("eq-stretch-foam-roller")
            default:
                break
            }
        }

        if result.isEmpty && dayLogs.contains(where: { $0.phase == .cardio }) {
            appendUnique("eq-stretch-legs")
            appendUnique("eq-stretch-calves")
            appendUnique("eq-stretch-hips")
        }

        return result
    }
}

@Model
final class EquipmentCategory {
    var id: UUID = UUID()
    var remoteKey: String = ""
    var name: String = ""
    var englishName: String = ""
    var symbolName: String = "dumbbell.fill"
    var colorToken: String = "mint"
    var sortOrder: Int = 0
    var isCustom: Bool = false
    var isArchived: Bool = false
    var updatedAt: Date = Date()

    init(
        id: UUID = UUID(),
        remoteKey: String,
        name: String,
        englishName: String = "",
        symbolName: String = "dumbbell.fill",
        colorToken: String = "mint",
        sortOrder: Int = 0,
        isCustom: Bool = false,
        isArchived: Bool = false,
        updatedAt: Date = Date()
    ) {
        self.id = id
        self.remoteKey = remoteKey
        self.name = name
        self.englishName = englishName
        self.symbolName = symbolName
        self.colorToken = colorToken
        self.sortOrder = sortOrder
        self.isCustom = isCustom
        self.isArchived = isArchived
        self.updatedAt = updatedAt
    }

    var isStrengthCategory: Bool {
        remoteKey != "cat-warmup" && remoteKey != "cat-cardio" && remoteKey != "cat-stretch"
    }

    var localizedName: String {
        L10n.categoryName(key: remoteKey, fallback: name)
    }
}

@Model
final class GymEquipment {
    var id: UUID = UUID()
    var remoteKey: String = ""
    var categoryKey: String = ""
    var name: String = ""
    var aliases: String = ""
    var symbolName: String = "dumbbell.fill"
    var defaultUnit: String = "kg"
    var defaultIncrement: Double = 2.5
    var isBodyweight: Bool = false
    var sortOrder: Int = 0
    var isCustom: Bool = false
    var isArchived: Bool = false
    var lastUsedAt: Date?
    var updatedAt: Date = Date()

    init(
        id: UUID = UUID(),
        remoteKey: String,
        categoryKey: String,
        name: String,
        aliases: String = "",
        symbolName: String = "dumbbell.fill",
        defaultUnit: String = "kg",
        defaultIncrement: Double = 2.5,
        isBodyweight: Bool = false,
        sortOrder: Int = 0,
        isCustom: Bool = false,
        isArchived: Bool = false,
        lastUsedAt: Date? = nil,
        updatedAt: Date = Date()
    ) {
        self.id = id
        self.remoteKey = remoteKey
        self.categoryKey = categoryKey
        self.name = name
        self.aliases = aliases
        self.symbolName = symbolName
        self.defaultUnit = defaultUnit
        self.defaultIncrement = defaultIncrement
        self.isBodyweight = isBodyweight
        self.sortOrder = sortOrder
        self.isCustom = isCustom
        self.isArchived = isArchived
        self.lastUsedAt = lastUsedAt
        self.updatedAt = updatedAt
    }

    var localizedName: String {
        L10n.equipmentName(key: remoteKey, fallback: name)
    }
}

@Model
final class WorkoutSetLog {
    var id: UUID = UUID()
    var dayKey: String = ""
    var performedAt: Date = Date()
    var equipmentKey: String = ""
    var equipmentNameSnapshot: String = ""
    var categoryKeySnapshot: String = ""
    var phaseRaw: String = ""
    var setIndex: Int = 1
    var weight: Double = 0
    var unit: String = "kg"
    var reps: Int = 10
    var note: String = ""
    var isPR: Bool = false
    var calendarEventIdentifier: String = ""

    // Session association (CloudKit-safe optional fields; nil for legacy logs)
    var sessionId: UUID? = nil
    var sessionItemId: UUID? = nil

    // Optional cardio performance parameters (CloudKit-safe default values)
    var inclinePercent: Double = 0
    var speedKmh: Double = 0
    var resistanceLevel: Int = 0
    var distanceKm: Double = 0
    var caloriesBurned: Double = 0

    init(
        id: UUID = UUID(),
        performedAt: Date = Date(),
        equipmentKey: String,
        equipmentNameSnapshot: String,
        categoryKeySnapshot: String,
        phase: WorkoutPhase? = nil,
        setIndex: Int = 1,
        weight: Double,
        unit: String = "kg",
        reps: Int,
        note: String = "",
        isPR: Bool = false,
        calendarEventIdentifier: String = "",
        sessionId: UUID? = nil,
        sessionItemId: UUID? = nil,
        inclinePercent: Double = 0,
        speedKmh: Double = 0,
        resistanceLevel: Int = 0,
        distanceKm: Double = 0,
        caloriesBurned: Double = 0
    ) {
        self.id = id
        self.performedAt = performedAt
        self.dayKey = DayKeyFormatter.dayKey(for: performedAt)
        self.equipmentKey = equipmentKey
        self.equipmentNameSnapshot = equipmentNameSnapshot
        self.categoryKeySnapshot = categoryKeySnapshot
        let resolvedPhase = phase ?? (unit == "min" && categoryKeySnapshot != "cat-warmup" && categoryKeySnapshot != "cat-stretch"
            ? .cardio
            : WorkoutPhase.defaultPhase(forCategoryKey: categoryKeySnapshot))
        self.phaseRaw = resolvedPhase.rawValue
        self.setIndex = setIndex
        self.weight = weight
        self.unit = unit
        self.reps = reps
        self.note = note
        self.isPR = isPR
        self.calendarEventIdentifier = calendarEventIdentifier
        self.sessionId = sessionId
        self.sessionItemId = sessionItemId
        self.inclinePercent = inclinePercent
        self.speedKmh = speedKmh
        self.resistanceLevel = resistanceLevel
        self.distanceKm = distanceKm
        self.caloriesBurned = caloriesBurned
    }

    /// Resolves explicit phase or safely infers phase for legacy records migrated from v1.
    var phase: WorkoutPhase {
        get {
            if let explicit = WorkoutPhase(rawValue: phaseRaw) {
                return explicit
            }
            if categoryKeySnapshot == "cat-warmup" {
                return .warmup
            }
            if categoryKeySnapshot == "cat-stretch" {
                return .stretch
            }
            if categoryKeySnapshot == "cat-cardio" || unit == "min" {
                return .cardio
            }
            return .strength
        }
        set {
            phaseRaw = newValue.rawValue
        }
    }

    var durationMinutes: Double {
        unit == "min" ? max(0, weight) : 0
    }

    var localizedEquipmentName: String {
        L10n.equipmentName(key: equipmentKey, fallback: equipmentNameSnapshot)
    }

    var cardioMetricsTags: [String] {
        let spec = CardioEquipmentSpec.resolve(
            equipmentKey: equipmentKey,
            equipmentName: equipmentNameSnapshot
        )
        var tags: [String] = []
        if inclinePercent > 0 {
            tags.append("坡度 \(Self.cleanNumber(inclinePercent))%")
        }
        if speedKmh > 0 {
            tags.append("速度 \(Self.cleanNumber(speedKmh))")
        }
        if resistanceLevel > 0 {
            tags.append("\(spec.resistanceTagPrefix)\(resistanceLevel) 档")
        }
        if distanceKm > 0 {
            tags.append("\(Self.cleanNumber(distanceKm)) km")
        }
        if caloriesBurned > 0 {
            tags.append("\(Int(caloriesBurned.rounded())) kcal")
        }
        return tags
    }

    var formattedWeight: String {
        if unit == "min" {
            if weight <= 0 {
                return "已打卡"
            }
            return "\(Self.cleanNumber(weight)) 分钟"
        }
        if weight <= 0 {
            return "自重"
        }
        return "\(Self.cleanNumber(weight)) \(unit)"
    }

    var formattedSummary: String {
        if unit == "min" {
            let base = weight <= 0 ? "已打卡" : "\(Self.cleanNumber(weight)) 分钟"
            let extras = cardioMetricsTags
            if extras.isEmpty {
                return base
            }
            return ([base] + extras).joined(separator: " · ")
        }
        if weight <= 0 {
            return "自重 × \(reps)次"
        }
        return "\(Self.cleanNumber(weight))\(unit) × \(reps)"
    }

    static func cleanNumber(_ value: Double) -> String {
        if value.truncatingRemainder(dividingBy: 1) == 0 {
            return String(Int(value))
        }
        return String(format: "%.1f", value)
    }

    /// Unified strength volume converted to kilograms (lb -> kg; min/plates/bodyweight -> 0).
    var volumeInKg: Double {
        guard phase == .strength, weight > 0 else { return 0 }
        let repsMultiplier = Double(max(1, reps))
        switch unit.lowercased() {
        case "kg":
            return weight * repsMultiplier
        case "lb":
            return weight * 0.45359237 * repsMultiplier
        default:
            return 0
        }
    }

    /// Matches a log to a catalog equipment item across all phases (strength, warmup, cardio, stretch),
    /// including combined multi-select warmup/stretch snapshots joined with " · ".
    func matchesEquipment(remoteKey: String, name: String) -> Bool {
        if equipmentKey == remoteKey { return true }
        let targetName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !targetName.isEmpty else { return false }
        let parts = equipmentNameSnapshot
            .components(separatedBy: "·")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        return parts.contains { $0.caseInsensitiveCompare(targetName) == .orderedSame }
    }
}

// MARK: - Workout Session (Task Lifecycle) & Weekly Plan Models

enum WorkoutSessionStatus: String, Codable, Sendable {
    case planned
    case inProgress
    case completed
}

struct WorkoutSessionRow: Codable, Hashable, Sendable {
    var weight: Double
    var reps: Int
}

struct WorkoutSessionItem: Codable, Identifiable, Hashable, Sendable {
    var id: UUID = UUID()
    var equipmentKey: String
    var equipmentName: String
    var categoryKey: String
    var phaseRaw: String
    var unit: String
    var rows: [WorkoutSessionRow]

    var phase: WorkoutPhase {
        WorkoutPhase(rawValue: phaseRaw) ?? WorkoutPhase.defaultPhase(forCategoryKey: categoryKey)
    }

    var isTimed: Bool {
        unit == "min" || phase != .strength
    }

    var targetSetsCount: Int {
        max(1, rows.count)
    }

    var targetMinutes: Double {
        rows.first?.weight ?? 0
    }

    var hasUniformSets: Bool {
        rows.dropFirst().allSatisfy { $0 == rows.first }
    }

    func remainingSetIndices(in sessionLogs: [WorkoutSetLog]) -> [Int] {
        let completed = Set(sessionLogs.filter { $0.sessionItemId == id }.map(\.setIndex))
        return (1...targetSetsCount).filter { !completed.contains($0) }
    }

    var compactTargetLabel: String {
        if isTimed {
            let mins = targetMinutes
            return mins > 0 ? "\(WorkoutSetLog.cleanNumber(mins)) 分钟" : "打卡"
        }
        guard let first = rows.first else { return L10n.t("打卡") }
        let sets = "\(rows.count) \(L10n.t("组"))"
        guard hasUniformSets else { return sets }
        let load = first.weight > 0 ? "\(WorkoutSetLog.cleanNumber(first.weight)) \(unit)" : L10n.t("自重")
        return "\(load) · \(sets) × \(first.reps) \(L10n.t("次"))"
    }
}

/// Persisted workout task for a specific day: planned -> inProgress -> completed.
/// CloudKit-safe: every field has a default or is Optional, no @Attribute(.unique), no relationships.
@Model
final class WorkoutSession {
    var id: UUID = UUID()
    var dayKey: String = ""
    var title: String = ""
    var templateKey: String? = nil
    var statusRaw: String = WorkoutSessionStatus.planned.rawValue
    var plannedItemsJSON: String = "[]"
    var startedAt: Date? = nil
    var endedAt: Date? = nil
    var durationSeconds: Int = 0
    var restEndsAt: Date? = nil
    var summaryNote: String = ""
    var updatedAt: Date = Date()

    init(
        id: UUID = UUID(),
        dayKey: String,
        title: String,
        templateKey: String? = nil,
        status: WorkoutSessionStatus = .planned,
        plannedItems: [WorkoutSessionItem] = [],
        startedAt: Date? = nil,
        endedAt: Date? = nil,
        durationSeconds: Int = 0,
        restEndsAt: Date? = nil,
        summaryNote: String = "",
        updatedAt: Date = Date()
    ) {
        self.id = id
        self.dayKey = dayKey
        self.title = title
        self.templateKey = templateKey
        self.statusRaw = status.rawValue
        self.plannedItemsJSON = Self.encodeItems(plannedItems)
        self.startedAt = startedAt
        self.endedAt = endedAt
        self.durationSeconds = durationSeconds
        self.restEndsAt = restEndsAt
        self.summaryNote = summaryNote
        self.updatedAt = updatedAt
    }

    var status: WorkoutSessionStatus {
        get { WorkoutSessionStatus(rawValue: statusRaw) ?? .planned }
        set { statusRaw = newValue.rawValue }
    }

    var plannedItems: [WorkoutSessionItem] {
        get {
            guard let data = plannedItemsJSON.data(using: .utf8),
                  let decoded = try? JSONDecoder().decode([WorkoutSessionItem].self, from: data) else {
                return []
            }
            return decoded
        }
        set {
            plannedItemsJSON = Self.encodeItems(newValue)
            updatedAt = Date()
        }
    }

    static func encodeItems(_ items: [WorkoutSessionItem]) -> String {
        guard let data = try? JSONEncoder().encode(items),
              let str = String(data: data, encoding: .utf8) else {
            return "[]"
        }
        return str
    }
}

/// Weekly training plan slot for Monday (1) ... Sunday (7), supporting both single-week overrides and weekly recurrence.
@Model
final class WeeklyPlanEntry {
    var id: UUID = UUID()
    var weekStartKey: String = ""
    var weekday: Int = 1
    var repeatsWeekly: Bool = false
    var title: String = ""
    var templateKey: String? = nil
    var isRestDay: Bool = false
    var colorToken: String = "neutral"
    var updatedAt: Date = Date()

    init(
        id: UUID = UUID(),
        weekStartKey: String,
        weekday: Int,
        repeatsWeekly: Bool = false,
        title: String = "",
        templateKey: String? = nil,
        isRestDay: Bool = false,
        colorToken: String = "neutral",
        updatedAt: Date = Date()
    ) {
        self.id = id
        self.weekStartKey = weekStartKey
        self.weekday = min(7, max(1, weekday))
        self.repeatsWeekly = repeatsWeekly
        self.title = title
        self.templateKey = templateKey
        self.isRestDay = isRestDay
        self.colorToken = colorToken
        self.updatedAt = updatedAt
    }

    var isExplicitClear: Bool {
        !isRestDay && title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && templateKey == nil
    }
}

// MARK: - Weekly Plan & Session Lifecycle Resolution Helpers

enum TrainingDayState: Equatable, Sendable {
    case unplanned
    case rest
    case planned
    case inProgress
    case completed
    case legacyRecorded
}

enum WorkoutPlanResolver {
    static func shortBadge(title: String, templateKey: String? = nil, isRestDay: Bool = false) -> String {
        if isRestDay { return "休息" }
        switch templateKey {
        case "tpl-preset-beginner-fullbody": return "全身"
        case "tpl-preset-push": return "胸臂"
        case "tpl-preset-pull": return "背臂"
        case "tpl-preset-legs": return "腿臀"
        case "tpl-preset-shoulders": return "肩腹"
        case "tpl-preset-cardio": return "有氧"
        default: break
        }
        let clean = title
            .replacingOccurrences(of: " ", with: "")
            .replacingOccurrences(of: "+", with: "")
            .replacingOccurrences(of: "训练", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return "—" }
        if clean.contains("全身") { return "全身" }
        if clean.contains("胸") && clean.contains("三头") { return "胸臂" }
        if clean.contains("背") && clean.contains("二头") { return "背臂" }
        if clean.contains("腿") || clean.contains("臀") { return "腿臀" }
        if clean.contains("肩") { return "肩腹" }
        if clean.contains("有氧") || clean.contains("跑") { return "有氧" }
        if clean.contains("拉伸") { return "拉伸" }
        return String(clean.prefix(2))
    }

    /// Precedence:
    /// 1. Single-week entry for exact `(weekStartKey, weekday)` (even if explicit clear override).
    /// 2. Latest repeating entry for `weekday` whose `weekStartKey <= targetWeekStartKey`.
    /// 3. Nil (unplanned).
    static func resolveWeeklyEntry(
        for date: Date,
        entries: [WeeklyPlanEntry]
    ) -> WeeklyPlanEntry? {
        let weekKey = DayKeyFormatter.weekStartKey(for: date)
        let weekday = DayKeyFormatter.isoWeekday(for: date)

        if let exactSingle = entries
            .filter({ !$0.repeatsWeekly && $0.weekStartKey == weekKey && $0.weekday == weekday })
            .max(by: { $0.updatedAt < $1.updatedAt }) {
            return exactSingle.isExplicitClear ? nil : exactSingle
        }

        let latestRepeating = entries
            .filter { $0.repeatsWeekly && $0.weekday == weekday && $0.weekStartKey <= weekKey }
            .sorted {
                if $0.weekStartKey != $1.weekStartKey { return $0.weekStartKey < $1.weekStartKey }
                return $0.updatedAt < $1.updatedAt
            }
            .last

        guard let latestRepeating, !latestRepeating.isExplicitClear else { return nil }
        return latestRepeating
    }

    /// Clear just this date in the same save as its new sessions. Recurring plans stay intact.
    static func clearOccurrence(on date: Date, in context: ModelContext, resolved: WeeklyPlanEntry? = nil) {
        guard let plan = resolved ?? resolveWeeklyEntry(
            for: date, entries: (try? context.fetch(FetchDescriptor<WeeklyPlanEntry>())) ?? []
        ) else { return }
        if plan.repeatsWeekly {
            context.insert(WeeklyPlanEntry(
                weekStartKey: DayKeyFormatter.weekStartKey(for: date), weekday: plan.weekday
            ))
        } else {
            plan.title = ""
            plan.templateKey = nil
            plan.isRestDay = false
            plan.updatedAt = Date()
        }
    }

    /// Builds fresh snapshot items from a reusable `WorkoutTemplate`, prefilling weights from historical logs.
    static func buildSessionItems(
        from template: WorkoutTemplate,
        allLogs: [WorkoutSetLog],
        equipmentsByKey: [String: GymEquipment]
    ) -> [WorkoutSessionItem] {
        template.items.map { item in
            let eq = equipmentsByKey[item.equipmentKey]
            let unit = eq?.defaultUnit ?? item.defaultUnit
            let phase = item.phase
            let prevLogs = latestSessionLogs(for: item.equipmentKey, phase: phase, allLogs: allLogs)
            let rowCount = (unit == "min" || phase != .strength) ? 1 : max(1, item.targetSets)
            let rows: [WorkoutSessionRow] = (0..<rowCount).map { idx in
                let prev = idx < prevLogs.count ? prevLogs[idx] : prevLogs.last
                let defW = prev?.weight ?? (item.defaultWeight > 0 ? item.defaultWeight : (unit == "min" ? 20 : (eq?.isBodyweight == true ? 0 : (eq?.defaultIncrement ?? 2.5) * 4)))
                let defR = (unit == "min" || phase != .strength) ? 1 : max(1, prev?.reps ?? item.defaultReps)
                return WorkoutSessionRow(weight: defW, reps: defR)
            }
            return WorkoutSessionItem(
                equipmentKey: item.equipmentKey,
                equipmentName: eq?.name ?? item.equipmentName,
                categoryKey: eq?.categoryKey ?? item.categoryKey,
                phaseRaw: phase.rawValue,
                unit: unit,
                rows: rows
            )
        }
    }

    static func buildSessionItem(
        for eq: GymEquipment,
        allLogs: [WorkoutSetLog]
    ) -> WorkoutSessionItem {
        let phase = WorkoutPhase.defaultPhase(forCategoryKey: eq.categoryKey)
        let prevLogs = latestSessionLogs(for: eq.remoteKey, phase: phase, allLogs: allLogs)
        let isTimed = eq.defaultUnit == "min" || phase != .strength
        let rowCount = isTimed ? 1 : max(3, min(4, prevLogs.isEmpty ? 3 : prevLogs.count))
        let rows: [WorkoutSessionRow] = (0..<rowCount).map { idx in
            let prev = idx < prevLogs.count ? prevLogs[idx] : prevLogs.last
            let defW: Double
            if let prev {
                defW = prev.weight
            } else if isTimed {
                switch phase {
                case .warmup: defW = 8
                case .stretch: defW = 10
                default: defW = 20
                }
            } else {
                defW = eq.isBodyweight ? 0 : eq.defaultIncrement * 4
            }
            let defR = isTimed ? 1 : max(1, prev?.reps ?? 10)
            return WorkoutSessionRow(weight: defW, reps: defR)
        }
        return WorkoutSessionItem(
            equipmentKey: eq.remoteKey,
            equipmentName: eq.name,
            categoryKey: eq.categoryKey,
            phaseRaw: phase.rawValue,
            unit: eq.defaultUnit,
            rows: rows
        )
    }

    static func latestSessionLogs(
        for equipmentKey: String,
        phase: WorkoutPhase,
        allLogs: [WorkoutSetLog],
        excludingSessionId: UUID? = nil,
        throughDayKey: String? = nil
    ) -> [WorkoutSetLog] {
        let filtered = allLogs.filter { log in
            guard log.equipmentKey == equipmentKey && log.phase == phase else { return false }
            if let excludingSessionId, log.sessionId == excludingSessionId { return false }
            if let throughDayKey, log.dayKey > throughDayKey { return false }
            return true
        }
        guard let latest = filtered.max(by: { ($0.dayKey, $0.performedAt) < ($1.dayKey, $1.performedAt) }) else { return [] }
        return filtered
            .filter { $0.dayKey == latest.dayKey && $0.sessionId == latest.sessionId }
            .sorted { ($0.setIndex, $0.performedAt) < ($1.setIndex, $1.performedAt) }
    }

    /// Recomputes chronological PR flags for a specific `(equipmentKey, unit)` after insert/update/delete.
    static func recomputePRFlags(
        for equipmentKey: String,
        unit: String,
        in allLogs: [WorkoutSetLog]
    ) {
        let matching = allLogs
            .filter { $0.equipmentKey == equipmentKey && $0.phase == .strength && $0.unit == unit }
            .sorted {
                if $0.performedAt != $1.performedAt { return $0.performedAt < $1.performedAt }
                return $0.setIndex < $1.setIndex
            }
        var runningBest: Double = 0
        for log in matching {
            if log.weight > 0 && runningBest > 0 && log.weight > runningBest {
                log.isPR = true
            } else {
                log.isPR = false
            }
            if log.weight > runningBest {
                runningBest = log.weight
            }
        }
    }
}

// MARK: - Equipment-Aware Cardio Parameter Specs & Scientific Calorie Estimator

enum CardioMetricKind: String, CaseIterable, Hashable, Sendable {
    case incline
    case speed
    case resistance
    case distance
    case calories
}

enum CardioEquipmentProfile: String, Sendable {
    case treadmill
    case elliptical
    case stairmaster
    case rowing
    case spinBike
    case outdoorRunWalk
    case generalCardio
}

struct CardioFieldSpec: Identifiable, Hashable, Sendable {
    let kind: CardioMetricKind
    let shortLabel: String
    let fullLabel: String
    let unit: String
    let placeholder: String
    let isDecimal: Bool

    var id: CardioMetricKind { kind }
    var localizedShortLabel: String { L10n.t(shortLabel) }
    var localizedFullLabel: String { L10n.t(fullLabel) }
}

struct CardioEquipmentSpec: Sendable {
    let profile: CardioEquipmentProfile
    let fields: [CardioFieldSpec]
    let collapsedPrompt: String
    let resistanceTagPrefix: String

    var localizedCollapsedPrompt: String { L10n.t(collapsedPrompt) }

    static func resolve(equipmentKey: String, equipmentName: String) -> CardioEquipmentSpec {
        let key = equipmentKey.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let name = equipmentName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()

        if key == "eq-treadmill" || name.contains("跑步机") || name.contains("treadmill") || name.contains("爬坡") {
            return CardioEquipmentSpec(
                profile: .treadmill,
                fields: [
                    CardioFieldSpec(kind: .incline, shortLabel: "坡度 %", fullLabel: "坡度", unit: "%", placeholder: "如 12", isDecimal: true),
                    CardioFieldSpec(kind: .speed, shortLabel: "速度 km/h", fullLabel: "速度", unit: "km/h", placeholder: "如 4.5", isDecimal: true),
                    CardioFieldSpec(kind: .distance, shortLabel: "距离 km", fullLabel: "距离", unit: "km", placeholder: "如 2.5", isDecimal: true),
                    CardioFieldSpec(kind: .calories, shortLabel: "消耗 kcal", fullLabel: "消耗热量", unit: "kcal", placeholder: "自动估算", isDecimal: false)
                ],
                collapsedPrompt: "补充坡度、速度、距离或消耗",
                resistanceTagPrefix: ""
            )
        }

        if key == "eq-elliptical" || name.contains("椭圆") || name.contains("elliptical") {
            return CardioEquipmentSpec(
                profile: .elliptical,
                fields: [
                    CardioFieldSpec(kind: .resistance, shortLabel: "阻尼 档", fullLabel: "阻尼", unit: "档", placeholder: "如 8", isDecimal: false),
                    CardioFieldSpec(kind: .distance, shortLabel: "距离 km", fullLabel: "距离", unit: "km", placeholder: "如 3.0", isDecimal: true),
                    CardioFieldSpec(kind: .calories, shortLabel: "消耗 kcal", fullLabel: "消耗热量", unit: "kcal", placeholder: "自动估算", isDecimal: false)
                ],
                collapsedPrompt: "补充阻尼、距离或消耗",
                resistanceTagPrefix: "阻尼 "
            )
        }

        if key == "eq-stairmaster" || name.contains("爬楼") || name.contains("楼梯") || name.contains("登山") || name.contains("stair") || name.contains("stepper") {
            return CardioEquipmentSpec(
                profile: .stairmaster,
                fields: [
                    CardioFieldSpec(kind: .resistance, shortLabel: "速度档", fullLabel: "速度档", unit: "档", placeholder: "如 8", isDecimal: false),
                    CardioFieldSpec(kind: .calories, shortLabel: "消耗 kcal", fullLabel: "消耗热量", unit: "kcal", placeholder: "自动估算", isDecimal: false)
                ],
                collapsedPrompt: "补充速度档或消耗",
                resistanceTagPrefix: ""
            )
        }

        if key == "eq-rowing-erg" || name.contains("划船") || name.contains("rowing") || name.contains("concept2") {
            return CardioEquipmentSpec(
                profile: .rowing,
                fields: [
                    CardioFieldSpec(kind: .resistance, shortLabel: "阻尼 档", fullLabel: "阻尼", unit: "档", placeholder: "如 6", isDecimal: false),
                    CardioFieldSpec(kind: .distance, shortLabel: "距离 km", fullLabel: "距离", unit: "km", placeholder: "如 3.0", isDecimal: true),
                    CardioFieldSpec(kind: .calories, shortLabel: "消耗 kcal", fullLabel: "消耗热量", unit: "kcal", placeholder: "自动估算", isDecimal: false)
                ],
                collapsedPrompt: "补充阻尼、距离或消耗",
                resistanceTagPrefix: "阻尼 "
            )
        }

        if key == "eq-spin-bike" || name.contains("单车") || name.contains("健身车") || name.contains("功率车") || name.contains("bike") || name.contains("cycle") {
            return CardioEquipmentSpec(
                profile: .spinBike,
                fields: [
                    CardioFieldSpec(kind: .resistance, shortLabel: "阻力 档", fullLabel: "阻力", unit: "档", placeholder: "如 8", isDecimal: false),
                    CardioFieldSpec(kind: .speed, shortLabel: "速度 km/h", fullLabel: "速度", unit: "km/h", placeholder: "如 20", isDecimal: true),
                    CardioFieldSpec(kind: .distance, shortLabel: "距离 km", fullLabel: "距离", unit: "km", placeholder: "如 10", isDecimal: true),
                    CardioFieldSpec(kind: .calories, shortLabel: "消耗 kcal", fullLabel: "消耗热量", unit: "kcal", placeholder: "自动估算", isDecimal: false)
                ],
                collapsedPrompt: "补充阻力、速度、距离或消耗",
                resistanceTagPrefix: "阻力 "
            )
        }

        if name.contains("户外跑") || name.contains("慢跑") || name.contains("快走") || name.contains("散步") || name.contains("徒步") || name.contains("run") || name.contains("walk") {
            return CardioEquipmentSpec(
                profile: .outdoorRunWalk,
                fields: [
                    CardioFieldSpec(kind: .speed, shortLabel: "速度 km/h", fullLabel: "速度", unit: "km/h", placeholder: "如 8.0", isDecimal: true),
                    CardioFieldSpec(kind: .distance, shortLabel: "距离 km", fullLabel: "距离", unit: "km", placeholder: "如 5.0", isDecimal: true),
                    CardioFieldSpec(kind: .calories, shortLabel: "消耗 kcal", fullLabel: "消耗热量", unit: "kcal", placeholder: "自动估算", isDecimal: false)
                ],
                collapsedPrompt: "补充速度、距离或消耗",
                resistanceTagPrefix: ""
            )
        }

        return CardioEquipmentSpec(
            profile: .generalCardio,
            fields: [
                CardioFieldSpec(kind: .resistance, shortLabel: "强度 档", fullLabel: "强度", unit: "档", placeholder: "如 6", isDecimal: false),
                CardioFieldSpec(kind: .distance, shortLabel: "距离 km", fullLabel: "距离", unit: "km", placeholder: "如 2.0", isDecimal: true),
                CardioFieldSpec(kind: .calories, shortLabel: "消耗 kcal", fullLabel: "消耗热量", unit: "kcal", placeholder: "自动估算", isDecimal: false)
            ],
            collapsedPrompt: "补充强度、距离或消耗",
            resistanceTagPrefix: ""
        )
    }
}

struct DailyWorkoutBurnSummary: Equatable, Sendable {
    let totalBurnedKcal: Double
    let cardioKcal: Double
    let strengthKcal: Double
    let otherTimedKcal: Double
    let hasWorkout: Bool

    static let empty = DailyWorkoutBurnSummary(
        totalBurnedKcal: 0,
        cardioKcal: 0,
        strengthKcal: 0,
        otherTimedKcal: 0,
        hasWorkout: false
    )
}

/// Pure, deterministic workout calorie estimator (ACSM metabolic equations + Compendium of Physical Activities METs).
enum WorkoutCalorieEstimator {
    static func effectiveBodyWeightKg(latestRecordedKg: Double?, sex: BodySex) -> Double {
        if let kg = latestRecordedKg, kg >= 30, kg <= 250 {
            return kg
        }
        return sex == .female ? 58.0 : 70.0
    }

    static func estimateCardioCalories(
        equipmentKey: String,
        equipmentName: String,
        durationMinutes: Double,
        bodyWeightKg: Double,
        inclinePercent: Double = 0,
        speedKmh: Double = 0,
        resistanceLevel: Int = 0,
        distanceKm: Double = 0
    ) -> Double {
        guard durationMinutes > 0 else { return 0 }
        let weight = (bodyWeightKg >= 25 && bodyWeightKg <= 250) ? bodyWeightKg : 68.0
        let spec = CardioEquipmentSpec.resolve(equipmentKey: equipmentKey, equipmentName: equipmentName)
        let lowerName = equipmentName.lowercased()

        let met: Double
        switch spec.profile {
        case .treadmill:
            let effSpeed = speedKmh > 0 ? speedKmh : (distanceKm > 0 ? distanceKm / (durationMinutes / 60.0) : 0)
            if effSpeed > 0 {
                met = acsmTreadmillMET(speedKmh: effSpeed, inclinePercent: inclinePercent)
            } else {
                met = min(max(6.0 + min(max(inclinePercent, 0), 18) * 0.22, 3.5), 12.0)
            }
        case .elliptical:
            if resistanceLevel > 0 {
                met = min(max(4.2 + Double(resistanceLevel) * 0.28, 4.5), 9.5)
            } else {
                met = 5.5
            }
        case .stairmaster:
            if resistanceLevel > 0 {
                met = min(max(5.5 + Double(resistanceLevel) * 0.42, 6.0), 12.5)
            } else {
                met = 8.0
            }
        case .rowing:
            if resistanceLevel > 0 {
                met = min(max(5.5 + Double(resistanceLevel) * 0.45, 6.0), 10.5)
            } else {
                met = 7.0
            }
        case .spinBike:
            if resistanceLevel > 0 {
                met = min(max(4.8 + Double(resistanceLevel) * 0.32, 5.0), 10.5)
            } else if speedKmh > 0 {
                met = min(max(3.5 + speedKmh * 0.22, 4.5), 10.5)
            } else {
                met = 6.8
            }
        case .outdoorRunWalk:
            let effSpeed = speedKmh > 0 ? speedKmh : (distanceKm > 0 ? distanceKm / (durationMinutes / 60.0) : 0)
            if effSpeed > 0 {
                met = acsmTreadmillMET(speedKmh: effSpeed, inclinePercent: 0)
            } else if lowerName.contains("走") || lowerName.contains("步") || lowerName.contains("walk") {
                met = 4.0
            } else {
                met = 8.5
            }
        case .generalCardio:
            if lowerName.contains("跳绳") || lowerName.contains("jump") {
                met = resistanceLevel > 0 ? min(max(8.5 + Double(resistanceLevel) * 0.3, 8.5), 12.5) : 10.0
            } else if lowerName.contains("游泳") || lowerName.contains("swim") {
                met = 7.0
            } else if resistanceLevel > 0 {
                met = min(max(4.5 + Double(resistanceLevel) * 0.35, 4.5), 11.0)
            } else {
                met = 6.5
            }
        }

        return (met * weight * (durationMinutes / 60.0)).rounded()
    }

    static func estimateTimedPhaseCalories(
        phase: WorkoutPhase,
        equipmentKey: String,
        equipmentName: String,
        durationMinutes: Double,
        bodyWeightKg: Double,
        inclinePercent: Double = 0,
        speedKmh: Double = 0,
        resistanceLevel: Int = 0,
        distanceKm: Double = 0
    ) -> Double {
        guard durationMinutes > 0 else { return 0 }
        let weight = (bodyWeightKg >= 25 && bodyWeightKg <= 250) ? bodyWeightKg : 68.0
        switch phase {
        case .cardio:
            return estimateCardioCalories(
                equipmentKey: equipmentKey,
                equipmentName: equipmentName,
                durationMinutes: durationMinutes,
                bodyWeightKg: weight,
                inclinePercent: inclinePercent,
                speedKmh: speedKmh,
                resistanceLevel: resistanceLevel,
                distanceKm: distanceKm
            )
        case .warmup:
            return (3.5 * weight * (durationMinutes / 60.0)).rounded()
        case .stretch:
            return (2.3 * weight * (durationMinutes / 60.0)).rounded()
        case .strength:
            return (4.5 * weight * (durationMinutes / 60.0)).rounded()
        }
    }

    static func strengthMET(categoryKey: String, equipmentName: String) -> Double {
        let lower = equipmentName.lowercased()
        if categoryKey == "cat-legs"
            || lower.contains("深蹲") || lower.contains("硬拉") || lower.contains("腿举")
            || lower.contains("臀推") || lower.contains("弓步") || lower.contains("哈克")
            || lower.contains("squat") || lower.contains("deadlift") || lower.contains("leg press") {
            return 6.0
        }
        if categoryKey == "cat-chest" || categoryKey == "cat-back"
            || lower.contains("卧推") || lower.contains("划船") || lower.contains("引体")
            || lower.contains("下拉") || lower.contains("bench") || lower.contains("row") || lower.contains("pull") {
            return 5.2
        }
        return 4.2
    }

    static func estimateStrengthSetCalories(
        categoryKey: String,
        equipmentName: String,
        weight: Double,
        unit: String,
        reps: Int,
        bodyWeightKg: Double
    ) -> Double {
        let bw = (bodyWeightKg >= 25 && bodyWeightKg <= 250) ? bodyWeightKg : 68.0
        let baseMET = strengthMET(categoryKey: categoryKey, equipmentName: equipmentName)
        let weightKg: Double = {
            switch unit.lowercased() {
            case "kg": return max(0, weight)
            case "lb": return max(0, weight) * 0.45359237
            default: return 0
            }
        }()
        let loadFactor: Double = weightKg > 0
            ? (0.90 + 0.16 * min(weightKg / bw, 2.0))
            : 0.95
        let effectiveMET = min(max(baseMET * loadFactor, 3.5), 7.5)
        let setMinutes = min(max(1.25 + Double(max(1, reps)) * 0.045, 1.4), 2.6)
        return effectiveMET * bw * (setMinutes / 60.0)
    }

    static func dailyBurnSummary(
        logs: [WorkoutSetLog],
        sessions: [WorkoutSession],
        bodyWeightKg: Double
    ) -> DailyWorkoutBurnSummary {
        guard !logs.isEmpty else { return .empty }
        let weight = (bodyWeightKg >= 25 && bodyWeightKg <= 250) ? bodyWeightKg : 68.0
        let sessionById = Dictionary(uniqueKeysWithValues: sessions.map { ($0.id, $0) })

        var cardioKcal = 0.0
        var otherTimedKcal = 0.0
        var strengthKcal = 0.0

        var strengthGroups: [UUID?: [WorkoutSetLog]] = [:]
        var timedMinutesBySession: [UUID: Double] = [:]

        for log in logs {
            switch log.phase {
            case .cardio:
                let kcal: Double
                if log.caloriesBurned > 0 {
                    kcal = log.caloriesBurned
                } else {
                    kcal = estimateCardioCalories(
                        equipmentKey: log.equipmentKey,
                        equipmentName: log.equipmentNameSnapshot,
                        durationMinutes: log.durationMinutes,
                        bodyWeightKg: weight,
                        inclinePercent: log.inclinePercent,
                        speedKmh: log.speedKmh,
                        resistanceLevel: log.resistanceLevel,
                        distanceKm: log.distanceKm
                    )
                }
                cardioKcal += kcal
                if let sid = log.sessionId {
                    timedMinutesBySession[sid, default: 0] += log.durationMinutes
                }
            case .warmup, .stretch:
                let kcal = log.caloriesBurned > 0
                    ? log.caloriesBurned
                    : estimateTimedPhaseCalories(
                        phase: log.phase,
                        equipmentKey: log.equipmentKey,
                        equipmentName: log.equipmentNameSnapshot,
                        durationMinutes: log.durationMinutes,
                        bodyWeightKg: weight
                    )
                otherTimedKcal += kcal
                if let sid = log.sessionId {
                    timedMinutesBySession[sid, default: 0] += log.durationMinutes
                }
            case .strength:
                if log.caloriesBurned > 0 {
                    strengthKcal += log.caloriesBurned
                } else {
                    strengthGroups[log.sessionId, default: []].append(log)
                }
            }
        }

        for (sid, groupLogs) in strengthGroups {
            guard !groupLogs.isEmpty else { continue }
            let rawSetKcal = groupLogs.reduce(0.0) { acc, log in
                acc + estimateStrengthSetCalories(
                    categoryKey: log.categoryKeySnapshot,
                    equipmentName: log.equipmentNameSnapshot,
                    weight: log.weight,
                    unit: log.unit,
                    reps: log.reps,
                    bodyWeightKg: weight
                )
            }
            let setCount = Double(groupLogs.count)
            let baselineMinutes = setCount * 1.8
            if let sid, let sess = sessionById[sid], sess.durationSeconds >= 60 {
                let rawRem = (Double(sess.durationSeconds) / 60.0) - (timedMinutesBySession[sid] ?? 0)
                let clampedMins = min(max(rawRem, setCount * 1.2), setCount * 3.0)
                let durationScale = min(max(clampedMins / max(1.0, baselineMinutes), 0.8), 1.35)
                strengthKcal += (rawSetKcal * durationScale).rounded()
            } else {
                strengthKcal += rawSetKcal.rounded()
            }
        }

        let total = (cardioKcal + otherTimedKcal + strengthKcal).rounded()
        return DailyWorkoutBurnSummary(
            totalBurnedKcal: total,
            cardioKcal: cardioKcal.rounded(),
            strengthKcal: strengthKcal.rounded(),
            otherTimedKcal: otherTimedKcal.rounded(),
            hasWorkout: true
        )
    }

    private static func acsmTreadmillMET(speedKmh: Double, inclinePercent: Double) -> Double {
        let clampedSpeed = min(max(speedKmh, 1.5), 24.0)
        let v = clampedSpeed * 1000.0 / 60.0
        let g = min(max(inclinePercent, 0.0), 30.0) / 100.0
        let vo2 = clampedSpeed < 6.4
            ? (0.1 * v + 1.8 * v * g + 3.5)
            : (0.2 * v + 0.9 * v * g + 3.5)
        return min(max(vo2 / 3.5, 2.5), 18.0)
    }
}
