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

struct SpendView: View {
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Query(sort: \ExpenseRecord.occurredAt, order: .reverse) private var allExpenses: [ExpenseRecord]

    @Binding var selectedDate: Date
    let onOpenAssistant: () -> Void
    let onOpenSettings: () -> Void

    @State private var config = AIConfigStore.shared
    @State private var displayedMonth: Date = Date()
    @State private var selectedCategoryFilter: ExpenseCategory? = nil
    @State private var showQuickAdd = false
    @State private var showAutomationGuide = false
    @State private var showScreenshotPicker = false
    @State private var selectedScreenshotItem: PhotosPickerItem? = nil
    @State private var editingExpense: ExpenseRecord? = nil
    @State private var statusBanner: SpendStatusBannerData? = nil
    @State private var hapticCount = 0

    private var monthPrefix: String {
        let comps = Calendar.current.dateComponents([.year, .month], from: displayedMonth)
        return String(format: "%04d-%02d-", comps.year ?? 2026, comps.month ?? 1)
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

    private var categoryBreakdown: [(category: ExpenseCategory, total: Double)] {
        var map: [ExpenseCategory: Double] = [:]
        for item in monthExpenses where !item.isIncome {
            map[item.category, default: 0] += item.amount
        }
        return map
            .map { ($0.key, $0.value) }
            .sorted { $0.total > $1.total }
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
            ZStack(alignment: .bottomTrailing) {
                ScrollView {
                    VStack(spacing: NornirTheme.spacingMD) {
                        if let statusBanner {
                            spendStatusBannerView(statusBanner)
                        }

                        monthSummaryCard
                        if !categoryBreakdown.isEmpty {
                            categoryFilterStrip
                        }
                        transactionsListSection
                    }
                    .padding(.horizontal, NornirTheme.spacingMD)
                    .padding(.top, 8)
                    .padding(.bottom, 128)
                }
                .background(Color(.systemGroupedBackground))

                // Floating Liquid Glass action bar
                GlassEffectContainer(spacing: 10) {
                    HStack(spacing: 10) {
                        Button {
                            showScreenshotPicker = true
                        } label: {
                            Image(systemName: "viewfinder")
                                .font(.headline)
                                .foregroundStyle(.primary)
                                .frame(width: 46, height: 46)
                        }
                        .tint(.primary)
                        .glassEffect(.regular.interactive(), in: .circle)
                        .accessibilityLabel("选支付截图自动记账")

                        Button {
                            showQuickAdd = true
                        } label: {
                            Label("记一笔", systemImage: "plus")
                                .font(.headline)
                                .foregroundStyle(.primary)
                                .padding(.horizontal, 18)
                                .padding(.vertical, 13)
                        }
                        .glassEffect(
                            .regular.tint(NornirTheme.spendAccent.opacity(0.24)).interactive(),
                            in: .capsule
                        )
                        .accessibilityLabel("智能粘贴或手动记一笔")
                    }
                }
                .padding(.trailing, 20)
                .padding(.bottom, 16)
            }
            .navigationTitle("账单")
            .toolbar {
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
                QuickAddExpenseSheet()
            }
            .sheet(isPresented: $showAutomationGuide) {
                AutomationGuideSheet()
            }
            .sheet(item: $editingExpense) { record in
                EditExpenseSheet(expense: record)
            }
            .sensoryFeedback(.success, trigger: hapticCount)
        }
    }

    // MARK: - Monthly Overview & Category Chart

