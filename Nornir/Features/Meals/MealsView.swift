import PhotosUI
import SwiftData
import SwiftUI
import UIKit

private struct ManualMealRequest: Identifiable {
    let id = UUID()
    let targetDate: Date
    let initialMealType: MealType?
}

struct MealsView: View {
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Query(sort: \MealRecord.occurredAt, order: .reverse) private var allMeals: [MealRecord]
    @Query(sort: \WorkoutSetLog.performedAt, order: .reverse) private var allWorkoutLogs: [WorkoutSetLog]
    @Query(sort: \WorkoutSession.updatedAt, order: .reverse) private var allWorkoutSessions: [WorkoutSession]
    @Query(sort: \BodyMetricRecord.recordedAt, order: .reverse) private var bodyRecords: [BodyMetricRecord]

    @Binding var selectedDate: Date
    let onOpenAssistant: () -> Void
    let onOpenSettings: () -> Void
    let onOpenAISettings: () -> Void
    let onOpenMealsGoal: () -> Void
    var onOpenTrain: () -> Void = {}

    @ScaledMetric(relativeTo: .largeTitle) private var calorieSize = 54.0
    @State private var config = AIConfigStore.shared
    @State private var showCamera = false
    @State private var selectedPhotoItem: PhotosPickerItem? = nil
    @State private var showPhotoPicker = false
    @State private var manualMealRequest: ManualMealRequest? = nil
    @State private var activeMealDetail: MealRecord? = nil
    @State private var showDatePickerSheet = false

    @State private var pendingImageForConsent: UIImage? = nil
    @State private var showPrivacyConsentAlert = false
    @State private var showMissingKeyAlert = false
    @State private var errorMessage: String? = nil
    @State private var hapticSoftCount = 0
    @State private var hapticSuccessCount = 0

    private var calendar: Calendar {
        var cal = Calendar.current
        cal.firstWeekday = 2
        return cal
    }

    private var selectedDayKey: String {
        DayKeyFormatter.dayKey(for: selectedDate)
    }

    private var isViewingToday: Bool {
        calendar.isDateInToday(selectedDate)
    }

    private var loggedDayKeys: Set<String> {
        Set(allMeals.map(\.dayKey))
    }

    private var dayMeals: [MealRecord] {
        allMeals
            .filter { $0.dayKey == selectedDayKey }
            .sorted { $0.occurredAt < $1.occurredAt }
    }

    private var mealsByType: [MealType: [MealRecord]] {
        Dictionary(grouping: dayMeals, by: \.mealType)
    }

    private var effectiveDayMeals: [MealRecord] {
        dayMeals.filter { $0.status == .completed || $0.status == .manual }
    }

    private var totalCalories: Double {
        effectiveDayMeals.reduce(0) { $0 + $1.effectiveCalories }
    }

    private var totalProtein: Double {
        effectiveDayMeals.reduce(0) { $0 + $1.effectiveProtein }
    }

    private var totalCarbs: Double {
        effectiveDayMeals.reduce(0) { $0 + $1.effectiveCarbs }
    }

    private var totalFat: Double {
        effectiveDayMeals.reduce(0) { $0 + $1.effectiveFat }
    }

    private var effectiveBodyWeightKg: Double {
        WorkoutCalorieEstimator.effectiveBodyWeightKg(
            latestRecordedKg: bodyRecords.first(where: \.hasWeight)?.weightKg,
            sex: config.bodySex
        )
    }

    private var dayWorkoutBurn: DailyWorkoutBurnSummary {
        let dayLogs = allWorkoutLogs.filter { $0.dayKey == selectedDayKey }
        let daySessions = allWorkoutSessions.filter { $0.dayKey == selectedDayKey }
        return WorkoutCalorieEstimator.dailyBurnSummary(
            logs: dayLogs,
            sessions: daySessions,
            bodyWeightKg: effectiveBodyWeightKg
        )
    }

