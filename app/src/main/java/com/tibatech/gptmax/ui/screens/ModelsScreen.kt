package com.tibatech.gptmax.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.tibatech.gptmax.data.repo.DownloadState
import java.util.Locale

@Composable
fun ModelsScreen(viewModel: ModelsViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val installed by viewModel.installed.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val engineLoaded by viewModel.engineLoaded.collectAsState()
    val engineError by viewModel.engineError.collectAsState()
    val loadedModel by viewModel.loadedModel.collectAsState()
    val benchmarkStatus by viewModel.benchmarkStatus.collectAsState()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // ---- engine status ------------------------------------------------------
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        if (engineLoaded) "المحرك: محمّل" else "المحرك: غير محمّل",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (loadedModel.isNotBlank()) {
                        Text(
                            loadedModel.substringAfterLast('/'),
                            style = MaterialTheme.typography.bodySmall.copy(
                                textDirection = TextDirection.Ltr,
                            ),
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (engineError.isNotBlank()) {
                        Text(engineError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    when (val status = benchmarkStatus) {
                        is ModelBenchmarkStatus.Running -> Text(
                            "الفحص الآلي للنموذج: ${status.completed}/${status.total}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        is ModelBenchmarkStatus.Completed -> {
                            Text(
                                "الفحص المحلي: نجح ${status.report.passed}/${status.report.total}. " +
                                    "هذا يقيس قدرات النموذج فقط ولا يدرّبه ولا يغيّر أوزانه.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (status.report.passed == status.report.total) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                            if (status.report.failedCaseIds.isNotEmpty()) {
                                Text(
                                    "حالات للمراجعة: ${status.report.failedCaseIds.joinToString()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        is ModelBenchmarkStatus.Failed -> Text(
                            "فشل فحص النموذج: ${status.message}",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        ModelBenchmarkStatus.Idle -> Unit
                    }
                    if (engineLoaded) {
                        OutlinedButton(onClick = { viewModel.unload() }) { Text("إلغاء تحميل المحرك") }
                    }
                }
            }
        }

        // ---- installed ----------------------------------------------------------
        if (installed.isNotEmpty()) {
            item { SectionTitle("ملفات GGUF المثبّتة") }
            items(installed.size) { i ->
                val file = installed[i]
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                file.name,
                                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                                fontFamily = FontFamily.Monospace,
                            )
                            Text(
                                formatGb(file.length()),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!engineLoaded) {
                            Button(onClick = { viewModel.load(file) }) { Text("تحميل") }
                        }
                        OutlinedButton(onClick = { viewModel.delete(file) }) { Text("حذف") }
                    }
                }
            }
        }

        // ---- catalog ------------------------------------------------------------
        item { SectionTitle("كتالوج النماذج — Qwen2.5-Coder / MiniCPM5 / SmolLM2 (Q4_K_M)") }
        items(viewModel.catalog.size) { i ->
            val entry = viewModel.catalog[i]
            val state = downloads[entry.id]
            val isInstalled = installed.any { it.name.equals(entry.fileName, ignoreCase = true) }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.displayName, style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${entry.role} · ≈${formatGb(entry.sizeBytes)} · يحتاج ${entry.minRamGb} جيجابايت RAM أو أكثر",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    when (state) {
                        is DownloadState.Progress -> {
                            LinearProgressIndicator(
                                progress = { state.fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "${formatGb(state.bytes)} / ${formatGb(state.total)}",
                                style = MaterialTheme.typography.labelSmall,
                            )
                            // 2026-12-06 review: a multi-GB transfer is cancellable.
                            OutlinedButton(onClick = { viewModel.cancelDownload(entry.id) }) {
                                Text("إلغاء التنزيل")
                            }
                        }
                        // 2026-12-05 resumable download: the connection cut —
                        // the partial file is kept and the transfer continues
                        // from the exact byte where it stopped.
                        is DownloadState.Retrying -> {
                            LinearProgressIndicator(
                                progress = { state.fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "انقطع الاتصال — يستأنف من " +
                                    "${formatGb(state.bytes)} / ${formatGb(state.total)} " +
                                    "(المحاولة ${state.attempt + 1})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            OutlinedButton(onClick = { viewModel.cancelDownload(entry.id) }) {
                                Text("إلغاء التنزيل")
                            }
                        }
                        is DownloadState.Error -> {
                            Text(
                                "فشل التنزيل: ${state.message} " +
                                    "(الملف الجزئي محفوظ — الضغط على «تنزيل» يستأنف ولا يعيد من الصفر)",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelSmall,
                            )
                            // 2026-12-07 review: the Error branch rendered NO
                            // Download button while the message told the user
                            // to press one — and nothing reset the state, so
                            // the model was stuck in Error until process death.
                            if (!isInstalled) {
                                Button(onClick = { viewModel.download(entry) }) {
                                    Text("استئناف التنزيل")
                                }
                            }
                        }
                        else -> {
                            if (!isInstalled) {
                                Button(onClick = { viewModel.download(entry) }) {
                                    Text("تنزيل")
                                }
                            } else {
                                Text(
                                    "مثبّت",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                "للأجهزة الأكبر من 8 جيجابايت ذاكرة: وجّه مهام التخطيط والتحقق إلى مفتاحك السحابي " +
                    "(الإعدادات) — GLM Coding Plan أو DeepSeek أو OpenRouter أو Ollama على حاسوبك في الشبكة المحلية. " +
                    "النماذج الوكيلية الكبيرة مثل Qwen3-Coder-30B-A3B (MoE، 3.3B نشطة) تعمل في تلك الفئة " +
                    "وليس على الهاتف نفسه.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 6.dp),
    )
}

private fun formatGb(bytes: Long): String =
    String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
