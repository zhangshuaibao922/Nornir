@preconcurrency import AVFoundation
import Foundation
import Observation
@preconcurrency import Speech

/// Dedicated non-MainActor audio & Speech capture worker.
/// CRITICAL (Swift 6 Strict Concurrency):
/// Every Objective-C / C callback (`SFSpeechRecognizer.requestAuthorization`, `AVAudioNode.installTap`,
/// `SFSpeechRecognizer.recognitionTask`) MUST be constructed inside a strictly non-isolated type/function.
/// Constructing them inside a `@MainActor` class causes Swift 6 to inject `_swift_task_isCurrentExecutor` +
/// `_swift_task_reportUnexpectedExecutor` on background audio/XPC queues, crashing the app immediately.
private final class SpeechCapturePipeline: @unchecked Sendable {
    private let audioQueue = DispatchQueue(label: "com.nornir.speech.audio", qos: .userInitiated)
    private let stateLock = NSLock()
    private var isActive = false
    private var audioEngine: AVAudioEngine?
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    private var lastLevelDispatchTime: CFAbsoluteTime = 0

    static func requestPermissions() async -> (mic: Bool, speech: Bool) {
        let micGranted: Bool
        switch AVAudioApplication.shared.recordPermission {
        case .granted:
            micGranted = true
        case .denied:
            micGranted = false
        case .undetermined:
            micGranted = await AVAudioApplication.requestRecordPermission()
        @unknown default:
            micGranted = await AVAudioApplication.requestRecordPermission()
        }
        guard micGranted else { return (false, false) }

        let currentSpeech = SFSpeechRecognizer.authorizationStatus()
        let speechStatus: SFSpeechRecognizerAuthorizationStatus
        if currentSpeech != .notDetermined {
            speechStatus = currentSpeech
        } else {
            speechStatus = await requestSpeechAuthorizationNonIsolated()
        }
        return (true, speechStatus == .authorized)
    }

    private static func requestSpeechAuthorizationNonIsolated() async -> SFSpeechRecognizerAuthorizationStatus {
        await withCheckedContinuation { continuation in
            SFSpeechRecognizer.requestAuthorization { status in
                continuation.resume(returning: status)
            }
        }
    }

    func start(
        locale: Locale,
        onReady: @escaping @Sendable () -> Void,
        onLevel: @escaping @Sendable (Double) -> Void,
        onTranscript: @escaping @Sendable (String, Bool) -> Void,
        onError: @escaping @Sendable (String) -> Void
    ) {
        audioQueue.async { [weak self] in
            guard let self else { return }
            self.stopOnAudioQueue()

            do {
                try self.startOnAudioQueue(
                    locale: locale,
                    onLevel: onLevel,
                    onTranscript: onTranscript,
                    onError: onError
                )
                DispatchQueue.main.async {
                    onReady()
                }
            } catch {
                self.stopOnAudioQueue()
                let message = error.localizedDescription
                NornirLogStore.shared.error(.speech, "启动语音失败：\(message)")
                DispatchQueue.main.async {
                    onError("无法启动语音输入：\(message)")
                }
            }
        }
    }

    func stop() {
        stateLock.lock()
        isActive = false
        stateLock.unlock()

        audioQueue.async { [weak self] in
            self?.stopOnAudioQueue()
        }
    }

