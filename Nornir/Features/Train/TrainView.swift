import SwiftData
import SwiftUI

private enum TrainSubTab: String, CaseIterable, Identifiable {
    case workout = "训练"
    case body = "身体"

    var id: String { rawValue }
    var localizedTitle: String { L10n.t(rawValue) }
}

private struct TaskBuilderRequest: Identifiable {
    let id = UUID()
    let targetDate: Date
    let existingSession: WorkoutSession?
    let prefillTitle: String
    let prefillTemplateKey: String?
    let prefillItems: [WorkoutSessionItem]
    let isAdditionalSessionToday: Bool
}

private struct ActiveSessionTarget: Identifiable {
    let id: UUID
    let session: WorkoutSession
    let openPickerOnAppear: Bool
}

private struct ExerciseHistoryRequest: Identifiable {
    let id = UUID()
    let equipmentKey: String
    let equipmentName: String
}

private struct CompletedExerciseLine: Identifiable {
    let id: String
    let equipmentKey: String
    let name: String
    let isPR: Bool
    let summary: String
    let isStrength: Bool
}

struct TrainView: View {
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Query(sort: \EquipmentCategory.sortOrder) private var categories: [EquipmentCategory]
    @Query(sort: \GymEquipment.sortOrder) private var equipments: [GymEquipment]
    @Query(sort: \WorkoutSetLog.performedAt, order: .reverse) private var allLogs: [WorkoutSetLog]
    @Query(sort: \WorkoutTemplate.sortOrder) private var templates: [WorkoutTemplate]
    @Query(sort: \WorkoutSession.updatedAt, order: .reverse) private var allSessions: [WorkoutSession]
    @Query private var weeklyPlanEntries: [WeeklyPlanEntry]
    @Query(sort: \BodyMetricRecord.recordedAt, order: .reverse) private var bodyRecords: [BodyMetricRecord]

    @Binding var selectedDate: Date
    var resumeActiveWorkoutTick: Int = 0
    let onOpenAssistant: () -> Void
    let onOpenSettings: () -> Void
    let onOpenAISettings: () -> Void

    @State private var activeSubTab: TrainSubTab = .workout
    @State private var showMascotGallery = false
    @State private var taskBuilderRequest: TaskBuilderRequest? = nil
    @State private var activeSessionTarget: ActiveSessionTarget? = nil
    @State private var editingCompletedSession: WorkoutSession? = nil
    @State private var pendingSessionToLaunch: WorkoutSession? = nil

    @State private var showWeeklyPlanEditor = false
    @State private var showMonthlyHistory = false
    @State private var showInsightsSheet = false
    @State private var showCatalogManager = false
    @State private var showTemplateManager = false
    @State private var historyRequest: ExerciseHistoryRequest? = nil
    @State private var saveTemplateSourceSession: WorkoutSession? = nil
    @State private var saveTemplateNameInput: String = ""
    @State private var sessionPendingDelete: WorkoutSession? = nil
    @State private var showDeletePlannedConfirm = false
    @State private var showDeleteLegacyConfirm = false
    @State private var calendarSyncAlertMessage: String? = nil

    // Independent per-session expand/collapse state for exercise lists
    @State private var expandedSessionIDs: Set<UUID> = []
    @State private var isVirtualPlanExpanded: Bool = false
    @State private var isLegacyCardExpanded: Bool = false

    // Body subtab modal bindings
    @State private var showLogWeightSheet: Bool = false
    @State private var showBodyFatSheet: Bool = false
    @State private var showBodyProfileSheet: Bool = false

    @State private var hapticTick: Int = 0
    @State private var finishedFeedbackTick: Int = 0

    private var calendar: Calendar {
        var cal = Calendar.current
        cal.firstWeekday = 2
        return cal
    }

    private var equipmentByKey: [String: GymEquipment] {
        Dictionary(uniqueKeysWithValues: equipments.map { ($0.remoteKey, $0) })
    }

    private var templateByKey: [String: WorkoutTemplate] {
        Dictionary(uniqueKeysWithValues: templates.map { ($0.remoteKey, $0) })
    }

    private var selectedDayKey: String {
        DayKeyFormatter.dayKey(for: selectedDate)
    }

    private var todayDayKey: String {
        DayKeyFormatter.dayKey(for: Date())
    }

    private var displayedWeekDates: [Date] {
        DayKeyFormatter.weekDates(for: selectedDate)
    }

    private var isViewingCurrentWeek: Bool {
        DayKeyFormatter.weekStartKey(for: selectedDate) == DayKeyFormatter.weekStartKey(for: Date())
    }

    private var activeInProgressSession: WorkoutSession? {
        allSessions.first { $0.status == .inProgress }
    }

    private var selectedDaySessions: [WorkoutSession] {
        allSessions
            .filter { $0.dayKey == selectedDayKey }
            .sorted { ($0.startedAt ?? $0.updatedAt) < ($1.startedAt ?? $1.updatedAt) }
    }

    private var selectedDayInProgressSessions: [WorkoutSession] {
        selectedDaySessions.filter { $0.status == .inProgress }
    }

    private var selectedDayPlannedSessions: [WorkoutSession] {
        selectedDaySessions
            .filter { $0.status == .planned }
            .sorted { $0.updatedAt < $1.updatedAt }
    }

    private var selectedDayCompletedSessions: [WorkoutSession] {
        selectedDaySessions
            .filter { $0.status == .completed }
            .sorted { ($0.startedAt ?? $0.updatedAt) < ($1.startedAt ?? $1.updatedAt) }
    }

    private var selectedDayPlannedSession: WorkoutSession? {
        selectedDayPlannedSessions.first
    }

    private var selectedDayLogs: [WorkoutSetLog] {
        allLogs
            .filter { $0.dayKey == selectedDayKey }
            .sorted { $0.performedAt < $1.performedAt }
    }

    private var selectedDayLegacyLogs: [WorkoutSetLog] {
        selectedDayLogs.filter { $0.sessionId == nil }
    }

    private var resolvedPlanForSelectedDate: WeeklyPlanEntry? {
        WorkoutPlanResolver.resolveWeeklyEntry(for: selectedDate, entries: weeklyPlanEntries)
    }

    /// Total independent workout cards to render for the selected day.
    private var selectedDayCardCount: Int {
        selectedDayInProgressSessions.count
            + selectedDayPlannedSessions.count
            + selectedDayCompletedSessions.count
            + (selectedDayLegacyLogs.isEmpty ? 0 : 1)
    }

    private var isMultiSessionDay: Bool {
        selectedDayCardCount >= 2
    }

    private var hasGlobalActiveWorkout: Bool {
        activeInProgressSession != nil
    }

    private var dayLayoutSignature: String {
        let ids = selectedDaySessions.map { "\($0.id.uuidString)-\($0.statusRaw)" }.joined(separator: ",")
        return "\(selectedDayKey)|\(ids)|legacy:\(selectedDayLegacyLogs.count)|plan:\(resolvedPlanForSelectedDate?.id.uuidString ?? "none")"
    }

    private var calendarWeekLoads: [MuscleRegionLoad] {
        WorkoutAnalytics.calendarWeekMuscleLoad(logs: allLogs, referenceDate: selectedDate)
    }

    private var activeEquipmentCount: Int {
        equipments.filter { !$0.isArchived }.count
    }

    private var weekHasAnyPlanOrLog: Bool {
        displayedWeekDates.contains { date in
            let dk = DayKeyFormatter.dayKey(for: date)
            if allSessions.contains(where: { $0.dayKey == dk }) { return true }
            if legacyRecordedDayKeys.contains(dk) { return true }
            if let entry = WorkoutPlanResolver.resolveWeeklyEntry(for: date, entries: weeklyPlanEntries) {
                if entry.isRestDay || !entry.title.isEmpty || entry.templateKey != nil {
                    return true
                }
            }
            return false
        }
    }

    private var completedDayKeys: Set<String> {
        Set(allSessions.filter { $0.status == .completed }.map(\.dayKey))
    }

