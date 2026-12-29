import CloudKit
import Foundation
import SwiftData

private struct EquipmentSeedFile: Decodable {
    struct CategoryDTO: Decodable {
        let id: String
        let name: String
        let englishName: String
        let symbolName: String
        let colorToken: String
        let sortOrder: Int
    }

    struct EquipmentDTO: Decodable {
        let id: String
        let categoryId: String
        let name: String
        let aliases: String
        let symbolName: String
        let defaultUnit: String
        let defaultIncrement: Double
        let isBodyweight: Bool
        let sortOrder: Int
    }

    let version: Int
    let categories: [CategoryDTO]
    let equipments: [EquipmentDTO]
}

enum CatalogSyncResult: Sendable {
    case updated(categories: Int, equipments: Int)
    case unavailable(String)
}

@MainActor
enum EquipmentCatalogService {
    /// Seeds built-in commercial gym equipment catalog idempotently so first launch works 100% offline,
    /// and existing installations seamlessly receive newly added seed categories/items (such as warm-up & stretch).
    static func seedIfNeeded(in context: ModelContext) {
        let existingCats = (try? context.fetch(FetchDescriptor<EquipmentCategory>())) ?? []
        let existingEqs = (try? context.fetch(FetchDescriptor<GymEquipment>())) ?? []

        guard let url = Bundle.main.url(forResource: "GymEquipmentSeed", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let seed = try? JSONDecoder().decode(EquipmentSeedFile.self, from: data) else {
            return
        }

        let existingCatKeys = Set(existingCats.map(\.remoteKey))
        var insertedAnything = false
        for dto in seed.categories where !existingCatKeys.contains(dto.id) {
            context.insert(EquipmentCategory(
                remoteKey: dto.id,
                name: dto.name,
                englishName: dto.englishName,
                symbolName: dto.symbolName,
                colorToken: dto.colorToken,
                sortOrder: dto.sortOrder,
                isCustom: false
            ))
            insertedAnything = true
        }

        let existingEqKeys = Set(existingEqs.map(\.remoteKey))
        for dto in seed.equipments where !existingEqKeys.contains(dto.id) {
            context.insert(GymEquipment(
                remoteKey: dto.id,
                categoryKey: dto.categoryId,
                name: dto.name,
                aliases: dto.aliases,
                symbolName: dto.symbolName,
                defaultUnit: dto.defaultUnit,
                defaultIncrement: dto.defaultIncrement,
                isBodyweight: dto.isBodyweight,
                sortOrder: dto.sortOrder,
                isCustom: false
            ))
            insertedAnything = true
        }

        if insertedAnything {
            try? context.save()
        }
    }

    /// Pulls developer-published equipment & categories from Apple CloudKit Public Database.
    /// Zero server cost, directly accessible in China via Apple CloudKit, with soft-delete support.
    static func syncFromCloudKitPublicDB(in context: ModelContext) async -> CatalogSyncResult {
        // Never touch CKContainer.default() unless CloudKit capability is enabled in this build,
        // otherwise CloudKit aborts with SIGTRAP on devices without iCloud entitlements.
        guard CloudKitAvailability.isEnabledInBuild else {
            return .unavailable("当前为本地模式（尚未启用 iCloud CloudKit Capability），正使用内置与自定义器械库。")
        }

        let db = CKContainer.default().publicCloudDatabase
        var updatedCats = 0
        var updatedEqs = 0

        do {
            let catQuery = CKQuery(recordType: "NornirEquipmentCategory", predicate: NSPredicate(value: true))
            let (catResults, _) = try await db.records(matching: catQuery)
            let localCats = (try? context.fetch(FetchDescriptor<EquipmentCategory>())) ?? []
            var catByKey = Dictionary(uniqueKeysWithValues: localCats.map { ($0.remoteKey, $0) })

            for (_, result) in catResults {
                guard case .success(let record) = result else { continue }
                let key = record.recordID.recordName
                let name = (record["name"] as? String) ?? ""
                guard !name.isEmpty else { continue }
                let symbol = (record["symbolName"] as? String) ?? "dumbbell.fill"
                let color = (record["colorToken"] as? String) ?? "mint"
                let sort = (record["sortOrder"] as? Int) ?? 99
                let archived = ((record["isArchived"] as? Int64) ?? 0) != 0

                if let existing = catByKey[key] {
                    existing.name = name
                    existing.symbolName = symbol
                    existing.colorToken = color
                    existing.sortOrder = sort
                    existing.isArchived = archived
                    existing.updatedAt = Date()
                } else {
                    let item = EquipmentCategory(
                        remoteKey: key,
                        name: name,
                        symbolName: symbol,
                        colorToken: color,
                        sortOrder: sort,
                        isCustom: false,
                        isArchived: archived
                    )
                    context.insert(item)
                    catByKey[key] = item
                }
                updatedCats += 1
            }

            let eqQuery = CKQuery(recordType: "NornirGymEquipment", predicate: NSPredicate(value: true))
            let (eqResults, _) = try await db.records(matching: eqQuery)
            let localEqs = (try? context.fetch(FetchDescriptor<GymEquipment>())) ?? []
            var eqByKey = Dictionary(uniqueKeysWithValues: localEqs.map { ($0.remoteKey, $0) })

            for (_, result) in eqResults {
                guard case .success(let record) = result else { continue }
                let key = record.recordID.recordName
                let name = (record["name"] as? String) ?? ""
                let categoryKey = (record["categoryKey"] as? String) ?? "cat-chest"
                guard !name.isEmpty else { continue }

                let aliases = (record["aliases"] as? String) ?? ""
                let symbol = (record["symbolName"] as? String) ?? "dumbbell.fill"
                let unit = (record["defaultUnit"] as? String) ?? "kg"
                let inc = (record["defaultIncrement"] as? Double) ?? 2.5
                let bodyweight = ((record["isBodyweight"] as? Int64) ?? 0) != 0
                let sort = (record["sortOrder"] as? Int) ?? 99
                let archived = ((record["isArchived"] as? Int64) ?? 0) != 0

                if let existing = eqByKey[key] {
                    existing.name = name
                    existing.categoryKey = categoryKey
                    existing.aliases = aliases
                    existing.symbolName = symbol
                    existing.defaultUnit = unit
                    existing.defaultIncrement = inc
                    existing.isBodyweight = bodyweight
                    existing.sortOrder = sort
                    existing.isArchived = archived
                    existing.updatedAt = Date()
                } else {
                    let item = GymEquipment(
                        remoteKey: key,
                        categoryKey: categoryKey,
                        name: name,
                        aliases: aliases,
                        symbolName: symbol,
                        defaultUnit: unit,
                        defaultIncrement: inc,
                        isBodyweight: bodyweight,
                        sortOrder: sort,
                        isCustom: false,
                        isArchived: archived
                    )
                    context.insert(item)
                    eqByKey[key] = item
                }
                updatedEqs += 1
            }

            try? context.save()
            return .updated(categories: updatedCats, equipments: updatedEqs)
        } catch {
            return .unavailable("云端器械库尚未配置记录或暂时不可达（本地器械库不受影响）。")
        }
    }

    static func addCustomEquipment(
        name: String,
        categoryKey: String,
        unit: String,
        increment: Double,
        isBodyweight: Bool,
        in context: ModelContext
    ) {
        let key = "custom-eq-\(UUID().uuidString.prefix(8).lowercased())"
        let defaultSymbol: String = {
            switch categoryKey {
            case "cat-warmup": return "flame.fill"
            case "cat-cardio": return "figure.run"
            case "cat-stretch": return "figure.cooldown"
            default: return "dumbbell.fill"
            }
        }()
        let eq = GymEquipment(
            remoteKey: key,
            categoryKey: categoryKey,
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            aliases: "",
            symbolName: defaultSymbol,
            defaultUnit: unit,
            defaultIncrement: increment,
            isBodyweight: isBodyweight,
            sortOrder: 500,
            isCustom: true
        )
        context.insert(eq)
        try? context.save()
    }

    static func addCustomCategory(
        name: String,
        colorToken: String,
        symbolName: String,
        in context: ModelContext
    ) {
        let key = "custom-cat-\(UUID().uuidString.prefix(8).lowercased())"
        let cat = EquipmentCategory(
            remoteKey: key,
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            symbolName: symbolName,
            colorToken: colorToken,
            sortOrder: 500,
            isCustom: true
        )
        context.insert(cat)
        try? context.save()
    }
}