    private var monthSummaryCard: some View {
        let budget = max(100, config.monthlyBudget)
        let ratio = min(1.0, totalSpent / budget)

        return NornirCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Button { shiftMonth(by: -1) } label: {
                        Image(systemName: "chevron.left").frame(width: 28, height: 28)
                    }
                    .accessibilityLabel("上个月")

                    Text(DayKeyFormatter.monthTitle(for: displayedMonth))
                        .font(.subheadline.weight(.semibold))

                    Button { shiftMonth(by: 1) } label: {
                        Image(systemName: "chevron.right").frame(width: 28, height: 28)
                    }
                    .accessibilityLabel("下个月")

                    Spacer()

                    if totalIncome > 0 {
                        Text("收入 ¥\(formatMoney(totalIncome))")
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.green)
                            .monospacedDigit()
                    }
                }
                .foregroundStyle(.secondary)

                HStack(alignment: .lastTextBaseline, spacing: 4) {
                    Text("¥")
                        .font(.title3.weight(.semibold))
                        .foregroundStyle(.secondary)
                    Text(formatMoney(totalSpent))
                        .font(.system(size: 34, weight: .bold, design: .rounded))
                        .monospacedDigit()
                    Spacer()
                    Text("预算 ¥\(Int(budget))")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }

                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Capsule().fill(NornirTheme.spendAccent.opacity(0.14))
                        Capsule()
                            .fill(totalSpent > budget ? Color.red : NornirTheme.spendAccent)
                            .frame(width: geo.size.width * ratio)
                            .animation(NornirMotion.standard(reduceMotion: reduceMotion), value: ratio)
                    }
                }
                .frame(height: 7)

                if !categoryBreakdown.isEmpty {
                    Chart(categoryBreakdown.prefix(5), id: \.category) { entry in
                        BarMark(
                            x: .value("金额", entry.total),
                            y: .value("分类", entry.category.title)
                        )
                        .foregroundStyle(entry.category.tintColor)
                        .cornerRadius(5)
                    }
                    .chartXAxis(.hidden)
                    .chartYAxis {
                        AxisMarks(position: .leading) { _ in
                            AxisValueLabel()
                                .font(.caption2)
                        }
                    }
                    .frame(height: CGFloat(min(5, categoryBreakdown.count)) * 26)
                    .padding(.top, 4)
                }
            }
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

    // MARK: - Category Filter Chips

    private var categoryFilterStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                filterChip(title: "全部", category: nil)
                ForEach(categoryBreakdown, id: \.category) { entry in
                    filterChip(title: "\(entry.category.title) ¥\(Int(entry.total))", category: entry.category)
                }
            }
        }
    }

    private func filterChip(title: String, category: ExpenseCategory?) -> some View {
        let active = selectedCategoryFilter == category
        let tint = category?.tintColor ?? NornirTheme.spendAccent
        return Button {
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                selectedCategoryFilter = category
            }
        } label: {
            Text(title)
                .font(.caption.weight(.medium))
                .monospacedDigit()
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .foregroundStyle(active ? .white : .primary)
                .background(active ? tint : Color(.secondarySystemGroupedBackground), in: Capsule())
        }
        .buttonStyle(.plain)
    }

    // MARK: - Transactions Grouped by Day

    @ViewBuilder
    private var transactionsListSection: some View {
        if groupedByDay.isEmpty {
            if let activeFilter = selectedCategoryFilter, !monthExpenses.isEmpty {
                NornirEmptyState(
                    symbol: activeFilter.symbolName,
                    tint: activeFilter.tintColor,
                    title: "「\(activeFilter.title)」分类暂无记录",
                    subtitle: "切换其他分类或查看本月全部账单。",
                    actionTitle: "查看全部",
                    action: {
                        withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                            selectedCategoryFilter = nil
                        }
                    }
                )
            } else {
                NornirEmptyState(
                    symbol: "creditcard.and.123",
                    tint: NornirTheme.spendAccent,
                    title: "本月还没有账单记录",
                    subtitle: "配置一次快捷指令后，刷 Apple Pay 或付款后敲背两下即可静默入账；也可以点右下角扫支付截图或手动记一笔。",
                    actionTitle: "查看免手动配置",
                    action: { showAutomationGuide = true }
                )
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
                                Text("支出 ¥\(formatMoney(group.daySpent))")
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
                                        Divider().padding(.leading, 56)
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
                        Text(item.source.title)
                        Text("·")
                        Text(DayKeyFormatter.timeString(for: item.occurredAt))
                            .monospacedDigit()
                    }
                    .font(.caption)
                    .foregroundStyle(.secondary)
                }

                Spacer()

                Text("\(item.isIncome ? "+" : "-")¥\(formatMoney(item.amount))")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(item.isIncome ? .green : .primary)
                    .monospacedDigit()
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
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
        statusBanner = SpendStatusBannerData(tone: .loading, message: "正在本地离线 OCR 识别支付截图…")
        guard let text = try? await ExpenseParserService.recognizeText(from: data),
              let parsed = await ExpenseParserService.parseIntelligently(rawText: text, hintSource: nil) else {
            statusBanner = SpendStatusBannerData(tone: .error, message: "未在图片中识别到有效金额，请换一张完整支付截图。")
            return
        }
        let (record, isDup) = ExpenseParserService.saveParsedExpense(parsed, in: modelContext)
        hapticCount += 1
        statusBanner = isDup
            ? SpendStatusBannerData(tone: .warning, message: "检测到 5 分钟内重复交易，已跳过：\(record.merchant)")
            : SpendStatusBannerData(tone: .success, message: "截屏识别成功：\(record.merchant) ¥\(formatMoney(record.amount))（\(record.category.title)）")
    }

    private func shiftMonth(by offset: Int) {
        if let shifted = Calendar.current.date(byAdding: .month, value: offset, to: displayedMonth) {
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                displayedMonth = shifted
                selectedCategoryFilter = nil
            }
        }
    }

    private func formatMoney(_ value: Double) -> String {
        String(format: "%.2f", value)
    }
}
