import SwiftUI
import UIKit

enum NornirTheme {
    private static func adaptive(
        light: (CGFloat, CGFloat, CGFloat),
        dark: (CGFloat, CGFloat, CGFloat)
    ) -> Color {
        Color(uiColor: UIColor { traits in
            let c = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: c.0, green: c.1, blue: c.2, alpha: 1.0)
        })
    }

    // Module signature accents (restrained, Nordic-inspired; adaptive Light Mode WCAG AA >= 4.5:1 contrast)
    static let trainAccent = adaptive(
        light: (0.08, 0.45, 0.34), // #147357 — 5.7:1 on white, 4.5:1 on light glass
        dark:  (0.18, 0.74, 0.57)  // luminous Nordic emerald on dark surfaces
    )
    /// WCAG AA accessible fills (>= 4.5:1) for white-text primary buttons, active chips, and selected date circles.
    static let trainFilledAccent = adaptive(
        light: (0.08, 0.45, 0.34),  // #147357 — 5.7:1 with white
        dark:  (0.102, 0.518, 0.373) // #1A845F — 4.6:1 with white
    )
    static let mealsAccent = adaptive(
        light: (0.67, 0.30, 0.02), // #AB4C05 — 5.5:1 on white, 4.5:1 on tinted glass
        dark:  (0.95, 0.60, 0.24)  // warm amber glow on dark surfaces
    )
    static let mealsFilledAccent = adaptive(
        light: (0.76, 0.30, 0.01),   // Burnt orange for white button labels
        dark:  (0.722, 0.322, 0.039) // #B8520A — 4.9:1 with white
    )
    static let spendAccent = adaptive(
        light: (0.22, 0.33, 0.76), // #3854C2 — 6.6:1 on white, 4.7:1 on tinted glass
        dark:  (0.42, 0.54, 0.96)  // bright slate indigo on dark surfaces
    )
    static let spendFilledAccent = adaptive(
        light: (0.22, 0.33, 0.76),   // #3854C2 — 6.6:1 with white
        dark:  (0.322, 0.420, 0.851) // #526BD9 — 4.6:1 with white
    )
    /// Higher-contrast secondary label for key metric captions (#6E6E73 in Light = 5.07:1 on white).
    static let secondaryLabel = Color(uiColor: UIColor { traits in
        traits.userInterfaceStyle == .dark
            ? UIColor.secondaryLabel
            : UIColor(red: 0.431, green: 0.431, blue: 0.451, alpha: 1.0)
    })

    // Macro tints
    static let proteinColor = Color.teal
    static let carbsColor = Color.blue
    static let fatColor = Color.orange

    static func dashboardBackground(_ tab: NornirTab) -> some View {
        LinearGradient(
            colors: [tab.tint.opacity(0.08), .clear],
            startPoint: .top, endPoint: .bottom
        )
        .background(Color(.systemBackground))
        .ignoresSafeArea()
    }

    // Spacing grid (8pt baseline)
    static let spacingXS: CGFloat = 6
    static let spacingSM: CGFloat = 10
    static let spacingMD: CGFloat = 16
    static let spacingLG: CGFloat = 22

    // Continuous corner radii
    static let cardRadius: CGFloat = 20
    static let controlRadius: CGFloat = 14

    static func categoryColor(for token: String) -> Color {
        switch token.lowercased() {
        case "coral", "red": return Color(red: 0.90, green: 0.36, blue: 0.34)
        case "teal": return Color(red: 0.14, green: 0.65, blue: 0.64)
        case "indigo", "blue": return Color(red: 0.33, green: 0.44, blue: 0.88)
        case "amber", "orange": return Color(red: 0.92, green: 0.57, blue: 0.16)
        case "purple": return Color(red: 0.58, green: 0.38, blue: 0.86)
        case "mint", "green": return Color(red: 0.18, green: 0.70, blue: 0.50)
        case "sky": return Color(red: 0.18, green: 0.58, blue: 0.90)
        default: return trainAccent
        }
    }
}

