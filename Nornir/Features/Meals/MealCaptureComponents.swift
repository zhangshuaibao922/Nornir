import PhotosUI
import SwiftData
import SwiftUI
import UIKit
import VisionKit

// MARK: - Native Camera Sheet

struct CameraCaptureSheet: UIViewControllerRepresentable {
    let onCapture: (UIImage) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onCapture: onCapture)
    }

    func makeUIViewController(context: Context) -> UIImagePickerController {
        let picker = UIImagePickerController()
        picker.sourceType = .camera
        picker.cameraCaptureMode = .photo
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: UIImagePickerController, context: Context) {}

    final class Coordinator: NSObject, UINavigationControllerDelegate, UIImagePickerControllerDelegate {
        let onCapture: (UIImage) -> Void

        init(onCapture: @escaping (UIImage) -> Void) {
            self.onCapture = onCapture
        }

        func imagePickerController(
            _ picker: UIImagePickerController,
            didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]
        ) {
            picker.dismiss(animated: true)
            if let image = info[.originalImage] as? UIImage {
                onCapture(image)
            }
        }

        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
            picker.dismiss(animated: true)
        }
    }
}

// MARK: - Meal Detail & Portion Micro-Adjustment Sheet

struct MealDetailSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    @Bindable var meal: MealRecord

    @State private var extraHint: String = ""
    @State private var isReanalyzing: Bool = false
    @State private var reanalyzeError: String? = nil
    @State private var showManualNutritionEditor: Bool = false
    @State private var showLabelCalibrationCamera: Bool = false
    @State private var showLabelCalibrationPicker: Bool = false
    @State private var selectedLabelPhotoItem: PhotosPickerItem? = nil
    @State private var hapticCount: Int = 0

    private let multipliers: [Double] = [0.5, 0.75, 1.0, 1.25, 1.5]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    // Prominent recovery card when AI vision failed
                    if meal.status == .failed {
                        NornirCard(padding: 14) {
                            VStack(alignment: .leading, spacing: 10) {
                                HStack(spacing: 8) {
                                    Image(systemName: "exclamationmark.triangle.fill")
                                        .foregroundStyle(.red)
                                    Text("上次拍照识图未成功")
                                        .font(.subheadline.weight(.semibold))
                                    Spacer()
                                }

                                if !meal.aiSummary.isEmpty {
                                    Text(meal.aiSummary)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .fixedSize(horizontal: false, vertical: true)
                                }

                                HStack(spacing: 10) {
                                    if meal.photoData != nil {
                                        Button {
                                            Task { await reanalyzeWithHint() }
                                        } label: {
                                            HStack(spacing: 6) {
                                                if isReanalyzing {
                                                    ProgressView().controlSize(.small)
                                                } else {
                                                    Image(systemName: "arrow.clockwise")
                                                }
                                                Text(isReanalyzing ? "正在重新识别…" : "重新识图")
                                            }
                                            .font(.subheadline.weight(.semibold))
                                            .frame(maxWidth: .infinity)
                                        }
                                        .buttonStyle(.glassProminent)
                                        .tint(NornirTheme.mealsAccent)
                                        .disabled(isReanalyzing)
                                    }

                                    Button {
                                        if meal.title.contains("拍照识图失败") {
                                            meal.title = "\(meal.mealType.title)记录"
                                        }
                                        meal.status = .manual
                                        showManualNutritionEditor = true
                                        try? modelContext.save()
                                    } label: {
                                        Text("改用手动填")
                                            .font(.subheadline.weight(.medium))
                                    }
                                    .buttonStyle(.bordered)
                                }

                                if let reanalyzeError {
                                    Text(reanalyzeError)
                                        .font(.caption)
                                        .foregroundStyle(.red)
                                }
                            }
                        }
                    }

                    // Photo preview with floating clear Liquid Glass meal badge
                    if let data = meal.photoData, let img = UIImage(data: data) {
                        ZStack(alignment: .topLeading) {
                            Image(uiImage: img)
                                .resizable()
                                .scaledToFill()
                                .frame(height: 220)
                                .frame(maxWidth: .infinity)
                                .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))

                            Label(meal.mealType.title, systemImage: meal.mealType.symbolName)
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.white)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .glassEffect(.clear, in: .capsule)
                                .padding(12)
                        }
                    }

                    // Hero calorie & macro summary + instant portion multiplier
                    NornirCard {
                        VStack(alignment: .leading, spacing: 14) {
                            HStack(alignment: .firstTextBaseline) {
                                TextField("餐食名称", text: $meal.title)
                                    .font(.title3.weight(.bold))
                                Spacer()
                                Picker("餐次", selection: $meal.mealType) {
                                    ForEach(MealType.allCases) { type in
                                        Text(type.title).tag(type)
                                    }
                                }
                                .labelsHidden()
                            }

                            HStack(alignment: .lastTextBaseline, spacing: 6) {
                                Text("\(Int(meal.effectiveCalories))")
                                    .font(.system(size: 36, weight: .bold, design: .rounded))
                                    .foregroundStyle(NornirTheme.mealsAccent)
                                    .monospacedDigit()
                                Text("kcal")
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                Spacer()
                                HStack(spacing: 12) {
                                    macroBadge("蛋白", meal.effectiveProtein, NornirTheme.proteinColor)
                                    macroBadge("碳水", meal.effectiveCarbs, NornirTheme.carbsColor)
                                    macroBadge("脂肪", meal.effectiveFat, NornirTheme.fatColor)
                                }
                            }

                            Divider()

                            VStack(alignment: .leading, spacing: 8) {
                                HStack {
                                    Text("份量快速微调")
                                        .font(.caption.weight(.semibold))
                                        .foregroundStyle(.secondary)
                                    Spacer()
                                    Text("\(String(format: "%.2g", meal.portionMultiplier))× 份")
                                        .font(.caption.weight(.bold))
                                        .foregroundStyle(NornirTheme.mealsAccent)
                                        .monospacedDigit()
                                }

                                HStack(spacing: 8) {
                                    ForEach(multipliers, id: \.self) { m in
                                        let active = abs(meal.portionMultiplier - m) < 0.01
                                        Button("\(String(format: "%.2g", m))×") {
                                            meal.portionMultiplier = m
                                            try? modelContext.save()
                                            hapticCount += 1
                                        }
                                        .font(.caption.weight(.semibold))
                                        .monospacedDigit()
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 7)
                                        .foregroundStyle(active ? .white : .primary)
                                        .background(
                                            active ? NornirTheme.mealsAccent : Color(.tertiarySystemFill),
                                            in: Capsule()
                                        )
                                        .buttonStyle(.plain)
                                    }
                                }
                            }

                            if !meal.confidenceNote.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                HStack(alignment: .top, spacing: 6) {
                                    Image(systemName: "info.circle")
                                        .font(.caption)
                                        .foregroundStyle(NornirTheme.mealsAccent)
                                        .padding(.top, 1)
                                    Text("估算依据：\(meal.confidenceNote)")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                                .padding(.horizontal, 10)
                                .padding(.vertical, 8)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                            }

                            if !meal.aiSummary.isEmpty {
                                Text(meal.aiSummary)
                                    .font(.footnote)
                                    .foregroundStyle(.secondary)
                            }

                            Button {
                                withAnimation { showManualNutritionEditor.toggle() }
                            } label: {
                                Label(
                                    showManualNutritionEditor ? "收起手动热量编辑" : "手动微调热量与营养素",
                                    systemImage: showManualNutritionEditor ? "chevron.up" : "slider.horizontal.3"
                                )
                                .font(.caption.weight(.medium))
                                .foregroundStyle(NornirTheme.mealsAccent)
                            }
                            .buttonStyle(.plain)

                            if showManualNutritionEditor {
                                VStack(spacing: 8) {
                                    manualNumericField(label: "基础热量 (kcal)", value: $meal.baseCalories)
                                    manualNumericField(label: "蛋白质 (g)", value: $meal.baseProtein)
                                    manualNumericField(label: "碳水 (g)", value: $meal.baseCarbs)
                                    manualNumericField(label: "脂肪 (g)", value: $meal.baseFat)
                                }
                                .padding(.top, 4)
                            }
                        }
                    }

                    // Dish item breakdown
                    if !meal.items.isEmpty {
                        NornirCard {
                            VStack(alignment: .leading, spacing: 10) {
                                Text("菜品拆解明细")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.secondary)

                                ForEach(meal.items) { item in
                                    HStack {
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(item.name)
                                                .font(.subheadline.weight(.medium))
                                            Text("约 \(Int(Double(item.estimatedGrams) * meal.portionMultiplier))g · 蛋白 \(Int(item.proteinGrams * meal.portionMultiplier))g")
                                                .font(.caption)
                                                .foregroundStyle(.secondary)
                                                .monospacedDigit()
                                        }
                                        Spacer()
                                        Text("\(Int(item.calories * meal.portionMultiplier)) kcal")
                                            .font(.subheadline.weight(.semibold))
                                            .monospacedDigit()

                                        Button(role: .destructive) {
                                            var updated = meal.items
                                            updated.removeAll { $0.id == item.id }
                                            meal.items = updated
                                            try? modelContext.save()
                                        } label: {
                                            Image(systemName: "minus.circle")
                                                .foregroundStyle(.tertiary)
                                        }
                                        .buttonStyle(.plain)
                                    }
                                    .padding(.vertical, 2)
                                }
                            }
                        }
                    }

                    // Re-estimate with user correction hint or back-of-pack nutrition label calibration
                    if meal.photoData != nil || AIConfigStore.shared.snapshot.isConfigured {
                        NornirCard {
                            VStack(alignment: .leading, spacing: 10) {
                                Text("觉得估得不准？精准校准热量")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.secondary)

                                if meal.photoData != nil {
                                    HStack(spacing: 8) {
                                        TextField("补充克重/吃法，如：单个只有60g / 吃了半份", text: $extraHint)
                                            .textFieldStyle(.roundedBorder)

                                        Button {
                                            Task { await reanalyzeWithHint() }
                                        } label: {
                                            if isReanalyzing {
                                                ProgressView()
                                            } else {
                                                Text("重算")
                                            }
                                        }
                                        .buttonStyle(.glassProminent)
                                        .tint(NornirTheme.mealsAccent)
                                        .disabled(isReanalyzing)
                                    }
                                }

                                if AIConfigStore.shared.snapshot.isConfigured {
                                    HStack(spacing: 8) {
                                        Button {
                                            if UIImagePickerController.isSourceTypeAvailable(.camera) {
                                                showLabelCalibrationCamera = true
                                            } else {
                                                showLabelCalibrationPicker = true
                                            }
                                        } label: {
                                            Label("拍包装营养表校准", systemImage: "doc.text.viewfinder")
                                                .font(.caption.weight(.semibold))
                                                .frame(maxWidth: .infinity)
                                        }
                                        .buttonStyle(.bordered)
                                        .tint(NornirTheme.mealsAccent)
                                        .disabled(isReanalyzing)

                                        Button {
                                            showLabelCalibrationPicker = true
                                        } label: {
                                            Label("相册营养表", systemImage: "photo")
                                                .font(.caption.weight(.medium))
                                        }
                                        .buttonStyle(.bordered)
                                        .tint(.secondary)
                                        .disabled(isReanalyzing)
                                    }
                                }

                                if let reanalyzeError {
                                    Text(reanalyzeError)
                                        .font(.caption)
                                        .foregroundStyle(.red)
                                }
                            }
                        }
                    }

                    // HealthKit sync + Delete
                    HStack(spacing: 12) {
                        if HealthKitSyncService.shared.isAvailable {
                            Button {
                                Task {
                                    let ok = await HealthKitSyncService.shared.syncMeal(meal)
                                    if ok {
                                        meal.syncedToHealthKit = true
                                        try? modelContext.save()
                                        hapticCount += 1
                                    }
                                }
                            } label: {
                                Label(
                                    meal.syncedToHealthKit ? "已同步 Apple 健康" : "同步到 Apple 健康",
                                    systemImage: meal.syncedToHealthKit ? "heart.fill" : "heart"
                                )
                                .font(.subheadline.weight(.medium))
                                .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.glass)
                            .tint(.pink)
                        }

                        Button(role: .destructive) {
                            modelContext.delete(meal)
                            try? modelContext.save()
                            dismiss()
                        } label: {
                            Label("删除记录", systemImage: "trash")
                                .font(.subheadline.weight(.medium))
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("餐食详情")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") {
                        try? modelContext.save()
                        dismiss()
                    }
                }
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticCount)
            .onDisappear {
                try? modelContext.save()
            }
            .fullScreenCover(isPresented: $showLabelCalibrationCamera) {
                CameraCaptureSheet { img in
                    Task { await calibrateWithNutritionLabel(img) }
                }
                .ignoresSafeArea()
            }
            .photosPicker(isPresented: $showLabelCalibrationPicker, selection: $selectedLabelPhotoItem, matching: .images)
            .onChange(of: selectedLabelPhotoItem) { _, newItem in
                guard let newItem else { return }
                Task {
                    if let data = try? await newItem.loadTransferable(type: Data.self),
                       let img = UIImage(data: data) {
                        await calibrateWithNutritionLabel(img)
                    }
                    selectedLabelPhotoItem = nil
                }
            }
        }
    }

    private func manualNumericField(label: String, value: Binding<Double>) -> some View {
        HStack {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
            Spacer()
            TextField("0", value: value, format: .number)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .monospacedDigit()
                .textFieldStyle(.roundedBorder)
                .frame(width: 96)
        }
    }

    private func macroBadge(_ title: String, _ grams: Double, _ color: Color) -> some View {
        VStack(spacing: 1) {
            Text("\(Int(grams))g")
                .font(.caption.weight(.bold))
                .foregroundStyle(color)
                .monospacedDigit()
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
    }

    private func reanalyzeWithHint() async {
        guard let data = meal.photoData else { return }
        let snapshot = AIConfigStore.shared.snapshot
        guard snapshot.isConfigured else {
            reanalyzeError = AIVisionError.missingConfiguration.localizedDescription
            return
        }
        isReanalyzing = true
        reanalyzeError = nil
        defer { isReanalyzing = false }

        do {
            let result = try await AIVisionService.analyzeMealPhoto(
                imageData: data,
                extraHint: extraHint,
                config: snapshot
            )
            meal.title = result.title
            meal.items = result.items
            meal.baseCalories = result.totalCalories
            meal.baseProtein = result.totalProtein
            meal.baseCarbs = result.totalCarbs
            meal.baseFat = result.totalFat
            meal.portionMultiplier = 1.0
            meal.aiSummary = result.summary
            meal.confidenceNote = result.confidenceNote
            meal.status = .completed
            try? modelContext.save()
            extraHint = ""
            hapticCount += 1
        } catch {
            reanalyzeError = error.localizedDescription
        }
    }

    private func calibrateWithNutritionLabel(_ image: UIImage) async {
        let snapshot = AIConfigStore.shared.snapshot
        guard snapshot.isConfigured else {
            reanalyzeError = AIVisionError.missingConfiguration.localizedDescription
            return
        }
        guard let uploadData = AIVisionService.compressPhotoForVision(image) ?? AIVisionService.compressPhoto(image) else {
            reanalyzeError = "图片处理失败，请重试。"
            return
        }
        isReanalyzing = true
        reanalyzeError = nil
        defer { isReanalyzing = false }

        do {
            let ocrText = await AIVisionService.extractMealOCRText(from: image)
            let result = try await AIVisionService.analyzeNutritionLabelPhoto(
                imageData: uploadData,
                barcode: meal.barcode,
                ocrText: ocrText,
                config: snapshot
            )
            if meal.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || meal.title.contains("失败") {
                meal.title = result.title
            }
            meal.items = result.items
            meal.baseCalories = result.totalCalories
            meal.baseProtein = result.totalProtein
            meal.baseCarbs = result.totalCarbs
            meal.baseFat = result.totalFat
            meal.portionMultiplier = 1.0
            meal.aiSummary = result.summary
            meal.confidenceNote = result.confidenceNote.isEmpty ? "已按包装营养成分表校准" : result.confidenceNote
            meal.status = .completed
            try? modelContext.save()
            hapticCount += 1
        } catch {
            reanalyzeError = error.localizedDescription
        }
    }
}

