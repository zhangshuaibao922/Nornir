import Charts
import PhotosUI
import SwiftData
import SwiftUI

private enum SpendStatusTone {
    case loading
    case success
    case warning
    case error
}

private struct SpendStatusBannerData {
    let tone: SpendStatusTone
    let message: String
}

private struct DailySpendBarPoint: Identifiable {
    let day: Int
    let total: Double
    let isToday: Bool
    var id: Int { day }
}

struct SpendView: View {
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    @Query(sort: \ExpenseRecord.occurredAt, order: .reverse) private var allExpenses: [ExpenseRecord]

    @Binding var selectedDate: Date
    let onOpenAssistant: () -> Void
    let onOpenSettings: () -> Void
    let onOpenBudgetSettings: () -> Void

    @ScaledMetric(relativeTo: .largeTitle) private var amountSize = 51.0
    @State private var config = AIConfigStore.shared
    @State private var displayedMonth: Date = Date()
    @State private var selectedCategoryFilter: ExpenseCategory? = nil
    @State private var selectedChartDay: Int? = nil
    @State private var showMonthPicker = false
    @State private var showQuickAdd = false
    @State private var showAutomationGuide = false
    @State private var showScreenshotPicker = false
    @State private var selectedScreenshotItem: PhotosPickerItem? = nil
    @State private var editingExpense: ExpenseRecord? = nil
    @State private var statusBanner: SpendStatusBannerData? = nil
    @State private var hapticSoftCount = 0
    @State private var hapticSuccessCount = 0

    private var calendar: Calendar { Calendar.current }

    private var displayedYearMonth: (year: Int, month: Int) {
        let comps = calendar.dateComponents([.year, .month], from: displayedMonth)
        return (comps.year ?? 2026, comps.month ?? 1)
    }

    private var currentYearMonth: (year: Int, month: Int) {
        let comps = calendar.dateComponents([.year, .month], from: Date())
        return (comps.year ?? 2026, comps.month ?? 1)
    }

    private var monthComparison: Int {
        let d = displayedYearMonth.year * 12 + displayedYearMonth.month
        let c = currentYearMonth.year * 12 + currentYearMonth.month
        if d < c { return -1 }
        if d > c { return 1 }
        return 0
    }

    private var isCurrentMonth: Bool { monthComparison == 0 }
    private var isPastMonth: Bool { monthComparison < 0 }
    private var isFutureMonth: Bool { monthComparison > 0 }

    private var daysInDisplayedMonth: Int {
        calendar.range(of: .day, in: .month, for: displayedMonth)?.count ?? 30
    }

    private var currentDayOfMonth: Int {
        max(1, min(daysInDisplayedMonth, calendar.component(.day, from: Date())))
    }

    private var defaultExpenseDateForDisplayedMonth: Date {
        if isCurrentMonth { return Date() }
        var comps = calendar.dateComponents([.year, .month], from: displayedMonth)
        comps.day = isPastMonth ? daysInDisplayedMonth : 1
        comps.hour = 12
        comps.minute = 0
        return calendar.date(from: comps) ?? displayedMonth
    }

    private var monthPrefix: String {
        String(format: "%04d-%02d-", displayedYearMonth.year, displayedYearMonth.month)
    }

    private var monthExpenses: [ExpenseRecord] {
        allExpenses.filter { $0.dayKey.hasPrefix(monthPrefix) }
    }

    private var filteredMonthExpenses: [ExpenseRecord] {
        guard let filter = selectedCategoryFilter else { return monthExpenses }
        return monthExpenses.filter { $0.category == filter }
    }

    private var totalSpent: Double {
        monthExpenses.filter { !$0.isIncome }.reduce(0) { $0 + $1.amount }
    }

    private var totalIncome: Double {
        monthExpenses.filter { $0.isIncome }.reduce(0) { $0 + $1.amount }
    }

    private var dailySpendPoints: [DailySpendBarPoint] {
        var bucket = [Int: Double]()
        for item in monthExpenses where !item.isIncome {
            let dayPart = item.dayKey.split(separator: "-").last.flatMap { Int($0) }
            if let d = dayPart {
                bucket[d, default: 0] += item.amount
            }
        }
        return (1...daysInDisplayedMonth).map { day in
            DailySpendBarPoint(
                day: day,
                total: bucket[day] ?? 0,
                isToday: isCurrentMonth && day == currentDayOfMonth
            )
        }
    }

