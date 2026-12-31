import Charts
import SwiftData
import SwiftUI
import UIKit

enum BodyChartMetric: String, CaseIterable, Identifiable {
    case weight = "体重"
    case bodyFat = "体脂率"

    var id: String { rawValue }
}

enum BodyChartRange: String, CaseIterable, Identifiable {
    case week = "7天"
    case month = "30天"
    case quarter = "90天"
    case all = "全部"

    var id: String { rawValue }

    var days: Int? {
        switch self {
        case .week: return 7
        case .month: return 30
        case .quarter: return 90
        case .all: return nil
        }
    }
}

struct BodyMetricsSectionView: View {
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Query(sort: \BodyMetricRecord.recordedAt, order: .reverse) private var allRecords: [BodyMetricRecord]

    let selectedDate: Date
    let onOpenSettings: () -> Void
    @Binding var showLogWeightSheet: Bool
    @Binding var showBodyFatSheet: Bool
    @Binding var showProfileGoalSheet: Bool

    @State private var config = AIConfigStore.shared
    @State private var chartMetric: BodyChartMetric = .weight
    @State private var chartRange: BodyChartRange = .month
    @State private var showMovingAverage: Bool = true
    @State private var selectedChartDate: Date? = nil
    @State private var activeDetailRecord: BodyMetricRecord? = nil
    @State private var editingWeight: BodyMetricRecord?
    @State private var showAllRecords = false
    @State private var hapticTick: Int = 0

    private var weightRecords: [BodyMetricRecord] {
        allRecords.filter(\.hasWeight)
    }

    private var bodyFatRecords: [BodyMetricRecord] {
        allRecords.filter(\.hasBodyFat)
    }

    private var latestWeightRecord: BodyMetricRecord? {
        weightRecords.first
    }

    private var previousWeightRecord: BodyMetricRecord? {
        weightRecords.dropFirst().first
    }

    private var latestBodyFatRecord: BodyMetricRecord? {
        bodyFatRecords.first
    }

    private var weightUnitSuffix: String {
        config.bodyWeightUnit == "jin" ? "斤" : "kg"
    }

    private var weightScaleFactor: Double {
        config.bodyWeightUnit == "jin" ? 2.0 : 1.0
    }

    private var allTrendPoints: [BodyTrendPoint] {
        switch chartMetric {
        case .weight:
            return BodyCompositionAdvisor.buildTrendPoints(
                records: allRecords,
                extractValue: { $0.hasWeight ? $0.weightKg * weightScaleFactor : nil },
                windowDays: 7
            )
        case .bodyFat:
            return BodyCompositionAdvisor.buildTrendPoints(
                records: allRecords,
                extractValue: { $0.hasBodyFat ? $0.bodyFatPercent : nil },
                windowDays: 7
            )
        }
    }

    private var visibleTrendPoints: [BodyTrendPoint] {
        guard let days = chartRange.days else { return allTrendPoints }
        let cutoff = Calendar.current.date(byAdding: .day, value: -(days - 1), to: DayKeyFormatter.startOfDay(Date())) ?? Date()
        return allTrendPoints.filter { $0.date >= cutoff }
    }

    private var selectedTrendPoint: BodyTrendPoint? {
        guard let selectedChartDate else { return nil }
        return visibleTrendPoints.min {
            abs($0.date.timeIntervalSince(selectedChartDate)) < abs($1.date.timeIntervalSince(selectedChartDate))
        }
    }

    private var chartAccent: Color {
        chartMetric == .weight ? NornirTheme.trainAccent : NornirTheme.categoryColor(for: "sky")
    }

    private var chartFilledAccent: Color {
        chartMetric == .weight ? NornirTheme.trainFilledAccent : Color(red: 0.10, green: 0.46, blue: 0.78)
    }

    private var targetDateWeightPrompt: String {
        Calendar.current.isDateInToday(selectedDate)
            ? "点击记今日体重"
            : "点击记 \(DayKeyFormatter.shortDateTitle(for: selectedDate)) 体重"
    }

    private var yDomain: ClosedRange<Double> {
        var values = visibleTrendPoints.flatMap { [$0.value, $0.movingAverage] }
        if chartMetric == .weight && config.targetWeightKg > 0 {
            values.append(config.targetWeightKg * weightScaleFactor)
        }
        guard let minVal = values.min(), let maxVal = values.max() else {
            return chartMetric == .weight ? 55...85 : 10...30
        }
        let span = max(maxVal - minVal, chartMetric == .weight ? 2.0 : 3.0)
        let pad = span * 0.22
        return max(0, minVal - pad)...(maxVal + pad)
    }

