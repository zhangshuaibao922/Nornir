import EventKit
import Foundation
import UIKit

struct CalendarDaySyncOutcome: Equatable, Sendable {
    let synced: Bool
    let calendarName: String?
    let errorMessage: String?
}

struct CalendarBatchSyncResult: Equatable, Sendable {
    let syncedDays: Int
    let totalDays: Int
    let calendarName: String?
    let errorMessage: String?

    var statusText: String {
        if let errorMessage, !errorMessage.isEmpty {
            return errorMessage
        }
        let calLabel = calendarName.map { "「\($0)」日历" } ?? "Apple 日历"
        if totalDays == 0 {
            return "已连接\(calLabel)：后续记录的训练将自动汇总写入。"
        }
        if syncedDays == totalDays {
            return "已同步 \(syncedDays) 天训练记录到\(calLabel)。"
        }
        return "已同步 \(syncedDays)/\(totalDays) 天训练记录到\(calLabel)。"
    }
}

@MainActor
final class CalendarSyncService {
    static let shared = CalendarSyncService()
    private let store = EKEventStore()
    private let calendarTitle = "Nornir 健身记录"

    private init() {}

    func requestAccess() async -> Bool {
        let status = EKEventStore.authorizationStatus(for: .event)
        switch status {
        case .fullAccess:
            store.reset()
            return true
        case .denied, .restricted:
            NornirLogStore.shared.warn(.train, "Apple 日历访问已被系统拒绝或受限 (status=\(status.rawValue))")
            return false
        case .writeOnly:
            // Upgrade from write-only to full access so existing Nornir events can be updated without duplicates
            do {
                let granted = try await store.requestFullAccessToEvents()
                if granted {
                    store.reset()
                    NornirLogStore.shared.info(.train, "Apple 日历权限已升级为完全访问")
                } else {
                    NornirLogStore.shared.warn(.train, "Apple 日历仅授权写入，未能获取完全访问")
                }
                return granted
            } catch {
                NornirLogStore.shared.error(.train, "申请 Apple 日历完全访问异常：\(error.localizedDescription)")
                return false
            }
        case .notDetermined:
            do {
                let granted = try await store.requestFullAccessToEvents()
                if granted {
                    // Critical on iOS 17+: reload sources/calendars after first-time authorization
                    store.reset()
                    NornirLogStore.shared.info(.train, "Apple 日历完全访问已授权")
                } else {
                    NornirLogStore.shared.warn(.train, "用户拒绝了 Apple 日历授权弹窗")
                }
                return granted
            } catch {
                NornirLogStore.shared.error(.train, "申请 Apple 日历权限异常：\(error.localizedDescription)")
                return false
            }
        @unknown default:
            return false
        }
    }

