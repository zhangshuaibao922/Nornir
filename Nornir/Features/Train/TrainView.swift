import SwiftData
import SwiftUI

private enum TrainSubTab: String {
    case workout = "训练"
    case body = "身体"

    var localizedTitle: String { L10n.t(rawValue) }
}

private struct TaskBuilderRequest: Identifiable {
    let id = UUID()
    let targetDate: Date
    let existingSession: WorkoutSession?
    let prefillTitle: String
    let prefillTemplateKey: String?
    let prefillItems: [WorkoutSessionItem]
    var isEditingWeeklyPlan = false
    var accompanyingPlan: WorkoutSession? = nil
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
        selectedDaySessions.count + (selectedDayLegacyLogs.isEmpty ? 0 : 1)
    }

    private var projectedWeeklyPlan: WeeklyPlanEntry? {
        guard selectedDayCardCount == 0, let weekly = resolvedPlanForSelectedDate,
              !weekly.isRestDay, !weekly.title.isEmpty || weekly.templateKey != nil else { return nil }
        return weekly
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
                        weeklyPlanCard
                        if let live = activeInProgressSession, live.dayKey != selectedDayKey {
                            liveOtherDayBanner(live)
                        }

                        if !isMultiSessionDay && selectedDayCompletedSessions.isEmpty && selectedDayLegacyLogs.isEmpty {
                            NornirHeroArt(.train)
                                .frame(height: selectedDayCardCount == 0 && projectedWeeklyPlan == nil ? 200 : 144)
                                .frame(maxWidth: .infinity)
                        }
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
            .background {
                if activeSubTab == .workout {
                    NornirTheme.dashboardBackground(.train)
                } else {
                    Color(.systemGroupedBackground).ignoresSafeArea()
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                NornirDashboardToolbar(
                    title: activeSubTab.localizedTitle,
                    shortcut: activeSubTab == .workout ? L10n.t("身体") : L10n.t("训练"),
                    onShortcut: {
                        hapticTick += 1
                        activeSubTab = activeSubTab == .workout ? .body : .workout
                    },
                    onOpenAssistant: onOpenAssistant,
                    onOpenSettings: onOpenSettings
                )
                if activeSubTab == .body {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { showBodyProfileSheet = true } label: {
                            Image(systemName: "slider.horizontal.3")
                        }
                        .tint(.primary)
                        .accessibilityLabel("身体目标")
                    }
                }
            }
            .sheet(item: $taskBuilderRequest, onDismiss: launchPendingSessionIfNeeded) { req in
                WorkoutTaskBuilderSheet(
                    targetDate: req.targetDate,
                    existingSession: req.existingSession,
                    prefillTitle: req.prefillTitle,
                    prefillTemplateKey: req.prefillTemplateKey,
                    prefillItems: req.prefillItems,
                    isEditingWeeklyPlan: req.isEditingWeeklyPlan,
                    accompanyingPlan: req.accompanyingPlan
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
                "删除当天自由训练记录？",
                isPresented: $showDeleteLegacyConfirm,
                titleVisibility: .visible
            ) {
                Button("删除记录", role: .destructive) {
                    deleteSelectedDayLegacyLogs()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("将删除 \(DayKeyFormatter.monthDayLabel(for: selectedDate)) 的 \(selectedDayLegacyLogs.count) 条自由训练记录，不影响其他场次。")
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
            .onChange(of: allSessions.map(\.updatedAt)) { _, _ in
                WidgetSyncService.publishSnapshot(in: modelContext)
            }
            .onChange(of: weeklyPlanEntries.count) { _, _ in
                WidgetSyncService.publishSnapshot(in: modelContext)
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
            .sensoryFeedback(.success, trigger: finishedFeedbackTick)
        }
    }

    // MARK: - Weekly plan

    private var weeklyPlanCard: some View {
        VStack(spacing: 4) {
            NornirPeriodHeader(
                tab: .train, date: selectedDate, actionTitle: L10n.t("周计划"),
                onCalendar: {
                    hapticTick += 1
                    showMonthlyHistory = true
                },
                onAction: {
                    hapticTick += 1
                    showWeeklyPlanEditor = true
                },
                onReset: {
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) { selectedDate = Date() }
                }
            )
            NornirWeekStrip(tab: .train, selection: $selectedDate) { date in
                workoutDayStatus(date)
            }
        }
    }

    private func workoutDayStatus(_ date: Date) -> some View {
        let dk = DayKeyFormatter.dayKey(for: date)
        let isPast = dk < todayDayKey

        let daySessions = allSessions.filter { $0.dayKey == dk }
        let isInProgress = daySessions.contains { $0.status == .inProgress }
        let isCompleted = daySessions.contains { $0.status == .completed }
        let plannedSessions = daySessions.filter { $0.status == .planned }
        let hasLegacy = legacyRecordedDayKeys.contains(dk)
        let weeklyPlan = WorkoutPlanResolver.resolveWeeklyEntry(for: date, entries: weeklyPlanEntries)
        let formalCount = daySessions.count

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

        return HStack(spacing: 3) {
            if badgeText != "—" {
                Text(badgeText)
                    .font(.caption2.weight(.medium))
                    .foregroundStyle(.secondary)
            }
            dayStatusIndicator(
                isInProgress: isInProgress,
                isCompleted: isCompleted || hasLegacy,
                hasPlannedWorkout: hasRemainingPlanned,
                isPast: isPast
            )
            .frame(width: 9, height: 12)
        }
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

    // MARK: - Daily workout

    private var todayWorkoutTaskCard: some View {
        let weekly = projectedWeeklyPlan
        let count = selectedDaySessions.count + (weekly == nil ? 0 : 1)
        return VStack(alignment: .leading, spacing: 12) {
            if count > 0 || !selectedDayLegacyLogs.isEmpty {
                HStack(spacing: 6) {
                    Text(calendar.isDateInToday(selectedDate)
                         ? L10n.t("今日训练") : DayKeyFormatter.monthDayLabel(for: selectedDate) + L10n.t("训练"))
                        .font(.headline)
                    if count > 0 {
                        Text(L10n.pick(zhHans: "\(count) 场", zhHant: "\(count) 場",
                                       en: count == 1 ? "1 session" : "\(count) sessions", ja: "\(count) 件"))
                            .font(.subheadline.weight(.medium))
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 2)
                    Button {
                        openNewTaskBuilder()
                    } label: {
                        Label(L10n.t("新建训练"), systemImage: "plus")
                            .font(.subheadline.weight(.semibold))
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .foregroundStyle(NornirTheme.trainAccent)
                    .accessibilityIdentifier("training.add-session")
                }
                .padding(.horizontal, 4)
                if isMultiSessionDay && !selectedDayCompletedSessions.isEmpty {
                    completedTotals
                }
            }

            if let weekly {
                plannedSessionCard(nil, title: weekly.title, templateKey: weekly.templateKey)
            } else if selectedDayCardCount == 0 {
                if resolvedPlanForSelectedDate?.isRestDay == true {
                    restDayCard
                } else {
                    unplannedCard
                }
            }
            ForEach(selectedDayInProgressSessions) { active in
                inProgressCard(active)
            }
            ForEach(selectedDayPlannedSessions) { planned in
                plannedSessionCard(planned, title: planned.title, templateKey: planned.templateKey)
            }
            ForEach(selectedDayCompletedSessions) { completed in
                completedSessionCard(completed, isMultiSession: isMultiSessionDay)
            }
            if !selectedDayLegacyLogs.isEmpty {
                legacyRecordedCard(logs: selectedDayLegacyLogs, isMultiSession: isMultiSessionDay)
            }
        }
        .animation(NornirMotion.standard(reduceMotion: reduceMotion), value: dayLayoutSignature)
    }

    private var completedTotals: some View {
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

        var parts: [String] = []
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

        return Text(parts.joined(separator: " · "))
            .font(.subheadline)
            .monospacedDigit()
            .foregroundStyle(.secondary)
            .padding(.horizontal, 4)
    }

    @ViewBuilder
    private func sessionSurface<Content: View>(grouped: Bool, @ViewBuilder content: @escaping () -> Content) -> some View {
        if grouped {
            NornirCard(content: content)
        } else {
            content().padding(.horizontal, 8)
        }
    }

    private func inProgressCard(_ session: WorkoutSession) -> some View {
        let items = session.plannedItems
        let logs = allLogs.filter { $0.sessionId == session.id }
        let remaining = items.map { (item: $0, sets: $0.remainingSetIndices(in: logs)) }
        let total = items.reduce(0) { $0 + $1.targetSetsCount }
        let pending = remaining.reduce(0) { $0 + $1.sets.count }
        let totalSets = items.filter { !$0.isTimed }.reduce(0) { $0 + $1.targetSetsCount }
        let doneSets = totalSets - remaining.filter { !$0.item.isTimed }.reduce(0) { $0 + $1.sets.count }
        let doneItems = remaining.filter { $0.sets.isEmpty }.count

        return NornirCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 4) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(L10n.t("进行中"))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                        Text(session.title.isEmpty ? L10n.t("自由训练") : session.title)
                            .font(.title3.bold())
                    }
                    Spacer(minLength: 4)
                    TimelineView(.periodic(from: .now, by: 1)) { time in
                        let elapsed = max(0, Int(time.date.timeIntervalSince(session.startedAt ?? time.date)))
                        Text(DayKeyFormatter.formatDurationMMSS(elapsed))
                            .font(.title3.weight(.semibold))
                            .monospacedDigit()
                            .contentTransition(.numericText())
                    }
                    Menu {
                        Button("删除本场训练", systemImage: "trash", role: .destructive) {
                            sessionPendingDelete = session
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .tint(.secondary)
                    .accessibilityLabel("进行中训练操作")
                }

                if total > 0 {
                    ProgressView(value: Double(total - pending), total: Double(total))
                        .tint(NornirTheme.trainAccent)
                    Text("\(doneItems)/\(items.count) \(L10n.t("动作"))" +
                         (totalSets > 0 ? " · \(doneSets)/\(totalSets) \(L10n.t("组"))" : ""))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                    if let next = remaining.first(where: { !$0.sets.isEmpty }), let index = next.sets.first {
                        Text("下一项 · \(next.item.equipmentName)" + (next.item.isTimed ? "" : " · 第 \(index) 组"))
                            .font(.subheadline.weight(.medium))
                    } else {
                        Text("计划动作已全部完成 · 进入可结束训练")
                            .font(.subheadline)
                            .foregroundStyle(NornirTheme.trainAccent)
                    }
                }
                Button {
                    hapticTick += 1
                    activeSessionTarget = ActiveSessionTarget(id: session.id, session: session, openPickerOnAppear: false)
                } label: {
                    Label(L10n.t("继续训练"), systemImage: "play.fill")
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

        return sessionSurface(grouped: isMultiSession) {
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
                            L10n.pick(zhHans: "本场已完成", zhHant: "本場已完成", en: "Workout Completed", ja: "ワークアウト完了"),
                            systemImage: "checkmark.circle.fill"
                        )
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(NornirTheme.trainAccent)

                        Spacer()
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

    // Both a dated session and a weekly plan use the same preview until training starts.
    private func plannedSessionCard(
        _ planned: WorkoutSession?,
        title: String,
        templateKey: String?
    ) -> some View {
        let isMultiSession = isMultiSessionDay
        let template = templateKey.flatMap { templateByKey[$0] }
        let displayTitle = title.isEmpty ? (template?.name ?? L10n.t("训练计划")) : title
        let items: [WorkoutSessionItem] = {
            if let saved = planned?.plannedItems, !saved.isEmpty { return saved }
            guard let template else { return [] }
            return WorkoutPlanResolver.buildSessionItems(
                from: template, allLogs: allLogs, equipmentsByKey: equipmentByKey
            )
        }()
        let totalSets = items.filter { !$0.isTimed }.reduce(0) { $0 + $1.targetSetsCount }
        let totalMins = items.filter(\.isTimed).reduce(0) { $0 + $1.targetMinutes }
        let limit = isMultiSession ? 2 : 4
        let expanded = planned.map { expandedSessionIDs.contains($0.id) } ?? isVirtualPlanExpanded
        let visibleItems = expanded ? items[...] : items.prefix(limit)
        let summary = [
            items.isEmpty ? nil : L10n.pick(zhHans: "\(items.count) 个动作", zhHant: "\(items.count) 個動作",
                                            en: "\(items.count) exercises", ja: "\(items.count) 種目"),
            totalSets > 0 ? "\(totalSets) \(L10n.t("组"))" : nil,
            totalMins > 0 ? "\(WorkoutSetLog.cleanNumber(totalMins)) \(L10n.t("分钟"))" : nil
        ].compactMap { $0 }.joined(separator: " · ")

        return NornirCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 2) {
                    VStack(alignment: .leading, spacing: 5) {
                        Text(displayTitle)
                            .font(.title3.bold())
                        Text([L10n.t("待开始"), summary].filter { !$0.isEmpty }.joined(separator: " · "))
                            .font(.subheadline)
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 4)
                    Button {
                        hapticTick += 1
                        taskBuilderRequest = TaskBuilderRequest(
                            targetDate: selectedDate, existingSession: planned, prefillTitle: displayTitle,
                            prefillTemplateKey: templateKey, prefillItems: items, isEditingWeeklyPlan: planned == nil
                        )
                    } label: {
                        Text(L10n.t("调整"))
                            .font(.subheadline.weight(.medium))
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .foregroundStyle(NornirTheme.trainAccent)
                    .accessibilityHint(displayTitle)
                    Menu {
                        if let planned {
                            Button("删除本场计划", systemImage: "trash", role: .destructive) {
                                sessionPendingDelete = planned
                            }
                        } else {
                            Button("取消当天周安排", systemImage: "trash", role: .destructive) {
                                showDeletePlannedConfirm = true
                            }
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.headline)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .tint(.secondary)
                    .accessibilityLabel("计划操作")
                    .accessibilityHint(displayTitle)
                }

                if !items.isEmpty {
                    Divider()
                    ForEach(visibleItems) { item in
                        let sameTitle = items.count == 1 && item.equipmentName == displayTitle
                        let target = Text(item.compactTargetLabel)
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                        if sameTitle {
                            target
                        } else {
                            ViewThatFits(in: .horizontal) {
                                HStack {
                                    Text(item.equipmentName).fixedSize()
                                    Spacer(minLength: 8)
                                    target.fixedSize()
                                }
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(item.equipmentName)
                                    target
                                }
                            }
                            .accessibilityElement(children: .combine)
                        }
                    }
                    if items.count > limit {
                        Button {
                            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                if let planned {
                                    if expanded {
                                        expandedSessionIDs.remove(planned.id)
                                    } else {
                                        expandedSessionIDs.insert(planned.id)
                                    }
                                } else {
                                    isVirtualPlanExpanded.toggle()
                                }
                            }
                        } label: {
                            Label(expanded ? "收起动作" : "展开其余 \(items.count - limit) 个动作",
                                  systemImage: expanded ? "chevron.up" : "chevron.down")
                                .font(.subheadline.weight(.medium))
                                .frame(maxWidth: .infinity, minHeight: 44)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .foregroundStyle(NornirTheme.trainAccent)
                    }
                }

                if hasGlobalActiveWorkout {
                    Text(L10n.pick(zhHans: "结束进行中的训练后，可开始本场", zhHant: "結束進行中的訓練後，可開始本場",
                                   en: "Finish the active workout to start this one.", ja: "現在のワークアウトを終了すると開始できます"))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    Button {
                        startPlannedWorkoutImmediately(
                            existingPlanned: planned, title: displayTitle, templateKey: templateKey, items: items
                        )
                    } label: {
                        Label(L10n.pick(zhHans: "开始本场", zhHant: "開始本場", en: "Start Workout", ja: "このワークアウトを開始"),
                              systemImage: "play.fill")
                            .font(.headline)
                            .frame(maxWidth: .infinity, minHeight: 24)
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .buttonBorderShape(.capsule)
                    .tint(NornirTheme.trainFilledAccent)
                    .accessibilityHint(displayTitle)
                    .accessibilityIdentifier("training.start-session")
                }
            }
        }
    }

    // State D: Rest day
    private var restDayCard: some View {
        let isToday = calendar.isDateInToday(selectedDate)
        return VStack(spacing: 12) {
            Text(isToday ? "今天休息" : "休息日")
                .font(.title.weight(.bold))
            Text(nextScheduledWorkoutHint(after: selectedDate) ?? "给肌肉充分恢复的时间，随时也可以临时加练。")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)

            Button {
                openNewTaskBuilder()
            } label: {
                Label("临时加练", systemImage: "plus")
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 30)
            }
            .buttonStyle(.bordered)
            .controlSize(.large)
            .buttonBorderShape(.capsule)
            .tint(NornirTheme.trainAccent)

            if isToday { littleNornBadge(pose: .rest, size: 44) }
        }
        .padding(.horizontal, 8)
    }

    // State E: Unplanned day
    private var unplannedCard: some View {
        let isToday = calendar.isDateInToday(selectedDate)
        return VStack(spacing: 14) {
            Text(isToday ? L10n.pick(
                zhHans: "今天练什么？", zhHant: "今天練什麼？", en: "What’s the plan today?", ja: "今日は何を鍛える？"
            ) : DayKeyFormatter.shortDateTitle(for: selectedDate))
                .font(.largeTitle.weight(.bold))
                .multilineTextAlignment(.center)

            Text(L10n.pick(
                zhHans: isToday ? "从模板导入，或自由选择今天要练的动作。" : "从模板导入，或自由选择要练的动作。",
                zhHant: isToday ? "從範本匯入，或自由選擇今天要練的動作。" : "從範本匯入，或自由選擇要練的動作。",
                en: "Start with a template or pick your own exercises.",
                ja: "テンプレートを使うか、種目を自由に選びましょう。"
            ))
            .font(.subheadline)
            .foregroundStyle(.secondary)
            .multilineTextAlignment(.center)

            Button {
                openNewTaskBuilder()
            } label: {
                Label("新建训练", systemImage: "plus")
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 30)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .buttonBorderShape(.capsule)
            .tint(NornirTheme.trainFilledAccent)
            .padding(.top, 10)
        }
        .padding(.horizontal, 8)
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

        return sessionSurface(grouped: isMultiSession) {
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
                    }

                    Menu {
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

    // MARK: - Training tools
    private var workoutToolsRow: some View {
        HStack(spacing: 12) {
            Button {
                hapticTick += 1
                showTemplateManager = true
            } label: {
                HStack(spacing: 6) {
                    Label("训练模板", systemImage: "list.bullet.rectangle")
                    Text("\(templates.count)").monospacedDigit().foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
            }

            Divider().frame(height: 16)

            Button {
                hapticTick += 1
                showCatalogManager = true
            } label: {
                HStack(spacing: 6) {
                    Label("器械库", systemImage: "dumbbell.fill")
                    Text("\(activeEquipmentCount)").monospacedDigit().foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
            }
        }
        .buttonStyle(.plain)
        .font(.subheadline.weight(.medium))
        .foregroundStyle(NornirTheme.trainAccent)
    }

    private var weeklyHeatmapCard: some View {
        let loads = calendarWeekLoads
        let covered = loads.filter { $0.setsCount > 0 }.count
        let totalSets = loads.reduce(0) { $0 + $1.setsCount }

        return VStack(spacing: 12) {
            Divider()
            HStack(spacing: 12) {
                Button {
                    hapticTick += 1
                    showInsightsSheet = true
                } label: {
                    HStack(spacing: 10) {
                        Image(systemName: "chart.bar.fill")
                            .foregroundStyle(NornirTheme.trainAccent)
                        VStack(alignment: .leading, spacing: 3) {
                            Text("本周肌群热力图")
                                .font(.subheadline.weight(.medium))
                            if totalSets > 0 {
                                Text("\(covered)/6 肌群 · \(totalSets) 组")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                        }
                        Spacer(minLength: 4)
                        Image(systemName: "chevron.right")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.tertiary)
                    }
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                if calendar.isDateInToday(selectedDate), selectedDayCardCount == 0, resolvedPlanForSelectedDate?.isRestDay != true {
                    Divider().frame(height: 24)
                    littleNornBadge(pose: NonoMilestoneTier.forTrainingDays(totalTrainingDays).pose, size: 44)
                    if totalTrainingDays > 0 {
                        Text("累计 \(totalTrainingDays) 天")
                            .font(.caption.weight(.medium))
                            .monospacedDigit()
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
        .padding(.horizontal, 8)
    }

    // MARK: - Helpers & Actions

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
            WorkoutPlanResolver.clearOccurrence(on: selectedDate, in: modelContext)
        }
        try? modelContext.save()
        activeSessionTarget = ActiveSessionTarget(
            id: session.id,
            session: session,
            openPickerOnAppear: items.isEmpty
        )
    }

    private func openNewTaskBuilder() {
        hapticTick += 1
        taskBuilderRequest = TaskBuilderRequest(
            targetDate: selectedDate,
            existingSession: nil,
            prefillTitle: "",
            prefillTemplateKey: nil,
            prefillItems: [],
            accompanyingPlan: projectedWeeklyPlan.map { weekly in
                let template = weekly.templateKey.flatMap { templateByKey[$0] }
                return WorkoutSession(
                    dayKey: selectedDayKey,
                    title: weekly.title.isEmpty ? (template?.name ?? L10n.t("训练计划")) : weekly.title,
                    templateKey: weekly.templateKey,
                    plannedItems: template.map {
                        WorkoutPlanResolver.buildSessionItems(from: $0, allLogs: allLogs, equipmentsByKey: equipmentByKey)
                    } ?? []
                )
            }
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
        WorkoutPlanResolver.clearOccurrence(on: selectedDate, in: modelContext)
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