// MARK: - Manual & Barcode Meal Entry Sheet (Zero-Key Usable!)

private enum ManualBarcodeStatus: Equatable {
    case idle
    case loading(String)
    case found(source: String, detail: String)
    case notFound(String)
    case error(String)
}

struct ManualMealSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    let targetDate: Date
    let initialMealType: MealType

    @State private var config = AIConfigStore.shared
    @State private var mealType: MealType
    @State private var title: String = ""
    @State private var caloriesText: String = ""
    @State private var proteinText: String = ""
    @State private var carbsText: String = ""
    @State private var fatText: String = ""
    @State private var barcode: String = ""
    @State private var barcodeStatus: ManualBarcodeStatus = .idle
    @State private var showBarcodeScanner = false

    // Nutrition label AI photo capture
    @State private var showLabelCamera = false
    @State private var isAnalyzingLabel = false
    @State private var labelError: String? = nil
    @State private var pendingLabelImageForConsent: UIImage? = nil
    @State private var showLabelConsentAlert = false

    // Offline per-100g/100ml nutrition label converter (supports kJ -> kcal)
    @State private var showLabelCalculator = false
    @State private var per100EnergyText: String = ""
    @State private var energyIsKj: Bool = true
    @State private var per100ProteinText: String = ""
    @State private var per100CarbsText: String = ""
    @State private var per100FatText: String = ""
    @State private var netAmountText: String = "100"

    init(targetDate: Date, initialMealType: MealType? = nil) {
        self.targetDate = targetDate
        let resolved = initialMealType ?? .suggested()
        self.initialMealType = resolved
        _mealType = State(initialValue: resolved)
    }

    private func parsedDouble(_ text: String) -> Double {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: ",", with: ".")
        return max(0, Double(cleaned) ?? 0)
    }

    private func formatNumber(_ value: Double) -> String {
        if abs(value.rounded() - value) < 0.05 {
            return "\(Int(value.rounded()))"
        }
        return String(format: "%.1f", value)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("基本信息") {
                    Picker("餐次", selection: $mealType) {
                        ForEach(MealType.allCases) { t in
                            Label(t.title, systemImage: t.symbolName).tag(t)
                        }
                    }
                    TextField("食物名称（如：名仁柠檬苏打水 / 鸡胸肉沙拉）", text: $title)

                    if DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                        Button {
                            showBarcodeScanner = true
                        } label: {
                            Label(
                                barcode.isEmpty ? "扫描包装食品条形码" : "重扫条码（当前：\(barcode)）",
                                systemImage: "barcode.viewfinder"
                            )
                        }
                    }

                    barcodeStatusBanner

                    if config.snapshot.isConfigured && UIImagePickerController.isSourceTypeAvailable(.camera) {
                        Button {
                            showLabelCamera = true
                        } label: {
                            HStack(spacing: 8) {
                                if isAnalyzingLabel {
                                    ProgressView().controlSize(.small)
                                } else {
                                    Image(systemName: "doc.text.viewfinder")
                                }
                                Text(isAnalyzingLabel ? "正在读取营养成分表…" : "拍包装「营养成分表」AI 精准换算")
                            }
                        }
                        .disabled(isAnalyzingLabel)
                    }

                    if let labelError {
                        Text(labelError)
                            .font(.caption)
                            .foregroundStyle(.red)
                    }
                }

                Section {
                    HStack {
                        Text("热量 (kcal)")
                        Spacer()
                        TextField("0", text: $caloriesText)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                    HStack {
                        Text("蛋白质 (g)")
                        Spacer()
                        TextField("0", text: $proteinText)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                    HStack {
                        Text("碳水化合物 (g)")
                        Spacer()
                        TextField("0", text: $carbsText)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                    HStack {
                        Text("脂肪 (g)")
                        Spacer()
                        TextField("0", text: $fatText)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                } header: {
                    Text("热量与营养素（按实际摄入总量）")
                } footer: {
                    if !barcode.isEmpty {
                        Text("保存后将记住条码 \(barcode) 对应的真实营养数据，下次扫码自动填充。")
                    }
                }

                Section {
                    DisclosureGroup("营养成分表换算器（每 100g / 100mL · 支持 kJ→kcal）", isExpanded: $showLabelCalculator) {
                        Picker("能量单位", selection: $energyIsKj) {
                            Text("千焦 (kJ)").tag(true)
                            Text("千卡 (kcal)").tag(false)
                        }
                        .pickerStyle(.segmented)

                        HStack {
                            Text(energyIsKj ? "每100g/mL 能量 (kJ)" : "每100g/mL 热量 (kcal)")
                            Spacer()
                            TextField("0", text: $per100EnergyText)
                                .keyboardType(.decimalPad)
                                .multilineTextAlignment(.trailing)
                                .monospacedDigit()
                        }
                        HStack {
                            Text("每100g/mL 蛋白质 (g)")
                            Spacer()
                            TextField("0", text: $per100ProteinText)
                                .keyboardType(.decimalPad)
                                .multilineTextAlignment(.trailing)
                                .monospacedDigit()
                        }
                        HStack {
                            Text("每100g/mL 碳水 (g)")
                            Spacer()
                            TextField("0", text: $per100CarbsText)
                                .keyboardType(.decimalPad)
                                .multilineTextAlignment(.trailing)
                                .monospacedDigit()
                        }
                        HStack {
                            Text("每100g/mL 脂肪 (g)")
                            Spacer()
                            TextField("0", text: $per100FatText)
                                .keyboardType(.decimalPad)
                                .multilineTextAlignment(.trailing)
                                .monospacedDigit()
                        }
                        HStack {
                            Text("实际食用 / 净含量 (g/mL)")
                            Spacer()
                            TextField("100", text: $netAmountText)
                                .keyboardType(.decimalPad)
                                .multilineTextAlignment(.trailing)
                                .monospacedDigit()
                        }

                        Button {
                            let totals = BarcodeFoodLookupService.computeFromNutritionLabel(
                                energyPer100: parsedDouble(per100EnergyText),
                                energyIsKj: energyIsKj,
                                proteinPer100: parsedDouble(per100ProteinText),
                                carbsPer100: parsedDouble(per100CarbsText),
                                fatPer100: parsedDouble(per100FatText),
                                netAmount: parsedDouble(netAmountText)
                            )
                            caloriesText = formatNumber(totals.calories)
                            proteinText = formatNumber(totals.proteinGrams)
                            carbsText = formatNumber(totals.carbsGrams)
                            fatText = formatNumber(totals.fatGrams)
                        } label: {
                            Label("按净含量换算并填入上方", systemImage: "function")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(NornirTheme.mealsAccent)
                        }
                    }
                }
            }
            .navigationTitle("手动 / 扫码记餐")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        saveMeal()
                    }
                    .disabled(title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
            .sheet(isPresented: $showBarcodeScanner) {
                BarcodeScannerView { code in
                    handleScannedBarcode(code)
                }
            }
            .fullScreenCover(isPresented: $showLabelCamera) {
                CameraCaptureSheet { image in
                    handleLabelPhoto(image)
                }
                .ignoresSafeArea()
            }
            .alert("允许使用 \(config.provider.title) 识别营养成分表？", isPresented: $showLabelConsentAlert) {
                Button("允许并继续") {
                    config.setConsent(true, for: .mealPhoto)
                    if let img = pendingLabelImageForConsent {
                        pendingLabelImageForConsent = nil
                        Task { await runLabelPhotoAnalysis(img) }
                    }
                }
                Button("取消", role: .cancel) {
                    pendingLabelImageForConsent = nil
                }
            } message: {
                Text("Nornir 会将包装营养成分表照片直连发送至你配置的第三方 AI 服务商（\(config.provider.title) · \(config.snapshot.displayHost)），不经过开发者服务器。")
            }
        }
    }

    @ViewBuilder
    private var barcodeStatusBanner: some View {
        switch barcodeStatus {
        case .idle:
            EmptyView()
        case .loading(let code):
            HStack(spacing: 8) {
                ProgressView().controlSize(.small)
                Text("正在查询条码 \(code)…")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        case .found(let source, let detail):
            VStack(alignment: .leading, spacing: 3) {
                Label(source, systemImage: "checkmark.circle.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(NornirTheme.trainAccent)
                Text(detail)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
            .padding(.vertical, 2)
        case .notFound(let code):
            VStack(alignment: .leading, spacing: 4) {
                Label("公共条码库暂未收录（\(code)）", systemImage: "info.circle.fill")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(NornirTheme.mealsAccent)
                Text("不会自动填估算值。可拍包装「营养成分表」让 AI 换算，或展开下方「营养成分表换算器」手动填入（保存后下次扫码自动记住）。")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
            .padding(.vertical, 2)
        case .error(let msg):
            Label(msg, systemImage: "exclamationmark.triangle.fill")
                .font(.caption)
                .foregroundStyle(.orange)
        }
    }

    private func handleScannedBarcode(_ code: String) {
        let trimmed = code.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        barcode = trimmed
        barcodeStatus = .loading(trimmed)
        labelError = nil

        // Tier 1: Look up local SwiftData history first on MainActor
        let localMatch: (title: String, calories: Double, protein: Double, carbs: Double, fat: Double)? = {
            var descriptor = FetchDescriptor<MealRecord>(
                sortBy: [SortDescriptor(\.occurredAt, order: .reverse)]
            )
            descriptor.fetchLimit = 200
            let recent = (try? modelContext.fetch(descriptor)) ?? []
            guard let found = recent.first(where: {
                $0.barcode == trimmed &&
                ($0.status == .manual || $0.status == .completed) &&
                !$0.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
                !$0.title.hasPrefix("包装食品 (")
            }) else {
                return nil
            }
            return (found.title, found.effectiveCalories, found.effectiveProtein, found.effectiveCarbs, found.effectiveFat)
        }()

        Task {
            let outcome = await BarcodeFoodLookupService.lookup(rawBarcode: trimmed, localMatch: localMatch)
            switch outcome {
            case .found(let product):
                title = product.name
                caloriesText = formatNumber(product.calories)
                proteinText = formatNumber(product.proteinGrams)
                carbsText = formatNumber(product.carbsGrams)
                fatText = formatNumber(product.fatGrams)
                barcodeStatus = .found(
                    source: product.source == .localHistory ? "已从本地条码记录匹配" : "已从公共条码库匹配",
                    detail: product.basisLabel
                )
            case .notFound(let missingCode):
                barcodeStatus = .notFound(missingCode)
                showLabelCalculator = true
            case .networkError(_, let msg):
                barcodeStatus = .error(msg)
                showLabelCalculator = true
            }
        }
    }

    private func handleLabelPhoto(_ image: UIImage) {
        guard config.snapshot.isConfigured else {
            labelError = "请先在设置中配置 AI API Key。"
            return
        }
        if !config.hasAcceptedConsent(for: .mealPhoto) {
            pendingLabelImageForConsent = image
            showLabelConsentAlert = true
            return
        }
        Task { await runLabelPhotoAnalysis(image) }
    }

    private func runLabelPhotoAnalysis(_ image: UIImage) async {
        guard let compressed = AIVisionService.compressPhotoForVision(image) ?? AIVisionService.compressPhoto(image) else {
            labelError = "图片压缩失败，请重新拍摄。"
            return
        }
        isAnalyzingLabel = true
        labelError = nil
        defer { isAnalyzingLabel = false }

        do {
            let ocrText = await AIVisionService.extractMealOCRText(from: image)
            let result = try await AIVisionService.analyzeNutritionLabelPhoto(
                imageData: compressed,
                barcode: barcode,
                ocrText: ocrText,
                config: config.snapshot
            )
            if title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || title.hasPrefix("包装食品 (") {
                title = result.title
            }
            caloriesText = formatNumber(result.totalCalories)
            proteinText = formatNumber(result.totalProtein)
            carbsText = formatNumber(result.totalCarbs)
            fatText = formatNumber(result.totalFat)
            let note = result.confidenceNote.isEmpty ? result.summary : result.confidenceNote
            barcodeStatus = .found(
                source: "已按营养成分表识别填入",
                detail: note.isEmpty ? "请核对上方数值后点击保存" : note
            )
        } catch {
            labelError = error.localizedDescription
        }
    }

    private func saveMeal() {
        let cal = parsedDouble(caloriesText)
        let prot = parsedDouble(proteinText)
        let carb = parsedDouble(carbsText)
        let fatVal = parsedDouble(fatText)
        let item = MealFoodItem(
            name: title.trimmingCharacters(in: .whitespacesAndNewlines),
            estimatedGrams: 100,
            calories: cal,
            proteinGrams: prot,
            carbsGrams: carb,
            fatGrams: fatVal
        )
        let record = MealRecord(
            occurredAt: targetDate,
            mealType: mealType,
            title: item.name,
            status: .manual,
            baseCalories: item.calories,
            baseProtein: item.proteinGrams,
            baseCarbs: item.carbsGrams,
            baseFat: item.fatGrams,
            items: [item],
            barcode: barcode
        )
        modelContext.insert(record)
        try? modelContext.save()
        dismiss()
    }
}

struct BarcodeScannerView: UIViewControllerRepresentable {
    let onScan: (String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onScan: onScan)
    }

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let vc = DataScannerViewController(
            recognizedDataTypes: [.barcode()],
            qualityLevel: .balanced,
            isHighlightingEnabled: true
        )
        vc.delegate = context.coordinator
        try? vc.startScanning()
        return vc
    }

    func updateUIViewController(_ uiViewController: DataScannerViewController, context: Context) {}

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let onScan: (String) -> Void
        private var didScan = false

        init(onScan: @escaping (String) -> Void) {
            self.onScan = onScan
        }

        func dataScanner(_ dataScanner: DataScannerViewController, didAdd addedItems: [RecognizedItem], allItems: [RecognizedItem]) {
            guard !didScan else { return }
            for item in addedItems {
                if case .barcode(let code) = item, let payload = code.payloadStringValue {
                    didScan = true
                    dataScanner.stopScanning()
                    dataScanner.dismiss(animated: true)
                    onScan(payload)
                    return
                }
            }
        }
    }
}