    /// Formats a scannable title & structured four-phase workout summary for Apple Calendar export.
    nonisolated static func formatWorkoutSummary(
        logs: [WorkoutSetLog],
        sessionTitle: String? = nil,
        durationSeconds: Int = 0
    ) -> (title: String, notes: String)? {
        guard !logs.isEmpty else { return nil }
        let chronological = logs.sorted { $0.performedAt < $1.performedAt }

        var activePhases: [WorkoutPhase] = []
        var sections: [String] = []
        var distinctExerciseCount = 0

        for phase in WorkoutPhase.allCases {
            let phaseLogs = chronological.filter { $0.phase == phase }
            guard !phaseLogs.isEmpty else { continue }
            activePhases.append(phase)

            var lines: [String] = ["【\(phase.title)】"]
            switch phase {
            case .strength:
                var orderedNames: [String] = []
                var grouped: [String: [WorkoutSetLog]] = [:]
                for log in phaseLogs {
                    if grouped[log.equipmentNameSnapshot] == nil {
                        orderedNames.append(log.equipmentNameSnapshot)
                    }
                    grouped[log.equipmentNameSnapshot, default: []].append(log)
                }
                distinctExerciseCount += orderedNames.count
                for name in orderedNames {
                    let setsText = (grouped[name] ?? [])
                        .map(\.formattedSummary)
                        .joined(separator: " / ")
                    lines.append("• \(name)：\(setsText)")
                }
            case .warmup, .cardio, .stretch:
                distinctExerciseCount += phaseLogs.count
                for log in phaseLogs {
                    let trimmedNote = log.note.trimmingCharacters(in: .whitespacesAndNewlines)
                    let suffix = trimmedNote.isEmpty ? "" : "（\(trimmedNote)）"
                    lines.append("• \(log.equipmentNameSnapshot)：\(log.formattedSummary)\(suffix)")
                }
            }
            sections.append(lines.joined(separator: "\n"))
        }

        let strengthLogs = chronological.filter { $0.phase == .strength }
        let totalSets = strengthLogs.count
        let totalVolumeKg = Int(strengthLogs.reduce(0.0) { $0 + $1.volumeInKg }.rounded())
        let totalTimedMinutes = chronological
            .filter { $0.phase != .strength }
            .reduce(0.0) { $0 + $1.durationMinutes }
        let prCount = strengthLogs.filter(\.isPR).count
        let cleanSessionTitle = sessionTitle?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let phaseTitles = activePhases.map(\.title).joined(separator: " / ")

        let formattedVolume = formatInteger(totalVolumeKg)
        let title: String = {
            if !cleanSessionTitle.isEmpty {
                if totalSets > 0 && totalVolumeKg > 0 {
                    return "🏋️ \(cleanSessionTitle) · \(totalSets)组 · \(formattedVolume)kg"
                } else if totalSets > 0 {
                    return "🏋️ \(cleanSessionTitle) · \(totalSets)组"
                } else if totalTimedMinutes > 0 {
                    return "🏋️ \(cleanSessionTitle) · \(WorkoutSetLog.cleanNumber(totalTimedMinutes))分钟"
                }
                return "🏋️ \(cleanSessionTitle)"
            }
            if totalSets > 0 && totalVolumeKg > 0 {
                return "🏋️ 训练 · \(totalSets)组 · \(formattedVolume)kg"
            } else if totalSets > 0 {
                return "🏋️ 训练 · \(totalSets)组"
            } else if totalTimedMinutes > 0 {
                return "🏋️ \(phaseTitles) · \(WorkoutSetLog.cleanNumber(totalTimedMinutes))分钟"
            }
            return "🏋️ 训练 · \(phaseTitles)"
        }()

        var overviewParts: [String] = []
        if distinctExerciseCount > 0 { overviewParts.append("\(distinctExerciseCount) 个动作") }
        if totalSets > 0 { overviewParts.append("\(totalSets) 组力量") }
        if totalVolumeKg > 0 { overviewParts.append("容量 \(formattedVolume) kg") }
        if durationSeconds >= 60 {
            overviewParts.append("时长 \(Int((Double(durationSeconds) / 60.0).rounded())) 分钟")
        } else if totalSets == 0 && totalTimedMinutes > 0 {
            overviewParts.append("时长 \(WorkoutSetLog.cleanNumber(totalTimedMinutes)) 分钟")
        }
        if prCount > 0 { overviewParts.append("新 PR \(prCount) 项") }

        var bodyBlocks: [String] = []
        if !overviewParts.isEmpty {
            bodyBlocks.append("总览：\(overviewParts.joined(separator: " · "))")
        }
        bodyBlocks.append(contentsOf: sections)
        bodyBlocks.append("由 Nornir 自动同步")

        return (title, bodyBlocks.joined(separator: "\n\n"))
    }

    private nonisolated static func formatInteger(_ value: Int) -> String {
        let fmt = NumberFormatter()
        fmt.numberStyle = .decimal
        fmt.locale = Locale(identifier: "en_US_POSIX")
        return fmt.string(from: NSNumber(value: value)) ?? "\(value)"
    }

    /// Creates, updates, or clears a single clean Apple Calendar event summarizing all workout phases on `day`.
    /// Returns `true` only when the calendar event was genuinely written or removed.
    @discardableResult
    func syncWorkoutDay(
        day: Date,
        logs: [WorkoutSetLog],
        sessionTitle: String? = nil,
        durationSeconds: Int = 0
    ) async -> Bool {
        await syncWorkoutDayDetailed(
            day: day,
            logs: logs,
            sessionTitle: sessionTitle,
            durationSeconds: durationSeconds,
            ignorePreferenceFlag: false
        ).synced
    }

