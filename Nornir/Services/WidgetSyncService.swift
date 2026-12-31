import Foundation
import SwiftData

/// Main-app bridge that:
/// 1. Losslessly replays queued interactive Home Screen widget actions into SwiftData (+ PR + Apple Calendar).
/// 2. Computes a fresh `NornirWidgetSnapshot` (learned mealtime schedule, workout progress, live rest timer, streak tiers)
///    and publishes it to the shared App Group so WidgetKit updates immediately.
@MainActor
enum WidgetSyncService {
    static func reconcileAndPublish(in modelContext: ModelContext) {
        let didReplay = consumePendingActions(in: modelContext)
        let snapshot = buildSnapshot(in: modelContext)
        NornirWidgetStore.saveSnapshot(snapshot, reloadWidgets: true)
        if didReplay {
            NornirLogStore.shared.info(.train, "已将桌面组件离线交互记录回放同步至本地数据库")
        }
    }

    static func publishSnapshot(in modelContext: ModelContext) {
        let snapshot = buildSnapshot(in: modelContext)
        NornirWidgetStore.saveSnapshot(snapshot, reloadWidgets: true)
    }

    // MARK: - Replay Pending Widget Actions into SwiftData

    @discardableResult
    static func consumePendingActions(in modelContext: ModelContext, store: UserDefaults = NornirWidgetStore.defaults) -> Bool {
        let actions = NornirWidgetStore.loadPendingActions(from: store)
        guard !actions.isEmpty else { return false }
        NornirWidgetStore.clearPendingActions(in: store)

        let allSessions = (try? modelContext.fetch(FetchDescriptor<WorkoutSession>())) ?? []
        let allTemplates = (try? modelContext.fetch(FetchDescriptor<WorkoutTemplate>())) ?? []
        let allEquipments = (try? modelContext.fetch(FetchDescriptor<GymEquipment>())) ?? []
        let allEntries = (try? modelContext.fetch(FetchDescriptor<WeeklyPlanEntry>())) ?? []
        var allLogs = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? []

        let templatesByKey = Dictionary(uniqueKeysWithValues: allTemplates.map { ($0.remoteKey, $0) })
        let equipmentsByKey = Dictionary(uniqueKeysWithValues: allEquipments.map { ($0.remoteKey, $0) })

        var affectedPRPairs: Set<String> = []
        var affectedDayKeys: Set<String> = []
        var didMutate = false

        var active = allSessions.first { $0.status == .inProgress }
        // A weekly preview has no session ID until its queued start is replayed.
        var activeID = active?.id.uuidString
        for action in actions.sorted(by: { $0.createdAt < $1.createdAt }) {
            switch action.kind {
            case .startPlannedWorkout:
                guard active == nil else { continue }
                if let id = action.sessionId {
                    guard let session = allSessions.first(where: {
                        $0.id.uuidString == id && $0.dayKey == action.dayKey && $0.status == .planned
                    }) else { continue }
                    session.status = .inProgress
                    session.startedAt = action.createdAt
                    session.updatedAt = action.createdAt
                    active = session
                } else {
                    guard !allSessions.contains(where: { $0.dayKey == action.dayKey }),
                          let day = DayKeyFormatter.date(from: action.dayKey),
                          let weekly = WorkoutPlanResolver.resolveWeeklyEntry(for: day, entries: allEntries),
                          !weekly.isRestDay else { continue }
                    let template = weekly.templateKey.flatMap { templatesByKey[$0] }
                    let session = WorkoutSession(
                        dayKey: action.dayKey,
                        title: weekly.title.isEmpty ? (template?.name ?? L10n.t("训练计划")) : weekly.title,
                        templateKey: weekly.templateKey, status: .inProgress,
                        plannedItems: template.map {
                            WorkoutPlanResolver.buildSessionItems(from: $0, allLogs: allLogs, equipmentsByKey: equipmentsByKey)
                        } ?? [],
                        startedAt: action.createdAt
                    )
                    modelContext.insert(session)
                    WorkoutPlanResolver.clearOccurrence(on: day, in: modelContext, resolved: weekly)
                    active = session
                }
                activeID = action.sessionId
                didMutate = true

            case let .completeSet(itemId, eqKey, eqName, catKey, phaseRaw, weight, unit, reps):
                guard let sess = active, activeID == action.sessionId else { continue }
                let logs = allLogs.filter { $0.sessionId == sess.id }
                let item = sess.plannedItems.first {
                    if activeID == nil {
                        return $0.equipmentKey == eqKey && !$0.remainingSetIndices(in: logs).isEmpty
                    }
                    return $0.id.uuidString == itemId
                }
                guard let item, let nextSetIndex = item.remainingSetIndices(in: logs).first else { continue }
                let phase = WorkoutPhase(rawValue: phaseRaw) ?? .strength
                let newLog = WorkoutSetLog(
                    performedAt: action.createdAt,
                    equipmentKey: eqKey,
                    equipmentNameSnapshot: eqName,
                    categoryKeySnapshot: catKey,
                    phase: phase,
                    setIndex: nextSetIndex,
                    weight: max(0, weight),
                    unit: unit,
                    reps: max(1, reps),
                    note: "",
                    isPR: false,
                    sessionId: sess.id,
                    sessionItemId: item.id
                )
                newLog.dayKey = sess.dayKey
                modelContext.insert(newLog)
                allLogs.append(newLog)
                if let eq = equipmentsByKey[eqKey] {
                    eq.lastUsedAt = action.createdAt
                }
                let restSec = max(30, AIConfigStore.shared.defaultRestSeconds)
                sess.restEndsAt = action.createdAt.addingTimeInterval(TimeInterval(restSec))
                sess.updatedAt = action.createdAt
                if phase == .strength {
                    affectedPRPairs.insert("\(eqKey)|\(unit)")
                }
                affectedDayKeys.insert(sess.dayKey)
                didMutate = true

            case let .extendRest(_, newRestEndsAt):
                guard let sess = active, activeID == action.sessionId else { continue }
                sess.restEndsAt = newRestEndsAt
                sess.updatedAt = action.createdAt
                didMutate = true

            case .skipRest:
                guard let sess = active, activeID == action.sessionId else { continue }
                sess.restEndsAt = nil
                sess.updatedAt = action.createdAt
                didMutate = true
            }
        }

        if didMutate {
            for pair in affectedPRPairs {
                let parts = pair.split(separator: "|", maxSplits: 1).map(String.init)
                if parts.count == 2 {
                    WorkoutPlanResolver.recomputePRFlags(for: parts[0], unit: parts[1], in: allLogs)
                }
            }
            try? modelContext.save()

            if AIConfigStore.shared.syncAppleCalendar {
                for dk in affectedDayKeys {
                    if let dayDate = DayKeyFormatter.date(from: dk) {
                        let dayLogs = allLogs.filter { $0.dayKey == dk }
                        Task {
                            await CalendarSyncService.shared.syncWorkoutDay(day: dayDate, logs: dayLogs)
                        }
                    }
                }
            }
        }
        return didMutate
    }

