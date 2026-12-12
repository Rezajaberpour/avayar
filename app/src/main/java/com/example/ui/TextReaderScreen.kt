package com.example.ui

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.assistant.AssistantPhase
import com.example.assistant.AssistantUiState
import com.example.tts.TinyAvaVoice
import kotlin.math.roundToInt

private val STANDALONE_PUNCT_REGEX = Regex("^[\\p{Punct}؟،؛«»…\\u200C]+$")

fun countTextWords(text: String): Int {
    if (text.isBlank()) return 0
    return text.trim()
        .split(Regex("\\s+"))
        .count { token -> token.isNotBlank() && !STANDALONE_PUNCT_REGEX.matches(token) }
}

@Composable
fun TextReaderScreen(
    state: AssistantUiState,
    onSpeakText: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    onSelectVoice: (TinyAvaVoice) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var textContent by rememberSaveable { mutableStateOf("") }
    val isSpeaking = state.phase == AssistantPhase.SPEAKING
    val wordCount = countTextWords(textContent)
    val charCount = textContent.trim().length
    val estimatedSeconds = if (wordCount == 0) 0 else ((wordCount / 2.3f).roundToInt()).coerceAtLeast(1)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VoiceSelectorStrip(
                selectedVoice = state.selectedVoice,
                onSelectVoice = onSelectVoice
            )

            // Prominent, always-visible text statistics strip (word count, characters, duration)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reader_stats_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatBadge(
                        icon = Icons.Filled.FormatListNumbered,
                        label = "$wordCount کلمه",
                        highlighted = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reader_word_count")
                    )
                    StatBadge(
                        icon = Icons.Filled.TextFields,
                        label = "$charCount نویسه",
                        highlighted = false,
                        modifier = Modifier.weight(1f)
                    )
                    StatBadge(
                        icon = Icons.Filled.Schedule,
                        label = if (estimatedSeconds == 0) "۰ ثانیه" else "~$estimatedSeconds ثانیه",
                        highlighted = false,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            AnimatedVisibility(visible = state.statusBannerFa != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.statusBannerFa.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = clipboard.primaryClip
                        val pasted = if (clip != null && clip.itemCount > 0) {
                            clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
                        } else {
                            ""
                        }
                        if (pasted.isNotEmpty()) {
                            textContent = pasted
                        } else {
                            Toast.makeText(context, "متنی در حافظه کلیپ‌بورد یافت نشد", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("paste_clipboard_button")
                ) {
                    Icon(Icons.Filled.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(text = "چسباندن متن کپی‌شده", style = MaterialTheme.typography.labelLarge)
                }

                OutlinedButton(
                    onClick = { textContent = "" },
                    enabled = textContent.isNotEmpty(),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("clear_reader_text_button")
                ) {
                    Icon(Icons.Filled.Clear, contentDescription = "پاک کردن متن", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(text = "پاک", style = MaterialTheme.typography.labelLarge)
                }
            }

            // Expanded, independently scrollable copied-text box occupying remaining height
            OutlinedTextField(
                value = textContent,
                onValueChange = { textContent = it },
                label = {
                    Text(
                        text = "کادر متن کپی‌شده (${state.selectedVoice.persianName})",
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                placeholder = {
                    Text(
                        text = "متن را در هر برنامه‌ای کپی کنید و «چسباندن متن کپی‌شده» را بزنید یا اینجا تایپ کنید...",
                        style = MaterialTheme.typography.bodyLarge
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge,
                singleLine = false,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .heightIn(min = 200.dp)
                    .testTag("copied_text_input")
            )

            AnimatedVisibility(visible = isSpeaking) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${state.selectedVoice.persianName} در حال خواندن متن...",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    LinearProgressIndicator(
                        progress = { state.ttsLevel.coerceIn(0.15f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { onSpeakText(textContent) },
                    enabled = textContent.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("speak_copied_text_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "خواندن با صدای ${state.selectedVoice.persianName}",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                OutlinedButton(
                    onClick = onStopSpeaking,
                    enabled = isSpeaking,
                    modifier = Modifier
                        .height(48.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("stop_reader_button")
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.stop_action))
                    Spacer(Modifier.width(6.dp))
                    Text(text = stringResource(R.string.stop_action))
                }
            }
        }
    }
}

@Composable
private fun StatBadge(
    icon: ImageVector,
    label: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                color = if (highlighted) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1
            )
        }
    }
}
