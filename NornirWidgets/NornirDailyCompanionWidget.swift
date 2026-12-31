import AppIntents
import SwiftUI
import WidgetKit

// MARK: - Widget Timeline Entry & Provider

struct NornirWidgetEntry: TimelineEntry {
    let date: Date
    let state: NornirWidgetDisplayState
}

struct NornirDailyTimelineProvider: TimelineProvider {
    func placeholder(in context: Context) -> NornirWidgetEntry {
        let now = Date()
        let snap = NornirWidgetSnapshot.placeholder(now: now)
        return NornirWidgetEntry(date: now, state: NornirWidgetDisplayState.resolve(snapshot: snap, at: now))
    }

    func getSnapshot(in context: Context, completion: @escaping (NornirWidgetEntry) -> Void) {
        let now = Date()
        let snap = NornirWidgetStore.loadSnapshot()
        completion(NornirWidgetEntry(date: now, state: NornirWidgetDisplayState.resolve(snapshot: snap, at: now)))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<NornirWidgetEntry>) -> Void) {
        let now = Date()
        let snap = NornirWidgetStore.loadSnapshot()
        var transitionDates: [Date] = [now]

        // 1. Schedule exact entry when rest countdown expires so UI immediately flips Resting -> Active
        if snap.workoutMode == .inProgress, let restEnd = snap.restEndsAt, restEnd > now {
            transitionDates.append(restEnd.addingTimeInterval(1))
        }

        // 2. Schedule exact learned mealtime window start & end entries today + midnight rollover
        transitionDates.append(contentsOf: snap.mealSchedule.upcomingTransitionDates(after: now))

        // Deduplicate & sort chronologically
        var uniqueDates: [Date] = []
        for dt in transitionDates.sorted() {
            if let last = uniqueDates.last, abs(dt.timeIntervalSince(last)) < 2 { continue }
            uniqueDates.append(dt)
        }

        let entries = uniqueDates.map { dt in
            NornirWidgetEntry(date: dt, state: NornirWidgetDisplayState.resolve(snapshot: snap, at: dt))
        }
        let nextRefresh = uniqueDates.last ?? Calendar.current.date(byAdding: .hour, value: 4, to: now) ?? now.addingTimeInterval(3600)
        completion(Timeline(entries: entries, policy: .after(nextRefresh)))
    }
}

// MARK: - Widget Theme Palette (Light & Dark Adaptive Nordic Pastel)

private struct WidgetMoodPalette {
    let surfaceTop: Color
    let surfaceBottom: Color
    let accent: Color
    let filledAccent: Color
    let secondaryButtonBg: Color