struct NornirDashboardToolbar: ToolbarContent {
    let title: String
    let shortcut: String
    let onShortcut: () -> Void
    let onOpenAssistant: () -> Void
    let onOpenSettings: () -> Void

    var body: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            Text(title)
                .font(.largeTitle.bold())
                .lineLimit(1)
                .minimumScaleFactor(0.75)
                .fixedSize()
                .accessibilityAddTraits(.isHeader)
        }
        .sharedBackgroundVisibility(.hidden)

        ToolbarItem(placement: .topBarTrailing) {
            Button(action: onShortcut) {
                Text(shortcut)
                    .font(.subheadline.weight(.semibold))
                    .padding(.horizontal, 4)
            }
            .tint(.primary)
        }
        ToolbarSpacer(.fixed, placement: .topBarTrailing)
        ToolbarItemGroup(placement: .topBarTrailing) {
            Button(action: onOpenAssistant) {
                Image(systemName: "sparkles")
            }
            .tint(.primary)
            .accessibilityLabel("打开 AI 助手")
            Button(action: onOpenSettings) {
                Image(systemName: "gearshape")
            }
            .tint(.primary)
            .accessibilityLabel("设置")
        }
    }
}

struct NornirPeriodHeader: View {
    let tab: NornirTab
    let date: Date
    let actionTitle: String
    let onCalendar: () -> Void
    let onAction: () -> Void
    let onReset: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onCalendar) {
                HStack(spacing: 6) {
                    Image(systemName: "calendar")
                    Text(DayKeyFormatter.monthTitle(for: date)).monospacedDigit()
                    Image(systemName: "chevron.down").font(.caption2.bold())
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .foregroundStyle(NornirTheme.secondaryLabel)

            if !Calendar.current.isDate(date, equalTo: Date(), toGranularity: tab == .spend ? .month : .day) {
                Button(action: onReset) {
                    Text(tab == .spend ? L10n.t("回到本月") : L10n.t("今天"))
                        .font(.caption.weight(.semibold))
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Rectangle())
                }
            }
            Spacer(minLength: 0)
            Button(action: onAction) {
                HStack(spacing: 4) {
                    Text(actionTitle)
                    Image(systemName: "chevron.right").font(.caption2.bold())
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
        }
        .font(.subheadline.weight(.semibold))
        .foregroundStyle(tab.tint)
        .lineLimit(1)
        .minimumScaleFactor(0.75)
        .buttonStyle(.plain)
        .padding(.horizontal, 6)
    }
}

struct NornirWeekStrip<Status: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let tab: NornirTab
    @Binding var selection: Date
    @ViewBuilder let status: (Date) -> Status

    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(DayKeyFormatter.weekDates(for: selection).enumerated()), id: \.offset) { index, date in
                let selected = Calendar.current.isDate(date, inSameDayAs: selection)
                let today = Calendar.current.isDateInToday(date)
                Button {
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) { selection = date }
                } label: {
                    VStack(spacing: 4) {
                        Text(DayKeyFormatter.weekdayShortLabel(for: index + 1))
                            .font(.caption.weight(.medium))
                            .foregroundStyle(selected ? tab.tint : NornirTheme.secondaryLabel)
                        Text("\(Calendar.current.component(.day, from: date))")
                            .font(.headline)
                            .monospacedDigit()
                            .foregroundStyle(selected ? .white : (today ? tab.tint : .primary))
                            .frame(width: 38, height: 38)
                            .background {
                                if selected {
                                    Circle().fill(tab.filledTint)
                                } else if today {
                                    Circle().strokeBorder(tab.tint, lineWidth: 1.5)
                                }
                            }
                        status(date).frame(height: 15)
                    }
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .frame(maxWidth: .infinity)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .gesture(
            DragGesture(minimumDistance: 30).onEnded { value in
                guard abs(value.translation.width) > 40 else { return }
                let delta = value.translation.width < 0 ? 7 : -7
                if let date = Calendar.current.date(byAdding: .day, value: delta, to: selection) {
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) { selection = date }
                }
            }
        )
        .sensoryFeedback(.selection, trigger: selection)
    }
}

struct NornirHeroArt: View {
    let tab: NornirTab

