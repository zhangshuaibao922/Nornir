import Foundation
import SwiftData

/// One exercise entry inside a reusable Strong/Hevy-style workout template.
struct WorkoutTemplateItem: Codable, Identifiable, Hashable, Sendable {
    var id: UUID = UUID()
    var equipmentKey: String
    var equipmentName: String
    var categoryKey: String
    var phaseRaw: String = WorkoutPhase.strength.rawValue
    var targetSets: Int = 4
    var defaultReps: Int = 10
    var defaultWeight: Double = 0
    var defaultUnit: String = "kg"

    var phase: WorkoutPhase {
        WorkoutPhase(rawValue: phaseRaw) ?? WorkoutPhase.defaultPhase(forCategoryKey: categoryKey)
    }
}

/// Reusable workout split template (e.g. Push / Pull / Legs / Shoulders & Core / Cardio).
/// CloudKit-safe: all properties have defaults and items are JSON-encoded like MealRecord.
@Model
final class WorkoutTemplate {
    var id: UUID = UUID()
    var remoteKey: String = ""
    var name: String = ""
    var subtitle: String = ""
    var symbolName: String = "dumbbell.fill"
    var colorToken: String = "mint"
    var itemsJSON: String = "[]"
    var sortOrder: Int = 0
    var isPreset: Bool = false
    var lastUsedAt: Date? = nil
    var updatedAt: Date = Date()

    init(
        id: UUID = UUID(),
        remoteKey: String = "",
        name: String,
        subtitle: String = "",
        symbolName: String = "dumbbell.fill",
        colorToken: String = "mint",
        items: [WorkoutTemplateItem] = [],
        sortOrder: Int = 0,
        isPreset: Bool = false,
        lastUsedAt: Date? = nil,
        updatedAt: Date = Date()
    ) {
        self.id = id
        self.remoteKey = remoteKey.isEmpty ? "tpl-\(id.uuidString.prefix(8))" : remoteKey
        self.name = name
        self.subtitle = subtitle
        self.symbolName = symbolName
        self.colorToken = colorToken
        self.itemsJSON = Self.encode(items)
        self.sortOrder = sortOrder
        self.isPreset = isPreset
        self.lastUsedAt = lastUsedAt
        self.updatedAt = updatedAt
    }

    var items: [WorkoutTemplateItem] {
        get {
            guard let data = itemsJSON.data(using: .utf8),
                  let decoded = try? JSONDecoder().decode([WorkoutTemplateItem].self, from: data) else {
                return []
            }
            return decoded
        }
        set {
            itemsJSON = Self.encode(newValue)
            updatedAt = Date()
        }
    }

    static func encode(_ items: [WorkoutTemplateItem]) -> String {
        guard let data = try? JSONEncoder().encode(items),
              let str = String(data: data, encoding: .utf8) else {
            return "[]"
        }
        return str
    }
}

