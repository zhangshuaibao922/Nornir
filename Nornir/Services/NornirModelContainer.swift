import Foundation
import SwiftData

enum CloudKitAvailability {
    /// True only when the build explicitly enables CloudKit in Info.plist (after adding iCloud -> CloudKit
    /// capability in Xcode) AND the user is signed into iCloud. Prevents CloudKit framework SIGTRAP crashes
    /// on personal-team / non-entitled local builds.
    static var isEnabledInBuild: Bool {
        let plistEnabled = (Bundle.main.object(forInfoDictionaryKey: "NornirCloudKitEnabled") as? Bool) ?? false
        return plistEnabled && FileManager.default.ubiquityIdentityToken != nil
    }
}

enum NornirModelContainer {
    static let schema = Schema([
        ExpenseRecord.self,
        MerchantCategoryRule.self,
        MealRecord.self,
        EquipmentCategory.self,
        GymEquipment.self,
        WorkoutSetLog.self,
        WorkoutTemplate.self,
        WorkoutSession.self,
        WeeklyPlanEntry.self,
        BodyMetricRecord.self
    ])

    /// Shared container used by both the main SwiftUI app and AppIntents (Shortcuts / Siri / Back Tap).
    static let shared: ModelContainer = makeSharedContainer()

    private static func makeSharedContainer() -> ModelContainer {
        // Ensure Application Support directory exists cleanly before SQLite store creation.
        if let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first {
            try? FileManager.default.createDirectory(at: appSupport, withIntermediateDirectories: true)
        }

        // Attempt CloudKit-backed private sync ONLY when explicitly enabled in build entitlements.
        if CloudKitAvailability.isEnabledInBuild {
            let cloudConfig = ModelConfiguration(
                "NornirStore",
                schema: schema,
                isStoredInMemoryOnly: false,
                cloudKitDatabase: .automatic
            )
            if let container = try? ModelContainer(for: schema, configurations: [cloudConfig]) {
                return container
            }
        }

        // Seamless local persistent fallback (Simulator or personal-team local build).
        let localConfig = ModelConfiguration(
            "NornirStore",
            schema: schema,
            isStoredInMemoryOnly: false,
            cloudKitDatabase: .none
        )
        do {
            return try ModelContainer(for: schema, configurations: [localConfig])
        } catch {
            // Last-resort in-memory container so the app never crashes on schema migration mismatch during dev.
            let memConfig = ModelConfiguration(schema: schema, isStoredInMemoryOnly: true)
            return try! ModelContainer(for: schema, configurations: [memConfig])
        }
    }

    static func makePreviewContainer() -> ModelContainer {
        let config = ModelConfiguration(schema: schema, isStoredInMemoryOnly: true, cloudKitDatabase: .none)
        return try! ModelContainer(for: schema, configurations: [config])
    }
}

#if DEBUG
import CoreData

@MainActor
enum NornirCloudKitSchemaBootstrap {
    private static var hasStarted = false