    // MARK: - Build Authoritative Snapshot for Widgets & App Mascot

    static func buildSnapshot(in modelContext: ModelContext, now: Date = Date()) -> NornirWidgetSnapshot {
        let config = AIConfigStore.shared
        let todayKey = DayKeyFormatter.dayKey(for: now)

        let allMeals = (try? modelContext.fetch(FetchDescriptor<MealRecord>())) ?? []
        let allLogs = (try? modelContext.fetch(FetchDescriptor<WorkoutSetLog>())) ?? []
        let allSessions = (try? modelContext.fetch(FetchDescriptor<WorkoutSession>())) ?? []
        let allTemplates = (try? modelContext.fetch(FetchDescriptor<WorkoutTemplate>())) ?? []
        let allEquipments = (try? modelContext.fetch(FetchDescriptor<GymEquipment>())) ?? []
        let allWeeklyEntries = (try? modelContext.fetch(FetchDescriptor<WeeklyPlanEntry>())) ?? []

        // 1. Adaptive mealtime habit learning from real MealRecord timestamps
        let validMeals = allMeals.filter { $0.status != .failed }
        let samples = validMeals.map { MealTimeSample(mealTypeRaw: $0.mealTypeRaw, occurredAt: $0.occurredAt) }
        let mealSchedule = LearnedMealSchedule.learn(from: samples)

        let todayMeals = validMeals.filter { $0.dayKey == todayKey }
        let loggedMealTypesToday = Array(Set(todayMeals.map(\.mealTypeRaw))).sorted()
        let todayCalories = Int(todayMeals.reduce(0.0) { $0 + $1.effectiveCalories }.rounded())

        // 2. Cumulative training days, weekly mask & streak calculation (rest-day friendly)
        let trainedDayKeys = Set(allLogs.map(\.dayKey))
        let totalTrainingDays = trainedDayKeys.count
        let weekDates = DayKeyFormatter.weekDates(for: now)
        var weekMask = 0
        var trainedDaysThisWeek = 0
        for (idx, d) in weekDates.enumerated() {
            if trainedDayKeys.contains(DayKeyFormatter.dayKey(for: d)) {
                weekMask |= (1 << idx)
                trainedDaysThisWeek += 1
            }
        }
        let streakDays = computeTrainingStreak(
            trainedDayKeys: trainedDayKeys,
            weeklyEntries: allWeeklyEntries,
            today: now
        )

        // 3. Today's workout mode & structured exercise progress
        let templatesByKey = Dictionary(uniqueKeysWithValues: allTemplates.map { ($0.remoteKey, $0) })
        let equipmentsByKey = Dictionary(uniqueKeysWithValues: allEquipments.map { ($0.remoteKey, $0) })

        let todayLogs = allLogs.filter { $0.dayKey == todayKey }
        let todayCompletedSets = todayLogs.filter { $0.phase == .strength }.count
        let todayTotalVolumeKg = Int(todayLogs.filter { $0.phase == .strength }.reduce(0.0) { $0 + $1.volumeInKg }.rounded())

        let activeSession = allSessions.first { $0.status == .inProgress }
        let todayPlannedSessions = allSessions.filter { $0.dayKey == todayKey && $0.status == .planned }
        let todayCompletedSessions = allSessions.filter { $0.dayKey == todayKey && $0.status == .completed }
        let todayWeeklyEntry = WorkoutPlanResolver.resolveWeeklyEntry(for: now, entries: allWeeklyEntries)

        var mode: WidgetWorkoutMode = .unplanned
        var sessionId: String? = nil
        var planTitle: String = ""
        var exercises: [WidgetExerciseProgress] = []
        var restEndsAt: Date? = nil

        if let live = activeSession {
            mode = .inProgress
            sessionId = live.id.uuidString
            planTitle = live.title.isEmpty ? "今日训练" : live.title
            restEndsAt = live.restEndsAt
            let liveLogs = allLogs.filter { $0.sessionId == live.id }
            exercises = mapSessionItemsToProgress(live.plannedItems, sessionLogs: liveLogs)
        } else if todayPlannedSessions.count > 1 {
            mode = .chooseSession
            planTitle = "\(todayPlannedSessions.count) 场待开始"
        } else if let planned = todayPlannedSessions.first {
            mode = .planned
            sessionId = planned.id.uuidString
            planTitle = planned.title.isEmpty ? "今日训练计划" : planned.title
            exercises = mapSessionItemsToProgress(planned.plannedItems, sessionLogs: [])
        } else if let weekly = todayWeeklyEntry, !weekly.isRestDay, todayCompletedSessions.isEmpty, todayLogs.isEmpty {
            mode = .planned
            let tpl = weekly.templateKey.flatMap { templatesByKey[$0] }
            planTitle = !weekly.title.isEmpty ? weekly.title : (tpl?.name ?? "今日训练计划")
            if let tpl {
                let items = WorkoutPlanResolver.buildSessionItems(
                    from: tpl,
                    allLogs: allLogs,
                    equipmentsByKey: equipmentsByKey
                )
                exercises = mapSessionItemsToProgress(items, sessionLogs: [])
            }
        } else if !todayCompletedSessions.isEmpty || !todayLogs.isEmpty {
            mode = .completed
            sessionId = todayCompletedSessions.first?.id.uuidString
            if todayCompletedSessions.count == 1, let title = todayCompletedSessions.first?.title, !title.isEmpty {
                planTitle = title
            } else {
                planTitle = "今日训练已完成"
            }
        } else if todayWeeklyEntry?.isRestDay == true {
            mode = .restDay
            planTitle = "今天是休息日"
        } else {
            mode = .unplanned
            planTitle = ""
        }

        return NornirWidgetSnapshot(
            updatedAt: now,
            dayKey: todayKey,
            mealSchedule: mealSchedule,
            loggedMealTypesToday: loggedMealTypesToday,
            todayCalories: todayCalories,
            dailyCalorieGoal: config.dailyCalorieGoal,
            workoutMode: mode,
            sessionId: sessionId,
            planTitle: planTitle,
            exercises: exercises,
            restEndsAt: restEndsAt,
            defaultRestSeconds: config.defaultRestSeconds,
            todayCompletedSets: todayCompletedSets,
            todayTotalVolumeKg: todayTotalVolumeKg,
            totalTrainingDays: totalTrainingDays,
            currentStreakDays: streakDays,
            trainedDaysThisWeek: trainedDaysThisWeek,
            trainedWeekdaysMask: weekMask
        )
    }