@MainActor
enum WorkoutTemplateSeeder {
    static func seedIfNeeded(in context: ModelContext) {
        let existing = (try? context.fetch(FetchDescriptor<WorkoutTemplate>())) ?? []
        let existingKeys = Set(existing.map(\.remoteKey))

        let beginnerTemplate = WorkoutTemplate(
            remoteKey: "tpl-preset-beginner-fullbody",
            name: "新手全身入门",
            subtitle: "推胸 · 高位下拉 · 倒蹬 · 卷腹（固定器械）",
            symbolName: "sparkles",
            colorToken: "mint",
            items: [
                WorkoutTemplateItem(equipmentKey: "eq-chest-press-machine", equipmentName: "坐姿推胸机", categoryKey: "cat-chest", targetSets: 3, defaultReps: 12),
                WorkoutTemplateItem(equipmentKey: "eq-lat-pulldown", equipmentName: "高位下拉机", categoryKey: "cat-back", targetSets: 3, defaultReps: 12),
                WorkoutTemplateItem(equipmentKey: "eq-leg-press", equipmentName: "倒蹬机", categoryKey: "cat-legs", targetSets: 3, defaultReps: 12),
                WorkoutTemplateItem(equipmentKey: "eq-ab-crunch-machine", equipmentName: "坐姿卷腹机", categoryKey: "cat-core", targetSets: 3, defaultReps: 15)
            ],
            sortOrder: -1,
            isPreset: true
        )

        let presets: [WorkoutTemplate] = [
            beginnerTemplate,
            WorkoutTemplate(
                remoteKey: "tpl-preset-push",
                name: "胸 + 三头",
                subtitle: "推胸 · 上斜 · 夹胸 · 下压",
                symbolName: "figure.strengthtraining.traditional",
                colorToken: "coral",
                items: [
                    WorkoutTemplateItem(equipmentKey: "eq-chest-press-machine", equipmentName: "坐姿推胸机", categoryKey: "cat-chest", targetSets: 4, defaultReps: 10),
                    WorkoutTemplateItem(equipmentKey: "eq-smith-incline", equipmentName: "史密斯上斜卧推", categoryKey: "cat-chest", targetSets: 4, defaultReps: 10),
                    WorkoutTemplateItem(equipmentKey: "eq-pec-deck", equipmentName: "蝴蝶机夹胸", categoryKey: "cat-chest", targetSets: 3, defaultReps: 12),
                    WorkoutTemplateItem(equipmentKey: "eq-cable-tricep-pushdown", equipmentName: "龙门架绳索下压", categoryKey: "cat-arms", targetSets: 3, defaultReps: 12)
                ],
                sortOrder: 0,
                isPreset: true
            ),
            WorkoutTemplate(
                remoteKey: "tpl-preset-pull",
                name: "背 + 二头",
                subtitle: "高位下拉 · 划船 · 弯举",
                symbolName: "figure.rowing",
                colorToken: "teal",
                items: [
                    WorkoutTemplateItem(equipmentKey: "eq-lat-pulldown", equipmentName: "高位下拉机", categoryKey: "cat-back", targetSets: 4, defaultReps: 10),
                    WorkoutTemplateItem(equipmentKey: "eq-seated-cable-row", equipmentName: "坐姿绳索划船机", categoryKey: "cat-back", targetSets: 4, defaultReps: 10),
                    WorkoutTemplateItem(equipmentKey: "eq-chest-supported-row", equipmentName: "俯身靠胸划船机", categoryKey: "cat-back", targetSets: 3, defaultReps: 12),
                    WorkoutTemplateItem(equipmentKey: "eq-preacher-curl-machine", equipmentName: "牧师凳弯举机", categoryKey: "cat-arms", targetSets: 3, defaultReps: 12)
                ],
                sortOrder: 1,
                isPreset: true
            ),
            WorkoutTemplate(
                remoteKey: "tpl-preset-legs",
                name: "下肢练腿",
                subtitle: "倒蹬 · 哈克 · 腿屈伸 · 弯举",
                symbolName: "figure.step.training",
                colorToken: "indigo",
                items: [
                    WorkoutTemplateItem(equipmentKey: "eq-leg-press", equipmentName: "倒蹬机", categoryKey: "cat-legs", targetSets: 4, defaultReps: 10),
                    WorkoutTemplateItem(equipmentKey: "eq-hack-squat", equipmentName: "哈克深蹲机", categoryKey: "cat-legs", targetSets: 4, defaultReps: 10),
                    WorkoutTemplateItem(equipmentKey: "eq-leg-extension", equipmentName: "坐姿腿屈伸机", categoryKey: "cat-legs", targetSets: 3, defaultReps: 12),
                    WorkoutTemplateItem(equipmentKey: "eq-leg-curl", equipmentName: "俯卧/坐姿腿弯举机", categoryKey: "cat-legs", targetSets: 3, defaultReps: 12)
                ],
                sortOrder: 2,
                isPreset: true
            ),
            WorkoutTemplate(
                remoteKey: "tpl-preset-shoulders",
                name: "肩 + 核心",
                subtitle: "推肩 · 侧平举 · 反飞鸟 · 卷腹",
                symbolName: "figure.arms.open",
                colorToken: "amber",
                items: [
                    WorkoutTemplateItem(equipmentKey: "eq-shoulder-press-machine", equipmentName: "坐姿推肩机", categoryKey: "cat-shoulders", targetSets: 4, defaultReps: 10),
                    WorkoutTemplateItem(equipmentKey: "eq-lateral-raise-machine", equipmentName: "器械侧平举机", categoryKey: "cat-shoulders", targetSets: 4, defaultReps: 15),
                    WorkoutTemplateItem(equipmentKey: "eq-rear-delt-fly", equipmentName: "蝴蝶机反向飞鸟", categoryKey: "cat-shoulders", targetSets: 3, defaultReps: 15),
                    WorkoutTemplateItem(equipmentKey: "eq-ab-crunch-machine", equipmentName: "坐姿卷腹机", categoryKey: "cat-core", targetSets: 3, defaultReps: 15)
                ],
                sortOrder: 3,
                isPreset: true
            ),
            WorkoutTemplate(
                remoteKey: "tpl-preset-cardio",
                name: "减脂有氧",
                subtitle: "爬坡走 30 分钟 · 拉伸放松",
                symbolName: "figure.run",
                colorToken: "sky",
                items: [
                    WorkoutTemplateItem(equipmentKey: "eq-treadmill", equipmentName: "跑步机", categoryKey: "cat-cardio", phaseRaw: WorkoutPhase.cardio.rawValue, targetSets: 1, defaultReps: 1, defaultWeight: 30, defaultUnit: "min"),
                    WorkoutTemplateItem(equipmentKey: "eq-stairmaster", equipmentName: "爬楼机", categoryKey: "cat-cardio", phaseRaw: WorkoutPhase.cardio.rawValue, targetSets: 1, defaultReps: 1, defaultWeight: 15, defaultUnit: "min")
                ],
                sortOrder: 4,
                isPreset: true
            )
        ]

        var insertedAny = false
        // Only seed full starter set on fresh installs (or if user emptied all templates)
        let seededV1Key = "nornir.templates.seededV1"
        let seededBeginnerV2Key = "nornir.templates.beginnerV2"

        if !UserDefaults.standard.bool(forKey: seededV1Key) || existing.isEmpty {
            for tpl in presets where !existingKeys.contains(tpl.remoteKey) {
                context.insert(tpl)
                insertedAny = true
            }
            UserDefaults.standard.set(true, forKey: seededV1Key)
            UserDefaults.standard.set(true, forKey: seededBeginnerV2Key)
        } else if !UserDefaults.standard.bool(forKey: seededBeginnerV2Key) {
            // Add beginner-friendly full-body starter once for existing users without resurrecting deleted templates
            if !existingKeys.contains(beginnerTemplate.remoteKey) {
                context.insert(beginnerTemplate)
                insertedAny = true
            }
            UserDefaults.standard.set(true, forKey: seededBeginnerV2Key)
        }

        if insertedAny {
            try? context.save()
        }
    }
}

