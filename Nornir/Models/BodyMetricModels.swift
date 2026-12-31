import Foundation
import SwiftData

enum BodySex: String, CaseIterable, Identifiable, Codable, Sendable {
    case male = "male"
    case female = "female"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .male: return "男生"
        case .female: return "女生"
        }
    }
}

enum BodyFatEstimationMethod: String, CaseIterable, Identifiable, Codable, Sendable {
    case manual = "manual"
    case aiPhoto = "aiPhoto"
    case visualMatch = "visualMatch"
    case navyFormula = "navyFormula"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .manual: return "手动记录"
        case .aiPhoto: return "AI 拍照估脂"
        case .visualMatch: return "对照图估算"
        case .navyFormula: return "围度公式"
        }
    }

    var badgeText: String {
        switch self {
        case .manual: return "手动"
        case .aiPhoto: return "AI 拍照"
        case .visualMatch: return "对照图"
        case .navyFormula: return "围度法"
        }
    }

    var symbolName: String {
        switch self {
        case .manual: return "pencil"
        case .aiPhoto: return "camera.viewfinder"
        case .visualMatch: return "square.grid.3x3"
        case .navyFormula: return "ruler"
        }
    }
}

/// One tier in the 9-level visual body fat reference chart (modeled on standard fitness torso comparison charts).
struct BodyFatTier: Identifiable, Hashable, Sendable {
    let index: Int
    let rangeLabel: String
    let low: Double
    let high: Double
    let title: String
    let subtitle: String
    let visualTraits: String
    let colorToken: String
    /// 0.0 (leanest) -> 1.0 (highest abdominal fat) used by vector torso illustration.
    let waistFullness: Double
    /// 1.0 (sharp abs definition) -> 0.0 (no visible muscle lines) used by vector torso illustration.
    let absDefinition: Double

    var id: Int { index }

    var midpoint: Double {
        ((low + high) / 2.0 * 10.0).rounded() / 10.0
    }
}

/// Time-series point used for body weight / body fat line charts and 7-day trend smoothing.
struct BodyTrendPoint: Identifiable, Hashable, Sendable {
    let id: String
    let date: Date
    let dayKey: String
    let value: Double
    let movingAverage: Double
}

@Model
final class BodyMetricRecord {
    var id: UUID = UUID()
    var recordedAt: Date = Date()
    var dayKey: String = ""
    var weightKg: Double = 0
    var bodyFatPercent: Double = 0
    var bodyFatRangeLabel: String = ""
    var bodyFatTierTitle: String = ""
    var estimationMethodRaw: String = BodyFatEstimationMethod.manual.rawValue
    var visualObservations: String = ""
    var note: String = ""
    var heightCm: Double = 0
    var waistCm: Double = 0
    var neckCm: Double = 0
    var hipCm: Double = 0
    var syncedToHealthKit: Bool = false

    @Attribute(.externalStorage)
    var photoData: Data? = nil

    init(
        id: UUID = UUID(),
        recordedAt: Date = Date(),
        weightKg: Double = 0,
        bodyFatPercent: Double = 0,
        bodyFatRangeLabel: String = "",
        bodyFatTierTitle: String = "",
        estimationMethod: BodyFatEstimationMethod = .manual,
        visualObservations: String = "",
        note: String = "",
        heightCm: Double = 0,
        waistCm: Double = 0,
        neckCm: Double = 0,
        hipCm: Double = 0,
        syncedToHealthKit: Bool = false,
        photoData: Data? = nil
    ) {
        self.id = id
        self.recordedAt = recordedAt
        self.dayKey = DayKeyFormatter.dayKey(for: recordedAt)
        self.weightKg = max(0, weightKg)
        self.bodyFatPercent = max(0, bodyFatPercent)
        self.bodyFatRangeLabel = bodyFatRangeLabel
        self.bodyFatTierTitle = bodyFatTierTitle
        self.estimationMethodRaw = estimationMethod.rawValue
        self.visualObservations = visualObservations
        self.note = note
        self.heightCm = max(0, heightCm)
        self.waistCm = max(0, waistCm)
        self.neckCm = max(0, neckCm)
        self.hipCm = max(0, hipCm)
        self.syncedToHealthKit = syncedToHealthKit
        self.photoData = photoData
    }

