package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.assistant.AssistantUiState
import com.example.model.ModelFileStatus
import com.example.ui.theme.ErrorAccent
import com.example.ui.theme.MonoTechnicalStyle
import com.example.ui.theme.SuccessAccent

@Composable
fun ModelManagerScreen(
    state: AssistantUiState,
    onPickModelFiles: () -> Unit,
    onPickModelFolder: () -> Unit,
    onVerifyModels: () -> Unit,
    onReleaseMemory: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val inventory = state.inventory
    val grouped = inventory?.files?.groupBy { it.spec.groupTitle }.orEmpty()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ذخیره داخلی و اتصال خودکار موتورها",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "تمام فایل‌های دانلودشده مستقیماً در حافظه داخلی امن برنامه ذخیره شده و بلافاصله به‌صورت خودکار به موتورهای Shenava-Rizeh و Tiny-Ava (پریسا، مانا، مایا) متصل می‌شوند.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (state.hasPersistedAutoSyncFolder) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "همگام‌سازی خودکار پوشه فعال است: پس از دانلود هر فایل از مرورگر و بازگشت به برنامه، ذخیره و اتصال خودکار انجام می‌شود.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = onPickModelFiles,
                                enabled = !state.isImportingModels,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("import_model_files_button")
                            ) {
                                if (state.isImportingModels) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(text = "ذخیره فایل‌های دانلودشده", style = MaterialTheme.typography.labelLarge)
                            }

                            OutlinedButton(
                                onClick = onVerifyModels,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("verify_models_button")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(text = stringResource(R.string.verify_models_button), style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = onPickModelFolder,
                                enabled = !state.isImportingModels,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("import_models_button")
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(text = "اتصال خودکار پوشه مدل‌ها", style = MaterialTheme.typography.labelLarge)
                            }

                            if (inventory != null) {
                                OutlinedButton(
                                    onClick = {
                                        val bundleText = buildString {
                                            appendLine("# Avayar Direct Model Download Links")
                                            inventory.files.forEach { file ->
                                                appendLine("${file.spec.relativePath} -> ${file.spec.downloadUrl}")
                                            }
                                        }
                                        copyToClipboard(
                                            context = context,
                                            label = "Avayar Model Links",
                                            text = bundleText,
                                            toastFa = "فهرست کامل لینک‌های دانلود کپی شد"
                                        )
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("copy_all_model_links_button")
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(text = "کپی لینک‌ها", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }

            state.memorySnapshot?.let { mem ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Filled.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(text = "مدیریت حافظه (RAM)", style = MaterialTheme.typography.titleMedium)
                                }
                                Text(
                                    text = "${mem.availableRamMb} / ${mem.totalRamMb} MB آزاد",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "حافظه بومی: ${mem.nativeHeapMb} MB • جاوا: ${mem.jvmUsedMb} MB • رشته‌های پردازش: ${mem.recommendedOrtThreads}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onReleaseMemory,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("release_memory_button")
                            ) {
                                Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(text = "آزادسازی حافظه موتورهای صوتی", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            if (inventory != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "کتابخانه‌های بومی (${inventory.deviceAbi})",
                                style = MaterialTheme.typography.titleMedium
                            )
                            NativeLibRow(
                                title = "ONNX Runtime (libonnxruntime.so)",
                                ok = inventory.onnxRuntimeAvailable,
                                detail = if (inventory.onnxRuntimeAvailable) "متصل و آماده" else (inventory.onnxRuntimeError ?: "یافت نشد")
                            )
                            NativeLibRow(
                                title = "Sherpa-ONNX JNI (${inventory.sherpaNativeLibName ?: "libsherpa-onnx-jni.so"})",
                                ok = inventory.sherpaNativeLoaded,
                                detail = if (inventory.sherpaNativeLoaded) "متصل و آماده" else (inventory.sherpaNativeError ?: "یافت نشد")
                            )
                            Text(
                                text = "STT: ${state.asrStatusMessage}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "TTS: ${state.ttsStatusMessage}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                grouped.forEach { (groupTitle, files) ->
                    item {
                        ModelGroupCard(
                            title = groupTitle,
                            files = files,
                            onDirectDownload = { url ->
                                openDownloadInBrowser(context, url)
                            },
                            onCopyUrl = { path, url ->
                                copyToClipboard(
                                    context = context,
                                    label = path,
                                    text = url,
                                    toastFa = "لینک $path کپی شد"
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun openDownloadInBrowser(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "مرورگر برای باز کردن لینک یافت نشد", Toast.LENGTH_SHORT).show()
    }
}

private fun copyToClipboard(context: Context, label: String, text: String, toastFa: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, toastFa, Toast.LENGTH_SHORT).show()
}

@Composable
private fun NativeLibRow(title: String, ok: Boolean, detail: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = if (ok) SuccessAccent else ErrorAccent,
            modifier = Modifier.size(16.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge)
            Text(text = detail, style = MonoTechnicalStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ModelGroupCard(
    title: String,
    files: List<ModelFileStatus>,
    onDirectDownload: (String) -> Unit,
    onCopyUrl: (String, String) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            files.forEach { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (item.isValid) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = if (item.isValid) SuccessAccent else ErrorAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.spec.relativePath,
                            style = MonoTechnicalStyle
                        )
                        val sizeText = if (item.exists) {
                            val mb = item.actualBytes / (1024.0 * 1024.0)
                            val sha = item.sha256Prefix?.let { " • sha256:$it" } ?: ""
                            "ذخیره در برنامه • ${String.format("%.2f", mb)} MB$sha"
                        } else {
                            "آماده دانلود • حداقل ${(item.spec.minBytes / 1024.0).toInt()} KB"
                        }
                        Text(
                            text = sizeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (item.spec.downloadUrl.isNotBlank()) {
                        IconButton(
                            onClick = { onDirectDownload(item.spec.downloadUrl) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("download_url_${item.spec.relativePath}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Download,
                                contentDescription = "دانلود مستقیم ${item.spec.relativePath}",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { onCopyUrl(item.spec.relativePath, item.spec.downloadUrl) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("copy_url_${item.spec.relativePath}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "کپی لینک ${item.spec.relativePath}"
                            )
                        }
                    }
                }
            }
        }
    }
}