    static func forKind(_ kind: NornirWidgetDisplayKind, scheme: ColorScheme) -> WidgetMoodPalette {
        let isDark = scheme == .dark
        switch kind {
        case .workoutActive, .workoutPlanned:
            return WidgetMoodPalette(
                surfaceTop: isDark ? Color(red: 0.082, green: 0.157, blue: 0.125) : Color(red: 0.918, green: 0.965, blue: 0.941),
                surfaceBottom: isDark ? Color(red: 0.055, green: 0.110, blue: 0.090) : Color(red: 0.855, green: 0.941, blue: 0.902),
                accent: isDark ? Color(red: 0.180, green: 0.741, blue: 0.569) : Color(red: 0.078, green: 0.451, blue: 0.341),
                filledAccent: isDark ? Color(red: 0.102, green: 0.518, blue: 0.373) : Color(red: 0.078, green: 0.451, blue: 0.341),
                secondaryButtonBg: isDark ? Color.white.opacity(0.12) : Color(red: 0.078, green: 0.451, blue: 0.341).opacity(0.13)
            )
        case .workoutResting, .restDay:
            return WidgetMoodPalette(
                surfaceTop: isDark ? Color(red: 0.090, green: 0.125, blue: 0.200) : Color(red: 0.933, green: 0.953, blue: 0.988),
                surfaceBottom: isDark ? Color(red: 0.063, green: 0.090, blue: 0.153) : Color(red: 0.875, green: 0.914, blue: 0.980),
                accent: isDark ? Color(red: 0.471, green: 0.588, blue: 1.000) : Color(red: 0.220, green: 0.329, blue: 0.761),
                filledAccent: isDark ? Color(red: 0.322, green: 0.420, blue: 0.851) : Color(red: 0.220, green: 0.329, blue: 0.761),
                secondaryButtonBg: isDark ? Color.white.opacity(0.12) : Color(red: 0.220, green: 0.329, blue: 0.761).opacity(0.13)
            )
        case .mealtimeNudge:
            return WidgetMoodPalette(
                surfaceTop: isDark ? Color(red: 0.188, green: 0.137, blue: 0.098) : Color(red: 1.000, green: 0.953, blue: 0.890),
                surfaceBottom: isDark ? Color(red: 0.137, green: 0.098, blue: 0.070) : Color(red: 0.992, green: 0.906, blue: 0.808),
                accent: isDark ? Color(red: 0.949, green: 0.600, blue: 0.239) : Color(red: 0.671, green: 0.298, blue: 0.020),
                filledAccent: isDark ? Color(red: 0.722, green: 0.322, blue: 0.039) : Color(red: 0.671, green: 0.298, blue: 0.020),
                secondaryButtonBg: isDark ? Color.white.opacity(0.12) : Color(red: 0.671, green: 0.298, blue: 0.020).opacity(0.13)
            )
        case .workoutCompleted:
            return WidgetMoodPalette(
                surfaceTop: isDark ? Color(red: 0.165, green: 0.141, blue: 0.078) : Color(red: 1.000, green: 0.973, blue: 0.898),
                surfaceBottom: isDark ? Color(red: 0.118, green: 0.098, blue: 0.055) : Color(red: 0.984, green: 0.933, blue: 0.800),
                accent: isDark ? Color(red: 0.957, green: 0.725, blue: 0.259) : Color(red: 0.620, green: 0.388, blue: 0.000),
                filledAccent: isDark ? Color(red: 0.722, green: 0.455, blue: 0.043) : Color(red: 0.620, green: 0.388, blue: 0.000),
                secondaryButtonBg: isDark ? Color.white.opacity(0.12) : Color(red: 0.620, green: 0.388, blue: 0.000).opacity(0.13)
            )
        case .streakShowcase(let tier):
            switch tier {
            case .starter:
                return WidgetMoodPalette(
                    surfaceTop: isDark ? Color(red: 0.082, green: 0.145, blue: 0.137) : Color(red: 0.922, green: 0.969, blue: 0.953),
                    surfaceBottom: isDark ? Color(red: 0.059, green: 0.106, blue: 0.102) : Color(red: 0.863, green: 0.945, blue: 0.918),
                    accent: isDark ? Color(red: 0.180, green: 0.741, blue: 0.569) : Color(red: 0.078, green: 0.451, blue: 0.341),
                    filledAccent: isDark ? Color(red: 0.102, green: 0.518, blue: 0.373) : Color(red: 0.078, green: 0.451, blue: 0.341),
                    secondaryButtonBg: isDark ? Color.white.opacity(0.12) : Color(red: 0.078, green: 0.451, blue: 0.341).opacity(0.13)
                )
            case .spark:
                return WidgetMoodPalette(
                    surfaceTop: isDark ? Color(red: 0.078, green: 0.157, blue: 0.125) : Color(red: 0.910, green: 0.965, blue: 0.937),
                    surfaceBottom: isDark ? Color(red: 0.055, green: 0.114, blue: 0.086) : Color(red: 0.843, green: 0.937, blue: 0.894),
                    accent: isDark ? Color(red: 0.180, green: 0.741, blue: 0.569) : Color(red: 0.078, green: 0.451, blue: 0.341),
                    filledAccent: isDark ? Color(red: 0.102, green: 0.518, blue: 0.373) : Color(red: 0.078, green: 0.451, blue: 0.341),
                    secondaryButtonBg: isDark ? Color.white.opacity(0.12) : Color(red: 0.078, green: 0.451, blue: 0.341).opacity(0.13)
                )
            case .fire:
                return WidgetMoodPalette(
                    surfaceTop: isDark ? Color(red: 0.188, green: 0.129, blue: 0.086) : Color(red: 1.000, green: 0.945, blue: 0.878),
                    surfaceBottom: isDark ? Color(red: 0.141, green: 0.090, blue: 0.059) : Color(red: 0.992, green: 0.894, blue: 0.788),
                    accent: isDark ? Color(red: 0.961, green: 0.616, blue: 0.243) : Color(red: 0.671, green: 0.298, blue: 0.020),
                    filledAccent: isDark ? Color(red: 0.722, green: 0.322, blue: 0.039) : Color(red: 0.671, green: 0.298, blue: 0.020),
                    secondaryButtonBg: isDark ? Color.white.opacity(0.12) : Color(red: 0.671, green: 0.298, blue: 0.020).opacity(0.13)
                )
            case .legend:
                return WidgetMoodPalette(
                    surfaceTop: isDark ? Color(red: 0.169, green: 0.141, blue: 0.078) : Color(red: 1.000, green: 0.973, blue: 0.898),
                    surfaceBottom: isDark ? Color(red: 0.122, green: 0.098, blue: 0.051) : Color(red: 0.988, green: 0.933, blue: 0.796),
                    accent: isDark ? Color(red: 0.957, green: 0.725, blue: 0.259) : Color(red: 0.620, green: 0.388, blue: 0.000),
                    filledAccent: isDark ? Color(red: 0.722, green: 0.455, blue: 0.043) : Color(red: 0.620, green: 0.388, blue: 0.000),
                    secondaryButtonBg: isDark ? Color.white.opacity(0.12) : Color(red: 0.620, green: 0.388, blue: 0.000).opacity(0.13)
                )
            }
        }
    }
}