    var body: some View {
        VStack(spacing: NornirTheme.spacingMD) {
            if allRecords.isEmpty {
                firstBodyRecordCard
            } else {
                heroMetricsCard
                trendChartCard
                historySection
            }
        }
        .sheet(isPresented: $showLogWeightSheet) {
            LogWeightSheet(
                targetDate: selectedDate,
                initialWeightKg: latestWeightRecord?.weightKg ?? 70.0
            )
        }
        .sheet(item: $editingWeight) { record in
            LogWeightSheet(editing: record)
        }
        .sheet(isPresented: $showBodyFatSheet) {
            BodyFatEstimatorSheet(
                targetDate: selectedDate,
                latestWeightKg: latestWeightRecord?.weightKg ?? 0,
                onOpenSettings: onOpenSettings
            )
        }
        .sheet(isPresented: $showProfileGoalSheet) {
            BodyProfileGoalSheet()
        }
        .sheet(item: $activeDetailRecord) { record in
            BodyMetricDetailSheet(record: record)
        }
        .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
    }

    // MARK: - First-Time Single Calm Card (Zero Records)

    private var firstBodyRecordCard: some View {
        NornirCard {
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .center) {
                    Text("身体记录")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(.secondary)

                    Spacer()

                    weightUnitTogglePill
                }

                VStack(alignment: .leading, spacing: 4) {
                    Text("从第一次称重开始")
                        .font(.title2.weight(.bold))
                    Text("记录体重与体脂变化，自动生成 7 日平滑趋势线。")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }

                Button {
                    hapticTick += 1
                    showLogWeightSheet = true
                } label: {
                    Label("记体重", systemImage: "plus")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 24)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .buttonBorderShape(.capsule)
                .tint(NornirTheme.trainFilledAccent)

                Button {
                    hapticTick += 1
                    showBodyFatSheet = true
                } label: {
                    Label("估体脂（AI 拍照 / 九宫格 / 围度）", systemImage: "camera.viewfinder")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(NornirTheme.trainAccent)
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
    }

    private var weightUnitTogglePill: some View {
        Button {
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                config.bodyWeightUnit = config.bodyWeightUnit == "kg" ? "jin" : "kg"
            }
            hapticTick += 1
        } label: {
            Text(config.bodyWeightUnit == "jin" ? "单位：斤" : "单位：kg")
                .font(.caption.weight(.semibold))
                .foregroundStyle(NornirTheme.trainAccent)
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(NornirTheme.trainAccent.opacity(0.12), in: Capsule())
        }
        .buttonStyle(.plain)
    }

    // MARK: - Hero Metrics Summary