    private static func mapSessionItemsToProgress(
        _ items: [WorkoutSessionItem],
        sessionLogs: [WorkoutSetLog]
    ) -> [WidgetExerciseProgress] {
        items.map { item in
            let remaining = item.remainingSetIndices(in: sessionLogs)
            let targets = remaining.compactMap { index -> WidgetExerciseProgress.Target? in
                guard item.rows.indices.contains(index - 1) else { return nil }
                let row = item.rows[index - 1]
                return .init(weight: row.weight, reps: row.reps)
            }
            return WidgetExerciseProgress(
                id: item.id.uuidString,
                equipmentKey: item.equipmentKey,
                equipmentName: item.equipmentName,
                categoryKey: item.categoryKey,
                phaseRaw: item.phaseRaw,
                unit: item.unit,
                targetWeight: targets.first?.weight ?? item.rows.last?.weight ?? 0,
                targetReps: targets.first?.reps ?? item.rows.last?.reps ?? 10,
                isTimed: item.isTimed,
                completedSets: item.targetSetsCount - remaining.count,
                totalSets: item.targetSetsCount,
                remainingTargets: targets
            )
        }
    }

    /// Computes training streak days: explicit rest days preserve streak without adding to count;
    /// today not yet logged does not prematurely break yesterday's streak.
    static func computeTrainingStreak(
        trainedDayKeys: Set<String>,
        weeklyEntries: [WeeklyPlanEntry],
        today: Date,
        calendar: Calendar = .current
    ) -> Int {
        guard !trainedDayKeys.isEmpty else { return 0 }
        var streak = 0
        var cursor = DayKeyFormatter.startOfDay(today)
        var consecutiveRestDays = 0

        for offset in 0..<365 {
            let dk = DayKeyFormatter.dayKey(for: cursor)
            if trainedDayKeys.contains(dk) {
                streak += 1
                consecutiveRestDays = 0
            } else if offset == 0 {
                // Today still in progress — don't break yesterday's streak yet
            } else {
                let entry = WorkoutPlanResolver.resolveWeeklyEntry(for: cursor, entries: weeklyEntries)
                if entry?.isRestDay == true && consecutiveRestDays < 3 {
                    consecutiveRestDays += 1
                } else {
                    break
                }
            }
            guard let prev = calendar.date(byAdding: .day, value: -1, to: cursor) else { break }
            cursor = prev
        }
        return streak
    }
}