    /// Detailed single-day sync returning the resolved target calendar name or an actionable error message.
    func syncWorkoutDayDetailed(
        day: Date,
        logs: [WorkoutSetLog],
        sessionTitle: String? = nil,
        durationSeconds: Int = 0,
        ignorePreferenceFlag: Bool = false
    ) async -> CalendarDaySyncOutcome {
        if !ignorePreferenceFlag && !AIConfigStore.shared.syncAppleCalendar {
            return CalendarDaySyncOutcome(synced: false, calendarName: nil, errorMessage: "未开启 Apple 日历同步开关。")
        }

        let granted = await requestAccess()
        guard granted else {
            return CalendarDaySyncOutcome(
                synced: false,
                calendarName: nil,
                errorMessage: "未获得 Apple 日历完全访问权限，请在「系统设置 → 隐私与安全性 → 日历 → Nornir」选择「完全访问」。"
            )
        }

        guard let calendar = findOrCreateWorkoutCalendar() else {
            NornirLogStore.shared.error(.train, "Apple 日历同步失败：未找到任何可写入的日历账户")
            return CalendarDaySyncOutcome(
                synced: false,
                calendarName: nil,
                errorMessage: "未找到可写入的 Apple 日历账户，请确认 iPhone「日历」App 已开启 iCloud 或本地日历。"
            )
        }

        return writeEvent(
            to: calendar,
            day: day,
            logs: logs,
            sessionTitle: sessionTitle,
            durationSeconds: durationSeconds
        )
    }

    /// Backfills / refreshes all recorded workout days in Apple Calendar (invoked on toggle-on or manual sync).
    func syncAllWorkoutDays(
        logs: [WorkoutSetLog],
        sessions: [WorkoutSession] = []
    ) async -> CalendarBatchSyncResult {
        let granted = await requestAccess()
        guard granted else {
            return CalendarBatchSyncResult(
                syncedDays: 0,
                totalDays: 0,
                calendarName: nil,
                errorMessage: "未获得 Apple 日历完全访问权限，请在「系统设置 → 隐私与安全性 → 日历 → Nornir」选择「完全访问」。"
            )
        }

        guard let calendar = findOrCreateWorkoutCalendar() else {
            NornirLogStore.shared.error(.train, "批量同步日历失败：未找到任何可写入的日历账户")
            return CalendarBatchSyncResult(
                syncedDays: 0,
                totalDays: 0,
                calendarName: nil,
                errorMessage: "未找到可写入的 Apple 日历账户，请先打开 iPhone「日历」App 确认已有可用日历。"
            )
        }

        let groupedLogs = Dictionary(grouping: logs, by: \.dayKey)
        let sortedDayKeys = groupedLogs.keys.sorted(by: >)
        if sortedDayKeys.isEmpty {
            return CalendarBatchSyncResult(
                syncedDays: 0,
                totalDays: 0,
                calendarName: calendar.title,
                errorMessage: nil
            )
        }

        let sessionsByDay = Dictionary(grouping: sessions.filter { $0.status == .completed }, by: \.dayKey)
        var syncedCount = 0
        var lastError: String? = nil

        for dayKey in sortedDayKeys {
            guard let dayDate = DayKeyFormatter.date(from: dayKey),
                  let dayLogs = groupedLogs[dayKey],
                  !dayLogs.isEmpty else { continue }
            let daySessions = sessionsByDay[dayKey] ?? []
            let title = daySessions.count == 1 ? daySessions[0].title : nil
            let duration = daySessions.reduce(0) { $0 + max(0, $1.durationSeconds) }

            let outcome = writeEvent(
                to: calendar,
                day: dayDate,
                logs: dayLogs,
                sessionTitle: title,
                durationSeconds: duration
            )
            if outcome.synced {
                syncedCount += 1
            } else if let err = outcome.errorMessage {
                lastError = err
            }
        }

        NornirLogStore.shared.info(
            .train,
            "Apple 日历批量同步完成：\(syncedCount)/\(sortedDayKeys.count) 天 → 「\(calendar.title)」"
        )
        return CalendarBatchSyncResult(
            syncedDays: syncedCount,
            totalDays: sortedDayKeys.count,
            calendarName: calendar.title,
            errorMessage: syncedCount == 0 ? lastError : nil
        )
    }

