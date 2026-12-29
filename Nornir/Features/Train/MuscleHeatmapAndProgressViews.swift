import Charts
import SwiftData
import SwiftUI

// MARK: - Weekly Interactive Muscle Heatmap Card (Inspired by MuscleMap)

struct WeeklyMuscleHeatmapCard: View {
    let loads: [MuscleRegionLoad]
    @Binding var selectedCategoryKey: String?
    var title: String = "本周肌群热力图"
    var onQuickTrainCategory: ((String) -> Void)? = nil

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var hapticTick: Int = 0

    private var loadByKey: [String: MuscleRegionLoad] {
        Dictionary(uniqueKeysWithValues: loads.map { ($0.categoryKey, $0) })
    }

    private var totalWeeklySets: Int {
        loads.reduce(0) { $0 + $1.setsCount }
    }

    private var trainedGroupCount: Int {
        loads.filter { $0.setsCount > 0 }.count
    }

    private var activeLoad: MuscleRegionLoad? {
        guard let key = selectedCategoryKey else { return nil }
        return loadByKey[key]
    }

    var body: some View {
        NornirCard(padding: 14) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .center) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title)
                            .font(.subheadline.weight(.semibold))
                        Text(totalWeeklySets > 0
                             ? "已覆盖 \(trainedGroupCount)/6 大肌群 · 累计 \(totalWeeklySets) 组"
                             : "开始力量训练后自动点亮对应肌群")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                    }
                    Spacer()
                    if let key = selectedCategoryKey, let load = loadByKey[key], let onQuickTrainCategory {
                        Button {
                            onQuickTrainCategory(key)
                        } label: {
                            Label("练\(load.title)", systemImage: "plus")
                                .font(.caption.weight(.semibold))
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .foregroundStyle(.white)
                                .background(NornirTheme.categoryColor(for: load.colorToken), in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }

                HStack(spacing: 12) {
                    // Front & Back anatomical body figures
                    HStack(spacing: 8) {
                        AnatomicalBodyHeatmapCanvas(
                            side: .front,
                            loadByKey: loadByKey,
                            selectedCategoryKey: selectedCategoryKey
                        )
                        .frame(width: 72, height: 128)

                        AnatomicalBodyHeatmapCanvas(
                            side: .back,
                            loadByKey: loadByKey,
                            selectedCategoryKey: selectedCategoryKey
                        )
                        .frame(width: 72, height: 128)
                    }
                    .padding(.vertical, 6)
                    .padding(.horizontal, 8)
                    .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))

                    // Interactive 2x3 muscle region chips
                    LazyVGrid(
                        columns: [GridItem(.flexible(), spacing: 6), GridItem(.flexible(), spacing: 6)],
                        spacing: 6
                    ) {
                        ForEach(loads) { region in
                            let isSelected = selectedCategoryKey == region.categoryKey
                            let accent = NornirTheme.categoryColor(for: region.colorToken)
                            let hasWork = region.setsCount > 0

                            Button {
                                withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                    selectedCategoryKey = isSelected ? nil : region.categoryKey
                                }
                                hapticTick += 1
                            } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    HStack(spacing: 4) {
                                        Circle()
                                            .fill(hasWork ? accent : Color.secondary.opacity(0.35))
                                            .frame(width: 6, height: 6)
                                        Text(region.title)
                                            .font(.caption.weight(.semibold))
                                            .foregroundStyle(isSelected ? .white : .primary)
                                        Spacer(minLength: 0)
                                    }
                                    Text(hasWork ? "\(region.setsCount) 组" : "未练")
                                        .font(.caption2.weight(.medium))
                                        .foregroundStyle(
                                            isSelected
                                                ? .white.opacity(0.9)
                                                : (hasWork ? accent : Color(.tertiaryLabel))
                                        )
                                        .monospacedDigit()
                                }
                                .padding(.horizontal, 9)
                                .padding(.vertical, 7)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(
                                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                                        .fill(
                                            isSelected
                                                ? accent
                                                : (hasWork ? accent.opacity(0.11 + region.intensity * 0.10) : Color(.tertiarySystemGroupedBackground))
                                        )
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                if let activeLoad {
                    let accent = NornirTheme.categoryColor(for: activeLoad.colorToken)
                    HStack(spacing: 8) {
                        Text("\(activeLoad.title)部近 7 天：\(activeLoad.setsCount) 组")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(accent)
                            .monospacedDigit()
                        if activeLoad.totalVolume > 0 {
                            Text("· 容量 \(Int(activeLoad.totalVolume)) kg")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                        }
                        Text("· \(activeLoad.statusLabel)")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Spacer()
                        Button("取消选中") {
                            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                selectedCategoryKey = nil
                            }
                        }
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.secondary)
                    }
                }
            }
        }
        .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
    }
}

