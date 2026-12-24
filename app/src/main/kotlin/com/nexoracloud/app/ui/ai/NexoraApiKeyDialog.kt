package com.nexoracloud.app.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.ai.ManualGeminiRestClient
import com.nexoracloud.app.data.SettingsStore
import kotlinx.coroutines.launch

/**
 * Dialog untuk memasukkan, menguji langsung, menyimpan, atau menghapus
 * API Key Gemini manual (fallback opsional lokal di SettingsStore).
 */
@Composable
fun NexoraApiKeyDialog(
    settings: SettingsStore,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var keyDraft by remember { mutableStateOf(settings.aiCustomGeminiApiKey) }
    var preferCustom by remember { mutableStateOf(settings.aiPreferCustomKey) }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusOk by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!testing) onDismiss() },
        shape = RoundedCornerShape(24.dp),
        icon = {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = "API Key Gemini",
                tint = cs.primary,
            )
        },
        title = {
            Text(
                text = "Pengaturan API Key Gemini",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Firebase AI Logic menjadi jalur utama. Jika muncul error \"API key not valid\", masukkan Gemini API Key pribadi Anda di sini untuk disimpan aman secara lokal di perangkat.",
                    fontSize = 13.sp,
                    color = cs.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
                OutlinedTextField(
                    value = keyDraft,
                    onValueChange = {
                        keyDraft = it
                        statusText = null
                    },
                    label = { Text("Gemini API Key (AIza...)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showKey) "Sembunyikan key" else "Tampilkan key",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("api_key_input_field"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Prioritaskan API Key Manual", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Gunakan key ini dibanding Firebase default.", fontSize = 11.5.sp, color = cs.onSurfaceVariant)
                    }
                    Switch(
                        checked = preferCustom,
                        onCheckedChange = { preferCustom = it },
                        modifier = Modifier.testTag("api_key_prefer_switch"),
                    )
                }
                statusText?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (statusOk) cs.primaryContainer else cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (statusOk) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (statusOk) cs.primary else cs.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = msg,
                                fontSize = 12.sp,
                                color = if (statusOk) cs.onPrimaryContainer else cs.onErrorContainer,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        enabled = !testing && keyDraft.isNotBlank(),
                        onClick = {
                            testing = true
                            statusText = null
                            scope.launch {
                                val res = ManualGeminiRestClient.testApiKey(keyDraft.trim())
                                testing = false
                                res.fold(
                                    onSuccess = { info ->
                                        statusOk = true
                                        statusText = info
                                    },
                                    onFailure = { e ->
                                        statusOk = false
                                        statusText = e.message ?: "API Key tidak valid."
                                    },
                                )
                            }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("api_key_test_btn"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        if (testing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Tes Key")
                    }
                    if (settings.aiCustomGeminiApiKey.isNotBlank()) {
                        TextButton(
                            enabled = !testing,
                            onClick = {
                                settings.setAiCustomGeminiApiKey("", false)
                                keyDraft = ""
                                preferCustom = false
                                statusOk = true
                                statusText = "API Key manual dihapus. Kembali ke Firebase AI Logic."
                                onSaved("API Key manual dihapus.")
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("api_key_clear_btn"),
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = cs.error, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Hapus", color = cs.error)
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        dismissButton = {
            TextButton(
                enabled = !testing,
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text("Tutup")
            }
        },
        confirmButton = {
            Button(
                enabled = !testing,
                onClick = {
                    val trimmed = keyDraft.trim()
                    if (trimmed.isEmpty()) {
                        settings.setAiCustomGeminiApiKey("", false)
                        onSaved("Kembali menggunakan Firebase AI Logic default.")
                        onDismiss()
                    } else {
                        testing = true
                        scope.launch {
                            val res = ManualGeminiRestClient.testApiKey(trimmed)
                            testing = false
                            res.fold(
                                onSuccess = { info ->
                                    settings.setAiCustomGeminiApiKey(trimmed, preferCustom)
                                    onSaved("API Key tervalidasi & disimpan ($info).")
                                    onDismiss()
                                },
                                onFailure = { e ->
                                    statusOk = false
                                    statusText = e.message ?: "Validasi gagal. Periksa kembali key Anda."
                                },
                            )
                        }
                    }
                },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("api_key_save_btn"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Simpan")
            }
        },
    )
}
