import Foundation
import SwiftData

enum MealType: String, CaseIterable, Codable, Identifiable, Sendable {
    case breakfast
    case lunch
    case dinner
    case snack

    var id: String { rawValue }

    var title: String {
        switch self {
        case .breakfast: return L10n.t("早餐")
        case .lunch: return L10n.t("午餐")
        case .dinner: return L10n.t("晚餐")
        case .snack: return L10n.t("加餐")
        }
    }

    var symbolName: String {
        switch self {
        case .breakfast: return "sunrise.fill"
        case .lunch: return "sun.max.fill"
        case .dinner: return "moon.stars.fill"
        case .snack: return "cup.and.saucer.fill"
        }
    }

    static func suggested(for date: Date = Date()) -> MealType {
        let hour = Calendar.current.component(.hour, from: date)
        switch hour {
        case 5..<10: return .breakfast
        case 10..<15: return .lunch
        case 17..<22: return .dinner
        default: return .snack
        }
    }
}

enum MealAnalysisStatus: String, Codable, Sendable {
    case pending
    case completed
    case failed
    case manual
}

struct MealFoodItem: Codable, Hashable, Identifiable, Sendable {
    var id: UUID = UUID()
    var name: String
    var estimatedGrams: Int
    var calories: Double
    var proteinGrams: Double
    var carbsGrams: Double
    var fatGrams: Double

    enum CodingKeys: String, CodingKey {
        case id, name, estimatedGrams, calories, proteinGrams, carbsGrams, fatGrams
    }

    init(
        id: UUID = UUID(),
        name: String,
        estimatedGrams: Int = 100,
        calories: Double,
        proteinGrams: Double = 0,
        carbsGrams: Double = 0,
        fatGrams: Double = 0
    ) {
        self.id = id
        self.name = name
        self.estimatedGrams = estimatedGrams
        self.calories = calories
        self.proteinGrams = proteinGrams
        self.carbsGrams = carbsGrams
        self.fatGrams = fatGrams
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = (try? c.decode(UUID.self, forKey: .id)) ?? UUID()
        self.name = (try? c.decode(String.self, forKey: .name)) ?? "未知食物"
        self.estimatedGrams = (try? c.decode(Int.self, forKey: .estimatedGrams)) ?? 100
        self.calories = (try? c.decode(Double.self, forKey: .calories)) ?? 0
        self.proteinGrams = (try? c.decode(Double.self, forKey: .proteinGrams)) ?? 0
        self.carbsGrams = (try? c.decode(Double.self, forKey: .carbsGrams)) ?? 0
        self.fatGrams = (try? c.decode(Double.self, forKey: .fatGrams)) ?? 0
    }
}

@Model
final class MealRecord {
    var id: UUID = UUID()
    var occurredAt: Date = Date()
    var dayKey: String = ""
    var mealTypeRaw: String = MealType.lunch.rawValue
    var title: String = ""
    var statusRaw: String = MealAnalysisStatus.completed.rawValue
    var baseCalories: Double = 0
    var baseProtein: Double = 0
    var baseCarbs: Double = 0
    var baseFat: Double = 0
    var portionMultiplier: Double = 1.0
    var itemsJSON: String = "[]"
    var aiSummary: String = ""
    var confidenceNote: String = ""
    var barcode: String = ""
    var syncedToHealthKit: Bool = false
    @Attribute(.externalStorage) var photoData: Data?

    init(
        id: UUID = UUID(),
        occurredAt: Date = Date(),
        mealType: MealType = .suggested(),
        title: String,
        status: MealAnalysisStatus = .completed,
        baseCalories: Double = 0,
        baseProtein: Double = 0,
        baseCarbs: Double = 0,
        baseFat: Double = 0,
        portionMultiplier: Double = 1.0,
        items: [MealFoodItem] = [],
        aiSummary: String = "",
        confidenceNote: String = "",
        barcode: String = "",
        photoData: Data? = nil
    ) {
        self.id = id
        self.occurredAt = occurredAt
        self.dayKey = DayKeyFormatter.dayKey(for: occurredAt)
        self.mealTypeRaw = mealType.rawValue
        self.title = title
        self.statusRaw = status.rawValue
        self.baseCalories = baseCalories
        self.baseProtein = baseProtein
        self.baseCarbs = baseCarbs
        self.baseFat = baseFat
        self.portionMultiplier = portionMultiplier
        self.itemsJSON = Self.encodeItems(items)
        self.aiSummary = aiSummary
        self.confidenceNote = confidenceNote
        self.barcode = barcode
        self.photoData = photoData
    }

    var mealType: MealType {
        get { MealType(rawValue: mealTypeRaw) ?? .lunch }
        set { mealTypeRaw = newValue.rawValue }
    }

    var status: MealAnalysisStatus {
        get { MealAnalysisStatus(rawValue: statusRaw) ?? .completed }
        set { statusRaw = newValue.rawValue }
    }

    var effectiveCalories: Double { baseCalories * portionMultiplier }
    var effectiveProtein: Double { baseProtein * portionMultiplier }
    var effectiveCarbs: Double { baseCarbs * portionMultiplier }
    var effectiveFat: Double { baseFat * portionMultiplier }

    var items: [MealFoodItem] {
        get {
            guard let data = itemsJSON.data(using: .utf8),
                  let decoded = try? JSONDecoder().decode([MealFoodItem].self, from: data) else {
                return []
            }
            return decoded
        }
        set {
            itemsJSON = Self.encodeItems(newValue)
            recalculateTotalsFromItems(newValue)
        }
    }

    func recalculateTotalsFromItems(_ newItems: [MealFoodItem]) {
        guard !newItems.isEmpty else { return }
        baseCalories = newItems.reduce(0) { $0 + $1.calories }
        baseProtein = newItems.reduce(0) { $0 + $1.proteinGrams }
        baseCarbs = newItems.reduce(0) { $0 + $1.carbsGrams }
        baseFat = newItems.reduce(0) { $0 + $1.fatGrams }
    }

    private static func encodeItems(_ items: [MealFoodItem]) -> String {
        guard let data = try? JSONEncoder().encode(items),
              let json = String(data: data, encoding: .utf8) else {
            return "[]"
        }
        return json
    }
}
