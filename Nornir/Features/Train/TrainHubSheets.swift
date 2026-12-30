import SwiftData
import SwiftUI

// MARK: - 1. Create / Edit Workout Task Sheet (Streamlined, Zero Nested Sub-Modals)

struct WorkoutTaskBuilderSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Query(sort: \EquipmentCategory.sortOrder) private var categories: [EquipmentCategory]
    @Query(sort: \GymEquipment.sortOrder) private var equipments: [GymEquipment]
    @Query(sort: \WorkoutSetLog.performedAt, order: .reverse) private var allLogs: [WorkoutSetLog]
    @Query(sort: \WorkoutTemplate.sortOrder) private var templates: [WorkoutTemplate]
    @Query private var allSessions: [WorkoutSession]

    let targetDate: Date
    let existingSession: WorkoutSession?
    let prefillTitle: String
    let prefillTemplateKey: String?
    let prefillItems: [WorkoutSessionItem]
    let isAdditionalSessionToday: Bool
    let onStartSession: (WorkoutSession) -> Void

    @State private var title: String = ""
    @State private var templateKey: String? = nil
    @State private var items: [WorkoutSessionItem] = []
    @State private var didInitialize = false

    @State private var showExercisePicker = false
    @State private var pendingTemplateForChoice: WorkoutTemplate? = nil
    @State private var showDeletePlanConfirm = false
    @State private var hapticTick: Int = 0
    @FocusState private var isFieldFocused: Bool

    private var targetDayKey: String {
        DayKeyFormatter.dayKey(for: targetDate)
    }

    private var isToday: Bool {
        Calendar.current.isDateInToday(targetDate)
    }

    private var hasActiveSessionElsewhere: Bool {
        allSessions.contains { sess in
            sess.status == .inProgress && sess.id != existingSession?.id
        }
    }

    private var navigationTitleText: String {
        if isAdditionalSessionToday { return "新建一场训练" }
        if existingSession != nil {
            return isToday ? "调整今日训练" : "调整 \(DayKeyFormatter.monthDayLabel(for: targetDate)) 训练"
        }
        return isToday ? "新建今日训练" : "新建 \(DayKeyFormatter.monthDayLabel(for: targetDate)) 训练"
    }

    private var equipmentByKey: [String: GymEquipment] {
        Dictionary(uniqueKeysWithValues: equipments.map { ($0.remoteKey, $0) })
    }

    private var totalStrengthSets: Int {
        items.filter { !$0.isTimed }.reduce(0) { $0 + $1.targetSetsCount }
    }

    private var totalTimedMinutes: Double {
        items.filter(\.isTimed).reduce(0) { $0 + $1.targetMinutes }
    }

    private var summaryLine: String {
        guard !items.isEmpty else { return "动作清单" }
        var parts: [String] = ["\(items.count) 个动作"]
        if totalStrengthSets > 0 { parts.append("\(totalStrengthSets) 组") }
        if totalTimedMinutes > 0 { parts.append("\(WorkoutSetLog.cleanNumber(totalTimedMinutes)) 分钟") }
        return parts.joined(separator: " · ")
    }

    private var resolvedTaskTitle: String {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return trimmed }
        if let first = items.first {
            return items.count == 1 ? first.equipmentName : "训练计划"
        }
        return "训练计划"
    }

    var body: some View {
        NavigationStack {
            List {
                // Section 1: Clean Title + 1-Tap Template Quick Strip (Zero Secondary Modal!)
                Section {
                    TextField("训练名称（如：胸 + 三头，可留空自动命名）", text: $title)
                        .font(.body.weight(.medium))
                        .focused($isFieldFocused)

                    if !templates.isEmpty {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("一键套用模板")
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.secondary)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(templates) { tpl in
                                        let isSelected = templateKey == tpl.remoteKey && !items.isEmpty
                                        Button {
                                            handleTemplateTap(tpl)
                                        } label: {
                                            Text(tpl.name)
                                                .font(.caption.weight(.semibold))
                                                .foregroundStyle(isSelected ? .white : .primary)
                                                .padding(.horizontal, 12)
                                                .padding(.vertical, 7)
                                                .background(
                                                    isSelected
                                                        ? NornirTheme.trainFilledAccent
                                                        : Color(.tertiarySystemGroupedBackground),
                                                    in: Capsule()
                                                )
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                            }
                        }
                        .padding(.vertical, 4)
                    }
                }

                // Section 2: Inline Configurable Exercises List (Zero Third-Level Target Sheet!)
                Section {
                    if items.isEmpty {
                        Button {
                            showExercisePicker = true
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: "plus.circle.fill")
                                    .font(.title3)
                                    .foregroundStyle(NornirTheme.trainAccent)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("从动作库挑选动作")
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.primary)
                                    Text("也可先在上方一键套用模板，再按需增删。")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(.tertiary)
                            }
                            .padding(.vertical, 6)
                        }
                        .buttonStyle(.plain)
                    } else {
                        ForEach(Array(items.enumerated()), id: \.element.id) { idx, item in
                            inlineTaskItemRow(idx: idx, item: item)
                        }
                        .onDelete { offsets in
                            items.remove(atOffsets: offsets)
                            hapticTick += 1
                        }
                        .onMove { from, to in
                            items.move(fromOffsets: from, toOffset: to)
                            hapticTick += 1
                        }

                        Button {
                            showExercisePicker = true
                        } label: {
                            Label("继续添加动作", systemImage: "plus.circle.fill")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(NornirTheme.trainAccent)
                        }
                    }
                } header: {
                    Text(summaryLine)
                        .monospacedDigit()
                } footer: {
                    if !items.isEmpty {
                        Text("行内可直接微调组数、次数或时长；左滑移除，长按拖动排序。仅影响本次任务，不改动原模板。")
                    }
                }

                if existingSession != nil {
                    Section {
                        Button(role: .destructive) {
                            showDeletePlanConfirm = true
                        } label: {
                            Label("删除此训练计划", systemImage: "trash")
                                .frame(maxWidth: .infinity, alignment: .center)
                        }
                    }
                }
            }
            .listStyle(.insetGrouped)
            .scrollDismissesKeyboard(.interactively)
            .safeAreaInset(edge: .bottom) {
                VStack(spacing: 6) {
                    if hasActiveSessionElsewhere {
                        Text("当前已有训练正在进行，可先存为待开始计划")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Button {
                        isFieldFocused = false
                        if hasActiveSessionElsewhere {
                            saveAsPlannedAndDismiss()
                        } else {
                            startTask()
                        }
                    } label: {
                        Text(hasActiveSessionElsewhere ? "存为待开始计划" : "开始执行训练")
                            .font(.headline)
                            .frame(maxWidth: .infinity, minHeight: 24)
                    }
                    .buttonStyle(.glassProminent)
                    .controlSize(.large)
                    .buttonBorderShape(.capsule)
                    .tint(NornirTheme.trainFilledAccent)
                    .disabled(items.isEmpty)
                    .padding(.horizontal, NornirTheme.spacingMD)
                    .padding(.top, hasActiveSessionElsewhere ? 2 : 10)
                    .padding(.bottom, 10)
                }
                .padding(.top, hasActiveSessionElsewhere ? 8 : 0)
                .background(.bar)
            }
            .navigationTitle(navigationTitleText)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("存为计划") {
                        isFieldFocused = false
                        saveAsPlannedAndDismiss()
                    }
                    .fontWeight(.semibold)
                    .disabled(items.isEmpty)
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("完成") {
                        isFieldFocused = false
                    }
                    .fontWeight(.semibold)
                }
            }
            .onAppear {
                if !didInitialize {
                    didInitialize = true
                    if let existing = existingSession {
                        title = existing.title
                        templateKey = existing.templateKey
                        items = existing.plannedItems
                    } else {
                        title = prefillTitle
                        templateKey = prefillTemplateKey
                        items = prefillItems
                    }
                }
            }
            .sheet(isPresented: $showExercisePicker) {
                SessionExercisePickerSheet(
                    categories: categories.filter { !$0.isArchived },
                    equipments: equipments.filter { !$0.isArchived },
                    allLogs: allLogs,
                    allowsMultiSelect: true
                ) { selected in
                    let newItems = selected.map { WorkoutPlanResolver.buildSessionItem(for: $0, allLogs: allLogs) }
                    items.append(contentsOf: newItems)
                    if title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, let first = selected.first {
                        title = selected.count == 1 ? first.name : "自由力量训练"
                    }
                    hapticTick += 1
                }
            }
            .confirmationDialog(
                "导入「\(pendingTemplateForChoice?.name ?? "")」",
                isPresented: Binding(
                    get: { pendingTemplateForChoice != nil },
                    set: { if !$0 { pendingTemplateForChoice = nil } }
                ),
                titleVisibility: .visible
            ) {
                if let tpl = pendingTemplateForChoice {
                    Button("替换当前清单") {
                        applyTemplate(tpl, replaceExisting: true)
                        pendingTemplateForChoice = nil
                    }
                    Button("追加到当前清单") {
                        applyTemplate(tpl, replaceExisting: false)
                        pendingTemplateForChoice = nil
                    }
                }
                Button("取消", role: .cancel) {
                    pendingTemplateForChoice = nil
                }
            } message: {
                Text("当前已有 \(items.count) 个动作，请选择替换或追加。")
            }
            .confirmationDialog(
                "删除此训练计划？",
                isPresented: $showDeletePlanConfirm,
                titleVisibility: .visible
            ) {
                Button("删除计划", role: .destructive) {
                    if let existing = existingSession {
                        modelContext.delete(existing)
                        try? modelContext.save()
                    }
                    dismiss()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("将移除这个待开始的训练计划，不会影响已有训练记录或模板。")
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    // MARK: - Inline Task Item Row (No Sub-Modal Needed!)

    private func inlineTaskItemRow(idx: Int, item: WorkoutSessionItem) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text(item.equipmentName)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.primary)
                    .lineLimit(1)

                if item.phase != .strength {
                    Text(item.phase.title)
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(NornirTheme.trainAccent)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(NornirTheme.trainAccent.opacity(0.12), in: Capsule())
                }

                Spacer()
            }

            if item.isTimed {
                let mins = Int((item.rows.first?.weight ?? 20).rounded())
                HStack(spacing: 10) {
                    Text("目标时长")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Spacer()
                    compactStepperPill(
                        label: mins > 0 ? "\(mins) 分钟" : "仅打卡",
                        canDecrease: mins > 0,
                        canIncrease: mins < 180,
                        onDecrease: { updateTimedMinutes(at: idx, delta: -5) },
                        onIncrease: { updateTimedMinutes(at: idx, delta: 5) }
                    )
                }
            } else {
                let setsCount = item.targetSetsCount
                let defaultReps = item.rows.first?.reps ?? 10
                let defaultWeight = item.rows.first?.weight ?? 0

                HStack(spacing: 8) {
                    compactStepperPill(
                        label: "\(setsCount) 组",
                        canDecrease: setsCount > 1,
                        canIncrease: setsCount < 10,
                        onDecrease: { adjustStrengthSets(at: idx, delta: -1) },
                        onIncrease: { adjustStrengthSets(at: idx, delta: 1) }
                    )

                    compactStepperPill(
                        label: "\(defaultReps) 次",
                        canDecrease: defaultReps > 1,
                        canIncrease: defaultReps < 50,
                        onDecrease: { adjustStrengthReps(at: idx, delta: -1) },
                        onIncrease: { adjustStrengthReps(at: idx, delta: 1) }
                    )

                    Spacer(minLength: 4)

                    HStack(spacing: 3) {
                        TextField(
                            "0",
                            value: Binding(
                                get: { items.indices.contains(idx) ? (items[idx].rows.first?.weight ?? 0) : defaultWeight },
                                set: { newW in setStrengthWeight(at: idx, weight: max(0, newW)) }
                            ),
                            format: .number
                        )
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .font(.subheadline.weight(.semibold))
                        .monospacedDigit()
                        .focused($isFieldFocused)
                        .frame(width: 46)

                        Text(item.unit)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    .padding(.horizontal, 9)
                    .padding(.vertical, 5)
                    .background(Color(.tertiarySystemGroupedBackground), in: Capsule())
                }
            }
        }
        .padding(.vertical, 4)
    }

    private func compactStepperPill(
        label: String,
        canDecrease: Bool,
        canIncrease: Bool,
        onDecrease: @escaping () -> Void,
        onIncrease: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 0) {
            Button(action: onDecrease) {
                Image(systemName: "minus")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(canDecrease ? Color.primary : Color(.quaternaryLabel))
                    .frame(width: 26, height: 28)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(!canDecrease)

            Text(label)
                .font(.caption.weight(.semibold))
                .monospacedDigit()
                .frame(minWidth: 42)
                .multilineTextAlignment(.center)

            Button(action: onIncrease) {
                Image(systemName: "plus")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(canIncrease ? Color.primary : Color(.quaternaryLabel))
                    .frame(width: 26, height: 28)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(!canIncrease)
        }
        .background(Color(.tertiarySystemGroupedBackground), in: Capsule())
    }

    private func adjustStrengthSets(at idx: Int, delta: Int) {
        guard items.indices.contains(idx) else { return }
        let current = items[idx].rows
        let nextCount = max(1, min(10, current.count + delta))
        if nextCount > current.count {
            let templateRow = current.last ?? WorkoutSessionRow(weight: 20, reps: 10)
            items[idx].rows.append(contentsOf: Array(repeating: templateRow, count: nextCount - current.count))
        } else if nextCount < current.count {
            items[idx].rows = Array(current.prefix(nextCount))
        }
        hapticTick += 1
    }

    private func adjustStrengthReps(at idx: Int, delta: Int) {
        guard items.indices.contains(idx) else { return }
        let base = items[idx].rows.first?.reps ?? 10
        let nextReps = max(1, min(50, base + delta))
        items[idx].rows = items[idx].rows.map { WorkoutSessionRow(weight: $0.weight, reps: nextReps) }
        hapticTick += 1
    }

    private func setStrengthWeight(at idx: Int, weight: Double) {
        guard items.indices.contains(idx) else { return }
        items[idx].rows = items[idx].rows.map { WorkoutSessionRow(weight: weight, reps: $0.reps) }
    }

    private func updateTimedMinutes(at idx: Int, delta: Int) {
        guard items.indices.contains(idx) else { return }
        let cur = items[idx].rows.first?.weight ?? 20
        let nextVal = max(0, min(180, cur + Double(delta)))
        items[idx].rows = [WorkoutSessionRow(weight: nextVal, reps: 1)]
        hapticTick += 1
    }

    private func handleTemplateTap(_ tpl: WorkoutTemplate) {
        if items.isEmpty {
            applyTemplate(tpl, replaceExisting: true)
        } else {
            pendingTemplateForChoice = tpl
        }
    }

    private func applyTemplate(_ tpl: WorkoutTemplate, replaceExisting: Bool) {
        let built = WorkoutPlanResolver.buildSessionItems(
            from: tpl,
            allLogs: allLogs,
            equipmentsByKey: equipmentByKey
        )
        if replaceExisting {
            items = built
            title = tpl.name
            templateKey = tpl.remoteKey
        } else {
            items.append(contentsOf: built)
            if title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                title = tpl.name
            }
        }
        hapticTick += 1
    }

    private func upsertSession(status: WorkoutSessionStatus) -> WorkoutSession {
        let now = Date()
        if let existing = existingSession {
            existing.title = resolvedTaskTitle
            existing.templateKey = templateKey
            existing.plannedItems = items
            existing.status = status
            if status == .inProgress && existing.startedAt == nil {
                existing.startedAt = now
            }
            existing.updatedAt = now
            try? modelContext.save()
            return existing
        }

        let created = WorkoutSession(
            dayKey: targetDayKey,
            title: resolvedTaskTitle,
            templateKey: templateKey,
            status: status,
            plannedItems: items,
            startedAt: status == .inProgress ? now : nil,
            updatedAt: now
        )
        modelContext.insert(created)
        try? modelContext.save()
        return created
    }

    private func saveAsPlannedAndDismiss() {
        _ = upsertSession(status: .planned)
        hapticTick += 1
        dismiss()
    }

    private func startTask() {
        let session = upsertSession(status: .inProgress)
        hapticTick += 1
        onStartSession(session)
        dismiss()
    }
}

