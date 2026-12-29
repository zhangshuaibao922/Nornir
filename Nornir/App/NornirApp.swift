import SwiftData
import SwiftUI

@main
struct NornirApp: App {
    @Environment(\.scenePhase) private var scenePhase

    init() {
        NotificationService.shared.registerCategoriesAndDelegate()
        NornirLogStore.shared.recordAppLaunch()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
        .modelContainer(NornirModelContainer.shared)
        .onChange(of: scenePhase) { _, newPhase in
            switch newPhase {
            case .background:
                NornirLogStore.shared.recordAppDidEnterBackground()
            case .active:
                NornirLogStore.shared.recordAppWillEnterForeground()
            default:
                break
            }
        }
    }
}