// MARK: - Workout Analytics (1RM, Weekly Muscle Heatmap, Exercise Trend)

struct MuscleRegionLoad: Identifiable, Hashable, Sendable {
    let categoryKey: String
    let title: String
    let setsCount: Int
    let totalVolume: Double
    /// 0.0 (untrained) ... 1.0 (peak weekly volume ~12+ sets)
    let intensity: Double
    let colorToken: String

    var id: String { categoryKey }

    var statusLabel: String {
        switch setsCount {
        case 0: return "未练"
        case 1...3: return "轻度"
        case 4...8: return "适中"
        case 9...14: return "充血"
        default: return "高容量"
        }
    }
}

struct ExerciseProgressPoint: Identifiable, Hashable, Sendable {
    let id: String
    let dayKey: String
    let date: Date
    let maxWeight: Double
    let estimated1RM: Double
    let totalVolume: Double
    let setCount: Int
    let bestSetLabel: String
}

enum WorkoutAnalytics {
    /// Epley formula for estimated 1-rep max.
    static func estimated1RM(weight: Double, reps: Int) -> Double {
        guard weight > 0, reps > 0 else { return 0 }
        if reps == 1 { return weight }
        let raw = weight * (1.0 + Double(reps) / 30.0)
        return (raw * 10.0).rounded() / 10.0
    }

    static let anatomicalRegions: [(key: String, title: String, colorToken: String)] = [
        ("cat-chest", "胸", "coral"),
        ("cat-back", "背", "teal"),
        ("cat-shoulders", "肩", "amber"),
        ("cat-arms", "臂", "purple"),
        ("cat-core", "核心", "mint"),
        ("cat-legs", "腿臀", "indigo")
    ]

