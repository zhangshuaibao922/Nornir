import SwiftData
import SwiftUI

private struct SettingsPresentation: Identifiable {
    let id = UUID()
    let initialDestination: SettingsDestination?
}

struct ContentView: View {
    @Environment(\.modelContext) private var modelContext

    @State private var config = AIConfigStore.shared
    @State private var activeTab: NornirTab
    @State private var sharedDate: Date = Date()
    @State private var settingsPresentation: SettingsPresentation? = nil
    @State private var showAIAssistant = false

    init() {
        _activeTab = State(initialValue: AIConfigStore.shared.effectiveLaunchTab)
    }

    private var manualTabSelection: Binding<NornirTab> {
        Binding(
            get: { activeTab },
            set: { newTab in
                activeTab = newTab
                config.recordManualTabSelection(newTab)
            }
        )
    }

    var body: some View {
        TabView(selection: manualTabSelection) {
            ForEach(config.tabOrder) { tab in
                Tab(tab.title, systemImage: tab.systemImage, value: tab) {
                    tabRootView(for: tab)
                }
            }
        }
        .tint(activeTab.tint)
        .sheet(item: $settingsPresentation) { presentation in
            SettingsView(initialDestination: presentation.initialDestination)
        }
        .sheet(isPresented: $showAIAssistant) {
            AIAssistantSheet(
                activeTab: $activeTab,
                selectedDate: $sharedDate,
                onOpenSettings: { openSettings(destination: .aiConfig) }
            )
        }
        .task {
            EquipmentCatalogService.seedIfNeeded(in: modelContext)
            WorkoutTemplateSeeder.seedIfNeeded(in: modelContext)
            NotificationService.shared.registerCategoriesAndDelegate()
            // Quietly check CloudKit Public DB for developer-added gym machines
            _ = await EquipmentCatalogService.syncFromCloudKitPublicDB(in: modelContext)
        }
    }

    @ViewBuilder
    private func tabRootView(for tab: NornirTab) -> some View {
        switch tab {
        case .train:
            TrainView(
                selectedDate: $sharedDate,
                onOpenAssistant: { showAIAssistant = true },
                onOpenSettings: { openSettings() },
                onOpenAISettings: { openSettings(destination: .aiConfig) }
            )
        case .meals:
            MealsView(
                selectedDate: $sharedDate,
                onOpenAssistant: { showAIAssistant = true },
                onOpenSettings: { openSettings() },
                onOpenAISettings: { openSettings(destination: .aiConfig) },
                onOpenMealsGoal: { openSettings(destination: .mealsGoal) }
            )
        case .spend:
            SpendView(
                selectedDate: $sharedDate,
                onOpenAssistant: { showAIAssistant = true },
                onOpenSettings: { openSettings() }
            )
        }
    }

    private func openSettings(destination: SettingsDestination? = nil) {
        settingsPresentation = SettingsPresentation(initialDestination: destination)
    }
}