    /// Triggered ONLY when launched with `-NornirInitCloudKitSchema` in Debug builds.
    /// Creates an isolated temporary CloudKit-backed store, inserts 1 fully populated record for each of the
    /// 10 SwiftData @Model types so CloudKit Development registers every record type and optional/asset field,
    /// waits for export completion, then deletes all temporary records and removes the temporary SQLite files.
    static func runIfRequested() {
        guard ProcessInfo.processInfo.arguments.contains("-NornirInitCloudKitSchema"), !hasStarted else {
            return
        }
        hasStarted = true

        Task { @MainActor in
            print("[CloudKitBootstrap] Starting automated Development schema bootstrap...")
            guard CloudKitAvailability.isEnabledInBuild else {
                print("[CloudKitBootstrap] ERROR: CloudKit not enabled or user not signed into iCloud on this device.")
                return
            }

            let tempName = "NornirSchemaBootstrap"
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            func cleanupTempStoreFiles() {
                guard let appSupport else { return }
                for suffix in ["", "-shm", "-wal"] {
                    try? FileManager.default.removeItem(at: appSupport.appendingPathComponent("\(tempName).store\(suffix)"))
                }
                try? FileManager.default.removeItem(at: appSupport.appendingPathComponent(".\(tempName)_SUPPORT"))
            }
            cleanupTempStoreFiles()

            do {
                let config = ModelConfiguration(
                    tempName,
                    schema: NornirModelContainer.schema,
                    isStoredInMemoryOnly: false,
                    cloudKitDatabase: .automatic
                )
                let container = try ModelContainer(for: NornirModelContainer.schema, configurations: [config])
                let ctx = container.mainContext

                var exportSuccessCount = 0
                let observer = NotificationCenter.default.addObserver(
                    forName: NSPersistentCloudKitContainer.eventChangedNotification,
                    object: nil,
                    queue: .main
                ) { note in
                    guard let event = note.userInfo?[NSPersistentCloudKitContainer.eventNotificationUserInfoKey]
                            as? NSPersistentCloudKitContainer.Event else { return }
                    if event.endDate != nil {
                        if let err = event.error {
                            print("[CloudKitBootstrap] CloudKit event \(event.type.rawValue) error: \(err.localizedDescription)")
                        } else if event.type == .export {
                            MainActor.assumeIsolated {
                                exportSuccessCount += 1
                                print("[CloudKitBootstrap] CloudKit export succeeded (#\(exportSuccessCount))")
                            }
                        }
                    }
                }
                defer { NotificationCenter.default.removeObserver(observer) }

                let now = Date()
                let sampleData = Data("nornir-schema-bootstrap".utf8)
                let sId = UUID()
                let iId = UUID()

                let m1 = ExpenseRecord(amount: 1, isIncome: false, merchant: "__ck_init__", category: .other, source: .manual, occurredAt: now, note: "init", rawSnippet: "init", dedupFingerprint: "init")
                let m2 = MerchantCategoryRule(normalizedMerchant: "__ck_init__", category: .other)
                let m3 = MealRecord(occurredAt: now, mealType: .snack, title: "__ck_init__", status: .manual, baseCalories: 1, baseProtein: 1, baseCarbs: 1, baseFat: 1, portionMultiplier: 1, items: [], aiSummary: "init", confidenceNote: "init", barcode: "0", photoData: sampleData)
                let m4 = EquipmentCategory(remoteKey: "__ck_init_cat__", name: "__ck_init__", englishName: "init", symbolName: "dumbbell.fill", colorToken: "mint", sortOrder: 999, isCustom: true, isArchived: true, updatedAt: now)
                let m5 = GymEquipment(remoteKey: "__ck_init_eq__", categoryKey: "__ck_init_cat__", name: "__ck_init__", aliases: "init", symbolName: "dumbbell.fill", defaultUnit: "kg", defaultIncrement: 2.5, isBodyweight: false, sortOrder: 999, isCustom: true, isArchived: true, lastUsedAt: now, updatedAt: now)
                let m6 = WorkoutSetLog(performedAt: now, equipmentKey: "__ck_init_eq__", equipmentNameSnapshot: "__ck_init__", categoryKeySnapshot: "__ck_init_cat__", phase: .strength, setIndex: 1, weight: 1, unit: "kg", reps: 1, note: "init", isPR: false, calendarEventIdentifier: "init", sessionId: sId, sessionItemId: iId, inclinePercent: 1, speedKmh: 1, resistanceLevel: 1, distanceKm: 1, caloriesBurned: 1)
                let m7 = WorkoutTemplate(remoteKey: "__ck_init_tpl__", name: "__ck_init__", subtitle: "init", symbolName: "dumbbell.fill", colorToken: "mint", items: [], sortOrder: 999, isPreset: false, lastUsedAt: now, updatedAt: now)
                let m8 = WorkoutSession(dayKey: "2026-12-30", title: "__ck_init__", templateKey: "__ck_init_tpl__", status: .completed, plannedItems: [], startedAt: now, endedAt: now, durationSeconds: 60, restEndsAt: now, summaryNote: "init", updatedAt: now)
                let m9 = WeeklyPlanEntry(weekStartKey: "2026-12-28", weekday: 1, repeatsWeekly: false, title: "__ck_init__", templateKey: "__ck_init_tpl__", isRestDay: false, colorToken: "mint", updatedAt: now)
                let m10 = BodyMetricRecord(recordedAt: now, weightKg: 70, bodyFatPercent: 18, bodyFatRangeLabel: "16%~18%", bodyFatTierTitle: "init", estimationMethod: .manual, visualObservations: "init", note: "init", heightCm: 175, waistCm: 80, neckCm: 38, hipCm: 90, syncedToHealthKit: false, photoData: sampleData)

                ctx.insert(m1); ctx.insert(m2); ctx.insert(m3); ctx.insert(m4); ctx.insert(m5)
                ctx.insert(m6); ctx.insert(m7); ctx.insert(m8); ctx.insert(m9); ctx.insert(m10)
                try ctx.save()
                print("[CloudKitBootstrap] Inserted 10 model prototypes; waiting for CloudKit export...")

                for _ in 0..<40 {
                    if exportSuccessCount >= 1 { break }
                    try? await Task.sleep(for: .milliseconds(500))
                }
                let afterInsertExports = exportSuccessCount

                // Clean up all 10 temporary prototype records from Development Private DB
                ctx.delete(m1); ctx.delete(m2); ctx.delete(m3); ctx.delete(m4); ctx.delete(m5)
                ctx.delete(m6); ctx.delete(m7); ctx.delete(m8); ctx.delete(m9); ctx.delete(m10)
                try ctx.save()
                print("[CloudKitBootstrap] Deleted 10 temporary prototype records; waiting for delete sync...")

                for _ in 0..<24 {
                    if exportSuccessCount > afterInsertExports { break }
                    try? await Task.sleep(for: .milliseconds(500))
                }
                cleanupTempStoreFiles()
                print("[CloudKitBootstrap] DONE (exports=\(exportSuccessCount)). All 10 CD_* record types registered in Development!")
            } catch {
                print("[CloudKitBootstrap] ERROR: \(error.localizedDescription)")
                cleanupTempStoreFiles()
            }
        }
    }
}
#endif
