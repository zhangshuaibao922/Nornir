import PhotosUI
import SwiftData
import SwiftUI
import UIKit

struct MealsView: View {
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Query(sort: \MealRecord.occurredAt, order: .reverse) private var allMeals: [MealRecord]

    @Binding var selectedDate: Date
    let onOpenAssistant: () -> Void
    let onOpenSettings: () -> Void
    let onOpenAISettings: () -> Void
    let onOpenMealsGoal: () -> Void

    @State private var config = AIConfigStore.shared
    @State private var showCamera = false
    @State private var selectedPhotoItem: PhotosPickerItem? = nil
    @State private var showPhotoPicker = false
    @State private var showManualSheet = false
    @State private var activeMealDetail: MealRecord? = nil

    @State private var pendingImageForConsent: UIImage? = nil
    @State private var showPrivacyConsentAlert = false
    @State private var showMissingKeyAlert = false
    @State private var errorMessage: String? = nil
    @State private var hapticSuccessCount = 0

    private var selectedDayKey: String {
        DayKeyFormatter.dayKey(for: selectedDate)
    }

    private var dayMeals: [MealRecord] {
        allMeals
            .filter { $0.dayKey == selectedDayKey }
            .sorted { $0.occurredAt < $1.occurredAt }
    }

    private var totalCalories: Double {
        dayMeals.reduce(0) { $0 + $1.effectiveCalories }
    }

    private var totalProtein: Double {
        dayMeals.reduce(0) { $0 + $1.effectiveProtein }
    }

    private var totalCarbs: Double {
        dayMeals.reduce(0) { $0 + $1.effectiveCarbs }
    }

    private var totalFat: Double {
        dayMeals.reduce(0) { $0 + $1.effectiveFat }
    }

    private var frequentMeals: [MealRecord] {
        var seen = Set<String>()
        var list: [MealRecord] = []
        for meal in allMeals where meal.status == .completed || meal.status == .manual {
            let key = meal.title.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !key.isEmpty, meal.effectiveCalories > 0, seen.insert(key).inserted else { continue }
            list.append(meal)
            if list.count >= 5 { break }
        }
        return list
    }

    var body: some View {
        NavigationStack {
            ZStack(alignment: .bottomTrailing) {
                ScrollView {
                    VStack(spacing: NornirTheme.spacingMD) {
                        daySwitcherBar
                        dailyNutritionCard
                        if !frequentMeals.isEmpty {
                            quickRepeatRow
                        }
                        mealsListSection
                    }
                    .padding(.horizontal, NornirTheme.spacingMD)
                    .padding(.top, 8)
                    .padding(.bottom, 128)
                }
                .background(Color(.systemGroupedBackground))

                // Floating Liquid Glass capture bar
                GlassEffectContainer(spacing: 10) {
                    HStack(spacing: 10) {
                        Button {
                            showManualSheet = true
                        } label: {
                            Label("手动/扫码", systemImage: "barcode.viewfinder")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.primary)
                                .padding(.horizontal, 14)
                                .padding(.vertical, 13)
                        }
                        .tint(.primary)
                        .glassEffect(.regular.interactive(), in: .capsule)
                        .accessibilityLabel("手动记餐或扫条形码")

                        Button {
                            showPhotoPicker = true
                        } label: {
                            Image(systemName: "photo")
                                .font(.headline)
                                .foregroundStyle(.primary)
                                .frame(width: 46, height: 46)
                        }
                        .tint(.primary)
                        .glassEffect(.regular.interactive(), in: .circle)
                        .accessibilityLabel("从相册选择餐食照片")

                        Button {
                            triggerCameraOrPicker()
                        } label: {
                            Label("拍餐算卡", systemImage: "camera.fill")
                                .font(.headline)
                                .foregroundStyle(NornirTheme.mealsAccent)
                                .padding(.horizontal, 18)
                                .padding(.vertical, 13)
                        }
                        .glassEffect(
                            .regular.tint(NornirTheme.mealsAccent.opacity(0.18)).interactive(),
                            in: .capsule
                        )
                        .accessibilityLabel("拍摄餐食照片估算卡路里")
                    }
                }
                .padding(.trailing, 20)
                .padding(.bottom, 16)
            }
            .navigationTitle("饮食")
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
            .sheet(isPresented: $showManualSheet) {
                ManualMealSheet(targetDate: selectedDate)
            }
            .sheet(item: $activeMealDetail) { meal in
                MealDetailSheet(meal: meal)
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
                Button("先手动/扫码记录") {
                    showManualSheet = true
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("拍照识图与 AI 助手支持你自带 OpenAI、DeepSeek 或豆包 API Key，配好后即可直连识别。")
            }
            .alert("提示", isPresented: Binding(
                get: { errorMessage != nil },
                set: { if !$0 { errorMessage = nil } }
            )) {
                Button("知道了", role: .cancel) {}
            } message: {
                Text(errorMessage ?? "")
            }
            .sensoryFeedback(.success, trigger: hapticSuccessCount)
        }
    }

