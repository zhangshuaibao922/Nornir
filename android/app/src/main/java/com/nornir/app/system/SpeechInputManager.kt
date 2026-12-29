package com.nornir.app.system

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AndroidSpeechUiState(
    val isRecording: Boolean = false,
    val audioLevel: Float = 0f,
    val errorMessage: String? = null
)

/**
 * Native Android live Chinese speech-to-text controller for AI Assistant.
 * Streams partial transcripts in real time and exposes normalized audio level for visual feedback.
 */
class AndroidSpeechInputController(private val context: Context) {
    private val _state = MutableStateFlow(AndroidSpeechUiState())
    val state: StateFlow<AndroidSpeechUiState> = _state.asStateFlow()

    private var recognizer: SpeechRecognizer? = null
    private var prefixBeforeRecording: String = ""
    private var latestSpoken: String = ""
    private var onTextUpdate: ((String) -> Unit)? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(existingText: String, onTextUpdate: (String) -> Unit): Boolean {
        if (_state.value.isRecording) return true
        if (!isAvailable()) {
            _state.update { it.copy(errorMessage = "当前系统未安装本地语音识别服务，请使用系统键盘语音输入。") }
            return false
        }

        stopInternal(clearError = true)
        prefixBeforeRecording = existingText.trim()
        latestSpoken = ""
        this.onTextUpdate = onTextUpdate

        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context.applicationContext) }.getOrNull()
        if (sr == null) {
            _state.update { it.copy(errorMessage = "无法初始化语音识别服务。") }
            return false
        }

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                NornirLogStore.info(NornirLogCategory.SPEECH, "Android 语音监听就绪")
                _state.update { it.copy(isRecording = true, audioLevel = 0.12f, errorMessage = null) }
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.08f, 1f)
                _state.update { s ->
                    if (!s.isRecording) s else s.copy(audioLevel = s.audioLevel * 0.6f + normalized * 0.4f)
                }
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "未听清语音内容，请再说一次。"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "未检测到说话声音。"
                    SpeechRecognizer.ERROR_AUDIO -> "麦克风录音异常，请检查权限。"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风权限，请在系统设置开启。"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音识别网络超时，请检查网络后重试。"
                    SpeechRecognizer.ERROR_CLIENT -> null
                    else -> "语音识别中断（错误码 $error）。"
                }
                stopInternal(clearError = false)
                if (msg != null) {
                    NornirLogStore.warn(NornirLogCategory.SPEECH, "Android 语音识别中断 code=$error msg=$msg")
                    _state.update { it.copy(errorMessage = msg) }
                }
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    latestSpoken = text
                    onTextUpdate(combinedText(text))
                }
                stopInternal(clearError = false)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    latestSpoken = text
                    onTextUpdate(combinedText(text))
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        recognizer = sr
        _state.update { it.copy(isRecording = true, audioLevel = 0.1f, errorMessage = null) }
        return runCatching {
            sr.startListening(intent)
            true
        }.getOrElse { err ->
            stopInternal(clearError = false)
            _state.update { it.copy(errorMessage = "启动语音识别失败：${err.message}") }
            false
        }
    }

    fun stopListening(): String {
        val result = combinedText(latestSpoken)
        runCatching { recognizer?.stopListening() }
        stopInternal(clearError = false)
        return result
    }

    fun cancelListening(): String {
        val restored = prefixBeforeRecording
        runCatching { recognizer?.cancel() }
        stopInternal(clearError = true)
        return restored
    }

    fun release() {
        stopInternal(clearError = true)
    }

    private fun stopInternal(clearError: Boolean) {
        val old = recognizer
        recognizer = null
        onTextUpdate = null
        runCatching { old?.destroy() }
        _state.update {
            it.copy(
                isRecording = false,
                audioLevel = 0f,
                errorMessage = if (clearError) null else it.errorMessage
            )
        }
    }

    private fun combinedText(spoken: String): String {
        val clean = spoken.trim()
        return when {
            prefixBeforeRecording.isEmpty() -> clean
            clean.isEmpty() -> prefixBeforeRecording
            else -> "$prefixBeforeRecording $clean"
        }
    }
}
