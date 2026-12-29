import SwiftData
import SwiftUI

struct EquipmentCatalogView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Query(sort: \EquipmentCategory.sortOrder) private var categories: [EquipmentCategory]
    @Query(sort: \GymEquipment.sortOrder) private var equipments: [GymEquipment]
    @Query(sort: \WorkoutSetLog.performedAt, order: .reverse) private var allLogs: [WorkoutSetLog]

    @State private var showAddEquipment = false
    @State private var showAddCategory = false
    @State private var showArchived = false
    @State private var syncStatusMessage: String? = nil
    @State private var isSyncing = false
    @State private var historyEquipment: GymEquipment? = nil

    private var visibleCategories: [EquipmentCategory] {
        categories.filter { showArchived || !$0.isArchived }
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Button {
                        Task { await runCloudSync() }
                    } label: {
                        HStack {
                            Label("从云端（CloudKit）拉取最新器械库", systemImage: "icloud.and.arrow.down")
                            Spacer()
                            if isSyncing {
                                ProgressView()
                            }
                        }
                    }
                    .disabled(isSyncing)

                    if let syncStatusMessage {
                        Text(syncStatusMessage)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                } footer: {
                    Text("开发者可通过 Apple CloudKit Console 网页后台直接新增全局器械，用户也可在下方添加自己的专属器械（自动同步至个人 iCloud）。")
                }

                ForEach(visibleCategories) { cat in
                    let items = equipments.filter {
                        $0.categoryKey == cat.remoteKey && (showArchived || !$0.isArchived)
                    }
                    Section {
                        if items.isEmpty {
                            Text("该分类下暂无器械")
                                .font(.caption)
                                .foregroundStyle(.tertiary)
                        } else {
                            ForEach(items) { eq in
                                let matchedLogs = allLogs.filter { $0.matchesEquipment(remoteKey: eq.remoteKey, name: eq.name) }
                                let historyCount = matchedLogs.count
                                let latest = matchedLogs.first
                                let isTimedItem = eq.defaultUnit == "min" || (latest.map { $0.unit == "min" || $0.phase != .strength } ?? false)
                                Button {
                                    historyEquipment = eq
                                } label: {
                                    HStack {
                                        VStack(alignment: .leading, spacing: 2) {
                                            HStack(spacing: 6) {
                                                Text(eq.name)
                                                    .foregroundStyle(eq.isArchived ? .secondary : .primary)
                                                if eq.isCustom {
                                                    Text("自定义")
                                                        .font(.caption2)
                                                        .padding(.horizontal, 5)
                                                        .padding(.vertical, 1)
                                                        .background(Color.secondary.opacity(0.15), in: Capsule())
                                                }
                                                if eq.isArchived {
                                                    Text("已停用")
                                                        .font(.caption2)
                                                        .foregroundStyle(.orange)
                                                }
                                            }
                                            if let latest {
                                                let countUnit = isTimedItem ? "次" : "组"
                                                Text("最近 \(latest.formattedSummary) · 共 \(historyCount) \(countUnit)")
                                                    .font(.caption)
                                                    .foregroundStyle(NornirTheme.trainAccent)
                                                    .monospacedDigit()
                                            } else {
                                                Text("默认步进 \(WorkoutSetLog.cleanNumber(eq.defaultIncrement)) \(eq.defaultUnit)")
                                                    .font(.caption)
                                                    .foregroundStyle(.secondary)
                                                    .monospacedDigit()
                                            }
                                        }
                                        Spacer()
                                        Image(systemName: "chart.xyaxis.line")
                                            .font(.caption)
                                            .foregroundStyle(.tertiary)
                                    }
                                }
                                .buttonStyle(.plain)
                                .swipeActions(edge: .trailing) {
                                    Button(eq.isArchived ? "恢复" : "停用") {
                                        eq.isArchived.toggle()
                                        try? modelContext.save()
                                    }
                                    .tint(eq.isArchived ? .green : .orange)
                                }
                            }
                        }
                    } header: {
                        Label(cat.name, systemImage: cat.symbolName)
                    }
                }

                Section {
                    Toggle("显示已停用器械", isOn: $showArchived)
                }
            }
            .navigationTitle("器械分类管理")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("完成") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        Button("添加器械", systemImage: "dumbbell.fill") {
                            showAddEquipment = true
                        }
                        Button("添加分类", systemImage: "folder.badge.plus") {
                            showAddCategory = true
                        }
                    } label: {
                        Image(systemName: "plus")
                    }
                    .accessibilityLabel("添加器械或分类")
                }
            }
            .sheet(isPresented: $showAddEquipment) {
                AddEquipmentSheet(categories: categories.filter { !$0.isArchived })
            }
            .sheet(isPresented: $showAddCategory) {
                AddCategorySheet()
            }
            .sheet(item: $historyEquipment) { eq in
                let cat = categories.first { $0.remoteKey == eq.categoryKey }
                ExerciseHistorySheet(
                    equipmentKey: eq.remoteKey,
                    equipmentName: eq.name,
                    accentColor: NornirTheme.categoryColor(for: cat?.colorToken ?? "mint"),
                    allLogs: allLogs
                )
            }
        }
    }

    private func runCloudSync() async {
        isSyncing = true
        defer { isSyncing = false }
        let result = await EquipmentCatalogService.syncFromCloudKitPublicDB(in: modelContext)
        switch result {
        case .updated(let cats, let eqs):
            syncStatusMessage = "同步完成：更新 \(cats) 个分类、\(eqs) 项器械。"
        case .unavailable(let reason):
            syncStatusMessage = reason
        }
    }
}

