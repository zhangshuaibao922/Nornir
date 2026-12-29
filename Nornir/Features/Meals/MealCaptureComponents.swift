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

                    // Re-estimate with user correction hint
                    if meal.photoData != nil {
                        NornirCard {
                            VStack(alignment: .leading, spacing: 10) {
                                Text("觉得估得不准？补充一句让 AI 重算")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.secondary)

                                HStack(spacing: 8) {
                                    TextField("如：米饭只吃了一半，鸡腿去皮了", text: $extraHint)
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
}

// MARK: - Manual & Barcode Meal Entry Sheet (Zero-Key Usable!)

struct ManualMealSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext

    let targetDate: Date
    let initialMealType: MealType

    @State private var mealType: MealType
    @State private var title: String = ""
    @State private var calories: Double = 450
    @State private var protein: Double = 25
    @State private var carbs: Double = 50
    @State private var fat: Double = 14
    @State private var barcode: String = ""
    @State private var showBarcodeScanner = false

    init(targetDate: Date, initialMealType: MealType? = nil) {
        self.targetDate = targetDate
        let resolved = initialMealType ?? .suggested()
        self.initialMealType = resolved
        _mealType = State(initialValue: resolved)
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
                    TextField("食物名称（如：鸡胸肉沙拉 / 蛋白粉 1 勺）", text: $title)

                    if DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                        Button {
                            showBarcodeScanner = true
                        } label: {
                            Label(
                                barcode.isEmpty ? "扫描包装食品条形码" : "已扫条码：\(barcode)",
                                systemImage: "barcode.viewfinder"
                            )
                        }
                    }
                }

                Section("热量与营养素") {
                    HStack {
                        Text("热量 (kcal)")
                        Spacer()
                        TextField("0", value: $calories, format: .number)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                    HStack {
                        Text("蛋白质 (g)")
                        Spacer()
                        TextField("0", value: $protein, format: .number)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                    HStack {
                        Text("碳水化合物 (g)")
                        Spacer()
                        TextField("0", value: $carbs, format: .number)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
                    }
                    HStack {
                        Text("脂肪 (g)")
                        Spacer()
                        TextField("0", value: $fat, format: .number)
                            .keyboardType(.decimalPad)
                            .multilineTextAlignment(.trailing)
                            .monospacedDigit()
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
                    barcode = code
                    if title.isEmpty {
                        title = "包装食品 (\(code.suffix(6)))"
                    }
                }
            }
        }
    }

    private func saveMeal() {
        let item = MealFoodItem(
            name: title.trimmingCharacters(in: .whitespacesAndNewlines),
            estimatedGrams: 100,
            calories: max(0, calories),
            proteinGrams: max(0, protein),
            carbsGrams: max(0, carbs),
            fatGrams: max(0, fat)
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