    /// Computes training load per anatomical muscle group over the natural calendar week (Mon 00:00 -> next Mon 00:00)
    /// containing `referenceDate`. Aligns 1:1 with the Weekly Plan strip.
    static func calendarWeekMuscleLoad(
        logs: [WorkoutSetLog],
        referenceDate: Date = Date()
    ) -> [MuscleRegionLoad] {
        var cal = Calendar.current
        cal.firstWeekday = 2
        let weekStart = DayKeyFormatter.weekStartDate(for: referenceDate)
        let weekEnd = cal.date(byAdding: .day, value: 7, to: weekStart) ?? referenceDate

        let weekStrength = logs.filter {
            $0.phase == .strength && $0.performedAt >= weekStart && $0.performedAt < weekEnd
        }

        return anatomicalRegions.map { region in
            let matching = weekStrength.filter { $0.categoryKeySnapshot == region.key }
            let sets = matching.count
            let volume = matching.reduce(0.0) { $0 + $1.volumeInKg }
            let intensity = min(1.0, Double(sets) / 12.0)
            return MuscleRegionLoad(
                categoryKey: region.key,
                title: region.title,
                setsCount: sets,
                totalVolume: volume,
                intensity: intensity,
                colorToken: region.colorToken
            )
        }
    }

    /// Computes training load per anatomical muscle group over the rolling 7-day window ending on `referenceDate`.
    static func weeklyMuscleLoad(
        logs: [WorkoutSetLog],
        referenceDate: Date = Date()
    ) -> [MuscleRegionLoad] {
        var cal = Calendar.current
        cal.firstWeekday = 2
        let endOfRef = cal.date(byAdding: .day, value: 1, to: cal.startOfDay(for: referenceDate)) ?? referenceDate
        let startOfWindow = cal.date(byAdding: .day, value: -6, to: cal.startOfDay(for: referenceDate)) ?? referenceDate

        let recentStrength = logs.filter {
            $0.phase == .strength && $0.performedAt >= startOfWindow && $0.performedAt < endOfRef
        }

        return anatomicalRegions.map { region in
            let matching = recentStrength.filter { $0.categoryKeySnapshot == region.key }
            let sets = matching.count
            let volume = matching.reduce(0.0) { $0 + $1.volumeInKg }
            // 12 sets/week maps to 1.0 full heat intensity
            let intensity = min(1.0, Double(sets) / 12.0)
            return MuscleRegionLoad(
                categoryKey: region.key,
                title: region.title,
                setsCount: sets,
                totalVolume: volume,
                intensity: intensity,
                colorToken: region.colorToken
            )
        }
    }

    /// Chronological per-day progression for a specific equipment (max weight, est. 1RM, total volume).
    static func exerciseProgression(
        logs: [WorkoutSetLog],
        equipmentKey: String
    ) -> [ExerciseProgressPoint] {
        let matching = logs.filter { $0.equipmentKey == equipmentKey && $0.phase == .strength }
        var byDay: [String: [WorkoutSetLog]] = [:]
        for log in matching {
            byDay[log.dayKey, default: []].append(log)
        }

        return byDay.keys.sorted().compactMap { dk -> ExerciseProgressPoint? in
            guard let dayLogs = byDay[dk], let first = dayLogs.first else { return nil }
            let maxWeight = dayLogs.map(\.weight).max() ?? 0
            let best1RM = dayLogs.map { estimated1RM(weight: $0.weight, reps: $0.reps) }.max() ?? 0
            let volume = dayLogs.reduce(0.0) { $0 + max(0, $1.weight) * Double(max(1, $1.reps)) }
            let bestSet = dayLogs.max { lhs, rhs in
                if lhs.weight != rhs.weight { return lhs.weight < rhs.weight }
                return lhs.reps < rhs.reps
            }
            let date = DayKeyFormatter.date(from: dk) ?? first.performedAt
            return ExerciseProgressPoint(
                id: dk,
                dayKey: dk,
                date: date,
                maxWeight: maxWeight,
                estimated1RM: best1RM,
                totalVolume: volume,
                setCount: dayLogs.count,
                bestSetLabel: bestSet?.formattedSummary ?? ""
            )
        }
    }
}