    private var heroMetricsCard: some View {
        let latestW = latestWeightRecord
        let prevW = previousWeightRecord
        let weightDelta: Double? = {
            guard let cur = latestW, let prev = prevW else { return nil }
            return (cur.weightKg - prev.weightKg) * weightScaleFactor
        }()
        let latestBF = latestBodyFatRecord
        let matchedTier = latestBF.map {
            BodyCompositionAdvisor.matchedTier(for: $0.bodyFatPercent, sex: config.bodySex)
        }
        let bmiVal = latestW.flatMap {
            BodyCompositionAdvisor.bmi(weightKg: $0.weightKg, heightCm: config.bodyHeightCm)
        }

        return NornirCard(padding: 16) {
            VStack(spacing: 14) {
                HStack(alignment: .center) {
                    Text("身体概览")
                        .font(.headline)

                    Spacer()

                    weightUnitTogglePill
                }

                HStack(spacing: 12) {
                    // Weight Hero Block
                    Button {
                        if let latestW {
                            editingWeight = latestW
                        } else {
                            showLogWeightSheet = true
                        }
                    } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack {
                                Text("最新体重")
                                if latestW != nil { Image(systemName: "pencil") }
                            }
                            .font(.caption)
                            .foregroundStyle(.secondary)

                            HStack(alignment: .lastTextBaseline, spacing: 3) {
                                if let latestW {
                                    Text(BodyMetricRecord.formatValue(latestW.displayWeight(unit: config.bodyWeightUnit)))
                                        .font(.system(size: 28, weight: .bold, design: .rounded))
                                        .foregroundStyle(.primary)
                                        .monospacedDigit()
                                    Text(weightUnitSuffix)
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(.secondary)
                                } else {
                                    Text("未记录")
                                        .font(.title3.weight(.bold))
                                        .foregroundStyle(.tertiary)
                                }
                            }

                            if let delta = weightDelta {
                                let sign = delta > 0 ? "+" : ""
                                let deltaColor: Color = abs(delta) < 0.05 ? .secondary : (delta < 0 ? NornirTheme.trainAccent : .orange)
                                Text(String(format: "较上次 %@%@ %@", sign, BodyMetricRecord.formatValue(delta), weightUnitSuffix))
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(deltaColor)
                                    .monospacedDigit()
                            } else if let latestW {
                                Text(latestW.dayKey)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            } else {
                                Text(targetDateWeightPrompt)
                                    .font(.caption2)
                                    .foregroundStyle(NornirTheme.trainAccent)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint(latestW == nil ? "记体重" : "编辑体重")

                    // Body Fat Hero Block
                    Button {
                        showBodyFatSheet = true
                    } label: {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("估算体脂率")
                                .font(.caption)
                                .foregroundStyle(.secondary)

                            HStack(alignment: .lastTextBaseline, spacing: 3) {
                                if let latestBF {
                                    Text(String(format: "%.1f", latestBF.bodyFatPercent))
                                        .font(.system(size: 28, weight: .bold, design: .rounded))
                                        .foregroundStyle(.primary)
                                        .monospacedDigit()
                                    Text("%")
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(.secondary)
                                } else {
                                    Text("未记录")
                                        .font(.title3.weight(.bold))
                                        .foregroundStyle(.tertiary)
                                }
                            }

                            if let tier = matchedTier {
                                let tierColor = NornirTheme.categoryColor(for: tier.colorToken)
                                Text(latestBF?.bodyFatTierTitle.isEmpty == false ? latestBF!.bodyFatTierTitle : tier.title)
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(tierColor)
                                    .lineLimit(1)
                            } else {
                                Text("拍照 / 九宫格对照")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }

                // Compact BMI + Target Weight progress bar
                if bmiVal != nil || config.targetWeightKg > 0 {
                    Divider()
                    HStack(spacing: 12) {
                        if let bmiVal {
                            HStack(spacing: 5) {
                                Text("BMI")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                Text(String(format: "%.1f", bmiVal))
                                    .font(.caption.weight(.bold))
                                    .monospacedDigit()
                                Text(BodyCompositionAdvisor.bmiStatusText(for: bmiVal))
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(NornirTheme.trainAccent)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(NornirTheme.trainAccent.opacity(0.12), in: Capsule())
                            }
                        }

                        Spacer()

                        if config.targetWeightKg > 0 {
                            let targetDisplay = config.targetWeightKg * weightScaleFactor
                            if let cur = latestW {
                                let diff = (cur.weightKg - config.targetWeightKg) * weightScaleFactor
                                let diffText = abs(diff) < 0.1
                                    ? "已达目标"
                                    : String(format: "距目标 %.1f %@", abs(diff), weightUnitSuffix)
                                Text(String(format: "目标 %.1f%@ · %@", targetDisplay, weightUnitSuffix, diffText))
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            } else {
                                Text(String(format: "目标 %.1f %@", targetDisplay, weightUnitSuffix))
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                        }
                    }
                }

                // In-card grounded actions (eliminates floating glass pills over TabBar)
                VStack(spacing: 8) {
                    Button {
                        hapticTick += 1
                        showLogWeightSheet = true
                    } label: {
                        Label("记体重", systemImage: "plus")
                            .font(.headline)
                            .frame(maxWidth: .infinity, minHeight: 24)
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .buttonBorderShape(.capsule)
                    .tint(NornirTheme.trainFilledAccent)

                    Button {
                        hapticTick += 1
                        showBodyFatSheet = true
                    } label: {
                        Label("估体脂", systemImage: "camera.viewfinder")
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(NornirTheme.trainAccent)
                            .frame(maxWidth: .infinity, minHeight: 34)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    // MARK: - Interactive Swift Charts Line Chart (2-Row Zero-Wrap Filter Controls)

    private var trendChartCard: some View {
        let points = visibleTrendPoints
        let hasAnyForMetric = !allTrendPoints.isEmpty
        let unitLabel = chartMetric == .weight ? weightUnitSuffix : "%"

        return NornirCard(padding: 16) {
            VStack(alignment: .leading, spacing: 12) {
                // Row 1: Metric Segmented Picker + 7-day Moving Average toggle
                HStack(spacing: 10) {
                    Picker("指标", selection: $chartMetric) {
                        ForEach(BodyChartMetric.allCases) { metric in
                            Text(metric.rawValue).tag(metric)
                        }
                    }
                    .pickerStyle(.segmented)
                    .frame(width: 148)

                    Spacer()

                    if points.count >= 2 {
                        Button {
                            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                showMovingAverage.toggle()
                            }
                            hapticTick += 1
                        } label: {
                            HStack(spacing: 5) {
                                Circle()
                                    .fill(showMovingAverage ? Color.orange : Color.secondary.opacity(0.4))
                                    .frame(width: 6, height: 6)
                                Text("7日均线")
                                    .font(.caption.weight(.medium))
                                    .foregroundStyle(showMovingAverage ? .primary : .secondary)
                            }
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(Color(.tertiarySystemGroupedBackground), in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }

                // Row 2: 4 equal-width single-line range chips (NEVER wraps "30天"!)
                HStack(spacing: 8) {
                    ForEach(BodyChartRange.allCases) { range in
                        let active = chartRange == range
                        Button {
                            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                chartRange = range
                                selectedChartDate = nil
                            }
                            hapticTick += 1
                        } label: {
                            Text(range.rawValue)
                                .font(.caption.weight(.semibold))
                                .monospacedDigit()
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .frame(maxWidth: .infinity, minHeight: 32)
                                .foregroundStyle(active ? .white : .secondary)
                                .background(
                                    active ? chartFilledAccent : Color(.tertiarySystemGroupedBackground),
                                    in: Capsule()
                                )
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }

                // Interactive readout bar
                if points.count >= 2 || selectedTrendPoint != nil {
                    HStack(alignment: .firstTextBaseline) {
                        if let hovered = selectedTrendPoint {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(hovered.dayKey)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                                HStack(spacing: 8) {
                                    Text(BodyMetricRecord.formatValue(hovered.value) + " " + unitLabel)
                                        .font(.headline.weight(.bold))
                                        .foregroundStyle(chartAccent)
                                        .monospacedDigit()
                                    if showMovingAverage && points.count >= 2 {
                                        Text(String(format: "7日均线 %.1f%@", hovered.movingAverage, unitLabel))
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                            .monospacedDigit()
                                    }
                                }
                            }
                        } else if let first = points.first, let last = points.last {
                            let diff = last.value - first.value
                            let sign = diff > 0 ? "+" : ""
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(chartRange.rawValue)变化（共 \(points.count) 次）")
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                                HStack(spacing: 8) {
                                    Text(sign + BodyMetricRecord.formatValue(diff) + " " + unitLabel)
                                        .font(.headline.weight(.bold))
                                        .foregroundStyle(diff <= 0 ? NornirTheme.trainAccent : .orange)
                                        .monospacedDigit()
                                    Text(String(format: "均值 %.1f%@", last.movingAverage, unitLabel))
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .monospacedDigit()
                                }
                            }
                        }
                        Spacer()
                    }
                } else if let only = points.first {
                    HStack(spacing: 8) {
                        Text(only.dayKey)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                        Text(BodyMetricRecord.formatValue(only.value) + " " + unitLabel)
                            .font(.headline.weight(.bold))
                            .foregroundStyle(chartAccent)
                            .monospacedDigit()
                        Spacer()
                    }
                }

                if points.isEmpty {
                    HStack(spacing: 10) {
                        Text(
                            hasAnyForMetric
                                ? "此时间段暂无\(chartMetric.rawValue)记录"
                                : (chartMetric == .weight ? "尚未记录体重" : "尚未记录体脂率")
                        )
                        .font(.subheadline)
                        .foregroundStyle(.secondary)

                        Spacer()

                        if hasAnyForMetric && chartRange != .all {
                            Button("查看全部") {
                                withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                    chartRange = .all
                                }
                            }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(chartAccent)
                            .buttonStyle(.plain)
                        } else {
                            Button(chartMetric == .weight ? "去记录" : "去估算") {
                                if chartMetric == .weight {
                                    showLogWeightSheet = true
                                } else {
                                    showBodyFatSheet = true
                                }
                            }
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(chartAccent)
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.vertical, 10)
                } else {
                    Chart {
                        // Target weight dashed reference line
                        if chartMetric == .weight && config.targetWeightKg > 0 {
                            let targetVal = config.targetWeightKg * weightScaleFactor
                            RuleMark(y: .value("目标", targetVal))
                                .foregroundStyle(NornirTheme.trainAccent.opacity(0.5))
                                .lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
                                .annotation(position: .top, alignment: .trailing) {
                                    Text(String(format: "目标 %.1f", targetVal))
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(NornirTheme.trainAccent)
                                        .monospacedDigit()
                                }
                        }

                        // Soft area gradient
                        ForEach(points) { pt in
                            AreaMark(
                                x: .value("日期", pt.date),
                                yStart: .value("基线", yDomain.lowerBound),
                                yEnd: .value(chartMetric.rawValue, pt.value)
                            )
                            .interpolationMethod(.catmullRom)
                            .foregroundStyle(
                                LinearGradient(
                                    colors: [chartAccent.opacity(0.22), chartAccent.opacity(0.01)],
                                    startPoint: .top,
                                    endPoint: .bottom
                                )
                            )
                        }

                        // Primary line & data points
                        ForEach(points) { pt in
                            LineMark(
                                x: .value("日期", pt.date),
                                y: .value(chartMetric.rawValue, pt.value),
                                series: .value("系列", "实测")
                            )
                            .interpolationMethod(.catmullRom)
                            .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                            .foregroundStyle(chartAccent)

                            PointMark(
                                x: .value("日期", pt.date),
                                y: .value(chartMetric.rawValue, pt.value)
                            )
                            .symbolSize(selectedTrendPoint?.id == pt.id ? 64 : 28)
                            .foregroundStyle(chartAccent)
                        }

                        // 7-day rolling moving average dashed smooth curve
                        if showMovingAverage && points.count >= 2 {
                            ForEach(points) { pt in
                                LineMark(
                                    x: .value("日期", pt.date),
                                    y: .value("7日均线", pt.movingAverage),
                                    series: .value("系列", "7日均线")
                                )
                                .interpolationMethod(.catmullRom)
                                .lineStyle(StrokeStyle(lineWidth: 1.8, dash: [5, 3]))
                                .foregroundStyle(Color.orange.opacity(0.85))
                            }
                        }

                        // Selection vertical crosshair
                        if let hovered = selectedTrendPoint {
                            RuleMark(x: .value("选中日期", hovered.date))
                                .foregroundStyle(Color.secondary.opacity(0.35))
                                .lineStyle(StrokeStyle(lineWidth: 1))
                        }
                    }
                    .chartYScale(domain: yDomain)
                    .chartXSelection(value: $selectedChartDate)
                    .chartXAxis {
                        AxisMarks(values: .automatic(desiredCount: 4)) { _ in
                            AxisGridLine().foregroundStyle(Color.secondary.opacity(0.12))
                            AxisValueLabel(format: .dateTime.month().day())
                                .font(.caption2)
                        }
                    }
                    .chartYAxis {
                        AxisMarks(position: .leading, values: .automatic(desiredCount: 4)) { value in
                            AxisGridLine().foregroundStyle(Color.secondary.opacity(0.12))
                            AxisValueLabel {
                                if let num = value.as(Double.self) {
                                    Text(String(format: "%.1f", num))
                                        .font(.caption2)
                                        .monospacedDigit()
                                }
                            }
                        }
                    }
                    .frame(height: 205)
                    .padding(.top, 4)

                    Text("左右按住拖动折线可查看每一天明细")
                        .font(.caption2)
                        .foregroundStyle(.tertiary)
                }
            }
        }
    }

    // MARK: - History List

    private var historySection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("近期身体记录")
                    .font(.headline)
                Spacer()
                if !allRecords.isEmpty {
                    Text("共 \(allRecords.count) 条")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }
            }
            .padding(.horizontal, 2)

            if allRecords.isEmpty {
                NornirEmptyState(
                    symbol: "scalemass.fill",
                    tint: NornirTheme.trainAccent,
                    title: "开始记录你的体重与体脂变化",
                    subtitle: "记录每日体重自动生成 7 日趋势折线，配合拍照估脂直观追踪减脂/增肌成效。",
                    actionTitle: "记录今日体重",
                    action: { showLogWeightSheet = true }
                )
            } else {
                NornirCard(padding: 14) {
                    VStack(spacing: 0) {
                        ForEach(allRecords.prefix(showAllRecords ? allRecords.count : 25).enumerated(), id: \.element.id) { idx, record in
                            if idx > 0 {
                                Divider().padding(.vertical, 8)
                            }
                            historyRow(record)
                        }
                        if allRecords.count > 25 {
                            Button(showAllRecords ? "收起" : "查看全部") {
                                showAllRecords.toggle()
                            }
                            .padding(.top, 12)
                        }
                    }
                }
            }
        }
    }

    private func historyRow(_ record: BodyMetricRecord) -> some View {
        let method = record.estimationMethod
        return Button {
            activeDetailRecord = record
        } label: {
            HStack(spacing: 12) {
                if let data = record.photoData, let img = UIImage(data: data) {
                    Image(uiImage: img)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 44, height: 44)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                } else {
                    Image(systemName: record.hasBodyFat ? method.symbolName : "scalemass.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(record.hasBodyFat ? NornirTheme.categoryColor(for: "sky") : NornirTheme.trainAccent)
                        .frame(width: 44, height: 44)
                        .background(
                            (record.hasBodyFat ? NornirTheme.categoryColor(for: "sky") : NornirTheme.trainAccent).opacity(0.12),
                            in: RoundedRectangle(cornerRadius: 10, style: .continuous)
                        )
                }

                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 8) {
                        if record.hasWeight {
                            Text(record.formattedWeight(unit: config.bodyWeightUnit))
                                .font(.subheadline.weight(.bold))
                                .foregroundStyle(.primary)
                                .monospacedDigit()
                        }
                        if record.hasBodyFat {
                            Text("体脂 \(record.formattedBodyFat)")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(NornirTheme.categoryColor(for: "sky"))
                                .monospacedDigit()
                        }
                    }

                    HStack(spacing: 6) {
                        Text(record.dayKey)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                        Text(record.recordedAt, style: .time)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()

                        if !record.bodyFatTierTitle.isEmpty {
                            Text("· \(record.bodyFatTierTitle)")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        } else if !record.note.isEmpty {
                            Text("· \(record.note)")
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                    }
                }

                Spacer(minLength: 4)

                if record.hasBodyFat {
                    Text(method.badgeText)
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(Color(.tertiarySystemGroupedBackground), in: Capsule())
                }

                Image(systemName: "chevron.right")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(.tertiary)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Quick Log Weight Sheet

struct BodyWeightDraft {
    let original: BodyMetricRecord?
    var recordedAt: Date
    private(set) var isJin: Bool
    var weightText: String
    var bodyFatText: String
    var note: String

    init(editing record: BodyMetricRecord? = nil, targetDate: Date = Date(), initialWeightKg: Double = 70, isJin: Bool) {
        original = record
        self.isJin = isJin
        if let record {
            recordedAt = record.recordedAt
        } else {
            let cal = Calendar.current
            let now = cal.dateComponents([.hour, .minute, .second], from: Date())
            recordedAt = cal.date(
                bySettingHour: now.hour ?? 8, minute: now.minute ?? 0, second: now.second ?? 0, of: targetDate
            ) ?? targetDate
        }
        let weight = (record?.weightKg ?? initialWeightKg) * (isJin ? 2 : 1)
        weightText = BodyMetricRecord.formatValue(weight)
        bodyFatText = record.flatMap { $0.hasBodyFat ? String($0.bodyFatPercent) : nil } ?? ""
        note = record?.note ?? ""
    }

    var displayWeight: Double? {
        Double(weightText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: "."))
    }

    var weightKg: Double? {
        guard let displayWeight else { return nil }
        let kg = ((isJin ? displayWeight / 2 : displayWeight) * 100).rounded() / 100
        return kg.isFinite && kg > 0 ? kg : nil
    }

    mutating func changeUnit(toJin: Bool) {
        if let kg = weightKg {
            weightText = BodyMetricRecord.formatValue(toJin ? kg * 2 : kg)
        }
        isJin = toJin
    }

    var canEditBodyFat: Bool { (original?.estimationMethod ?? .manual) == .manual }

    var bodyFat: Double? {
        if !canEditBodyFat { return original?.bodyFatPercent }
        let value = bodyFatText.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: ",", with: ".")
        if value.isEmpty { return 0 }
        guard let number = Double(value), (4...60).contains(number) else { return nil }
        return number
    }

    @MainActor
    func save(in context: ModelContext) throws -> BodyMetricRecord? {
        guard let kg = weightKg, let percent = bodyFat else { return nil }
        let config = AIConfigStore.shared
        let record = original ?? BodyMetricRecord(recordedAt: recordedAt, heightCm: config.bodyHeightCm)
        if record.weightKg != kg || record.recordedAt != recordedAt || record.bodyFatPercent != percent {
            record.syncedToHealthKit = false
        }
        record.weightKg = kg
        if record.recordedAt != recordedAt {
            record.recordedAt = recordedAt
            record.dayKey = DayKeyFormatter.dayKey(for: recordedAt)
        }
        if record.note != note { record.note = note.trimmingCharacters(in: .whitespacesAndNewlines) }
        if record.bodyFatPercent != percent {
            let tier = percent > 0 ? BodyCompositionAdvisor.matchedTier(for: percent, sex: config.bodySex) : nil
            record.bodyFatPercent = percent
            record.bodyFatRangeLabel = tier?.rangeLabel ?? ""
            record.bodyFatTierTitle = tier?.title ?? ""
        }
        if original == nil { context.insert(record) }
        try context.save()
        return record
    }
}

struct LogWeightSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext
    @State private var config = AIConfigStore.shared
    @State private var draft: BodyWeightDraft
    @State private var saveError: String?
    @State private var stepTick: Int = 0
    @State private var savedTick: Int = 0

    init(editing record: BodyMetricRecord? = nil, targetDate: Date = Date(), initialWeightKg: Double = 70) {
        _draft = State(initialValue: BodyWeightDraft(
            editing: record, targetDate: targetDate, initialWeightKg: initialWeightKg,
            isJin: AIConfigStore.shared.bodyWeightUnit == "jin"
        ))
    }

    private var isJin: Bool { config.bodyWeightUnit == "jin" }
    private var unitSuffix: String { isJin ? "斤" : "kg" }
    private var stepValue: Double { isJin ? 0.2 : 0.1 }

    private func adjust(_ delta: Double) {
        guard let weight = draft.displayWeight else { return }
        let factor = isJin ? 2.0 : 1.0
        draft.weightText = BodyMetricRecord.formatValue(min(350 * factor, max(20 * factor, weight + delta)))
        stepTick += 1
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    NornirCard {
                        VStack(spacing: 14) {
                            HStack {
                                Text("体重数值")
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(.secondary)
                                Spacer()
                                Picker("单位", selection: $config.bodyWeightUnit) {
                                    Text("kg").tag("kg")
                                    Text("斤").tag("jin")
                                }
                                .pickerStyle(.segmented)
                                .frame(width: 120)
                                .onChange(of: config.bodyWeightUnit) { _, newUnit in
                                    draft.changeUnit(toJin: newUnit == "jin")
                                }
                            }

                            HStack(spacing: 16) {
                                Button {
                                    adjust(-stepValue)
                                } label: {
                                    Image(systemName: "minus")
                                        .font(.title3.weight(.semibold))
                                        .frame(width: 48, height: 48)
                                }
                                .buttonStyle(.glass)
                                .accessibilityLabel("减少体重")

                                VStack(spacing: 2) {
                                    TextField("70.0", text: $draft.weightText)
                                        .keyboardType(.decimalPad)
                                        .multilineTextAlignment(.center)
                                        .font(.system(size: 40, weight: .bold, design: .rounded))
                                        .monospacedDigit()
                                    Text(unitSuffix)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                .frame(maxWidth: .infinity)

                                Button {
                                    adjust(stepValue)
                                } label: {
                                    Image(systemName: "plus")
                                        .font(.title3.weight(.semibold))
                                        .frame(width: 48, height: 48)
                                }
                                .buttonStyle(.glass)
                                .accessibilityLabel("增加体重")
                            }

                            HStack(spacing: 8) {
                                ForEach([-1.0, -0.5, 0.5, 1.0], id: \.self) { delta in
                                    Button(delta > 0 ? "+\(WorkoutSetLog.cleanNumber(delta))" : WorkoutSetLog.cleanNumber(delta)) {
                                        adjust(delta)
                                    }
                                    .font(.caption.weight(.semibold))
                                    .monospacedDigit()
                                    .buttonStyle(.bordered)
                                    .controlSize(.small)
                                    .tint(NornirTheme.trainAccent)
                                }
                            }
                        }
                    }

                    NornirCard {
                        VStack(spacing: 12) {
                            DatePicker("记录时间", selection: $draft.recordedAt, displayedComponents: [.date, .hourAndMinute])
                                .font(.subheadline)

                            if draft.canEditBodyFat {
                                Divider()
                                HStack {
                                    Text("体脂率（选填 %）")
                                        .font(.subheadline)
                                    Spacer()
                                    TextField("如 17.5", text: $draft.bodyFatText)
                                        .keyboardType(.decimalPad)
                                        .multilineTextAlignment(.trailing)
                                        .font(.subheadline.weight(.semibold))
                                        .monospacedDigit()
                                        .frame(width: 90)
                                }
                                if draft.bodyFat == nil {
                                    Text("体脂率请填 4–60 或留空")
                                        .font(.caption)
                                        .foregroundStyle(.red)
                                }
                            }

                            Divider()

                            TextField("备注（选填，如：晨起空腹 / 聚餐后）", text: $draft.note)
                                .font(.subheadline)
                        }
                    }

                    if draft.original?.syncedToHealthKit == true {
                        Text("修改不会替换 Apple 健康中的原记录。")
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }

                    if let saveError {
                        Text(saveError)
                            .font(.footnote)
                            .foregroundStyle(.red)
                    }

                    Button {
                        saveRecord()
                    } label: {
                        Label("保存体重记录", systemImage: "checkmark.circle.fill")
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 6)
                    }
                    .buttonStyle(.glassProminent)
                    .tint(NornirTheme.trainAccent)
                    .disabled(draft.weightKg == nil || draft.bodyFat == nil)
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(draft.original == nil ? "记录体重" : "编辑体重")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .sensoryFeedback(.impact(flexibility: .soft), trigger: stepTick)
            .sensoryFeedback(.success, trigger: savedTick)
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    private func saveRecord() {
        do {
            guard let record = try draft.save(in: modelContext) else { return }
            savedTick += 1
            // Older HealthKit samples have no sync identifier. Re-inserting would duplicate them.
            if draft.original == nil {
                Task {
                    if await HealthKitSyncService.shared.syncBodyMetric(record) {
                        record.syncedToHealthKit = true
                        try? modelContext.save()
                    }
                }
            }
            dismiss()
        } catch {
            saveError = error.localizedDescription
        }
    }
}

// MARK: - Body Profile & Target Weight Sheet

struct BodyProfileGoalSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var config = AIConfigStore.shared
    @State private var heightText: String = ""
    @State private var targetWeightText: String = ""

    private var isJin: Bool { config.bodyWeightUnit == "jin" }

    var body: some View {
        NavigationStack {
            Form {
                Section("基础体态档案（用于 BMI、海军围度法与体脂对照）") {
                    Picker("体脂参考性别标准", selection: $config.bodySex) {
                        ForEach(BodySex.allCases) { sex in
                            Text(sex.title).tag(sex)
                        }
                    }

                    HStack {
                        Text("身高 (cm)")
                        Spacer()
                        TextField("175", text: $heightText)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                }

                Section {
                    Picker("体重显示单位", selection: $config.bodyWeightUnit) {
                        Text("千克 (kg)").tag("kg")
                        Text("市斤 (斤)").tag("jin")
                    }

                    HStack {
                        Text("目标体重 (\(isJin ? "斤" : "kg"))")
                        Spacer()
                        TextField("留空则隐藏参考线", text: $targetWeightText)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                } header: {
                    Text("体重目标参考线")
                } footer: {
                    Text("设置目标体重后，体重折线图上会自动绘制一条虚线目标参考线。")
                }
            }
            .navigationTitle("身体档案与目标")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        if let h = Double(heightText.replacingOccurrences(of: ",", with: ".")), h >= 100, h <= 240 {
                            config.bodyHeightCm = h
                        }
                        if let t = Double(targetWeightText.replacingOccurrences(of: ",", with: ".")), t > 0 {
                            config.targetWeightKg = isJin ? (t / 2.0) : t
                        } else {
                            config.targetWeightKg = 0
                        }
                        dismiss()
                    }
                }
            }
            .onAppear {
                heightText = WorkoutSetLog.cleanNumber(config.bodyHeightCm)
                if config.targetWeightKg > 0 {
                    let display = isJin ? config.targetWeightKg * 2.0 : config.targetWeightKg
                    targetWeightText = String(format: "%.1f", display)
                }
            }
        }
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }
}

// MARK: - Body Metric Detail Sheet

struct BodyMetricDetailSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Bindable var record: BodyMetricRecord
    @State private var config = AIConfigStore.shared
    @State private var hapticTick: Int = 0
    @State private var showWeightEditor = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    if let data = record.photoData, let img = UIImage(data: data) {
                        ZStack(alignment: .bottomLeading) {
                            Image(uiImage: img)
                                .resizable()
                                .scaledToFill()
                                .frame(height: 260)
                                .frame(maxWidth: .infinity)
                                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))

                            if record.hasBodyFat {
                                HStack(spacing: 6) {
                                    Text(record.formattedBodyFat)
                                        .font(.subheadline.weight(.bold))
                                        .monospacedDigit()
                                    if !record.bodyFatRangeLabel.isEmpty {
                                        Text("(\(record.bodyFatRangeLabel))")
                                            .font(.caption)
                                    }
                                }
                                .foregroundStyle(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .glassEffect(.clear, in: .capsule)
                                .padding(12)
                            }
                        }
                    }

                    NornirCard {
                        VStack(alignment: .leading, spacing: 12) {
                            HStack {
                                Text(record.dayKey)
                                    .font(.headline)
                                    .monospacedDigit()
                                Spacer()
                                Text(record.estimationMethod.title)
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                    .padding(.horizontal, 9)
                                    .padding(.vertical, 4)
                                    .background(Color(.tertiarySystemGroupedBackground), in: Capsule())
                            }

                            HStack(spacing: 20) {
                                if record.hasWeight {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("体重")
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                        Text(record.formattedWeight(unit: config.bodyWeightUnit))
                                            .font(.title2.weight(.bold))
                                            .fontDesign(.rounded)
                                            .monospacedDigit()
                                    }
                                }
                                if record.hasBodyFat {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("估算体脂率")
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                        Text(record.formattedBodyFat)
                                            .font(.title2.weight(.bold))
                                            .fontDesign(.rounded)
                                            .foregroundStyle(NornirTheme.categoryColor(for: "sky"))
                                            .monospacedDigit()
                                    }
                                }
                            }

                            if !record.bodyFatTierTitle.isEmpty {
                                Label(
                                    "\(record.bodyFatRangeLabel.isEmpty ? "" : record.bodyFatRangeLabel + " · ")\(record.bodyFatTierTitle)",
                                    systemImage: "sparkles"
                                )
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(NornirTheme.trainAccent)
                            }

                            if !record.visualObservations.isEmpty {
                                Divider()
                                Text(record.visualObservations)
                                    .font(.footnote)
                                    .foregroundStyle(.secondary)
                            }

                            if !record.note.isEmpty {
                                Divider()
                                Text("备注：\(record.note)")
                                    .font(.footnote)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }

                    HStack(spacing: 12) {
                        if HealthKitSyncService.shared.isAvailable {
                            Button {
                                Task {
                                    let ok = await HealthKitSyncService.shared.syncBodyMetric(record)
                                    if ok {
                                        record.syncedToHealthKit = true
                                        try? modelContext.save()
                                        hapticTick += 1
                                    }
                                }
                            } label: {
                                Label(
                                    record.syncedToHealthKit ? "已同步 Apple 健康" : "同步到 Apple 健康",
                                    systemImage: record.syncedToHealthKit ? "heart.fill" : "heart"
                                )
                                .font(.subheadline.weight(.medium))
                                .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.glass)
                            .tint(.pink)
                        }

                        Button(role: .destructive) {
                            modelContext.delete(record)
                            try? modelContext.save()
                            dismiss()
                        } label: {
                            Label("删除", systemImage: "trash")
                                .font(.subheadline.weight(.medium))
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("身体记录详情")
            .navigationBarTitleDisplayMode(.inline)
            .sheet(isPresented: $showWeightEditor) {
                LogWeightSheet(editing: record)
            }
            .toolbar {
                if record.hasWeight {
                    ToolbarItem(placement: .topBarLeading) {
                        Button("编辑体重") { showWeightEditor = true }
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
            .sensoryFeedback(.success, trigger: hapticTick)
        }
    }
}