// MARK: - Widget Entry View

struct NornirDailyCompanionWidgetView: View {
    @Environment(\.widgetFamily) private var family
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.widgetRenderingMode) private var renderingMode

    let entry: NornirWidgetEntry

    private var palette: WidgetMoodPalette {
        WidgetMoodPalette.forKind(entry.state.kind, scheme: colorScheme)
    }

    var body: some View {
        Group {
            switch family {
            case .systemSmall:
                smallBody
            default:
                mediumBody
            }
        }
        .widgetURL(entry.state.deepLinkURL)
        .containerBackground(for: .widget) {
            if renderingMode == .fullColor {
                LinearGradient(
                    colors: [palette.surfaceTop, palette.surfaceBottom],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            } else {
                Color.clear
            }
        }
    }

    // MARK: - Small Widget (2×2)

    @ViewBuilder
    private var smallBody: some View {
        let snap = entry.state.snapshot
        switch entry.state.kind {
        case .workoutResting(let restEnd):
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 4) {
                    Text(shortExerciseTitle(snap))
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                    Spacer(minLength: 2)
                    Text("\(snap.completedPlannedSets)/\(max(1, snap.totalPlannedSets))组")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(palette.accent)
                        .monospacedDigit()
                }

                HStack(alignment: .center, spacing: 4) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("组间休息")
                            .font(.system(size: 10, weight: .medium))
                            .foregroundStyle(.secondary)
                        Text(timerInterval: entry.date...restEnd, countsDown: true)
                            .font(.system(size: 26, weight: .bold, design: .rounded))
                            .foregroundStyle(palette.accent)
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }
                    Spacer(minLength: 2)
                    Button(intent: WidgetSkipRestIntent(sessionId: snap.sessionId)) {
                        Image(systemName: "forward.end.fill")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(palette.accent)
                            .frame(width: 30, height: 30)
                            .background(palette.secondaryButtonBg, in: Circle())
                    }
                    .buttonStyle(.plain)
                }

                Spacer(minLength: 0)

                HStack(spacing: 6) {
                    smallWorkoutPrimaryAction(snap: snap)
                    Button(intent: WidgetExtendRestIntent(addedSeconds: 30, sessionId: snap.sessionId)) {
                        Text("+30s")
                            .font(.caption.weight(.bold))
                            .monospacedDigit()
                            .foregroundStyle(palette.accent)
                            .frame(maxWidth: .infinity, minHeight: 32)
                            .background(palette.secondaryButtonBg, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }

        case .workoutActive:
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 4) {
                    Text(shortExerciseTitle(snap))
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                    Spacer(minLength: 2)
                    Text("\(snap.completedPlannedSets)/\(max(1, snap.totalPlannedSets))组")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(palette.accent)
                        .monospacedDigit()
                }

                if let cur = snap.currentExercise {
                    Text(cur.formattedTarget)
                        .font(.system(size: 20, weight: .bold, design: .rounded))
                        .foregroundStyle(.primary)
                        .monospacedDigit()
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                }

                progressBar(done: snap.completedPlannedSets, total: snap.totalPlannedSets)

                Spacer(minLength: 0)

                HStack(spacing: 6) {
                    smallWorkoutPrimaryAction(snap: snap)
                    Button(intent: WidgetExtendRestIntent(addedSeconds: 30, sessionId: snap.sessionId)) {
                        Text("+30s")
                            .font(.caption.weight(.bold))
                            .monospacedDigit()
                            .foregroundStyle(palette.accent)
                            .frame(maxWidth: .infinity, minHeight: 32)
                            .background(palette.secondaryButtonBg, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }

        case .mealtimeNudge(let nudge):
            VStack(spacing: 4) {
                mascotView(pose: .hungry, size: 64)
                Text(nudge.slot.cuteHeadline)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.primary)
                    .lineLimit(1)
                Text(nudge.isLearned ? "平时约 \(nudge.formattedTypicalTime)" : "参考 \(nudge.formattedTypicalTime)")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
                Spacer(minLength: 0)
                Text("去记\(nudge.slot.rawValue)")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 28)
                    .background(palette.filledAccent, in: Capsule())
            }
            .frame(maxWidth: .infinity)

        case .workoutPlanned:
            VStack(spacing: 5) {
                mascotView(pose: .workout, size: 58)
                Text(snap.planTitle.isEmpty ? "今日训练计划" : snap.planTitle)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.primary)
                    .lineLimit(1)
                plannedWorkoutDetails(snap)
                Spacer(minLength: 0)
                plannedWorkoutAction(snap)
            }
            .frame(maxWidth: .infinity)

        case .workoutCompleted:
            VStack(spacing: 4) {
                mascotView(pose: entry.state.pose, size: 64)
                Text("今日已打卡")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.primary)
                    .lineLimit(1)
                Text("已练 \(snap.todayCompletedSets) 组 · 累计 \(snap.totalTrainingDays) 天")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(palette.accent)
                    .monospacedDigit()
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity)

        case .restDay:
            VStack(spacing: 4) {
                mascotView(pose: .rest, size: 64)
                Text("今日休息日")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(.primary)
                Text("累计锻炼 \(snap.totalTrainingDays) 天")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(palette.accent)
                    .monospacedDigit()
            }
            .frame(maxWidth: .infinity)

        case .streakShowcase(let tier):
            VStack(spacing: 4) {
                mascotView(pose: tier.pose, size: 62)
                HStack(alignment: .firstTextBaseline, spacing: 3) {
                    Text("\(snap.totalTrainingDays)")
                        .font(.system(size: 26, weight: .bold, design: .rounded))
                        .foregroundStyle(palette.accent)
                        .monospacedDigit()
                    Text("天")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(.secondary)
                }
                Text(snap.totalTrainingDays == 0 ? "从今天开始" : tier.badgeText)
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity)
        }
    }

    @ViewBuilder
    private func smallWorkoutPrimaryAction(snap: NornirWidgetSnapshot) -> some View {
        if snap.allPlannedSetsCompleted {
            Link(destination: URL(string: "nornir://train/active")!) {
                Text("结束")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 32)
                    .background(palette.filledAccent, in: Capsule())
            }
        } else if snap.canQuickAddStrengthSet {
            Button(intent: WidgetCompleteNextSetIntent(sessionId: snap.sessionId)) {
                Text("+1组")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 32)
                    .background(palette.filledAccent, in: Capsule())
            }
            .buttonStyle(.plain)
        } else {
            Link(destination: URL(string: "nornir://train/active")!) {
                Text("继续")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 32)
                    .background(palette.filledAccent, in: Capsule())
            }
        }
    }

    // MARK: - Medium Widget (4×2 — Interactive Companion Card)

    @ViewBuilder
    private var mediumBody: some View {
        let snap = entry.state.snapshot
        switch entry.state.kind {
        case .workoutResting(let restEnd):
            VStack(spacing: 10) {
                HStack(spacing: 12) {
                    mascotView(pose: .rest, size: 68)
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Text(snap.currentExercise?.equipmentName ?? snap.planTitle)
                                .font(.subheadline.weight(.bold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            Spacer(minLength: 4)
                            Text("\(snap.completedPlannedSets)/\(max(1, snap.totalPlannedSets)) 组")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(palette.accent)
                                .monospacedDigit()
                        }
                        HStack(alignment: .lastTextBaseline, spacing: 8) {
                            Text(timerInterval: entry.date...restEnd, countsDown: true)
                                .font(.system(size: 28, weight: .bold, design: .rounded))
                                .foregroundStyle(palette.accent)
                                .monospacedDigit()
                                .lineLimit(1)
                            Text("组间休息中")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                        progressBar(done: snap.completedPlannedSets, total: snap.totalPlannedSets)
                    }
                }

                HStack(spacing: 8) {
                    mediumWorkoutPrimaryButton(snap: snap)
                    Button(intent: WidgetExtendRestIntent(addedSeconds: 30, sessionId: snap.sessionId)) {
                        Text("+30秒")
                            .font(.caption.weight(.bold))
                            .monospacedDigit()
                            .foregroundStyle(palette.accent)
                            .frame(maxWidth: .infinity, minHeight: 34)
                            .background(palette.secondaryButtonBg, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    Button(intent: WidgetSkipRestIntent(sessionId: snap.sessionId)) {
                        Text("跳过休息")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.primary)
                            .frame(maxWidth: .infinity, minHeight: 34)
                            .background(palette.secondaryButtonBg, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }

        case .workoutActive:
            VStack(spacing: 10) {
                HStack(spacing: 12) {
                    mascotView(pose: .workout, size: 68)
                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Text(snap.planTitle.isEmpty ? "训练进行中" : snap.planTitle)
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(palette.accent)
                                .lineLimit(1)
                            Spacer(minLength: 4)
                            Text("\(snap.completedPlannedSets)/\(max(1, snap.totalPlannedSets)) 组")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(palette.accent)
                                .monospacedDigit()
                        }
                        if let cur = snap.currentExercise {
                            Text(snap.allPlannedSetsCompleted ? "计划组数全部完成！" : "\(cur.equipmentName) · \(cur.formattedTarget)")
                                .font(.subheadline.weight(.bold))
                                .foregroundStyle(.primary)
                                .monospacedDigit()
                                .lineLimit(1)
                        }
                        progressBar(done: snap.completedPlannedSets, total: snap.totalPlannedSets)
                    }
                }

                HStack(spacing: 8) {
                    mediumWorkoutPrimaryButton(snap: snap)
                    Button(intent: WidgetExtendRestIntent(addedSeconds: 30, sessionId: snap.sessionId)) {
                        Label("+30秒休息", systemImage: "timer")
                            .font(.caption.weight(.bold))
                            .monospacedDigit()
                            .foregroundStyle(palette.accent)
                            .frame(maxWidth: .infinity, minHeight: 34)
                            .background(palette.secondaryButtonBg, in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }

        case .mealtimeNudge(let nudge):
            HStack(spacing: 14) {
                mascotView(pose: .hungry, size: 86)
                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 6) {
                        Text(nudge.slot.cuteHeadline)
                            .font(.headline.weight(.bold))
                            .foregroundStyle(.primary)
                            .lineLimit(1)
                        Spacer(minLength: 2)
                        Text(nudge.isLearned ? "常在 \(nudge.formattedTypicalTime)" : nudge.formattedTypicalTime)
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(palette.accent)
                            .monospacedDigit()
                            .padding(.horizontal, 7)
                            .padding(.vertical, 3)
                            .background(palette.secondaryButtonBg, in: Capsule())
                    }

                    Text(nudge.slot.cutePrompt)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)

                    let remainingKcal = max(0, snap.dailyCalorieGoal - snap.todayCalories)
                    Text("今日还可摄入 \(remainingKcal.formatted()) kcal")
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(.secondary)
                        .monospacedDigit()

                    Spacer(minLength: 0)

                    HStack(spacing: 8) {
                        Link(destination: URL(string: "nornir://meals")!) {
                            Label("记\(nudge.slot.rawValue)", systemImage: "camera.fill")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(.white)
                                .frame(maxWidth: .infinity, minHeight: 32)
                                .background(palette.filledAccent, in: Capsule())
                        }
                    }
                }
            }

        case .workoutPlanned:
            HStack(spacing: 14) {
                mascotView(pose: .workout, size: 84)
                VStack(alignment: .leading, spacing: 5) {
                    Text("今日训练计划")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(palette.accent)
                    Text(snap.planTitle.isEmpty ? "准备开练" : snap.planTitle)
                        .font(.headline.weight(.bold))
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                    plannedWorkoutDetails(snap)
                    Spacer(minLength: 0)
                    HStack(spacing: 8) {
                        plannedWorkoutAction(snap)
                        if snap.workoutMode != .chooseSession {
                            Link(destination: entry.state.deepLinkURL) {
                                Text("查看")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(palette.accent)
                                    .padding(.horizontal, 14)
                                    .frame(minHeight: 32)
                                    .background(palette.secondaryButtonBg, in: Capsule())
                            }
                        }
                    }
                }
            }

        case .workoutCompleted:
            HStack(spacing: 14) {
                mascotView(pose: entry.state.pose, size: 86)
                VStack(alignment: .leading, spacing: 6) {
                    Text("今日训练已完成")
                        .font(.headline.weight(.bold))
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                    Text("完成 \(snap.todayCompletedSets) 组 · 容量 \(snap.todayTotalVolumeKg.formatted()) kg")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                    weekDotsStrip(mask: snap.trainedWeekdaysMask)
                    Spacer(minLength: 0)
                    HStack(spacing: 8) {
                        Text("累计锻炼 \(snap.totalTrainingDays) 天")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(palette.accent)
                            .monospacedDigit()
                        Spacer()
                        Text(snap.milestoneTier.badgeText)
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(palette.accent)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(palette.secondaryButtonBg, in: Capsule())
                    }
                }
            }

        case .restDay:
            HStack(spacing: 14) {
                mascotView(pose: .rest, size: 86)
                VStack(alignment: .leading, spacing: 6) {
                    Text("今天是休息日")
                        .font(.headline.weight(.bold))
                        .foregroundStyle(.primary)
                    Text("好好补充蛋白和睡眠，肌肉正在偷偷变强～")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                    Spacer(minLength: 0)
                    HStack {
                        Text("累计锻炼 \(snap.totalTrainingDays) 天 · 本周 \(snap.trainedDaysThisWeek) 天")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(palette.accent)
                            .monospacedDigit()
                    }
                }
            }

        case .streakShowcase(let tier):
            HStack(spacing: 14) {
                mascotView(pose: tier.pose, size: 88)
                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 6) {
                        Text(tier.badgeText)
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(palette.accent)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(palette.secondaryButtonBg, in: Capsule())
                        Spacer(minLength: 2)
                        if snap.currentStreakDays > 0 {
                            Text("连练 \(snap.currentStreakDays) 天")
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                        }
                    }

                    HStack(alignment: .firstTextBaseline, spacing: 4) {
                        Text("累计锻炼")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.secondary)
                        Text("\(snap.totalTrainingDays)")
                            .font(.system(size: 28, weight: .bold, design: .rounded))
                            .foregroundStyle(.primary)
                            .monospacedDigit()
                        Text("天")
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(.secondary)
                    }

                    weekDotsStrip(mask: snap.trainedWeekdaysMask)

                    if let nextTarget = tier.nextMilestoneDays {
                        let remain = max(1, nextTarget - snap.totalTrainingDays)
                        Text("再练 \(remain) 天解锁「小诺伦」下一阶造型")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    } else {
                        Text("已解锁全部北欧神冠形态，继续保持！")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func mediumWorkoutPrimaryButton(snap: NornirWidgetSnapshot) -> some View {
        if snap.allPlannedSetsCompleted {
            Link(destination: URL(string: "nornir://train/active")!) {
                Label("去结束训练", systemImage: "checkmark.circle.fill")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 34)
                    .background(palette.filledAccent, in: Capsule())
            }
        } else if snap.canQuickAddStrengthSet {
            Button(intent: WidgetCompleteNextSetIntent(sessionId: snap.sessionId)) {
                Label("+1 组", systemImage: "plus.circle.fill")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 34)
                    .background(palette.filledAccent, in: Capsule())
            }
            .buttonStyle(.plain)
        } else {
            Link(destination: URL(string: "nornir://train/active")!) {
                Label("继续训练", systemImage: "arrow.up.right")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 34)
                    .background(palette.filledAccent, in: Capsule())
            }
        }
    }

    // MARK: - Shared Reusable Subviews

    @ViewBuilder
    private func plannedWorkoutDetails(_ snap: NornirWidgetSnapshot) -> some View {
        if !snap.exercises.isEmpty {
            Text("\(snap.exercises.count) 个动作 · \(snap.totalPlannedSets) 组")
                .font(family == .systemSmall ? .caption2 : .caption)
                .foregroundStyle(.secondary)
                .monospacedDigit()
        }
    }

    @ViewBuilder
    private func plannedWorkoutAction(_ snap: NornirWidgetSnapshot) -> some View {
        let choose = snap.workoutMode == .chooseSession
        let label = Label(choose ? "选择训练" : "开始训练", systemImage: choose ? "list.bullet" : "play.fill")
            .font(.caption.weight(.bold))
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity, minHeight: family == .systemSmall ? 30 : 32)
            .background(palette.filledAccent, in: Capsule())
        if choose {
            Link(destination: entry.state.deepLinkURL) { label }
        } else {
            Button(intent: WidgetStartPlannedWorkoutIntent(sessionId: snap.sessionId)) { label }
                .buttonStyle(.plain)
        }
    }

    private func mascotView(pose: NonoMascotPose, size: CGFloat) -> some View {
        Image(pose.assetName)
            .resizable()
            .interpolation(.high)
            .widgetAccentedRenderingMode(.fullColor)
            .scaledToFit()
            .frame(width: size, height: size)
    }

    private func progressBar(done: Int, total: Int) -> some View {
        let ratio = min(1.0, Double(done) / Double(max(1, total)))
        return GeometryReader { geo in
            ZStack(alignment: .leading) {
                Capsule().fill(palette.accent.opacity(0.16))
                Capsule().fill(palette.accent).frame(width: max(4, geo.size.width * ratio))
            }
        }
        .frame(height: 6)
    }

    private func weekDotsStrip(mask: Int) -> some View {
        let labels = ["一", "二", "三", "四", "五", "六", "日"]
        return HStack(spacing: 5) {
            ForEach(0..<7, id: \.self) { idx in
                let hit = (mask & (1 << idx)) != 0
                Text(labels[idx])
                    .font(.system(size: 9, weight: .bold))
                    .foregroundStyle(hit ? .white : .secondary)
                    .frame(width: 20, height: 20)
                    .background(hit ? palette.filledAccent : palette.secondaryButtonBg, in: Circle())
            }
        }
    }

    private func shortExerciseTitle(_ snap: NornirWidgetSnapshot) -> String {
        let raw = snap.currentExercise?.equipmentName ?? snap.planTitle
        return raw.isEmpty ? "训练中" : raw
    }
}

// MARK: - Widget Definition & Bundle

struct NornirDailyCompanionWidget: Widget {
    let kind: String = NornirWidgetStore.widgetKind

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: NornirDailyTimelineProvider()) { entry in
            NornirDailyCompanionWidgetView(entry: entry)
        }
        .configurationDisplayName("小诺伦 · 训练与饭点")
        .description("按你的日常餐点时间提醒记餐；非饭点展示今日训练进度、一键加组与延长休息，或记录累计锻炼天数。")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

@main
struct NornirWidgetsBundle: WidgetBundle {
    var body: some Widget {
        NornirDailyCompanionWidget()
    }
}
