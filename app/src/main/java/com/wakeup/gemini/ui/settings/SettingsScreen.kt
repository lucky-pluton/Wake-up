package com.wakeup.gemini.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.wakeup.gemini.data.AppSettings
import com.wakeup.gemini.ui.theme.CalmTeal
import com.wakeup.gemini.ui.theme.MidnightBg
import com.wakeup.gemini.ui.theme.SunriseAmber
import com.wakeup.gemini.ui.theme.SunriseCoral
import com.wakeup.gemini.ui.theme.SurfaceCard
import com.wakeup.gemini.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    currentApiKey: String,
    currentSettings: AppSettings,
    onSaveApiKey: (String) -> Unit,
    onSaveSettings: (AppSettings) -> Unit
) {
    var apiKeyDraft by remember(currentApiKey) { mutableStateOf(currentApiKey) }
    var showKey by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }

    var userName by remember(currentSettings) { mutableStateOf(currentSettings.userName) }
    var modelId by remember(currentSettings) { mutableStateOf(currentSettings.modelId) }
    var voiceName by remember(currentSettings) { mutableStateOf(currentSettings.voiceName) }
    var personaNote by remember(currentSettings) { mutableStateOf(currentSettings.personaNote) }
    var savedBanner by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Gemini Integration",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Gemini API Key (Encrypted on Device)",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Get a key from Google AI Studio (aistudio.google.com). Stored locally with Android EncryptedSharedPreferences.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = {
                        apiKeyDraft = it
                        testStatus = null
                    },
                    label = { Text("AIza...") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Toggle API key visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = {
                        val trimmed = apiKeyDraft.trim()
                        if (trimmed.isBlank()) {
                            testStatus = "Enter an API key first."
                            return@OutlinedButton
                        }
                        onSaveApiKey(trimmed)
                        isTesting = true
                        testStatus = "Checking API key..."
                        scope.launch {
                            val result = verifyGeminiKey(trimmed)
                            isTesting = false
                            testStatus = result
                        }
                    },
                    enabled = !isTesting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isTesting) "Testing..." else "Save & Verify Key", color = CalmTeal)
                }

                testStatus?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.startsWith("OK")) CalmTeal else SunriseCoral
                    )
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Voice & Companion Persona",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )

                OutlinedTextField(
                    value = userName,
                    onValueChange = { userName = it },
                    label = { Text("Your Name (for morning greetings)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Gemini Live Model", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("gemini-4-live", "gemini-3.1-flash-live-preview").forEach { id ->
                        FilterChip(
                            selected = modelId == id,
                            onClick = { modelId = id },
                            label = { Text(id) }
                        )
                    }
                }

                Text("Companion Voice", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Kore", "Puck", "Aoede", "Charon", "Fenrir").forEach { v ->
                        FilterChip(
                            selected = voiceName == v,
                            onClick = { voiceName = v },
                            label = { Text(v) }
                        )
                    }
                }

                OutlinedTextField(
                    value = personaNote,
                    onValueChange = { personaNote = it },
                    label = { Text("How should RiseAI talk to you?") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        onSaveApiKey(apiKeyDraft.trim())
                        onSaveSettings(
                            AppSettings(
                                userName = userName.trim(),
                                modelId = modelId,
                                voiceName = voiceName,
                                personaNote = personaNote.trim()
                            )
                        )
                        savedBanner = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SunriseAmber),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Preferences", color = MidnightBg, fontWeight = FontWeight.Bold)
                }

                if (savedBanner) {
                    Text("Preferences saved!", color = CalmTeal, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

private suspend fun verifyGeminiKey(apiKey: String): String = withContext(Dispatchers.IO) {
    val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    val req = Request.Builder()
        .url("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey")
        .get()
        .build()

    runCatching {
        client.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) {
                "OK: Gemini API key is valid and ready!"
            } else {
                "Failed (HTTP ${resp.code}): Check your API key or billing/quota."
            }
        }
    }.getOrElse { e ->
        "Network error: ${e.localizedMessage ?: "Unable to reach Gemini API"}"
    }
}
