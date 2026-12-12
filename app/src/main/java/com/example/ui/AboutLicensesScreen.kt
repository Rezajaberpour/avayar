package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.MonoTechnicalStyle

private data class LicenseEntry(
    val title: String,
    val subtitle: String,
    val assetFile: String,
)

private val BundledLicenses = listOf(
    LicenseEntry(
        title = "Shenava-Rizeh v1.0 (Persian ASR)",
        subtitle = "Apache License 2.0 — PersianML / Reza2kn",
        assetFile = "licenses/SHENAVA_RIZEH_APACHE_2_0.txt"
    ),
    LicenseEntry(
        title = "Tiny-Ava Model Weights",
        subtitle = "CC BY 4.0 — Powered by tiny-ava (Mehdi Allahyari / OncillaAI)",
        assetFile = "licenses/TINY_AVA_MODEL_CC_BY_4_0.txt"
    ),
    LicenseEntry(
        title = "Tiny-Ava Source Code",
        subtitle = "Apache License 2.0 — mallahyari/tiny-ava",
        assetFile = "licenses/TINY_AVA_SOURCE_LICENSE.txt"
    ),
    LicenseEntry(
        title = "Sherpa-ONNX",
        subtitle = "Apache License 2.0 — k2-fsa/sherpa-onnx",
        assetFile = "licenses/SHERPA_ONNX_APACHE_2_0.txt"
    ),
    LicenseEntry(
        title = "ONNX Runtime",
        subtitle = "MIT License — Microsoft Corporation",
        assetFile = "licenses/ONNXRUNTIME_MIT.txt"
    ),
    LicenseEntry(
        title = "Silero VAD",
        subtitle = "MIT License — snakers4/silero-vad",
        assetFile = "licenses/SILERO_VAD_MIT.txt"
    ),
)

@Composable
fun AboutLicensesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current

    val licenseTexts = remember {
        BundledLicenses.associate { entry ->
            val content = runCatching {
                context.assets.open(entry.assetFile).bufferedReader().use { it.readText() }
            }.getOrDefault(entry.subtitle)
            entry.assetFile to content
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Verified,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.sepahan_dadeh_zarrin_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Text(
                            text = stringResource(R.string.sepahan_dadeh_zarrin_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${stringResource(R.string.app_name)} — دستیار صوتی آفلاین فارسی",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "پشتیبانی از اندروید ۶ به بالا • بدون مجوز اینترنت • صداهای پریسا (۰)، مانا (۲) و مایا (۳) در ۲۴ کیلوهرتز مونو",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = stringResource(R.string.attribution_tiny_ava),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            items(BundledLicenses, key = { it.assetFile }) { entry ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(text = entry.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = entry.subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = licenseTexts[entry.assetFile].orEmpty(),
                            style = MonoTechnicalStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
