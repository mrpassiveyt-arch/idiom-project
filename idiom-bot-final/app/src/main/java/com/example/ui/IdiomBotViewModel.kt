package com.example.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GroqApiException
import com.example.ai.GroqAuthException
import com.example.ai.GroqKeyStore
import com.example.ai.GroqRateLimitException
import com.example.ai.IdiomCoachRepository
import com.example.export.FileSaver
import com.example.export.PdfExporter
import com.example.export.WordExporter
import com.example.model.IdiomConversionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

private const val TAG = "IdiomBotViewModel"

sealed interface StatusText {
    data object Listening : StatusText
    data object Working : StatusText
    data object EmptyInput : StatusText
    data object MicDenied : StatusText
    data object MicUnavailable : StatusText
    data object GenericError : StatusText
    data object RateLimitError : StatusText
    data object AuthError : StatusText
    data object NetworkError : StatusText
    data object PreparingPdf : StatusText
    data object PdfSaved : StatusText
    data object PdfError : StatusText
    data object PreparingWord : StatusText
    data object WordSaved : StatusText
    data object WordError : StatusText
    data class DetailedError(val message: String) : StatusText
}

data class StatusMessage(
    val text: StatusText,
    val isError: Boolean = false,
)

data class IdiomBotUiState(
    val inputText: String = "",
    val submittedOriginalInput: String = "",
    val isListening: Boolean = false,
    val isSpeechSupported: Boolean = true,
    val isWorking: Boolean = false,
    val isSavingPdf: Boolean = false,
    val isSavingWord: Boolean = false,
    val statusMessage: StatusMessage? = null,
    val conversionResult: IdiomConversionResult? = null,
    val groqApiKey: String = "",
    val hasInitializedKey: Boolean = false,
    val showApiKeyDialog: Boolean = false,
    val apiKeyDialogDraft: String = "",
    val apiKeyDialogError: Boolean = false,
    val pendingConvertAfterKey: Boolean = false,
)

