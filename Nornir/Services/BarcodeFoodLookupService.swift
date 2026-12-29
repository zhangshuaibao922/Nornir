import Foundation

enum BarcodeLookupSource: Sendable {
    case localHistory
    case openFoodFacts
}

struct BarcodeFoodProduct: Sendable {
    let barcode: String
    let name: String
    let calories: Double
    let proteinGrams: Double
    let carbsGrams: Double
    let fatGrams: Double
    let basisLabel: String
    let source: BarcodeLookupSource
}

enum BarcodeLookupOutcome: Sendable {
    case found(BarcodeFoodProduct)
    case notFound(String)
    case networkError(String, String)
}

struct LabelNutritionTotals: Sendable, Equatable {
    let calories: Double
    let proteinGrams: Double
    let carbsGrams: Double
    let fatGrams: Double
}

/// Honest, zero-hallucination barcode nutrition lookup:
/// 1. Local saved meal history matching the exact barcode.
/// 2. Open Food Facts public v2 API (free, no API key, no developer server).
/// 3. Returns `.notFound` when absent — NEVER fabricates placeholder calories or macros.
enum BarcodeFoodLookupService {
    private static let kjPerKcal: Double = 4.184

    static func lookup(
        rawBarcode: String,
        localMatch: (title: String, calories: Double, protein: Double, carbs: Double, fat: Double)?
    ) async -> BarcodeLookupOutcome {
        let code = rawBarcode.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !code.isEmpty else { return .notFound("") }

        // Tier 1: Local user history for this exact barcode
        if let local = localMatch,
           !local.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
           !local.title.hasPrefix("包装食品 (") {
            NornirLogStore.shared.info(.ai, "条码本地历史命中 barcode=\(code) title=\(local.title)")
            return .found(
                BarcodeFoodProduct(
                    barcode: code,
                    name: local.title,
                    calories: local.calories,
                    proteinGrams: local.protein,
                    carbsGrams: local.carbs,
                    fatGrams: local.fat,
                    basisLabel: "已从你上次保存的同条码记录自动填充",
                    source: .localHistory
                )
            )
        }

        // Tier 2: Open Food Facts public API v2
        guard let encoded = code.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed),
              let url = URL(string: "https://world.openfoodfacts.org/api/v2/product/\(encoded).json?fields=product_name,product_name_zh,brands,quantity,serving_size,nutriments") else {
            return .notFound(code)
        }

        var request = URLRequest(url: url)
        request.timeoutInterval = 10
        request.setValue("Nornir-iOS/1.0 (https://nornir.app)", forHTTPHeaderField: "User-Agent")

        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            if let http = response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                if http.statusCode == 404 { return .notFound(code) }
                return .networkError(code, "公共条码库暂不可用（HTTP \(http.statusCode)）")
            }
            if let product = parseOpenFoodFactsResponse(barcode: code, data: data) {
                NornirLogStore.shared.info(.ai, "条码 OpenFoodFacts 命中 barcode=\(code) title=\(product.name)")
                return .found(product)
            } else {
                NornirLogStore.shared.info(.ai, "条码 OpenFoodFacts 未收录 barcode=\(code)")
                return .notFound(code)
            }
        } catch {
            NornirLogStore.shared.log(.warning, category: .ai, "条码查询网络异常 barcode=\(code) err=\(error.localizedDescription)")
            return .networkError(code, "无法连接公共条码库，请检查网络或直接对照营养成分表填写")
        }
    }

    static func parseOpenFoodFactsResponse(barcode: String, data: Data) -> BarcodeFoodProduct? {
        guard let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let status = root["status"] as? Int, status == 1,
              let product = root["product"] as? [String: Any],
              let nutriments = product["nutriments"] as? [String: Any] else {
            return nil
        }

        let nameZh = (product["product_name_zh"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let nameRaw = (product["product_name"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let brand = ((product["brands"] as? String) ?? "")
            .split(separator: ",")
            .first
            .map { String($0).trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
        let quantity = (product["quantity"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let servingSize = (product["serving_size"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""

        let baseName = nameZh.isEmpty ? nameRaw : nameZh
        guard !baseName.isEmpty else { return nil }

        var parts: [String] = []
        if !brand.isEmpty && !baseName.localizedCaseInsensitiveContains(brand) {
            parts.append(brand)
        }
        parts.append(baseName)
        var fullName = parts.joined(separator: " ")
        if !quantity.isEmpty && !baseName.localizedCaseInsensitiveContains(quantity) {
            fullName += " (\(quantity))"
        }

        let servingKcal = kcal(in: nutriments, suffix: "_serving")
        let per100Kcal = kcal(in: nutriments, suffix: "_100g")
        let useServing = servingKcal != nil
        let suffix = useServing ? "_serving" : "_100g"

        let kcalVal = (useServing ? servingKcal : per100Kcal) ?? kcal(in: nutriments, suffix: "")
        let protein = number(in: nutriments, key: "proteins\(suffix)") ?? number(in: nutriments, key: "proteins")
        let carbs = number(in: nutriments, key: "carbohydrates\(suffix)") ?? number(in: nutriments, key: "carbohydrates")
        let fat = number(in: nutriments, key: "fat\(suffix)") ?? number(in: nutriments, key: "fat")

        guard kcalVal != nil || protein != nil || carbs != nil || fat != nil else {
            return nil
        }

        let basisLabel: String
        if useServing {
            basisLabel = servingSize.isEmpty
                ? "数据来源：Open Food Facts · 按每份"
                : "数据来源：Open Food Facts · 按每份（\(servingSize)）"
        } else {
            basisLabel = "数据来源：Open Food Facts · 按每 100g/100ml（请按实际净含量核对）"
        }

        return BarcodeFoodProduct(
            barcode: barcode,
            name: fullName,
            calories: max(0, (kcalVal ?? 0).rounded()),
            proteinGrams: max(0, round1(protein ?? 0)),
            carbsGrams: max(0, round1(carbs ?? 0)),
            fatGrams: max(0, round1(fat ?? 0)),
            basisLabel: basisLabel,
            source: .openFoodFacts
        )
    }

    static func computeFromNutritionLabel(
        energyPer100: Double,
        energyIsKj: Bool,
        proteinPer100: Double,
        carbsPer100: Double,
        fatPer100: Double,
        netAmount: Double
    ) -> LabelNutritionTotals {
        let factor = max(0, netAmount) / 100.0
        let kcalPer100 = energyIsKj ? max(0, energyPer100) / kjPerKcal : max(0, energyPer100)
        return LabelNutritionTotals(
            calories: (kcalPer100 * factor).rounded(),
            proteinGrams: round1(max(0, proteinPer100) * factor),
            carbsGrams: round1(max(0, carbsPer100) * factor),
            fatGrams: round1(max(0, fatPer100) * factor)
        )
    }

    private static func number(in dict: [String: Any], key: String) -> Double? {
        if let n = dict[key] as? NSNumber { return n.doubleValue }
        if let s = dict[key] as? String { return Double(s.trimmingCharacters(in: .whitespacesAndNewlines)) }
        return nil
    }

    private static func kcal(in dict: [String: Any], suffix: String) -> Double? {
        if let kc = number(in: dict, key: "energy-kcal\(suffix)") { return kc }
        if let kj = number(in: dict, key: "energy-kj\(suffix)") { return kj / kjPerKcal }
        return nil
    }

    private static func round1(_ value: Double) -> Double {
        (value * 10.0).rounded() / 10.0
    }
}