private struct AnatomicalBodyHeatmapCanvas: View {
    enum BodySide { case front, back }

    let side: BodySide
    let loadByKey: [String: MuscleRegionLoad]
    let selectedCategoryKey: String?

    private func fillStyle(for categoryKey: String) -> Color {
        guard let load = loadByKey[categoryKey] else {
            return Color.secondary.opacity(0.18)
        }
        let accent = NornirTheme.categoryColor(for: load.colorToken)
        if selectedCategoryKey == categoryKey {
            return accent
        }
        if load.setsCount == 0 {
            return Color.secondary.opacity(0.18)
        }
        return accent.opacity(0.32 + load.intensity * 0.63)
    }

    var body: some View {
        VStack(spacing: 3) {
            Canvas { context, size in
                let w = size.width
                let h = size.height
                let cx = w * 0.5
                let baseSilhouette = Color.secondary.opacity(0.16)

                // Head
                let headRect = CGRect(x: cx - w * 0.11, y: h * 0.02, width: w * 0.22, height: h * 0.12)
                context.fill(Path(ellipseIn: headRect), with: .color(baseSilhouette))

                // Neck
                let neckRect = CGRect(x: cx - w * 0.055, y: h * 0.135, width: w * 0.11, height: h * 0.045)
                context.fill(Path(roundedRect: neckRect, cornerRadius: 3), with: .color(baseSilhouette))

                // Shoulders (Deltoids)
                let shoulderColor = fillStyle(for: "cat-shoulders")
                let leftDelt = CGRect(x: cx - w * 0.36, y: h * 0.175, width: w * 0.15, height: h * 0.11)
                let rightDelt = CGRect(x: cx + w * 0.21, y: h * 0.175, width: w * 0.15, height: h * 0.11)
                context.fill(Path(roundedRect: leftDelt, cornerRadius: 7), with: .color(shoulderColor))
                context.fill(Path(roundedRect: rightDelt, cornerRadius: 7), with: .color(shoulderColor))

                // Arms (Biceps/Triceps + Forearms)
                let armsColor = fillStyle(for: "cat-arms")
                let leftUpperArm = CGRect(x: cx - w * 0.38, y: h * 0.275, width: w * 0.12, height: h * 0.18)
                let rightUpperArm = CGRect(x: cx + w * 0.26, y: h * 0.275, width: w * 0.12, height: h * 0.18)
                context.fill(Path(roundedRect: leftUpperArm, cornerRadius: 5), with: .color(armsColor))
                context.fill(Path(roundedRect: rightUpperArm, cornerRadius: 5), with: .color(armsColor))

                let leftForearm = CGRect(x: cx - w * 0.40, y: h * 0.445, width: w * 0.10, height: h * 0.15)
                let rightForearm = CGRect(x: cx + w * 0.30, y: h * 0.445, width: w * 0.10, height: h * 0.15)
                context.fill(Path(roundedRect: leftForearm, cornerRadius: 4), with: .color(armsColor.opacity(0.75)))
                context.fill(Path(roundedRect: rightForearm, cornerRadius: 4), with: .color(armsColor.opacity(0.75)))

                if side == .front {
                    // Chest (Left + Right Pecs)
                    let chestColor = fillStyle(for: "cat-chest")
                    let leftPec = CGRect(x: cx - w * 0.21, y: h * 0.185, width: w * 0.195, height: h * 0.13)
                    let rightPec = CGRect(x: cx + w * 0.015, y: h * 0.185, width: w * 0.195, height: h * 0.13)
                    context.fill(Path(roundedRect: leftPec, cornerRadius: 6), with: .color(chestColor))
                    context.fill(Path(roundedRect: rightPec, cornerRadius: 6), with: .color(chestColor))

                    // Core (Abs & Obliques)
                    let coreColor = fillStyle(for: "cat-core")
                    let absRect = CGRect(x: cx - w * 0.145, y: h * 0.33, width: w * 0.29, height: h * 0.195)
                    context.fill(Path(roundedRect: absRect, cornerRadius: 7), with: .color(coreColor))
                } else {
                    // Upper + Mid Back (Traps & Lats)
                    let backColor = fillStyle(for: "cat-back")
                    var lats = Path()
                    lats.move(to: CGPoint(x: cx - w * 0.22, y: h * 0.185))
                    lats.addLine(to: CGPoint(x: cx + w * 0.22, y: h * 0.185))
                    lats.addLine(to: CGPoint(x: cx + w * 0.17, y: h * 0.43))
                    lats.addLine(to: CGPoint(x: cx - w * 0.17, y: h * 0.43))
                    lats.closeSubpath()
                    context.fill(lats, with: .color(backColor))

                    // Lower Back / Core
                    let lowerBackRect = CGRect(x: cx - w * 0.14, y: h * 0.44, width: w * 0.28, height: h * 0.085)
                    context.fill(Path(roundedRect: lowerBackRect, cornerRadius: 5), with: .color(fillStyle(for: "cat-core")))
                }

                // Legs & Glutes
                let legsColor = fillStyle(for: "cat-legs")
                if side == .back {
                    // Glutes
                    let gluteL = CGRect(x: cx - w * 0.20, y: h * 0.535, width: w * 0.19, height: h * 0.11)
                    let gluteR = CGRect(x: cx + w * 0.01, y: h * 0.535, width: w * 0.19, height: h * 0.11)
                    context.fill(Path(roundedRect: gluteL, cornerRadius: 7), with: .color(legsColor))
                    context.fill(Path(roundedRect: gluteR, cornerRadius: 7), with: .color(legsColor))
                }

                let thighTop = side == .front ? h * 0.54 : h * 0.63
                let thighH = side == .front ? h * 0.24 : h * 0.16
                let leftThigh = CGRect(x: cx - w * 0.205, y: thighTop, width: w * 0.17, height: thighH)
                let rightThigh = CGRect(x: cx + w * 0.035, y: thighTop, width: w * 0.17, height: thighH)
                context.fill(Path(roundedRect: leftThigh, cornerRadius: 7), with: .color(legsColor))
                context.fill(Path(roundedRect: rightThigh, cornerRadius: 7), with: .color(legsColor))

                let leftCalf = CGRect(x: cx - w * 0.19, y: h * 0.80, width: w * 0.135, height: h * 0.17)
                let rightCalf = CGRect(x: cx + w * 0.055, y: h * 0.80, width: w * 0.135, height: h * 0.17)
                context.fill(Path(roundedRect: leftCalf, cornerRadius: 6), with: .color(legsColor.opacity(0.82)))
                context.fill(Path(roundedRect: rightCalf, cornerRadius: 6), with: .color(legsColor.opacity(0.82)))
            }

            Text(side == .front ? "正面" : "背面")
                .font(.system(size: 10, weight: .medium))
                .foregroundStyle(.tertiary)
        }
    }
}

