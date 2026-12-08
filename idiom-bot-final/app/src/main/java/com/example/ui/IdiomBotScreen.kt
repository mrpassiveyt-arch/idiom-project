package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.export.FileSaver
import com.example.model.IdiomItem
import com.example.model.SentenceResult
import com.example.model.computeHighlightSegments
import com.example.ui.theme.LocalIdiomColors
import com.example.voice.VoiceInputController

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IdiomBotScreen(
    viewModel: IdiomBotViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val idiomColors = LocalIdiomColors.current

    var pendingExportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var pendingExportIsPdf by remember { mutableStateOf(true) }

    val voiceController = remember(context) {
        VoiceInputController(
            context = context,
            onLiveTextChanged = { viewModel.onVoiceTextUpdated(it) },
            onListeningStateChanged = { viewModel.onListeningChanged(it) },
            onPermissionDeniedError = { viewModel.onMicPermissionDenied() },
            onVoiceError = { viewModel.onVoiceUnavailable() },
        )
    }

    LaunchedEffect(context) {
        viewModel.initApiKey(context)
    }

    LaunchedEffect(voiceController) {
        viewModel.setSpeechSupported(voiceController.isSupported)
    }

    DisposableEffect(voiceController) {
        onDispose { voiceController.destroy() }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            voiceController.start(uiState.inputText)
        } else {
            viewModel.onMicPermissionDenied()
        }
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(FileSaver.MIME_PDF),
    ) { uri ->
        val bytes = pendingExportBytes
        pendingExportBytes = null
        viewModel.savePendingDocumentToUri(context, uri, bytes, isPdf = true)
    }

    val createWordLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(FileSaver.MIME_DOCX),
    ) { uri ->
        val bytes = pendingExportBytes
        pendingExportBytes = null
        viewModel.savePendingDocumentToUri(context, uri, bytes, isPdf = false)
    }

    if (uiState.showApiKeyDialog) {
        GroqApiKeyDialog(
            draftKey = uiState.apiKeyDialogDraft,
            isError = uiState.apiKeyDialogError,
            onDraftChange = { viewModel.onApiKeyDraftChanged(it) },
            onSave = { viewModel.saveApiKey(context) { voiceController.stop() } },
            onDismiss = { viewModel.dismissApiKeyDialog() },
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            ) {
                item(key = "header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        IconButton(
                            onClick = { viewModel.openApiKeyDialog() },
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("api_key_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = stringResource(R.string.cd_api_key_icon),
                                tint = if (uiState.groqApiKey.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    idiomColors.mutedText
                                },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.app_subtitle),
                        style = MaterialTheme.typography.bodyLarge,
                        color = idiomColors.mutedText,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }

                item(key = "input_controls") {
                    OutlinedTextField(
                        value = uiState.inputText,
                        onValueChange = { viewModel.onInputChanged(it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 132.dp)
                            .testTag("sentence_input"),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.input_placeholder),
                                color = idiomColors.mutedText,
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        shape = RoundedCornerShape(12.dp),
                        minLines = 4,
                        maxLines = 8,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = idiomColors.cardBorder,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            cursorColor = MaterialTheme.colorScheme.primary,
                        ),
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (uiState.isSpeechSupported) {
                            val isListening = uiState.isListening
                            OutlinedButton(
                                onClick = {
                                    if (isListening) {
                                        voiceController.stop()
                                    } else {
                                        val granted = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO,
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            voiceController.start(uiState.inputText)
                                        } else {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                },
                                enabled = !uiState.isWorking,
                                shape = CircleShape,
                                border = BorderStroke(
                                    width = if (isListening) 1.5.dp else 1.dp,
                                    color = if (isListening) idiomColors.recordingError else idiomColors.cardBorder,
                                ),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    contentColor = if (isListening) idiomColors.recordingError else MaterialTheme.colorScheme.onSurface,
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("mic_button"),
                            ) {
                                Icon(
                                    imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                                    contentDescription = stringResource(
                                        if (isListening) R.string.cd_stop_icon else R.string.cd_mic_icon,
                                    ),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        if (isListening) R.string.action_stop else R.string.action_speak,
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }

                        Button(
                            onClick = { viewModel.onConvert(context) { voiceController.stop() } },
                            enabled = !uiState.isWorking,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f),
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("convert_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.action_convert),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }

                        OutlinedButton(
                            onClick = { viewModel.onClear { voiceController.stop() } },
                            enabled = !uiState.isWorking,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, idiomColors.cardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("clear_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.action_clear),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val status = uiState.statusMessage
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 22.dp)
                            .testTag("status_text"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (uiState.isWorking || uiState.isSavingPdf || uiState.isSavingWord) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        if (status != null) {
                            Text(
                                text = resolveStatusText(status.text),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                color = if (status.isError) idiomColors.recordingError else idiomColors.mutedText,
                            )
                        }
                    }
                }

                val result = uiState.conversionResult
                if (result != null && result.sentences.isNotEmpty()) {
                    item(key = "export_bar") {
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val exportBusy = uiState.isSavingPdf || uiState.isSavingWord
                            Button(
                                onClick = {
                                    viewModel.exportPdf(context) { bytes ->
                                        pendingExportBytes = bytes
                                        pendingExportIsPdf = true
                                        createPdfLauncher.launch("idiom-bot.pdf")
                                    }
                                },
                                enabled = !exportBusy,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("save_pdf_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.cd_download_icon),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_save_pdf),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    viewModel.exportWord(context) { bytes ->
                                        pendingExportBytes = bytes
                                        pendingExportIsPdf = false
                                        createWordLauncher.launch("idiom-bot.docx")
                                    }
                                },
                                enabled = !exportBusy,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, idiomColors.cardBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("save_word_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.cd_download_icon),
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_save_word),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }

                    itemsIndexed(
                        items = result.sentences,
                        key = { idx, _ -> "sentence_$idx" },
                    ) { index, sentence ->
                        Spacer(modifier = Modifier.height(16.dp))
                        SentenceCard(
                            sentenceNumber = index + 1,
                            sentence = sentence,
                        )
                    }

                    if (result.fullText.isNotBlank()) {
                        item(key = "complete_version") {
                            Spacer(modifier = Modifier.height(16.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(idiomColors.highlightContainer)
                                    .padding(14.dp)
                                    .testTag("complete_idiomatic_box"),
                            ) {
                                Column {
                                    SectionLabel(text = stringResource(R.string.label_complete_version))
                                    Spacer(modifier = Modifier.height(4.dp))
                                    HighlightedIdiomText(
                                        text = result.fullText,
                                        idioms = result.allIdioms,
                                        baseStyle = MaterialTheme.typography.bodyLarge,
                                    )
                                }
                            }
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun GroqApiKeyDialog(
    draftKey: String,
    isError: Boolean,
    onDraftChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val idiomColors = LocalIdiomColors.current
    var showKey by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = {
            Text(
                text = stringResource(R.string.dialog_groq_key_title),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.dialog_groq_key_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = idiomColors.mutedText,
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = draftKey,
                    onValueChange = onDraftChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("groq_key_input"),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.dialog_groq_key_placeholder),
                            color = idiomColors.mutedText,
                        )
                    },
                    singleLine = true,
                    isError = isError,
                    visualTransformation = if (showKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = stringResource(R.string.cd_toggle_key_visibility),
                            )
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = idiomColors.cardBorder,
                        errorBorderColor = idiomColors.recordingError,
                    ),
                )
                if (isError) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.dialog_groq_key_empty_error),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                        color = idiomColors.recordingError,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSave,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("groq_key_save_button"),
            ) {
                Text(text = stringResource(R.string.dialog_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("groq_key_cancel_button"),
            ) {
                Text(
                    text = stringResource(R.string.dialog_cancel),
                    color = idiomColors.mutedText,
                )
            }
        },
    )
}

@Composable
private fun SentenceCard(
    sentenceNumber: Int,
    sentence: SentenceResult,
) {
    val idiomColors = LocalIdiomColors.current

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sentence_card_$sentenceNumber"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, idiomColors.cardBorder),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            SectionLabel(text = stringResource(R.string.label_sentence_format, sentenceNumber))
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sentence.original,
                style = MaterialTheme.typography.bodyLarge,
                color = idiomColors.mutedText,
            )

            Spacer(modifier = Modifier.height(12.dp))
            SectionLabel(text = stringResource(R.string.label_corrected))
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sentence.corrected,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(12.dp))
            SectionLabel(text = stringResource(R.string.label_with_idioms))
            Spacer(modifier = Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(idiomColors.highlightContainer)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                HighlightedIdiomText(
                    text = sentence.idiomatic,
                    idioms = sentence.idioms,
                    baseStyle = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }

            sentence.idioms.forEach { idiom ->
                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = idiomColors.cardBorder)
                Spacer(modifier = Modifier.height(12.dp))
                IdiomBreakdownBlock(idiom = idiom)
            }
        }
    }
}

@Composable
private fun IdiomBreakdownBlock(idiom: IdiomItem) {
    val idiomColors = LocalIdiomColors.current

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = idiom.phrase,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
            color = MaterialTheme.colorScheme.primary,
        )

        Spacer(modifier = Modifier.height(8.dp))
        SectionLabel(text = stringResource(R.string.label_meaning_en))
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = idiom.meaningEn,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(modifier = Modifier.height(8.dp))
        SectionLabel(text = stringResource(R.string.label_meaning_hi))
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = idiom.meaningHi,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (idiom.examples.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            SectionLabel(text = stringResource(R.string.label_examples))
            Spacer(modifier = Modifier.height(4.dp))
            idiom.examples.forEachIndexed { idx, example ->
                Row(modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)) {
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Column {
                        Text(
                            text = example,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val hiTranslation = idiom.examplesHi.getOrNull(idx).orEmpty()
                        if (hiTranslation.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = hiTranslation,
                                style = MaterialTheme.typography.bodyMedium,
                                color = idiomColors.mutedText,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val idiomColors = LocalIdiomColors.current
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = idiomColors.mutedText,
    )
}

@Composable
private fun HighlightedIdiomText(
    text: String,
    idioms: List<IdiomItem>,
    baseStyle: TextStyle,
) {
    val accent = MaterialTheme.colorScheme.primary
    val segments = remember(text, idioms) { computeHighlightSegments(text, idioms) }
    val annotated = remember(segments, accent) {
        buildAnnotatedString {
            for (seg in segments) {
                if (seg.isHighlighted) {
                    withStyle(
                        SpanStyle(
                            color = accent,
                            fontWeight = FontWeight.Bold,
                            textDecoration = TextDecoration.Underline,
                        ),
                    ) {
                        append(seg.text)
                    }
                } else {
                    append(seg.text)
                }
            }
        }
    }
    Text(
        text = annotated,
        style = baseStyle,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun resolveStatusText(statusText: StatusText): String =
    when (statusText) {
        StatusText.Listening -> stringResource(R.string.status_listening)
        StatusText.Working -> stringResource(R.string.status_working)
        StatusText.EmptyInput -> stringResource(R.string.status_empty_input)
        StatusText.MicDenied -> stringResource(R.string.status_mic_denied)
        StatusText.MicUnavailable -> stringResource(R.string.status_mic_unavailable)
        StatusText.GenericError -> stringResource(R.string.status_error_generic)
        StatusText.RateLimitError -> stringResource(R.string.status_error_rate_limit)
        StatusText.AuthError -> stringResource(R.string.status_error_auth)
        StatusText.NetworkError -> stringResource(R.string.status_error_network)
        StatusText.PreparingPdf -> stringResource(R.string.status_preparing_pdf)
        StatusText.PdfSaved -> stringResource(R.string.status_pdf_saved)
        StatusText.PdfError -> stringResource(R.string.status_pdf_error)
        StatusText.PreparingWord -> stringResource(R.string.status_preparing_word)
        StatusText.WordSaved -> stringResource(R.string.status_word_saved)
        StatusText.WordError -> stringResource(R.string.status_word_error)
        is StatusText.DetailedError -> statusText.message
    }