    private func startOnAudioQueue(
        locale: Locale,
        onLevel: @escaping @Sendable (Double) -> Void,
        onTranscript: @escaping @Sendable (String, Bool) -> Void,
        onError: @escaping @Sendable (String) -> Void
    ) throws {
        let speechRecognizer = SFSpeechRecognizer(locale: locale)
            ?? SFSpeechRecognizer(locale: Locale.current)
        guard let speechRecognizer else {
            throw NSError(domain: "NornirSpeech", code: -10, userInfo: [NSLocalizedDescriptionKey: "当前设备不支持语音识别。"])
        }
        guard speechRecognizer.isAvailable else {
            throw NSError(domain: "NornirSpeech", code: -11, userInfo: [NSLocalizedDescriptionKey: "系统语音识别服务暂不可用，请稍后再试。"])
        }

        let audioSession = AVAudioSession.sharedInstance()
        try audioSession.setCategory(.record, mode: .measurement, options: [.duckOthers])
        try audioSession.setActive(true, options: .notifyOthersOnDeactivation)

        let engine = AVAudioEngine()
        let inputNode = engine.inputNode
        let outFormat = inputNode.outputFormat(forBus: 0)
        let inFormat = inputNode.inputFormat(forBus: 0)

        NornirLogStore.shared.info(
            .speech,
            "准备启动语音输入 locale=\(speechRecognizer.locale.identifier) outSR=\(Int(outFormat.sampleRate)) ch=\(outFormat.channelCount) inSR=\(Int(inFormat.sampleRate)) onDevice=\(speechRecognizer.supportsOnDeviceRecognition)"
        )

        guard outFormat.sampleRate > 0, outFormat.channelCount > 0 else {
            try? audioSession.setActive(false, options: .notifyOthersOnDeactivation)
            throw NSError(domain: "NornirSpeech", code: -12, userInfo: [NSLocalizedDescriptionKey: "未检测到可用麦克风输入通道。"])
        }

        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        request.addsPunctuation = true
        request.requiresOnDeviceRecognition = false

        stateLock.lock()
        isActive = true
        audioEngine = engine
        recognitionRequest = request
        lastLevelDispatchTime = 0
        stateLock.unlock()

        // Passing `format: nil` tells AVAudioNode to match its bus output format automatically.
        inputNode.removeTap(onBus: 0)
        inputNode.installTap(onBus: 0, bufferSize: 1024, format: nil) { [weak self] buffer, _ in
            guard let self else { return }
            self.stateLock.lock()
            let active = self.isActive
            let now = CFAbsoluteTimeGetCurrent()
            let shouldReportLevel = active && (now - self.lastLevelDispatchTime >= 0.08)
            if shouldReportLevel {
                self.lastLevelDispatchTime = now
            }
            self.stateLock.unlock()

            guard active else { return }
            request.append(buffer)

            if shouldReportLevel {
                let level = Self.computeNormalizedLevel(from: buffer)
                DispatchQueue.main.async {
                    onLevel(level)
                }
            }
        }

        engine.prepare()
        try engine.start()

        let task = speechRecognizer.recognitionTask(with: request) { [weak self] result, error in
            guard let self else { return }
            self.stateLock.lock()
            let active = self.isActive
            self.stateLock.unlock()
            guard active else { return }

            if let result {
                let text = result.bestTranscription.formattedString
                let isFinal = result.isFinal
                DispatchQueue.main.async {
                    onTranscript(text, isFinal)
                }
                if isFinal {
                    self.stop()
                }
            }

            if let error {
                let nsErr = error as NSError
                let ignoredCodes: Set<Int> = [203, 216, 301, 1110]
                let isExpectedCancel = ignoredCodes.contains(nsErr.code)
                self.stop()
                if !isExpectedCancel {
                    let desc = "\(nsErr.domain)(\(nsErr.code)): \(error.localizedDescription)"
                    NornirLogStore.shared.warn(.speech, "语音识别中断 \(desc)")
                    DispatchQueue.main.async {
                        onError("语音识别中断：\(error.localizedDescription)")
                    }
                }
            }
        }

        stateLock.lock()
        if isActive {
            recognitionTask = task
        } else {
            task.cancel()
        }
        stateLock.unlock()
    }

    private func stopOnAudioQueue() {
        stateLock.lock()
        let wasActive = isActive
        isActive = false
        let engine = audioEngine
        let request = recognitionRequest
        let task = recognitionTask
        audioEngine = nil
        recognitionRequest = nil
        recognitionTask = nil
        stateLock.unlock()

        guard wasActive || engine != nil || request != nil || task != nil else { return }

        if let engine {
            engine.inputNode.removeTap(onBus: 0)
            if engine.isRunning {
                engine.stop()
            }
        }
        request?.endAudio()
        task?.cancel()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private static func computeNormalizedLevel(from buffer: AVAudioPCMBuffer) -> Double {
        guard let channelData = buffer.floatChannelData?[0] else { return 0.08 }
        let frameCount = Int(buffer.frameLength)
        guard frameCount > 0 else { return 0.08 }
        var sumSquares: Float = 0
        for i in 0..<frameCount {
            let sample = channelData[i]
            sumSquares += sample * sample
        }
        let rms = sqrt(sumSquares / Float(frameCount))
        let db = 20.0 * log10(max(Double(rms), 1e-6))
        let normalized = (db + 55.0) / 47.0
        return min(1.0, max(0.08, normalized))
    }
}

/// Native iOS real-time Chinese speech-to-text manager for AI Assistant.
@Observable
@MainActor
final class SpeechInputManager {
    private(set) var isRecording: Bool = false
    private(set) var audioLevel: Double = 0.0
    private(set) var errorMessage: String? = nil
    private(set) var permissionDenied: Bool = false