    init(_ tab: NornirTab) {
        self.tab = tab
    }

    var body: some View {
        Image(decorative: "nornir_\(tab.rawValue)")
            .resizable()
            .interpolation(.high)
            .scaledToFit()
            .background(alignment: .bottom) {
                if tab != .meals {
                    Ellipse()
                        .fill(tab.tint.opacity(0.18))
                        .frame(width: 154, height: 9)
                        .blur(radius: 7)
                }
            }
            .accessibilityHidden(true)
    }
}

enum NornirMotion {
    static func standard(reduceMotion: Bool) -> Animation {
        reduceMotion
            ? .easeInOut(duration: 0.18)
            : .spring(response: 0.35, dampingFraction: 1.0)
    }

    static func snappy(reduceMotion: Bool) -> Animation {
        reduceMotion
            ? .easeInOut(duration: 0.15)
            : .spring(response: 0.28, dampingFraction: 0.92)
    }

    static func celebrate(reduceMotion: Bool) -> Animation {
        reduceMotion
            ? .easeInOut(duration: 0.20)
            : .spring(response: 0.38, dampingFraction: 0.80)
    }
}

/// Content surface container adhering strictly to the iOS 26 layering rule:
/// content cards stay clean & opaque/grouped — Liquid Glass is reserved for floating chrome.
struct NornirCard<Content: View>: View {
    let padding: CGFloat
    @ViewBuilder let content: () -> Content

    init(padding: CGFloat = NornirTheme.spacingMD, @ViewBuilder content: @escaping () -> Content) {
        self.padding = padding
        self.content = content
    }

    var body: some View {
        content()
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                Color(.secondarySystemGroupedBackground),
                in: RoundedRectangle(cornerRadius: NornirTheme.cardRadius, style: .continuous)
            )
    }
}

struct NornirEmptyState: View {
    let symbol: String
    let tint: Color
    let title: String
    let subtitle: String
    var actionTitle: String? = nil
    var action: (() -> Void)? = nil

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: symbol)
                .font(.system(size: 32, weight: .medium))
                .foregroundStyle(tint)
                .frame(width: 56, height: 56)
                .background(tint.opacity(0.12), in: Circle())

            VStack(spacing: 4) {
                Text(title)
                    .font(.headline)
                    .foregroundStyle(.primary)
                Text(subtitle)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let actionTitle, let action {
                Button(actionTitle, action: action)
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.capsule)
                    .tint(tint)
                    .padding(.top, 4)
            }
        }
        .padding(.vertical, 20)
        .padding(.horizontal, 18)
        .frame(maxWidth: .infinity)
        .background(
            Color(.secondarySystemGroupedBackground),
            in: RoundedRectangle(cornerRadius: NornirTheme.cardRadius, style: .continuous)
        )
    }
}

/// Apple Settings-style colored rounded-square icon badge (30x30pt, 8pt continuous radius).
struct NornirSettingsIconBadge: View {
    let systemName: String
    let color: Color

    var body: some View {
        Image(systemName: systemName)
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(.white)
            .frame(width: 30, height: 30)
            .background(
                color.gradient,
                in: RoundedRectangle(cornerRadius: 8, style: .continuous)
            )
            .accessibilityHidden(true)
    }
}

enum DayKeyFormatter {
    private static let calendar: Calendar = {
        var cal = Calendar.current
        cal.firstWeekday = 2 // Monday-first for cleaner fitness week rhythm
        return cal
    }()

    static func dayKey(for date: Date) -> String {
        let comps = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", comps.year ?? 2026, comps.month ?? 1, comps.day ?? 1)
    }

    static func date(from dayKey: String) -> Date? {
        let parts = dayKey.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        var comps = DateComponents()
        comps.year = parts[0]
        comps.month = parts[1]
        comps.day = parts[2]
        return calendar.date(from: comps)
    }

    static func startOfDay(_ date: Date) -> Date {
        calendar.startOfDay(for: date)
    }