    private var frequentMeals: [MealRecord] {
        var seen = Set<String>()
        var list: [MealRecord] = []
        for meal in allMeals where meal.status == .completed || meal.status == .manual {
            let key = meal.title.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !key.isEmpty, meal.effectiveCalories > 0, seen.insert(key).inserted else { continue }
            list.append(meal)
            if list.count >= 6 { break }
        }
        return list
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: NornirTheme.spacingMD) {
                    weeklyCalendarCard
                    dailyNutritionCard
                    mealSlotsCard
                    if !frequentMeals.isEmpty {
                        quickRepeatSection
                    }
                }
                .padding(.horizontal, NornirTheme.spacingMD)
                .padding(.top, 8)
                .padding(.bottom, 36)
            }
            .background(NornirTheme.dashboardBackground(.meals))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                NornirDashboardToolbar(
                    title: NornirTab.meals.title,
                    shortcut: config.snapshot.isConfigured
                        ? L10n.pick(zhHans: "拍照", zhHant: "拍照", en: "Photo", ja: "撮影")
                        : L10n.pick(zhHans: "记餐", zhHant: "記餐", en: "Log", ja: "記録"),
                    onShortcut: {
                        hapticSoftCount += 1
                        if config.snapshot.isConfigured {
                            triggerCameraOrPicker()
                        } else {
                            openManualSheet(for: activeMealNudgeNow.map { mealType(for: $0.slot) })
                        }
                    },
                    onOpenAssistant: onOpenAssistant,
                    onOpenSettings: onOpenSettings
                )
            }
            .photosPicker(isPresented: $showPhotoPicker, selection: $selectedPhotoItem, matching: .images)
            .onChange(of: selectedPhotoItem) { _, newItem in
                guard let newItem else { return }
                Task {
                    if let data = try? await newItem.loadTransferable(type: Data.self),
                       let image = UIImage(data: data) {
                        handleCapturedImage(image)
                    }
                    selectedPhotoItem = nil
                }
            }
            .fullScreenCover(isPresented: $showCamera) {
                CameraCaptureSheet { image in
                    handleCapturedImage(image)
                }
                .ignoresSafeArea()
            }
            .sheet(item: $manualMealRequest) { req in
                ManualMealSheet(
                    targetDate: req.targetDate,
                    initialMealType: req.initialMealType
                )
            }
            .sheet(item: $activeMealDetail) { meal in
                MealDetailSheet(meal: meal)
            }
            .sheet(isPresented: $showDatePickerSheet) {
                MealDatePickerSheet(selectedDate: $selectedDate)
            }
            .alert("允许使用 \(config.provider.title) 识别餐食照片？", isPresented: $showPrivacyConsentAlert) {
                Button("允许并继续") {
                    config.setConsent(true, for: .mealPhoto)
                    if let img = pendingImageForConsent {
                        pendingImageForConsent = nil
                        startAsyncMealAnalysis(image: img)
                    }
                }
                Button("取消", role: .cancel) {
                    pendingImageForConsent = nil
                }
            } message: {
                Text("Nornir 会将你拍摄的餐食照片直接发送至你配置的第三方 AI 服务商（\(config.provider.title) · \(config.snapshot.displayHost)）用于估算热量和营养成分，不会经过任何中间服务器。")
            }
            .alert("尚未配置 AI 模型 Key", isPresented: $showMissingKeyAlert) {
                Button("去设置填写 Key") {
                    onOpenAISettings()
                }
                Button("改用手动 / 扫码记录") {
                    openManualSheet(for: nil)
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("拍照识图与 AI 助手支持自带 OpenAI、DeepSeek 或豆包 API Key；不填 Key 也可随时使用手动或扫码记餐。")
            }
            .alert("提示", isPresented: Binding(
                get: { errorMessage != nil },
                set: { if !$0 { errorMessage = nil } }
            )) {
                Button("知道了", role: .cancel) {}
            } message: {
                Text(errorMessage ?? "")
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticSoftCount)
            .sensoryFeedback(.success, trigger: hapticSuccessCount)
            .onChange(of: allMeals.count) { _, _ in
                WidgetSyncService.publishSnapshot(in: modelContext)
            }
        }
    }

    private var activeMealNudgeNow: ActiveMealNudge? {
        guard isViewingToday else { return nil }
        let valid = allMeals.filter { $0.status != .failed }
        let schedule = LearnedMealSchedule.learn(from: valid.map { MealTimeSample(mealTypeRaw: $0.mealTypeRaw, occurredAt: $0.occurredAt) })
        let loggedToday = Set(valid.filter { $0.dayKey == selectedDayKey }.map(\.mealTypeRaw))
        return schedule.activeMealNudge(at: Date(), loggedMealTypesToday: loggedToday)
    }

    private func mealType(for slot: MealtimeSlot) -> MealType {
        switch slot {
        case .breakfast: return .breakfast
        case .lunch: return .lunch
        case .dinner: return .dinner
        }
    }

    private var weeklyCalendarCard: some View {
        let logged = loggedDayKeys
        return VStack(spacing: 4) {
            NornirPeriodHeader(
                tab: .meals, date: selectedDate, actionTitle: L10n.t("饮食目标"),
                onCalendar: {
                    hapticSoftCount += 1
                    showDatePickerSheet = true
                },
                onAction: onOpenMealsGoal,
                onReset: {
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) { selectedDate = Date() }
                }
            )
            NornirWeekStrip(tab: .meals, selection: $selectedDate) { date in
                Circle()
                    .fill(logged.contains(DayKeyFormatter.dayKey(for: date)) ? NornirTheme.mealsAccent : .clear)
                    .frame(width: 5, height: 5)
            }
        }
    }

    // MARK: - Daily nutrition

    private var dailyNutritionCard: some View {
        let baseGoal = max(500, Double(config.dailyCalorieGoal))
        let burn = dayWorkoutBurn
        let workoutBurnKcal = Int(burn.totalBurnedKcal.rounded())
        let bonusBurn = config.includeWorkoutCaloriesInBudget ? burn.totalBurnedKcal : 0
        let effectiveGoal = baseGoal + bonusBurn
        let progress = min(1.0, totalCalories / effectiveGoal)
        let remaining = Int((effectiveGoal - totalCalories).rounded())
        let isOver = totalCalories > effectiveGoal
        let isAIConfigured = config.snapshot.isConfigured

        let headlineText: String = {
            if isOver {
                return L10n.pick(
                    zhHans: "已超出 \(abs(remaining).formatted()) kcal",
                    zhHant: "已超出 \(abs(remaining).formatted()) kcal",
                    en: "Over by \(abs(remaining).formatted()) kcal",
                    ja: "\(abs(remaining).formatted()) kcal 超過"
                )
            }
            if remaining == 0 { return L10n.t("已达到热量目标") }
            return L10n.pick(
                zhHans: "还可摄入 \(remaining.formatted()) kcal",
                zhHant: "還可攝取 \(remaining.formatted()) kcal",
                en: "\(remaining.formatted()) kcal left",
                ja: "あと \(remaining.formatted()) kcal"
            )
        }()

        let goalSubtitleText: String = {
            if workoutBurnKcal > 0 && config.includeWorkoutCaloriesInBudget {
                return L10n.pick(
                    zhHans: "基础 \(config.dailyCalorieGoal.formatted()) + 运动 \(workoutBurnKcal.formatted()) · 蛋白 \(config.dailyProteinGoal)g",
                    zhHant: "基礎 \(config.dailyCalorieGoal.formatted()) + 運動 \(workoutBurnKcal.formatted()) · 蛋白 \(config.dailyProteinGoal)g",
                    en: "Base \(config.dailyCalorieGoal.formatted()) + Active \(workoutBurnKcal.formatted()) · \(config.dailyProteinGoal)g P",
                    ja: "基準 \(config.dailyCalorieGoal.formatted()) + 運動 \(workoutBurnKcal.formatted()) · P \(config.dailyProteinGoal)g"
                )
            }
            return L10n.pick(
                zhHans: "目标 \(config.dailyCalorieGoal.formatted()) kcal · 蛋白 \(config.dailyProteinGoal)g",
                zhHant: "目標 \(config.dailyCalorieGoal.formatted()) kcal · 蛋白 \(config.dailyProteinGoal)g",
                en: "Goal \(config.dailyCalorieGoal.formatted()) kcal · \(config.dailyProteinGoal)g protein",
                ja: "目標 \(config.dailyCalorieGoal.formatted()) kcal · P \(config.dailyProteinGoal)g"
            )
        }()

        let intakeLabel = isViewingToday
            ? L10n.pick(zhHans: "今日摄入", zhHant: "今日攝取", en: "Today’s intake", ja: "今日の摂取量")
            : DayKeyFormatter.shortDateTitle(for: selectedDate)

        return VStack(spacing: 20) {
            Button(action: onOpenMealsGoal) {
                VStack(spacing: 14) {
                    ZStack {
                        NornirHeroArt(.meals)
                            .frame(height: 184)
                        Circle()
                            .stroke(NornirTheme.mealsAccent.opacity(0.12), lineWidth: 13)
                        Circle()
                            .trim(from: 0, to: progress)
                            .stroke(
                                isOver ? AnyShapeStyle(Color.red) : AnyShapeStyle(AngularGradient(
                                    colors: [.orange, .yellow, .orange, NornirTheme.mealsAccent], center: .center
                                )),
                                style: StrokeStyle(lineWidth: 13, lineCap: .round)
                            )
                            .rotationEffect(.degrees(-90))
                            .animation(NornirMotion.standard(reduceMotion: reduceMotion), value: progress)
                    }
                    .frame(height: 188)
                    .padding(.vertical, 8)

                    VStack(spacing: 3) {
                        Text(intakeLabel)
                            .font(.headline)
                            .foregroundStyle(.secondary)
                        HStack(alignment: .firstTextBaseline, spacing: 8) {
                            Text(Int(totalCalories.rounded()), format: .number)
                                .font(.system(size: calorieSize, weight: .bold, design: .rounded))
                                .contentTransition(.numericText(value: totalCalories))
                            Text("kcal")
                                .font(.title2.weight(.semibold))
                                .foregroundStyle(.secondary)
                        }
                        .monospacedDigit()
                        .lineLimit(1)
                        .minimumScaleFactor(0.65)
                        HStack(spacing: 4) {
                            Text(headlineText)
                                .monospacedDigit()
                            Image(systemName: "chevron.right")
                                .font(.caption2.bold())
                        }
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(isOver ? Color.red : NornirTheme.mealsAccent)
                        Text(goalSubtitleText)
                            .font(.caption)
                            .foregroundStyle(NornirTheme.secondaryLabel)
                            .monospacedDigit()
                    }
                    .multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("调整每日热量与蛋白质目标")

            HStack(spacing: 24) {
                macroColumn(title: "蛋白质", value: totalProtein, goal: Double(config.dailyProteinGoal), color: NornirTheme.proteinColor)
                macroColumn(title: "碳水", value: totalCarbs, goal: 220, color: NornirTheme.carbsColor)
                macroColumn(title: "脂肪", value: totalFat, goal: 65, color: NornirTheme.fatColor)
            }

            if workoutBurnKcal > 0 {
                let netKcal = Int((totalCalories - burn.totalBurnedKcal).rounded())
                Button {
                    hapticSoftCount += 1
                    onOpenTrain()
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "flame.fill")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(NornirTheme.trainAccent)
                        Text(L10n.pick(
                            zhHans: "运动消耗 \(workoutBurnKcal.formatted()) kcal",
                            zhHant: "運動消耗 \(workoutBurnKcal.formatted()) kcal",
                            en: "Workout Burn \(workoutBurnKcal.formatted()) kcal",
                            ja: "運動消費 \(workoutBurnKcal.formatted()) kcal"
                        ))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.primary)
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                        Spacer(minLength: 4)
                        Text(L10n.pick(
                            zhHans: "净摄入 \(netKcal.formatted()) kcal",
                            zhHant: "淨攝取 \(netKcal.formatted()) kcal",
                            en: "Net \(netKcal.formatted()) kcal",
                            ja: "純摂取 \(netKcal.formatted()) kcal"
                        ))
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                            .lineLimit(1)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 9, weight: .semibold))
                            .foregroundStyle(.tertiary)
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background(NornirTheme.trainAccent.opacity(0.09), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("查看当日训练记录，运动消耗 \(workoutBurnKcal) 千卡")
            }

            VStack(spacing: 10) {
                if isAIConfigured {
                    Button {
                        hapticSoftCount += 1
                        triggerCameraOrPicker()
                    } label: {
                        Label("拍餐算卡", systemImage: "camera.fill")
                            .font(.headline)
                            .frame(maxWidth: .infinity, minHeight: 30)
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .buttonBorderShape(.capsule)
                    .tint(NornirTheme.mealsFilledAccent)

                    HStack(spacing: 0) {
                        Button {
                            hapticSoftCount += 1
                            showPhotoPicker = true
                        } label: {
                            Label("相册识餐", systemImage: "photo")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.primary)
                                .frame(maxWidth: .infinity, minHeight: 34)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        Divider().frame(height: 16)

                        Button {
                            hapticSoftCount += 1
                            openManualSheet(for: nil)
                        } label: {
                            Label("手动 / 扫码", systemImage: "barcode.viewfinder")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.primary)
                                .frame(maxWidth: .infinity, minHeight: 34)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                } else {
                    Button {
                        hapticSoftCount += 1
                        openManualSheet(for: nil)
                    } label: {
                        Label("手动 / 扫码记餐", systemImage: "plus")
                            .font(.headline)
                            .frame(maxWidth: .infinity, minHeight: 30)
                    }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .buttonBorderShape(.capsule)
                    .tint(NornirTheme.mealsFilledAccent)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.bottom, 8)
    }

    private func macroColumn(title: String, value: Double, goal: Double, color: Color) -> some View {
        let ratio = min(1.0, value / max(1, goal))
        return VStack(spacing: 6) {
            Text(L10n.t(title))
                .font(.subheadline)
                .foregroundStyle(NornirTheme.secondaryLabel)
            Text("\(Int(value.rounded())) g")
                .font(.system(.title3, design: .rounded, weight: .semibold))
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .monospacedDigit()
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(color.opacity(0.14))
                    Capsule().fill(color).frame(width: geo.size.width * ratio)
                }
            }
            .frame(height: 5)
        }
    }

    // MARK: - Card C: Structured 4 Meal Slots (Breakfast / Lunch / Dinner / Snack)

    private var mealSlotsCard: some View {
        let nudge = activeMealNudgeNow
        return NornirCard(padding: 0) {
            VStack(spacing: 0) {
                ForEach(Array(MealType.allCases.enumerated()), id: \.element.id) { idx, type in
                    let slotMeals = mealsByType[type] ?? []
                    mealSlotSection(type: type, meals: slotMeals, suggested: nudge.map { mealType(for: $0.slot) == type } ?? false)

                    if idx < MealType.allCases.count - 1 {
                        Divider().padding(.leading, 52)
                    }
                }
            }
        }
    }

    private func mealSlotSection(type: MealType, meals: [MealRecord], suggested: Bool) -> some View {
        let slotCalories = meals
            .filter { $0.status == .completed || $0.status == .manual }
            .reduce(0.0) { $0 + $1.effectiveCalories }

        return VStack(spacing: 0) {
            HStack(spacing: 12) {
                Image(systemName: type.symbolName)
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(NornirTheme.mealsAccent)
                    .frame(width: 28, height: 28)

                Text(type.title)
                    .font(.body.weight(.semibold))
                    .foregroundStyle(.primary)

                Spacer(minLength: 8)

                if slotCalories > 0 {
                    Text("\(Int(slotCalories.rounded())) kcal")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }

                Button {
                    hapticSoftCount += 1
                    openManualSheet(for: type)
                } label: {
                    HStack(spacing: 4) {
                        if suggested {
                            Text(L10n.pick(zhHans: "现在记", zhHant: "現在記", en: "Log now", ja: "今すぐ記録"))
                                .font(.caption.weight(.semibold))
                        }
                        Image(systemName: "plus")
                            .font(.subheadline.weight(.semibold))
                    }
                        .foregroundStyle(NornirTheme.mealsAccent)
                        .padding(.horizontal, 8)
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("添加\(type.title)")
            }
            .padding(.leading, 16)
            .padding(.trailing, 4)
            .frame(minHeight: 56)

            if !meals.isEmpty {
                VStack(spacing: 0) {
                    ForEach(Array(meals.enumerated()), id: \.element.id) { mealIdx, meal in
                        if mealIdx > 0 {
                            Divider().padding(.leading, 56)
                        }
                        mealSlotItemRow(meal)
                    }
                }
                .padding(.bottom, 6)
            }
        }
    }

    private func mealSlotItemRow(_ meal: MealRecord) -> some View {
        Button {
            activeMealDetail = meal
        } label: {
            HStack(spacing: 10) {
                if let data = meal.photoData, let uiImg = UIImage(data: data) {
                    Image(uiImage: uiImg)
                        .resizable()
                        .scaledToFill()
                        .frame(width: 40, height: 40)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                } else {
                    Color.clear
                        .frame(width: 28, height: 1)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(meal.title)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.primary)
                        .lineLimit(1)

                    if meal.status == .pending {
                        HStack(spacing: 4) {
                            ProgressView().controlSize(.mini)
                            Text("正在识别…")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    } else if meal.status == .failed {
                        Text("识别失败 · 点此重试或手动编辑")
                            .font(.caption)
                            .foregroundStyle(.red)
                    } else {
                        Text("蛋白 \(Int(meal.effectiveProtein.rounded()))g · 碳水 \(Int(meal.effectiveCarbs.rounded()))g · 脂肪 \(Int(meal.effectiveFat.rounded()))g")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .monospacedDigit()
                            .lineLimit(1)
                    }
                }

                Spacer(minLength: 8)

                if meal.status == .completed || meal.status == .manual {
                    Text("\(Int(meal.effectiveCalories.rounded())) kcal")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.primary)
                        .monospacedDigit()
                }

                Image(systemName: "chevron.right")
                    .font(.caption2.weight(.semibold))
                    .foregroundStyle(.tertiary)
            }
            .padding(.leading, meal.photoData != nil ? 16 : 28)
            .padding(.trailing, 16)
            .padding(.vertical, 8)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button("再记一份", systemImage: "doc.on.doc") {
                duplicateMeal(meal)
            }
            Button("删除", systemImage: "trash", role: .destructive) {
                modelContext.delete(meal)
                try? modelContext.save()
            }
        }
    }

    // MARK: - Section D: Frequent Meals Quick Repeat

    private var quickRepeatSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("常吃复记")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)
                .padding(.leading, 4)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(frequentMeals) { sample in
                        Button {
                            duplicateMeal(sample)
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: "plus.circle.fill")
                                    .foregroundStyle(NornirTheme.mealsAccent)
                                Text(sample.title)
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)
                                Text("\(Int(sample.effectiveCalories.rounded())) kcal")
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                            .font(.caption.weight(.medium))
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(Color(.secondarySystemGroupedBackground), in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    // MARK: - Actions & Async Photo Analysis

    private func openManualSheet(for mealType: MealType?) {
        manualMealRequest = ManualMealRequest(
            targetDate: combineDateWithCurrentTime(selectedDate),
            initialMealType: mealType
        )
    }

    private func triggerCameraOrPicker() {
        if UIImagePickerController.isSourceTypeAvailable(.camera) {
            showCamera = true
        } else {
            showPhotoPicker = true
        }
    }

    private func handleCapturedImage(_ image: UIImage) {
        guard config.snapshot.isConfigured else {
            showMissingKeyAlert = true
            return
        }
        if !config.hasAcceptedConsent(for: .mealPhoto) {
            pendingImageForConsent = image
            showPrivacyConsentAlert = true
            return
        }
        startAsyncMealAnalysis(image: image)
    }

    private func startAsyncMealAnalysis(image: UIImage) {
        guard let storagePhoto = AIVisionService.compressPhoto(image) else {
            errorMessage = "图片处理失败，请重新拍摄。"
            return
        }
        let visionUploadPhoto = AIVisionService.compressPhotoForVision(image) ?? storagePhoto

        let mealDate = combineDateWithCurrentTime(selectedDate)
        let pendingMeal = MealRecord(
            occurredAt: mealDate,
            mealType: .suggested(for: mealDate),
            title: "正在识别餐食…",
            status: .pending,
            aiSummary: "正在由 \(config.provider.title) 结合本地识字精准估算热量",
            photoData: storagePhoto
        )
        modelContext.insert(pendingMeal)
        try? modelContext.save()

        let snapshot = config.snapshot
        let mealID = pendingMeal.id

        Task {
            do {
                let ocrText = await AIVisionService.extractMealOCRText(from: image)
                let result = try await AIVisionService.analyzeMealPhoto(
                    imageData: visionUploadPhoto,
                    ocrText: ocrText,
                    config: snapshot
                )
                await MainActor.run {
                    let descriptor = FetchDescriptor<MealRecord>(predicate: #Predicate { $0.id == mealID })
                    if let record = try? modelContext.fetch(descriptor).first {
                        record.title = result.title
                        record.items = result.items
                        record.baseCalories = result.totalCalories
                        record.baseProtein = result.totalProtein
                        record.baseCarbs = result.totalCarbs
                        record.baseFat = result.totalFat
                        record.aiSummary = result.summary
                        record.confidenceNote = result.confidenceNote
                        record.status = .completed
                        try? modelContext.save()
                        hapticSuccessCount += 1

                        Task {
                            let synced = await HealthKitSyncService.shared.syncMeal(record)
                            if synced {
                                record.syncedToHealthKit = true
                                try? modelContext.save()
                            }
                        }
                    }
                }
            } catch {
                await MainActor.run {
                    let descriptor = FetchDescriptor<MealRecord>(predicate: #Predicate { $0.id == mealID })
                    if let record = try? modelContext.fetch(descriptor).first {
                        record.title = "拍照识图失败（点此重试或手动填）"
                        record.aiSummary = error.localizedDescription
                        record.status = .failed
                        try? modelContext.save()
                    }
                }
            }
        }
    }

    private func duplicateMeal(_ sample: MealRecord) {
        let mealDate = combineDateWithCurrentTime(selectedDate)
        let copy = MealRecord(
            occurredAt: mealDate,
            mealType: sample.mealType,
            title: sample.title,
            status: .manual,
            baseCalories: sample.baseCalories,
            baseProtein: sample.baseProtein,
            baseCarbs: sample.baseCarbs,
            baseFat: sample.baseFat,
            portionMultiplier: sample.portionMultiplier,
            items: sample.items,
            aiSummary: sample.aiSummary,
            confidenceNote: "复用历史餐食",
            photoData: sample.photoData
        )
        modelContext.insert(copy)
        try? modelContext.save()
        hapticSuccessCount += 1
    }

    private func combineDateWithCurrentTime(_ date: Date) -> Date {
        let cal = Calendar.current
        let nowComps = cal.dateComponents([.hour, .minute], from: Date())
        return cal.date(
            bySettingHour: nowComps.hour ?? 12,
            minute: nowComps.minute ?? 0,
            second: 0,
            of: DayKeyFormatter.startOfDay(date)
        ) ?? date
    }
}

private struct MealDatePickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var selectedDate: Date

    var body: some View {
        NavigationStack {
            VStack(spacing: 12) {
                DatePicker(
                    "选择日期",
                    selection: $selectedDate,
                    displayedComponents: [.date]
                )
                .datePickerStyle(.graphical)
                .tint(NornirTheme.mealsAccent)
                .padding(.horizontal, 12)
                Spacer(minLength: 0)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("选择饮食日期")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("今天") {
                        selectedDate = Date()
                        dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium])
        .presentationDragIndicator(.visible)
    }
}