    private var legacyRecordedDayKeys: Set<String> {
        Set(allLogs.filter { $0.sessionId == nil }.map(\.dayKey))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: NornirTheme.spacingMD) {
                    if activeSubTab == .workout {
                        if let live = activeInProgressSession, live.dayKey != selectedDayKey {
                            liveOtherDayBanner(live)
                        }

                        weeklyPlanCard
                        todayWorkoutTaskCard
                        workoutToolsRow
                        weeklyHeatmapCard
                    } else {
                        BodyMetricsSectionView(
                            selectedDate: selectedDate,
                            onOpenSettings: onOpenAISettings,
                            showLogWeightSheet: $showLogWeightSheet,
                            showBodyFatSheet: $showBodyFatSheet,
                            showProfileGoalSheet: $showBodyProfileSheet
                        )
                    }
                }
                .padding(.horizontal, NornirTheme.spacingMD)
                .padding(.top, 8)
                .padding(.bottom, 36)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(activeSubTab == .workout ? "训练" : "身体")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    if activeSubTab == .workout {
                        Button {
                            hapticTick += 1
                            showMonthlyHistory = true
                        } label: {
                            Image(systemName: "calendar")
                        }
                        .tint(.primary)
                        .accessibilityLabel("月历记录")
                    } else {
                        Button {
                            showBodyProfileSheet = true
                        } label: {
                            Image(systemName: "slider.horizontal.3")
                        }
                        .tint(.primary)
                        .accessibilityLabel("身体目标")
                    }
                }

                ToolbarItem(placement: .principal) {
                    Picker("模式", selection: $activeSubTab) {
                        ForEach(TrainSubTab.allCases) { tab in
                            Text(tab.localizedTitle).tag(tab)
                        }
                    }
                    .pickerStyle(.segmented)
                    .frame(width: 148)
                }

                ToolbarItem(placement: .topBarTrailing) {
                    Button(action: onOpenAssistant) {
                        Image(systemName: "sparkles")
                    }
                    .tint(.primary)
                    .accessibilityLabel("打开 AI 助手")
                }

                ToolbarSpacer(.fixed, placement: .topBarTrailing)

                ToolbarItem(placement: .topBarTrailing) {
                    Button(action: onOpenSettings) {
                        Image(systemName: "gearshape")
                    }
                    .tint(.primary)
                    .accessibilityLabel("设置")
                }
            }
            .sheet(item: $taskBuilderRequest, onDismiss: launchPendingSessionIfNeeded) { req in
                WorkoutTaskBuilderSheet(
                    targetDate: req.targetDate,
                    existingSession: req.existingSession,
                    prefillTitle: req.prefillTitle,
                    prefillTemplateKey: req.prefillTemplateKey,
                    prefillItems: req.prefillItems,
                    isAdditionalSessionToday: req.isAdditionalSessionToday
                ) { startedSession in
                    pendingSessionToLaunch = startedSession
                }
            }
            .sheet(item: $activeSessionTarget) { target in
                ActiveWorkoutSessionSheet(
                    session: target.session,
                    openPickerOnAppear: target.openPickerOnAppear,
                    onFinished: {
                        finishedFeedbackTick += 1
                    }
                )
            }
            .sheet(item: $editingCompletedSession) { completed in
                CompletedWorkoutEditorSheet(session: completed) {
                    finishedFeedbackTick += 1
                }
            }
            .sheet(isPresented: $showWeeklyPlanEditor) {
                WeeklyPlanEditorSheet(referenceDate: selectedDate)
            }
            .sheet(isPresented: $showMonthlyHistory) {
                MonthlyHistorySheet(
                    selectedDate: $selectedDate,
                    completedDayKeys: completedDayKeys,
                    legacyDayKeys: legacyRecordedDayKeys
                )
            }
            .sheet(isPresented: $showInsightsSheet) {
                WorkoutInsightsSheet(
                    referenceDate: selectedDate,
                    allLogs: allLogs,
                    categories: categories,
                    loads: calendarWeekLoads
                )
            }
            .sheet(isPresented: $showCatalogManager) {
                EquipmentCatalogView()
            }
            .sheet(isPresented: $showTemplateManager) {
                TemplateManagerSheet()
            }
            .sheet(item: $historyRequest) { req in
                ExerciseHistorySheet(
                    equipmentKey: req.equipmentKey,
                    equipmentName: req.equipmentName,
                    accentColor: NornirTheme.trainAccent,
                    allLogs: allLogs
                )
            }
            .alert("存为训练模板", isPresented: Binding(
                get: { saveTemplateSourceSession != nil },
                set: { if !$0 { saveTemplateSourceSession = nil } }
            )) {
                TextField("模板名称", text: $saveTemplateNameInput)
                Button("保存") {
                    if let source = saveTemplateSourceSession {
                        saveCompletedSessionAsTemplate(source, name: saveTemplateNameInput)
                    }
                    saveTemplateSourceSession = nil
                }
                Button("取消", role: .cancel) {
                    saveTemplateSourceSession = nil
                }
            } message: {
                Text("把本次训练的动作清单存为可复用模板，下次一键导入。")
            }
            .confirmationDialog(
                "确认删除这场训练？",
                isPresented: Binding(
                    get: { sessionPendingDelete != nil },
                    set: { if !$0 { sessionPendingDelete = nil } }
                ),
                titleVisibility: .visible
            ) {
                if let target = sessionPendingDelete {
                    Button("删除训练", role: .destructive) {
                        deleteWorkoutSession(target)
                        sessionPendingDelete = nil
                    }
                }
                Button("取消", role: .cancel) {
                    sessionPendingDelete = nil
                }
            } message: {
                if let target = sessionPendingDelete {
                    let count = allLogs.filter { $0.sessionId == target.id }.count
                    let titleLabel = target.title.isEmpty ? "训练记录" : target.title
                    let slotPrefix = sessionTimestampHeader(target).map { "\($0) · " } ?? ""
                    if target.status == .planned {
                        Text("将删除计划场次「\(titleLabel)」，不影响当天其他训练或训练模板。")
                    } else {
                        Text("将删除「\(slotPrefix)\(titleLabel)」及关联的 \(count) 条训练记录，并自动重新计算个人纪录与同步日历。")
                    }
                }
            }
            .confirmationDialog(
                "删除当日训练计划？",
                isPresented: $showDeletePlannedConfirm,
                titleVisibility: .visible
            ) {
                Button("删除当日计划", role: .destructive) {
                    deleteSelectedDayPlan()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("仅移除 \(DayKeyFormatter.monthDayLabel(for: selectedDate)) 的训练安排，不会影响其他日期或训练模板。")
            }
            .confirmationDialog(
                "删除当日全部训练记录？",
                isPresented: $showDeleteLegacyConfirm,
                titleVisibility: .visible
            ) {
                Button("删除记录", role: .destructive) {
                    deleteSelectedDayLegacyLogs()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("将删除 \(DayKeyFormatter.monthDayLabel(for: selectedDate)) 的 \(selectedDayLegacyLogs.count) 条训练日志并重算个人纪录。")
            }
            .alert(
                "Apple 日历同步",
                isPresented: Binding(
                    get: { calendarSyncAlertMessage != nil },
                    set: { if !$0 { calendarSyncAlertMessage = nil } }
                )
            ) {
                Button("好的", role: .cancel) { calendarSyncAlertMessage = nil }
            } message: {
                Text(calendarSyncAlertMessage ?? "")
            }
            .sheet(isPresented: $showMascotGallery) {
                LittleNornGallerySheet()
            }
            .onChange(of: resumeActiveWorkoutTick) { _, _ in
                activeSubTab = .workout
                WidgetSyncService.reconcileAndPublish(in: modelContext)
                if let live = activeInProgressSession {
                    activeSessionTarget = ActiveSessionTarget(id: live.id, session: live, openPickerOnAppear: false)
                }
            }
            .onChange(of: allLogs.count) { _, _ in
                WidgetSyncService.publishSnapshot(in: modelContext)
            }
            .onChange(of: allSessions.count) { _, _ in
                WidgetSyncService.publishSnapshot(in: modelContext)
            }
            .onChange(of: weeklyPlanEntries.count) { _, _ in
                WidgetSyncService.publishSnapshot(in: modelContext)
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
            .sensoryFeedback(.success, trigger: finishedFeedbackTick)
        }
    }

    // MARK: - Section 1: Apple Calendar Style Weekly Plan Card

    private var weeklyPlanCard: some View {
        NornirCard(padding: 16) {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 8) {
                            Text("周计划")
                                .font(.headline)

                            if !isViewingCurrentWeek {
                                Button("回到今天") {
                                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                        selectedDate = Date()
                                    }
                                    hapticTick += 1
                                }
                                .font(.caption2.weight(.semibold))
                                .buttonStyle(.bordered)
                                .controlSize(.mini)
                                .tint(NornirTheme.trainAccent)
                            }
                        }

                        Text(DayKeyFormatter.weekRangeFullLabel(for: selectedDate))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                    }

                    Spacer()

                    Button {
                        hapticTick += 1
                        showWeeklyPlanEditor = true
                    } label: {
                        Label("编辑", systemImage: "pencil")
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(NornirTheme.trainAccent)
                    }
                    .buttonStyle(.plain)
                }

                HStack(spacing: 0) {
                    ForEach(Array(displayedWeekDates.enumerated()), id: \.offset) { idx, date in
                        weeklyDayColumn(date: date, isoWeekday: idx + 1)
                    }
                }
                .padding(.horizontal, -4)
                .gesture(
                    DragGesture(minimumDistance: 30)
                        .onEnded { value in
                            if value.translation.width < -40 {
                                shiftWeek(by: 1)
                            } else if value.translation.width > 40 {
                                shiftWeek(by: -1)
                            }
                        }
                )
            }
        }
    }

    private func weeklyDayColumn(date: Date, isoWeekday: Int) -> some View {
        let dk = DayKeyFormatter.dayKey(for: date)
        let isSelected = dk == selectedDayKey
        let isToday = calendar.isDateInToday(date)
        let isPast = dk < todayDayKey

        let daySessions = allSessions.filter { $0.dayKey == dk }
        let isInProgress = daySessions.contains { $0.status == .inProgress }
        let isCompleted = daySessions.contains { $0.status == .completed }
        let plannedSessions = daySessions.filter { $0.status == .planned }
        let hasLegacy = legacyRecordedDayKeys.contains(dk)
        let weeklyPlan = WorkoutPlanResolver.resolveWeeklyEntry(for: date, entries: weeklyPlanEntries)
        let formalCount = daySessions.count
        let totalTrackCount = formalCount + (hasLegacy && !isCompleted ? 1 : 0)

        let badgeText: String = {
            if formalCount >= 2 {
                return "\(formalCount) 场"
            }
            if let active = daySessions.first(where: { $0.status == .inProgress || $0.status == .completed }) {
                return WorkoutPlanResolver.shortBadge(title: active.title, templateKey: active.templateKey, isRestDay: false)
            }
            if hasLegacy { return "自由练" }
            if let plannedSession = plannedSessions.first {
                return WorkoutPlanResolver.shortBadge(title: plannedSession.title, templateKey: plannedSession.templateKey, isRestDay: false)
            }
            if let weeklyPlan {
                return WorkoutPlanResolver.shortBadge(title: weeklyPlan.title, templateKey: weeklyPlan.templateKey, isRestDay: weeklyPlan.isRestDay)
            }
            return "—"
        }()

        // Priority: inProgress -> remaining planned -> completed/legacy
        let hasRemainingPlanned = !plannedSessions.isEmpty
            || (daySessions.isEmpty && !hasLegacy && weeklyPlan != nil && weeklyPlan?.isRestDay == false && (!(weeklyPlan?.title.isEmpty ?? true) || weeklyPlan?.templateKey != nil))
        let _ = totalTrackCount

        return Button {
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                selectedDate = date
            }
            hapticTick += 1
        } label: {
            VStack(spacing: 5) {
                Text(DayKeyFormatter.weekdayShortLabel(for: isoWeekday))
                    .font(.caption.weight(.medium))
                    .foregroundStyle(.secondary)

                Text("\(calendar.component(.day, from: date))")
                    .font(.headline.weight(.semibold))
                    .monospacedDigit()
                    .foregroundStyle(
                        isSelected ? .white : (isToday ? NornirTheme.trainAccent : .primary)
                    )
                    .frame(width: 34, height: 34)
                    .background {
                        if isSelected {
                            Circle().fill(NornirTheme.trainFilledAccent)
                        } else if isToday {
                            Circle().strokeBorder(NornirTheme.trainAccent, lineWidth: 1.5)
                        }
                    }

                if weekHasAnyPlanOrLog {
                    Text(badgeText)
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(badgeText == "—" || badgeText == "休息" ? Color(.tertiaryLabel) : .secondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)

                    dayStatusIndicator(
                        isInProgress: isInProgress,
                        isCompleted: isCompleted || hasLegacy,
                        hasPlannedWorkout: hasRemainingPlanned,
                        isPast: isPast
                    )
                    .frame(height: 12)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 2)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private func dayStatusIndicator(
        isInProgress: Bool,
        isCompleted: Bool,
        hasPlannedWorkout: Bool,
        isPast: Bool
    ) -> some View {
        // Priority: inProgress -> remaining planned -> all completed
        if isInProgress {
            Image(systemName: "circle.dashed")
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(NornirTheme.trainAccent)
        } else if hasPlannedWorkout && isPast {
            Circle()
                .strokeBorder(Color(.tertiaryLabel), lineWidth: 1.2)
                .frame(width: 6, height: 6)
        } else if hasPlannedWorkout {
            Circle()
                .fill(NornirTheme.trainAccent.opacity(0.75))
                .frame(width: 5, height: 5)
        } else if isCompleted {
            Image(systemName: "checkmark")
                .font(.system(size: 9, weight: .bold))
                .foregroundStyle(NornirTheme.trainAccent)
        } else {
            Color.clear
        }
    }

    // MARK: - Section 2: Composable Day Workout Area ("One Summary per Day, One Card per Session")

    @ViewBuilder
    private var todayWorkoutTaskCard: some View {
        VStack(alignment: .leading, spacing: NornirTheme.spacingSM) {
            if selectedDayCardCount == 0 {
                if let weekly = resolvedPlanForSelectedDate {
                    if weekly.isRestDay {
                        restDayCard
                    } else if !weekly.title.isEmpty || weekly.templateKey != nil {
                        virtualWeeklyPlannedCard(weekly)
                    } else {
                        unplannedCard
                    }
                } else {
                    unplannedCard
                }
            } else {
                if isMultiSessionDay {
                    multiSessionDailySummaryHeader
                }

                VStack(spacing: 12) {
                    // 1. In-progress sessions always pinned at top
                    ForEach(selectedDayInProgressSessions) { active in
                        inProgressCard(active, isMultiSession: isMultiSessionDay)
                    }

                    // 2. Planned sessions next (above completed receipts so the upcoming session is easy to reach)
                    ForEach(Array(selectedDayPlannedSessions.enumerated()), id: \.element.id) { idx, planned in
                        plannedSessionCard(
                            planned,
                            isMultiSession: isMultiSessionDay,
                            isPrimaryAction: selectedDayInProgressSessions.isEmpty && idx == 0
                        )
                    }

                    // 3. Completed sessions in chronological order, each in its own clean NornirCard
                    ForEach(selectedDayCompletedSessions) { completed in
                        completedSessionCard(completed, isMultiSession: isMultiSessionDay)
                    }

                    // 4. Legacy pre-session free logs (if any) kept cleanly separate at the bottom
                    if !selectedDayLegacyLogs.isEmpty {
                        legacyRecordedCard(logs: selectedDayLegacyLogs, isMultiSession: isMultiSessionDay)
                    }
                }
            }
        }
        .animation(NornirMotion.standard(reduceMotion: reduceMotion), value: dayLayoutSignature)
    }

    // Lightweight daily aggregate header sitting directly on systemGroupedBackground (ONLY when 2+ cards exist)
    private var multiSessionDailySummaryHeader: some View {
        let isToday = calendar.isDateInToday(selectedDate)
        let formalCount = selectedDayInProgressSessions.count
            + selectedDayPlannedSessions.count
            + selectedDayCompletedSessions.count
        let hasLegacy = !selectedDayLegacyLogs.isEmpty

        let titleText: String = {
            let prefix = isToday ? "今日训练" : "\(DayKeyFormatter.monthDayLabel(for: selectedDate))训练"
            if formalCount > 0 && hasLegacy {
                return "\(prefix) · \(formalCount) 场 · 另有自由记录"
            }
            if formalCount > 0 {
                return "\(prefix) · \(formalCount) 场"
            }
            return prefix
        }()

        let completedSessions = selectedDayCompletedSessions
        let completedSessionIds = Set(completedSessions.map(\.id))
        let completedLogs = selectedDayLogs.filter { log in
            guard let sid = log.sessionId else { return false }
            return completedSessionIds.contains(sid)
        }
        let totalCompletedDurationSec = completedSessions.reduce(0) { $0 + max(0, $1.durationSeconds) }
        let completedStrengthLogs = completedLogs.filter { $0.phase == .strength }
        let totalCompletedVolumeKg = completedStrengthLogs.reduce(0.0) { $0 + $1.volumeInKg }
        let totalCompletedDistKm = completedLogs.reduce(0.0) { $0 + max(0, $1.distanceKm) }
        let totalCompletedTimedMins = completedLogs.filter { $0.unit == "min" }.reduce(0.0) { $0 + $1.durationMinutes }
        let completedWeightKg = WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg: bodyRecords.first(where: \.hasWeight)?.weightKg,
            sex: AIConfigStore.shared.bodySex
        )
        let totalCompletedKcal = Int(WorkoutCalorieEstimator.dailyBurnSummary(
            logs: completedLogs,
            sessions: completedSessions,
            bodyWeightKg: completedWeightKg
        ).totalBurnedKcal.rounded())

        let subtitleText: String = {
            var parts: [String] = []
            if !selectedDayInProgressSessions.isEmpty {
                parts.append(L10n.pick(
                    zhHans: "进行中 \(selectedDayInProgressSessions.count) 场",
                    zhHant: "進行中 \(selectedDayInProgressSessions.count) 場",
                    en: "\(selectedDayInProgressSessions.count) active",
                    ja: "実施中 \(selectedDayInProgressSessions.count) 件"
                ))
            }
            if !selectedDayPlannedSessions.isEmpty {
                parts.append(L10n.pick(
                    zhHans: "待开始 \(selectedDayPlannedSessions.count) 场",
                    zhHant: "待開始 \(selectedDayPlannedSessions.count) 場",
                    en: "\(selectedDayPlannedSessions.count) planned",
                    ja: "予定 \(selectedDayPlannedSessions.count) 件"
                ))
            }
            if !completedSessions.isEmpty {
                parts.append(L10n.pick(
                    zhHans: "已完成 \(completedSessions.count) 场",
                    zhHant: "已完成 \(completedSessions.count) 場",
                    en: "\(completedSessions.count) done",
                    ja: "完了 \(completedSessions.count) 件"
                ))
                if totalCompletedDurationSec >= 60 {
                    parts.append(formatCompactChineseDuration(totalCompletedDurationSec))
                } else if totalCompletedTimedMins > 0 {
                    parts.append("\(WorkoutSetLog.cleanNumber(totalCompletedTimedMins)) \(L10n.t("分钟"))")
                }
                if totalCompletedVolumeKg > 0 {
                    parts.append("\(formattedThousands(Int(totalCompletedVolumeKg.rounded()))) kg")
                } else if totalCompletedDistKm > 0 {
                    parts.append("\(WorkoutSetLog.cleanNumber(totalCompletedDistKm)) km")
                } else if !completedStrengthLogs.isEmpty {
                    parts.append("\(completedStrengthLogs.count) \(L10n.t("组"))")
                }
                if totalCompletedKcal > 0 {
                    parts.append("\(totalCompletedKcal) kcal")
                }
            }
            return parts.joined(separator: " · ")
        }()

        return HStack(alignment: .center, spacing: 10) {
            VStack(alignment: .leading, spacing: 3) {
                Text(titleText)
                    .font(.headline)
                    .foregroundStyle(.primary)
                    .monospacedDigit()

                if !subtitleText.isEmpty {
                    Text(subtitleText)
                        .font(.caption)
                        .foregroundStyle(NornirTheme.secondaryLabel)
                        .monospacedDigit()
                        .lineLimit(2)
                }
            }

            Spacer(minLength: 6)

            if isToday {
                littleNornBadge(pose: totalTrainingDays >= 14 ? .crown : .fire, size: 36)
            }

            Button {
                openNewTaskBuilder(isAdditionalSessionToday: true)
            } label: {
                Label(isToday ? "加练" : "新建一场", systemImage: "plus")
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(NornirTheme.trainAccent)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(isToday ? "加练一场" : "新建一场训练")
        }
        .padding(.horizontal, 4)
    }

    // State A: Live Active Workout Task
    private func inProgressCard(_ session: WorkoutSession, isMultiSession: Bool) -> some View {
        let items = session.plannedItems
        let sLogs = allLogs.filter { $0.sessionId == session.id }
        let completedItemIds = completedItemSet(for: items, sessionLogs: sLogs)
        let totalSets = items.filter { !$0.isTimed }.reduce(0) { $0 + $1.targetSetsCount }
        let doneSets = sLogs.filter { $0.phase == .strength }.count
        let progress: Double = {
            let denom = max(1, items.reduce(0) { $0 + $1.targetSetsCount })
            let num = min(denom, sLogs.count)
            return Double(num) / Double(denom)
        }()
        let nextExercise = items.first { !completedItemIds.contains($0.id) }
        let timeHeader = sessionTimestampHeader(session)

        return NornirCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    if isMultiSession, let timeHeader {
                        Text(timeHeader)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                        Spacer()
                        Label("进行中", systemImage: "record.circle.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                    } else {
                        Label("训练进行中", systemImage: "record.circle.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                        Spacer()
                        Text(session.title.isEmpty ? "自由训练" : session.title)
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }

                    Menu {
                        Button("删除本场训练", systemImage: "trash", role: .destructive) {
                            sessionPendingDelete = session
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .frame(width: 32, height: 32)
                            .contentShape(Rectangle())
                    }
                    .tint(.secondary)
                    .accessibilityLabel("进行中训练操作")
                }

                if isMultiSession {
                    Text(session.title.isEmpty ? "自由训练" : session.title)
                        .font(.title3.weight(.bold))
                }

                TimelineView(.periodic(from: .now, by: 1)) { timeline in
                    let start = session.startedAt ?? timeline.date
                    let elapsed = max(0, Int(timeline.date.timeIntervalSince(start)))
                    Text(DayKeyFormatter.formatDurationMMSS(elapsed))
                        .font(.largeTitle.weight(.bold))
                        .fontDesign(.rounded)
                        .monospacedDigit()
                        .contentTransition(.numericText())
                }

                ProgressView(value: progress)
                    .tint(NornirTheme.trainAccent)

                VStack(alignment: .leading, spacing: 4) {
                    Text(totalSets > 0
                         ? "已完成 \(completedItemIds.count)/\(items.count) 个动作 · \(doneSets)/\(totalSets) 组"
                         : "已完成 \(completedItemIds.count)/\(items.count) 项")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()

                    if let nextExercise {
                        Text("当前 · \(nextExercise.equipmentName)")
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(.primary)
                    } else if !items.isEmpty {
                        Text("计划动作已全部完成 · 进入可结束训练")
                            .font(.caption)
                            .foregroundStyle(NornirTheme.trainAccent)
                    }
                }

                Button {
                    hapticTick += 1
                    activeSessionTarget = ActiveSessionTarget(id: session.id, session: session, openPickerOnAppear: false)
                } label: {
                    Label("继续训练", systemImage: "play.fill")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 24)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .buttonBorderShape(.capsule)
                .tint(NornirTheme.trainFilledAccent)
            }
        }
    }

    // State B: Independent Per-Session Completed Receipt Card
    private func completedSessionCard(_ session: WorkoutSession, isMultiSession: Bool) -> some View {
        let sLogs = selectedDayLogs.filter { $0.sessionId == session.id }
        let durationSec = max(0, session.durationSeconds)
        let strengthLogs = sLogs.filter { $0.phase == .strength }
        let cardioLogs = sLogs.filter { $0.phase == .cardio }
        let totalVolumeKg = strengthLogs.reduce(0.0) { $0 + $1.volumeInKg }
        let totalCardioDist = sLogs.reduce(0.0) { $0 + max(0, $1.distanceKm) }
        let effectiveWeight = WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg: bodyRecords.first(where: \.hasWeight)?.weightKg,
            sex: AIConfigStore.shared.bodySex
        )
        let sessionBurn = WorkoutCalorieEstimator.dailyBurnSummary(
            logs: sLogs,
            sessions: [session],
            bodyWeightKg: effectiveWeight
        )
        let totalCardioKcal = sessionBurn.totalBurnedKcal
        let totalTimedMins = sLogs.filter { $0.unit == "min" }.reduce(0.0) { $0 + $1.durationMinutes }
        let isPureCardio = strengthLogs.isEmpty && !cardioLogs.isEmpty
        let isOnlyWarmupOrStretch = strengthLogs.isEmpty && cardioLogs.isEmpty

        let lines = buildCompletedExerciseLines(from: sLogs)
        let defaultLimit = isMultiSession ? 2 : 5
        let isExpanded = expandedSessionIDs.contains(session.id)
        let visibleLines = isExpanded ? lines : Array(lines.prefix(defaultLimit))
        let hiddenCount = max(0, lines.count - defaultLimit)

        let isToday = calendar.isDateInToday(selectedDate)
        let timeHeader = sessionTimestampHeader(session)
        let sessionTitle = session.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "训练完成" : session.title

        return NornirCard {
            VStack(alignment: .leading, spacing: 12) {
                // Header row
                HStack(spacing: 8) {
                    if isMultiSession {
                        Text(timeHeader ?? "已完成场次")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()

                        Spacer()

                        Label("已完成", systemImage: "checkmark.circle.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                    } else {
                        Label(
                            isToday ? "今日训练已完成" : "\(DayKeyFormatter.monthDayLabel(for: selectedDate)) · 已完成",
                            systemImage: "checkmark.circle.fill"
                        )
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(NornirTheme.trainAccent)

                        Spacer()

                        Button {
                            openNewTaskBuilder(isAdditionalSessionToday: true)
                        } label: {
                            Label(isToday ? "加练" : "新建", systemImage: "plus")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(NornirTheme.trainAccent)
                                .padding(.horizontal, 4)
                                .frame(minHeight: 32)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(isToday ? "加练一场" : "新建一场训练")
                    }

                    Menu {
                        Button("编辑训练记录", systemImage: "pencil") {
                            reopenSessionForReview(session)
                        }
                        if !session.plannedItems.isEmpty || !sLogs.isEmpty {
                            Button("存为训练模板", systemImage: "bookmark") {
                                saveTemplateNameInput = session.title.isEmpty ? "我的训练模板" : session.title
                                saveTemplateSourceSession = session
                            }
                        }
                        Button("同步当天训练到 Apple 日历", systemImage: "calendar.badge.plus") {
                            let allDayDuration = selectedDayCompletedSessions.reduce(0) { $0 + max(0, $1.durationSeconds) }
                            syncSelectedDayToAppleCalendar(
                                sessionTitle: selectedDayCompletedSessions.count == 1 ? session.title : nil,
                                durationSeconds: allDayDuration
                            )
                        }
                        Divider()
                        Button("删除本场训练", systemImage: "trash", role: .destructive) {
                            sessionPendingDelete = session
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .frame(width: 32, height: 32)
                            .contentShape(Rectangle())
                    }
                    .tint(.secondary)
                    .accessibilityLabel("本场训练操作")
                }

                // Title row (single session shows time stamp subtitle + Little Norn badge; multi-session stays crisp & compact)
                if isMultiSession {
                    Text(sessionTitle)
                        .font(.title3.weight(.bold))
                        .foregroundStyle(.primary)
                } else {
                    HStack(alignment: .center, spacing: 10) {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(sessionTitle)
                                .font(.title2.weight(.bold))
                                .foregroundStyle(.primary)
                            if let timeHeader {
                                Text(timeHeader)
                                    .font(.caption.weight(.medium))
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                        }
                        Spacer(minLength: 4)
                        if isToday {
                            littleNornBadge(pose: totalTrainingDays >= 14 ? .crown : .fire, size: 44)
                        }
                    }
                }

                // Per-session KPIs (always includes 消耗 kcal for strength, hybrid, cardio, warmup & stretch)
                HStack(spacing: 0) {
                    receiptKPI(
                        value: DayKeyFormatter.formatDurationMMSS(durationSec),
                        label: "训练时长",
                        compact: isMultiSession || (!isPureCardio && !isOnlyWarmupOrStretch && totalCardioKcal > 0)
                    )
                    Divider().frame(height: 28).padding(.horizontal, 6)

                    if isPureCardio {
                        if totalCardioDist > 0 {
                            receiptKPI(value: WorkoutSetLog.cleanNumber(totalCardioDist), label: "距离 km", compact: isMultiSession)
                        } else {
                            receiptKPI(value: WorkoutSetLog.cleanNumber(totalTimedMins), label: "计时分钟", compact: isMultiSession)
                        }
                        if totalCardioKcal > 0 {
                            Divider().frame(height: 28).padding(.horizontal, 6)
                            receiptKPI(value: "\(Int(totalCardioKcal.rounded()))", label: "消耗 kcal", compact: isMultiSession)
                        }
                    } else if isOnlyWarmupOrStretch {
                        receiptKPI(value: "\(lines.count)", label: "完成动作", compact: isMultiSession)
                        if totalCardioKcal > 0 {
                            Divider().frame(height: 28).padding(.horizontal, 6)
                            receiptKPI(value: "\(Int(totalCardioKcal.rounded()))", label: "消耗 kcal", compact: isMultiSession)
                        }
                    } else {
                        let useCompact = isMultiSession || totalCardioKcal > 0
                        receiptKPI(value: "\(strengthLogs.count)", label: "力量组数", compact: useCompact)
                        Divider().frame(height: 28).padding(.horizontal, 6)
                        receiptKPI(
                            value: totalVolumeKg > 0 ? formattedThousands(Int(totalVolumeKg.rounded())) : "\(lines.count)",
                            label: totalVolumeKg > 0 ? "容量 kg" : "完成动作",
                            compact: useCompact
                        )
                        if totalCardioKcal > 0 {
                            Divider().frame(height: 28).padding(.horizontal, 6)
                            receiptKPI(value: "\(Int(totalCardioKcal.rounded()))", label: "消耗 kcal", compact: useCompact)
                        }
                    }
                }
                .padding(.vertical, 2)

                // Exercise list with independent smart collapse
                if !lines.isEmpty {
                    Divider()

                    VStack(spacing: 0) {
                        ForEach(Array(visibleLines.enumerated()), id: \.element.id) { idx, line in
                            if idx > 0 {
                                Divider()
                            }
                            Button {
                                historyRequest = ExerciseHistoryRequest(equipmentKey: line.equipmentKey, equipmentName: line.name)
                            } label: {
                                HStack(spacing: 8) {
                                    Text(line.name)
                                        .font(.body)
                                        .foregroundStyle(.primary)
                                        .lineLimit(1)

                                    if line.isPR {
                                        Text("PR")
                                            .font(.caption2.weight(.bold))
                                            .foregroundStyle(NornirTheme.trainAccent)
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 2)
                                            .background(NornirTheme.trainAccent.opacity(0.14), in: Capsule())
                                    }

                                    Spacer(minLength: 8)

                                    Text(line.summary)
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                        .monospacedDigit()
                                }
                                .frame(minHeight: 44)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }

                        if hiddenCount > 0 {
                            Divider()
                            Button {
                                withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                                    if isExpanded {
                                        expandedSessionIDs.remove(session.id)
                                    } else {
                                        expandedSessionIDs.insert(session.id)
                                    }
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Text(isExpanded ? "收起动作" : "展开其余 \(hiddenCount) 个动作")
                                    Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                                        .font(.caption.weight(.semibold))
                                }
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(NornirTheme.trainAccent)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    // State C1: Persisted Planned Session Card (supports 1 or multiple planned sessions on the same day)
    private func plannedSessionCard(
        _ planned: WorkoutSession,
        isMultiSession: Bool,
        isPrimaryAction: Bool
    ) -> some View {
        let template = planned.templateKey.flatMap { templateByKey[$0] }
        let displayTitle: String = {
            if !planned.title.isEmpty { return planned.title }
            return template?.name ?? "训练计划"
        }()

        let previewItems: [WorkoutSessionItem] = {
            if !planned.plannedItems.isEmpty { return planned.plannedItems }
            if let template {
                return WorkoutPlanResolver.buildSessionItems(
                    from: template,
                    allLogs: allLogs,
                    equipmentsByKey: equipmentByKey
                )
            }
            return []
        }()

        let totalSets = previewItems.filter { !$0.isTimed }.reduce(0) { $0 + $1.targetSetsCount }
        let totalMins = previewItems.filter(\.isTimed).reduce(0) { $0 + $1.targetMinutes }
        let subtitleText: String = {
            var parts: [String] = []
            if !previewItems.isEmpty { parts.append("\(previewItems.count) 个动作") }
            if totalSets > 0 { parts.append("\(totalSets) 组") }
            if totalMins > 0 { parts.append("\(WorkoutSetLog.cleanNumber(totalMins)) 分钟") }
            return parts.isEmpty ? "点击调整添加动作" : parts.joined(separator: " · ")
        }()

        let defaultLimit = isMultiSession ? 2 : 5
        let isExpanded = expandedSessionIDs.contains(planned.id)
        let visibleItems = isExpanded ? previewItems : Array(previewItems.prefix(defaultLimit))
        let hiddenCount = max(0, previewItems.count - defaultLimit)

        return NornirCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    if isMultiSession {
                        Text(calendar.isDateInToday(selectedDate) ? "今日计划" : "当日计划")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                        Spacer()
                        Label("待开始", systemImage: "circle")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                    } else {
                        HStack(spacing: 6) {
                            Circle()
                                .fill(NornirTheme.trainAccent)
                                .frame(width: 7, height: 7)
                            Text(dateKickerText)
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                    }

                    Button {
                        hapticTick += 1
                        taskBuilderRequest = TaskBuilderRequest(
                            targetDate: selectedDate,
                            existingSession: planned,
                            prefillTitle: displayTitle,
                            prefillTemplateKey: planned.templateKey,
                            prefillItems: previewItems,
                            isAdditionalSessionToday: isMultiSession
                        )
                    } label: {
                        HStack(spacing: 2) {
                            Text("调整")
                            Image(systemName: "chevron.right")
                                .font(.caption2.weight(.semibold))
                        }
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)

                    Menu {
                        Button("调整本场计划", systemImage: "pencil") {
                            hapticTick += 1
                            taskBuilderRequest = TaskBuilderRequest(
                                targetDate: selectedDate,
                                existingSession: planned,
                                prefillTitle: displayTitle,
                                prefillTemplateKey: planned.templateKey,
                                prefillItems: previewItems,
                                isAdditionalSessionToday: isMultiSession
                            )
                        }
                        if !isMultiSession {
                            Button("加练一场", systemImage: "plus") {
                                openNewTaskBuilder(isAdditionalSessionToday: true)
                            }
                        }
                        Divider()
                        Button("删除本场计划", systemImage: "trash", role: .destructive) {
                            sessionPendingDelete = planned
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .frame(width: 30, height: 30)
                            .contentShape(Rectangle())
                    }
                    .tint(.secondary)
                    .accessibilityLabel("计划操作")
                }

                VStack(alignment: .leading, spacing: 4) {
                    Text(displayTitle)
                        .font(isMultiSession ? .title3.weight(.bold) : .title2.weight(.bold))
                    Text(subtitleText)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }

                if !previewItems.isEmpty {
                    Divider()

                    VStack(spacing: 0) {
                        ForEach(Array(visibleItems.enumerated()), id: \.element.id) { idx, item in
                            if idx > 0 {
                                Divider()
                            }
                            HStack(spacing: 10) {
                                Text(item.equipmentName)
                                    .font(.body)
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)

                                Spacer(minLength: 8)

                                Text(item.compactTargetLabel)
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                            .frame(minHeight: 44)
                        }

                        if hiddenCount > 0 {
                            Divider()
                            Button {
                                withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                                    if isExpanded {
                                        expandedSessionIDs.remove(planned.id)
                                    } else {
                                        expandedSessionIDs.insert(planned.id)
                                    }
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Text(isExpanded ? "收起动作" : "展开其余 \(hiddenCount) 个动作")
                                    Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                                        .font(.caption.weight(.semibold))
                                }
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(NornirTheme.trainAccent)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                if hasGlobalActiveWorkout {
                    Text("当前已有训练正在进行，结束后可立即开始本场")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else if isPrimaryAction {
                    Button {
                        startPlannedWorkoutImmediately(
                            existingPlanned: planned,
                            title: displayTitle,
                            templateKey: planned.templateKey,
                            items: previewItems
                        )
                    } label: {
                        Label(
                            calendar.isDateInToday(selectedDate) && !isMultiSession ? "开始今日训练" : "开始这场训练",
                            systemImage: "play.fill"
                        )
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 24)
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .buttonBorderShape(.capsule)
                    .tint(NornirTheme.trainFilledAccent)
                } else {
                    Button {
                        startPlannedWorkoutImmediately(
                            existingPlanned: planned,
                            title: displayTitle,
                            templateKey: planned.templateKey,
                            items: previewItems
                        )
                    } label: {
                        Label("开始这场训练", systemImage: "play.fill")
                            .font(.subheadline.weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 24)
                    }
                    .buttonStyle(.bordered)
                    .controlSize(.large)
                    .buttonBorderShape(.capsule)
                    .tint(NornirTheme.trainAccent)
                }
            }
        }
    }

    // State C2: Virtual Weekly-Plan Projection Card (when day has no persisted sessions yet)
    private func virtualWeeklyPlannedCard(_ weekly: WeeklyPlanEntry) -> some View {
        let template = weekly.templateKey.flatMap { templateByKey[$0] }
        let displayTitle = !weekly.title.isEmpty ? weekly.title : (template?.name ?? "训练计划")
        let previewItems: [WorkoutSessionItem] = {
            if let template {
                return WorkoutPlanResolver.buildSessionItems(
                    from: template,
                    allLogs: allLogs,
                    equipmentsByKey: equipmentByKey
                )
            }
            return []
        }()

        let totalSets = previewItems.filter { !$0.isTimed }.reduce(0) { $0 + $1.targetSetsCount }
        let totalMins = previewItems.filter(\.isTimed).reduce(0) { $0 + $1.targetMinutes }
        let subtitleText: String = {
            var parts: [String] = []
            if !previewItems.isEmpty { parts.append("\(previewItems.count) 个动作") }
            if totalSets > 0 { parts.append("\(totalSets) 组") }
            if totalMins > 0 { parts.append("\(WorkoutSetLog.cleanNumber(totalMins)) 分钟") }
            return parts.isEmpty ? "点击调整添加动作" : parts.joined(separator: " · ")
        }()

        let visibleItems = isVirtualPlanExpanded ? previewItems : Array(previewItems.prefix(5))
        let hiddenCount = max(0, previewItems.count - 5)

        return NornirCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    HStack(spacing: 6) {
                        Circle()
                            .fill(NornirTheme.trainAccent)
                            .frame(width: 7, height: 7)
                        Text(dateKickerText)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                    }

                    Spacer()

                    Button {
                        hapticTick += 1
                        taskBuilderRequest = TaskBuilderRequest(
                            targetDate: selectedDate,
                            existingSession: nil,
                            prefillTitle: displayTitle,
                            prefillTemplateKey: weekly.templateKey,
                            prefillItems: previewItems,
                            isAdditionalSessionToday: false
                        )
                    } label: {
                        HStack(spacing: 2) {
                            Text("调整")
                            Image(systemName: "chevron.right")
                                .font(.caption2.weight(.semibold))
                        }
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)

                    Menu {
                        Button("额外加练一场", systemImage: "plus") {
                            materializeWeeklyPlanAndOpenAdditionalBuilder(
                                title: displayTitle,
                                templateKey: weekly.templateKey,
                                items: previewItems
                            )
                        }
                        Divider()
                        Button("取消当天周安排", systemImage: "trash", role: .destructive) {
                            showDeletePlannedConfirm = true
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .frame(width: 28, height: 28)
                            .contentShape(Rectangle())
                    }
                    .tint(.secondary)
                    .accessibilityLabel("计划操作")
                }

                VStack(alignment: .leading, spacing: 4) {
                    Text(displayTitle)
                        .font(.title2.weight(.bold))
                    Text(subtitleText)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }

                if !previewItems.isEmpty {
                    Divider()

                    VStack(spacing: 0) {
                        ForEach(Array(visibleItems.enumerated()), id: \.element.id) { idx, item in
                            if idx > 0 {
                                Divider()
                            }
                            HStack(spacing: 10) {
                                Text(item.equipmentName)
                                    .font(.body)
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)

                                Spacer(minLength: 8)

                                Text(item.compactTargetLabel)
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                            .frame(minHeight: 44)
                        }

                        if hiddenCount > 0 {
                            Divider()
                            Button {
                                withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                                    isVirtualPlanExpanded.toggle()
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Text(isVirtualPlanExpanded ? "收起动作" : "展开其余 \(hiddenCount) 个动作")
                                    Image(systemName: isVirtualPlanExpanded ? "chevron.up" : "chevron.down")
                                        .font(.caption.weight(.semibold))
                                }
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(NornirTheme.trainAccent)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                if hasGlobalActiveWorkout {
                    Text("当前已有训练正在进行，结束后可开始本场")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    Button {
                        startPlannedWorkoutImmediately(
                            existingPlanned: nil,
                            title: displayTitle,
                            templateKey: weekly.templateKey,
                            items: previewItems
                        )
                    } label: {
                        Label(
                            calendar.isDateInToday(selectedDate) ? "开始今日训练" : "开始这场训练",
                            systemImage: "play.fill"
                        )
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 24)
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .buttonBorderShape(.capsule)
                    .tint(NornirTheme.trainFilledAccent)
                }
            }
        }
    }

    // State D: Rest Day
    private var restDayCard: some View {
        let nextPlanText = nextScheduledWorkoutHint(after: selectedDate)
        let isToday = calendar.isDateInToday(selectedDate)
        return NornirCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .center, spacing: 12) {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(spacing: 6) {
                            Image(systemName: "moon.zzz.fill")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            Text(dateKickerText)
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.secondary)
                        }

                        VStack(alignment: .leading, spacing: 4) {
                            Text(isToday ? "今天休息" : "休息日")
                                .font(.title2.weight(.bold))
                            Text(nextPlanText ?? "给肌肉充分恢复的时间，随时也可以临时加练。")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                    }

                    Spacer(minLength: 4)

                    if isToday {
                        littleNornBadge(pose: .rest, size: 52)
                    }
                }

                Button {
                    openNewTaskBuilder(isAdditionalSessionToday: false)
                } label: {
                    Label("临时加练", systemImage: "plus")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity, minHeight: 28)
                }
                .buttonStyle(.bordered)
                .controlSize(.large)
                .buttonBorderShape(.capsule)
                .tint(NornirTheme.trainAccent)
            }
        }
    }

    // State E: Unplanned Day (Pure Apple Card — Calm, Airy, Zero Heavy Color Blocks)
    private var unplannedCard: some View {
        let isToday = calendar.isDateInToday(selectedDate)
        let tier = NonoMilestoneTier.forTrainingDays(totalTrainingDays)
        return NornirCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .center, spacing: 12) {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(spacing: 6) {
                            Text(dateKickerText)
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                            if isToday && totalTrainingDays > 0 {
                                Text("· 累计 \(totalTrainingDays) 天")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(NornirTheme.trainAccent)
                                    .monospacedDigit()
                            }
                        }

                        VStack(alignment: .leading, spacing: 4) {
                            Text(isToday ? "今天还没安排" : "这一天还没安排")
                                .font(.title2.weight(.bold))
                            Text("从模板导入，或自由选择今天要练的动作。")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                    }

                    Spacer(minLength: 4)

                    if isToday {
                        littleNornBadge(pose: tier.pose, size: 52)
                    }
                }

                Button {
                    openNewTaskBuilder(isAdditionalSessionToday: false)
                } label: {
                    Label("新建训练", systemImage: "plus")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 24)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .buttonBorderShape(.capsule)
                .tint(NornirTheme.trainFilledAccent)
            }
        }
    }

    // State F: Legacy Pre-Redesign Recorded Logs (No Fake Duration)
    private func legacyRecordedCard(logs: [WorkoutSetLog], isMultiSession: Bool) -> some View {
        let strengthLogs = logs.filter { $0.phase == .strength }
        let totalVol = strengthLogs.reduce(0.0) { $0 + $1.volumeInKg }
        let lines = buildCompletedExerciseLines(from: logs)
        let defaultLimit = isMultiSession ? 2 : 5
        let visibleLines = isLegacyCardExpanded ? lines : Array(lines.prefix(defaultLimit))
        let hiddenCount = max(0, lines.count - defaultLimit)
        let isToday = calendar.isDateInToday(selectedDate)

        return NornirCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    if isMultiSession {
                        Text("自由训练记录")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                        Spacer()
                        Label("已记录", systemImage: "checkmark.circle.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                    } else {
                        Label("自由训练 · 已完成", systemImage: "checkmark.circle.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)

                        Text("计划外")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(Color(.tertiarySystemGroupedBackground), in: Capsule())

                        Spacer()

                        Button {
                            openNewTaskBuilder(isAdditionalSessionToday: true)
                        } label: {
                            Label(isToday ? "加练" : "新建", systemImage: "plus")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(NornirTheme.trainAccent)
                                .padding(.horizontal, 4)
                                .frame(minHeight: 32)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }

                    Menu {
                        Button("追加一场新训练", systemImage: "plus") {
                            openNewTaskBuilder(isAdditionalSessionToday: true)
                        }
                        Button("同步到 Apple 日历", systemImage: "calendar.badge.plus") {
                            syncSelectedDayToAppleCalendar(sessionTitle: nil, durationSeconds: 0)
                        }
                        Divider()
                        Button("删除自由记录", systemImage: "trash", role: .destructive) {
                            showDeleteLegacyConfirm = true
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .foregroundStyle(.secondary)
                            .frame(width: 32, height: 32)
                    }
                    .tint(.secondary)
                }

                if isMultiSession {
                    Text("自由训练记录")
                        .font(.title3.weight(.bold))
                } else if isToday {
                    HStack {
                        Text("自由训练")
                            .font(.title2.weight(.bold))
                        Spacer()
                        littleNornBadge(pose: totalTrainingDays >= 14 ? .crown : .fire, size: 44)
                    }
                }

                HStack(spacing: 0) {
                    receiptKPI(value: "\(lines.count)", label: "记录动作", compact: isMultiSession)
                    Divider().frame(height: 30).padding(.horizontal, 10)
                    receiptKPI(value: "\(strengthLogs.count)", label: "力量组数", compact: isMultiSession)
                    if totalVol > 0 {
                        Divider().frame(height: 30).padding(.horizontal, 10)
                        receiptKPI(value: formattedThousands(Int(totalVol.rounded())), label: "容量 kg", compact: isMultiSession)
                    }
                }

                if !lines.isEmpty {
                    Divider()

                    VStack(spacing: 0) {
                        ForEach(Array(visibleLines.enumerated()), id: \.element.id) { idx, line in
                            if idx > 0 {
                                Divider()
                            }
                            Button {
                                historyRequest = ExerciseHistoryRequest(equipmentKey: line.equipmentKey, equipmentName: line.name)
                            } label: {
                                HStack {
                                    Text(line.name)
                                        .font(.body)
                                        .foregroundStyle(.primary)
                                    Spacer()
                                    Text(line.summary)
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                        .monospacedDigit()
                                }
                                .frame(minHeight: 44)
                            }
                            .buttonStyle(.plain)
                        }

                        if hiddenCount > 0 {
                            Divider()
                            Button {
                                withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                                    isLegacyCardExpanded.toggle()
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Text(isLegacyCardExpanded ? "收起动作" : "展开其余 \(hiddenCount) 个动作")
                                    Image(systemName: isLegacyCardExpanded ? "chevron.up" : "chevron.down")
                                        .font(.caption.weight(.semibold))
                                }
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(NornirTheme.trainAccent)
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
        }
    }

    private func liveOtherDayBanner(_ live: WorkoutSession) -> some View {
        Button {
            hapticTick += 1
            activeSessionTarget = ActiveSessionTarget(id: live.id, session: live, openPickerOnAppear: false)
        } label: {
            NornirCard(padding: 14) {
                HStack(spacing: 10) {
                    Image(systemName: "record.circle.fill")
                        .font(.subheadline)
                        .foregroundStyle(NornirTheme.trainAccent)
                    Text("进行中：\(live.title.isEmpty ? "训练任务" : live.title)")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.primary)
                    Spacer()
                    Text("返回继续")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(NornirTheme.trainAccent)
                    Image(systemName: "chevron.right")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.tertiary)
                }
            }
        }
        .buttonStyle(.plain)
    }

    // MARK: - Section 2.5: Quick Access Tiles (Templates & Equipment Catalog)

    private var workoutToolsRow: some View {
        HStack(spacing: 12) {
            Button {
                hapticTick += 1
                showTemplateManager = true
            } label: {
                NornirCard(padding: 14) {
                    HStack(spacing: 10) {
                        Image(systemName: "list.bullet.rectangle")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                            .frame(width: 32, height: 32)
                            .background(NornirTheme.trainAccent.opacity(0.12), in: RoundedRectangle(cornerRadius: 9, style: .continuous))

                        VStack(alignment: .leading, spacing: 2) {
                            Text("训练模板")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            Text("\(templates.count) 个模板")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                        }

                        Spacer(minLength: 2)

                        Image(systemName: "chevron.right")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.tertiary)
                    }
                }
            }
            .buttonStyle(.plain)

            Button {
                hapticTick += 1
                showCatalogManager = true
            } label: {
                NornirCard(padding: 14) {
                    HStack(spacing: 10) {
                        Image(systemName: "dumbbell.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                            .frame(width: 32, height: 32)
                            .background(NornirTheme.trainAccent.opacity(0.12), in: RoundedRectangle(cornerRadius: 9, style: .continuous))

                        VStack(alignment: .leading, spacing: 2) {
                            Text("器械库")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            Text("\(activeEquipmentCount) 项器械")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                        }

                        Spacer(minLength: 2)

                        Image(systemName: "chevron.right")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.tertiary)
                    }
                }
            }
            .buttonStyle(.plain)
        }
    }

    // MARK: - Section 3: Native Apple Health Style Weekly Heatmap Entry Card

    private var weeklyHeatmapCard: some View {
        let loads = calendarWeekLoads
        let covered = loads.filter { $0.setsCount > 0 }.count
        let totalSets = loads.reduce(0) { $0 + $1.setsCount }

        return Button {
            hapticTick += 1
            showInsightsSheet = true
        } label: {
            NornirCard(padding: 16) {
                HStack(spacing: 12) {
                    Image(systemName: "chart.bar.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(NornirTheme.trainAccent)

                    Text("本周肌群热力图")
                        .font(.body.weight(.medium))
                        .foregroundStyle(.primary)

                    Spacer(minLength: 8)

                    if totalSets > 0 {
                        Text("\(covered)/6 肌群 · \(totalSets) 组")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                    }

                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.tertiary)
                }
            }
        }
        .buttonStyle(.plain)
    }

    // MARK: - Helpers & Actions

    private var dateKickerText: String {
        let md = DayKeyFormatter.monthDayLabel(for: selectedDate)
        if calendar.isDateInToday(selectedDate) { return "今天 · \(md)" }
        if calendar.isDateInYesterday(selectedDate) { return "昨天 · \(md)" }
        let wd = DayKeyFormatter.weekdayFullLabel(for: DayKeyFormatter.isoWeekday(for: selectedDate))
        return "\(wd) · \(md)"
    }

    private func receiptKPI(value: String, label: String, compact: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(value)
                .font(compact ? .title3.weight(.bold) : .title2.weight(.bold))
                .fontDesign(.rounded)
                .monospacedDigit()
                .minimumScaleFactor(0.75)
                .lineLimit(1)
            Text(label)
                .font(.caption)
                .foregroundStyle(NornirTheme.secondaryLabel)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func materializeWeeklyPlanAndOpenAdditionalBuilder(
        title: String,
        templateKey: String?,
        items: [WorkoutSessionItem]
    ) {
        let materialized = WorkoutSession(
            dayKey: selectedDayKey,
            title: title,
            templateKey: templateKey,
            status: .planned,
            plannedItems: items,
            updatedAt: Date()
        )
        modelContext.insert(materialized)
        try? modelContext.save()
        openNewTaskBuilder(isAdditionalSessionToday: true)
    }

    private func startPlannedWorkoutImmediately(
        existingPlanned: WorkoutSession?,
        title: String,
        templateKey: String?,
        items: [WorkoutSessionItem]
    ) {
        hapticTick += 1
        let now = Date()
        let session: WorkoutSession
        if let existingPlanned {
            existingPlanned.status = .inProgress
            existingPlanned.startedAt = existingPlanned.startedAt ?? now
            if existingPlanned.plannedItems.isEmpty && !items.isEmpty {
                existingPlanned.plannedItems = items
            }
            existingPlanned.updatedAt = now
            session = existingPlanned
        } else {
            session = WorkoutSession(
                dayKey: selectedDayKey,
                title: title,
                templateKey: templateKey,
                status: .inProgress,
                plannedItems: items,
                startedAt: now,
                updatedAt: now
            )
            modelContext.insert(session)
        }
        try? modelContext.save()
        activeSessionTarget = ActiveSessionTarget(
            id: session.id,
            session: session,
            openPickerOnAppear: items.isEmpty
        )
    }

    private func openNewTaskBuilder(isAdditionalSessionToday: Bool) {
        hapticTick += 1
        taskBuilderRequest = TaskBuilderRequest(
            targetDate: selectedDate,
            existingSession: nil,
            prefillTitle: "",
            prefillTemplateKey: nil,
            prefillItems: [],
            isAdditionalSessionToday: isAdditionalSessionToday
        )
    }

    private func reopenSessionForReview(_ session: WorkoutSession) {
        hapticTick += 1
        editingCompletedSession = session
    }

    private func deleteWorkoutSession(_ session: WorkoutSession) {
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
        try? modelContext.save()

        let remaining = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? []
        for pair in affectedPairs {
            let parts = pair.split(separator: "|", maxSplits: 1).map(String.init)
            if parts.count == 2 {
                WorkoutPlanResolver.recomputePRFlags(for: parts[0], unit: parts[1], in: remaining)
            }
        }
        try? modelContext.save()
        hapticTick += 1

        if let dayDate = DayKeyFormatter.date(from: dayKey) {
            let dayLogs = remaining.filter { $0.dayKey == dayKey }
            Task {
                await CalendarSyncService.shared.syncWorkoutDay(day: dayDate, logs: dayLogs)
            }
        }
    }

    private var totalTrainingDays: Int {
        Set(allLogs.map(\.dayKey)).count
    }

    private func littleNornBadge(pose: NonoMascotPose, size: CGFloat) -> some View {
        Button {
            hapticTick += 1
            showMascotGallery = true
        } label: {
            Image(pose.assetName)
                .resizable()
                .interpolation(.high)
                .scaledToFit()
                .frame(width: size, height: size)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("查看小诺伦成长档案与智能饭点习惯")
    }

    private func deleteSelectedDayPlan() {
        if let planned = selectedDayPlannedSession {
            modelContext.delete(planned)
        }
        // If a weekly plan entry still projects onto this day, write an explicit single-week clear override
        let weekKey = DayKeyFormatter.weekStartKey(for: selectedDate)
        let weekday = DayKeyFormatter.isoWeekday(for: selectedDate)
        if let existingSingle = weeklyPlanEntries.first(where: { $0.weekStartKey == weekKey && $0.weekday == weekday }) {
            existingSingle.title = ""
            existingSingle.templateKey = nil
            existingSingle.isRestDay = false
            existingSingle.updatedAt = Date()
        } else if WorkoutPlanResolver.resolveWeeklyEntry(for: selectedDate, entries: weeklyPlanEntries) != nil {
            let cleared = WeeklyPlanEntry(
                weekStartKey: weekKey,
                weekday: weekday,
                title: "",
                templateKey: nil,
                isRestDay: false
            )
            modelContext.insert(cleared)
        }
        try? modelContext.save()
        hapticTick += 1
    }

    private func syncSelectedDayToAppleCalendar(sessionTitle: String?, durationSeconds: Int) {
        let dayKey = selectedDayKey
        let dayDate = selectedDate
        let freshLogs = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? allLogs
        let dayLogs = freshLogs.filter { $0.dayKey == dayKey }
        guard !dayLogs.isEmpty else {
            calendarSyncAlertMessage = "当天暂无可同步的训练记录。"
            return
        }

        Task {
            let outcome = await CalendarSyncService.shared.syncWorkoutDayDetailed(
                day: dayDate,
                logs: dayLogs,
                sessionTitle: sessionTitle,
                durationSeconds: durationSeconds,
                ignorePreferenceFlag: true
            )
            if outcome.synced {
                AIConfigStore.shared.syncAppleCalendar = true
                finishedFeedbackTick += 1
                let calName = outcome.calendarName ?? "Apple 日历"
                calendarSyncAlertMessage = "已将 \(DayKeyFormatter.monthDayLabel(for: dayDate)) 的训练汇总同步到「\(calName)」日历。"
            } else {
                calendarSyncAlertMessage = outcome.errorMessage ?? "同步到 Apple 日历失败，请在诊断日志中查看详情。"
            }
        }
    }

    private func deleteSelectedDayLegacyLogs() {
        let dayKey = selectedDayKey
        let targets = selectedDayLegacyLogs
        var affectedPairs: Set<String> = []
        for log in targets {
            if log.phase == .strength {
                affectedPairs.insert("\(log.equipmentKey)|\(log.unit)")
            }
            modelContext.delete(log)
        }
        try? modelContext.save()

        let remaining = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? []
        for pair in affectedPairs {
            let parts = pair.split(separator: "|", maxSplits: 1).map(String.init)
            if parts.count == 2 {
                WorkoutPlanResolver.recomputePRFlags(for: parts[0], unit: parts[1], in: remaining)
            }
        }
        try? modelContext.save()
        hapticTick += 1

        let dayDate = selectedDate
        let dayLogs = remaining.filter { $0.dayKey == dayKey }
        Task {
            await CalendarSyncService.shared.syncWorkoutDay(day: dayDate, logs: dayLogs)
        }
    }

    private func launchPendingSessionIfNeeded() {
        guard let session = pendingSessionToLaunch else { return }
        pendingSessionToLaunch = nil
        activeSessionTarget = ActiveSessionTarget(id: session.id, session: session, openPickerOnAppear: false)
    }

    private func saveCompletedSessionAsTemplate(_ session: WorkoutSession, name: String) {
        let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty else { return }
        let items = session.plannedItems.map { item in
            WorkoutTemplateItem(
                equipmentKey: item.equipmentKey,
                equipmentName: item.equipmentName,
                categoryKey: item.categoryKey,
                phaseRaw: item.phaseRaw,
                targetSets: item.targetSetsCount,
                defaultReps: item.rows.first?.reps ?? 10,
                defaultWeight: item.rows.first?.weight ?? 0,
                defaultUnit: item.unit
            )
        }
        guard !items.isEmpty else { return }
        let subtitle = items.prefix(4).map(\.equipmentName).joined(separator: " · ")
        let tpl = WorkoutTemplate(
            name: clean,
            subtitle: subtitle,
            symbolName: "dumbbell.fill",
            colorToken: "mint",
            items: items,
            sortOrder: 60,
            isPreset: false
        )
        modelContext.insert(tpl)
        try? modelContext.save()
        finishedFeedbackTick += 1
    }

    private func shiftWeek(by deltaWeeks: Int) {
        withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
            if let shifted = calendar.date(byAdding: .day, value: deltaWeeks * 7, to: selectedDate) {
                selectedDate = shifted
            }
        }
        hapticTick += 1
    }

    private func nextScheduledWorkoutHint(after date: Date) -> String? {
        for offset in 1...7 {
            guard let nextDate = calendar.date(byAdding: .day, value: offset, to: date) else { continue }
            if let entry = WorkoutPlanResolver.resolveWeeklyEntry(for: nextDate, entries: weeklyPlanEntries),
               !entry.isRestDay,
               (!entry.title.isEmpty || entry.templateKey != nil) {
                let wd = DayKeyFormatter.weekdayFullLabel(for: DayKeyFormatter.isoWeekday(for: nextDate))
                let name = !entry.title.isEmpty ? entry.title : (entry.templateKey.flatMap { templateByKey[$0]?.name } ?? "训练")
                return "下一次训练 · \(wd)，\(name)"
            }
        }
        return nil
    }

    private func completedItemSet(for items: [WorkoutSessionItem], sessionLogs: [WorkoutSetLog]) -> Set<UUID> {
        var result: Set<UUID> = []
        for item in items {
            let count = sessionLogs.filter { $0.sessionItemId == item.id }.count
            if count >= item.targetSetsCount {
                result.insert(item.id)
            }
        }
        return result
    }

    private func buildCompletedExerciseLines(from logs: [WorkoutSetLog]) -> [CompletedExerciseLine] {
        var order: [String] = []
        var grouped: [String: [WorkoutSetLog]] = [:]
        for log in logs {
            let groupKey = log.sessionItemId?.uuidString ?? "\(log.phaseRaw)-\(log.equipmentKey)"
            if grouped[groupKey] == nil {
                order.append(groupKey)
            }
            grouped[groupKey, default: []].append(log)
        }
        return order.compactMap { key in
            guard let items = grouped[key], let first = items.first else { return nil }
            let isStrength = first.phase == .strength && first.unit != "min"
            let hasPR = items.contains(where: \.isPR)
            let summary: String
            if isStrength {
                let maxW = items.map(\.weight).max() ?? 0
                let weightText = maxW > 0 ? "\(WorkoutSetLog.cleanNumber(maxW)) \(first.unit)" : L10n.t("自重")
                summary = "\(items.count) \(L10n.t("组")) · \(weightText)"
            } else {
                let totalMins = items.reduce(0.0) { $0 + $1.durationMinutes }
                summary = totalMins > 0 ? "\(WorkoutSetLog.cleanNumber(totalMins)) \(L10n.t("分钟"))" : L10n.t("已打卡")
            }
            return CompletedExerciseLine(
                id: key,
                equipmentKey: first.equipmentKey,
                name: first.localizedEquipmentName,
                isPR: hasPR,
                summary: summary,
                isStrength: isStrength
            )
        }
    }

    private func sessionTimestampHeader(_ session: WorkoutSession) -> String? {
        guard let startedAt = session.startedAt else { return nil }
        let hour = calendar.component(.hour, from: startedAt)
        let period: String = {
            if hour < 12 { return L10n.pick(zhHans: "早间", zhHant: "早間", en: "Morning", ja: "朝") }
            if hour < 18 { return L10n.pick(zhHans: "午后", zhHant: "午後", en: "Afternoon", ja: "午後") }
            return L10n.pick(zhHans: "晚间", zhHant: "晚間", en: "Evening", ja: "夜")
        }()
        return "\(period) · \(DayKeyFormatter.timeString(for: startedAt))"
    }

    private func formatCompactChineseDuration(_ seconds: Int) -> String {
        let totalMins = max(1, Int((Double(seconds) / 60.0).rounded()))
        let hrs = totalMins / 60
        let mins = totalMins % 60
        if hrs > 0 && mins > 0 {
            return L10n.pick(
                zhHans: "\(hrs) 小时 \(mins) 分钟",
                zhHant: "\(hrs) 小時 \(mins) 分鐘",
                en: "\(hrs)h \(mins)m",
                ja: "\(hrs)時間\(mins)分"
            )
        } else if hrs > 0 {
            return L10n.pick(
                zhHans: "\(hrs) 小时",
                zhHant: "\(hrs) 小時",
                en: "\(hrs)h",
                ja: "\(hrs)時間"
            )
        }
        return L10n.pick(
            zhHans: "\(mins) 分钟",
            zhHant: "\(mins) 分鐘",
            en: "\(mins) min",
            ja: "\(mins)分"
        )
    }

    private func formattedThousands(_ number: Int) -> String {
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        return formatter.string(from: NSNumber(value: number)) ?? "\(number)"
    }
}
