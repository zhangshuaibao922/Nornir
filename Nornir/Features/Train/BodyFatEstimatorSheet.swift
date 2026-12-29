import PhotosUI
import SwiftData
import SwiftUI
import UIKit

enum BodyFatEstimatorMode: String, CaseIterable, Identifiable {
    case aiPhoto = "拍照 AI"
    case visualChart = "对照图"
    case navyFormula = "围度法"

    var id: String { rawValue }
}

struct BodyFatEstimatorSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let targetDate: Date
    let latestWeightKg: Double
    let onOpenSettings: () -> Void

    @State private var config = AIConfigStore.shared
    @State private var mode: BodyFatEstimatorMode = .aiPhoto

    // AI Photo mode state
    @State private var capturedImage: UIImage? = nil
    @State private var compressedPhotoData: Data? = nil
    @State private var showCamera = false
    @State private var showPhotoPicker = false
    @State private var selectedPhotoItem: PhotosPickerItem? = nil
    @State private var isAnalyzing = false
    @State private var aiResult: BodyFatAnalysisResult? = nil
    @State private var aiError: String? = nil
    @State private var extraHint: String = ""
    @State private var pendingConsentImage: UIImage? = nil
    @State private var showPrivacyConsentAlert = false
    @State private var showMissingKeyAlert = false

    // Shared editable result state
    @State private var selectedTierIndex: Int = 3
    @State private var adjustedPercent: Double = 17.0
    @State private var optionalWeightText: String = ""
    @State private var noteText: String = ""

    // Navy formula state
    @State private var heightText: String = ""
    @State private var neckText: String = "38"
    @State private var waistText: String = "82"
    @State private var hipText: String = "94"

    @State private var hapticTick: Int = 0
    @State private var savedTick: Int = 0

    private var tiers: [BodyFatTier] {
        BodyCompositionAdvisor.tiers(for: config.bodySex)
    }

    private var activeTier: BodyFatTier {
        tiers[min(max(0, selectedTierIndex), tiers.count - 1)]
    }

    private var navyComputedPercent: Double? {
        let h = Double(heightText.replacingOccurrences(of: ",", with: ".")) ?? 0
        let n = Double(neckText.replacingOccurrences(of: ",", with: ".")) ?? 0
        let w = Double(waistText.replacingOccurrences(of: ",", with: ".")) ?? 0
        let hip = Double(hipText.replacingOccurrences(of: ",", with: ".")) ?? 0
        return BodyCompositionAdvisor.navyBodyFatPercent(
            sex: config.bodySex,
            heightCm: h,
            neckCm: n,
            waistCm: w,
            hipCm: hip
        )
    }

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                VStack(spacing: 10) {
                    Picker("估算方式", selection: $mode) {
                        ForEach(BodyFatEstimatorMode.allCases) { item in
                            Text(item.rawValue).tag(item)
                        }
                    }
                    .pickerStyle(.segmented)

                    HStack(spacing: 8) {
                        Text("参考标准")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Picker("性别", selection: $config.bodySex) {
                            ForEach(BodySex.allCases) { sex in
                                Text(sex.title).tag(sex)
                            }
                        }
                        .pickerStyle(.segmented)
                        .frame(width: 140)
                        Spacer()
                        Text("仅供健身参考")
                            .font(.caption2)
                            .foregroundStyle(.tertiary)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(Color(.systemGroupedBackground))

                ScrollView {
                    VStack(spacing: 16) {
                        switch mode {
                        case .aiPhoto:
                            aiPhotoSection
                        case .visualChart:
                            visualReferenceGridSection
                        case .navyFormula:
                            navyFormulaSection
                        }
                    }
                    .padding(16)
                }
                .background(Color(.systemGroupedBackground))
            }
            .navigationTitle("体脂率估算")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
            }
            .onAppear {
                heightText = WorkoutSetLog.cleanNumber(config.bodyHeightCm)
                if latestWeightKg > 0 {
                    optionalWeightText = String(format: "%.1f", latestWeightKg)
                }
                syncPercentToTier(index: 3)
            }
            .onChange(of: config.bodySex) { _, _ in
                syncPercentToTier(index: selectedTierIndex)
            }
            .photosPicker(isPresented: $showPhotoPicker, selection: $selectedPhotoItem, matching: .images)
            .onChange(of: selectedPhotoItem) { _, newItem in
                guard let newItem else { return }
                Task {
                    if let data = try? await newItem.loadTransferable(type: Data.self),
                       let img = UIImage(data: data) {
                        handlePickedPhoto(img)
                    }
                    selectedPhotoItem = nil
                }
            }
            .fullScreenCover(isPresented: $showCamera) {
                CameraCaptureSheet { img in
                    handlePickedPhoto(img)
                }
                .ignoresSafeArea()
            }
            .alert("允许使用 \(config.provider.title) 估算体脂？", isPresented: $showPrivacyConsentAlert) {
                Button("允许并继续") {
                    config.setConsent(true, for: .bodyFatPhoto)
                    if let img = pendingConsentImage {
                        pendingConsentImage = nil
                        Task { await runAIBodyFatAnalysis(image: img) }
                    }
                }
                Button("改用离线对照图", role: .cancel) {
                    pendingConsentImage = nil
                    mode = .visualChart
                }
            } message: {
                Text("Nornir 会将这张照片直接发送至你配置的第三方视觉 AI（\(config.provider.title) · \(config.snapshot.displayHost)）用于估算体脂区间，不会经过任何中间服务器。建议仅拍摄腰腹不露脸。")
            }
            .alert("尚未配置 AI 模型 Key", isPresented: $showMissingKeyAlert) {
                Button("去设置填写 Key") {
                    dismiss()
                    onOpenSettings()
                }
                Button("用九宫格对照图估算") {
                    mode = .visualChart
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("拍照 AI 估脂复用你在设置中自带的豆包/DeepSeek 视觉 Key；无 Key 也可直接用「对照图」或「围度法」免费离线估算。")
            }
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticTick)
            .sensoryFeedback(.success, trigger: savedTick)
        }
    }

    // MARK: - Mode 1: AI Photo Body Fat Estimation

    private var aiPhotoSection: some View {
        let sky = NornirTheme.categoryColor(for: "sky")
        return VStack(spacing: 16) {
            // Privacy & framing guide card
            NornirCard(padding: 14) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 8) {
                        Image(systemName: "lock.shield.fill")
                            .foregroundStyle(NornirTheme.trainAccent)
                        Text("隐私优先 · 可不露脸拍摄腰腹")
                            .font(.subheadline.weight(.semibold))
                    }
                    Text("自然站立、光线均匀、放松腹部正面或微侧拍摄效果最稳。照片仅存本机及个人私有 iCloud，不经过开发者服务器。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)

                    if let capturedImage {
                        ZStack(alignment: .topTrailing) {
                            Image(uiImage: capturedImage)
                                .resizable()
                                .scaledToFill()
                                .frame(height: 220)
                                .frame(maxWidth: .infinity)
                                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))

                            if isAnalyzing {
                                RoundedRectangle(cornerRadius: 16, style: .continuous)
                                    .fill(.ultraThinMaterial)
                                    .overlay {
                                        VStack(spacing: 10) {
                                            ProgressView()
                                                .controlSize(.large)
                                            Text("正在由 \(config.provider.title) 分析体态特征…")
                                                .font(.caption.weight(.semibold))
                                        }
                                    }
                            } else {
                                Button {
                                    self.capturedImage = nil
                                    self.compressedPhotoData = nil
                                    self.aiResult = nil
                                    self.aiError = nil
                                } label: {
                                    Image(systemName: "xmark")
                                        .font(.caption.bold())
                                        .foregroundStyle(.white)
                                        .frame(width: 28, height: 28)
                                        .glassEffect(.clear.interactive(), in: .circle)
                                }
                                .padding(10)
                                .accessibilityLabel("清除当前照片")
                            }
                        }
                    }

                    HStack(spacing: 10) {
                        Button {
                            if UIImagePickerController.isSourceTypeAvailable(.camera) {
                                showCamera = true
                            } else {
                                showPhotoPicker = true
                            }
                        } label: {
                            Label(capturedImage == nil ? "拍照估体脂" : "重新拍摄", systemImage: "camera.fill")
                                .font(.subheadline.weight(.semibold))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 4)
                        }
                        .buttonStyle(.glassProminent)
                        .tint(sky)
                        .disabled(isAnalyzing)

                        Button {
                            showPhotoPicker = true
                        } label: {
                            Label("相册选图", systemImage: "photo")
                                .font(.subheadline.weight(.semibold))
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 4)
                        }
                        .buttonStyle(.glass)
                        .disabled(isAnalyzing)
                    }

                    TextField("补充说明（选填，如：刚练完充血 / 早起空腹 / 吸气了）", text: $extraHint)
                        .font(.caption)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 8)
                        .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

                    if capturedImage != nil && !isAnalyzing {
                        Button {
                            if let img = capturedImage {
                                handlePickedPhoto(img)
                            }
                        } label: {
                            Label(aiResult == nil ? "开始 AI 估脂" : "按补充说明重新估算", systemImage: "sparkles")
                                .font(.caption.weight(.semibold))
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.bordered)
                        .tint(sky)
                    }
                }
            }

            if let aiError {
                NornirCard(padding: 14) {
                    VStack(alignment: .leading, spacing: 8) {
                        Label("估算未成功", systemImage: "exclamationmark.triangle.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.orange)
                        Text(aiError)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Button("切换到「九宫格对照图」手动估算") {
                            mode = .visualChart
                        }
                        .font(.caption.weight(.semibold))
                        .tint(sky)
                    }
                }
            }

            if let aiResult {
                let matched = tiers[min(max(0, aiResult.tierIndex), tiers.count - 1)]
                let tierColor = NornirTheme.categoryColor(for: matched.colorToken)

                NornirCard(padding: 16) {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack(alignment: .center) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("AI 视觉估算区间")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                HStack(alignment: .lastTextBaseline, spacing: 6) {
                                    Text(String(format: "%.1f%%", adjustedPercent))
                                        .font(.system(size: 36, weight: .bold, design: .rounded))
                                        .foregroundStyle(tierColor)
                                        .monospacedDigit()
                                    Text(aiResult.rangeLabel)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(tierColor)
                                        .padding(.horizontal, 8)
                                        .padding(.vertical, 3)
                                        .background(tierColor.opacity(0.14), in: Capsule())
                                        .monospacedDigit()
                                }
                                Text(aiResult.tierTitle)
                                    .font(.headline)
                            }

                            Spacer()

                            BodyFatTorsoIllustration(
                                tier: matched,
                                sex: config.bodySex,
                                accentColor: tierColor,
                                isSelected: true
                            )
                            .frame(width: 66, height: 82)
                        }

                        Divider()

                        VStack(alignment: .leading, spacing: 6) {
                            Label("视觉特征依据", systemImage: "eye")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                            Text(aiResult.visualObservations)
                                .font(.subheadline)
                                .fixedSize(horizontal: false, vertical: true)
                        }

                        if !aiResult.advice.isEmpty {
                            VStack(alignment: .leading, spacing: 4) {
                                Label("训练 / 饮食建议", systemImage: "lightbulb")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.secondary)
                                Text(aiResult.advice)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                        }

                        Text(aiResult.confidenceNote)
                            .font(.caption2)
                            .foregroundStyle(.tertiary)

                        Divider()

                        fineTuneAndSaveControls(method: .aiPhoto, observationText: aiResult.visualObservations)
                    }
                }
            }

            // Always show compact 9-tier visual chart reference preview below
            NornirCard(padding: 14) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text("\(config.bodySex.title)肚子体脂率 9 档对照参考")
                            .font(.subheadline.weight(.semibold))
                        Spacer()
                        Button("展开自选") {
                            mode = .visualChart
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(sky)
                    }

                    nineTierGrid(interactive: true)
                }
            }
        }
    }

    // MARK: - Mode 2: 9-Tier Visual Comparison Grid (Matches Uploaded Chart)

    private var visualReferenceGridSection: some View {
        let tier = activeTier
        let tierColor = NornirTheme.categoryColor(for: tier.colorToken)

        return VStack(spacing: 16) {
            NornirCard(padding: 14) {
                VStack(alignment: .leading, spacing: 10) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text("\(config.bodySex.title)肚子体脂率对照表")
                            .font(.headline)
                        Text("别只看体重：对照腹部线条与腰腹脂肪堆积点击最接近的一档（无需 API Key）。")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }

                    nineTierGrid(interactive: true)
                }
            }

            NornirCard(padding: 16) {
                VStack(alignment: .leading, spacing: 12) {
                    HStack {
                        VStack(alignment: .leading, spacing: 3) {
                            Text("已选档位：\(tier.rangeLabel) · \(tier.title)")
                                .font(.headline)
                                .foregroundStyle(tierColor)
                            Text(tier.subtitle)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Text(String(format: "%.1f%%", adjustedPercent))
                            .font(.title2.weight(.bold))
                            .fontDesign(.rounded)
                            .foregroundStyle(tierColor)
                            .monospacedDigit()
                    }

                    Text(tier.visualTraits)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)

                    Divider()

                    fineTuneAndSaveControls(method: .visualMatch, observationText: tier.visualTraits)
                }
            }
        }
    }

    private func nineTierGrid(interactive: Bool) -> some View {
        LazyVGrid(
            columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3),
            spacing: 8
        ) {
            ForEach(tiers) { tier in
                let isSelected = tier.index == selectedTierIndex
                let accent = NornirTheme.categoryColor(for: tier.colorToken)

                Button {
                    guard interactive else { return }
                    withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                        syncPercentToTier(index: tier.index)
                    }
                    hapticTick += 1
                } label: {
                    VStack(spacing: 5) {
                        BodyFatTorsoIllustration(
                            tier: tier,
                            sex: config.bodySex,
                            accentColor: accent,
                            isSelected: isSelected
                        )
                        .frame(height: 62)

                        Text(tier.rangeLabel)
                            .font(.caption.weight(.bold))
                            .foregroundStyle(isSelected ? accent : .primary)
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)

                        Text(tier.title)
                            .font(.system(size: 10, weight: .medium))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                    .padding(.vertical, 8)
                    .padding(.horizontal, 5)
                    .frame(maxWidth: .infinity)
                    .background(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .fill(isSelected ? accent.opacity(0.14) : Color(.tertiarySystemGroupedBackground))
                    )
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .strokeBorder(isSelected ? accent : Color.clear, lineWidth: 1.5)
                    )
                }
                .buttonStyle(.plain)
            }
        }
    }

    // MARK: - Mode 3: US Navy Circumference Formula (Zero-Key Offline)

    private var navyFormulaSection: some View {
        let computed = navyComputedPercent
        let matched = computed.map { BodyCompositionAdvisor.matchedTier(for: $0, sex: config.bodySex) }
        let accent = NornirTheme.categoryColor(for: matched?.colorToken ?? "sky")

        return VStack(spacing: 16) {
            NornirCard(padding: 16) {
                VStack(alignment: .leading, spacing: 12) {
                    Label("美国海军围度估脂法（纯本地计算）", systemImage: "ruler")
                        .font(.subheadline.weight(.semibold))
                    Text("用软尺贴皮肤自然测量（不勒紧、不刻意吸腹），适合与拍照估脂交叉验证。")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                        metricInputBox(title: "身高", unit: "cm", text: $heightText)
                        metricInputBox(title: "颈围（喉结下方）", unit: "cm", text: $neckText)
                        metricInputBox(title: config.bodySex == .male ? "腰围（肚脐水平）" : "最细腰围", unit: "cm", text: $waistText)
                        if config.bodySex == .female {
                            metricInputBox(title: "臀围（最宽处）", unit: "cm", text: $hipText)
                        }
                    }
                }
            }

            if let computed, let matched {
                NornirCard(padding: 16) {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("海军公式估算结果")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                HStack(alignment: .lastTextBaseline, spacing: 8) {
                                    Text(String(format: "%.1f%%", computed))
                                        .font(.system(size: 36, weight: .bold, design: .rounded))
                                        .foregroundStyle(accent)
                                        .monospacedDigit()
                                    Text(matched.title)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(accent)
                                }
                            }
                            Spacer()
                            BodyFatTorsoIllustration(
                                tier: matched,
                                sex: config.bodySex,
                                accentColor: accent,
                                isSelected: true
                            )
                            .frame(width: 58, height: 74)
                        }

                        Button {
                            saveNavyBodyFat(percent: computed, tier: matched)
                        } label: {
                            Label("保存体脂记录（\(String(format: "%.1f%%", computed))）", systemImage: "checkmark.circle.fill")
                                .font(.headline)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 6)
                        }
                        .buttonStyle(.glassProminent)
                        .tint(accent)
                    }
                }
            } else {
                NornirCard(padding: 14) {
                    Text("请输入有效的身高、颈围与腰围（腰围需大于颈围 5 cm 以上）即可实时计算。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
        }
    }

    // MARK: - Shared Fine-Tune & Save Controls

    private func fineTuneAndSaveControls(method: BodyFatEstimationMethod, observationText: String) -> some View {
        let tier = BodyCompositionAdvisor.matchedTier(for: adjustedPercent, sex: config.bodySex)
        let accent = NornirTheme.categoryColor(for: tier.colorToken)

        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("微调体脂估值")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                Spacer()
                HStack(spacing: 12) {
                    Button {
                        adjustedPercent = max(5.0, ((adjustedPercent - 0.5) * 10).rounded() / 10)
                        selectedTierIndex = BodyCompositionAdvisor.matchedTier(for: adjustedPercent, sex: config.bodySex).index
                        hapticTick += 1
                    } label: {
                        Image(systemName: "minus.circle.fill")
                            .font(.title3)
                            .foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)

                    Text(String(format: "%.1f%%", adjustedPercent))
                        .font(.headline.weight(.bold))
                        .monospacedDigit()
                        .frame(minWidth: 56)

                    Button {
                        adjustedPercent = min(50.0, ((adjustedPercent + 0.5) * 10).rounded() / 10)
                        selectedTierIndex = BodyCompositionAdvisor.matchedTier(for: adjustedPercent, sex: config.bodySex).index
                        hapticTick += 1
                    } label: {
                        Image(systemName: "plus.circle.fill")
                            .font(.title3)
                            .foregroundStyle(accent)
                    }
                    .buttonStyle(.plain)
                }
            }

            HStack(spacing: 10) {
                HStack {
                    Text("同步体重")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    TextField("选填 kg", text: $optionalWeightText)
                        .keyboardType(.decimalPad)
                        .multilineTextAlignment(.trailing)
                        .font(.subheadline.weight(.semibold))
                        .monospacedDigit()
                    Text("kg")
                        .font(.caption2)
                        .foregroundStyle(.tertiary)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 8)
                .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }

            TextField("备注（选填，如：晨起空腹正面照）", text: $noteText)
                .font(.caption)
                .padding(.horizontal, 10)
                .padding(.vertical, 8)
                .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))

            Button {
                saveBodyFatRecord(method: method, percent: adjustedPercent, tier: tier, observations: observationText)
            } label: {
                let saveTitle = Calendar.current.isDateInToday(targetDate)
                    ? "保存到今日身体记录"
                    : "保存到 \(DayKeyFormatter.shortDateTitle(for: targetDate)) 身体记录"
                Label(saveTitle, systemImage: "checkmark.circle.fill")
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 6)
            }
            .buttonStyle(.glassProminent)
            .tint(accent)
        }
    }

    private func metricInputBox(title: String, unit: String, text: Binding<String>) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(.secondary)
            HStack(spacing: 4) {
                TextField("0", text: text)
                    .keyboardType(.decimalPad)
                    .font(.subheadline.weight(.semibold))
                    .monospacedDigit()
                Text(unit)
                    .font(.caption2)
                    .foregroundStyle(.tertiary)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
    }

    // MARK: - Actions

    private func syncPercentToTier(index: Int) {
        let clampedIdx = min(max(0, index), tiers.count - 1)
        selectedTierIndex = clampedIdx
        adjustedPercent = tiers[clampedIdx].midpoint
    }

    private func handlePickedPhoto(_ image: UIImage) {
        capturedImage = image
        compressedPhotoData = AIVisionService.compressPhoto(image, maxDimension: 1024, quality: 0.72)
        aiError = nil

        guard config.snapshot.isConfigured else {
            showMissingKeyAlert = true
            return
        }
        guard config.hasAcceptedConsent(for: .bodyFatPhoto) else {
            pendingConsentImage = image
            showPrivacyConsentAlert = true
            return
        }
        Task {
            await runAIBodyFatAnalysis(image: image)
        }
    }

    private func runAIBodyFatAnalysis(image: UIImage) async {
        guard let data = compressedPhotoData ?? AIVisionService.compressPhoto(image, maxDimension: 1024, quality: 0.72) else {
            aiError = "图片压缩失败，请重试。"
            return
        }
        compressedPhotoData = data
        isAnalyzing = true
        aiError = nil
        defer { isAnalyzing = false }

        let weightVal = Double(optionalWeightText.replacingOccurrences(of: ",", with: ".")) ?? latestWeightKg
        do {
            let result = try await AIVisionService.analyzeBodyFatPhoto(
                imageData: data,
                sex: config.bodySex,
                heightCm: config.bodyHeightCm,
                weightKg: weightVal,
                extraHint: extraHint,
                config: config.snapshot
            )
            aiResult = result
            selectedTierIndex = result.tierIndex
            adjustedPercent = result.estimatedPercent
            savedTick += 1
        } catch {
            aiError = error.localizedDescription
        }
    }

    private func saveBodyFatRecord(
        method: BodyFatEstimationMethod,
        percent: Double,
        tier: BodyFatTier,
        observations: String
    ) {
        let parsedWeight = Double(optionalWeightText.replacingOccurrences(of: ",", with: ".")) ?? 0
        let cal = Calendar.current
        let nowComps = cal.dateComponents([.hour, .minute, .second], from: Date())
        let recordedDate = cal.date(
            bySettingHour: nowComps.hour ?? 9,
            minute: nowComps.minute ?? 0,
            second: nowComps.second ?? 0,
            of: DayKeyFormatter.startOfDay(targetDate)
        ) ?? targetDate

        let record = BodyMetricRecord(
            recordedAt: recordedDate,
            weightKg: max(0, parsedWeight),
            bodyFatPercent: percent,
            bodyFatRangeLabel: aiResult != nil && method == .aiPhoto ? aiResult!.rangeLabel : tier.rangeLabel,
            bodyFatTierTitle: aiResult != nil && method == .aiPhoto ? aiResult!.tierTitle : tier.title,
            estimationMethod: method,
            visualObservations: observations,
            note: noteText.trimmingCharacters(in: .whitespacesAndNewlines),
            heightCm: config.bodyHeightCm,
            photoData: method == .aiPhoto ? compressedPhotoData : nil
        )
        modelContext.insert(record)
        try? modelContext.save()
        savedTick += 1
        Task {
            let synced = await HealthKitSyncService.shared.syncBodyMetric(record)
            if synced {
                record.syncedToHealthKit = true
                try? modelContext.save()
            }
        }
        dismiss()
    }

    private func saveNavyBodyFat(percent: Double, tier: BodyFatTier) {
        let h = Double(heightText.replacingOccurrences(of: ",", with: ".")) ?? config.bodyHeightCm
        let n = Double(neckText.replacingOccurrences(of: ",", with: ".")) ?? 0
        let w = Double(waistText.replacingOccurrences(of: ",", with: ".")) ?? 0
        let hip = Double(hipText.replacingOccurrences(of: ",", with: ".")) ?? 0
        let parsedWeight = Double(optionalWeightText.replacingOccurrences(of: ",", with: ".")) ?? 0
        if h >= 100 && h <= 240 {
            config.bodyHeightCm = h
        }

        let record = BodyMetricRecord(
            recordedAt: targetDate,
            weightKg: max(0, parsedWeight),
            bodyFatPercent: percent,
            bodyFatRangeLabel: tier.rangeLabel,
            bodyFatTierTitle: tier.title,
            estimationMethod: .navyFormula,
            visualObservations: "海军公式计算：身高 \(Int(h))cm · 颈围 \(Int(n))cm · 腰围 \(Int(w))cm" + (config.bodySex == .female ? " · 臀围 \(Int(hip))cm" : ""),
            note: noteText.trimmingCharacters(in: .whitespacesAndNewlines),
            heightCm: h,
            waistCm: w,
            neckCm: n,
            hipCm: config.bodySex == .female ? hip : 0
        )
        modelContext.insert(record)
        try? modelContext.save()
        savedTick += 1
        Task {
            let synced = await HealthKitSyncService.shared.syncBodyMetric(record)
            if synced {
                record.syncedToHealthKit = true
                try? modelContext.save()
            }
        }
        dismiss()
    }
}

