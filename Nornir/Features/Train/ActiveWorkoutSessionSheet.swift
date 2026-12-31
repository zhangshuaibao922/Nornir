import Observation
import SwiftData
import SwiftUI

// MARK: - Live Rest Timer Engine (Persisted via WorkoutSession.restEndsAt)

@Observable
@MainActor
final class RestTimerController {
    var totalSeconds: Int = 90
    var endDate: Date? = nil
    var finishedTrigger: Int = 0

    var isRunning: Bool {
        guard let endDate else { return false }
        return endDate > Date()
    }

    func remainingSeconds(at now: Date = Date()) -> Int {
        guard let endDate else { return 0 }
        return max(0, Int(ceil(endDate.timeIntervalSince(now))))
    }

    func start(seconds: Int? = nil) {
        let dur = max(15, seconds ?? AIConfigStore.shared.defaultRestSeconds)
        totalSeconds = dur
        endDate = Date().addingTimeInterval(TimeInterval(dur))
    }

    func restore(endDate: Date?) {
        guard let endDate, endDate > Date() else {
            self.endDate = nil
            return
        }
        self.endDate = endDate
        let rem = Int(ceil(endDate.timeIntervalSinceNow))
        self.totalSeconds = max(AIConfigStore.shared.defaultRestSeconds, rem)
    }

    func adjust(by delta: Int) {
        let now = Date()
        let current = remainingSeconds(at: now)
        let updated = max(5, current + delta)
        totalSeconds = max(totalSeconds, updated)
        endDate = now.addingTimeInterval(TimeInterval(updated))
    }

    func stop() {
        endDate = nil
    }

    static func formatted(_ seconds: Int) -> String {
        let m = seconds / 60
        let s = seconds % 60
        return String(format: "%02d:%02d", m, s)
    }
}

// MARK: - Pinned Rest Timer Bar (Sits Calmly Above Bottom Action Bar — Zero List Jumping)

struct InlineRestTimerStrip: View {
    let timer: RestTimerController
    let onChanged: (Date?) -> Void

    @State private var hapticTick: Int = 0

    var body: some View {
        TimelineView(.periodic(from: .now, by: 0.5)) { timeline in
            stripContent(at: timeline.date)
        }
        .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
        .sensoryFeedback(.success, trigger: timer.finishedTrigger)
    }

    @ViewBuilder
    private func stripContent(at now: Date) -> some View {
        let remaining = timer.remainingSeconds(at: now)
        if timer.endDate != nil {
            HStack(spacing: 10) {
                Image(systemName: remaining > 0 ? "timer" : "checkmark.circle.fill")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(remaining > 0 ? NornirTheme.trainAccent : .orange)

                Text(remaining > 0 ? "休息中" : "休息结束")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)

                Text(RestTimerController.formatted(remaining))
                    .font(.headline.weight(.bold))
                    .fontDesign(.rounded)
                    .monospacedDigit()
                    .foregroundStyle(remaining > 0 ? Color.primary : Color.orange)
                    .contentTransition(.numericText())

                Spacer(minLength: 4)

                if remaining > 0 {
                    restChipButton("−15s") {
                        timer.adjust(by: -15)
                        onChanged(timer.endDate)
                        hapticTick += 1
                    }
                    restChipButton("+15s") {
                        timer.adjust(by: 15)
                        onChanged(timer.endDate)
                        hapticTick += 1
                    }
                    restChipButton("跳过") {
                        timer.stop()
                        onChanged(nil)
                        hapticTick += 1
                    }
                } else {
                    restChipButton("再来") {
                        timer.start()
                        onChanged(timer.endDate)
                        hapticTick += 1
                    }
                    restChipButton("关闭") {
                        timer.stop()
                        onChanged(nil)
                        hapticTick += 1
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .onChange(of: remaining) { oldVal, newVal in
                if oldVal > 0 && newVal == 0 {
                    timer.finishedTrigger += 1
                }
            }
        }
    }

    private func restChipButton(_ title: String, action: @escaping () -> Void) -> some View {
        Button(title, action: action)
            .font(.caption.weight(.semibold))
            .monospacedDigit()
            .foregroundStyle(.primary)
            .padding(.horizontal, 9)
            .padding(.vertical, 5)
            .background(Color(.tertiarySystemGroupedBackground), in: Capsule())
            .buttonStyle(.plain)
    }
}

// MARK: - Live Active Workout Execution Sheet (Strong / Hevy / Liftin' Style)

private struct ActiveSetRowUI: Identifiable {
    let id = UUID()
    var weightText: String
    var repsText: String
    var previousSummary: String
    var isCompleted: Bool
    var savedLogId: UUID?
    var isPR: Bool = false
    // Optional inline cardio details (equipment-aware, never forces jump to legacy LogWorkoutSetSheet)
    var inclineText: String = ""
    var speedText: String = ""
    var resistanceText: String = ""
    var distanceText: String = ""
    var caloriesText: String = ""
    var isCaloriesManuallyEdited: Bool = false
}

private enum ActiveInputField: Hashable {
    case weight(UUID)
    case reps(UUID)
    case cardioExtra(UUID, CardioMetricKind)
}

private struct ActiveExerciseBlockUI: Identifiable {
    let id: UUID
    let equipmentKey: String
    let equipmentName: String
    let categoryKey: String
    let phase: WorkoutPhase
    let unit: String
    var rows: [ActiveSetRowUI]
    var isExpanded: Bool = true
    var showCardioExtras: Bool = false

    var isTimed: Bool {
        unit == "min" || phase != .strength
    }

    var completedCount: Int {
        rows.filter(\.isCompleted).count
    }

    var isAllCompleted: Bool {
        !rows.isEmpty && completedCount == rows.count
    }
}

struct ActiveWorkoutSessionSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Query(sort: \EquipmentCategory.sortOrder) private var categories: [EquipmentCategory]
    @Query(sort: \GymEquipment.sortOrder) private var equipments: [GymEquipment]
    @Query(sort: \WorkoutSetLog.performedAt, order: .reverse) private var allLogs: [WorkoutSetLog]
    @Query(sort: \BodyMetricRecord.recordedAt, order: .reverse) private var bodyRecords: [BodyMetricRecord]

    let session: WorkoutSession
    var openPickerOnAppear: Bool = false
    var onFinished: (() -> Void)? = nil

    @State private var blocks: [ActiveExerciseBlockUI] = []
    @State private var restTimer = RestTimerController()
    @State private var config = AIConfigStore.shared
    @State private var didInitialize = false

    @State private var showAddExercisePicker = false
    @State private var historyTarget: (key: String, name: String)? = nil
    @State private var showPartialFinishConfirm = false
    @State private var showEmptyExitConfirm = false
    @State private var showDeleteSessionConfirm = false
    @State private var completedTick: Int = 0
    @State private var stepTick: Int = 0
    @FocusState private var focusedField: ActiveInputField?

    private var effectiveBodyWeightKg: Double {
        WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg: bodyRecords.first(where: \.hasWeight)?.weightKg,
            sex: config.bodySex
        )
    }

