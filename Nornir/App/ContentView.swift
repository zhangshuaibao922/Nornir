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
    @State private var resumeActiveWorkoutTick: Int = 0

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
        .environment(\.locale, config.resolvedLocale)
        .id(config.resolvedLanguage.rawValue)
        .sheet(item: $settingsPresentation) { presentation in
            SettingsView(initialDestination: presentation.initialDestination)
                .environment(\.locale, config.resolvedLocale)
        }
        .sheet(isPresented: $showAIAssistant) {
            AIAssistantSheet(
                activeTab: $activeTab,
                selectedDate: $sharedDate,
                onOpenSettings: { openSettings(destination: .aiConfig) }
            )
            .environment(\.locale, config.resolvedLocale)
        }
        .onOpenURL { url in
            handleDeepLink(url)
        }
        .task {
            EquipmentCatalogService.seedIfNeeded(in: modelContext)
            WorkoutTemplateSeeder.seedIfNeeded(in: modelContext)
            NotificationService.shared.registerCategoriesAndDelegate()
            WidgetSyncService.reconcileAndPublish(in: modelContext)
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
                resumeActiveWorkoutTick: resumeActiveWorkoutTick,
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
                onOpenMealsGoal: { openSettings(destination: .mealsGoal) },
                onOpenTrain: { activeTab = .train }
            )
        case .spend:
            SpendView(
                selectedDate: $sharedDate,
                onOpenAssistant: { showAIAssistant = true },
                onOpenSettings: { openSettings() },
                onOpenBudgetSettings: { openSettings(destination: .spendBudget) }
            )
        }
    }

    private func handleDeepLink(_ url: URL) {
        guard url.scheme?.lowercased() == "nornir" else { return }
        WidgetSyncService.reconcileAndPublish(in: modelContext)
        let host = (url.host ?? "").lowercased()
        let path = url.path.lowercased()

        switch host {
        case "meals":
            sharedDate = Date()
            activeTab = .meals
        case "spend":
            sharedDate = Date()
            activeTab = .spend
        case "train":
            sharedDate = Date()
            activeTab = .train
            if path.contains("active") {
                resumeActiveWorkoutTick += 1
            }
        default:
            break
        }
    }

    private func openSettings(destination: SettingsDestination? = nil) {
        settingsPresentation = SettingsPresentation(initialDestination: destination)
    }
}
