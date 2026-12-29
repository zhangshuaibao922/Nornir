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
