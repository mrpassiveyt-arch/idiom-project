package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class VoiceInputController(
    private val context: Context,
    private val onLiveTextChanged: (String) -> Unit,
    private val onListeningStateChanged: (Boolean) -> Unit,
    private val onPermissionDeniedError: () -> Unit,
    private val onVoiceError: () -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListeningActive = false
    private var committedBaseText = ""

    val isSupported: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    private fun createRecognitionIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({
            if (!isListeningActive) return@postDelayed
            try {
                ensureRecognizer().startListening(createRecognitionIntent())
            } catch (_: Exception) {
                stopInternal(notifyError = true)
            }
        }, delayMs)
    }

    private fun ensureRecognizer(): SpeechRecognizer {
        val existing = speechRecognizer
        if (existing != null) return existing

        return SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (!isListeningActive) return
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (partial.isNotEmpty()) {
                            onLiveTextChanged(joinText(committedBaseText, partial))
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val finalSegment = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .orEmpty()
                        if (finalSegment.isNotEmpty()) {
                            committedBaseText = joinText(committedBaseText, finalSegment)
                            onLiveTextChanged(committedBaseText)
                        }
                        if (isListeningActive) {
                            scheduleRestart(150L)
                        }
                    }

                    override fun onError(error: Int) {
                        if (!isListeningActive) return
                        when (error) {
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                                mainHandler.removeCallbacksAndMessages(null)
                                isListeningActive = false
                                onListeningStateChanged(false)
                                onPermissionDeniedError()
                            }
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                scheduleRestart(150L)
                            }
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                                scheduleRestart(300L)
                            }
                            else -> stopInternal(notifyError = true)
                        }
                    }
                },
            )
            speechRecognizer = this
        }
    }

    fun start(currentInputText: String) {
        if (!isSupported) {
            onVoiceError()
            return
        }
        mainHandler.removeCallbacksAndMessages(null)
        committedBaseText = currentInputText.trim()
        isListeningActive = true
        onListeningStateChanged(true)
        try {
            ensureRecognizer().startListening(createRecognitionIntent())
        } catch (_: Exception) {
            stopInternal(notifyError = true)
        }
    }

    fun stop() {
        mainHandler.removeCallbacksAndMessages(null)
        isListeningActive = false
        onListeningStateChanged(false)
        try {
            speechRecognizer?.stopListening()
        } catch (_: Exception) {
            // Ignore errors while stopping.
        }
    }

    fun destroy() {
        mainHandler.removeCallbacksAndMessages(null)
        isListeningActive = false
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
            // Ignore cleanup errors.
        } finally {
            speechRecognizer = null
        }
    }

    private fun stopInternal(notifyError: Boolean) {
        mainHandler.removeCallbacksAndMessages(null)
        isListeningActive = false
        onListeningStateChanged(false)
        if (notifyError) {
            onVoiceError()
        }
    }

    private fun joinText(base: String, addition: String): String {
        if (base.isBlank()) return addition.trim()
        if (addition.isBlank()) return base.trim()
        return "$base $addition".trim()
    }
}