    private var availableFilterCategories: [ExpenseCategory] {
        var set = Set<ExpenseCategory>()
        for item in monthExpenses { set.insert(item.category) }
        return ExpenseCategory.allCases.filter { set.contains($0) }
    }

    private var groupedByDay: [(dayKey: String, date: Date, items: [ExpenseRecord], daySpent: Double)] {
        var order: [String] = []
        var bucket: [String: [ExpenseRecord]] = [:]
        for item in filteredMonthExpenses {
            if bucket[item.dayKey] == nil { order.append(item.dayKey) }
            bucket[item.dayKey, default: []].append(item)
        }
        return order.compactMap { key in
            guard let items = bucket[key], let first = items.first else { return nil }
            let spent = items.filter { !$0.isIncome }.reduce(0) { $0 + $1.amount }
            return (key, first.occurredAt, items, spent)
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: NornirTheme.spacingMD) {
                    monthNavigator
                    monthDashboardCard
                    spendToolsRow
                    if let statusBanner {
                        spendStatusBannerView(statusBanner)
                    }
                    transactionsListSection
                }
                .padding(.horizontal, NornirTheme.spacingMD)
                .padding(.top, 8)
                .padding(.bottom, 36)
            }
            .background(NornirTheme.dashboardBackground(.spend))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                NornirDashboardToolbar(
                    title: NornirTab.spend.title,
                    shortcut: L10n.pick(zhHans: "截图", zhHant: "截圖", en: "Scan", ja: "読取"),
                    onShortcut: {
                        hapticSoftCount += 1
                        showScreenshotPicker = true
                    },
                    onOpenAssistant: onOpenAssistant,
                    onOpenSettings: onOpenSettings
                )
            }
            .onChange(of: displayedMonth) {
                selectedCategoryFilter = nil
                selectedChartDay = nil
            }
            .photosPicker(isPresented: $showScreenshotPicker, selection: $selectedScreenshotItem, matching: .images)
            .onChange(of: selectedScreenshotItem) { _, newItem in
                guard let newItem else { return }
                Task {
                    if let data = try? await newItem.loadTransferable(type: Data.self) {
                        await parseScreenshotData(data)
                    }
                    selectedScreenshotItem = nil
                }
            }
            .sheet(isPresented: $showQuickAdd) {
                QuickAddExpenseSheet(initialDate: defaultExpenseDateForDisplayedMonth)
            }
            .sheet(isPresented: $showAutomationGuide) {
                AutomationGuideSheet()
            }
            .sheet(isPresented: $showMonthPicker) {
                SpendMonthPickerSheet(displayedMonth: $displayedMonth)
            }
            .sheet(item: $editingExpense) { record in
                EditExpenseSheet(expense: record)
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticSoftCount)
            .sensoryFeedback(.success, trigger: hapticSuccessCount)
        }
    }

    // MARK: - Monthly dashboard

    private var monthNavigator: some View {
        let first = displayedYearMonth.month <= 6 ? 1 : 7
        var localizedCalendar = calendar
        localizedCalendar.locale = L10n.currentLanguage.locale
        let monthNames = localizedCalendar.shortMonthSymbols
        return VStack(spacing: 4) {
            NornirPeriodHeader(
                tab: .spend, date: displayedMonth, actionTitle: L10n.t("月度预算"),
                onCalendar: {
                    hapticSoftCount += 1
                    showMonthPicker = true
                },
                onAction: onOpenBudgetSettings,
                onReset: {
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) { displayedMonth = Date() }
                    hapticSoftCount += 1
                }
            )
            HStack(spacing: 0) {
                Button { shiftMonth(by: -1) } label: {
                    Image(systemName: "chevron.left")
                        .frame(width: 36, height: 48)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel("上个月")

                ForEach(first..<(first + 6), id: \.self) { month in
                    let selected = month == displayedYearMonth.month
                    let current = displayedYearMonth.year == currentYearMonth.year && month == currentYearMonth.month
                    Button { shiftMonth(by: month - displayedYearMonth.month) } label: {
                        Text(dynamicTypeSize.isAccessibilitySize ? String(month) : monthNames[month - 1])
                            .font(.subheadline.weight(.semibold))
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.55)
                            .foregroundStyle(selected ? .white : (current ? NornirTheme.spendAccent : .primary))
                            .frame(width: 38, height: 38)
                            .background {
                                if selected {
                                    Circle().fill(NornirTheme.spendFilledAccent)
                                } else if current {
                                    Circle().strokeBorder(NornirTheme.spendAccent, lineWidth: 1.5)
                                }
                            }
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel(monthNames[month - 1])
                    .accessibilityAddTraits(selected ? .isSelected : [])
                }

                Button { shiftMonth(by: 1) } label: {
                    Image(systemName: "chevron.right")
                        .frame(width: 36, height: 48)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel("下个月")
            }
            .buttonStyle(.plain)
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(NornirTheme.secondaryLabel)
            .frame(height: 76)
        }
    }

    private var monthDashboardCard: some View {
        let budget = max(100, config.monthlyBudget)
        let remaining = budget - totalSpent
        let usedRatio = totalSpent / budget
        let clampedFill = min(1.0, max(0.0, usedRatio))
        let timePaceRatio = Double(currentDayOfMonth) / Double(max(1, daysInDisplayedMonth))
        let isAheadOfPace = isCurrentMonth && totalSpent > 0 && usedRatio <= 1.0 && usedRatio > timePaceRatio + 0.05
        let isOverBudget = totalSpent > budget

        let barColor: Color = {
            if isOverBudget { return .red }
            if isAheadOfPace { return .orange }
            return NornirTheme.spendAccent
        }()

        let sym = config.currencySymbol

        let dailyAvgText: String = {
            if isFutureMonth { return "—" }
            let elapsedDays = isCurrentMonth ? currentDayOfMonth : daysInDisplayedMonth
            let avg = totalSpent / Double(max(1, elapsedDays))
            return "\(sym)\(Int(avg.rounded()).formatted())"
        }()

        let remainingDaysIncludingToday = max(1, daysInDisplayedMonth - currentDayOfMonth + 1)
        let dailySafeToSpend = max(0, remaining) / Double(remainingDaysIncludingToday)

        return VStack(spacing: 18) {
            NornirHeroArt(.spend)
                .frame(height: 200)

            VStack(spacing: 6) {
                Text(
                    isCurrentMonth
                        ? L10n.t("本月支出")
                        : L10n.pick(zhHans: "\(displayedYearMonth.month)月支出", zhHant: "\(displayedYearMonth.month)月支出", en: "Spent", ja: "\(displayedYearMonth.month)月の支出")
                )
                .font(.headline)
                .foregroundStyle(NornirTheme.secondaryLabel)

                Text("\(sym)\(totalSpent.formatted(.number.precision(.fractionLength(2))))")
                    .font(.system(size: amountSize, weight: .bold, design: .rounded))
                    .monospacedDigit()
                    .lineLimit(1)
                    .minimumScaleFactor(0.45)
                    .contentTransition(.numericText(value: totalSpent))
            }

            if totalSpent > 0 {
                VStack(alignment: .leading, spacing: 6) {
                    if let hoveredDay = selectedChartDay,
                       let pt = dailySpendPoints.first(where: { $0.day == hoveredDay }) {
                        Text("\(displayedYearMonth.month)/\(pt.day) · \(L10n.t("支出")) \(sym)\(formatMoney(pt.total))")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(NornirTheme.spendAccent)
                            .monospacedDigit()
                    }

                    Chart(dailySpendPoints) { pt in
                        BarMark(
                            x: .value("日", pt.day),
                            y: .value("支出", pt.total)
                        )
                        .foregroundStyle(
                            (selectedChartDay == pt.day || pt.isToday)
                                ? NornirTheme.spendAccent
                                : NornirTheme.spendAccent.opacity(0.72)
                        )
                        .cornerRadius(4)
                    }
                    .chartXSelection(value: $selectedChartDay)
                    .chartYAxis(.hidden)
                    .chartXAxis(.hidden)
                    .frame(height: 66)

                    HStack {
                        Text("1")
                        Spacer()
                        Text("\((daysInDisplayedMonth + 1) / 2)")
                        Spacer()
                        Text("\(daysInDisplayedMonth)")
                    }
                    .font(.caption2.weight(.medium))
                    .monospacedDigit()
                    .foregroundStyle(NornirTheme.secondaryLabel)
                }
                .padding(.top, 2)
            }

            Button {
                hapticSoftCount += 1
                showQuickAdd = true
            } label: {
                Label("记一笔", systemImage: "plus")
                    .font(.headline)
                    .frame(maxWidth: .infinity, minHeight: 30)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            .buttonBorderShape(.capsule)
            .tint(NornirTheme.spendFilledAccent)
            .padding(.horizontal, 12)

            NornirCard {
                VStack(spacing: 14) {
                    Button(action: onOpenBudgetSettings) {
                        HStack {
                            Text(isPastMonth ? L10n.pick(zhHans: "参考预算", zhHant: "參考預算", en: "Budget", ja: "参考予算") : L10n.t("月度预算"))
                            Spacer()
                            Text("\(sym)\(Int(budget).formatted())").monospacedDigit()
                            Image(systemName: "chevron.right").font(.caption.bold())
                        }
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(NornirTheme.secondaryLabel)
                    }
                    .buttonStyle(.plain)
                    HStack(spacing: 0) {
                        spendKPIColumn(
                            label: isOverBudget ? L10n.pick(zhHans: "已超支", zhHant: "已超支", en: "Over Budget", ja: "予算超過") : L10n.t("剩余预算"),
                            value: isOverBudget
                                ? "\(sym)\(Int(abs(remaining).rounded()).formatted())"
                                : "\(sym)\(Int(remaining.rounded()).formatted())",
                            valueColor: isOverBudget ? .red : .primary
                        )

                        Divider().frame(height: 28).padding(.horizontal, 8)

                        spendKPIColumn(
                            label: L10n.t("日均支出"),
                            value: dailyAvgText,
                            valueColor: .primary
                        )

                        Divider().frame(height: 28).padding(.horizontal, 8)

                        spendKPIColumn(
                            label: L10n.t("本月收入"),
                            value: "\(sym)\(Int(totalIncome.rounded()).formatted())",
                            valueColor: totalIncome > 0 ? NornirTheme.trainAccent : .secondary
                        )
                    }

                    // Budget Pace Progress Bar with Today Time-Pace Marker
                    VStack(alignment: .leading, spacing: 6) {
                        GeometryReader { geo in
                            ZStack(alignment: .leading) {
                                Capsule()
                                    .fill(NornirTheme.spendAccent.opacity(0.14))
                                    .frame(height: 7)

                                Capsule()
                                    .fill(barColor)
                                    .frame(width: geo.size.width * clampedFill, height: 7)
                                    .animation(NornirMotion.standard(reduceMotion: reduceMotion), value: clampedFill)

                                if isCurrentMonth {
                                    RoundedRectangle(cornerRadius: 1, style: .continuous)
                                        .fill(Color(.label).opacity(0.45))
                                        .frame(width: 2, height: 15)
                                        .offset(x: max(0, min(geo.size.width - 2, geo.size.width * timePaceRatio - 1)))
                                }
                            }
                            .frame(maxHeight: .infinity, alignment: .center)
                        }
                        .frame(height: 16)

                        HStack {
                            let usedPct = String(format: "%.1f%%", usedRatio * 100)
                            Text(
                                isOverBudget
                                    ? L10n.pick(zhHans: "已超预算（\(usedPct)）", zhHant: "已超預算（\(usedPct)）", en: "Over (\(usedPct))", ja: "超過 (\(usedPct))")
                                    : L10n.pick(zhHans: "预算已用 \(usedPct)", zhHant: "預算已用 \(usedPct)", en: "Used \(usedPct)", ja: "使用率 \(usedPct)")
                            )
                                .font(.caption)
                                .foregroundStyle(isOverBudget ? .red : (isAheadOfPace ? .orange : NornirTheme.secondaryLabel))
                                .monospacedDigit()

                            Spacer()

                            if isCurrentMonth {
                                if totalSpent > 0 && remaining > 0 {
                                    Text(L10n.pick(
                                        zhHans: "剩余每天可用 \(sym)\(Int(dailySafeToSpend.rounded()).formatted())",
                                        zhHant: "剩餘每天可用 \(sym)\(Int(dailySafeToSpend.rounded()).formatted())",
                                        en: "\(sym)\(Int(dailySafeToSpend.rounded()).formatted())/day left",
                                        ja: "残り1日 \(sym)\(Int(dailySafeToSpend.rounded()).formatted())"
                                    ))
                                        .font(.caption)
                                        .foregroundStyle(NornirTheme.secondaryLabel)
                                        .monospacedDigit()
                                } else {
                                    Text(L10n.pick(
                                        zhHans: "本月已过 \(String(format: "%.0f%%", timePaceRatio * 100))",
                                        zhHant: "本月已過 \(String(format: "%.0f%%", timePaceRatio * 100))",
                                        en: "\(String(format: "%.0f%%", timePaceRatio * 100)) of month",
                                        ja: "今月 \(String(format: "%.0f%%", timePaceRatio * 100)) 経過"
                                    ))
                                        .font(.caption)
                                        .foregroundStyle(NornirTheme.secondaryLabel)
                                        .monospacedDigit()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private func spendKPIColumn(label: String, value: String, valueColor: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .font(.caption2)
                .foregroundStyle(NornirTheme.secondaryLabel)
            Text(value)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(valueColor)
                .monospacedDigit()
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // MARK: - Quick tools

    private var spendToolsRow: some View {
        HStack(spacing: 12) {
            Button {
                hapticSoftCount += 1
                showScreenshotPicker = true
            } label: {
                NornirCard(padding: 14) {
                    HStack(spacing: 10) {
                        Image(systemName: "viewfinder")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(NornirTheme.spendAccent)
                            .frame(width: 32, height: 32)
                            .background(NornirTheme.spendAccent.opacity(0.12), in: RoundedRectangle(cornerRadius: 9, style: .continuous))

                        VStack(alignment: .leading, spacing: 2) {
                            Text("截图识账")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            Text("选择支付截图")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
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
                hapticSoftCount += 1
                showAutomationGuide = true
            } label: {
                NornirCard(padding: 14) {
                    HStack(spacing: 10) {
                        Image(systemName: "bolt.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(NornirTheme.spendAccent)
                            .frame(width: 32, height: 32)
                            .background(NornirTheme.spendAccent.opacity(0.12), in: RoundedRectangle(cornerRadius: 9, style: .continuous))

                        VStack(alignment: .leading, spacing: 2) {
                            Text("自动记账")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            Text("快捷指令配置")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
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

    // MARK: - Semantic Status Banner

    private func spendStatusBannerView(_ banner: SpendStatusBannerData) -> some View {
        HStack(spacing: 8) {
            switch banner.tone {
            case .loading:
                ProgressView()
                    .controlSize(.small)
            case .success:
                Image(systemName: "checkmark.circle.fill")
                    .foregroundStyle(.green)
            case .warning:
                Image(systemName: "exclamationmark.triangle.fill")
                    .foregroundStyle(.orange)
            case .error:
                Image(systemName: "xmark.circle.fill")
                    .foregroundStyle(.red)
            }

            Text(banner.message)
                .font(.footnote.weight(.medium))
                .fixedSize(horizontal: false, vertical: true)

            Spacer(minLength: 4)

            if banner.tone != .loading {
                Button {
                    withAnimation { self.statusBanner = nil }
                } label: {
                    Image(systemName: "xmark")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("关闭提示")
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    // MARK: - Section C: Transactions Feed with Clean Filter Menu

    private var transactionsListSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("账单明细")
                    .font(.headline)

                Spacer()

                if !monthExpenses.isEmpty {
                    Menu {
                        Button {
                            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                selectedCategoryFilter = nil
                            }
                        } label: {
                            Label("全部分类", systemImage: selectedCategoryFilter == nil ? "checkmark" : "square.grid.2x2")
                        }

                        Divider()

                        ForEach(availableFilterCategories) { cat in
                            Button {
                                withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                    selectedCategoryFilter = cat
                                }
                            } label: {
                                Label(cat.title, systemImage: selectedCategoryFilter == cat ? "checkmark" : cat.symbolName)
                            }
                        }
                    } label: {
                        HStack(spacing: 4) {
                            Text(selectedCategoryFilter?.title ?? L10n.t("全部"))
                                .font(.subheadline.weight(.medium))
                            Image(systemName: "chevron.down")
                                .font(.caption2.weight(.semibold))
                        }
                        .foregroundStyle(selectedCategoryFilter != nil ? NornirTheme.spendAccent : .secondary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color(.secondarySystemGroupedBackground), in: Capsule())
                    }
                }
            }
            .padding(.horizontal, 2)

            if groupedByDay.isEmpty {
                if let activeFilter = selectedCategoryFilter, !monthExpenses.isEmpty {
                    NornirCard(padding: 16) {
                        HStack {
                            Text("暂无「\(activeFilter.title)」分类记录")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                            Spacer()
                            Button("查看全部") {
                                withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                    selectedCategoryFilter = nil
                                }
                            }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(NornirTheme.spendAccent)
                            .buttonStyle(.plain)
                        }
                    }
                } else {
                    NornirCard(padding: 18) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(isCurrentMonth ? "本月暂无账单" : "\(displayedYearMonth.month)月暂无账单")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.primary)
                            Text("点上方「记一笔」、截图识账，或配置快捷指令自动记账。")
                                .font(.caption)
                                .foregroundStyle(NornirTheme.secondaryLabel)
                        }
                    }
                }
            } else {
                VStack(spacing: 14) {
                    ForEach(groupedByDay, id: \.dayKey) { group in
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text(DayKeyFormatter.shortDateTitle(for: group.date))
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                Spacer()
                                if group.daySpent > 0 {
                                    Text("\(L10n.t("支出")) \(config.currencySymbol)\(formatMoney(group.daySpent))")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .monospacedDigit()
                                }
                            }
                            .padding(.horizontal, 4)

                            NornirCard(padding: 0) {
                                VStack(spacing: 0) {
                                    ForEach(Array(group.items.enumerated()), id: \.element.id) { idx, item in
                                        expenseRow(item)
                                        if idx < group.items.count - 1 {
                                            Divider().padding(.leading, 62)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private func expenseRow(_ item: ExpenseRecord) -> some View {
        Button {
            editingExpense = item
        } label: {
            HStack(spacing: 12) {
                Image(systemName: item.category.symbolName)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(item.category.tintColor)
                    .frame(width: 36, height: 36)
                    .background(item.category.tintColor.opacity(0.14), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                VStack(alignment: .leading, spacing: 2) {
                    Text(item.merchant)
                        .font(.body.weight(.medium))
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                    HStack(spacing: 6) {
                        Text(item.category.title)
                        Text("·")
                        Text(DayKeyFormatter.timeString(for: item.occurredAt))
                            .monospacedDigit()
                    }
                    .font(.caption)
                    .foregroundStyle(.secondary)
                }

                Spacer()

                Text("\(item.isIncome ? "+" : "-")\(config.currencySymbol)\(formatMoney(item.amount))")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(item.isIncome ? NornirTheme.trainAccent : .primary)
                    .monospacedDigit()
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .frame(minHeight: 62)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button("编辑 / 改分类", systemImage: "pencil") {
                editingExpense = item
            }
            Button("删除", systemImage: "trash", role: .destructive) {
                modelContext.delete(item)
                try? modelContext.save()
            }
        }
    }

    // MARK: - Screenshot OCR Action

    private func parseScreenshotData(_ data: Data) async {
        let snap = AIConfigStore.loadSnapshotFromStorage()
        let hasConsent = AIConfigStore.hasStoredConsent(for: .expenseText, snapshot: snap)
            || AIConfigStore.hasStoredConsent(for: .mealPhoto, snapshot: snap)
        let useAI = snap.isConfigured && hasConsent
        statusBanner = SpendStatusBannerData(
            tone: .loading,
            message: useAI
                ? L10n.pick(zhHans: "正在使用 OCR + AI 精准识别支付截图…", zhHant: "正在使用 OCR + AI 精準辨識支付截圖…", en: "Analyzing screenshot with OCR + AI…", ja: "OCR + AI でスクショを解析中…")
                : L10n.pick(zhHans: "正在本地离线 OCR 识别支付截图…", zhHant: "正在本機離線 OCR 辨識支付截圖…", en: "Scanning screenshot offline…", ja: "オフライン OCR で解析中…")
        )
        let text = (try? await ExpenseParserService.recognizeText(from: data)) ?? ""
        guard let parsed = await ExpenseParserService.parsePaymentScreenshot(
            imageData: data,
            ocrText: text,
            allowRemoteAI: true
        ) else {
            statusBanner = SpendStatusBannerData(
                tone: .error,
                message: L10n.pick(zhHans: "未在图片中识别到有效金额，请换一张完整支付截图。", zhHant: "未在圖片中辨識到有效金額，請換一張完整支付截圖。", en: "No valid amount found. Try a full payment screenshot.", ja: "金額を読み取れませんでした。決済画面全体が写った画像をお試しください。")
            )
            return
        }
        let (record, isDup) = ExpenseParserService.saveParsedExpense(parsed, in: modelContext)
        hapticSuccessCount += 1
        let sym = config.currencySymbol
        let signedAmt = "\(record.isIncome ? "+" : "-")\(sym)\(formatMoney(record.amount))"
        statusBanner = isDup
            ? SpendStatusBannerData(
                tone: .warning,
                message: L10n.pick(zhHans: "检测到 5 分钟内重复交易，已跳过：\(record.merchant)", zhHant: "偵測到 5 分鐘內重複交易，已略過：\(record.merchant)", en: "Duplicate skipped: \(record.merchant)", ja: "重複のためスキップ: \(record.merchant)")
            )
            : SpendStatusBannerData(
                tone: .success,
                message: L10n.pick(zhHans: "截屏识别成功：\(record.merchant) \(signedAmt)（\(record.category.title)）", zhHant: "截圖辨識成功：\(record.merchant) \(signedAmt)（\(record.category.title)）", en: "Logged: \(record.merchant) \(signedAmt) (\(record.category.title))", ja: "記録完了: \(record.merchant) \(signedAmt)（\(record.category.title)）")
            )
    }

    private func shiftMonth(by offset: Int) {
        if let shifted = calendar.date(byAdding: .month, value: offset, to: displayedMonth) {
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                displayedMonth = shifted
            }
            hapticSoftCount += 1
        }
    }

    private func formatMoney(_ value: Double) -> String {
        String(format: "%.2f", value)
    }
}

private struct SpendMonthPickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var displayedMonth: Date

    @State private var selectedYear: Int = 2026
    @State private var selectedMonth: Int = 12

    private var years: [Int] {
        let cur = Calendar.current.component(.year, from: Date())
        return Array((cur - 4)...(cur + 1))
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                HStack(spacing: 0) {
                    Picker("年份", selection: $selectedYear) {
                        ForEach(years, id: \.self) { yr in
                            Text("\(yr)年").tag(yr)
                        }
                    }
                    .pickerStyle(.wheel)

                    Picker("月份", selection: $selectedMonth) {
                        ForEach(1...12, id: \.self) { mo in
                            Text("\(mo)月").tag(mo)
                        }
                    }
                    .pickerStyle(.wheel)
                }
                .padding(.horizontal, 16)

                Spacer(minLength: 0)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("选择账单月份")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("回到本月") {
                        displayedMonth = Date()
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("确定") {
                        var comps = DateComponents()
                        comps.year = selectedYear
                        comps.month = selectedMonth
                        comps.day = 1
                        if let date = Calendar.current.date(from: comps) {
                            displayedMonth = date
                        }
                        dismiss()
                    }
                }
            }
            .onAppear {
                let comps = Calendar.current.dateComponents([.year, .month], from: displayedMonth)
                selectedYear = comps.year ?? 2026
                selectedMonth = comps.month ?? 1
            }
        }
        .presentationDetents([.height(300)])
        .presentationDragIndicator(.visible)
    }
}
