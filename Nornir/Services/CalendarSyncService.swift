import EventKit
import Foundation

@MainActor
final class CalendarSyncService {
    static let shared = CalendarSyncService()
    private let store = EKEventStore()
    private let calendarTitle = "Nornir 健身记录"

    private init() {}

    func requestAccess() async -> Bool {
        do {
            return try await store.requestFullAccessToEvents()
        } catch {
            return false
        }
    }

    /// Formats a clean four-phase title & structured notes body for Apple Calendar export.
    nonisolated static func formatWorkoutSummary(logs: [WorkoutSetLog]) -> (title: String, notes: String)? {
        guard !logs.isEmpty else { return nil }
        let chronological = logs.sorted { $0.performedAt < $1.performedAt }

        var activePhases: [WorkoutPhase] = []
        var sections: [String] = []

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
                for name in orderedNames {
                    let setsText = (grouped[name] ?? [])
                        .map(\.formattedSummary)
                        .joined(separator: " / ")
                    lines.append("• \(name)：\(setsText)")
                }
            case .warmup, .cardio, .stretch:
                for log in phaseLogs {
                    let trimmedNote = log.note.trimmingCharacters(in: .whitespacesAndNewlines)
                    let suffix = trimmedNote.isEmpty ? "" : "（\(trimmedNote)）"
                    lines.append("• \(log.equipmentNameSnapshot)：\(log.formattedSummary)\(suffix)")
                }
            }
            sections.append(lines.joined(separator: "\n"))
        }

        let phaseTitles = activePhases.map(\.title).joined(separator: " / ")
        let title = "🏋️ 训练 · \(phaseTitles)"
        let notes = sections.joined(separator: "\n\n") + "\n\n由 Nornir 自动同步"
        return (title, notes)
    }

    /// Creates, updates, or clears a single clean Apple Calendar event summarizing all workout phases on `day`.
    /// Returns `true` only when the calendar event was genuinely written or removed.
    @discardableResult
    func syncWorkoutDay(day: Date, logs: [WorkoutSetLog]) async -> Bool {
        guard AIConfigStore.shared.syncAppleCalendar else { return false }

        let granted = await requestAccess()
        guard granted else { return false }

        guard let calendar = findOrCreateWorkoutCalendar() else { return false }

        let startOfDay = DayKeyFormatter.startOfDay(day)
        let endOfDay = Calendar.current.date(byAdding: .day, value: 1, to: startOfDay) ?? day
        let predicate = store.predicateForEvents(withStart: startOfDay, end: endOfDay, calendars: [calendar])
        // Only touch events owned by Nornir so fallback calendars never clobber user events
        let existing = store.events(matching: predicate).first {
            ($0.notes?.contains("由 Nornir 自动同步") == true) || $0.title.hasPrefix("🏋️ 训练")
        }

        guard let summary = Self.formatWorkoutSummary(logs: logs) else {
            if let existing {
                do {
                    try store.remove(existing, span: .thisEvent)
                    return true
                } catch {
                    return false
                }
            }
            return false
        }

        let event = existing ?? EKEvent(eventStore: store)
        event.calendar = calendar
        event.title = summary.title
        event.notes = summary.notes
        event.isAllDay = true
        event.startDate = startOfDay
        event.endDate = startOfDay

        do {
            try store.save(event, span: .thisEvent)
            return true
        } catch {
            return false
        }
    }

    private func findOrCreateWorkoutCalendar() -> EKCalendar? {
        if let existing = store.calendars(for: .event).first(where: { $0.title == calendarTitle }) {
            return existing
        }
        let cal = EKCalendar(for: .event, eventStore: store)
        cal.title = calendarTitle
        cal.source = store.defaultCalendarForNewEvents?.source
            ?? store.sources.first(where: { $0.sourceType == .calDAV || $0.sourceType == .local })
        do {
            try store.saveCalendar(cal, commit: true)
            return cal
        } catch {
            return store.defaultCalendarForNewEvents
        }
    }
}