// MARK: - 2. Weekly Plan Editor Sheet (Zero Sub-Modal Popups — Native Inline Menus!)

private struct DayPlanDraft: Equatable {
    var title: String = ""
    var templateKey: String? = nil
    var isRestDay: Bool = false
    var preservesCustomSession: Bool = false
    var customSessionId: UUID? = nil
    var customActionSummary: String? = nil

    var displayText: String {
        if isRestDay { return "休息" }
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "未安排" : trimmed
    }
}

private enum WeeklyPlanScope: String, CaseIterable, Identifiable {
    case thisWeek = "仅本周"
    case repeatsWeekly = "每周重复"

    var id: String { rawValue }
}

struct WeeklyPlanEditorSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Query(sort: \WorkoutTemplate.sortOrder) private var templates: [WorkoutTemplate]
    @Query private var existingEntries: [WeeklyPlanEntry]
    @Query private var allSessions: [WorkoutSession]
    @Query private var allLogs: [WorkoutSetLog]

    let referenceDate: Date

    @State private var scope: WeeklyPlanScope = .thisWeek
    @State private var drafts: [Int: DayPlanDraft] = [:]
    @State private var didInitialize = false
    @State private var hapticTick: Int = 0

    private var weekDates: [Date] {
        DayKeyFormatter.weekDates(for: referenceDate)
    }

    private var weekStartKey: String {
        DayKeyFormatter.weekStartKey(for: referenceDate)
    }

    private func dayActualSummary(for dk: String) -> (isInProgress: Bool, isCompleted: Bool, title: String, detail: String?) {
        let daySessions = allSessions.filter { $0.dayKey == dk }
        if let active = daySessions.first(where: { $0.status == .inProgress }) {
            let t = active.title.trimmingCharacters(in: .whitespacesAndNewlines)
            return (true, false, t.isEmpty ? "训练中" : t, "进行中")
        }
        let completed = daySessions.filter { $0.status == .completed }
        if !completed.isEmpty {
            let t = completed.count == 1 ? completed[0].title.trimmingCharacters(in: .whitespacesAndNewlines) : ""
            return (false, true, t.isEmpty ? "已完成" : t, completed.count > 1 ? "完成 \(completed.count) 场" : "已完成")
        }
        let dayLogs = allLogs.filter { $0.dayKey == dk }
        if !dayLogs.isEmpty {
            let actionCount = Set(dayLogs.map(\.equipmentNameSnapshot)).count
            return (false, true, "计划外已练", "\(actionCount) 动作")
        }
        return (false, false, "", nil)
    }

    private func isDayLockedInCurrentScope(_ dk: String) -> Bool {
        guard scope == .thisWeek else { return false }
        let info = dayActualSummary(for: dk)
        return info.isCompleted || info.isInProgress
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    LabeledContent("排期范围", value: DayKeyFormatter.weekRangeFullLabel(for: referenceDate))
                        .monospacedDigit()

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            presetChip(title: "新手三练", subtitle: "一三五全身") {
                                applyBeginnerThreeDayPreset()
                            }
                            presetChip(title: "推拉腿三分化", subtitle: "一三五") {
                                applyPPLPreset()
                            }
                            presetChip(title: "清空本周", subtitle: nil, isDestructive: true) {
                                clearUncompletedDays()
                            }
                        }
                    }
                    .listRowInsets(EdgeInsets(top: 8, leading: 14, bottom: 8, trailing: 14))
                } header: {
                    Text("快捷排期")
                }

                Section {
                    ForEach(Array(weekDates.enumerated()), id: \.offset) { idx, date in
                        let weekday = idx + 1
                        let dk = DayKeyFormatter.dayKey(for: date)
                        let actual = dayActualSummary(for: dk)
                        let isLocked = isDayLockedInCurrentScope(dk)
                        let draft = drafts[weekday] ?? DayPlanDraft()

                        HStack(spacing: 10) {
                            Text(DayKeyFormatter.weekdayFullLabel(for: weekday))
                                .font(.body.weight(.medium))
                                .frame(width: 38, alignment: .leading)

                            VStack(alignment: .leading, spacing: 1) {
                                Text("\(Calendar.current.component(.day, from: date))日")
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                                if scope == .repeatsWeekly && (actual.isCompleted || actual.isInProgress) {
                                    Text(actual.isInProgress ? "本周训练中" : "本周已练")
                                        .font(.caption2.weight(.medium))
                                        .foregroundStyle(NornirTheme.trainAccent)
                                }
                            }

                            Spacer()

                            if isLocked {
                                HStack(spacing: 6) {
                                    VStack(alignment: .trailing, spacing: 1) {
                                        Text(actual.title)
                                            .font(.subheadline.weight(.medium))
                                            .foregroundStyle(.secondary)
                                        if let detail = actual.detail {
                                            Text(detail)
                                                .font(.caption2)
                                                .foregroundStyle(.tertiary)
                                                .monospacedDigit()
                                        }
                                    }
                                    Image(systemName: actual.isInProgress ? "circle.dashed" : "checkmark.circle.fill")
                                        .font(.subheadline)
                                        .foregroundStyle(NornirTheme.trainAccent)
                                }
                            } else {
                                Menu {
                                    Section("选择训练模板") {
                                        ForEach(templates) { tpl in
                                            Button {
                                                drafts[weekday] = DayPlanDraft(title: tpl.name, templateKey: tpl.remoteKey, isRestDay: false)
                                                hapticTick += 1
                                            } label: {
                                                HStack {
                                                    Text(tpl.name)
                                                    if !draft.isRestDay && !draft.preservesCustomSession && draft.templateKey == tpl.remoteKey {
                                                        Image(systemName: "checkmark")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Divider()
                                    Button {
                                        drafts[weekday] = DayPlanDraft(title: "", templateKey: nil, isRestDay: true)
                                        hapticTick += 1
                                    } label: {
                                        Label("设为休息日", systemImage: draft.isRestDay ? "checkmark" : "bed.double")
                                    }
                                    Button("清除安排", role: .destructive) {
                                        drafts[weekday] = DayPlanDraft()
                                        hapticTick += 1
                                    }
                                } label: {
                                    HStack(spacing: 5) {
                                        VStack(alignment: .trailing, spacing: 1) {
                                            Text(draft.displayText)
                                                .font(.body)
                                                .foregroundStyle(
                                                    draft.displayText == "未安排" || draft.isRestDay
                                                        ? Color.secondary
                                                        : NornirTheme.trainAccent
                                                )
                                            if let sub = draft.customActionSummary {
                                                Text(sub)
                                                    .font(.caption2)
                                                    .foregroundStyle(.secondary)
                                                    .monospacedDigit()
                                            }
                                        }
                                        Image(systemName: "chevron.up.chevron.down")
                                            .font(.caption2.weight(.semibold))
                                            .foregroundStyle(.tertiary)
                                    }
                                    .padding(.vertical, 4)
                                }
                            }
                        }
                    }
                } header: {
                    Text("每日安排（轻点直接选）")
                } footer: {
                    Text(
                        scope == .thisWeek
                            ? "单日新建/调整的训练会同步显示在这里；已完成的计划内外实练记录自动锁定，修改或清空本周不会误删。"
                            : "设为每周重复后，将作为每周固定排期生效；本周已完成的实练记录不受影响。"
                    )
                }

                Section("生效范围") {
                    Picker("生效范围", selection: $scope) {
                        ForEach(WeeklyPlanScope.allCases) { item in
                            Text(item.rawValue).tag(item)
                        }
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                }
            }
            .navigationTitle("编辑周计划")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        saveWeeklyPlan()
                        dismiss()
                    }
                    .fontWeight(.semibold)
                }
            }
            .onAppear {
                if !didInitialize {
                    didInitialize = true
                    loadInitialDrafts()
                }
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private func presetChip(title: String, subtitle: String?, isDestructive: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Text(title)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(isDestructive ? .red : NornirTheme.trainAccent)
                if let subtitle {
                    Text(subtitle)
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(
                (isDestructive ? Color.red : NornirTheme.trainAccent).opacity(0.10),
                in: Capsule()
            )
        }
        .buttonStyle(.plain)
    }

    private func loadInitialDrafts() {
        let templatesByKey = Dictionary(uniqueKeysWithValues: templates.map { ($0.remoteKey, $0) })
        var map: [Int: DayPlanDraft] = [:]
        for (idx, date) in weekDates.enumerated() {
            let weekday = idx + 1
            let dk = DayKeyFormatter.dayKey(for: date)

            // Sync day-specific planned WorkoutSessions cleanly while protecting multi-session days
            let dayPlannedSessions = allSessions
                .filter { $0.dayKey == dk && $0.status == .planned }
                .sorted { $0.updatedAt < $1.updatedAt }
            if dayPlannedSessions.count > 1 {
                map[weekday] = DayPlanDraft(
                    title: "\(dayPlannedSessions.count) 场独立计划",
                    templateKey: nil,
                    isRestDay: false,
                    preservesCustomSession: true,
                    customSessionId: nil,
                    customActionSummary: "单日多场 · 独立管理"
                )
            } else if let plannedSession = dayPlannedSessions.first {
                let tplName = plannedSession.templateKey.flatMap { templatesByKey[$0]?.name }
                let resolvedTitle = !plannedSession.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    ? plannedSession.title
                    : (tplName ?? "单日训练")
                let itemCount = plannedSession.plannedItems.count
                map[weekday] = DayPlanDraft(
                    title: resolvedTitle,
                    templateKey: plannedSession.templateKey,
                    isRestDay: false,
                    preservesCustomSession: true,
                    customSessionId: plannedSession.id,
                    customActionSummary: itemCount > 0 ? "单日排期 · \(itemCount)动作" : "单日排期"
                )
            } else if let resolved = WorkoutPlanResolver.resolveWeeklyEntry(for: date, entries: existingEntries) {
                map[weekday] = DayPlanDraft(
                    title: resolved.title,
                    templateKey: resolved.templateKey,
                    isRestDay: resolved.isRestDay
                )
            } else {
                map[weekday] = DayPlanDraft()
            }
        }
        drafts = map
    }

    private func applyBeginnerThreeDayPreset() {
        let beginner = templates.first { $0.remoteKey == "tpl-preset-beginner-fullbody" } ?? templates.first
        let planTitle = beginner?.name ?? "新手全身入门"
        let planKey = beginner?.remoteKey ?? "tpl-preset-beginner-fullbody"

        var updated = drafts
        for (idx, date) in weekDates.enumerated() {
            let weekday = idx + 1
            if isDayLockedInCurrentScope(DayKeyFormatter.dayKey(for: date)) { continue }
            if weekday == 1 || weekday == 3 || weekday == 5 {
                updated[weekday] = DayPlanDraft(title: planTitle, templateKey: planKey, isRestDay: false)
            } else {
                updated[weekday] = DayPlanDraft(title: "", templateKey: nil, isRestDay: true)
            }
        }
        drafts = updated
        hapticTick += 1
    }

    private func applyPPLPreset() {
        let push = templates.first { $0.remoteKey == "tpl-preset-push" }
        let pull = templates.first { $0.remoteKey == "tpl-preset-pull" }
        let legs = templates.first { $0.remoteKey == "tpl-preset-legs" }

        var updated = drafts
        for (idx, date) in weekDates.enumerated() {
            let weekday = idx + 1
            if isDayLockedInCurrentScope(DayKeyFormatter.dayKey(for: date)) { continue }
            switch weekday {
            case 1:
                updated[weekday] = DayPlanDraft(title: push?.name ?? "胸 + 三头", templateKey: push?.remoteKey ?? "tpl-preset-push", isRestDay: false)
            case 3:
                updated[weekday] = DayPlanDraft(title: pull?.name ?? "背 + 二头", templateKey: pull?.remoteKey ?? "tpl-preset-pull", isRestDay: false)
            case 5:
                updated[weekday] = DayPlanDraft(title: legs?.name ?? "下肢练腿", templateKey: legs?.remoteKey ?? "tpl-preset-legs", isRestDay: false)
            default:
                updated[weekday] = DayPlanDraft(title: "", templateKey: nil, isRestDay: true)
            }
        }
        drafts = updated
        hapticTick += 1
    }

    private func clearUncompletedDays() {
        var updated = drafts
        for (idx, date) in weekDates.enumerated() {
            let weekday = idx + 1
            if isDayLockedInCurrentScope(DayKeyFormatter.dayKey(for: date)) { continue }
            updated[weekday] = DayPlanDraft()
        }
        drafts = updated
        hapticTick += 1
    }

    private func saveWeeklyPlan() {
        let repeats = (scope == .repeatsWeekly)
        let now = Date()

        for (idx, date) in weekDates.enumerated() {
            let weekday = idx + 1
            let dk = DayKeyFormatter.dayKey(for: date)
            if isDayLockedInCurrentScope(dk) { continue }

            let draft = drafts[weekday] ?? DayPlanDraft()

            // Only delete a single stale planned session if the user explicitly replaced/cleared it;
            // NEVER bulk-wipe standalone multi-session planned items!
            if !draft.preservesCustomSession {
                let dayPlanned = allSessions.filter { $0.dayKey == dk && $0.status == .planned }
                if dayPlanned.count == 1, let single = dayPlanned.first {
                    modelContext.delete(single)
                }
            }

            if repeats {
                let singleOverrides = existingEntries.filter {
                    !$0.repeatsWeekly && $0.weekStartKey == weekStartKey && $0.weekday == weekday
                }
                for item in singleOverrides {
                    modelContext.delete(item)
                }

                if let existingRepeat = existingEntries.first(where: {
                    $0.repeatsWeekly && $0.weekStartKey == weekStartKey && $0.weekday == weekday
                }) {
                    existingRepeat.title = draft.isRestDay ? "" : draft.title
                    existingRepeat.templateKey = draft.isRestDay ? nil : draft.templateKey
                    existingRepeat.isRestDay = draft.isRestDay
                    existingRepeat.updatedAt = now
                } else {
                    modelContext.insert(WeeklyPlanEntry(
                        weekStartKey: weekStartKey,
                        weekday: weekday,
                        repeatsWeekly: true,
                        title: draft.isRestDay ? "" : draft.title,
                        templateKey: draft.isRestDay ? nil : draft.templateKey,
                        isRestDay: draft.isRestDay,
                        updatedAt: now
                    ))
                }
            } else {
                if let existingSingle = existingEntries.first(where: {
                    !$0.repeatsWeekly && $0.weekStartKey == weekStartKey && $0.weekday == weekday
                }) {
                    existingSingle.title = draft.isRestDay ? "" : draft.title
                    existingSingle.templateKey = draft.isRestDay ? nil : draft.templateKey
                    existingSingle.isRestDay = draft.isRestDay
                    existingSingle.updatedAt = now
                } else {
                    modelContext.insert(WeeklyPlanEntry(
                        weekStartKey: weekStartKey,
                        weekday: weekday,
                        repeatsWeekly: false,
                        title: draft.isRestDay ? "" : draft.title,
                        templateKey: draft.isRestDay ? nil : draft.templateKey,
                        isRestDay: draft.isRestDay,
                        updatedAt: now
                    ))
                }
            }
        }
        try? modelContext.save()
        WidgetSyncService.publishSnapshot(in: modelContext)
    }
}

// MARK: - 3. Monthly History Calendar Sheet (Pure Apple Calendar Style)

struct MonthlyHistorySheet: View {
    @Environment(\.dismiss) private var dismiss

    @Binding var selectedDate: Date
    let completedDayKeys: Set<String>
    let legacyDayKeys: Set<String>

    @State private var displayedMonth: Date = Date()

    private var calendar: Calendar {
        var cal = Calendar.current
        cal.firstWeekday = 2
        return cal
    }

    private var monthTrainedCount: Int {
        let comps = calendar.dateComponents([.year, .month], from: displayedMonth)
        let prefix = String(format: "%04d-%02d-", comps.year ?? 2026, comps.month ?? 1)
        return completedDayKeys.union(legacyDayKeys).filter { $0.hasPrefix(prefix) }.count
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                NornirCard {
                    VStack(spacing: 14) {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(DayKeyFormatter.monthTitle(for: displayedMonth))
                                    .font(.headline)
                                Text("本月已练 \(monthTrainedCount) 天")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }

                            Spacer()

                            Button("今天") {
                                selectedDate = Date()
                                displayedMonth = Date()
                                dismiss()
                            }
                            .font(.caption.weight(.semibold))
                            .buttonStyle(.bordered)
                            .controlSize(.mini)
                            .tint(NornirTheme.trainAccent)

                            HStack(spacing: 4) {
                                Button {
                                    displayedMonth = calendar.date(byAdding: .month, value: -1, to: displayedMonth) ?? displayedMonth
                                } label: {
                                    Image(systemName: "chevron.left")
                                        .frame(width: 30, height: 30)
                                }
                                Button {
                                    displayedMonth = calendar.date(byAdding: .month, value: 1, to: displayedMonth) ?? displayedMonth
                                } label: {
                                    Image(systemName: "chevron.right")
                                        .frame(width: 30, height: 30)
                                }
                            }
                            .foregroundStyle(.secondary)
                        }

                        let weekdays = ["一", "二", "三", "四", "五", "六", "日"]
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 7), spacing: 4) {
                            ForEach(weekdays, id: \.self) { label in
                                Text(label)
                                    .font(.caption2.weight(.medium))
                                    .foregroundStyle(.tertiary)
                                    .frame(maxWidth: .infinity)
                            }
                        }

                        let cells = monthDates(for: displayedMonth)
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 7), spacing: 6) {
                            ForEach(Array(cells.enumerated()), id: \.offset) { _, date in
                                if let date {
                                    monthCell(date)
                                } else {
                                    Color.clear.frame(height: 44)
                                }
                            }
                        }
                    }
                }

                Spacer()
            }
            .padding(NornirTheme.spacingMD)
            .background(Color(.systemGroupedBackground))
            .navigationTitle("月历记录")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .onAppear {
                displayedMonth = selectedDate
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    private func monthCell(_ date: Date) -> some View {
        let dk = DayKeyFormatter.dayKey(for: date)
        let isSelected = dk == DayKeyFormatter.dayKey(for: selectedDate)
        let isToday = calendar.isDateInToday(date)
        let isTrained = completedDayKeys.contains(dk) || legacyDayKeys.contains(dk)

        return Button {
            selectedDate = date
            dismiss()
        } label: {
            VStack(spacing: 3) {
                Text("\(calendar.component(.day, from: date))")
                    .font(.subheadline.weight(isSelected || isToday ? .semibold : .regular))
                    .monospacedDigit()
                    .foregroundStyle(isSelected ? .white : (isToday ? NornirTheme.trainAccent : .primary))
                    .frame(width: 32, height: 32)
                    .background {
                        if isSelected {
                            Circle().fill(NornirTheme.trainFilledAccent)
                        } else if isToday {
                            Circle().strokeBorder(NornirTheme.trainAccent, lineWidth: 1.5)
                        }
                    }

                if isTrained {
                    Image(systemName: "checkmark")
                        .font(.system(size: 8, weight: .bold))
                        .foregroundStyle(NornirTheme.trainAccent)
                        .frame(height: 10)
                } else {
                    Color.clear.frame(height: 10)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.plain)
    }

    private func monthDates(for month: Date) -> [Date?] {
        guard let monthInterval = calendar.dateInterval(of: .month, for: month),
              let range = calendar.range(of: .day, in: .month, for: month) else {
            return []
        }
        let firstWeekday = calendar.component(.weekday, from: monthInterval.start)
        let leadingBlanks = (firstWeekday + 5) % 7
        var result: [Date?] = Array(repeating: nil, count: leadingBlanks)
        for day in range {
            if let date = calendar.date(byAdding: .day, value: day - 1, to: monthInterval.start) {
                result.append(date)
            }
        }
        return result
    }
}

// MARK: - 4. Template Manager Sheet

struct TemplateManagerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Query(sort: \WorkoutTemplate.sortOrder) private var templates: [WorkoutTemplate]

    @State private var showCreate = false
    @State private var editingTemplate: WorkoutTemplate? = nil

    var body: some View {
        NavigationStack {
            List {
                ForEach(templates) { tpl in
                    Button {
                        editingTemplate = tpl
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(tpl.name)
                                    .font(.body.weight(.semibold))
                                    .foregroundStyle(.primary)
                                Text(tpl.subtitle.isEmpty ? "\(tpl.items.count) 个动作" : tpl.subtitle)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                            Spacer()
                            Text("\(tpl.items.count) 动作")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                            Image(systemName: "chevron.right")
                                .font(.caption2)
                                .foregroundStyle(.tertiary)
                        }
                    }
                    .swipeActions(edge: .trailing) {
                        Button("删除", role: .destructive) {
                            modelContext.delete(tpl)
                            try? modelContext.save()
                        }
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("训练模板")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("完成") { dismiss() }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showCreate = true
                    } label: {
                        Image(systemName: "plus")
                    }
                }
            }
            .sheet(isPresented: $showCreate) {
                WorkoutTemplateEditorSheet(existingTemplate: nil)
            }
            .sheet(item: $editingTemplate) { tpl in
                WorkoutTemplateEditorSheet(existingTemplate: tpl)
            }
        }
    }
}