    // MARK: - Date Switcher

    private var daySwitcherBar: some View {
        HStack {
            Button {
                shiftDay(by: -1)
            } label: {
                Image(systemName: "chevron.left")
                    .font(.subheadline.weight(.semibold))
                    .frame(width: 32, height: 32)
            }
            .accessibilityLabel("前一天")

            Spacer()

            Text(DayKeyFormatter.shortDateTitle(for: selectedDate))
                .font(.headline)

            Spacer()

            Button {
                shiftDay(by: 1)
            } label: {
                Image(systemName: "chevron.right")
                    .font(.subheadline.weight(.semibold))
                    .frame(width: 32, height: 32)
            }
            .accessibilityLabel("后一天")
        }
        .foregroundStyle(.primary)
        .padding(.horizontal, 6)
    }

    // MARK: - Daily Nutrition Ring & Macros

    private var dailyNutritionCard: some View {
        let goal = max(500, Double(config.dailyCalorieGoal))
        let progress = min(1.0, totalCalories / goal)
        let remaining = Int(goal - totalCalories)

        return NornirCard {
            HStack(spacing: 18) {
                ZStack {
                    Circle()
                        .stroke(NornirTheme.mealsAccent.opacity(0.15), lineWidth: 11)
                    Circle()
                        .trim(from: 0, to: progress)
                        .stroke(
                            totalCalories > goal ? Color.red : NornirTheme.mealsAccent,
                            style: StrokeStyle(lineWidth: 11, lineCap: .round)
                        )
                        .rotationEffect(.degrees(-90))
                        .animation(NornirMotion.standard(reduceMotion: reduceMotion), value: progress)

                    VStack(spacing: 2) {
                        Text("\(Int(totalCalories))")
                            .font(.system(size: 24, weight: .bold, design: .rounded))
                            .monospacedDigit()
                        Text("kcal")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }
                .frame(width: 96, height: 96)

                VStack(alignment: .leading, spacing: 10) {
                    Button(action: onOpenMealsGoal) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(remaining >= 0 ? "今日还可摄入 \(remaining) kcal" : "今日已超出 \(abs(remaining)) kcal")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(remaining >= 0 ? Color.primary : Color.red)
                                .monospacedDigit()
                            HStack(spacing: 4) {
                                Text("目标 \(config.dailyCalorieGoal) kcal · 蛋白目标 \(config.dailyProteinGoal)g")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                                Image(systemName: "chevron.right")
                                    .font(.system(size: 9, weight: .semibold))
                                    .foregroundStyle(.tertiary)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("调整每日热量与蛋白质目标")

                    HStack(spacing: 12) {
                        macroColumn(title: "蛋白质", value: totalProtein, goal: Double(config.dailyProteinGoal), color: NornirTheme.proteinColor)
                        macroColumn(title: "碳水", value: totalCarbs, goal: 220, color: NornirTheme.carbsColor)
                        macroColumn(title: "脂肪", value: totalFat, goal: 65, color: NornirTheme.fatColor)
                    }
                }
            }
        }
    }

    private func macroColumn(title: String, value: Double, goal: Double, color: Color) -> some View {
        let ratio = min(1.0, value / max(1, goal))
        return VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            Text("\(Int(value))g")
                .font(.caption.weight(.bold))
                .monospacedDigit()
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(color.opacity(0.16))
                    Capsule().fill(color).frame(width: geo.size.width * ratio)
                }
            }
            .frame(height: 5)
        }
    }

    // MARK: - Quick Repeat Frequent Meals

    private var quickRepeatRow: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("常吃一键复记")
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
                                    .lineLimit(1)
                                Text("\(Int(sample.effectiveCalories)) kcal")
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

    // MARK: - Meals Timeline

    @ViewBuilder
    private var mealsListSection: some View {
        if dayMeals.isEmpty {
            if config.snapshot.isConfigured {
                Button {
                    triggerCameraOrPicker()
                } label: {
                    NornirEmptyState(
                        symbol: "camera.viewfinder",
                        tint: NornirTheme.mealsAccent,
                        title: "拍一张照，记录这一餐的热量",
                        subtitle: "点右下角「拍餐算卡」后台自动拆解菜品与蛋白质，也可随时手动输入或扫条形码。"
                    )
                }
                .buttonStyle(.plain)
            } else {
                NornirEmptyState(
                    symbol: "fork.knife",
                    tint: NornirTheme.mealsAccent,
                    title: "记录今天的第一餐",
                    subtitle: "支持手动输入与扫条形码，无需配置 AI Key 即可使用；填入 Key 后还支持拍照自动算卡。",
                    actionTitle: "手动 / 扫码记餐",
                    action: { showManualSheet = true }
                )
            }
        } else {
            VStack(spacing: 12) {
                ForEach(dayMeals) { meal in
                    mealRowCard(meal)
                }
            }
        }
    }

    private func mealRowCard(_ meal: MealRecord) -> some View {
        Button {
            activeMealDetail = meal
        } label: {
            NornirCard(padding: 12) {
                HStack(spacing: 12) {
                    mealThumbnail(meal)

                    VStack(alignment: .leading, spacing: 4) {
                        HStack(spacing: 6) {
                            Label(meal.mealType.title, systemImage: meal.mealType.symbolName)
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(NornirTheme.mealsAccent)
                            Text(DayKeyFormatter.timeString(for: meal.occurredAt))
                                .font(.caption2)
                                .foregroundStyle(.tertiary)
                                .monospacedDigit()
                            Spacer()
                            if meal.status == .pending {
                                HStack(spacing: 4) {
                                    ProgressView().controlSize(.mini)
                                    Text("识别中")
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            } else if meal.status == .failed {
                                Text("识别失败")
                                    .font(.caption2.weight(.semibold))
                                    .foregroundStyle(.red)
                            }
                        }

                        Text(meal.title)
                            .font(.headline)
                            .foregroundStyle(.primary)
                            .lineLimit(1)

                        if meal.status == .completed || meal.status == .manual {
                            HStack(spacing: 10) {
                                Text("\(Int(meal.effectiveCalories)) kcal")
                                    .font(.subheadline.weight(.bold))
                                    .foregroundStyle(NornirTheme.mealsAccent)
                                    .monospacedDigit()
                                Text("蛋白 \(Int(meal.effectiveProtein))g · 碳水 \(Int(meal.effectiveCarbs))g")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                        } else if !meal.aiSummary.isEmpty {
                            Text(meal.aiSummary)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(2)
                        }
                    }
                }
            }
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

    @ViewBuilder
    private func mealThumbnail(_ meal: MealRecord) -> some View {
        if let data = meal.photoData, let uiImg = UIImage(data: data) {
            Image(uiImage: uiImg)
                .resizable()
                .scaledToFill()
                .frame(width: 64, height: 64)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        } else {
            Image(systemName: "fork.knife")
                .font(.title3)
                .foregroundStyle(NornirTheme.mealsAccent)
                .frame(width: 64, height: 64)
                .background(NornirTheme.mealsAccent.opacity(0.12), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }

    // MARK: - Actions & Async Photo Analysis

    private func triggerCameraOrPicker() {
        if UIImagePickerController.isSourceTypeAvailable(.camera) {
            showCamera = true
        } else {
            // Simulator fallback: directly open photo library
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
        guard let compressed = AIVisionService.compressPhoto(image) else {
            errorMessage = "图片处理失败，请重新拍摄。"
            return
        }

        // Optimistic immediate insert so user never waits on a blocking spinner
        let mealDate = combineDateWithCurrentTime(selectedDate)
        let pendingMeal = MealRecord(
            occurredAt: mealDate,
            mealType: .suggested(for: mealDate),
            title: "正在识别餐食…",
            status: .pending,
            aiSummary: "正在由 \(config.provider.title) 分析菜品与份量",
            photoData: compressed
        )
        modelContext.insert(pendingMeal)
        try? modelContext.save()

        let snapshot = config.snapshot
        let mealID = pendingMeal.id

        Task {
            do {
                let result = try await AIVisionService.analyzeMealPhoto(
                    imageData: compressed,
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
            mealType: .suggested(for: mealDate),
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

    private func shiftDay(by offset: Int) {
        if let shifted = Calendar.current.date(byAdding: .day, value: offset, to: selectedDate) {
            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                selectedDate = shifted
            }
        }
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