    var estimationMethod: BodyFatEstimationMethod {
        get { BodyFatEstimationMethod(rawValue: estimationMethodRaw) ?? .manual }
        set { estimationMethodRaw = newValue.rawValue }
    }

    var hasWeight: Bool { weightKg > 0 }
    var hasBodyFat: Bool { bodyFatPercent > 0 }

    func displayWeight(unit: String) -> Double {
        unit == "jin" ? weightKg * 2.0 : weightKg
    }

    static func formatValue(_ value: Double) -> String {
        value.formatted(.number.grouping(.never).precision(.fractionLength(1...2)))
    }

    func formattedWeight(unit: String) -> String {
        guard weightKg > 0 else { return "—" }
        let val = displayWeight(unit: unit)
        let suffix = unit == "jin" ? "斤" : "kg"
        return Self.formatValue(val) + " " + suffix
    }

    var formattedBodyFat: String {
        guard bodyFatPercent > 0 else { return "—" }
        return String(format: "%.1f%%", bodyFatPercent)
    }
}

enum BodyCompositionAdvisor {
    static let maleTiers: [BodyFatTier] = [
        BodyFatTier(
            index: 0,
            rangeLabel: "7%~10%",
            low: 7,
            high: 10,
            title: "腹肌线条清晰",
            subtitle: "竞技 / 极低体脂",
            visualTraits: "六块腹肌分块锐利、皮下脂肪极薄、人鱼线与前锯肌清晰可见。",
            colorToken: "teal",
            waistFullness: 0.05,
            absDefinition: 1.0
        ),
        BodyFatTier(
            index: 1,
            rangeLabel: "10%~12%",
            low: 10,
            high: 12,
            title: "肌肉轮廓突出",
            subtitle: "健美精干",
            visualTraits: "腹肌清晰、肌肉分离度好、腰腹紧致，常见于长期系统撸铁状态。",
            colorToken: "mint",
            waistFullness: 0.14,
            absDefinition: 0.86
        ),
        BodyFatTier(
            index: 2,
            rangeLabel: "13%~15%",
            low: 13,
            high: 15,
            title: "马甲线明显",
            subtitle: "运动精实",
            visualTraits: "上腹线条明显、腹部平坦紧实、收紧核心即可清晰看见腹肌轮廓。",
            colorToken: "mint",
            waistFullness: 0.24,
            absDefinition: 0.68
        ),
        BodyFatTier(
            index: 3,
            rangeLabel: "16%~18%",
            low: 16,
            high: 18,
            title: "健康理想状态",
            subtitle: "匀称健康",
            visualTraits: "腹部整体平整，放松时线条较柔和，发力时可见浅轮廓，日常最易维持。",
            colorToken: "sky",
            waistFullness: 0.36,
            absDefinition: 0.45
        ),
        BodyFatTier(
            index: 4,
            rangeLabel: "19%~21%",
            low: 19,
            high: 21,
            title: "健康，线条不明显",
            subtitle: "标准大众体型",
            visualTraits: "腹肌轮廓被薄层脂肪覆盖，站姿无明显肚腩，整体健康但线条偏柔和。",
            colorToken: "indigo",
            waistFullness: 0.48,
            absDefinition: 0.24
        ),
        BodyFatTier(
            index: 5,
            rangeLabel: "22%~24%",
            low: 22,
            high: 24,
            title: "腰腹部轻度赘肉",
            subtitle: "微胖临界",
            visualTraits: "肚脐周围与侧腰有轻度脂肪堆积，坐姿出现轻微褶皱，开始适合温和减脂。",
            colorToken: "amber",
            waistFullness: 0.62,
            absDefinition: 0.10
        ),
        BodyFatTier(
            index: 6,
            rangeLabel: "25%~27%",
            low: 25,
            high: 27,
            title: "穿衣服还能遮住",
            subtitle: "中度偏高",
            visualTraits: "下腹明显微凸、腰线变模糊，穿宽松 T 恤不易看出，脱衣后腹部圆润。",
            colorToken: "amber",
            waistFullness: 0.76,
            absDefinition: 0.03
        ),
        BodyFatTier(
            index: 7,
            rangeLabel: "28%~35%",
            low: 28,
            high: 35,
            title: "腰腹部赘肉明显",
            subtitle: "偏胖需关注",
            visualTraits: "腹部前凸明显、侧腰脂肪厚，建议配合热量缺口与力量 + 有氧稳步减脂。",
            colorToken: "coral",
            waistFullness: 0.89,
            absDefinition: 0.0
        ),
        BodyFatTier(
            index: 8,
            rangeLabel: "40%+",
            low: 36,
            high: 45,
            title: "健康风险很高",
            subtitle: "腹型肥胖警戒",
            visualTraits: "腰腹与内脏脂肪负担显著偏高，建议循序渐进饮食控制与低冲击有氧起步。",
            colorToken: "coral",
            waistFullness: 1.0,
            absDefinition: 0.0
        )
    ]