// MARK: - Single Exercise History & Progress Curve Sheet

enum ExerciseChartMetric: String, CaseIterable, Identifiable {
    case maxWeight = "最大重量"
    case est1RM = "估算 1RM"
    case volume = "单次容量"

    var id: String { rawValue }
}

struct ExerciseHistorySheet: View {
    @Environment(\.dismiss) private var dismiss

    let equipmentKey: String
    let equipmentName: String
    let accentColor: Color
    let allLogs: [WorkoutSetLog]

    @State private var chartMetric: ExerciseChartMetric = .maxWeight
    @State private var selectedDate: Date? = nil

    private var progressionPoints: [ExerciseProgressPoint] {
        WorkoutAnalytics.exerciseProgression(logs: allLogs, equipmentKey: equipmentKey)
    }

    private var timedMatchedLogs: [WorkoutSetLog] {
        allLogs
            .filter { $0.matchesEquipment(remoteKey: equipmentKey, name: equipmentName) && ($0.phase != .strength || $0.unit == "min") }
            .sorted { $0.performedAt > $1.performedAt }
    }

    private var timedDailyPoints: [(dayKey: String, date: Date, totalMinutes: Double, count: Int)] {
        var byDay: [String: [WorkoutSetLog]] = [:]
        for log in timedMatchedLogs {
            byDay[log.dayKey, default: []].append(log)
        }
        return byDay.keys.sorted().compactMap { dk in
            guard let list = byDay[dk], let first = list.first else { return nil }
            let mins = list.reduce(0.0) { $0 + $1.durationMinutes }
            let dayDate = DayKeyFormatter.date(from: dk) ?? DayKeyFormatter.startOfDay(first.performedAt)
            return (dk, dayDate, mins, list.count)
        }
    }