    private let pipeline = SpeechCapturePipeline()
    private var prefixBeforeRecording: String = ""
    private var latestTranscript: String = ""
    private var onTextUpdate: ((String) -> Void)?
    private var sessionToken: UUID = UUID()

    func startListening(existingText: String, onTextUpdate: @escaping (String) -> Void) async {
        guard !isRecording else { return }
        errorMessage = nil
        permissionDenied = false

        NornirLogStore.shared.info(.speech, "点击语音按钮，开始检查麦克风与语音识别权限")
        let (micOK, speechOK) = await SpeechCapturePipeline.requestPermissions()
        guard micOK && speechOK else {
            permissionDenied = true
            let detail = !micOK ? "未获得麦克风权限" : "未获得系统语音识别权限"
            NornirLogStore.shared.warn(.speech, "语音权限未通过：\(detail)")
            errorMessage = "\(detail)，请前往系统设置开启。"
            return
        }

        stopInternal(clearError: true)

        let token = UUID()
        self.sessionToken = token
        self.prefixBeforeRecording = existingText.trimmingCharacters(in: .whitespacesAndNewlines)
        self.latestTranscript = ""
        self.onTextUpdate = onTextUpdate

        pipeline.start(
            locale: Locale(identifier: "zh-CN"),
            onReady: { [weak self] in
                MainActor.assumeIsolated {
                    guard let self, self.sessionToken == token else { return }
                    self.isRecording = true
                    self.audioLevel = 0.10
                    NornirLogStore.shared.info(.speech, "语音监听已就绪")
                }
            },
            onLevel: { [weak self] level in
                MainActor.assumeIsolated {
                    guard let self, self.sessionToken == token, self.isRecording else { return }
                    self.audioLevel = (self.audioLevel * 0.55) + (level * 0.45)
                }
            },
            onTranscript: { [weak self] spoken, isFinal in
                MainActor.assumeIsolated {
                    guard let self, self.sessionToken == token else { return }
                    self.latestTranscript = spoken
                    let combined = self.combinedText(spoken: spoken)
                    self.onTextUpdate?(combined)
                    if isFinal {
                        NornirLogStore.shared.info(.speech, "语音识别完成（字符数 \(spoken.count)）")
                        self.stopInternal(clearError: false)
                    }
                }
            },
            onError: { [weak self] errMsg in
                MainActor.assumeIsolated {
                    guard let self, self.sessionToken == token else { return }
                    self.errorMessage = errMsg
                    self.stopInternal(clearError: false)
                }
            }
        )
    }

    @discardableResult
    func stopListening() -> String {
        let finalText = combinedText(spoken: latestTranscript)
        if isRecording {
            NornirLogStore.shared.info(.speech, "用户停止语音输入（输出字符数 \(finalText.count)）")
        }
        stopInternal(clearError: false)
        return finalText
    }

    func cancelListening() -> String {
        let restored = prefixBeforeRecording
        if isRecording {
            NornirLogStore.shared.info(.speech, "用户取消语音输入")
        }
        stopInternal(clearError: true)
        return restored
    }

    private func stopInternal(clearError: Bool) {
        sessionToken = UUID()
        isRecording = false
        audioLevel = 0.0
        onTextUpdate = nil
        if clearError { errorMessage = nil }
        pipeline.stop()
    }

    private func combinedText(spoken: String) -> String {
        let cleanSpoken = spoken.trimmingCharacters(in: .whitespacesAndNewlines)
        if prefixBeforeRecording.isEmpty { return cleanSpoken }
        if cleanSpoken.isEmpty { return prefixBeforeRecording }
        return "\(prefixBeforeRecording) \(cleanSpoken)"
    }
}