    static let femaleTiers: [BodyFatTier] = [
        BodyFatTier(
            index: 0,
            rangeLabel: "14%~16%",
            low: 14,
            high: 16,
            title: "竞赛级极低体脂",
            subtitle: "肌肉分离极清晰",
            visualTraits: "腹肌块状与肩臂线条极为清晰，接近女性生理必需脂肪下限。",
            colorToken: "teal",
            waistFullness: 0.06,
            absDefinition: 0.96
        ),
        BodyFatTier(
            index: 1,
            rangeLabel: "17%~19%",
            low: 17,
            high: 19,
            title: "清晰川字马甲线",
            subtitle: "高强度运动体型",
            visualTraits: "腹部平坦且川字马甲线清晰，四肢紧致修长，运动表现出色。",
            colorToken: "mint",
            waistFullness: 0.16,
            absDefinition: 0.82
        ),
        BodyFatTier(
            index: 2,
            rangeLabel: "20%~22%",
            low: 20,
            high: 22,
            title: "健康紧致理想",
            subtitle: "紧致轻盈",
            visualTraits: "腰腹紧实平坦、隐约可见马甲线轮廓，兼具女性柔和曲线与健康活力。",
            colorToken: "mint",
            waistFullness: 0.27,
            absDefinition: 0.60
        ),
        BodyFatTier(
            index: 3,
            rangeLabel: "23%~25%",
            low: 23,
            high: 25,
            title: "标准健康状态",
            subtitle: "最舒适健康区间",
            visualTraits: "腹部平整柔和、曲线自然匀称，生理节律与日常状态最容易维持。",
            colorToken: "sky",
            waistFullness: 0.38,
            absDefinition: 0.36
        ),
        BodyFatTier(
            index: 4,
            rangeLabel: "26%~28%",
            low: 26,
            high: 28,
            title: "匀称柔和体型",
            subtitle: "健康略丰润",
            visualTraits: "腰腹有一层柔和皮下脂肪，整体比例协调健康，肌肉线条不突出。",
            colorToken: "indigo",
            waistFullness: 0.50,
            absDefinition: 0.18
        ),
        BodyFatTier(
            index: 5,
            rangeLabel: "29%~31%",
            low: 29,
            high: 31,
            title: "腰腹轻度赘肉",
            subtitle: "轻微囤积",
            visualTraits: "下腹与侧腰触感偏软，坐姿可见小腹微褶，适合增加抗阻与日常步数。",
            colorToken: "amber",
            waistFullness: 0.64,
            absDefinition: 0.08
        ),
        BodyFatTier(
            index: 6,
            rangeLabel: "32%~35%",
            low: 32,
            high: 35,
            title: "穿衣服还能修饰",
            subtitle: "中度偏高",
            visualTraits: "小腹圆润感较明显，腰臀过渡变缓，合身衣物可修饰轮廓。",
            colorToken: "amber",
            waistFullness: 0.77,
            absDefinition: 0.02
        ),
        BodyFatTier(
            index: 7,
            rangeLabel: "36%~40%",
            low: 36,
            high: 40,
            title: "腰腹脂肪较明显",
            subtitle: "建议科学减脂",
            visualTraits: "腰腹部及上臂大腿脂肪堆积较多，建议规律力量训练 + 适度热量缺口。",
            colorToken: "coral",
            waistFullness: 0.90,
            absDefinition: 0.0
        ),
        BodyFatTier(
            index: 8,
            rangeLabel: "41%+",
            low: 41,
            high: 50,
            title: "健康风险偏高",
            subtitle: "建议关注代谢健康",
            visualTraits: "体脂比例明显超标，建议温和饮食调整并结合快走、椭圆机等低冲击有氧。",
            colorToken: "coral",
            waistFullness: 1.0,
            absDefinition: 0.0
        )
    ]