    private var sessionsDescending: [(dayKey: String, logs: [WorkoutSetLog], maxWeight: Double, volume: Double, prevMaxWeight: Double?)] {
        let matching = allLogs.filter { $0.equipmentKey == equipmentKey && $0.phase == .strength }
        var byDay: [String: [WorkoutSetLog]] = [:]
        for log in matching {
            byDay[log.dayKey, default: []].append(log)
        }
        let sortedDays = byDay.keys.sorted() // ascending first to compute delta vs previous session
        var chronological: [(dayKey: String, logs: [WorkoutSetLog], maxWeight: Double, volume: Double, prevMaxWeight: Double?)] = []
        var lastMax: Double? = nil
        for dk in sortedDays {
            let dayLogs = (byDay[dk] ?? []).sorted { $0.performedAt < $1.performedAt }
            let maxW = dayLogs.map(\.weight).max() ?? 0
            let vol = dayLogs.reduce(0.0) { $0 + max(0, $1.weight) * Double(max(1, $1.reps)) }
            chronological.append((dk, dayLogs, maxW, vol, lastMax))
            lastMax = maxW
        }
        return chronological.reversed()
    }

    private var allTimeMaxWeight: Double {
        progressionPoints.map(\.maxWeight).max() ?? 0
    }

    private var allTimeBest1RM: Double {
        progressionPoints.map(\.estimated1RM).max() ?? 0
    }

    private var allTimeMaxVolume: Double {
        progressionPoints.map(\.totalVolume).max() ?? 0
    }

    private var unitLabel: String {
        allLogs.first(where: { $0.equipmentKey == equipmentKey && $0.phase == .strength })?.unit ?? "kg"
    }

    private var overallWeightGain: Double? {
        guard let first = progressionPoints.first, let last = progressionPoints.last, progressionPoints.count >= 2 else {
            return nil
        }
        return last.maxWeight - first.maxWeight
    }

    private func metricValue(for pt: ExerciseProgressPoint) -> Double {
        switch chartMetric {
        case .maxWeight: return pt.maxWeight
        case .est1RM: return pt.estimated1RM
        case .volume: return pt.totalVolume
        }
    }