struct AddEquipmentSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    let categories: [EquipmentCategory]
    var defaultCategoryKey: String? = nil

    @State private var name = ""
    @State private var categoryKey = ""
    @State private var unit = AIConfigStore.shared.defaultWeightUnit
    @State private var increment: Double = 2.5
    @State private var isBodyweight = false

    private var isTimedCategory: Bool {
        categoryKey == "cat-warmup" || categoryKey == "cat-cardio" || categoryKey == "cat-stretch"
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("器械 / 动作信息") {
                    TextField("名称（如：悍马斜推胸机 / 爬坡机 / 泡沫轴）", text: $name)
                    Picker("所属分类", selection: $categoryKey) {
                        ForEach(categories) { cat in
                            Text(cat.name).tag(cat.remoteKey)
                        }
                    }
                }

                Section("默认参数") {
                    Picker("单位", selection: $unit) {
                        Text("千克 (kg)").tag("kg")
                        Text("磅 (lb)").tag("lb")
                        Text("配重片").tag("片")
                        Text("分钟 (热身/有氧/拉伸)").tag("min")
                    }
                    if unit != "min" {
                        Picker("每次加减步长", selection: $increment) {
                            Text("1").tag(1.0)
                            Text("2.5").tag(2.5)
                            Text("5").tag(5.0)
                            Text("10").tag(10.0)
                        }
                        Toggle("默认自重训练", isOn: $isBodyweight)
                    }
                }
            }
            .navigationTitle("新增训练项目")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        EquipmentCatalogService.addCustomEquipment(
                            name: name,
                            categoryKey: categoryKey,
                            unit: unit,
                            increment: increment,
                            isBodyweight: isBodyweight,
                            in: modelContext
                        )
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || categoryKey.isEmpty)
                }
            }
            .onAppear {
                if categoryKey.isEmpty {
                    categoryKey = defaultCategoryKey ?? categories.first?.remoteKey ?? "cat-chest"
                }
                applyDefaults(for: categoryKey)
            }
            .onChange(of: categoryKey) { _, newKey in
                applyDefaults(for: newKey)
            }
        }
    }

    private func applyDefaults(for key: String) {
        if key == "cat-warmup" || key == "cat-cardio" || key == "cat-stretch" {
            unit = "min"
            increment = 5.0
            isBodyweight = true
        } else if unit == "min" {
            let preferred = AIConfigStore.shared.defaultWeightUnit
            unit = preferred == "lb" ? "lb" : "kg"
            increment = preferred == "lb" ? 5.0 : 2.5
            isBodyweight = false
        }
    }
}

struct AddCategorySheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @State private var name = ""
    @State private var colorToken = "mint"
    @State private var symbolName = "dumbbell.fill"

    private let colorOptions = ["coral", "teal", "indigo", "amber", "purple", "mint", "sky"]
    private let symbolOptions = [
        "flame.fill",
        "dumbbell.fill",
        "figure.strengthtraining.traditional",
        "figure.rowing",
        "figure.step.training",
        "figure.arms.open",
        "figure.core.training",
        "figure.run",
        "figure.cooldown"
    ]

    var body: some View {
        NavigationStack {
            Form {
                Section("分类名称") {
                    TextField("如：臀部 / 专项拉伸", text: $name)
                }

                Section("标签颜色") {
                    HStack(spacing: 14) {
                        ForEach(colorOptions, id: \.self) { token in
                            let color = NornirTheme.categoryColor(for: token)
                            Button {
                                colorToken = token
                            } label: {
                                Circle()
                                    .fill(color)
                                    .frame(width: 28, height: 28)
                                    .overlay {
                                        if colorToken == token {
                                            Image(systemName: "checkmark")
                                                .font(.caption.bold())
                                                .foregroundStyle(.white)
                                        }
                                    }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }

                Section("图标") {
                    HStack(spacing: 14) {
                        ForEach(symbolOptions, id: \.self) { sym in
                            Button {
                                symbolName = sym
                            } label: {
                                Image(systemName: sym)
                                    .font(.body)
                                    .frame(width: 34, height: 34)
                                    .background(
                                        symbolName == sym ? NornirTheme.trainAccent.opacity(0.2) : Color.clear,
                                        in: RoundedRectangle(cornerRadius: 8)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 4)
                }
            }
            .navigationTitle("新增器械分类")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        EquipmentCatalogService.addCustomCategory(
                            name: name,
                            colorToken: colorToken,
                            symbolName: symbolName,
                            in: modelContext
                        )
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }
}
