import SwiftData
import SwiftUI

struct LogWorkoutSetSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Query(sort: \EquipmentCategory.sortOrder) private var categories: [EquipmentCategory]
    @Query(sort: \GymEquipment.sortOrder) private var equipments: [GymEquipment]
    @Query(sort: \WorkoutSetLog.performedAt, order: .reverse) private var allLogs: [WorkoutSetLog]
    @Query(sort: \BodyMetricRecord.recordedAt, order: .reverse) private var bodyRecords: [BodyMetricRecord]

    let targetDate: Date
    let initialPhase: WorkoutPhase
    let initialEquipment: GymEquipment?
    let sessionId: UUID?
    let sessionItemId: UUID?

    @State private var selectedPhase: WorkoutPhase

    // Strength logger state
    @State private var selectedEquipment: GymEquipment?
    @State private var selectedCategoryKey: String? = nil
    @State private var searchText: String = ""
    @State private var weight: Double = 20
    @State private var reps: Int = 12
    @State private var unit: String = "kg"
    @State private var isBodyweight: Bool = false
    @State private var note: String = ""

    // Warm-up / Stretch light logger state
    @State private var selectedLightItemKeys: [String] = []
    @State private var lightDuration: Double = 8
    @State private var lightNote: String = ""

    // Cardio logger state
    @State private var selectedCardioEquipment: GymEquipment?
    @State private var cardioMinutes: Double = 30
    @State private var inclineText: String = ""
    @State private var speedText: String = ""
    @State private var resistanceText: String = ""
    @State private var distanceText: String = ""
    @State private var caloriesText: String = ""
    @State private var isCaloriesManuallyEdited: Bool = false
    @State private var cardioNote: String = ""
    @State private var showCardioOptionalMetrics: Bool = false
    @State private var config = AIConfigStore.shared
    @FocusState private var focusedCardioMetric: CardioMetricKind?

    private var effectiveBodyWeightKg: Double {
        WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg: bodyRecords.first(where: \.hasWeight)?.weightKg,
            sex: config.bodySex
        )
    }

    private func estimatedCardioCalories(for machine: GymEquipment?) -> Double {
        guard let machine else { return 0 }
        return WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey: machine.remoteKey,
            equipmentName: machine.name,
            durationMinutes: cardioMinutes,
            bodyWeightKg: effectiveBodyWeightKg,
            inclinePercent: parsePositiveDouble(inclineText),
            speedKmh: parsePositiveDouble(speedText),
            resistanceLevel: parsePositiveInt(resistanceText),
            distanceKm: parsePositiveDouble(distanceText)
        )
    }

    private func syncAutoCardioCaloriesIfNeeded(for machine: GymEquipment?) {
        guard !isCaloriesManuallyEdited else { return }
        let est = estimatedCardioCalories(for: machine)
        caloriesText = est > 0 ? String(Int(est.rounded())) : ""
    }

    @State private var showQuickAddEquipment: Bool = false
    @State private var showEquipmentHistory: Bool = false
    @State private var loggedFeedbackCount: Int = 0
    @State private var stepFeedbackCount: Int = 0

    init(
        targetDate: Date,
        initialPhase: WorkoutPhase = .strength,
        initialEquipment: GymEquipment? = nil,
        sessionId: UUID? = nil,
        sessionItemId: UUID? = nil
    ) {
        self.targetDate = targetDate
        self.initialPhase = initialPhase
        self.initialEquipment = initialEquipment
        self.sessionId = sessionId
        self.sessionItemId = sessionItemId
        _selectedPhase = State(initialValue: initialPhase)
        _lightDuration = State(initialValue: initialPhase == .stretch ? 10 : 8)
    }

    // MARK: - Derived Collections

    private var activeCategories: [EquipmentCategory] {
        categories.filter { !$0.isArchived }
    }

    private var strengthCategories: [EquipmentCategory] {
        activeCategories.filter(\.isStrengthCategory)
    }

    private var activeEquipments: [GymEquipment] {
        equipments.filter { !$0.isArchived }
    }

    private var strengthEquipments: [GymEquipment] {
        let strengthCatKeys = Set(strengthCategories.map(\.remoteKey))
        return activeEquipments.filter { strengthCatKeys.contains($0.categoryKey) }
    }

    private var cardioEquipments: [GymEquipment] {
        activeEquipments
            .filter { $0.categoryKey == "cat-cardio" }
            .sorted { $0.sortOrder < $1.sortOrder }
    }

    private var warmupItems: [GymEquipment] {
        activeEquipments
            .filter { $0.categoryKey == "cat-warmup" && $0.remoteKey != "eq-warmup-general" }
            .sorted { $0.sortOrder < $1.sortOrder }
    }

    private var warmupQuickCardioItems: [GymEquipment] {
        let byKey = Dictionary(uniqueKeysWithValues: activeEquipments.map { ($0.remoteKey, $0) })
        return WorkoutFlowAdvisor.warmupQuickCardioKeys.compactMap { byKey[$0] }
    }

    private var stretchItems: [GymEquipment] {
        activeEquipments
            .filter { $0.categoryKey == "cat-stretch" && $0.remoteKey != "eq-stretch-general" }
            .sorted { $0.sortOrder < $1.sortOrder }
    }

    private var targetDayKey: String {
        DayKeyFormatter.dayKey(for: targetDate)
    }

    private var todayAllLogs: [WorkoutSetLog] {
        allLogs
            .filter { $0.dayKey == targetDayKey }
            .sorted { $0.performedAt < $1.performedAt }
    }

    private func todayLogs(for phase: WorkoutPhase) -> [WorkoutSetLog] {
        todayAllLogs.filter { $0.phase == phase }
    }

    private var recommendedStretchItems: [GymEquipment] {
        let keys = WorkoutFlowAdvisor.recommendedStretchKeys(for: todayAllLogs)
        let byKey = Dictionary(uniqueKeysWithValues: stretchItems.map { ($0.remoteKey, $0) })
        return keys.compactMap { byKey[$0] }
    }

    private var recentStrengthEquipments: [GymEquipment] {
        strengthEquipments
            .filter { $0.lastUsedAt != nil }
            .sorted { ($0.lastUsedAt ?? .distantPast) > ($1.lastUsedAt ?? .distantPast) }
            .prefix(6)
            .map { $0 }
    }

    private var filteredStrengthEquipments: [GymEquipment] {
        let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let source = query.isEmpty ? strengthEquipments : activeEquipments
        return source.filter { eq in
            let catOK = selectedCategoryKey == nil || eq.categoryKey == selectedCategoryKey
            let textOK = query.isEmpty
                || eq.name.lowercased().contains(query)
                || eq.aliases.lowercased().contains(query)
            return catOK && textOK
        }
    }

    private func todaySets(for equipment: GymEquipment) -> [WorkoutSetLog] {
        todayAllLogs.filter { $0.phase == .strength && $0.equipmentKey == equipment.remoteKey }
    }

    private func lastHistoricalSet(for equipment: GymEquipment, phase: WorkoutPhase) -> WorkoutSetLog? {
        allLogs.first { $0.equipmentKey == equipment.remoteKey && $0.phase == phase }
    }

    private func maxHistoricalWeight(for equipment: GymEquipment) -> Double {
        allLogs
            .filter { $0.equipmentKey == equipment.remoteKey && $0.phase == .strength && $0.unit == unit }
            .map(\.weight)
            .max() ?? 0
    }

    private var navigationTitleText: String {
        switch selectedPhase {
        case .warmup:
            return "记录热身"
        case .strength:
            return selectedEquipment?.name ?? "记录力量"
        case .cardio:
            return "记录有氧"
        case .stretch:
            return "记录拉伸"
        }
    }

    private var showTopPhasePicker: Bool {
        if initialEquipment != nil { return false }
        if selectedPhase == .strength && selectedEquipment != nil { return false }
        return true
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if showTopPhasePicker {
                    phaseSwitcherBar
                }

                Group {
                    switch selectedPhase {
                    case .warmup:
                        lightPhaseLoggerView(phase: .warmup)
                    case .stretch:
                        lightPhaseLoggerView(phase: .stretch)
                    case .cardio:
                        cardioLoggerView
                    case .strength:
                        if let equipment = selectedEquipment {
                            strengthSetEntryView(for: equipment)
                        } else {
                            strengthEquipmentPickerView
                        }
                    }
                }
            }
            .navigationTitle(navigationTitleText)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    if selectedPhase == .strength && selectedEquipment != nil && initialEquipment == nil {
                        Button("重选器械") {
                            withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                                selectedEquipment = nil
                            }
                        }
                    } else {
                        Button("完成") { dismiss() }
                    }
                }

                if selectedPhase == .strength && selectedEquipment != nil {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("完成") { dismiss() }
                    }
                } else {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button {
                            showQuickAddEquipment = true
                        } label: {
                            Image(systemName: "plus")
                        }
                        .accessibilityLabel("新增自定义项目")
                    }
                }
            }
            .onAppear {
                configureInitialState()
            }
            .onChange(of: selectedPhase) { _, newPhase in
                handlePhaseChange(to: newPhase)
            }
            .sheet(isPresented: $showQuickAddEquipment) {
                AddEquipmentSheet(
                    categories: activeCategories,
                    defaultCategoryKey: defaultCategoryKey(for: selectedPhase)
                )
            }
            .sheet(isPresented: $showEquipmentHistory) {
                if let eq = selectedEquipment {
                    let cat = activeCategories.first { $0.remoteKey == eq.categoryKey }
                    ExerciseHistorySheet(
                        equipmentKey: eq.remoteKey,
                        equipmentName: eq.name,
                        accentColor: NornirTheme.categoryColor(for: cat?.colorToken ?? "mint"),
                        allLogs: allLogs
                    )
                }
            }
            .sensoryFeedback(.success, trigger: loggedFeedbackCount)
            .sensoryFeedback(.impact(flexibility: .soft), trigger: stepFeedbackCount)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    // MARK: - Top 4-Phase Switcher

    private var phaseSwitcherBar: some View {
        Picker("训练阶段", selection: $selectedPhase) {
            ForEach(WorkoutPhase.allCases) { phase in
                Text(phase.title).tag(phase)
            }
        }
        .pickerStyle(.segmented)
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 10)
        .background(Color(.systemGroupedBackground))
    }

    // MARK: - Mode 1: Warm-up & Stretch Lightweight Logger (A2)

    private func lightPhaseLoggerView(phase: WorkoutPhase) -> some View {
        let accent = NornirTheme.categoryColor(for: phase.colorToken)
        let phaseLogsToday = todayLogs(for: phase)
        let selectedEquipments = selectedLightEquipments(for: phase)
        let durationPresets: [Double] = phase == .warmup ? [0, 5, 8, 10, 15] : [0, 5, 10, 15, 20]

        let buttonTitle: String = {
            let durationSuffix = lightDuration > 0 ? "（\(WorkoutSetLog.cleanNumber(lightDuration)) 分钟）" : "（仅打卡）"
            if selectedEquipments.isEmpty {
                return "一键打卡\(phase.title)\(durationSuffix)"
            }
            if selectedEquipments.count == 1, let only = selectedEquipments.first {
                return "记录「\(only.name)」\(durationSuffix)"
            }
            return "记录 \(selectedEquipments.count) 项\(phase.title)\(durationSuffix)"
        }()

        return ScrollView {
            VStack(spacing: 16) {
                // Duration & quick note card
                NornirCard {
                    VStack(spacing: 14) {
                        HStack {
                            Label("\(phase.title)时长", systemImage: phase.symbolName)
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.secondary)
                            Spacer()
                            Text(selectedEquipments.isEmpty ? "不选动作也能直接打卡" : "已选 \(selectedEquipments.count) 项")
                                .font(.caption)
                                .foregroundStyle(selectedEquipments.isEmpty ? Color.secondary : accent)
                                .monospacedDigit()
                        }

                        HStack(spacing: 16) {
                            Button {
                                lightDuration = max(0, lightDuration - 1)
                                stepFeedbackCount += 1
                            } label: {
                                Image(systemName: "minus")
                                    .font(.title3.weight(.semibold))
                                    .frame(width: 48, height: 48)
                            }
                            .buttonStyle(.glass)
                            .accessibilityLabel("减少分钟")

                            VStack(spacing: 2) {
                                if lightDuration <= 0 {
                                    Text("仅打卡")
                                        .font(.system(size: 32, weight: .bold, design: .rounded))
                                        .foregroundStyle(accent)
                                    Text("不计入时长")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                } else {
                                    Text(WorkoutSetLog.cleanNumber(lightDuration))
                                        .font(.system(size: 38, weight: .bold, design: .rounded))
                                        .monospacedDigit()
                                    Text("分钟")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .frame(maxWidth: .infinity)

                            Button {
                                lightDuration += 1
                                stepFeedbackCount += 1
                            } label: {
                                Image(systemName: "plus")
                                    .font(.title3.weight(.semibold))
                                    .frame(width: 48, height: 48)
                            }
                            .buttonStyle(.glass)
                            .accessibilityLabel("增加分钟")
                        }

                        HStack(spacing: 8) {
                            ForEach(durationPresets, id: \.self) { preset in
                                Button(preset == 0 ? "仅打卡" : "\(Int(preset)) 分") {
                                    lightDuration = preset
                                    stepFeedbackCount += 1
                                }
                                .font(.caption.weight(.semibold))
                                .monospacedDigit()
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                                .tint(lightDuration == preset ? accent : .secondary)
                            }
                        }

                        Divider()

                        TextField(
                            phase == .warmup
                                ? "备注（选填，如：慢走坡度 3 + 肩袖激活）"
                                : "备注（选填，如：重点放松胸小肌与股四头肌）",
                            text: $lightNote
                        )
                        .font(.subheadline)
                    }
                }

                // Quick selectable item chips
                NornirCard {
                    VStack(alignment: .leading, spacing: 14) {
                        HStack {
                            Text(phase == .warmup ? "选择热身内容（选填，可多选）" : "选择拉伸部位（选填，可多选）")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.secondary)
                            Spacer()
                            if !selectedLightItemKeys.isEmpty {
                                Button("清空") {
                                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                        selectedLightItemKeys.removeAll()
                                    }
                                    stepFeedbackCount += 1
                                }
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(accent)
                            }
                        }

                        if phase == .stretch && !recommendedStretchItems.isEmpty {
                            VStack(alignment: .leading, spacing: 8) {
                                Label("根据今日训练推荐", systemImage: "sparkles")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(accent)

                                lightItemGrid(items: recommendedStretchItems, accent: accent)
                            }

                            Divider()
                        }

                        if phase == .warmup {
                            lightItemGrid(items: warmupItems, accent: accent)

                            if !warmupQuickCardioItems.isEmpty {
                                Divider()
                                VStack(alignment: .leading, spacing: 8) {
                                    Label("轻有氧热身（建议 5–10 分钟）", systemImage: "figure.walk")
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(.secondary)

                                    lightItemGrid(items: warmupQuickCardioItems, accent: accent)
                                }
                            }
                        } else {
                            let recommendedSet = Set(recommendedStretchItems.map(\.remoteKey))
                            let remaining = stretchItems.filter { !recommendedSet.contains($0.remoteKey) }
                            lightItemGrid(items: remaining, accent: accent)
                        }
                    }
                }

                // 1-tap save button
                Button {
                    recordLightPhase(phase: phase)
                } label: {
                    Label(buttonTitle, systemImage: "checkmark.circle.fill")
                        .font(.headline)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
                .buttonStyle(.glassProminent)
                .tint(accent)

                // Live list of today's items in this phase
                if !phaseLogsToday.isEmpty {
                    NornirCard {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("今日已记\(phase.title)（\(phaseLogsToday.count) 项）")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .monospacedDigit()

                            ForEach(phaseLogsToday) { item in
                                HStack {
                                    Text(item.equipmentNameSnapshot)
                                        .font(.subheadline.weight(.medium))
                                    Spacer()
                                    Text(item.formattedWeight)
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(accent)
                                        .monospacedDigit()
                                    Button(role: .destructive) {
                                        deleteLog(item)
                                    } label: {
                                        Image(systemName: "xmark.circle.fill")
                                            .foregroundStyle(.tertiary)
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityLabel("删除\(item.equipmentNameSnapshot)")
                                }
                            }
                        }
                    }
                }
            }
            .padding(16)
        }
        .background(Color(.systemGroupedBackground))
    }

    private func lightItemGrid(items: [GymEquipment], accent: Color) -> some View {
        LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
            ForEach(items) { item in
                let isSelected = selectedLightItemKeys.contains(item.remoteKey)
                Button {
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                        if let idx = selectedLightItemKeys.firstIndex(of: item.remoteKey) {
                            selectedLightItemKeys.remove(at: idx)
                        } else {
                            selectedLightItemKeys.append(item.remoteKey)
                        }
                    }
                    stepFeedbackCount += 1
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: isSelected ? "checkmark.circle.fill" : item.symbolName)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(isSelected ? .white : accent)
                        Text(item.name)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(isSelected ? .white : .primary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 9)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(
                        isSelected ? accent : Color(.tertiarySystemGroupedBackground),
                        in: RoundedRectangle(cornerRadius: 11, style: .continuous)
                    )
                    .contentShape(RoundedRectangle(cornerRadius: 11, style: .continuous))
                }
                .buttonStyle(.plain)
            }
        }
    }

    // MARK: - Mode 2: Cardio Logger (A3: Required Duration + Optional Metrics)

    private var cardioLoggerView: some View {
        let accent = NornirTheme.categoryColor(for: WorkoutPhase.cardio.colorToken)
        let activeMachine = selectedCardioEquipment ?? cardioEquipments.first
        let lastCardio = activeMachine.flatMap { lastHistoricalSet(for: $0, phase: .cardio) }
        let todayCardio = todayLogs(for: .cardio)
        let cardioSpec = CardioEquipmentSpec.resolve(
            equipmentKey: activeMachine?.remoteKey ?? "",
            equipmentName: activeMachine?.name ?? ""
        )
        let estKcal = estimatedCardioCalories(for: activeMachine)
        let displayKcal = Int((Double(caloriesText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? estKcal).rounded())
        let filledOptionalCount = cardioSpec.fields.filter { field in
            switch field.kind {
            case .incline: return !inclineText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            case .speed: return !speedText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            case .resistance: return !resistanceText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            case .distance: return !distanceText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            case .calories: return !caloriesText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            }
        }.count

        return ScrollView {
            VStack(spacing: 16) {
                // Quick cardio equipment selector strip
                VStack(alignment: .leading, spacing: 8) {
                    Text("有氧项目")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 4)

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(cardioEquipments) { eq in
                                let selected = eq.remoteKey == activeMachine?.remoteKey
                                Button {
                                    selectCardioEquipment(eq)
                                } label: {
                                    HStack(spacing: 6) {
                                        Image(systemName: eq.symbolName)
                                            .font(.caption.weight(.semibold))
                                        Text(eq.localizedName)
                                            .font(.subheadline.weight(.medium))
                                    }
                                    .padding(.horizontal, 13)
                                    .padding(.vertical, 9)
                                    .foregroundStyle(selected ? .white : .primary)
                                    .background(
                                        selected ? accent : Color(.secondarySystemGroupedBackground),
                                        in: Capsule()
                                    )
                                    .contentShape(Capsule())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }

                if let lastCardio {
                    HStack {
                        Label("上次记录：\(lastCardio.formattedSummary)", systemImage: "clock.arrow.circlepath")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                            .lineLimit(1)
                        Spacer()
                        Text(DayKeyFormatter.shortDateTitle(for: targetDate))
                            .font(.caption)
                            .foregroundStyle(.tertiary)
                    }
                    .padding(.horizontal, 4)
                }

                // Required: Duration card
                NornirCard {
                    VStack(spacing: 14) {
                        HStack {
                            Text("时长（必填）")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.secondary)
                            Spacer()
                            if let activeMachine {
                                Text(activeMachine.localizedName)
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(accent)
                            }
                        }

                        HStack(spacing: 16) {
                            Button {
                                cardioMinutes = max(1, cardioMinutes - 5)
                                stepFeedbackCount += 1
                            } label: {
                                Image(systemName: "minus")
                                    .font(.title3.weight(.semibold))
                                    .frame(width: 48, height: 48)
                            }
                            .buttonStyle(.glass)
                            .accessibilityLabel("减少 5 分钟")

                            VStack(spacing: 2) {
                                TextField("30", value: $cardioMinutes, format: .number)
                                    .keyboardType(.decimalPad)
                                    .multilineTextAlignment(.center)
                                    .font(.system(size: 38, weight: .bold, design: .rounded))
                                    .monospacedDigit()
                                Text(displayKcal > 0 ? "分钟 · 预计消耗 \(displayKcal) kcal" : "分钟")
                                    .font(.caption)
                                    .foregroundStyle(displayKcal > 0 ? accent : .secondary)
                                    .monospacedDigit()
                            }
                            .frame(maxWidth: .infinity)

                            Button {
                                cardioMinutes += 5
                                stepFeedbackCount += 1
                            } label: {
                                Image(systemName: "plus")
                                    .font(.title3.weight(.semibold))
                                    .frame(width: 48, height: 48)
                            }
                            .buttonStyle(.glass)
                            .accessibilityLabel("增加 5 分钟")
                        }

                        HStack(spacing: 8) {
                            ForEach([15, 20, 30, 40, 45, 60], id: \.self) { preset in
                                Button("\(preset)") {
                                    cardioMinutes = Double(preset)
                                    stepFeedbackCount += 1
                                }
                                .font(.caption.weight(.semibold))
                                .monospacedDigit()
                                .buttonStyle(.bordered)
                                .controlSize(.small)
                                .tint(Int(cardioMinutes) == preset ? accent : .secondary)
                            }
                        }
                    }
                }

                // Optional: Intensity / Incline / Speed / Distance / Calories
                NornirCard {
                    DisclosureGroup(isExpanded: $showCardioOptionalMetrics) {
                        VStack(spacing: 12) {
                            LazyVGrid(
                                columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)],
                                spacing: 10
                            ) {
                                ForEach(cardioSpec.fields) { field in
                                    let placeholder = (field.kind == .calories && estKcal > 0) ? "~\(Int(estKcal.rounded()))" : field.placeholder
                                    optionalMetricField(
                                        kind: field.kind,
                                        title: field.localizedFullLabel,
                                        placeholder: placeholder,
                                        unit: field.unit,
                                        text: Binding(
                                            get: {
                                                switch field.kind {
                                                case .incline: return inclineText
                                                case .speed: return speedText
                                                case .resistance: return resistanceText
                                                case .distance: return distanceText
                                                case .calories: return caloriesText
                                                }
                                            },
                                            set: { v in
                                                switch field.kind {
                                                case .incline: inclineText = v
                                                case .speed: speedText = v
                                                case .resistance: resistanceText = v
                                                case .distance: distanceText = v
                                                case .calories:
                                                    caloriesText = v
                                                    isCaloriesManuallyEdited = !v.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                                }
                                                syncAutoCardioCaloriesIfNeeded(for: activeMachine)
                                            }
                                        ),
                                        decimal: field.isDecimal
                                    )
                                }
                            }
                            .padding(.top, 10)

                            TextField("备注（选填，如：心率 135 区间二爬坡）", text: $cardioNote)
                                .font(.subheadline)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 8)
                                .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                            if filledOptionalCount > 0 || !cardioNote.isEmpty {
                                HStack {
                                    Spacer()
                                    Button("清空选填参数") {
                                        clearCardioOptionals()
                                        stepFeedbackCount += 1
                                    }
                                    .font(.caption.weight(.medium))
                                    .foregroundStyle(.secondary)
                                }
                            }
                        }
                    } label: {
                        HStack {
                            Text("强度与数据（全部选填）")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.primary)
                            Spacer()
                            Text(filledOptionalCount > 0 ? "已填 \(filledOptionalCount) 项" : "不填可直接保存")
                                .font(.caption)
                                .foregroundStyle(filledOptionalCount > 0 ? accent : .secondary)
                                .monospacedDigit()
                        }
                    }
                    .tint(accent)
                }

                // Primary 1-tap record button
                Button {
                    if let activeMachine {
                        recordCardio(for: activeMachine)
                    }
                } label: {
                    Label(
                        "记录有氧（\(WorkoutSetLog.cleanNumber(max(0, cardioMinutes))) 分钟）",
                        systemImage: "checkmark.circle.fill"
                    )
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
                }
                .buttonStyle(.glassProminent)
                .tint(accent)
                .disabled(activeMachine == nil || cardioMinutes <= 0)

                // Today's logged cardio sessions
                if !todayCardio.isEmpty {
                    NornirCard {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("今日已记有氧（\(todayCardio.count) 项）")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .monospacedDigit()

                            ForEach(todayCardio) { item in
                                HStack(alignment: .top) {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(item.equipmentNameSnapshot)
                                            .font(.subheadline.weight(.semibold))
                                        Text(item.formattedSummary)
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                            .monospacedDigit()
                                    }
                                    Spacer()
                                    Button(role: .destructive) {
                                        deleteLog(item)
                                    } label: {
                                        Image(systemName: "xmark.circle.fill")
                                            .foregroundStyle(.tertiary)
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityLabel("删除\(item.equipmentNameSnapshot)")
                                }
                            }
                        }
                    }
                }
            }
            .padding(16)
        }
        .background(Color(.systemGroupedBackground))
        .onChange(of: cardioMinutes) { _, _ in
            syncAutoCardioCaloriesIfNeeded(for: activeMachine)
        }
    }

    private func optionalMetricField(
        kind: CardioMetricKind,
        title: String,
        placeholder: String,
        unit: String,
        text: Binding<String>,
        decimal: Bool
    ) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
            HStack(spacing: 4) {
                TextField(placeholder, text: text)
                    .keyboardType(decimal ? .decimalPad : .numberPad)
                    .font(.subheadline.weight(.semibold))
                    .monospacedDigit()
                    .focused($focusedCardioMetric, equals: kind)
                    .frame(maxWidth: .infinity)
                Text(unit)
                    .font(.caption2)
                    .foregroundStyle(.tertiary)
            }
            .padding(.horizontal, 10)
            .frame(minHeight: 40)
            .background(
                Color(.tertiarySystemGroupedBackground),
                in: RoundedRectangle(cornerRadius: 10, style: .continuous)
            )
            .contentShape(Rectangle())
            .onTapGesture {
                focusedCardioMetric = kind
            }
        }
    }

    // MARK: - Mode 3: Strength Equipment Picker & Fast Weight × Reps Logger

    private var strengthEquipmentPickerView: some View {
        VStack(spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    categoryButton(title: "全部部位", key: nil, color: NornirTheme.trainAccent)
                    ForEach(strengthCategories) { cat in
                        categoryButton(
                            title: cat.name,
                            key: cat.remoteKey,
                            color: NornirTheme.categoryColor(for: cat.colorToken)
                        )
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
            }
            .background(Color(.systemGroupedBackground))

            List {
                if searchText.isEmpty && selectedCategoryKey == nil && !recentStrengthEquipments.isEmpty {
                    Section("最近常用") {
                        ForEach(recentStrengthEquipments) { eq in
                            equipmentRow(eq)
                        }
                    }
                }

                Section(
                    selectedCategoryKey == nil
                        ? "力量器械"
                        : (strengthCategories.first { $0.remoteKey == selectedCategoryKey }?.name ?? "器械")
                ) {
                    ForEach(filteredStrengthEquipments) { eq in
                        equipmentRow(eq)
                    }
                }
            }
            .listStyle(.insetGrouped)
            .searchable(text: $searchText, prompt: "搜索器械（如：高位下拉、史密斯）")
        }
    }

    private func categoryButton(title: String, key: String?, color: Color) -> some View {
        let active = selectedCategoryKey == key
        return Button {
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                selectedCategoryKey = key
            }
            stepFeedbackCount += 1
        } label: {
            Text(title)
                .font(.caption.weight(.semibold))
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .foregroundStyle(active ? .white : .primary)
                .background(active ? color : Color(.secondarySystemGroupedBackground), in: Capsule())
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    private func equipmentRow(_ eq: GymEquipment) -> some View {
        let cat = activeCategories.first { $0.remoteKey == eq.categoryKey }
        let tint = NornirTheme.categoryColor(for: cat?.colorToken ?? "mint")
        let last = lastHistoricalSet(for: eq, phase: .strength)

        return Button {
            selectStrengthEquipment(eq)
        } label: {
            HStack(spacing: 12) {
                Image(systemName: eq.symbolName)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(tint)
                    .frame(width: 34, height: 34)
                    .background(tint.opacity(0.14), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                VStack(alignment: .leading, spacing: 2) {
                    Text(eq.name)
                        .font(.body.weight(.medium))
                        .foregroundStyle(.primary)
                    if let last {
                        Text("上次：\(last.formattedSummary)")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                    } else if !eq.aliases.isEmpty {
                        Text(eq.aliases)
                            .font(.caption)
                            .foregroundStyle(.tertiary)
                            .lineLimit(1)
                    }
                }

                Spacer(minLength: 8)

                Image(systemName: "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.tertiary)
            }
            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            .contentShape(Rectangle())
        }
        .tint(.primary)
    }

    private func strengthSetEntryView(for equipment: GymEquipment) -> some View {
        let setsToday = todaySets(for: equipment)
        let last = lastHistoricalSet(for: equipment, phase: .strength)
        let increment = max(0.5, equipment.defaultIncrement)

        return ScrollView {
            VStack(spacing: 16) {
                if let last {
                    HStack {
                        Label("上次记录：\(last.formattedSummary)", systemImage: "clock.arrow.circlepath")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                        Spacer()
                        Button {
                            showEquipmentHistory = true
                        } label: {
                            Label("历史进度", systemImage: "chart.xyaxis.line")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(NornirTheme.trainAccent)
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.horizontal, 4)
                }

                NornirCard {
                    VStack(spacing: 14) {
                        HStack {
                            Text(unit == "min" ? "时长" : "重量")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.secondary)
                            Spacer()
                            Picker("单位", selection: $unit) {
                                Text("kg").tag("kg")
                                Text("lb").tag("lb")
                                Text("片").tag("片")
                                Text("分钟").tag("min")
                            }
                            .pickerStyle(.segmented)
                            .frame(width: 190)
                        }

                        if unit != "min" {
                            Toggle("自重（不加负重）", isOn: $isBodyweight)
                                .font(.subheadline)
                                .tint(NornirTheme.trainAccent)
                        }

                        if !isBodyweight || unit == "min" {
                            HStack(spacing: 16) {
                                Button {
                                    weight = max(0, weight - increment)
                                    stepFeedbackCount += 1
                                } label: {
                                    Image(systemName: "minus")
                                        .font(.title3.weight(.semibold))
                                        .frame(width: 48, height: 48)
                                }
                                .buttonStyle(.glass)
                                .accessibilityLabel("减少重量")

                                VStack(spacing: 2) {
                                    TextField("0", value: $weight, format: .number)
                                        .keyboardType(.decimalPad)
                                        .multilineTextAlignment(.center)
                                        .font(.system(size: 38, weight: .bold, design: .rounded))
                                        .monospacedDigit()
                                    Text(unit == "min" ? "分钟" : unit)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                .frame(maxWidth: .infinity)

                                Button {
                                    weight += increment
                                    stepFeedbackCount += 1
                                } label: {
                                    Image(systemName: "plus")
                                        .font(.title3.weight(.semibold))
                                        .frame(width: 48, height: 48)
                                }
                                .buttonStyle(.glass)
                                .accessibilityLabel("增加重量")
                            }

                            HStack(spacing: 8) {
                                ForEach([increment, increment * 2], id: \.self) { delta in
                                    Button("+\(WorkoutSetLog.cleanNumber(delta))") {
                                        weight += delta
                                        stepFeedbackCount += 1
                                    }
                                    .font(.caption.weight(.semibold))
                                    .buttonStyle(.bordered)
                                    .controlSize(.small)
                                    .tint(NornirTheme.trainAccent)
                                }
                            }
                        }
                    }
                }

                if unit != "min" {
                    NornirCard {
                        VStack(spacing: 14) {
                            HStack {
                                Text("本次数量（次数）")
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(.secondary)
                                Spacer()
                            }

                            HStack(spacing: 16) {
                                Button {
                                    reps = max(1, reps - 1)
                                    stepFeedbackCount += 1
                                } label: {
                                    Image(systemName: "minus")
                                        .font(.title3.weight(.semibold))
                                        .frame(width: 48, height: 48)
                                }
                                .buttonStyle(.glass)
                                .accessibilityLabel("减少次数")

                                VStack(spacing: 2) {
                                    Text("\(reps)")
                                        .font(.system(size: 38, weight: .bold, design: .rounded))
                                        .monospacedDigit()
                                    Text("次")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                .frame(maxWidth: .infinity)

                                Button {
                                    reps += 1
                                    stepFeedbackCount += 1
                                } label: {
                                    Image(systemName: "plus")
                                        .font(.title3.weight(.semibold))
                                        .frame(width: 48, height: 48)
                                }
                                .buttonStyle(.glass)
                                .accessibilityLabel("增加次数")
                            }

                            HStack(spacing: 8) {
                                ForEach([6, 8, 10, 12, 15, 20], id: \.self) { preset in
                                    Button("\(preset)") {
                                        reps = preset
                                        stepFeedbackCount += 1
                                    }
                                    .font(.caption.weight(.semibold))
                                    .monospacedDigit()
                                    .buttonStyle(.bordered)
                                    .controlSize(.small)
                                    .tint(reps == preset ? NornirTheme.trainAccent : .secondary)
                                }
                            }
                        }
                    }
                }

                Button {
                    recordStrengthSet(for: equipment)
                } label: {
                    Label("记录第 \(setsToday.count + 1) 组", systemImage: "checkmark.circle.fill")
                        .font(.headline)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
                .buttonStyle(.glassProminent)
                .tint(NornirTheme.trainAccent)

                if !setsToday.isEmpty {
                    NornirCard {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("今日已记（\(setsToday.count) 组）")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .monospacedDigit()

                            ForEach(Array(setsToday.enumerated()), id: \.element.id) { idx, item in
                                HStack {
                                    Text("第 \(idx + 1) 组")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .frame(width: 48, alignment: .leading)
                                    Text(item.formattedSummary)
                                        .font(.subheadline.weight(.semibold))
                                        .monospacedDigit()
                                    if item.isPR {
                                        Label("新 PR", systemImage: "crown.fill")
                                            .font(.caption2.weight(.bold))
                                            .foregroundStyle(.orange)
                                    }
                                    Spacer()
                                    Button(role: .destructive) {
                                        deleteLog(item)
                                    } label: {
                                        Image(systemName: "xmark.circle.fill")
                                            .foregroundStyle(.tertiary)
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityLabel("删除第\(idx + 1)组")
                                }
                            }
                        }
                    }
                }
            }
            .padding(16)
        }
        .background(Color(.systemGroupedBackground))
    }

    // MARK: - State Setup & Helpers

    private func configureInitialState() {
        switch selectedPhase {
        case .strength:
            if let initial = initialEquipment {
                selectStrengthEquipment(initial)
            }
        case .cardio:
            if let initial = initialEquipment {
                selectCardioEquipment(initial)
            } else {
                prepareDefaultCardioMachine()
            }
        case .warmup:
            lightDuration = 8
            if let initial = initialEquipment {
                selectedLightItemKeys = [initial.remoteKey]
            }
        case .stretch:
            lightDuration = 10
            if let initial = initialEquipment {
                selectedLightItemKeys = [initial.remoteKey]
            }
        }
    }

    private func handlePhaseChange(to newPhase: WorkoutPhase) {
        stepFeedbackCount += 1
        switch newPhase {
        case .warmup:
            selectedEquipment = nil
            selectedLightItemKeys.removeAll()
            lightDuration = 8
            lightNote = ""
        case .stretch:
            selectedEquipment = nil
            selectedLightItemKeys.removeAll()
            lightDuration = 10
            lightNote = ""
        case .cardio:
            selectedEquipment = nil
            prepareDefaultCardioMachine()
        case .strength:
            selectedEquipment = nil
            selectedCategoryKey = nil
        }
    }

    private func defaultCategoryKey(for phase: WorkoutPhase) -> String {
        switch phase {
        case .warmup: return "cat-warmup"
        case .cardio: return "cat-cardio"
        case .stretch: return "cat-stretch"
        case .strength: return selectedCategoryKey ?? "cat-chest"
        }
    }

    private func selectedLightEquipments(for phase: WorkoutPhase) -> [GymEquipment] {
        let pool = phase == .warmup ? (warmupItems + warmupQuickCardioItems) : stretchItems
        let byKey = Dictionary(uniqueKeysWithValues: pool.map { ($0.remoteKey, $0) })
        return selectedLightItemKeys.compactMap { byKey[$0] }
    }

    private func prepareDefaultCardioMachine() {
        let lastUsedCardio = cardioEquipments
            .filter { $0.lastUsedAt != nil }
            .sorted { ($0.lastUsedAt ?? .distantPast) > ($1.lastUsedAt ?? .distantPast) }
            .first
        if let target = selectedCardioEquipment ?? lastUsedCardio ?? cardioEquipments.first {
            selectCardioEquipment(target)
        }
    }

    private func selectCardioEquipment(_ eq: GymEquipment) {
        withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
            selectedCardioEquipment = eq
        }
        isCaloriesManuallyEdited = false
        if let last = lastHistoricalSet(for: eq, phase: .cardio) {
            cardioMinutes = last.durationMinutes > 0 ? last.durationMinutes : 30
            inclineText = last.inclinePercent > 0 ? WorkoutSetLog.cleanNumber(last.inclinePercent) : ""
            speedText = last.speedKmh > 0 ? WorkoutSetLog.cleanNumber(last.speedKmh) : ""
            resistanceText = last.resistanceLevel > 0 ? String(last.resistanceLevel) : ""
            distanceText = last.distanceKm > 0 ? WorkoutSetLog.cleanNumber(last.distanceKm) : ""
            let est = estimatedCardioCalories(for: eq)
            if last.caloriesBurned > 0 {
                caloriesText = String(Int(last.caloriesBurned.rounded()))
            } else if est > 0 {
                caloriesText = String(Int(est.rounded()))
            } else {
                caloriesText = ""
            }
            cardioNote = ""
            showCardioOptionalMetrics = !last.cardioMetricsTags.isEmpty
        } else {
            cardioMinutes = 30
            clearCardioOptionals()
            syncAutoCardioCaloriesIfNeeded(for: eq)
            showCardioOptionalMetrics = false
        }
        stepFeedbackCount += 1
    }

    private func clearCardioOptionals() {
        inclineText = ""
        speedText = ""
        resistanceText = ""
        distanceText = ""
        caloriesText = ""
        isCaloriesManuallyEdited = false
        cardioNote = ""
    }

    private func selectStrengthEquipment(_ eq: GymEquipment) {
        withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
            selectedEquipment = eq
        }
        if let last = lastHistoricalSet(for: eq, phase: .strength) {
            weight = last.weight
            reps = max(1, last.reps)
            unit = last.unit
            isBodyweight = last.weight <= 0 && last.unit != "min"
        } else {
            unit = eq.defaultUnit
            isBodyweight = eq.isBodyweight
            weight = eq.defaultUnit == "min" ? 5 : (eq.isBodyweight ? 0 : eq.defaultIncrement * 4)
            reps = 12
        }
        stepFeedbackCount += 1
    }

    private func resolvedPerformedDate() -> Date {
        let now = Date()
        let cal = Calendar.current
        let timeComps = cal.dateComponents([.hour, .minute, .second], from: now)
        let dayStart = DayKeyFormatter.startOfDay(targetDate)
        return cal.date(
            bySettingHour: timeComps.hour ?? 12,
            minute: timeComps.minute ?? 0,
            second: timeComps.second ?? 0,
            of: dayStart
        ) ?? targetDate
    }

    private func parsePositiveDouble(_ text: String) -> Double {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")
        guard let value = Double(cleaned), value > 0 else { return 0 }
        return value
    }

    private func parsePositiveInt(_ text: String) -> Int {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let value = Int(cleaned), value > 0 else { return 0 }
        return value
    }

    // MARK: - Persistence Actions

    private func recordLightPhase(phase: WorkoutPhase) {
        let performedAt = resolvedPerformedDate()
        let chosen = selectedLightEquipments(for: phase)
        let trimmedNote = lightNote.trimmingCharacters(in: .whitespacesAndNewlines)

        let equipmentKey: String
        let displayName: String
        let categoryKey = phase == .warmup ? "cat-warmup" : "cat-stretch"

        if chosen.isEmpty {
            equipmentKey = phase == .warmup ? "eq-warmup-general" : "eq-stretch-general"
            displayName = phase == .warmup ? "综合热身打卡" : "全身拉伸打卡"
        } else if chosen.count == 1, let only = chosen.first {
            equipmentKey = only.remoteKey
            displayName = only.name
            only.lastUsedAt = Date()
        } else {
            equipmentKey = chosen[0].remoteKey
            displayName = chosen.map(\.name).joined(separator: " · ")
            for item in chosen {
                item.lastUsedAt = Date()
            }
        }

        let newLog = WorkoutSetLog(
            performedAt: performedAt,
            equipmentKey: equipmentKey,
            equipmentNameSnapshot: displayName,
            categoryKeySnapshot: categoryKey,
            phase: phase,
            setIndex: todayLogs(for: phase).count + 1,
            weight: max(0, lightDuration),
            unit: "min",
            reps: 1,
            note: trimmedNote,
            isPR: false,
            sessionId: sessionId,
            sessionItemId: sessionItemId
        )

        modelContext.insert(newLog)
        try? modelContext.save()
        loggedFeedbackCount += 1

        // Reset selection so user can immediately add another item or tap 完成
        selectedLightItemKeys.removeAll()
        lightNote = ""
        syncCalendar(withAdditional: newLog)
    }

    private func recordCardio(for equipment: GymEquipment) {
        let performedAt = resolvedPerformedDate()
        let cleanedCal = caloriesText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")
        let resolvedKcal = Double(cleanedCal).map { max(0, $0) } ?? estimatedCardioCalories(for: equipment)
        let newLog = WorkoutSetLog(
            performedAt: performedAt,
            equipmentKey: equipment.remoteKey,
            equipmentNameSnapshot: equipment.name,
            categoryKeySnapshot: equipment.categoryKey,
            phase: .cardio,
            setIndex: todayLogs(for: .cardio).count + 1,
            weight: max(1, cardioMinutes),
            unit: "min",
            reps: 1,
            note: cardioNote.trimmingCharacters(in: .whitespacesAndNewlines),
            isPR: false,
            sessionId: sessionId,
            sessionItemId: sessionItemId,
            inclinePercent: parsePositiveDouble(inclineText),
            speedKmh: parsePositiveDouble(speedText),
            resistanceLevel: parsePositiveInt(resistanceText),
            distanceKm: parsePositiveDouble(distanceText),
            caloriesBurned: resolvedKcal
        )

        equipment.lastUsedAt = Date()
        modelContext.insert(newLog)
        try? modelContext.save()
        loggedFeedbackCount += 1
        cardioNote = ""
        syncCalendar(withAdditional: newLog)
    }

    private func recordStrengthSet(for equipment: GymEquipment) {
        let effectiveWeight = (isBodyweight && unit != "min") ? 0 : max(0, weight)
        let prevBest = maxHistoricalWeight(for: equipment)
        let isNewPR = unit != "min" && effectiveWeight > 0 && prevBest > 0 && effectiveWeight > prevBest

        let performedAt = resolvedPerformedDate()
        let setsCount = todaySets(for: equipment).count
        let newLog = WorkoutSetLog(
            performedAt: performedAt,
            equipmentKey: equipment.remoteKey,
            equipmentNameSnapshot: equipment.name,
            categoryKeySnapshot: equipment.categoryKey,
            phase: .strength,
            setIndex: setsCount + 1,
            weight: effectiveWeight,
            unit: unit,
            reps: unit == "min" ? 1 : max(1, reps),
            note: note,
            isPR: isNewPR,
            sessionId: sessionId,
            sessionItemId: sessionItemId
        )

        equipment.lastUsedAt = Date()
        modelContext.insert(newLog)
        WorkoutPlanResolver.recomputePRFlags(for: equipment.remoteKey, unit: unit, in: allLogs + [newLog])
        try? modelContext.save()
        loggedFeedbackCount += 1
        syncCalendar(withAdditional: newLog)
    }

    private func deleteLog(_ item: WorkoutSetLog) {
        let remaining = todayAllLogs.filter { $0.id != item.id }
        modelContext.delete(item)
        try? modelContext.save()
        Task {
            await CalendarSyncService.shared.syncWorkoutDay(day: targetDate, logs: remaining)
        }
    }

    private func syncCalendar(withAdditional newLog: WorkoutSetLog) {
        let targetKey = DayKeyFormatter.dayKey(for: newLog.performedAt)
        let freshLogs = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? (allLogs + [newLog])
        let updatedDayLogs = freshLogs.filter { $0.dayKey == targetKey }
        Task {
            await CalendarSyncService.shared.syncWorkoutDay(day: newLog.performedAt, logs: updatedDayLogs)
        }
    }
}