    static func tiers(for sex: BodySex) -> [BodyFatTier] {
        sex == .male ? maleTiers : femaleTiers
    }

    static func matchedTier(for percent: Double, sex: BodySex) -> BodyFatTier {
        let list = tiers(for: sex)
        guard percent > 0 else { return list[3] }
        if let exact = list.first(where: { percent >= $0.low && percent <= $0.high }) {
            return exact
        }
        if percent < list[0].low {
            return list[0]
        }
        return list.min(by: { abs($0.midpoint - percent) < abs($1.midpoint - percent) }) ?? list[list.count - 1]
    }

    /// US Navy circumference method — 100% on-device mathematical body fat estimation (zero API key required).
    static func navyBodyFatPercent(
        sex: BodySex,
        heightCm: Double,
        neckCm: Double,
        waistCm: Double,
        hipCm: Double = 0
    ) -> Double? {
        guard heightCm >= 100, heightCm <= 240, neckCm >= 20, neckCm <= 70, waistCm >= 40, waistCm <= 200 else {
            return nil
        }
        let raw: Double
        switch sex {
        case .male:
            let diff = waistCm - neckCm
            guard diff > 5 else { return nil }
            let denom = 1.0324 - 0.19077 * log10(diff) + 0.15456 * log10(heightCm)
            guard denom > 0 else { return nil }
            raw = 495.0 / denom - 450.0
        case .female:
            guard hipCm >= 50, hipCm <= 220 else { return nil }
            let diff = waistCm + hipCm - neckCm
            guard diff > 10 else { return nil }
            let denom = 1.29579 - 0.35004 * log10(diff) + 0.22100 * log10(heightCm)
            guard denom > 0 else { return nil }
            raw = 495.0 / denom - 450.0
        }
        guard raw.isFinite else { return nil }
        let clamped = min(55.0, max(4.0, raw))
        return (clamped * 10.0).rounded() / 10.0
    }

    static func bmi(weightKg: Double, heightCm: Double) -> Double? {
        guard weightKg > 0, heightCm >= 100 else { return nil }
        let h = heightCm / 100.0
        let val = weightKg / (h * h)
        return (val * 10.0).rounded() / 10.0
    }

    static func bmiStatusText(for bmi: Double) -> String {
        switch bmi {
        case ..<18.5: return "偏瘦"
        case 18.5..<24.0: return "正常"
        case 24.0..<28.0: return "偏重"
        default: return "偏高"
        }
    }

    /// Aggregates daily latest values and computes a rolling N-day moving average (inspired by openScale / Happy Scale).
    static func buildTrendPoints(
        records: [BodyMetricRecord],
        extractValue: (BodyMetricRecord) -> Double?,
        windowDays: Int = 7
    ) -> [BodyTrendPoint] {
        // Keep the latest record per dayKey so multiple check-ins on the same day don't clutter the chart.
        var latestByDay: [String: (date: Date, value: Double)] = [:]
        for record in records {
            guard let val = extractValue(record), val > 0 else { continue }
            if let existing = latestByDay[record.dayKey] {
                if record.recordedAt > existing.date {
                    latestByDay[record.dayKey] = (record.recordedAt, val)
                }
            } else {
                latestByDay[record.dayKey] = (record.recordedAt, val)
            }
        }

        let sorted = latestByDay
            .map { (dayKey: $0.key, date: $0.value.date, value: $0.value.value) }
            .sorted { $0.dayKey < $1.dayKey }

        let windowSeconds = Double(max(1, windowDays)) * 86_400.0
        return sorted.enumerated().map { idx, entry in
            let cutoff = entry.date.addingTimeInterval(-windowSeconds)
            let slice = sorted[0...idx].filter { $0.date >= cutoff }
            let avg = slice.isEmpty
                ? entry.value
                : slice.reduce(0.0) { $0 + $1.value } / Double(slice.count)
            let roundedAvg = (avg * 100.0).rounded() / 100.0
            return BodyTrendPoint(
                id: entry.dayKey,
                date: entry.date,
                dayKey: entry.dayKey,
                value: entry.value,
                movingAverage: roundedAvg
            )
        }
    }
}