// MARK: - 5. Calendar-Week Workout Insights Sheet (Pure Apple Health Style)

struct WorkoutInsightsSheet: View {
    @Environment(\.dismiss) private var dismiss

    let referenceDate: Date
    let allLogs: [WorkoutSetLog]
    let categories: [EquipmentCategory]
    let loads: [MuscleRegionLoad]

    @State private var selectedCategoryKey: String? = nil
    @State private var historyTarget: (key: String, name: String)? = nil

    private var weekLogs: [WorkoutSetLog] {
        var cal = Calendar.current
        cal.firstWeekday = 2
        let start = DayKeyFormatter.weekStartDate(for: referenceDate)
        let end = cal.date(byAdding: .day, value: 7, to: start) ?? referenceDate
        return allLogs.filter { $0.performedAt >= start && $0.performedAt < end }
    }

    private var weeklyWorkoutDays: Int {
        Set(weekLogs.map(\.dayKey)).count
    }

    private var weeklyStrengthSets: Int {
        weekLogs.filter { $0.phase == .strength }.count
    }

    private var weeklyVolumeKg: Double {
        weekLogs.reduce(0) { $0 + $1.volumeInKg }
    }

    private var recentStrengthExercises: [(key: String, name: String, unit: String, best1RM: Double, sessions: Int)] {
        var order: [String] = []
        var grouped: [String: [WorkoutSetLog]] = [:]
        for log in allLogs where log.phase == .strength {
            if let filter = selectedCategoryKey, log.categoryKeySnapshot != filter { continue }
            if grouped[log.equipmentKey] == nil {
                order.append(log.equipmentKey)
            }
            grouped[log.equipmentKey, default: []].append(log)
        }
        return order.prefix(10).compactMap { key in
            guard let logs = grouped[key], let latest = logs.first else { return nil }
            let days = Set(logs.map(\.dayKey)).count
            let best1RM = logs.map { WorkoutAnalytics.estimated1RM(weight: $0.weight, reps: $0.reps) }.max() ?? 0
            return (
                key: key,
                name: latest.equipmentNameSnapshot,
                unit: latest.unit,
                best1RM: best1RM,
                sessions: days
            )
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: NornirTheme.spacingMD) {
                    NornirCard {
                        HStack(spacing: 0) {
                            kpiColumn(value: "\(weeklyWorkoutDays) 天", label: "训练天数")
                            Divider().frame(height: 32)
                            kpiColumn(value: "\(weeklyStrengthSets) 组", label: "力量组数")
                            Divider().frame(height: 32)
                            kpiColumn(
                                value: weeklyVolumeKg > 0 ? "\(Int(weeklyVolumeKg.rounded())) kg" : "—",
                                label: "本周总容量"
                            )
                        }
                    }

                    WeeklyMuscleHeatmapCard(
                        loads: loads,
                        selectedCategoryKey: $selectedCategoryKey,
                        title: "本周肌群热力图（\(DayKeyFormatter.weekRangeLabel(for: referenceDate))）",
                        onQuickTrainCategory: nil
                    )

                    if !recentStrengthExercises.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            Text(selectedCategoryKey == nil ? "近期动作" : "筛选肌群动作")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .padding(.horizontal, 4)

                            NornirCard(padding: 0) {
                                VStack(spacing: 0) {
                                    ForEach(Array(recentStrengthExercises.enumerated()), id: \.element.key) { idx, item in
                                        if idx > 0 {
                                            Divider().padding(.leading, 16)
                                        }
                                        Button {
                                            historyTarget = (item.key, item.name)
                                        } label: {
                                            HStack {
                                                VStack(alignment: .leading, spacing: 2) {
                                                    Text(item.name)
                                                        .font(.body.weight(.medium))
                                                        .foregroundStyle(.primary)
                                                    Text("已练 \(item.sessions) 次")
                                                        .font(.caption)
                                                        .foregroundStyle(.secondary)
                                                        .monospacedDigit()
                                                }
                                                Spacer()
                                                if item.best1RM > 0 {
                                                    Text("最佳 1RM \(WorkoutSetLog.cleanNumber(item.best1RM))\(item.unit)")
                                                        .font(.caption.weight(.medium))
                                                        .foregroundStyle(.secondary)
                                                        .monospacedDigit()
                                                }
                                                Image(systemName: "chevron.right")
                                                    .font(.caption2.weight(.semibold))
                                                    .foregroundStyle(.tertiary)
                                            }
                                            .padding(.horizontal, 16)
                                            .frame(minHeight: 54)
                                            .contentShape(Rectangle())
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                            }
                        }
                    }
                }
                .padding(NornirTheme.spacingMD)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("本周训练进度")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .sheet(isPresented: Binding(
                get: { historyTarget != nil },
                set: { if !$0 { historyTarget = nil } }
            )) {
                if let target = historyTarget {
                    ExerciseHistorySheet(
                        equipmentKey: target.key,
                        equipmentName: target.name,
                        accentColor: NornirTheme.trainAccent,
                        allLogs: allLogs
                    )
                }
            }
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private func kpiColumn(value: String, label: String) -> some View {
        VStack(spacing: 4) {
            Text(value)
                .font(.title3.weight(.bold))
                .fontDesign(.rounded)
                .monospacedDigit()
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
    }
}