    private func writeEvent(
        to calendar: EKCalendar,
        day: Date,
        logs: [WorkoutSetLog],
        sessionTitle: String?,
        durationSeconds: Int
    ) -> CalendarDaySyncOutcome {
        let cal = Calendar.current
        let startOfDay = DayKeyFormatter.startOfDay(day)
        let queryEnd = cal.date(byAdding: DateComponents(day: 1, second: -1), to: startOfDay) ?? startOfDay
        let dayKey = DayKeyFormatter.dayKey(for: startOfDay)

        let predicate = store.predicateForEvents(withStart: startOfDay, end: queryEnd, calendars: [calendar])
        // Match ONLY events strictly on this day owned by Nornir so adjacent days & personal events are never touched
        let existing = store.events(matching: predicate).first { ev in
            cal.isDate(ev.startDate, inSameDayAs: startOfDay) && (
                (ev.notes?.contains("由 Nornir 自动同步") == true) || ev.title.hasPrefix("🏋️")
            )
        }

        guard let summary = Self.formatWorkoutSummary(
            logs: logs,
            sessionTitle: sessionTitle,
            durationSeconds: durationSeconds
        ) else {
            if let existing {
                do {
                    try store.remove(existing, span: .thisEvent, commit: true)
                    NornirLogStore.shared.info(.train, "已从日历「\(calendar.title)」移除空训练日 \(dayKey)")
                    return CalendarDaySyncOutcome(synced: true, calendarName: calendar.title, errorMessage: nil)
                } catch {
                    NornirLogStore.shared.error(.train, "移除日历事件失败 \(dayKey)：\(error.localizedDescription)")
                    return CalendarDaySyncOutcome(synced: false, calendarName: calendar.title, errorMessage: error.localizedDescription)
                }
            }
            return CalendarDaySyncOutcome(synced: false, calendarName: calendar.title, errorMessage: nil)
        }

        let event = existing ?? EKEvent(eventStore: store)
        event.calendar = calendar
        event.title = summary.title
        event.notes = summary.notes
        event.isAllDay = true
        event.startDate = startOfDay
        event.endDate = startOfDay

        do {
            try store.save(event, span: .thisEvent, commit: true)
            NornirLogStore.shared.info(.train, "已写入日历「\(calendar.title)」\(dayKey)：\(summary.title)")
            return CalendarDaySyncOutcome(synced: true, calendarName: calendar.title, errorMessage: nil)
        } catch {
            NornirLogStore.shared.error(.train, "写入日历失败 \(dayKey) (\(calendar.title))：\(error.localizedDescription)")
            return CalendarDaySyncOutcome(
                synced: false,
                calendarName: calendar.title,
                errorMessage: "写入日历失败：\(error.localizedDescription)"
            )
        }
    }

    private func findOrCreateWorkoutCalendar() -> EKCalendar? {
        // 1. Reuse existing writable dedicated "Nornir 健身记录" calendar
        if let existing = store.calendars(for: .event).first(where: {
            $0.title == calendarTitle && $0.allowsContentModifications
        }) {
            return existing
        }

        // 2. Try creating a dedicated calendar across writable sources in priority order
        var candidateSources: [EKSource] = []
        var seenIDs: Set<String> = []
        func appendSource(_ src: EKSource?) {
            guard let src, !seenIDs.contains(src.sourceIdentifier) else { return }
            seenIDs.insert(src.sourceIdentifier)
            candidateSources.append(src)
        }

        if let defSrc = store.defaultCalendarForNewEvents?.source,
           defSrc.sourceType == .calDAV || defSrc.sourceType == .local {
            appendSource(defSrc)
        }
        for src in store.sources where src.sourceType == .calDAV && src.title.localizedCaseInsensitiveContains("icloud") {
            appendSource(src)
        }
        for src in store.sources where src.sourceType == .local {
            appendSource(src)
        }
        for src in store.sources where src.sourceType == .calDAV {
            appendSource(src)
        }

        for source in candidateSources {
            let cal = EKCalendar(for: .event, eventStore: store)
            cal.title = calendarTitle
            cal.source = source
            cal.cgColor = UIColor(red: 0.08, green: 0.45, blue: 0.34, alpha: 1.0).cgColor
            do {
                try store.saveCalendar(cal, commit: true)
                NornirLogStore.shared.info(.train, "已创建专属日历「\(calendarTitle)」(source=\(source.title))")
                return cal
            } catch {
                NornirLogStore.shared.warn(.train, "在日历源「\(source.title)」创建专属日历失败：\(error.localizedDescription)")
            }
        }

        // 3. Fall back to the user's default writable calendar (e.g. Google/Exchange-only phones)
        if let fallback = store.defaultCalendarForNewEvents, fallback.allowsContentModifications {
            NornirLogStore.shared.info(.train, "使用默认可写日历「\(fallback.title)」承接训练同步")
            return fallback
        }
        if let anyWritable = store.calendars(for: .event).first(where: \.allowsContentModifications) {
            NornirLogStore.shared.info(.train, "使用可写日历「\(anyWritable.title)」承接训练同步")
            return anyWritable
        }
        return nil
    }
}
