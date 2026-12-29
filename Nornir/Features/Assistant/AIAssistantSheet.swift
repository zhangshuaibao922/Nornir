import PhotosUI
import SwiftData
import SwiftUI
import UIKit

struct AIAssistantSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.modelContext) private var modelContext
    @Environment(\.openURL) private var openURL
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    @Binding var activeTab: NornirTab
    @Binding var selectedDate: Date
    let onOpenSettings: () -> Void

    @State private var config = AIConfigStore.shared
    @State private var store = AssistantConversationStore.shared
    @State private var speech = SpeechInputManager()

    @State private var draftText: String = ""
    @State private var attachedImageData: Data? = nil
    @State private var showCamera = false
    @State private var showPhotoPicker = false
    @State private var selectedPhotoItem: PhotosPickerItem? = nil

    @State private var selectedDetent: PresentationDetent = .large
    @State private var pendingPayloadForConsent: (text: String, imageData: Data?)? = nil
    @State private var showConsentAlert = false
    @State private var showClearConfirm = false
    @State private var hapticSuccessCount = 0
    @State private var hapticSoftCount = 0
    @FocusState private var isComposerFocused: Bool

    private let starterPrompts: [(symbol: String, tint: Color, text: String)] = [
        ("figure.strengthtraining.traditional", NornirTheme.trainAccent, "今天练了60分钟，坐姿推胸50kg 4组10次，跑步机20分钟"),
        ("calendar", NornirTheme.trainAccent, "帮我安排下周的三分化周计划"),
        ("fork.knife", NornirTheme.mealsAccent, "记一笔午饭鸡胸肉沙拉大约520大卡，花了38元"),
        ("chart.bar.xaxis", NornirTheme.spendAccent, "总结我这周的训练、饮食和开销")
    ]

    private var activeAccent: Color {
        switch activeTab {
        case .train: return NornirTheme.trainAccent
        case .meals: return NornirTheme.mealsAccent
        case .spend: return NornirTheme.spendAccent
        }
    }

    private var activeFilledAccent: Color {
        activeTab == .train ? NornirTheme.trainFilledAccent : activeAccent
    }

    var body: some View {
        NavigationStack {
            Group {
                if !config.snapshot.isConfigured {
                    unconfiguredView
                } else {
                    chatWorkspaceView
                }
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("AI 助手")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") {
                        _ = speech.stopListening()
                        dismiss()
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Menu {
                        Button("新对话", systemImage: "square.and.pencil") {
                            _ = speech.stopListening()
                            store.clearConversation()
                        }
                        if !store.messages.isEmpty {
                            Button("清除对话记录", systemImage: "trash", role: .destructive) {
                                showClearConfirm = true
                            }
                        }
                        Divider()
                        Button("AI 设置", systemImage: "gearshape") {
                            _ = speech.stopListening()
                            dismiss()
                            DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) {
                                onOpenSettings()
                            }
                        }
                    } label: {
                        Image(systemName: "ellipsis")
                    }
                    .accessibilityLabel("助手选项")
                }
            }
            .photosPicker(isPresented: $showPhotoPicker, selection: $selectedPhotoItem, matching: .images)
            .onChange(of: selectedPhotoItem) { _, newItem in
                guard let newItem else { return }
                Task {
                    if let data = try? await newItem.loadTransferable(type: Data.self),
                       let img = UIImage(data: data),
                       let compressed = AIVisionService.compressPhoto(img) {
                        attachedImageData = compressed
                        hapticSoftCount += 1
                    }
                    selectedPhotoItem = nil
                }
            }
            .fullScreenCover(isPresented: $showCamera) {
                CameraCaptureSheet { image in
                    if let compressed = AIVisionService.compressPhoto(image) {
                        attachedImageData = compressed
                        hapticSoftCount += 1
                    }
                }
                .ignoresSafeArea()
            }
            .alert("允许使用 \(config.provider.title) 处理你的数据？", isPresented: $showConsentAlert) {
                Button("允许并继续") {
                    config.setConsent(true, for: .assistantChat)
                    if let pending = pendingPayloadForConsent {
                        pendingPayloadForConsent = nil
                        dispatchSend(text: pending.text, imageData: pending.imageData)
                    }
                }
                Button("取消", role: .cancel) {
                    pendingPayloadForConsent = nil
                }
            } message: {
                Text("为完成你的请求，Nornir 会将你发送的消息、图片及所需的训练、饮食、身体或账单数据直接发送至 \(config.provider.title)（\(config.snapshot.displayHost)）。你可以随时在设置中调整访问权限。")
            }
            .confirmationDialog(
                "清除本机 AI 对话记录？",
                isPresented: $showClearConfirm,
                titleVisibility: .visible
            ) {
                Button("清除对话记录", role: .destructive) {
                    store.clearConversation()
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("仅清除聊天记录，已保存的训练、饮食、身体和账单数据不受影响。")
            }
            .confirmationDialog(
                store.activePendingDelete?.title ?? "确认删除？",
                isPresented: Binding(
                    get: { store.activePendingDelete != nil },
                    set: { isPresented in
                        if !isPresented && store.activePendingDelete != nil {
                            store.cancelNextDelete()
                        }
                    }
                ),
                titleVisibility: .visible
            ) {
                if let pending = store.activePendingDelete {
                    Button(pending.destructiveButtonTitle, role: .destructive) {
                        Task {
                            await store.confirmNextDelete(in: modelContext)
                            hapticSuccessCount += 1
                        }
                    }
                    Button("取消", role: .cancel) {
                        store.cancelNextDelete()
                    }
                }
            } message: {
                if let pending = store.activePendingDelete {
                    Text(pending.detail)
                }
            }
            .sensoryFeedback(.success, trigger: hapticSuccessCount)
            .sensoryFeedback(.impact(flexibility: .soft), trigger: hapticSoftCount)
        }
        .presentationDetents([.medium, .large], selection: $selectedDetent)
        .presentationDragIndicator(.visible)
        .onChange(of: isComposerFocused) { _, focused in
            if focused {
                withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                    selectedDetent = .large
                }
            }
        }
        .onDisappear {
            _ = speech.stopListening()
        }
    }

    // MARK: - Unconfigured Empty Gate (BYOK Compliant)

    private var unconfiguredView: some View {
        VStack(spacing: 20) {
            Spacer()

            Image(systemName: "sparkles")
                .font(.system(size: 42, weight: .semibold))
                .foregroundStyle(activeAccent)
                .frame(width: 76, height: 76)
                .background(activeAccent.opacity(0.12), in: Circle())

            VStack(spacing: 8) {
                Text("开启 AI 助手")
                    .font(.title2.weight(.bold))
                Text("填入你自己的 OpenAI 或兼容服务商 API Key，支持语音口述或发照片，一句话记录训练、排周计划、记餐与记账。")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 28)
            }

            VStack(spacing: 12) {
                Button {
                    config.applyPreset(.openai)
                    dismiss()
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) {
                        onOpenSettings()
                    }
                } label: {
                    Text("去设置配置 OpenAI Key")
                        .font(.headline)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 6)
                }
                .buttonStyle(.glassProminent)
                .tint(activeFilledAccent)
                .padding(.horizontal, 28)

                Button("选择其他服务商（DeepSeek / 豆包 / 自定义）") {
                    dismiss()
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) {
                        onOpenSettings()
                    }
                }
                .font(.subheadline)
                .foregroundStyle(.secondary)
            }

            Spacer()

            Text("无 Key 时，训练、周计划、手动/扫码记餐与离线记账仍可完整使用。")
                .font(.caption)
                .foregroundStyle(.tertiary)
                .padding(.bottom, 16)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: - Chat Workspace

    private var chatWorkspaceView: some View {
        VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(spacing: 16) {
                        if store.messages.isEmpty {
                            starterEmptyState
                        } else {
                            ForEach(store.messages) { msg in
                                messageBlock(msg)
                                    .id(msg.id)
                            }
                        }
                        Color.clear
                            .frame(height: 8)
                            .id("assistant-bottom")
                    }
                    .padding(.horizontal, NornirTheme.spacingMD)
                    .padding(.top, 12)
                    .padding(.bottom, 16)
                }
                .scrollDismissesKeyboard(.interactively)
                .onChange(of: store.messages.count) { _, _ in
                    withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                        proxy.scrollTo("assistant-bottom", anchor: .bottom)
                    }
                }
                .onChange(of: store.messages.last?.toolSteps.count ?? 0) { _, _ in
                    withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                        proxy.scrollTo("assistant-bottom", anchor: .bottom)
                    }
                }
            }

            composerArea
        }
    }

    // MARK: - Starter Empty State

    private var starterEmptyState: some View {
        VStack(spacing: 20) {
            VStack(spacing: 8) {
                Image(systemName: "sparkles")
                    .font(.system(size: 32, weight: .semibold))
                    .foregroundStyle(activeAccent)
                    .padding(.top, 16)

                Text("今天想记录什么？")
                    .font(.title3.weight(.bold))

                Text("支持语音口述、文字输入或直接发餐食/账单照片。")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }

            NornirCard(padding: 0) {
                VStack(spacing: 0) {
                    ForEach(Array(starterPrompts.enumerated()), id: \.offset) { idx, item in
                        Button {
                            draftText = item.text
                            isComposerFocused = true
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: item.symbol)
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(item.tint)
                                    .frame(width: 24)
                                Text(item.text)
                                    .font(.subheadline)
                                    .foregroundStyle(.primary)
                                    .multilineTextAlignment(.leading)
                                    .lineLimit(2)
                                Spacer(minLength: 4)
                                Image(systemName: "arrow.up.left")
                                    .font(.caption)
                                    .foregroundStyle(.tertiary)
                            }
                            .padding(.horizontal, 16)
                            .padding(.vertical, 13)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        if idx < starterPrompts.count - 1 {
                            Divider().padding(.leading, 52)
                        }
                    }
                }
            }

            HStack(spacing: 6) {
                Text("当前日期 · \(DayKeyFormatter.shortDateTitle(for: selectedDate))")
                Text("·")
                Text("\(config.provider.title) (\(config.modelName))")
            }
            .font(.caption)
            .foregroundStyle(.secondary)
            .monospacedDigit()
        }
    }

    // MARK: - Message Bubbles, Tool Status & Action Cards

    @ViewBuilder
    private func messageBlock(_ message: AssistantChatMessage) -> some View {
        if message.role == .user {
            HStack {
                Spacer(minLength: 48)
                VStack(alignment: .trailing, spacing: 6) {
                    if let imgData = message.imageData, let uiImg = UIImage(data: imgData) {
                        Image(uiImage: uiImg)
                            .resizable()
                            .scaledToFill()
                            .frame(width: 168, height: 128)
                            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                    }
                    if !message.text.isEmpty {
                        Text(message.text)
                            .font(.body)
                            .foregroundStyle(.white)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .background(activeFilledAccent, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                    }
                }
            }
        } else {
            VStack(alignment: .leading, spacing: 10) {
                if !message.toolSteps.isEmpty {
                    VStack(alignment: .leading, spacing: 6) {
                        ForEach(message.toolSteps) { step in
                            toolStepRow(step)
                        }
                    }
                }

                if message.isStreaming && message.text.isEmpty && message.toolSteps.isEmpty {
                    HStack(spacing: 8) {
                        ProgressView().controlSize(.small)
                        Text("正在思考…")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                } else if !message.text.isEmpty {
                    Text(message.text)
                        .font(.body)
                        .foregroundStyle(.primary)
                        .textSelection(.enabled)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 11)
                        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                }

                ForEach(message.actionCards) { card in
                    actionReceiptCard(card)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func toolStepRow(_ step: AssistantToolStep) -> some View {
        HStack(spacing: 7) {
            switch step.status {
            case .running:
                ProgressView()
                    .controlSize(.mini)
            case .awaitingConfirmation:
                Image(systemName: "hand.raised.fill")
                    .font(.caption)
                    .foregroundStyle(.orange)
            case .completed:
                Image(systemName: "checkmark.circle.fill")
                    .font(.caption)
                    .foregroundStyle(accentColor(for: step.module))
            case .failed:
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.caption)
                    .foregroundStyle(.red)
            case .undone:
                Image(systemName: "arrow.uturn.backward.circle.fill")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            Text(step.label)
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(2)
        }
        .padding(.horizontal, 11)
        .padding(.vertical, 6)
        .background(Color(.secondarySystemGroupedBackground), in: Capsule())
    }

    private func actionReceiptCard(_ card: AssistantActionCard) -> some View {
        let tint = accentColor(for: card.module)
        return NornirCard(padding: 14) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .top, spacing: 8) {
                    Image(systemName: card.isUndone ? "arrow.uturn.backward.circle.fill" : "checkmark.circle.fill")
                        .font(.headline)
                        .foregroundStyle(card.isUndone ? Color.secondary : tint)

                    VStack(alignment: .leading, spacing: 2) {
                        Text(card.isUndone ? "\(card.title)（已撤销）" : card.title)
                            .font(.headline)
                            .foregroundStyle(card.isUndone ? .secondary : .primary)
                        if !card.subtitle.isEmpty {
                            Text(card.subtitle)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .monospacedDigit()
                        }
                    }

                    Spacer()
                }

                if !card.metrics.isEmpty {
                    HStack(spacing: 12) {
                        ForEach(card.metrics) { metric in
                            VStack(alignment: .leading, spacing: 2) {
                                Text(metric.value)
                                    .font(.system(.headline, design: .rounded).weight(.bold))
                                    .monospacedDigit()
                                    .foregroundStyle(card.isUndone ? .secondary : .primary)
                                Text(metric.label)
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                    }
                    .padding(.vertical, 8)
                    .padding(.horizontal, 10)
                    .background(Color(.tertiarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }

                if !card.detailLines.isEmpty {
                    VStack(spacing: 6) {
                        ForEach(card.detailLines) { line in
                            HStack {
                                Text(line.left)
                                    .font(.subheadline)
                                    .foregroundStyle(.primary)
                                    .lineLimit(1)
                                Spacer()
                                Text(line.right)
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                    .monospacedDigit()
                            }
                        }
                    }
                }

                if let footer = card.footerNote, !footer.isEmpty {
                    Text(footer)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Divider()

                HStack {
                    Button {
                        jumpToCardTarget(card)
                    } label: {
                        Text(viewButtonTitle(for: card.module))
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(tint)
                    }
                    .buttonStyle(.plain)

                    Spacer()

                    if card.undoPayload != nil && !card.isUndone {
                        Button("撤销") {
                            Task {
                                await store.undoAction(cardID: card.id, in: modelContext)
                                hapticSuccessCount += 1
                            }
                        }
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .opacity(card.isUndone ? 0.65 : 1.0)
    }

    // MARK: - Floating Liquid Glass Composer (Text + Voice + Photo)

    private var composerArea: some View {
        VStack(spacing: 8) {
            // Speech error / permission prompt banner
            if let speechErr = speech.errorMessage {
                HStack(spacing: 8) {
                    Image(systemName: "mic.slash.fill")
                        .font(.caption)
                        .foregroundStyle(.orange)
                    Text(speechErr)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                    Spacer()
                    if speech.permissionDenied, let settingsURL = URL(string: UIApplication.openSettingsURLString) {
                        Button("去设置") {
                            openURL(settingsURL)
                        }
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(activeAccent)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                .padding(.horizontal, NornirTheme.spacingMD)
            }

            // Attached photo thumbnail preview
            if let data = attachedImageData, let uiImg = UIImage(data: data) {
                HStack(spacing: 10) {
                    ZStack(alignment: .topTrailing) {
                        Image(uiImage: uiImg)
                            .resizable()
                            .scaledToFill()
                            .frame(width: 60, height: 60)
                            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                        Button {
                            withAnimation(NornirMotion.snappy(reduceMotion: reduceMotion)) {
                                attachedImageData = nil
                            }
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.subheadline)
                                .foregroundStyle(.white, Color.black.opacity(0.65))
                        }
                        .offset(x: 6, y: -6)
                        .accessibilityLabel("移除图片")
                    }

                    VStack(alignment: .leading, spacing: 2) {
                        Text("已附加照片")
                            .font(.caption.weight(.semibold))
                        Text("使用模型：\(config.snapshot.effectiveVisionModelName)")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .padding(.horizontal, NornirTheme.spacingMD)
            }

            // Live voice listening strip when recording
            if speech.isRecording {
                liveVoiceRecordingBar
                    .padding(.horizontal, NornirTheme.spacingMD)
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
            }

            GlassEffectContainer(spacing: 8) {
                HStack(alignment: .bottom, spacing: 6) {
                    // Photo attachment button (Camera / Library)
                    Menu {
                        if UIImagePickerController.isSourceTypeAvailable(.camera) {
                            Button("拍摄照片", systemImage: "camera") {
                                showCamera = true
                            }
                        }
                        Button("从相册选择", systemImage: "photo.on.rectangle") {
                            showPhotoPicker = true
                        }
                    } label: {
                        Image(systemName: attachedImageData == nil ? "photo.badge.plus" : "photo.fill")
                            .font(.system(size: 18, weight: .semibold))
                            .foregroundStyle(attachedImageData == nil ? Color.secondary : activeAccent)
                            .frame(width: 36, height: 38)
                    }
                    .padding(.leading, 6)
                    .padding(.bottom, 3)
                    .disabled(store.isSending)
                    .accessibilityLabel("添加照片")

                    TextField(speech.isRecording ? "正在聆听，请直接说话…" : "输入消息或点麦克风口述…", text: $draftText, axis: .vertical)
                        .lineLimit(1...4)
                        .focused($isComposerFocused)
                        .font(.body)
                        .padding(.vertical, 10)
                        .submitLabel(.send)
                        .onSubmit {
                            attemptSend()
                        }

                    // Voice dictation toggle button
                    Button {
                        toggleVoiceInput()
                    } label: {
                        Image(systemName: speech.isRecording ? "stop.circle.fill" : "mic.fill")
                            .font(.system(size: speech.isRecording ? 28 : 19, weight: .semibold))
                            .foregroundStyle(speech.isRecording ? Color.red : activeAccent)
                            .frame(width: 36, height: 38)
                    }
                    .disabled(store.isSending)
                    .padding(.bottom, 3)
                    .accessibilityLabel(speech.isRecording ? "停止语音输入" : "开始语音输入")

                    // Send button
                    Button {
                        attemptSend()
                    } label: {
                        Image(systemName: store.isSending ? "ellipsis.circle.fill" : "arrow.up.circle.fill")
                            .font(.system(size: 30, weight: .semibold))
                            .foregroundStyle(canSend ? activeFilledAccent : Color(.tertiaryLabel))
                            .frame(width: 38, height: 38)
                    }
                    .disabled(!canSend)
                    .padding(.trailing, 4)
                    .padding(.bottom, 3)
                    .accessibilityLabel("发送消息")
                }
                .glassEffect(.regular.interactive(), in: RoundedRectangle(cornerRadius: 24, style: .continuous))
            }
            .padding(.horizontal, NornirTheme.spacingMD)
            .padding(.bottom, 10)
            .padding(.top, 2)
        }
        .background(Color(.systemGroupedBackground))
        .animation(NornirMotion.snappy(reduceMotion: reduceMotion), value: speech.isRecording)
    }

    private var liveVoiceRecordingBar: some View {
        HStack(spacing: 12) {
            // Subtle animated live audio-level bars
            HStack(spacing: 3) {
                ForEach(0..<5, id: \.self) { idx in
                    let factor: Double = [0.45, 0.85, 1.0, 0.78, 0.52][idx]
                    let h = max(5, min(22, 5 + speech.audioLevel * 18 * factor))
                    Capsule()
                        .fill(Color.red)
                        .frame(width: 3, height: h)
                        .animation(.easeOut(duration: 0.10), value: speech.audioLevel)
                }
            }
            .frame(height: 22)

            Text("正在听你说话（中文）…")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.primary)

            Spacer()

            Button("取消") {
                draftText = speech.cancelListening()
                hapticSoftCount += 1
            }
            .font(.caption.weight(.medium))
            .foregroundStyle(.secondary)
            .buttonStyle(.plain)

            Button {
                let finalText = speech.stopListening()
                if !finalText.isEmpty { draftText = finalText }
                hapticSoftCount += 1
                attemptSend()
            } label: {
                Text("说完发送")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(activeFilledAccent, in: Capsule())
            }
            .buttonStyle(.plain)
            .disabled(draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && attachedImageData == nil)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 9)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private var canSend: Bool {
        !store.isSending && (!draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || attachedImageData != nil)
    }

    // MARK: - Actions

    private func toggleVoiceInput() {
        hapticSoftCount += 1
        if speech.isRecording {
            let finalText = speech.stopListening()
            if !finalText.isEmpty {
                draftText = finalText
            }
        } else {
            isComposerFocused = false
            withAnimation(NornirMotion.standard(reduceMotion: reduceMotion)) {
                selectedDetent = .large
            }
            Task {
                await speech.startListening(existingText: draftText) { updated in
                    draftText = updated
                }
            }
        }
    }

    private func attemptSend() {
        if speech.isRecording {
            let spoken = speech.stopListening()
            if !spoken.isEmpty { draftText = spoken }
        }
        let text = draftText.trimmingCharacters(in: .whitespacesAndNewlines)
        let image = attachedImageData
        guard (!text.isEmpty || image != nil), !store.isSending else { return }

        if !config.hasAcceptedConsent(for: .assistantChat) {
            pendingPayloadForConsent = (text, image)
            showConsentAlert = true
            return
        }

        dispatchSend(text: text, imageData: image)
    }

    private func dispatchSend(text: String, imageData: Data?) {
        draftText = ""
        attachedImageData = nil
        isComposerFocused = false
        Task {
            await store.sendMessage(
                text,
                imageData: imageData,
                activeTab: activeTab,
                selectedDate: selectedDate,
                in: modelContext
            )
            if store.lastError == nil {
                hapticSuccessCount += 1
            }
        }
    }

    private func jumpToCardTarget(_ card: AssistantActionCard) {
        if let tab = NornirTab(rawValue: card.targetTabRaw) {
            activeTab = tab
        }
        if let dayKey = card.targetDayKey, let date = DayKeyFormatter.date(from: dayKey) {
            selectedDate = date
        }
        dismiss()
    }

    private func viewButtonTitle(for module: AssistantModuleAccent) -> String {
        switch module {
        case .train: return "查看训练"
        case .body: return "查看身体"
        case .meals: return "查看饮食"
        case .spend: return "查看账单"
        case .neutral: return "查看详情"
        }
    }

    private func accentColor(for module: AssistantModuleAccent) -> Color {
        switch module {
        case .train, .body: return NornirTheme.trainAccent
        case .meals: return NornirTheme.mealsAccent
        case .spend: return NornirTheme.spendAccent
        case .neutral: return activeAccent
        }
    }
}