    static func monthTitle(for date: Date) -> String {
        let lang = L10n.currentLanguage
        let fmt = DateFormatter()
        fmt.locale = lang.locale
        switch lang {
        case .en, .system:
            fmt.dateFormat = "MMM yyyy"
        default:
            fmt.dateFormat = "yyyy年M月"
        }
        return fmt.string(from: date)
    }

    static func shortDateTitle(for date: Date) -> String {
        if calendar.isDateInToday(date) { return L10n.t("今天") }
        if calendar.isDateInYesterday(date) { return L10n.t("昨天") }
        let lang = L10n.currentLanguage
        let fmt = DateFormatter()
        fmt.locale = lang.locale
        switch lang {
        case .en, .system:
            fmt.dateFormat = "EEE, MMM d"
        case .ja:
            fmt.dateFormat = "M月d日(EEE)"
        default:
            fmt.dateFormat = "M月d日 EEEE"
        }
        return fmt.string(from: date)
    }

    static func timeString(for date: Date) -> String {
        let fmt = DateFormatter()
        fmt.dateFormat = "HH:mm"
        return fmt.string(from: date)
    }

    /// ISO weekday: Monday = 1 ... Sunday = 7
    static func isoWeekday(for date: Date) -> Int {
        ((calendar.component(.weekday, from: date) + 5) % 7) + 1
    }

    static func weekStartDate(for date: Date) -> Date {
        let dayStart = calendar.startOfDay(for: date)
        let offset = isoWeekday(for: dayStart) - 1
        return calendar.date(byAdding: .day, value: -offset, to: dayStart) ?? dayStart
    }

    static func weekStartKey(for date: Date) -> String {
        dayKey(for: weekStartDate(for: date))
    }

    static func weekDates(for date: Date) -> [Date] {
        let start = weekStartDate(for: date)
        return (0..<7).compactMap { calendar.date(byAdding: .day, value: $0, to: start) }
    }

    static func weekRangeLabel(for date: Date) -> String {
        let start = weekStartDate(for: date)
        let end = calendar.date(byAdding: .day, value: 6, to: start) ?? start
        let fmt = DateFormatter()
        fmt.dateFormat = "MM.dd"
        return "\(fmt.string(from: start)) – \(fmt.string(from: end))"
    }

    static func weekRangeFullLabel(for date: Date) -> String {
        let start = weekStartDate(for: date)
        let end = calendar.date(byAdding: .day, value: 6, to: start) ?? start
        return "\(monthDayLabel(for: start)) — \(monthDayLabel(for: end))"
    }

    static func monthDayLabel(for date: Date) -> String {
        let lang = L10n.currentLanguage
        let fmt = DateFormatter()
        fmt.locale = lang.locale
        switch lang {
        case .en, .system:
            fmt.dateFormat = "MMM d"
        default:
            fmt.dateFormat = "M月d日"
        }
        return fmt.string(from: date)
    }

    static func weekdayShortLabel(for isoWeekday: Int) -> String {
        let labels: [String]
        switch L10n.currentLanguage {
        case .en, .system:
            labels = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]
        case .ja:
            labels = ["月", "火", "水", "木", "金", "土", "日"]
        default:
            labels = ["一", "二", "三", "四", "五", "六", "日"]
        }
        guard isoWeekday >= 1 && isoWeekday <= 7 else { return labels[0] }
        return labels[isoWeekday - 1]
    }

    static func weekdayFullLabel(for isoWeekday: Int) -> String {
        switch L10n.currentLanguage {
        case .en, .system:
            return weekdayShortLabel(for: isoWeekday)
        case .ja:
            return "\(weekdayShortLabel(for: isoWeekday))曜"
        case .zhHant:
            return "週\(weekdayShortLabel(for: isoWeekday))"
        case .zhHans:
            return "周\(weekdayShortLabel(for: isoWeekday))"
        }
    }

    static func formatDurationMMSS(_ seconds: Int) -> String {
        let clamped = max(0, seconds)
        let hrs = clamped / 3600
        let mins = (clamped % 3600) / 60
        let secs = clamped % 60
        if hrs > 0 {
            return String(format: "%d:%02d:%02d", hrs, mins, secs)
        }
        return String(format: "%02d:%02d", mins, secs)
    }
}