    private func estimateCardioRowKcal(equipmentKey: String, equipmentName: String, row: ActiveSetRowUI) -> Double {
        WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey: equipmentKey,
            equipmentName: equipmentName,
            durationMinutes: max(0, parseDouble(row.weightText)),
            bodyWeightKg: effectiveBodyWeightKg,
            inclinePercent: max(0, parseDouble(row.inclineText)),
            speedKmh: max(0, parseDouble(row.speedText)),
            resistanceLevel: max(0, parseNonNegativeInt(row.resistanceText)),
            distanceKm: max(0, parseDouble(row.distanceText))
        )
    }

    private func withAutoCardioCalories(
        equipmentKey: String,
        equipmentName: String,
        phase: WorkoutPhase,
        row: ActiveSetRowUI
    ) -> ActiveSetRowUI {
        guard phase == .cardio, !row.isCaloriesManuallyEdited else { return row }
        let est = estimateCardioRowKcal(equipmentKey: equipmentKey, equipmentName: equipmentName, row: row)
        var copy = row
        copy.caloriesText = est > 0 ? String(Int(est.rounded())) : ""
        return copy
    }

    private var sessionDate: Date {
        DayKeyFormatter.date(from: session.dayKey) ?? Date()
    }

    private var equipmentByKey: [String: GymEquipment] {
        Dictionary(uniqueKeysWithValues: equipments.map { ($0.remoteKey, $0) })
    }

    private var sessionLogs: [WorkoutSetLog] {
        allLogs.filter { $0.sessionId == session.id }
    }

    private var totalExercisesCount: Int { blocks.count }
    private var completedExercisesCount: Int { blocks.filter(\.isAllCompleted).count }
    private var totalStrengthSetsPlanned: Int { blocks.filter { !$0.isTimed }.reduce(0) { $0 + $1.rows.count } }
    private var completedStrengthSetsCount: Int { blocks.filter { !$0.isTimed }.reduce(0) { $0 + $1.completedCount } }
    private var completedTimedCount: Int { blocks.filter { $0.isTimed && $0.isAllCompleted }.count }

    private var totalActualCompletedEntries: Int {
        blocks.reduce(0) { $0 + $1.completedCount } + sessionLogs.filter { log in
            guard let itemId = log.sessionItemId else { return true }
            return !blocks.contains(where: { $0.id == itemId && $0.rows.contains(where: { $0.savedLogId == log.id }) })
        }.count
    }

    private var completionFraction: Double {
        let totalUnits = blocks.reduce(0) { $0 + max(1, $1.rows.count) }
        guard totalUnits > 0 else { return 0 }
        let doneUnits = blocks.reduce(0) { $0 + $1.completedCount }
        return min(1.0, max(0.0, Double(doneUnits) / Double(totalUnits)))
    }

    private var progressSummaryText: String {
        var parts: [String] = ["\(completedExercisesCount)/\(totalExercisesCount) 动作"]
        if totalStrengthSetsPlanned > 0 {
            parts.append("\(completedStrengthSetsCount)/\(totalStrengthSetsPlanned) 组")
        } else if completedTimedCount > 0 {
            parts.append("\(completedTimedCount) 项计时")
        }
        return parts.joined(separator: " · ")
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: NornirTheme.spacingMD) {
                    sessionOverviewCard

                    if blocks.isEmpty {
                        NornirEmptyState(
                            symbol: "dumbbell.fill",
                            tint: NornirTheme.trainAccent,
                            title: "还没有添加动作",
                            subtitle: "点右上角「+」随时添加力量器械、有氧、热身或拉伸。",
                            actionTitle: "新增动作",
                            action: { showAddExercisePicker = true }
                        )
                    } else {
                        ForEach(Array(blocks.enumerated()), id: \.element.id) { idx, block in
                            exerciseCard(blockIdx: idx, block: block)
                        }
                    }
                }
                .padding(.horizontal, NornirTheme.spacingMD)
                .padding(.top, 8)
                .padding(.bottom, 28)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(Color(.systemGroupedBackground))
            .safeAreaInset(edge: .bottom) {
                bottomPinnedArea
            }
            .navigationTitle(session.title.isEmpty ? "训练执行中" : session.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("收起") {
                        focusedField = nil
                        persistDraftItems()
                        dismiss()
                    }
                }

                ToolbarItem(placement: .topBarTrailing) {
                    HStack(spacing: 12) {
                        Button {
                            focusedField = nil
                            showAddExercisePicker = true
                        } label: {
                            Image(systemName: "plus")
                        }
                        .accessibilityLabel("新增动作")

                        Menu {
                            Button("删除本场训练", systemImage: "trash", role: .destructive) {
                                focusedField = nil
                                showDeleteSessionConfirm = true
                            }
                        } label: {
                            Image(systemName: "ellipsis")
                        }
                        .accessibilityLabel("训练场次选项")
                    }
                }

                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("完成") {
                        focusedField = nil
                    }
                    .fontWeight(.semibold)
                }
            }
            .onAppear {
                if !didInitialize {
                    didInitialize = true
                    ensureSessionStarted()
                    restTimer.restore(endDate: session.restEndsAt)
                    loadBlocksFromSession()
                    WidgetSyncService.publishSnapshot(in: modelContext)
                    if openPickerOnAppear && blocks.isEmpty {
                        showAddExercisePicker = true
                    }
                }
            }
            .onDisappear {
                if session.status == .inProgress {
                    persistDraftItems()
                }
            }
            .sheet(isPresented: $showAddExercisePicker) {
                SessionExercisePickerSheet(
                    categories: categories.filter { !$0.isArchived },
                    equipments: equipments.filter { !$0.isArchived },
                    allLogs: allLogs,
                    allowsMultiSelect: true
                ) { selected in
                    appendExercises(selected)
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
            .confirmationDialog(
                L10n.pick(zhHans: "结束本场训练？", zhHant: "結束本場訓練？", en: "Finish this session?", ja: "このトレーニングを終了しますか？"),
                isPresented: $showPartialFinishConfirm,
                titleVisibility: .visible
            ) {
                Button("保存并结束") {
                    completeSessionAndDismiss()
                }
                Button("返回训练", role: .cancel) {}
            } message: {
                Text("已完成 \(completedExercisesCount)/\(totalExercisesCount) 个动作\(totalStrengthSetsPlanned > 0 ? "，共 \(completedStrengthSetsCount) 组" : "")。仅保存已经勾选完成的记录，结束后将锁定项目清单。")
            }
            .confirmationDialog(
                "还没有训练记录",
                isPresented: $showEmptyExitConfirm,
                titleVisibility: .visible
            ) {
                Button("退出训练", role: .destructive) {
                    revertSessionToPlannedAndDismiss()
                }
                Button("返回训练", role: .cancel) {}
            } message: {
                Text(L10n.pick(
                    zhHans: "退出后保留本场计划，不标记为已完成。",
                    zhHant: "退出後保留本場計畫，不標記為已完成。",
                    en: "This session will stay in your plan without being marked complete.",
                    ja: "今回の予定は完了にせず、そのまま残します。"
                ))
            }
            .confirmationDialog(
                L10n.pick(zhHans: "删除本场训练？", zhHant: "刪除本場訓練？", en: "Delete this session?", ja: "このトレーニングを削除しますか？"),
                isPresented: $showDeleteSessionConfirm,
                titleVisibility: .visible
            ) {
                Button("删除训练", role: .destructive) {
                    deleteActiveSessionAndDismiss()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text(L10n.pick(
                    zhHans: "将删除本场训练及其组记录，重新计算个人纪录。其他场次不受影响。",
                    zhHant: "將刪除本場訓練及其組記錄，重新計算個人紀錄。其他場次不受影響。",
                    en: "This session and its sets will be deleted. Personal records will be recalculated. Other sessions will stay intact.",
                    ja: "このトレーニングとセット記録を削除し、自己ベストを再計算します。他のトレーニングには影響しません。"
                ))
            }
            .sensoryFeedback(.success, trigger: completedTick)
            .sensoryFeedback(.impact(flexibility: .soft), trigger: stepTick)
        }
    }

    // MARK: - Compact Overview Card

    private var liveCompletedBurnKcal: Int {
        var total = 0.0
        for block in blocks {
            for row in block.rows where row.isCompleted {
                if block.isTimed {
                    if let explicit = parseOptionalDouble(row.caloriesText), explicit > 0 {
                        total += explicit
                    } else {
                        total += WorkoutCalorieEstimator.estimateTimedPhaseCalories(
                            phase: block.phase,
                            equipmentKey: block.equipmentKey,
                            equipmentName: block.equipmentName,
                            durationMinutes: max(0, parseDouble(row.weightText)),
                            bodyWeightKg: effectiveBodyWeightKg,
                            inclinePercent: max(0, parseDouble(row.inclineText)),
                            speedKmh: max(0, parseDouble(row.speedText)),
                            resistanceLevel: max(0, parseNonNegativeInt(row.resistanceText)),
                            distanceKm: max(0, parseDouble(row.distanceText))
                        )
                    }
                } else {
                    total += WorkoutCalorieEstimator.estimateStrengthSetCalories(
                        categoryKey: block.categoryKey,
                        equipmentName: block.equipmentName,
                        weight: max(0, parseDouble(row.weightText)),
                        unit: block.unit,
                        reps: max(1, parseInt(row.repsText)),
                        bodyWeightKg: effectiveBodyWeightKg
                    )
                }
            }
        }
        return Int(total.rounded())
    }

    private func strengthBlockBurnKcal(_ block: ActiveExerciseBlockUI) -> Int {
        guard !block.isTimed else { return 0 }
        let sum = block.rows.filter(\.isCompleted).reduce(0.0) { acc, row in
            acc + WorkoutCalorieEstimator.estimateStrengthSetCalories(
                categoryKey: block.categoryKey,
                equipmentName: block.equipmentName,
                weight: max(0, parseDouble(row.weightText)),
                unit: block.unit,
                reps: max(1, parseInt(row.repsText)),
                bodyWeightKg: effectiveBodyWeightKg
            )
        }
        return Int(sum.rounded())
    }

    private var sessionOverviewCard: some View {
        NornirCard(padding: 14) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .center) {
                    TimelineView(.periodic(from: .now, by: 1)) { timeline in
                        let start = session.startedAt ?? timeline.date
                        let elapsed = max(0, Int(timeline.date.timeIntervalSince(start)))
                        Text(DayKeyFormatter.formatDurationMMSS(elapsed))
                            .font(.title.weight(.bold))
                            .fontDesign(.rounded)
                            .monospacedDigit()
                            .contentTransition(.numericText())
                    }

                    Spacer()

                    VStack(alignment: .trailing, spacing: 2) {
                        Text(progressSummaryText)
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                        if liveCompletedBurnKcal > 0 {
                            Label("约 \(liveCompletedBurnKcal) kcal", systemImage: "flame.fill")
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(NornirTheme.trainAccent)
                                .monospacedDigit()
                        }
                    }

                    Menu {
                        Section("默认组间休息") {
                            ForEach([60, 90, 120, 150, 180], id: \.self) { sec in
                                Button {
                                    config.defaultRestSeconds = sec
                                    restTimer.start(seconds: sec)
                                    session.restEndsAt = restTimer.endDate
                                    try? modelContext.save()
                                    WidgetSyncService.publishSnapshot(in: modelContext)
                                } label: {
                                    HStack {
                                        Text("\(sec) 秒")
                                        if config.defaultRestSeconds == sec {
                                            Image(systemName: "checkmark")
                                        }
                                    }
                                }
                            }
                        }
                        Button {
                            restTimer.start()
                            session.restEndsAt = restTimer.endDate
                            try? modelContext.save()
                            WidgetSyncService.publishSnapshot(in: modelContext)
                        } label: {
                            Label("开始休息计时", systemImage: "timer")
                        }
                    } label: {
                        Label("\(config.defaultRestSeconds)s", systemImage: "timer")
                            .font(.caption.weight(.semibold))
                            .monospacedDigit()
                            .foregroundStyle(NornirTheme.trainAccent)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(NornirTheme.trainAccent.opacity(0.12), in: Capsule())
                    }
                }

                ProgressView(value: completionFraction)
                    .tint(NornirTheme.trainAccent)
                    .animation(NornirMotion.standard(reduceMotion: reduceMotion), value: completionFraction)
            }
        }
    }

    // MARK: - Strong / Hevy Flat Exercise Card (Zero Forced Auto-Collapse Jumping)

    private func exerciseCard(blockIdx: Int, block: ActiveExerciseBlockUI) -> some View {
        NornirCard(padding: 14) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    Button {
                        withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                            blocks[blockIdx].isExpanded.toggle()
                        }
                        stepTick += 1
                    } label: {
                        HStack(spacing: 7) {
                            Image(systemName: block.isAllCompleted ? "checkmark.circle.fill" : "circle")
                                .font(.subheadline)
                                .foregroundStyle(block.isAllCompleted ? NornirTheme.trainAccent : Color(.tertiaryLabel))
                            Text(L10n.equipmentName(key: block.equipmentKey, fallback: block.equipmentName))
                                .font(.headline)
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            if !block.isTimed {
                                let kcal = strengthBlockBurnKcal(block)
                                if kcal > 0 {
                                    Text("~\(kcal) kcal")
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(NornirTheme.trainAccent)
                                        .monospacedDigit()
                                }
                            }
                            if !block.isExpanded {
                                Text(block.isTimed
                                     ? (block.isAllCompleted ? "已完成" : "\(block.rows.first?.weightText ?? "15")分")
                                     : "\(block.completedCount)/\(block.rows.count)")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                        }
                    }
                    .buttonStyle(.plain)

                    Spacer(minLength: 4)

                    Menu {
                        if !block.isTimed {
                            Button("历史进步曲线", systemImage: "chart.xyaxis.line") {
                                historyTarget = (block.equipmentKey, block.equipmentName)
                            }
                        }
                        Button(block.isExpanded ? "收起动作" : "展开动作", systemImage: block.isExpanded ? "chevron.up" : "chevron.down") {
                            withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                                blocks[blockIdx].isExpanded.toggle()
                            }
                        }
                        Button("移除该动作", systemImage: "trash", role: .destructive) {
                            removeExerciseBlock(at: blockIdx)
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .frame(width: 30, height: 30)
                    }
                }

                if block.isExpanded {
                    if block.isTimed {
                        timedExerciseBody(blockIdx: blockIdx, block: block)
                    } else {
                        strengthExerciseTable(blockIdx: blockIdx, block: block)
                    }
                }
            }
        }
    }

    private func strengthExerciseTable(blockIdx: Int, block: ActiveExerciseBlockUI) -> some View {
        VStack(spacing: 6) {
            HStack(spacing: 6) {
                Text("组")
                    .frame(width: 24, alignment: .center)
                Text("上次")
                    .frame(width: 64, alignment: .leading)
                Text(block.unit)
                    .frame(maxWidth: .infinity, alignment: .center)
                Text("次数")
                    .frame(width: 64, alignment: .center)
                Text("完成")
                    .frame(width: 40, alignment: .center)
            }
            .font(.caption2.weight(.semibold))
            .foregroundStyle(.secondary)
            .padding(.horizontal, 4)

            ForEach(Array(block.rows.enumerated()), id: \.element.id) { rowIdx, row in
                HStack(spacing: 6) {
                    Text("\(rowIdx + 1)")
                        .font(.subheadline.weight(.semibold))
                        .monospacedDigit()
                        .foregroundStyle(row.isCompleted ? NornirTheme.trainAccent : .secondary)
                        .frame(width: 24, alignment: .center)

                    Text(row.previousSummary)
                        .font(.caption)
                        .monospacedDigit()
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .frame(width: 64, alignment: .leading)

                    TextField("0", text: Binding(
                        get: { blocks[blockIdx].rows[rowIdx].weightText },
                        set: { newVal in
                            blocks[blockIdx].rows[rowIdx].weightText = newVal
                            if blocks[blockIdx].rows[rowIdx].isCompleted {
                                updatePersistedSet(blockIdx: blockIdx, rowIdx: rowIdx)
                            }
                            persistDraftItems()
                        }
                    ))
                    .keyboardType(.decimalPad)
                    .multilineTextAlignment(.center)
                    .font(.body.weight(.semibold))
                    .monospacedDigit()
                    .focused($focusedField, equals: .weight(row.id))
                    .frame(maxWidth: .infinity, minHeight: 40)
                    .background(
                        row.isCompleted
                            ? Color(.secondarySystemGroupedBackground).opacity(0.8)
                            : Color(.tertiarySystemGroupedBackground),
                        in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                    )
                    .contentShape(Rectangle())
                    .onTapGesture { focusedField = .weight(row.id) }

                    TextField("10", text: Binding(
                        get: { blocks[blockIdx].rows[rowIdx].repsText },
                        set: { newVal in
                            blocks[blockIdx].rows[rowIdx].repsText = newVal
                            if blocks[blockIdx].rows[rowIdx].isCompleted {
                                updatePersistedSet(blockIdx: blockIdx, rowIdx: rowIdx)
                            }
                            persistDraftItems()
                        }
                    ))
                    .keyboardType(.numberPad)
                    .multilineTextAlignment(.center)
                    .font(.body.weight(.semibold))
                    .monospacedDigit()
                    .focused($focusedField, equals: .reps(row.id))
                    .frame(width: 64, height: 40)
                    .background(
                        row.isCompleted
                            ? Color(.secondarySystemGroupedBackground).opacity(0.8)
                            : Color(.tertiarySystemGroupedBackground),
                        in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                    )
                    .contentShape(Rectangle())
                    .onTapGesture { focusedField = .reps(row.id) }

                    Button {
                        focusedField = nil
                        toggleCompleteSet(blockIdx: blockIdx, rowIdx: rowIdx)
                    } label: {
                        ZStack {
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .fill(row.isCompleted ? NornirTheme.trainFilledAccent : Color(.tertiarySystemGroupedBackground))
                                .frame(width: 34, height: 32)
                            Image(systemName: row.isCompleted && row.isPR ? "crown.fill" : "checkmark")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundStyle(row.isCompleted ? .white : Color(.tertiaryLabel))
                        }
                        .frame(width: 40, height: 40)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(row.isCompleted ? "取消完成第\(rowIdx + 1)组" : "完成第\(rowIdx + 1)组")
                }
                .padding(.horizontal, 4)
                .padding(.vertical, 3)
                .background(
                    row.isCompleted ? NornirTheme.trainAccent.opacity(0.10) : Color.clear,
                    in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                )
            }

            HStack {
                Button {
                    addSetRow(to: blockIdx)
                } label: {
                    Label("加一组", systemImage: "plus")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(NornirTheme.trainAccent)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(NornirTheme.trainAccent.opacity(0.10), in: Capsule())
                }
                .buttonStyle(.plain)

                if block.rows.count > 1, let last = block.rows.last, !last.isCompleted {
                    Button {
                        removeLastUncompletedSet(from: blockIdx)
                    } label: {
                        Text("删尾组")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 7)
                    }
                    .buttonStyle(.plain)
                }

                Spacer()
            }
            .padding(.top, 4)
        }
    }

    private func timedExerciseBody(blockIdx: Int, block: ActiveExerciseBlockUI) -> some View {
        let row = block.rows.first ?? ActiveSetRowUI(weightText: "15", repsText: "1", previousSummary: "—", isCompleted: false, savedLogId: nil)
        let cardioSpec = CardioEquipmentSpec.resolve(equipmentKey: block.equipmentKey, equipmentName: block.equipmentName)
        let autoEstimatedKcal = Int(
            WorkoutCalorieEstimator.estimateTimedPhaseCalories(
                phase: block.phase,
                equipmentKey: block.equipmentKey,
                equipmentName: block.equipmentName,
                durationMinutes: max(0, parseDouble(row.weightText)),
                bodyWeightKg: effectiveBodyWeightKg,
                inclinePercent: max(0, parseDouble(row.inclineText)),
                speedKmh: max(0, parseDouble(row.speedText)),
                resistanceLevel: max(0, parseNonNegativeInt(row.resistanceText)),
                distanceKm: max(0, parseDouble(row.distanceText))
            ).rounded()
        )
        let displayKcal = Int((parseOptionalDouble(row.caloriesText) ?? Double(autoEstimatedKcal)).rounded())

        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(block.phase.title)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        if displayKcal > 0 {
                            Text(row.isCaloriesManuallyEdited ? "\(displayKcal) kcal" : "~\(displayKcal) kcal")
                                .font(.caption.weight(.medium))
                                .foregroundStyle(NornirTheme.trainAccent)
                                .monospacedDigit()
                        }
                    }
                    Text("时长（分钟）")
                        .font(.subheadline.weight(.medium))
                }

                Spacer()

                TextField("15", text: Binding(
                    get: { blocks[blockIdx].rows.first?.weightText ?? "15" },
                    set: { newVal in
                        if blocks[blockIdx].rows.isEmpty {
                            let created = ActiveSetRowUI(weightText: newVal, repsText: "1", previousSummary: "—", isCompleted: false, savedLogId: nil)
                            blocks[blockIdx].rows.append(withAutoCardioCalories(equipmentKey: block.equipmentKey, equipmentName: block.equipmentName, phase: block.phase, row: created))
                        } else {
                            blocks[blockIdx].rows[0].weightText = newVal
                            blocks[blockIdx].rows[0] = withAutoCardioCalories(
                                equipmentKey: block.equipmentKey,
                                equipmentName: block.equipmentName,
                                phase: block.phase,
                                row: blocks[blockIdx].rows[0]
                            )
                            if blocks[blockIdx].rows[0].isCompleted {
                                updatePersistedSet(blockIdx: blockIdx, rowIdx: 0)
                            }
                        }
                        persistDraftItems()
                    }
                ))
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.center)
                .font(.body.weight(.semibold))
                .monospacedDigit()
                .focused($focusedField, equals: .weight(row.id))
                .frame(width: 84, height: 40)
                .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .contentShape(Rectangle())
                .onTapGesture { focusedField = .weight(row.id) }

                Button {
                    focusedField = nil
                    toggleCompleteSet(blockIdx: blockIdx, rowIdx: 0)
                } label: {
                    ZStack {
                        RoundedRectangle(cornerRadius: 9, style: .continuous)
                            .fill(row.isCompleted ? NornirTheme.trainFilledAccent : Color(.tertiarySystemGroupedBackground))
                            .frame(width: 34, height: 32)
                        Image(systemName: "checkmark")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundStyle(row.isCompleted ? .white : Color(.tertiaryLabel))
                    }
                    .frame(width: 40, height: 40)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 6)
            .padding(.vertical, 4)
            .background(
                row.isCompleted ? NornirTheme.trainAccent.opacity(0.10) : Color.clear,
                in: RoundedRectangle(cornerRadius: 12, style: .continuous)
            )

            if block.phase == .cardio {
                Button {
                    withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                        blocks[blockIdx].showCardioExtras.toggle()
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text(block.showCardioExtras ? L10n.t("收起有氧参数") : cardioSpec.localizedCollapsedPrompt)
                        Image(systemName: block.showCardioExtras ? "chevron.up" : "chevron.down")
                            .font(.caption2)
                    }
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 4)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if block.showCardioExtras && !blocks[blockIdx].rows.isEmpty {
                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                        ForEach(cardioSpec.fields) { field in
                            let fieldId = ActiveInputField.cardioExtra(row.id, field.kind)
                            let placeholder = (field.kind == .calories && autoEstimatedKcal > 0) ? "~\(autoEstimatedKcal)" : "—"
                            inlineExtraField(
                                field.localizedShortLabel,
                                placeholder: placeholder,
                                isDecimal: field.isDecimal,
                                fieldId: fieldId,
                                text: Binding(
                                    get: {
                                        guard !blocks[blockIdx].rows.isEmpty else { return "" }
                                        let r = blocks[blockIdx].rows[0]
                                        switch field.kind {
                                        case .incline: return r.inclineText
                                        case .speed: return r.speedText
                                        case .resistance: return r.resistanceText
                                        case .distance: return r.distanceText
                                        case .calories: return r.caloriesText
                                        }
                                    },
                                    set: { newVal in
                                        guard !blocks[blockIdx].rows.isEmpty else { return }
                                        switch field.kind {
                                        case .incline: blocks[blockIdx].rows[0].inclineText = newVal
                                        case .speed: blocks[blockIdx].rows[0].speedText = newVal
                                        case .resistance: blocks[blockIdx].rows[0].resistanceText = newVal
                                        case .distance: blocks[blockIdx].rows[0].distanceText = newVal
                                        case .calories:
                                            blocks[blockIdx].rows[0].caloriesText = newVal
                                            blocks[blockIdx].rows[0].isCaloriesManuallyEdited = !newVal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                        }
                                        blocks[blockIdx].rows[0] = withAutoCardioCalories(
                                            equipmentKey: block.equipmentKey,
                                            equipmentName: block.equipmentName,
                                            phase: block.phase,
                                            row: blocks[blockIdx].rows[0]
                                        )
                                        if blocks[blockIdx].rows[0].isCompleted {
                                            updatePersistedSet(blockIdx: blockIdx, rowIdx: 0)
                                        }
                                    }
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private func inlineExtraField(
        _ title: String,
        placeholder: String = "—",
        isDecimal: Bool = true,
        fieldId: ActiveInputField,
        text: Binding<String>
    ) -> some View {
        HStack(spacing: 6) {
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(1)
            TextField(placeholder, text: text)
                .keyboardType(isDecimal ? .decimalPad : .numberPad)
                .multilineTextAlignment(.trailing)
                .font(.subheadline.weight(.semibold))
                .monospacedDigit()
                .focused($focusedField, equals: fieldId)
                .frame(maxWidth: .infinity)
        }
        .padding(.horizontal, 12)
        .frame(minHeight: 42)
        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .contentShape(Rectangle())
        .onTapGesture {
            focusedField = fieldId
        }
    }

    // MARK: - Pinned Bottom Area (Fixed Rest Timer + Finish CTA)

    private var bottomPinnedArea: some View {
        VStack(spacing: 8) {
            if restTimer.endDate != nil {
                InlineRestTimerStrip(timer: restTimer) { newEndDate in
                    session.restEndsAt = newEndDate
                    session.updatedAt = Date()
                    try? modelContext.save()
                    WidgetSyncService.publishSnapshot(in: modelContext)
                }
                .padding(.horizontal, NornirTheme.spacingMD)
            }

            Button {
                focusedField = nil
                handleFinishTap()
            } label: {
                Text(L10n.pick(zhHans: "结束本场训练", zhHant: "結束本場訓練", en: "Finish Session", ja: "トレーニングを終了"))
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 24)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
            .buttonBorderShape(.capsule)
            .tint(NornirTheme.trainFilledAccent)
            .padding(.horizontal, NornirTheme.spacingMD)
            .padding(.bottom, 10)
        }
        .padding(.top, 8)
        .background(.bar)
    }

    // MARK: - Session Lifecycle & Persistence

    private func ensureSessionStarted() {
        var changed = false
        if session.status != .inProgress {
            session.status = .inProgress
            changed = true
        }
        if session.startedAt == nil {
            session.startedAt = Date()
            changed = true
        }
        if changed {
            session.updatedAt = Date()
            try? modelContext.save()
        }
    }

    private func loadBlocksFromSession() {
        let planned = session.plannedItems
        let logsForThisSession = allLogs
            .filter { $0.sessionId == session.id }
            .sorted { $0.performedAt < $1.performedAt }

        var result: [ActiveExerciseBlockUI] = []

        for item in planned {
            let itemLogs = logsForThisSession.filter { $0.sessionItemId == item.id }
            let logsBySetIndex = Dictionary(grouping: itemLogs, by: \.setIndex)
            let prevSets = WorkoutPlanResolver.latestSessionLogs(
                for: item.equipmentKey,
                phase: item.phase,
                allLogs: allLogs,
                excludingSessionId: session.id,
                throughDayKey: session.dayKey
            )

            let maxLoggedIndex = itemLogs.map(\.setIndex).max() ?? 0
            let rowCount = max(max(1, item.rows.count), maxLoggedIndex)

            var rowsUI: [ActiveSetRowUI] = []
            for idx in 0..<rowCount {
                let setNum = idx + 1
                let matchedLog = logsBySetIndex[setNum]?.last
                let draft = idx < item.rows.count ? item.rows[idx] : item.rows.last
                let prevRef = idx < prevSets.count ? prevSets[idx] : prevSets.last
                let prevLabel = formatPreviousReference(prevRef)

                if let matchedLog {
                    var baseRow = ActiveSetRowUI(
                        weightText: WorkoutSetLog.cleanNumber(matchedLog.weight),
                        repsText: String(matchedLog.reps),
                        previousSummary: prevLabel,
                        isCompleted: true,
                        savedLogId: matchedLog.id,
                        isPR: matchedLog.isPR,
                        inclineText: matchedLog.inclinePercent > 0 ? WorkoutSetLog.cleanNumber(matchedLog.inclinePercent) : "",
                        speedText: matchedLog.speedKmh > 0 ? WorkoutSetLog.cleanNumber(matchedLog.speedKmh) : "",
                        resistanceText: matchedLog.resistanceLevel > 0 ? String(matchedLog.resistanceLevel) : "",
                        distanceText: matchedLog.distanceKm > 0 ? WorkoutSetLog.cleanNumber(matchedLog.distanceKm) : "",
                        caloriesText: matchedLog.caloriesBurned > 0 ? String(Int(matchedLog.caloriesBurned.rounded())) : ""
                    )
                    if item.phase == .cardio {
                        let autoEst = estimateCardioRowKcal(equipmentKey: item.equipmentKey, equipmentName: item.equipmentName, row: baseRow)
                        baseRow.isCaloriesManuallyEdited = matchedLog.caloriesBurned > 0 && abs(matchedLog.caloriesBurned - autoEst) > 2.0
                        if matchedLog.caloriesBurned <= 0 {
                            baseRow = withAutoCardioCalories(equipmentKey: item.equipmentKey, equipmentName: item.equipmentName, phase: item.phase, row: baseRow)
                        }
                    }
                    rowsUI.append(baseRow)
                } else {
                    let w = draft?.weight ?? (item.isTimed ? 15 : 20)
                    let r = draft?.reps ?? (item.isTimed ? 1 : 10)
                    let prevCardio = item.phase == .cardio ? prevRef : nil
                    let rawRow = ActiveSetRowUI(
                        weightText: WorkoutSetLog.cleanNumber(w),
                        repsText: String(max(1, r)),
                        previousSummary: prevLabel,
                        isCompleted: false,
                        savedLogId: nil,
                        inclineText: (prevCardio?.inclinePercent ?? 0) > 0 ? WorkoutSetLog.cleanNumber(prevCardio!.inclinePercent) : "",
                        speedText: (prevCardio?.speedKmh ?? 0) > 0 ? WorkoutSetLog.cleanNumber(prevCardio!.speedKmh) : "",
                        resistanceText: (prevCardio?.resistanceLevel ?? 0) > 0 ? String(prevCardio!.resistanceLevel) : ""
                    )
                    rowsUI.append(withAutoCardioCalories(equipmentKey: item.equipmentKey, equipmentName: item.equipmentName, phase: item.phase, row: rawRow))
                }
            }

            result.append(ActiveExerciseBlockUI(
                id: item.id,
                equipmentKey: item.equipmentKey,
                equipmentName: item.equipmentName,
                categoryKey: item.categoryKey,
                phase: item.phase,
                unit: item.unit,
                rows: rowsUI,
                isExpanded: true
            ))
        }

        blocks = result
    }

    private func persistDraftItems() {
        let updated: [WorkoutSessionItem] = blocks.map { block in
            let rows = block.rows.map { row in
                WorkoutSessionRow(
                    weight: max(0, parseDouble(row.weightText)),
                    reps: block.isTimed ? 1 : max(1, parseInt(row.repsText))
                )
            }
            return WorkoutSessionItem(
                id: block.id,
                equipmentKey: block.equipmentKey,
                equipmentName: block.equipmentName,
                categoryKey: block.categoryKey,
                phaseRaw: block.phase.rawValue,
                unit: block.unit,
                rows: rows
            )
        }
        session.plannedItems = updated
        session.updatedAt = Date()
        try? modelContext.save()
    }

    private func appendExercises(_ list: [GymEquipment]) {
        guard !list.isEmpty else { return }
        withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
            for eq in list {
                let item = WorkoutPlanResolver.buildSessionItem(for: eq, allLogs: allLogs)
                let prevSets = WorkoutPlanResolver.latestSessionLogs(
                    for: eq.remoteKey,
                    phase: item.phase,
                    allLogs: allLogs,
                    excludingSessionId: session.id,
                    throughDayKey: session.dayKey
                )
                let rowsUI = item.rows.enumerated().map { idx, row in
                    let prevRef = idx < prevSets.count ? prevSets[idx] : prevSets.last
                    let prevCardio = item.phase == .cardio ? prevRef : nil
                    let raw = ActiveSetRowUI(
                        weightText: WorkoutSetLog.cleanNumber(row.weight),
                        repsText: String(row.reps),
                        previousSummary: formatPreviousReference(prevRef),
                        isCompleted: false,
                        savedLogId: nil,
                        inclineText: (prevCardio?.inclinePercent ?? 0) > 0 ? WorkoutSetLog.cleanNumber(prevCardio!.inclinePercent) : "",
                        speedText: (prevCardio?.speedKmh ?? 0) > 0 ? WorkoutSetLog.cleanNumber(prevCardio!.speedKmh) : "",
                        resistanceText: (prevCardio?.resistanceLevel ?? 0) > 0 ? String(prevCardio!.resistanceLevel) : ""
                    )
                    return withAutoCardioCalories(equipmentKey: item.equipmentKey, equipmentName: item.equipmentName, phase: item.phase, row: raw)
                }
                blocks.append(ActiveExerciseBlockUI(
                    id: item.id,
                    equipmentKey: item.equipmentKey,
                    equipmentName: item.equipmentName,
                    categoryKey: item.categoryKey,
                    phase: item.phase,
                    unit: item.unit,
                    rows: rowsUI,
                    isExpanded: true
                ))
            }
        }
        persistDraftItems()
        stepTick += 1
    }

    private func removeExerciseBlock(at blockIdx: Int) {
        guard blocks.indices.contains(blockIdx) else { return }
        let block = blocks[blockIdx]
        let toDelete = allLogs.filter { $0.sessionId == session.id && $0.sessionItemId == block.id }
        for log in toDelete {
            modelContext.delete(log)
        }
        withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
            _ = blocks.remove(at: blockIdx)
        }
        WorkoutPlanResolver.recomputePRFlags(for: block.equipmentKey, unit: block.unit, in: allLogs.filter { !toDelete.contains($0) })
        persistDraftItems()
        stepTick += 1
    }

    private func addSetRow(to blockIdx: Int) {
        guard blocks.indices.contains(blockIdx) else { return }
        let lastRow = blocks[blockIdx].rows.last
        let newRow = ActiveSetRowUI(
            weightText: lastRow?.weightText ?? "20",
            repsText: lastRow?.repsText ?? "10",
            previousSummary: lastRow?.previousSummary ?? "—",
            isCompleted: false,
            savedLogId: nil
        )
        withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
            blocks[blockIdx].rows.append(newRow)
        }
        persistDraftItems()
        stepTick += 1
    }

    private func removeLastUncompletedSet(from blockIdx: Int) {
        guard blocks.indices.contains(blockIdx),
              blocks[blockIdx].rows.count > 1,
              blocks[blockIdx].rows.last?.isCompleted == false else { return }
        withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
            _ = blocks[blockIdx].rows.removeLast()
        }
        persistDraftItems()
        stepTick += 1
    }

    private func toggleCompleteSet(blockIdx: Int, rowIdx: Int) {
        guard blocks.indices.contains(blockIdx), blocks[blockIdx].rows.indices.contains(rowIdx) else { return }
        let block = blocks[blockIdx]
        let row = block.rows[rowIdx]

        if row.isCompleted {
            if let logId = row.savedLogId, let existing = allLogs.first(where: { $0.id == logId }) {
                modelContext.delete(existing)
                let remaining = allLogs.filter { $0.id != logId }
                WorkoutPlanResolver.recomputePRFlags(for: block.equipmentKey, unit: block.unit, in: remaining)
                try? modelContext.save()
            }
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                blocks[blockIdx].rows[rowIdx].isCompleted = false
                blocks[blockIdx].rows[rowIdx].savedLogId = nil
                blocks[blockIdx].rows[rowIdx].isPR = false
            }
            persistDraftItems()
            stepTick += 1
            return
        }

        let weightVal = max(0, parseDouble(row.weightText))
        let repsVal = block.isTimed ? 1 : max(1, parseInt(row.repsText))

        let cal = Calendar.current
        let nowComps = cal.dateComponents([.hour, .minute, .second], from: Date())
        let performedAt = cal.date(
            bySettingHour: nowComps.hour ?? 12,
            minute: nowComps.minute ?? 0,
            second: nowComps.second ?? 0,
            of: DayKeyFormatter.startOfDay(sessionDate)
        ) ?? sessionDate

        let inclineVal = max(0, parseDouble(row.inclineText))
        let speedVal = max(0, parseDouble(row.speedText))
        let resistanceVal = max(0, parseNonNegativeInt(row.resistanceText))
        let distanceVal = max(0, parseDouble(row.distanceText))
        let resolvedCalories: Double = {
            if let explicit = parseOptionalDouble(row.caloriesText), explicit >= 0 {
                return explicit
            }
            if block.isTimed {
                return WorkoutCalorieEstimator.estimateTimedPhaseCalories(
                    phase: block.phase,
                    equipmentKey: block.equipmentKey,
                    equipmentName: block.equipmentName,
                    durationMinutes: weightVal,
                    bodyWeightKg: effectiveBodyWeightKg,
                    inclinePercent: inclineVal,
                    speedKmh: speedVal,
                    resistanceLevel: resistanceVal,
                    distanceKm: distanceVal
                )
            }
            return 0
        }()

        let newLog = WorkoutSetLog(
            performedAt: performedAt,
            equipmentKey: block.equipmentKey,
            equipmentNameSnapshot: block.equipmentName,
            categoryKeySnapshot: block.categoryKey,
            phase: block.phase,
            setIndex: rowIdx + 1,
            weight: weightVal,
            unit: block.unit,
            reps: repsVal,
            isPR: false,
            sessionId: session.id,
            sessionItemId: block.id,
            inclinePercent: inclineVal,
            speedKmh: speedVal,
            resistanceLevel: resistanceVal,
            distanceKm: distanceVal,
            caloriesBurned: resolvedCalories
        )
        newLog.dayKey = session.dayKey
        modelContext.insert(newLog)
        if let eq = equipmentByKey[block.equipmentKey] {
            eq.lastUsedAt = Date()
        }
        WorkoutPlanResolver.recomputePRFlags(for: block.equipmentKey, unit: block.unit, in: allLogs + [newLog])
        try? modelContext.save()

        withAnimation(NornirMotion.celebrate(reduceMotion: reduceMotion)) {
            blocks[blockIdx].rows[rowIdx].isCompleted = true
            blocks[blockIdx].rows[rowIdx].savedLogId = newLog.id
            blocks[blockIdx].rows[rowIdx].isPR = newLog.isPR
            if block.phase == .cardio && blocks[blockIdx].rows[rowIdx].caloriesText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && resolvedCalories > 0 {
                blocks[blockIdx].rows[rowIdx].caloriesText = String(Int(resolvedCalories.rounded()))
            }
        }
        completedTick += 1
        persistDraftItems()

        if block.phase == .strength && !block.isTimed {
            restTimer.start()
            session.restEndsAt = restTimer.endDate
            try? modelContext.save()
        }

        // Sync mid-session progress to Apple Calendar & Home Screen Widget immediately
        WidgetSyncService.publishSnapshot(in: modelContext)
        let freshLogs = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? (allLogs + [newLog])
        let dayLogs = freshLogs.filter { $0.dayKey == session.dayKey }
        let day = sessionDate
        let title = session.title.isEmpty ? nil : session.title
        Task {
            await CalendarSyncService.shared.syncWorkoutDay(day: day, logs: dayLogs, sessionTitle: title)
        }
    }

    private func updatePersistedSet(blockIdx: Int, rowIdx: Int) {
        guard blocks.indices.contains(blockIdx),
              blocks[blockIdx].rows.indices.contains(rowIdx),
              let logId = blocks[blockIdx].rows[rowIdx].savedLogId,
              let existing = allLogs.first(where: { $0.id == logId }) else { return }
        let block = blocks[blockIdx]
        let row = block.rows[rowIdx]
        let w = max(0, parseDouble(row.weightText))
        let inc = max(0, parseDouble(row.inclineText))
        let spd = max(0, parseDouble(row.speedText))
        let res = max(0, parseNonNegativeInt(row.resistanceText))
        let dist = max(0, parseDouble(row.distanceText))
        existing.weight = w
        existing.reps = block.isTimed ? 1 : max(1, parseInt(row.repsText))
        existing.inclinePercent = inc
        existing.speedKmh = spd
        existing.resistanceLevel = res
        existing.distanceKm = dist
        if let explicit = parseOptionalDouble(row.caloriesText), explicit >= 0 {
            existing.caloriesBurned = explicit
        } else if block.isTimed {
            existing.caloriesBurned = WorkoutCalorieEstimator.estimateTimedPhaseCalories(
                phase: block.phase,
                equipmentKey: block.equipmentKey,
                equipmentName: block.equipmentName,
                durationMinutes: w,
                bodyWeightKg: effectiveBodyWeightKg,
                inclinePercent: inc,
                speedKmh: spd,
                resistanceLevel: res,
                distanceKm: dist
            )
        } else {
            existing.caloriesBurned = 0
        }
        WorkoutPlanResolver.recomputePRFlags(for: block.equipmentKey, unit: block.unit, in: allLogs)
        blocks[blockIdx].rows[rowIdx].isPR = existing.isPR
        try? modelContext.save()
    }

    private func handleFinishTap() {
        persistDraftItems()
        if totalActualCompletedEntries == 0 {
            showEmptyExitConfirm = true
        } else if !blocks.isEmpty && completedExercisesCount < totalExercisesCount {
            showPartialFinishConfirm = true
        } else {
            completeSessionAndDismiss()
        }
    }

    private func completeSessionAndDismiss() {
        // Lock completed session's plannedItems down to ONLY actually completed exercises/sets
        let completedSnapshot: [WorkoutSessionItem] = blocks.compactMap { block in
            let doneRows = block.rows.filter(\.isCompleted).map { row in
                WorkoutSessionRow(
                    weight: max(0, parseDouble(row.weightText)),
                    reps: block.isTimed ? 1 : max(1, parseInt(row.repsText))
                )
            }
            guard !doneRows.isEmpty else { return nil }
            return WorkoutSessionItem(
                id: block.id,
                equipmentKey: block.equipmentKey,
                equipmentName: block.equipmentName,
                categoryKey: block.categoryKey,
                phaseRaw: block.phase.rawValue,
                unit: block.unit,
                rows: doneRows
            )
        }

        let now = Date()
        session.plannedItems = completedSnapshot
        session.status = .completed
        session.endedAt = now
        session.restEndsAt = nil
        if let startedAt = session.startedAt {
            session.durationSeconds = max(1, Int(now.timeIntervalSince(startedAt)))
        }
        session.updatedAt = now
        restTimer.stop()
        try? modelContext.save()
        completedTick += 1
        WidgetSyncService.publishSnapshot(in: modelContext)

        let freshLogs = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? allLogs
        let dayLogs = freshLogs.filter { $0.dayKey == session.dayKey }
        let day = sessionDate
        let title = session.title.isEmpty ? nil : session.title
        let duration = session.durationSeconds
        Task {
            await CalendarSyncService.shared.syncWorkoutDay(
                day: day,
                logs: dayLogs,
                sessionTitle: title,
                durationSeconds: duration
            )
        }
        onFinished?()
        dismiss()
    }

    private func revertSessionToPlannedAndDismiss() {
        session.status = .planned
        session.startedAt = nil
        session.endedAt = nil
        session.durationSeconds = 0
        session.restEndsAt = nil
        session.updatedAt = Date()
        restTimer.stop()
        try? modelContext.save()
        WidgetSyncService.publishSnapshot(in: modelContext)
        dismiss()
    }

    private func deleteActiveSessionAndDismiss() {
        let dayKey = session.dayKey
        let linkedLogs = allLogs.filter { $0.sessionId == session.id }
        var affectedPairs: Set<String> = []
        for log in linkedLogs {
            if log.phase == .strength {
                affectedPairs.insert("\(log.equipmentKey)|\(log.unit)")
            }
            modelContext.delete(log)
        }
        modelContext.delete(session)
        restTimer.stop()
        try? modelContext.save()

        let remaining = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? []
        for pair in affectedPairs {
            let parts = pair.split(separator: "|", maxSplits: 1).map(String.init)
            if parts.count == 2 {
                WorkoutPlanResolver.recomputePRFlags(for: parts[0], unit: parts[1], in: remaining)
            }
        }
        try? modelContext.save()

        if let day = DayKeyFormatter.date(from: dayKey) {
            let dayLogs = remaining.filter { $0.dayKey == dayKey }
            Task {
                await CalendarSyncService.shared.syncWorkoutDay(day: day, logs: dayLogs)
            }
        }
        dismiss()
    }

    private func formatPreviousReference(_ log: WorkoutSetLog?) -> String {
        guard let log else { return "—" }
        if log.unit == "min" { return "\(WorkoutSetLog.cleanNumber(log.weight))分" }
        if log.weight <= 0 { return "自重×\(log.reps)" }
        return "\(WorkoutSetLog.cleanNumber(log.weight))×\(log.reps)"
    }

    private func parseDouble(_ s: String) -> Double {
        Double(s.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? 0
    }

    private func parseOptionalDouble(_ s: String) -> Double? {
        let cleaned = s.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")
        guard !cleaned.isEmpty else { return nil }
        return Double(cleaned)
    }

    private func parseInt(_ s: String) -> Int {
        Int(s.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 10
    }

    private func parseNonNegativeInt(_ s: String) -> Int {
        max(0, Int(s.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0)
    }
}

// MARK: - Dedicated Structure-Locked Completed Workout Editor (Correct Weight/Reps/Duration ONLY — Zero Add Items!)

private struct CompletedSetEditRow: Identifiable {
    let id: UUID
    let setIndex: Int
    var weightText: String
    var repsText: String
    var inclineText: String
    var speedText: String
    var resistanceText: String
    var distanceText: String
    var caloriesText: String
    var isCaloriesManuallyEdited: Bool = false
}

private enum CompletedEditField: Hashable {
    case weight(UUID)
    case reps(UUID)
    case cardioExtra(UUID, CardioMetricKind)
}

private struct CompletedExerciseEditGroup: Identifiable {
    let id: String
    let equipmentKey: String
    let equipmentName: String
    let phase: WorkoutPhase
    let unit: String
    var rows: [CompletedSetEditRow]

    var isTimed: Bool { unit == "min" || phase != .strength }
}

struct CompletedWorkoutEditorSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Query(sort: \WorkoutSetLog.performedAt) private var allLogs: [WorkoutSetLog]
    @Query(sort: \BodyMetricRecord.recordedAt, order: .reverse) private var bodyRecords: [BodyMetricRecord]

    let session: WorkoutSession
    var onSaved: (() -> Void)? = nil

    @State private var config = AIConfigStore.shared
    @State private var durationMinutes: Int = 30
    @State private var groups: [CompletedExerciseEditGroup] = []
    @State private var didInitialize = false
    @State private var showDeleteConfirm = false
    @State private var savedTick = 0
    @FocusState private var focusedField: CompletedEditField?

    private var effectiveBodyWeightKg: Double {
        WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg: bodyRecords.first(where: \.hasWeight)?.weightKg,
            sex: config.bodySex
        )
    }

    private func recomputeCompletedCardioKcal(group: CompletedExerciseEditGroup, row: inout CompletedSetEditRow) {
        guard group.phase == .cardio, !row.isCaloriesManuallyEdited else { return }
        let mins = max(0, Double(row.weightText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? 0)
        let inc = max(0, Double(row.inclineText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? 0)
        let spd = max(0, Double(row.speedText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? 0)
        let res = max(0, Int(row.resistanceText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0)
        let dist = max(0, Double(row.distanceText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? 0)
        let est = WorkoutCalorieEstimator.estimateCardioCalories(
            equipmentKey: group.equipmentKey,
            equipmentName: group.equipmentName,
            durationMinutes: mins,
            bodyWeightKg: effectiveBodyWeightKg,
            inclinePercent: inc,
            speedKmh: spd,
            resistanceLevel: res,
            distanceKm: dist
        )
        row.caloriesText = est > 0 ? String(Int(est.rounded())) : ""
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: NornirTheme.spacingMD) {
                    // Session summary & duration correction card
                    NornirCard {
                        VStack(alignment: .leading, spacing: 12) {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(session.title.isEmpty ? "已完成训练" : session.title)
                                        .font(.headline)
                                    Text("\(session.dayKey) · 已锁定项目结构")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .monospacedDigit()
                                }
                                Spacer()
                                Image(systemName: "lock.fill")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }

                            Divider()

                            Stepper(value: $durationMinutes, in: 1...360, step: 5) {
                                HStack {
                                    Text("训练总时长")
                                        .font(.subheadline)
                                    Spacer()
                                    Text("\(durationMinutes) 分钟")
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(NornirTheme.trainAccent)
                                        .monospacedDigit()
                                }
                            }
                        }
                    }

                    if groups.isEmpty {
                        NornirEmptyState(
                            symbol: "checkmark.seal",
                            tint: NornirTheme.trainAccent,
                            title: "暂无可修正的动作记录",
                            subtitle: "该训练场次下没有逐组日志。如需新增训练内容，请返回首页新建一场训练计划。"
                        )
                    } else {
                        ForEach(Array(groups.enumerated()), id: \.element.id) { gIdx, group in
                            NornirCard(padding: 14) {
                                VStack(alignment: .leading, spacing: 10) {
                                    HStack {
                                        Text(group.equipmentName)
                                            .font(.headline)
                                        Spacer()
                                        Text(group.isTimed ? group.phase.title : "\(group.rows.count) 组")
                                            .font(.caption.weight(.medium))
                                            .foregroundStyle(.secondary)
                                            .monospacedDigit()
                                    }

                                    if group.isTimed {
                                        let cardioSpec = CardioEquipmentSpec.resolve(equipmentKey: group.equipmentKey, equipmentName: group.equipmentName)
                                        ForEach(Array(group.rows.enumerated()), id: \.element.id) { rIdx, row in
                                            VStack(spacing: 8) {
                                                HStack {
                                                    Text("时长（分钟）")
                                                        .font(.subheadline)
                                                        .foregroundStyle(.secondary)
                                                    Spacer()
                                                    TextField("20", text: Binding(
                                                        get: { groups[gIdx].rows[rIdx].weightText },
                                                        set: { v in
                                                            groups[gIdx].rows[rIdx].weightText = v
                                                            recomputeCompletedCardioKcal(group: groups[gIdx], row: &groups[gIdx].rows[rIdx])
                                                        }
                                                    ))
                                                    .keyboardType(.decimalPad)
                                                    .multilineTextAlignment(.center)
                                                    .font(.body.weight(.semibold))
                                                    .monospacedDigit()
                                                    .focused($focusedField, equals: .weight(row.id))
                                                    .frame(width: 84, height: 40)
                                                    .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                                                    .contentShape(Rectangle())
                                                    .onTapGesture { focusedField = .weight(row.id) }
                                                }

                                                if group.phase == .cardio {
                                                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                                                        ForEach(cardioSpec.fields) { field in
                                                            let fid = CompletedEditField.cardioExtra(row.id, field.kind)
                                                            HStack(spacing: 6) {
                                                                Text(field.shortLabel)
                                                                    .font(.caption)
                                                                    .foregroundStyle(.secondary)
                                                                    .lineLimit(1)
                                                                TextField("—", text: Binding(
                                                                    get: {
                                                                        let r = groups[gIdx].rows[rIdx]
                                                                        switch field.kind {
                                                                        case .incline: return r.inclineText
                                                                        case .speed: return r.speedText
                                                                        case .resistance: return r.resistanceText
                                                                        case .distance: return r.distanceText
                                                                        case .calories: return r.caloriesText
                                                                        }
                                                                    },
                                                                    set: { v in
                                                                        switch field.kind {
                                                                        case .incline: groups[gIdx].rows[rIdx].inclineText = v
                                                                        case .speed: groups[gIdx].rows[rIdx].speedText = v
                                                                        case .resistance: groups[gIdx].rows[rIdx].resistanceText = v
                                                                        case .distance: groups[gIdx].rows[rIdx].distanceText = v
                                                                        case .calories:
                                                                            groups[gIdx].rows[rIdx].caloriesText = v
                                                                            groups[gIdx].rows[rIdx].isCaloriesManuallyEdited = !v.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                                                        }
                                                                        recomputeCompletedCardioKcal(group: groups[gIdx], row: &groups[gIdx].rows[rIdx])
                                                                    }
                                                                ))
                                                                .keyboardType(field.isDecimal ? .decimalPad : .numberPad)
                                                                .multilineTextAlignment(.trailing)
                                                                .font(.subheadline.weight(.semibold))
                                                                .monospacedDigit()
                                                                .focused($focusedField, equals: fid)
                                                                .frame(maxWidth: .infinity)
                                                            }
                                                            .padding(.horizontal, 12)
                                                            .frame(minHeight: 42)
                                                            .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                                                            .contentShape(Rectangle())
                                                            .onTapGesture { focusedField = fid }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    } else {
                                        HStack(spacing: 8) {
                                            Text("组")
                                                .frame(width: 30, alignment: .center)
                                            Text("重量（\(group.unit)）")
                                                .frame(maxWidth: .infinity, alignment: .center)
                                            Text("次数")
                                                .frame(width: 84, alignment: .center)
                                        }
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(.secondary)

                                        ForEach(Array(group.rows.enumerated()), id: \.element.id) { rIdx, row in
                                            HStack(spacing: 8) {
                                                Text("\(row.setIndex)")
                                                    .font(.subheadline.weight(.semibold))
                                                    .monospacedDigit()
                                                    .foregroundStyle(.secondary)
                                                    .frame(width: 30, alignment: .center)

                                                TextField("0", text: $groups[gIdx].rows[rIdx].weightText)
                                                    .keyboardType(.decimalPad)
                                                    .multilineTextAlignment(.center)
                                                    .font(.body.weight(.semibold))
                                                    .monospacedDigit()
                                                    .focused($focusedField, equals: .weight(row.id))
                                                    .frame(maxWidth: .infinity, minHeight: 40)
                                                    .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                                                    .contentShape(Rectangle())
                                                    .onTapGesture { focusedField = .weight(row.id) }

                                                TextField("10", text: $groups[gIdx].rows[rIdx].repsText)
                                                    .keyboardType(.numberPad)
                                                    .multilineTextAlignment(.center)
                                                    .font(.body.weight(.semibold))
                                                    .monospacedDigit()
                                                    .focused($focusedField, equals: .reps(row.id))
                                                    .frame(width: 84, height: 40)
                                                    .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                                                    .contentShape(Rectangle())
                                                    .onTapGesture { focusedField = .reps(row.id) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text("已完成训练不支持新增项目或增删组数，仅支持修正已记录的重量、次数与时长。如需继续练其他项目，请返回首页新建一场新的训练计划。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 12)
                        .padding(.top, 4)

                    Button(role: .destructive) {
                        focusedField = nil
                        showDeleteConfirm = true
                    } label: {
                        Label("删除这场训练", systemImage: "trash")
                            .font(.subheadline.weight(.semibold))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 6)
                    }
                    .buttonStyle(.bordered)
                    .tint(.red)
                    .padding(.top, 6)
                }
                .padding(.horizontal, NornirTheme.spacingMD)
                .padding(.top, 10)
                .padding(.bottom, 28)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(Color(.systemGroupedBackground))
            .navigationTitle("修正训练记录")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        focusedField = nil
                        saveCorrections()
                    }
                    .fontWeight(.semibold)
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("完成") {
                        focusedField = nil
                    }
                    .fontWeight(.semibold)
                }
            }
            .onAppear {
                if !didInitialize {
                    didInitialize = true
                    loadRecordedLogsOnly()
                }
            }
            .confirmationDialog(
                "确认删除这场训练？",
                isPresented: $showDeleteConfirm,
                titleVisibility: .visible
            ) {
                Button("删除训练", role: .destructive) {
                    deleteCompletedSessionAndDismiss()
                }
                Button("取消", role: .cancel) {}
            } message: {
                let count = allLogs.filter { $0.sessionId == session.id }.count
                Text("将删除「\(session.title.isEmpty ? "已完成训练" : session.title)」及关联的 \(count) 条训练记录，并重算个人纪录与同步日历。")
            }
            .sensoryFeedback(.success, trigger: savedTick)
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private func loadRecordedLogsOnly() {
        durationMinutes = max(1, Int((Double(session.durationSeconds) / 60.0).rounded()))
        let recorded = allLogs
            .filter { $0.sessionId == session.id }
            .sorted {
                if $0.performedAt != $1.performedAt { return $0.performedAt < $1.performedAt }
                return $0.setIndex < $1.setIndex
            }

        var order: [String] = []
        var bucket: [String: [WorkoutSetLog]] = [:]
        for log in recorded {
            let key = log.sessionItemId?.uuidString ?? "\(log.phaseRaw)-\(log.equipmentKey)"
            if bucket[key] == nil { order.append(key) }
            bucket[key, default: []].append(log)
        }

        groups = order.compactMap { key in
            guard let logs = bucket[key], let first = logs.first else { return nil }
            let rows = logs.enumerated().map { idx, log in
                let autoEst: Double = first.phase == .cardio ? WorkoutCalorieEstimator.estimateCardioCalories(
                    equipmentKey: first.equipmentKey,
                    equipmentName: first.equipmentNameSnapshot,
                    durationMinutes: log.durationMinutes,
                    bodyWeightKg: effectiveBodyWeightKg,
                    inclinePercent: log.inclinePercent,
                    speedKmh: log.speedKmh,
                    resistanceLevel: log.resistanceLevel,
                    distanceKm: log.distanceKm
                ) : 0
                let isCustom = log.caloriesBurned > 0 && abs(log.caloriesBurned - autoEst) > 2.0
                return CompletedSetEditRow(
                    id: log.id,
                    setIndex: idx + 1,
                    weightText: WorkoutSetLog.cleanNumber(log.weight),
                    repsText: String(log.reps),
                    inclineText: log.inclinePercent > 0 ? WorkoutSetLog.cleanNumber(log.inclinePercent) : "",
                    speedText: log.speedKmh > 0 ? WorkoutSetLog.cleanNumber(log.speedKmh) : "",
                    resistanceText: log.resistanceLevel > 0 ? String(log.resistanceLevel) : "",
                    distanceText: log.distanceKm > 0 ? WorkoutSetLog.cleanNumber(log.distanceKm) : "",
                    caloriesText: log.caloriesBurned > 0
                        ? String(Int(log.caloriesBurned.rounded()))
                        : (autoEst > 0 ? String(Int(autoEst.rounded())) : ""),
                    isCaloriesManuallyEdited: isCustom
                )
            }
            return CompletedExerciseEditGroup(
                id: key,
                equipmentKey: first.equipmentKey,
                equipmentName: first.equipmentNameSnapshot,
                phase: first.phase,
                unit: first.unit,
                rows: rows
            )
        }
    }

    private func saveCorrections() {
        let logById = Dictionary(uniqueKeysWithValues: allLogs.map { ($0.id, $0) })
        var affectedPairs: Set<String> = []

        for group in groups {
            for row in group.rows {
                guard let target = logById[row.id] else { continue }
                let w = max(0, Double(row.weightText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? target.weight)
                let r = group.isTimed ? 1 : max(1, Int(row.repsText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? target.reps)
                target.weight = w
                target.reps = r
                if group.phase == .cardio {
                    let inc = max(0, Double(row.inclineText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? 0)
                    let spd = max(0, Double(row.speedText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? 0)
                    let res = max(0, Int(row.resistanceText.trimmingCharacters(in: .whitespacesAndNewlines)) ?? 0)
                    let dist = max(0, Double(row.distanceText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")) ?? 0)
                    target.inclinePercent = inc
                    target.speedKmh = spd
                    target.resistanceLevel = res
                    target.distanceKm = dist
                    let cleanedCal = row.caloriesText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")
                    if let explicit = Double(cleanedCal), explicit >= 0 {
                        target.caloriesBurned = explicit
                    } else {
                        target.caloriesBurned = WorkoutCalorieEstimator.estimateCardioCalories(
                            equipmentKey: group.equipmentKey,
                            equipmentName: group.equipmentName,
                            durationMinutes: w,
                            bodyWeightKg: effectiveBodyWeightKg,
                            inclinePercent: inc,
                            speedKmh: spd,
                            resistanceLevel: res,
                            distanceKm: dist
                        )
                    }
                }
                if group.phase == .strength {
                    affectedPairs.insert("\(group.equipmentKey)|\(group.unit)")
                }
            }
        }

        session.durationSeconds = max(60, durationMinutes * 60)
        session.updatedAt = Date()

        for pair in affectedPairs {
            let parts = pair.split(separator: "|", maxSplits: 1).map(String.init)
            if parts.count == 2 {
                WorkoutPlanResolver.recomputePRFlags(for: parts[0], unit: parts[1], in: allLogs)
            }
        }

        try? modelContext.save()
        savedTick += 1

        if let dayDate = DayKeyFormatter.date(from: session.dayKey) {
            let freshLogs = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? allLogs
            let dayLogs = freshLogs.filter { $0.dayKey == session.dayKey }
            let title = session.title.isEmpty ? nil : session.title
            let duration = session.durationSeconds
            Task {
                await CalendarSyncService.shared.syncWorkoutDay(
                    day: dayDate,
                    logs: dayLogs,
                    sessionTitle: title,
                    durationSeconds: duration
                )
            }
        }
        onSaved?()
        dismiss()
    }

    private func deleteCompletedSessionAndDismiss() {
        let dayKey = session.dayKey
        let linked = allLogs.filter { $0.sessionId == session.id }
        var affectedPairs: Set<String> = []
        for log in linked {
            if log.phase == .strength {
                affectedPairs.insert("\(log.equipmentKey)|\(log.unit)")
            }
            modelContext.delete(log)
        }
        modelContext.delete(session)
        try? modelContext.save()

        let remaining = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? []
        for pair in affectedPairs {
            let parts = pair.split(separator: "|", maxSplits: 1).map(String.init)
            if parts.count == 2 {
                WorkoutPlanResolver.recomputePRFlags(for: parts[0], unit: parts[1], in: remaining)
            }
        }
        try? modelContext.save()

        if let dayDate = DayKeyFormatter.date(from: dayKey) {
            let dayLogs = remaining.filter { $0.dayKey == dayKey }
            Task {
                await CalendarSyncService.shared.syncWorkoutDay(day: dayDate, logs: dayLogs)
            }
        }
        onSaved?()
        dismiss()
    }
}

// MARK: - Unified Multi-Select Exercise Picker (Muscle-Group Filter + Thumb-Reachable Bottom CTA)

struct SessionExercisePickerSheet: View {
    @Environment(\.dismiss) private var dismiss

    let categories: [EquipmentCategory]
    let equipments: [GymEquipment]
    let allLogs: [WorkoutSetLog]
    var allowsMultiSelect: Bool = false
    let onSelectMultiple: ([GymEquipment]) -> Void

    init(
        categories: [EquipmentCategory],
        equipments: [GymEquipment],
        allLogs: [WorkoutSetLog],
        allowsMultiSelect: Bool = false,
        onSelect: @escaping ([GymEquipment]) -> Void
    ) {
        self.categories = categories
        self.equipments = equipments
        self.allLogs = allLogs
        self.allowsMultiSelect = allowsMultiSelect
        self.onSelectMultiple = onSelect
    }

    @State private var selectedCategoryKey: String? = nil
    @State private var searchText: String = ""
    @State private var selectedKeys: [String] = []
    @State private var showAddCustom = false

    private var activeEquipments: [GymEquipment] {
        equipments.filter { !$0.isArchived && $0.remoteKey != "eq-warmup-general" && $0.remoteKey != "eq-stretch-general" }
    }

    private var recentEquipments: [GymEquipment] {
        activeEquipments
            .filter { $0.lastUsedAt != nil }
            .sorted { ($0.lastUsedAt ?? .distantPast) > ($1.lastUsedAt ?? .distantPast) }
            .prefix(5)
            .map { $0 }
    }

    private var filteredEquipments: [GymEquipment] {
        let q = searchText.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return activeEquipments.filter { eq in
            let catOK = (selectedCategoryKey == nil) || (eq.categoryKey == selectedCategoryKey)
            let textOK = q.isEmpty
                || eq.name.lowercased().contains(q)
                || eq.aliases.lowercased().contains(q)
            return catOK && textOK
        }
    }

    private var groupedCategories: [(category: EquipmentCategory, items: [GymEquipment])] {
        categories.compactMap { cat in
            let items = filteredEquipments.filter { $0.categoryKey == cat.remoteKey }
            return items.isEmpty ? nil : (cat, items)
        }
    }

    var body: some View {
        NavigationStack {
            List {
                // Muscle-group / category filter pills directly inside grouped list top section (harmonious with .searchable!)
                Section {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            categoryChip(title: "全部", key: nil)
                            ForEach(categories) { cat in
                                categoryChip(title: cat.name, key: cat.remoteKey)
                            }
                        }
                    }
                    .listRowInsets(EdgeInsets(top: 6, leading: 12, bottom: 6, trailing: 12))
                    .listRowBackground(Color.clear)
                }

                if searchText.isEmpty && selectedCategoryKey == nil && !recentEquipments.isEmpty {
                    Section("最近使用") {
                        ForEach(recentEquipments) { eq in
                            equipmentPickerRow(eq)
                        }
                    }
                }

                ForEach(groupedCategories, id: \.category.remoteKey) { group in
                    Section(group.category.name) {
                        ForEach(group.items) { eq in
                            equipmentPickerRow(eq)
                        }
                    }
                }

                Section {
                    Button {
                        showAddCustom = true
                    } label: {
                        Label("新建自定义动作 / 器械", systemImage: "plus")
                            .foregroundStyle(NornirTheme.trainAccent)
                    }
                }
            }
            .listStyle(.insetGrouped)
            .searchable(text: $searchText, prompt: "搜索动作或器械")
            .safeAreaInset(edge: .bottom) {
                if allowsMultiSelect {
                    VStack(spacing: 0) {
                        Button {
                            let byKey = Dictionary(uniqueKeysWithValues: activeEquipments.map { ($0.remoteKey, $0) })
                            let chosen = selectedKeys.compactMap { byKey[$0] }
                            onSelectMultiple(chosen)
                            dismiss()
                        } label: {
                            Text(selectedKeys.isEmpty ? "请勾选要添加的动作" : "添加 \(selectedKeys.count) 个动作")
                                .font(.headline)
                                .frame(maxWidth: .infinity, minHeight: 24)
                        }
                        .buttonStyle(.glassProminent)
                        .controlSize(.large)
                        .buttonBorderShape(.capsule)
                        .tint(NornirTheme.trainFilledAccent)
                        .disabled(selectedKeys.isEmpty)
                        .padding(.horizontal, NornirTheme.spacingMD)
                        .padding(.top, 10)
                        .padding(.bottom, 10)
                    }
                    .background(.bar)
                }
            }
            .navigationTitle("选择动作")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
            }
            .sheet(isPresented: $showAddCustom) {
                AddEquipmentSheet(categories: categories)
            }
        }
    }

    private func categoryChip(title: String, key: String?) -> some View {
        let active = selectedCategoryKey == key
        return Button(title) {
            selectedCategoryKey = key
        }
        .font(.subheadline.weight(.medium))
        .padding(.horizontal, 13)
        .padding(.vertical, 7)
        .foregroundStyle(active ? .white : .primary)
        .background(
            active ? NornirTheme.trainFilledAccent : Color(.secondarySystemGroupedBackground),
            in: Capsule()
        )
        .buttonStyle(.plain)
    }

    private func equipmentPickerRow(_ eq: GymEquipment) -> some View {
        let isSelected = selectedKeys.contains(eq.remoteKey)
        let last = allLogs.first { $0.equipmentKey == eq.remoteKey }
        return Button {
            if allowsMultiSelect {
                if let idx = selectedKeys.firstIndex(of: eq.remoteKey) {
                    selectedKeys.remove(at: idx)
                } else {
                    selectedKeys.append(eq.remoteKey)
                }
            } else {
                onSelectMultiple([eq])
                dismiss()
            }
        } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(eq.name)
                        .font(.body.weight(.medium))
                        .foregroundStyle(.primary)
                    if let last {
                        Text("上次 \(last.formattedSummary)")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                    }
                }
                Spacer()
                if allowsMultiSelect {
                    Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                        .font(.title3)
                        .foregroundStyle(isSelected ? NornirTheme.trainAccent : Color(.tertiaryLabel))
                } else {
                    Image(systemName: "plus")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(NornirTheme.trainAccent)
                }
            }
        }
    }
}

// MARK: - Create / Edit Reusable Workout Template Sheet

struct WorkoutTemplateEditorSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Query(sort: \EquipmentCategory.sortOrder) private var categories: [EquipmentCategory]
    @Query(sort: \GymEquipment.sortOrder) private var equipments: [GymEquipment]
    @Query(sort: \WorkoutSetLog.performedAt, order: .reverse) private var allLogs: [WorkoutSetLog]
    @Query(sort: \BodyMetricRecord.recordedAt, order: .reverse) private var bodyRecords: [BodyMetricRecord]

    let existingTemplate: WorkoutTemplate?

    @State private var name: String = ""
    @State private var colorToken: String = "mint"
    @State private var items: [WorkoutTemplateItem] = []
    @State private var showPicker = false

    var body: some View {
        NavigationStack {
            Form {
                Section("模板名称") {
                    TextField("如：胸 + 三头、推日、全身基础", text: $name)
                }

                Section {
                    ForEach(Array(items.enumerated()), id: \.element.id) { idx, item in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(item.equipmentName)
                                    .font(.subheadline.weight(.medium))
                                Text(item.defaultUnit == "min" ? "计时项目" : "默认 \(item.targetSets) 组")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                            Spacer()
                            if item.defaultUnit != "min" {
                                Stepper("", value: $items[idx].targetSets, in: 1...10)
                                    .labelsHidden()
                            }
                        }
                    }
                    .onDelete { offsets in
                        items.remove(atOffsets: offsets)
                    }
                    .onMove { from, to in
                        items.move(fromOffsets: from, toOffset: to)
                    }

                    Button {
                        showPicker = true
                    } label: {
                        Label("添加动作到模板", systemImage: "plus")
                            .foregroundStyle(NornirTheme.trainAccent)
                    }
                } header: {
                    Text("包含动作（\(items.count)）")
                }

                if let existingTemplate {
                    Section {
                        Button("删除该模板", role: .destructive) {
                            modelContext.delete(existingTemplate)
                            try? modelContext.save()
                            dismiss()
                        }
                    }
                }
            }
            .navigationTitle(existingTemplate == nil ? "新建训练模板" : "编辑模板")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        saveTemplate()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || items.isEmpty)
                }
            }
            .onAppear {
                if let tpl = existingTemplate {
                    name = tpl.name
                    colorToken = tpl.colorToken
                    items = tpl.items
                }
            }
            .sheet(isPresented: $showPicker) {
                SessionExercisePickerSheet(
                    categories: categories.filter { !$0.isArchived },
                    equipments: equipments.filter { !$0.isArchived },
                    allLogs: allLogs,
                    allowsMultiSelect: true
                ) { selected in
                    for eq in selected {
                        let phase = WorkoutPhase.defaultPhase(forCategoryKey: eq.categoryKey)
                        let isTimed = eq.defaultUnit == "min" || phase != .strength
                        items.append(WorkoutTemplateItem(
                            equipmentKey: eq.remoteKey,
                            equipmentName: eq.name,
                            categoryKey: eq.categoryKey,
                            phaseRaw: phase.rawValue,
                            targetSets: isTimed ? 1 : 3,
                            defaultReps: isTimed ? 1 : 12,
                            defaultWeight: isTimed ? 20 : 0,
                            defaultUnit: eq.defaultUnit
                        ))
                    }
                }
            }
        }
    }

    private func saveTemplate() {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let subtitle = items.prefix(4).map(\.equipmentName).joined(separator: " · ")
        if let existingTemplate {
            existingTemplate.name = clean
            existingTemplate.subtitle = subtitle
            existingTemplate.colorToken = colorToken
            existingTemplate.items = items
        } else {
            let tpl = WorkoutTemplate(
                name: clean,
                subtitle: subtitle,
                colorToken: colorToken,
                items: items,
                sortOrder: 50,
                isPreset: false
            )
            modelContext.insert(tpl)
        }
        try? modelContext.save()
        dismiss()
    }
}
