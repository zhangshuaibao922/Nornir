import SwiftData
import SwiftUI

@main
struct NornirApp: App {
    @Environment(\.scenePhase) private var scenePhase

    init() {
        NotificationService.shared.registerCategoriesAndDelegate()
        NornirLogStore.shared.recordAppLaunch()
        #if DEBUG
        NornirCloudKitSchemaBootstrap.runIfRequested()
        #endif
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
        .modelContainer(NornirModelContainer.shared)
        .onChange(of: scenePhase) { _, newPhase in
            switch newPhase {
            case .background:
                WidgetSyncService.publishSnapshot(in: NornirModelContainer.shared.mainContext)
                NornirLogStore.shared.recordAppDidEnterBackground()
            case .active:
                NornirLogStore.shared.recordAppWillEnterForeground()
                WidgetSyncService.reconcileAndPublish(in: NornirModelContainer.shared.mainContext)
            default:
                break
            }
        }
    }
}