class IdiomBotViewModel(
    private val repository: IdiomCoachRepository = IdiomCoachRepository(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(IdiomBotUiState())
    val uiState: StateFlow<IdiomBotUiState> = _uiState.asStateFlow()

    fun initApiKey(context: Context) {
        if (_uiState.value.hasInitializedKey) return
        val key = GroqKeyStore.getApiKey(context)
        _uiState.update {
            it.copy(
                groqApiKey = key,
                hasInitializedKey = true,
                showApiKeyDialog = key.isBlank(),
                apiKeyDialogDraft = key,
                apiKeyDialogError = false,
            )
        }
    }

    fun openApiKeyDialog() {
        _uiState.update {
            it.copy(
                showApiKeyDialog = true,
                apiKeyDialogDraft = it.groqApiKey,
                apiKeyDialogError = false,
            )
        }
    }

    fun dismissApiKeyDialog() {
        _uiState.update {
            it.copy(
                showApiKeyDialog = false,
                apiKeyDialogError = false,
                pendingConvertAfterKey = false,
            )
        }
    }

    fun onApiKeyDraftChanged(draft: String) {
        _uiState.update {
            it.copy(
                apiKeyDialogDraft = draft,
                apiKeyDialogError = false,
            )
        }
    }

    fun saveApiKey(context: Context, stopListening: () -> Unit) {
        val trimmed = _uiState.value.apiKeyDialogDraft.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(apiKeyDialogError = true) }
            return
        }
        GroqKeyStore.saveApiKey(context, trimmed)
        val shouldConvert = _uiState.value.pendingConvertAfterKey
        _uiState.update {
            it.copy(
                groqApiKey = trimmed,
                showApiKeyDialog = false,
                apiKeyDialogError = false,
                pendingConvertAfterKey = false,
                statusMessage = if (it.statusMessage?.text == StatusText.AuthError) null else it.statusMessage,
            )
        }
        if (shouldConvert && _uiState.value.inputText.isNotBlank()) {
            onConvert(context, stopListening)
        }
    }

    fun setSpeechSupported(supported: Boolean) {
        _uiState.update { it.copy(isSpeechSupported = supported) }
    }

    fun onInputChanged(newText: String) {
        _uiState.update { it.copy(inputText = newText) }
    }

    fun onVoiceTextUpdated(liveText: String) {
        _uiState.update { it.copy(inputText = liveText) }
    }

    fun onListeningChanged(listening: Boolean) {
        _uiState.update { state ->
            val nextStatus = when {
                listening -> StatusMessage(StatusText.Listening, isError = false)
                state.statusMessage?.text == StatusText.Listening -> null
                else -> state.statusMessage
            }
            state.copy(isListening = listening, statusMessage = nextStatus)
        }
    }

    fun onMicPermissionDenied() {
        _uiState.update {
            it.copy(
                isListening = false,
                statusMessage = StatusMessage(StatusText.MicDenied, isError = true),
            )
        }
    }

    fun onVoiceUnavailable() {
        _uiState.update {
            it.copy(
                isListening = false,
                statusMessage = StatusMessage(StatusText.MicUnavailable, isError = true),
            )
        }
    }

    fun onClear(stopListening: () -> Unit) {
        stopListening()
        _uiState.update {
            it.copy(
                inputText = "",
                submittedOriginalInput = "",
                isListening = false,
                statusMessage = null,
                conversionResult = null,
            )
        }
    }

    fun onConvert(context: Context, stopListening: () -> Unit) {
        val currentText = _uiState.value.inputText.trim()
        if (currentText.isEmpty()) {
            _uiState.update {
                it.copy(statusMessage = StatusMessage(StatusText.EmptyInput, isError = true))
            }
            return
        }

        if (_uiState.value.isListening) {
            stopListening()
        }

        val apiKey = _uiState.value.groqApiKey.ifBlank { GroqKeyStore.getApiKey(context) }
        if (apiKey.isBlank()) {
            _uiState.update {
                it.copy(
                    showApiKeyDialog = true,
                    apiKeyDialogDraft = "",
                    apiKeyDialogError = false,
                    pendingConvertAfterKey = true,
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                groqApiKey = apiKey,
                submittedOriginalInput = currentText,
                isWorking = true,
                conversionResult = null,
                statusMessage = StatusMessage(StatusText.Working, isError = false),
            )
        }

        viewModelScope.launch {
            try {
                val result = repository.convertSentences(currentText, apiKey)
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        conversionResult = result,
                        statusMessage = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GroqAuthException) {
                Log.e(TAG, "Groq authentication failed", e)
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        showApiKeyDialog = true,
                        apiKeyDialogDraft = it.groqApiKey,
                        pendingConvertAfterKey = true,
                        statusMessage = StatusMessage(StatusText.AuthError, isError = true),
                    )
                }
            } catch (e: GroqRateLimitException) {
                Log.e(TAG, "Groq rate limit exceeded", e)
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        statusMessage = StatusMessage(StatusText.RateLimitError, isError = true),
                    )
                }
            } catch (e: GroqApiException) {
                Log.e(TAG, "Groq API error (HTTP ${e.statusCode}): ${e.message}", e)
                val statusText = if (e.message.orEmpty().isNotBlank()) {
                    StatusText.DetailedError(e.message.orEmpty())
                } else {
                    StatusText.GenericError
                }
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        statusMessage = StatusMessage(statusText, isError = true),
                    )
                }
            } catch (e: IOException) {
                Log.e(TAG, "Network error calling Groq", e)
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        statusMessage = StatusMessage(StatusText.NetworkError, isError = true),
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to convert sentences: ${e::class.simpleName}: ${e.message}", e)
                val rawMsg = e.localizedMessage ?: e.message.orEmpty()
                _uiState.update {
                    it.copy(
                        isWorking = false,
                        statusMessage = StatusMessage(
                            if (rawMsg.isNotBlank()) StatusText.DetailedError(rawMsg) else StatusText.GenericError,
                            isError = true,
                        ),
                    )
                }
            }
        }
    }

    fun exportPdf(
        context: Context,
        onNeedSaveLocation: (ByteArray) -> Unit,
    ) {
        val state = _uiState.value
        val result = state.conversionResult ?: return
        if (state.isSavingPdf || state.isSavingWord) return

        _uiState.update {
            it.copy(
                isSavingPdf = true,
                statusMessage = StatusMessage(StatusText.PreparingPdf, isError = false),
            )
        }

        viewModelScope.launch {
            try {
                val pdfBytes = withContext(Dispatchers.Default) {
                    PdfExporter.generatePdfBytes(state.submittedOriginalInput, result)
                }
                if (FileSaver.canSaveDirectlyToDownloads()) {
                    withContext(Dispatchers.IO) {
                        FileSaver.saveToDownloads(
                            context = context,
                            baseName = "idiom-bot",
                            extension = "pdf",
                            mimeType = FileSaver.MIME_PDF,
                            bytes = pdfBytes,
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isSavingPdf = false,
                            statusMessage = StatusMessage(StatusText.PdfSaved, isError = false),
                        )
                    }
                } else {
                    _uiState.update { it.copy(isSavingPdf = false) }
                    onNeedSaveLocation(pdfBytes)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "PDF export failed", e)
                _uiState.update {
                    it.copy(
                        isSavingPdf = false,
                        statusMessage = StatusMessage(StatusText.PdfError, isError = true),
                    )
                }
            }
        }
    }

    fun exportWord(
        context: Context,
        onNeedSaveLocation: (ByteArray) -> Unit,
    ) {
        val state = _uiState.value
        val result = state.conversionResult ?: return
        if (state.isSavingPdf || state.isSavingWord) return

        _uiState.update {
            it.copy(
                isSavingWord = true,
                statusMessage = StatusMessage(StatusText.PreparingWord, isError = false),
            )
        }

        viewModelScope.launch {
            try {
                val docxBytes = withContext(Dispatchers.Default) {
                    WordExporter.generateDocxBytes(state.submittedOriginalInput, result)
                }
                if (FileSaver.canSaveDirectlyToDownloads()) {
                    withContext(Dispatchers.IO) {
                        FileSaver.saveToDownloads(
                            context = context,
                            baseName = "idiom-bot",
                            extension = "docx",
                            mimeType = FileSaver.MIME_DOCX,
                            bytes = docxBytes,
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isSavingWord = false,
                            statusMessage = StatusMessage(StatusText.WordSaved, isError = false),
                        )
                    }
                } else {
                    _uiState.update { it.copy(isSavingWord = false) }
                    onNeedSaveLocation(docxBytes)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Word export failed", e)
                _uiState.update {
                    it.copy(
                        isSavingWord = false,
                        statusMessage = StatusMessage(StatusText.WordError, isError = true),
                    )
                }
            }
        }
    }

    fun savePendingDocumentToUri(
        context: Context,
        uri: Uri?,
        bytes: ByteArray?,
        isPdf: Boolean,
    ) {
        if (uri == null || bytes == null) {
            _uiState.update { it.copy(statusMessage = null) }
            return
        }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    FileSaver.writeToUri(context, uri, bytes)
                }
                _uiState.update {
                    it.copy(
                        statusMessage = StatusMessage(
                            if (isPdf) StatusText.PdfSaved else StatusText.WordSaved,
                            isError = false,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed writing document to selected URI", e)
                _uiState.update {
                    it.copy(
                        statusMessage = StatusMessage(
                            if (isPdf) StatusText.PdfError else StatusText.WordError,
                            isError = true,
                        ),
                    )
                }
            }
        }
    }
}
