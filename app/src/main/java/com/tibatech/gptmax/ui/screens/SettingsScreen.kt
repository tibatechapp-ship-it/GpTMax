package com.tibatech.gptmax.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.tibatech.gptmax.core.router.ProviderConfig

@Composable
fun SettingsScreen(viewModel: SettingsViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val state by viewModel.state.collectAsState()
    val presets = viewModel.presets

    var name by rememberSaveable { mutableStateOf("") }
    var baseUrl by rememberSaveable { mutableStateOf("") }
    // 2026-12-07 review: the API key must NOT ride rememberSaveable —
    // saved-instance-state Bundles persist with the task record (process
    // death / task snapshots). A plain remember keeps the typed key in
    // memory only; the sealed settings snapshot re-seeds it after rotation.
    var apiKey by remember { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var nCtx by rememberSaveable { mutableStateOf("4096") }
    var nThreads by rememberSaveable { mutableStateOf("4") }

    // 2026-12-06 review: the old `LaunchedEffect(state)` re-seeded ALL form
    // fields (including the typed API key) on EVERY settings emission —
    // toggling a Routing switch mid-edit WIPED unsaved BYOK changes.
    // The form is seeded ONCE per composition lifetime with the first
    // non-null snapshot; user-typed values are never overwritten.
    val seededOnce = rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state != null) {
        val s = state ?: return@LaunchedEffect
        if (!seededOnce.value) {
            seededOnce.value = true
            name = s.provider.name
            baseUrl = s.provider.baseUrl
            apiKey = s.provider.apiKey
            model = s.provider.model
            nCtx = s.nCtx.toString()
            nThreads = s.nThreads.toString()
        }
    }

    val treePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        uri?.let { viewModel.applyWorkspace(it) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // ---- workspace ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("مساحة العمل", style = MaterialTheme.typography.titleMedium)
                Text(
                    "امنح التطبيق الوصول إلى مجلد مشروعك (SAF). تعمل أدوات الوكيل " +
                        "والمحرّر داخل ذلك المجلد فقط.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { treePicker.launch(null) }) { Text("اختيار مجلد…") }
            }
        }

        // ---- BYOK cloud bridge ---------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("جسر السحابة — مفتاحك الخاص", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { preset ->
                        OutlinedButton(
                            onClick = {
                                name = preset.name
                                baseUrl = preset.baseUrl
                                model = preset.model
                            },
                        ) { Text(preset.name.substringBefore(' ')) }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم المزوّد") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("العنوان الأساسي (متوافق مع OpenAI)") },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("مفتاح API (يبقى على جهازك ومشفّر)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("معرّف النموذج") },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        viewModel.saveProvider(
                            ProviderConfig(
                                name = name.ifBlank { "مزوّد مخصص" },
                                baseUrl = baseUrl.trim(),
                                apiKey = apiKey.trim(),
                                model = model.trim(),
                            ),
                        )
                    },
                ) { Text("حفظ المزوّد") }
            }
        }

        // ---- routing switches ------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("التوجيه", style = MaterialTheme.typography.titleMedium)
                SwitchRow(
                    title = "التخطيط والتحقق سحابيًا أولًا",
                    subtitle = "خطوات التخطيط/التحقق تستخدم مزوّدك السحابي؛ والمحادثة تبقى محلية.",
                    checked = state?.cloudFirst ?: false,
                    onChange = viewModel::setCloudFirst,
                )
                SwitchRow(
                    title = "موافقة تلقائية على تعديل الملفات",
                    subtitle = "مغلق (موصى به): كل كتابة/حذف تنتظر موافقتك أولًا.",
                    checked = state?.autoApproveWrites ?: false,
                    onChange = viewModel::setAutoApprove,
                )
            }
        }

        // ---- engine tuning -----------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("المحرك المحلي", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nCtx,
                        onValueChange = { nCtx = it.filter { c -> c.isDigit() } },
                        label = { Text("سياق النموذج") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(140.dp),
                    )
                    OutlinedTextField(
                        value = nThreads,
                        onValueChange = { nThreads = it.filter { c -> c.isDigit() } },
                        label = { Text("خيوط المعالجة") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(140.dp),
                    )
                }
                Button(
                    onClick = {
                        val ctx = nCtx.toIntOrNull()?.coerceIn(1024, 32768) ?: 4096
                        val thr = nThreads.toIntOrNull()?.coerceIn(1, 12) ?: 4
                        viewModel.setEngineTuning(ctx, thr)
                    },
                ) { Text("تطبيق") }
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