    private var selectedPoint: ExerciseProgressPoint? {
        guard let selectedDate else { return nil }
        return progressionPoints.min {
            abs($0.date.timeIntervalSince(selectedDate)) < abs($1.date.timeIntervalSince(selectedDate))
        }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    if !progressionPoints.isEmpty {
                        summaryKPIsCard
                        progressionChartCard
                        sessionHistoryListCard
                    } else if !timedMatchedLogs.isEmpty {
                        timedSummaryKPIsCard
                        if timedDailyPoints.count >= 1 {
                            timedDurationChartCard
                        }
                        timedHistoryListCard
                    } else {
                        NornirEmptyState(
                            symbol: "chart.line.uptrend.xyaxis",
                            tint: accentColor,
                            title: "暂无「\(equipmentName)」的历史记录",
                            subtitle: "完成该项目的任意一次训练、热身或拉伸记录后，这里会自动统计历史趋势并保留每次明细。"
                        )
                    }
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle(equipmentName)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private var summaryKPIsCard: some View {
        NornirCard(padding: 14) {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Label("历史进步概览", systemImage: "trophy.fill")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(accentColor)
                    Spacer()
                    if let gain = overallWeightGain {
                        let sign = gain > 0 ? "+" : ""
                        let badgeColor: Color = gain > 0 ? NornirTheme.trainAccent : (gain < 0 ? .orange : .secondary)
                        Text("累计 \(sign)\(WorkoutSetLog.cleanNumber(gain)) \(unitLabel)")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(badgeColor)
                            .monospacedDigit()
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(badgeColor.opacity(0.12), in: Capsule())
                    }
                }

                LazyVGrid(
                    columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)],
                    spacing: 8
                ) {
                    kpiCell(
                        title: "历史最大重量",
                        value: "\(WorkoutSetLog.cleanNumber(allTimeMaxWeight)) \(unitLabel)",
                        tint: accentColor
                    )
                    kpiCell(
                        title: "估算最佳 1RM",
                        value: "\(WorkoutSetLog.cleanNumber(allTimeBest1RM)) \(unitLabel)",
                        tint: .orange
                    )
                    kpiCell(
                        title: "单次最高容量",
                        value: "\(Int(allTimeMaxVolume.rounded())) \(unitLabel)",
                        tint: NornirTheme.categoryColor(for: "sky")
                    )
                    kpiCell(
                        title: "累计训练天数",
                        value: "\(progressionPoints.count) 次",
                        tint: NornirTheme.trainAccent
                    )
                }
            }
        }
    }

    private func kpiCell(title: String, value: String, tint: Color) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text(value)
                .font(.headline.weight(.bold))
                .fontDesign(.rounded)
                .foregroundStyle(tint)
                .monospacedDigit()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(10)
        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private var progressionChartCard: some View {
        NornirCard(padding: 14) {
            VStack(alignment: .leading, spacing: 12) {
                Picker("进度指标", selection: $chartMetric) {
                    ForEach(ExerciseChartMetric.allCases) { metric in
                        Text(metric.rawValue).tag(metric)
                    }
                }
                .pickerStyle(.segmented)

                if let pt = selectedPoint ?? progressionPoints.last {
                    HStack(alignment: .firstTextBaseline) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(selectedPoint == nil ? "最近一次（\(pt.dayKey)）" : pt.dayKey)
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                            HStack(spacing: 8) {
                                Text("\(WorkoutSetLog.cleanNumber(metricValue(for: pt))) \(unitLabel)")
                                    .font(.headline.weight(.bold))
                                    .foregroundStyle(accentColor)
                                    .monospacedDigit()
                                if !pt.bestSetLabel.isEmpty {
                                    Text("最佳组 \(pt.bestSetLabel)")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .monospacedDigit()
                                }
                            }
                        }
                        Spacer()
                        Text("\(pt.setCount) 组")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                    }
                }

                Chart {
                    ForEach(progressionPoints) { pt in
                        AreaMark(
                            x: .value("日期", pt.date),
                            y: .value(chartMetric.rawValue, metricValue(for: pt))
                        )
                        .interpolationMethod(.catmullRom)
                        .foregroundStyle(
                            LinearGradient(
                                colors: [accentColor.opacity(0.24), accentColor.opacity(0.01)],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )

                        LineMark(
                            x: .value("日期", pt.date),
                            y: .value(chartMetric.rawValue, metricValue(for: pt))
                        )
                        .interpolationMethod(.catmullRom)
                        .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round))
                        .foregroundStyle(accentColor)

                        PointMark(
                            x: .value("日期", pt.date),
                            y: .value(chartMetric.rawValue, metricValue(for: pt))
                        )
                        .symbolSize(selectedPoint?.id == pt.id ? 64 : 30)
                        .foregroundStyle(accentColor)
                    }

                    if let pt = selectedPoint {
                        RuleMark(x: .value("选中", pt.date))
                            .foregroundStyle(Color.secondary.opacity(0.35))
                            .lineStyle(StrokeStyle(lineWidth: 1))
                    }
                }
                .chartXSelection(value: $selectedDate)
                .chartXAxis {
                    AxisMarks(values: .automatic(desiredCount: 4)) { _ in
                        AxisGridLine().foregroundStyle(Color.secondary.opacity(0.12))
                        AxisValueLabel(format: .dateTime.month().day())
                            .font(.caption2)
                    }
                }
                .chartYAxis {
                    AxisMarks(position: .leading, values: .automatic(desiredCount: 4)) { val in
                        AxisGridLine().foregroundStyle(Color.secondary.opacity(0.12))
                        AxisValueLabel {
                            if let num = val.as(Double.self) {
                                Text(WorkoutSetLog.cleanNumber(num))
                                    .font(.caption2)
                                    .monospacedDigit()
                            }
                        }
                    }
                }
                .frame(height: 190)

                Text("按住折线左右滑动可对照任意一天的最高组表现")
                    .font(.caption2)
                    .foregroundStyle(.tertiary)
            }
        }
    }

    private var sessionHistoryListCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("逐次训练历史记录")
                    .font(.headline)
                Spacer()
                Text("共 \(sessionsDescending.count) 次")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            }
            .padding(.horizontal, 2)

            ForEach(sessionsDescending, id: \.dayKey) { session in
                let delta = session.prevMaxWeight.map { session.maxWeight - $0 }
                let hasPR = session.logs.contains(where: \.isPR)

                NornirCard(padding: 14) {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text(session.dayKey)
                                .font(.subheadline.weight(.bold))
                                .monospacedDigit()

                            if hasPR {
                                Label("PR", systemImage: "crown.fill")
                                    .font(.caption2.weight(.bold))
                                    .foregroundStyle(.orange)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(Color.orange.opacity(0.14), in: Capsule())
                            }

                            Spacer()

                            if let delta {
                                let label: String = {
                                    if abs(delta) < 0.05 { return "与上次持平" }
                                    return delta > 0
                                        ? "↑ +\(WorkoutSetLog.cleanNumber(delta)) \(unitLabel)"
                                        : "↓ \(WorkoutSetLog.cleanNumber(delta)) \(unitLabel)"
                                }()
                                let color: Color = abs(delta) < 0.05 ? .secondary : (delta > 0 ? NornirTheme.trainAccent : .orange)
                                Text(label)
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(color)
                                    .monospacedDigit()
                                    .padding(.horizontal, 7)
                                    .padding(.vertical, 3)
                                    .background(color.opacity(0.12), in: Capsule())
                            }
                        }

                        Divider()

                        VStack(spacing: 5) {
                            ForEach(Array(session.logs.enumerated()), id: \.element.id) { idx, log in
                                HStack {
                                    Text("第 \(idx + 1) 组")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .frame(width: 48, alignment: .leading)
                                    Text(log.formattedSummary)
                                        .font(.subheadline.weight(.semibold))
                                        .monospacedDigit()
                                    if log.isPR {
                                        Image(systemName: "crown.fill")
                                            .font(.caption2)
                                            .foregroundStyle(.orange)
                                    }
                                    Spacer()
                                    if log.weight > 0 && log.unit != "min" {
                                        let est = WorkoutAnalytics.estimated1RM(weight: log.weight, reps: log.reps)
                                        Text("1RM \(WorkoutSetLog.cleanNumber(est))")
                                            .font(.caption2)
                                            .foregroundStyle(.tertiary)
                                            .monospacedDigit()
                                    }
                                }
                            }
                        }

                        if session.volume > 0 {
                            HStack {
                                Spacer()
                                Text("本次总容量 \(Int(session.volume.rounded())) \(unitLabel)")
                                    .font(.caption2.weight(.medium))
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                        }
                    }
                }
            }
        }
    }

    // MARK: - Timed / Light Phase (Warmup, Cardio, Stretch) History

    private var timedSummaryKPIsCard: some View {
        let totalCount = timedMatchedLogs.count
        let totalMinutes = timedMatchedLogs.reduce(0.0) { $0 + $1.durationMinutes }
        let totalDistance = timedMatchedLogs.reduce(0.0) { $0 + max(0, $1.distanceKm) }
        let avgMinutes = totalCount > 0 ? totalMinutes / Double(totalCount) : 0

        return NornirCard(padding: 14) {
            HStack(spacing: 10) {
                kpiTile(title: "累计打卡", value: "\(totalCount) 次", tint: accentColor)
                kpiTile(title: "累计时长", value: "\(WorkoutSetLog.cleanNumber(totalMinutes)) 分钟", tint: .primary)
                if totalDistance > 0 {
                    kpiTile(title: "累计距离", value: "\(WorkoutSetLog.cleanNumber(totalDistance)) km", tint: .primary)
                } else {
                    kpiTile(title: "平均单次", value: "\(WorkoutSetLog.cleanNumber(avgMinutes)) 分钟", tint: .primary)
                }
            }
        }
    }

    private var timedDurationChartCard: some View {
        NornirCard(padding: 16) {
            VStack(alignment: .leading, spacing: 10) {
                Text("时长趋势（分钟）")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.secondary)

                Chart(timedDailyPoints.suffix(14), id: \.dayKey) { pt in
                    BarMark(
                        x: .value("日期", pt.date, unit: .day),
                        y: .value("分钟", pt.totalMinutes)
                    )
                    .foregroundStyle(accentColor.gradient)
                    .cornerRadius(6)
                }
                .chartXAxis {
                    AxisMarks(values: .automatic(desiredCount: 5)) { _ in
                        AxisValueLabel(format: .dateTime.month().day())
                            .font(.caption2)
                    }
                }
                .chartYAxis {
                    AxisMarks(position: .leading, values: .automatic(desiredCount: 4)) { value in
                        AxisGridLine().foregroundStyle(Color.secondary.opacity(0.12))
                        AxisValueLabel {
                            if let v = value.as(Double.self) {
                                Text(WorkoutSetLog.cleanNumber(v))
                                    .font(.caption2)
                                    .monospacedDigit()
                            }
                        }
                    }
                }
                .frame(height: 160)
            }
        }
    }

    private var timedHistoryListCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("历史打卡明细")
                    .font(.headline)
                Spacer()
                Text("共 \(timedMatchedLogs.count) 次")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            }
            .padding(.horizontal, 2)

            NornirCard(padding: 14) {
                VStack(spacing: 0) {
                    ForEach(Array(timedMatchedLogs.prefix(30).enumerated()), id: \.element.id) { idx, log in
                        if idx > 0 {
                            Divider().padding(.vertical, 8)
                        }
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                Text(log.dayKey)
                                    .font(.subheadline.weight(.semibold))
                                    .monospacedDigit()
                                Text(DayKeyFormatter.timeString(for: log.performedAt))
                                    .font(.caption)
                                    .foregroundStyle(.tertiary)
                                    .monospacedDigit()
                                Spacer()
                                Text(log.formattedSummary)
                                    .font(.subheadline.weight(.bold))
                                    .foregroundStyle(accentColor)
                                    .monospacedDigit()
                            }
                            if log.equipmentNameSnapshot != equipmentName {
                                Text("含：\(log.equipmentNameSnapshot)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            if !log.note.isEmpty {
                                Text(log.note)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
        }
    }
}
