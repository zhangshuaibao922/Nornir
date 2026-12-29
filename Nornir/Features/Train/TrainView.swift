import SwiftData
import SwiftUI

private enum TrainSubTab: String, CaseIterable, Identifiable {
    case workout = "训练"
    case body = "身体"

    var id: String { rawValue }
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

    private var selectedDayInProgressSession: WorkoutSession? {
        selectedDaySessions.first { $0.status == .inProgress }
    }

    private var selectedDayCompletedSessions: [WorkoutSession] {
        selectedDaySessions.filter { $0.status == .completed }
    }

    private var selectedDayPlannedSession: WorkoutSession? {
        selectedDaySessions.first { $0.status == .planned }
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

    private var selectedDayState: TrainingDayState {
        if selectedDayInProgressSession != nil { return .inProgress }
        if !selectedDayCompletedSessions.isEmpty { return .completed }
        if !selectedDayLegacyLogs.isEmpty { return .legacyRecorded }
        if selectedDayPlannedSession != nil { return .planned }
        if let plan = resolvedPlanForSelectedDate {
            if plan.isRestDay { return .rest }
            if !plan.title.isEmpty || plan.templateKey != nil { return .planned }
        }
        return .unplanned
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
                            Text(tab.rawValue).tag(tab)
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
                    Text("将删除「\(target.title.isEmpty ? "训练记录" : target.title)」及关联的 \(count) 条训练记录，并自动重新计算个人纪录与同步日历。")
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
        let hasLegacy = !isCompleted && legacyRecordedDayKeys.contains(dk)
        let plannedSession = daySessions.first { $0.status == .planned }
        let weeklyPlan = WorkoutPlanResolver.resolveWeeklyEntry(for: date, entries: weeklyPlanEntries)

        let badgeText: String = {
            if let active = daySessions.first(where: { $0.status == .inProgress || $0.status == .completed }) {
                return WorkoutPlanResolver.shortBadge(title: active.title, templateKey: active.templateKey, isRestDay: false)
            }
            if hasLegacy { return "自由练" }
            if let plannedSession {
                return WorkoutPlanResolver.shortBadge(title: plannedSession.title, templateKey: plannedSession.templateKey, isRestDay: false)
            }
            if let weeklyPlan {
                return WorkoutPlanResolver.shortBadge(title: weeklyPlan.title, templateKey: weeklyPlan.templateKey, isRestDay: weeklyPlan.isRestDay)
            }
            return "—"
        }()

        let hasPlannedWorkout = plannedSession != nil || (weeklyPlan != nil && weeklyPlan?.isRestDay == false)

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
                        hasPlannedWorkout: hasPlannedWorkout,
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
        if isCompleted {
            Image(systemName: "checkmark")
                .font(.system(size: 9, weight: .bold))
                .foregroundStyle(NornirTheme.trainAccent)
        } else if isInProgress {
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
        } else {
            Color.clear
        }
    }

    // MARK: - Section 2: Unified Apple NornirCard for All 6 Workout Lifecycle States

    @ViewBuilder
    private var todayWorkoutTaskCard: some View {
        Group {
            switch selectedDayState {
            case .inProgress:
                if let active = selectedDayInProgressSession {
                    inProgressCard(active)
                }
            case .completed:
                completedCard(sessions: selectedDayCompletedSessions)
            case .legacyRecorded:
                legacyRecordedCard(logs: selectedDayLegacyLogs)
            case .planned:
                plannedCard
            case .rest:
                restDayCard
            case .unplanned:
                unplannedCard
            }
        }
        .animation(NornirMotion.standard(reduceMotion: reduceMotion), value: selectedDayState)
    }

    // State A: Live Active Workout Task
    private func inProgressCard(_ session: WorkoutSession) -> some View {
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

        return NornirCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Label("训练进行中", systemImage: "record.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(NornirTheme.trainAccent)

                    Spacer()

                    Text(session.title.isEmpty ? "自由训练" : session.title)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.secondary)
                        .lineLimit(1)

                    Menu {
                        Button("删除本次训练", systemImage: "trash", role: .destructive) {
                            sessionPendingDelete = session
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .frame(width: 30, height: 30)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel("进行中训练操作")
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

    // State B: Completed Today's Workout — Quiet, Rewarding Apple Health Receipt (Zero Nagging CTAs!)
    private func completedCard(sessions: [WorkoutSession]) -> some View {
        let primarySession = sessions.last
        let sessionIds = Set(sessions.map(\.id))
        let daySessionLogs = selectedDayLogs.filter { log in
            if let sid = log.sessionId { return sessionIds.contains(sid) }
            return false
        }

        let totalDurationSec = sessions.reduce(0) { $0 + max(0, $1.durationSeconds) }
        let strengthLogs = daySessionLogs.filter { $0.phase == .strength }
        let totalVolumeKg = strengthLogs.reduce(0.0) { $0 + $1.volumeInKg }
        let totalCardioDist = daySessionLogs.reduce(0.0) { $0 + max(0, $1.distanceKm) }
        let totalCardioKcal = daySessionLogs.reduce(0.0) { $0 + max(0, $1.caloriesBurned) }
        let totalTimedMins = daySessionLogs.filter { $0.unit == "min" }.reduce(0.0) { $0 + $1.durationMinutes }
        let isPureCardio = strengthLogs.isEmpty

        let lines = buildCompletedExerciseLines(from: daySessionLogs)
        let isToday = calendar.isDateInToday(selectedDate)

        return NornirCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Label(
                        isToday ? "今日训练已完成" : "\(DayKeyFormatter.monthDayLabel(for: selectedDate)) · 已完成",
                        systemImage: "checkmark.circle.fill"
                    )
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(NornirTheme.trainAccent)

                    Spacer()

                    Menu {
                        if sessions.count > 1 {
                            ForEach(sessions) { sess in
                                Button("修正：\(sessionTimeSlotLabel(sess))", systemImage: "pencil") {
                                    reopenSessionForReview(sess)
                                }
                            }
                        } else if let primarySession {
                            Button("修正重量 / 次数", systemImage: "pencil") {
                                reopenSessionForReview(primarySession)
                            }
                        }
                        if let primarySession, !primarySession.plannedItems.isEmpty {
                            Button("存为训练模板", systemImage: "bookmark") {
                                saveTemplateNameInput = primarySession.title.isEmpty ? "我的训练模板" : primarySession.title
                                saveTemplateSourceSession = primarySession
                            }
                        }
                        Divider()
                        Button("新建一场训练", systemImage: "plus") {
                            openNewTaskBuilder(isAdditionalSessionToday: true)
                        }
                        Button("同步到 Apple 日历", systemImage: "calendar.badge.plus") {
                            syncSelectedDayToAppleCalendar(
                                sessionTitle: sessions.count == 1 ? primarySession?.title : nil,
                                durationSeconds: totalDurationSec
                            )
                        }
                        Divider()
                        if sessions.count > 1 {
                            ForEach(sessions) { sess in
                                Button("删除：\(sessionTimeSlotLabel(sess))", systemImage: "trash", role: .destructive) {
                                    sessionPendingDelete = sess
                                }
                            }
                        } else if let primarySession {
                            Button("删除本次训练", systemImage: "trash", role: .destructive) {
                                sessionPendingDelete = primarySession
                            }
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .frame(width: 32, height: 32)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel("已完成训练操作")
                }

                if sessions.count > 1 {
                    HStack(alignment: .center, spacing: 10) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("今天共完成 \(sessions.count) 场训练")
                                .font(.title2.weight(.bold))
                            Text(sessions.map { sessionTimeSlotLabel($0) }.joined(separator: " · "))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer(minLength: 4)
                        if isToday {
                            littleNornBadge(pose: totalTrainingDays >= 14 ? .crown : .fire, size: 44)
                        }
                    }
                } else {
                    HStack(alignment: .center, spacing: 10) {
                        Text(primarySession?.title.isEmpty == false ? primarySession!.title : "训练完成")
                            .font(.title2.weight(.bold))
                        Spacer(minLength: 4)
                        if isToday {
                            littleNornBadge(pose: totalTrainingDays >= 14 ? .crown : .fire, size: 44)
                        }
                    }
                }

                HStack(spacing: 0) {
                    receiptKPI(
                        value: DayKeyFormatter.formatDurationMMSS(totalDurationSec),
                        label: "训练时长"
                    )
                    Divider().frame(height: 32).padding(.horizontal, 10)

                    if isPureCardio {
                        if totalCardioDist > 0 {
                            receiptKPI(value: WorkoutSetLog.cleanNumber(totalCardioDist), label: "距离 km")
                        } else {
                            receiptKPI(value: WorkoutSetLog.cleanNumber(totalTimedMins), label: "计时分钟")
                        }
                        if totalCardioKcal > 0 {
                            Divider().frame(height: 32).padding(.horizontal, 10)
                            receiptKPI(value: "\(Int(totalCardioKcal.rounded()))", label: "消耗 kcal")
                        }
                    } else {
                        receiptKPI(value: "\(strengthLogs.count)", label: "力量组数")
                        Divider().frame(height: 32).padding(.horizontal, 10)
                        receiptKPI(
                            value: totalVolumeKg > 0 ? formattedThousands(Int(totalVolumeKg.rounded())) : "\(lines.count)",
                            label: totalVolumeKg > 0 ? "容量 kg" : "完成动作"
                        )
                    }
                }
                .padding(.vertical, 4)

                if !lines.isEmpty {
                    Divider()

                    VStack(spacing: 0) {
                        ForEach(Array(lines.enumerated()), id: \.element.id) { idx, line in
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
                    }
                }
            }
        }
    }

    // State C: Planned Day
    private var plannedCard: some View {
        let planned = selectedDayPlannedSession
        let weekly = resolvedPlanForSelectedDate
        let template = (planned?.templateKey ?? weekly?.templateKey).flatMap { templateByKey[$0] }

        let displayTitle: String = {
            if let planned, !planned.title.isEmpty { return planned.title }
            if let weekly, !weekly.title.isEmpty { return weekly.title }
            return template?.name ?? "训练计划"
        }()

        let previewItems: [WorkoutSessionItem] = {
            if let planned { return planned.plannedItems }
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
                            existingSession: planned,
                            prefillTitle: displayTitle,
                            prefillTemplateKey: planned?.templateKey ?? weekly?.templateKey,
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
                        Button("删除当日计划", systemImage: "trash", role: .destructive) {
                            showDeletePlannedConfirm = true
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .frame(width: 28, height: 28)
                            .contentShape(Rectangle())
                    }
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
                        ForEach(Array(previewItems.prefix(5).enumerated()), id: \.element.id) { idx, item in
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

                        if previewItems.count > 5 {
                            Text("还有 \(previewItems.count - 5) 个动作…")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.top, 6)
                        }
                    }
                }

                Button {
                    startPlannedWorkoutImmediately(
                        existingPlanned: planned,
                        title: displayTitle,
                        templateKey: planned?.templateKey ?? weekly?.templateKey,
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
    private func legacyRecordedCard(logs: [WorkoutSetLog]) -> some View {
        let strengthLogs = logs.filter { $0.phase == .strength }
        let totalVol = strengthLogs.reduce(0.0) { $0 + $1.volumeInKg }
        let lines = buildCompletedExerciseLines(from: logs)

        return NornirCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack(spacing: 8) {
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

                    if calendar.isDateInToday(selectedDate) {
                        littleNornBadge(pose: totalTrainingDays >= 14 ? .crown : .fire, size: 36)
                    }

                    Menu {
                        Button("追加一场新训练", systemImage: "plus") {
                            openNewTaskBuilder(isAdditionalSessionToday: true)
                        }
                        Button("同步到 Apple 日历", systemImage: "calendar.badge.plus") {
                            syncSelectedDayToAppleCalendar(sessionTitle: nil, durationSeconds: 0)
                        }
                        Divider()
                        Button("删除当日记录", systemImage: "trash", role: .destructive) {
                            showDeleteLegacyConfirm = true
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .foregroundStyle(.secondary)
                            .frame(width: 32, height: 32)
                    }
                }

                HStack(spacing: 0) {
                    receiptKPI(value: "\(lines.count)", label: "记录动作")
                    Divider().frame(height: 32).padding(.horizontal, 10)
                    receiptKPI(value: "\(strengthLogs.count)", label: "力量组数")
                    if totalVol > 0 {
                        Divider().frame(height: 32).padding(.horizontal, 10)
                        receiptKPI(value: formattedThousands(Int(totalVol.rounded())), label: "容量 kg")
                    }
                }

                if !lines.isEmpty {
                    Divider()

                    VStack(spacing: 0) {
                        ForEach(Array(lines.enumerated()), id: \.element.id) { idx, line in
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

    private func receiptKPI(value: String, label: String) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(value)
                .font(.title2.weight(.bold))
                .fontDesign(.rounded)
                .monospacedDigit()
                .minimumScaleFactor(0.75)
                .lineLimit(1)
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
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
                let weightText = maxW > 0 ? "\(WorkoutSetLog.cleanNumber(maxW)) \(first.unit)" : "自重"
                summary = "\(items.count) 组 · \(weightText)"
            } else {
                let totalMins = items.reduce(0.0) { $0 + $1.durationMinutes }
                summary = totalMins > 0 ? "\(WorkoutSetLog.cleanNumber(totalMins)) 分钟" : "已打卡"
            }
            return CompletedExerciseLine(
                id: key,
                equipmentKey: first.equipmentKey,
                name: first.equipmentNameSnapshot,
                isPR: hasPR,
                summary: summary,
                isStrength: isStrength
            )
        }
    }

    private func sessionTimeSlotLabel(_ session: WorkoutSession) -> String {
        let hour = calendar.component(.hour, from: session.startedAt ?? session.updatedAt)
        let prefix = hour < 12 ? "早间" : (hour < 18 ? "午后" : "晚间")
        let title = session.title.isEmpty ? "训练" : session.title
        return "\(prefix) · \(title)"
    }

    private func formattedThousands(_ number: Int) -> String {
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        return formatter.string(from: NSNumber(value: number)) ?? "\(number)"
    }
}