// MARK: - Vector Torso Illustration for the 9-Tier Body Fat Reference Grid

struct BodyFatTorsoIllustration: View {
    let tier: BodyFatTier
    let sex: BodySex
    let accentColor: Color
    let isSelected: Bool

    var body: some View {
        Canvas { context, size in
            let w = size.width
            let h = size.height
            let cx = w * 0.5
            let fullness = CGFloat(tier.waistFullness)
            let absDef = CGFloat(tier.absDefinition)

            let shoulderHalf = w * (sex == .male ? 0.34 : 0.28)
            let chestHalf = w * (sex == .male ? 0.28 : 0.25) + fullness * w * 0.05
            let waistHalf = w * (sex == .male ? 0.20 : 0.17) + fullness * w * 0.20
            let hipHalf = w * (sex == .male ? 0.23 : 0.27) + fullness * w * 0.13

            let topY = h * 0.08
            let chestY = h * 0.28
            let waistY = h * 0.56
            let shortsTopY = h * 0.71
            let bottomY = h * 0.94

            // Torso skin silhouette
            var torso = Path()
            torso.move(to: CGPoint(x: cx - shoulderHalf * 0.38, y: topY))
            torso.addLine(to: CGPoint(x: cx + shoulderHalf * 0.38, y: topY))
            torso.addQuadCurve(
                to: CGPoint(x: cx + shoulderHalf, y: h * 0.19),
                control: CGPoint(x: cx + shoulderHalf * 0.85, y: topY + h * 0.03)
            )
            torso.addCurve(
                to: CGPoint(x: cx + waistHalf, y: waistY),
                control1: CGPoint(x: cx + chestHalf, y: chestY),
                control2: CGPoint(x: cx + waistHalf * (1.0 + fullness * 0.12), y: h * 0.44)
            )
            torso.addQuadCurve(
                to: CGPoint(x: cx + hipHalf, y: shortsTopY),
                control: CGPoint(x: cx + max(waistHalf, hipHalf) * 1.04, y: h * 0.65)
            )
            torso.addLine(to: CGPoint(x: cx - hipHalf, y: shortsTopY))
            torso.addQuadCurve(
                to: CGPoint(x: cx - waistHalf, y: waistY),
                control: CGPoint(x: cx - max(waistHalf, hipHalf) * 1.04, y: h * 0.65)
            )
            torso.addCurve(
                to: CGPoint(x: cx - shoulderHalf, y: h * 0.19),
                control1: CGPoint(x: cx - waistHalf * (1.0 + fullness * 0.12), y: h * 0.44),
                control2: CGPoint(x: cx - chestHalf, y: chestY)
            )
            torso.addQuadCurve(
                to: CGPoint(x: cx - shoulderHalf * 0.38, y: topY),
                control: CGPoint(x: cx - shoulderHalf * 0.85, y: topY + h * 0.03)
            )
            torso.closeSubpath()

            let skinFill = isSelected
                ? accentColor.opacity(0.26)
                : Color.secondary.opacity(0.18)
            let contourStroke = isSelected
                ? accentColor.opacity(0.85)
                : Color.secondary.opacity(0.45)

            context.fill(torso, with: .color(skinFill))
            context.stroke(torso, with: .color(contourStroke), lineWidth: 1.2)

            // Shorts band (echoing the clean sports reference chart)
            var shorts = Path()
            shorts.move(to: CGPoint(x: cx - hipHalf, y: shortsTopY))
            shorts.addLine(to: CGPoint(x: cx + hipHalf, y: shortsTopY))
            shorts.addLine(to: CGPoint(x: cx + hipHalf * 0.96, y: bottomY))
            shorts.addLine(to: CGPoint(x: cx + w * 0.03, y: bottomY))
            shorts.addLine(to: CGPoint(x: cx, y: h * 0.84))
            shorts.addLine(to: CGPoint(x: cx - w * 0.03, y: bottomY))
            shorts.addLine(to: CGPoint(x: cx - hipHalf * 0.96, y: bottomY))
            shorts.closeSubpath()

            context.fill(shorts, with: .color(accentColor.opacity(isSelected ? 0.85 : 0.48)))

            // Subtle abdominal contour lines for leaner tiers (absDefinition > 0.2)
            if absDef > 0.2 {
                let lineColor = contourStroke.opacity(Double(absDef) * 0.85)
                var centerLine = Path()
                centerLine.move(to: CGPoint(x: cx, y: h * 0.34))
                centerLine.addLine(to: CGPoint(x: cx, y: h * 0.62))
                context.stroke(centerLine, with: .color(lineColor), lineWidth: 0.9)

                let absHalf = waistHalf * 0.46
                for row in 0..<3 {
                    let y = h * (0.38 + CGFloat(row) * 0.085)
                    var seg = Path()
                    seg.move(to: CGPoint(x: cx - absHalf, y: y))
                    seg.addLine(to: CGPoint(x: cx + absHalf, y: y))
                    context.stroke(seg, with: .color(lineColor.opacity(0.7)), lineWidth: 0.8)
                }
            } else if fullness > 0.58 {
                // Soft lower abdominal fullness arc for higher body fat tiers
                let curveColor = contourStroke.opacity(Double(fullness) * 0.65)
                var bellyArc = Path()
                let arcW = waistHalf * (0.55 + fullness * 0.2)
                bellyArc.move(to: CGPoint(x: cx - arcW, y: h * 0.56))
                bellyArc.addQuadCurve(
                    to: CGPoint(x: cx + arcW, y: h * 0.56),
                    control: CGPoint(x: cx, y: h * (0.62 + fullness * 0.07))
                )
                context.stroke(bellyArc, with: .color(curveColor), lineWidth: 1.0)
            }

            // Minimal navel dot
            let navelRect = CGRect(x: cx - 1.4, y: h * (0.55 + fullness * 0.03) - 1.4, width: 2.8, height: 2.8)
            context.fill(Path(ellipseIn: navelRect), with: .color(contourStroke.opacity(0.6)))
        }
        .accessibilityHidden(true)
    }
}
