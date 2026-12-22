package com.example.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.core.model.AppSettings
import com.example.core.model.StorageBreakdown
import com.example.core.security.SecureCredentialStore
import com.example.core.storage.WorkspaceManager
import com.example.core.ui.ForgeTopBar
import com.example.core.ui.MonoBadge
import com.example.ui.theme.AllSyntaxPalettes
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun SettingsScreen(
    settings: AppSettings,
    storage: StorageBreakdown?,
    onThemeModeChange: (String) -> Unit,
    onLanguageChange: (String) -> Unit,
    onEditorThemeChange: (String) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onAutoSaveChange: (Boolean) -> Unit,
    onWordWrapChange: (Boolean) -> Unit,
    onAiProviderChange: (String) -> Unit,
    onAiModelChange: (String) -> Unit,
    onAiConsentChange: (Boolean) -> Unit,
    onOfflineModeChange: (Boolean) -> Unit = {},
    onSaveApiKey: (String, String) -> Unit,
    onCleanCache: () -> Unit,
) {
    var geminiInput by remember { mutableStateOf("") }
    var openAiInput by remember { mutableStateOf("") }
    var showLicenseDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ForgeTopBar(title = "Settings", subtitle = "KODO v1.0.0 • CODE. CREATE. BUILD.")

        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Appearance & Language (with live Arabic RTL!)
            item {
                SettingsCard("Appearance & Language") {
                    Text("App Theme", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("dark" to "Dark", "light" to "Light", "system" to "System").forEachIndexed { idx, (key, label) ->
                            SegmentedButton(
                                selected = settings.themeMode == key,
                                onClick = { onThemeModeChange(key) },
                                shape = SegmentedButtonDefaults.itemShape(idx, 3),
                            ) { Text(label) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Interface Language (Supports RTL)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = settings.languageCode == "en",
                            onClick = { onLanguageChange("en") },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                            modifier = Modifier.testTag("lang_en_btn"),
                        ) { Text("English") }
                        SegmentedButton(
                            selected = settings.languageCode == "ar",
                            onClick = { onLanguageChange("ar") },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                            modifier = Modifier.testTag("lang_ar_btn"),
                        ) { Text("العربية (RTL)") }
                    }
                }
            }

            // Editor Settings
            item {
                SettingsCard("Code Editor") {
                    Text("Syntax Color Scheme", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AllSyntaxPalettes.forEach { pal ->
                            FilterChip(
                                selected = settings.editorThemeId == pal.id,
                                onClick = { onEditorThemeChange(pal.id) },
                                label = { Text(pal.displayName) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier.size(14.dp).background(pal.keyword, RoundedCornerShape(3.dp))
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Text("Font Size: ${settings.editorFontSizeSp} sp", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = settings.editorFontSizeSp.toFloat(),
                        onValueChange = { onFontSizeChange(it.toInt()) },
                        valueRange = 10f..22f,
                        steps = 11,
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-save edits", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = settings.autoSave, onCheckedChange = onAutoSaveChange)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Soft word wrap", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = settings.wordWrap, onCheckedChange = onWordWrapChange)
                    }
                }
            }

            // Optional AI Provider & BYO-Key
            item {
                SettingsCard("Local-First Privacy & Optional AI") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Strict Offline Mode", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Blocks all outbound network requests. Local IDE tools work offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.offlineModeEnabled,
                            onCheckedChange = onOfflineModeChange,
                            modifier = Modifier.testTag("settings_offline_mode_switch"),
                        )
                    }
                    HorizontalDivider()
                    Text(
                        "Cloud AI is strictly optional and disabled by default. Keys are encrypted locally using Android Keystore AES-GCM and never hardcoded or logged.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("local_planner" to "Local", "gemini_rest" to "Gemini", "openai_compatible" to "OpenAI").forEachIndexed { idx, (k, label) ->
                            SegmentedButton(
                                selected = settings.aiProvider == k,
                                onClick = { onAiProviderChange(k) },
                                shape = SegmentedButtonDefaults.itemShape(idx, 3),
                            ) { Text(label) }
                        }
                    }
                    if (settings.aiProvider != "local_planner") {
                        OutlinedTextField(
                            value = settings.aiModel,
                            onValueChange = onAiModelChange,
                            label = { Text("Model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Consent to send selected code", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = settings.aiConsentExternalSend, onCheckedChange = onAiConsentChange)
                    }
                    OutlinedTextField(
                        value = geminiInput,
                        onValueChange = { geminiInput = it },
                        label = { Text(if (settings.hasGeminiKey) "Gemini API Key (Saved • enter to replace)" else "Gemini API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onSaveApiKey(SecureCredentialStore.KEY_GEMINI_API, geminiInput); geminiInput = "" }) {
                            Text("Save Gemini Key")
                        }
                        if (settings.hasGeminiKey) {
                            OutlinedButton(onClick = { onSaveApiKey(SecureCredentialStore.KEY_GEMINI_API, "") }) { Text("Clear") }
                        }
                    }
                    OutlinedTextField(
                        value = openAiInput,
                        onValueChange = { openAiInput = it },
                        label = { Text(if (settings.hasOpenAiKey) "OpenAI-Compat Key (Saved)" else "OpenAI-Compat Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onSaveApiKey(SecureCredentialStore.KEY_OPENAI_API, openAiInput); openAiInput = "" }) {
                            Text("Save Key")
                        }
                        if (settings.hasOpenAiKey) {
                            OutlinedButton(onClick = { onSaveApiKey(SecureCredentialStore.KEY_OPENAI_API, "") }) { Text("Clear") }
                        }
                    }
                }
            }

            // Storage & Workspace
            if (storage != null) {
                item {
                    SettingsCard("Storage & Workspace") {
                        Text(storage.workspacePath, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        StorageRow("Projects", storage.projectsBytes)
                        StorageRow("SDK Components", storage.sdkBytes)
                        StorageRow("JDK Runtime", storage.jdkBytes)
                        StorageRow("Builds & APKs", storage.buildsBytes + storage.apkBytes)
                        StorageRow("Backups", storage.backupsBytes)
                        StorageRow("Cache & Downloads", storage.cacheBytes)
                        OutlinedButton(onClick = onCleanCache, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.CleaningServices, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Clean Cache Only (Preserves Projects)")
                        }
                    }
                }
            }

            // Open Source License
            item {
                SettingsCard("Open-Source Policy & Security") {
                    Text(
                        "Licensed under GNU GPL-3.0-or-later. All workspace paths are canonically validated against traversal attacks. No root access required.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = { showLicenseDialog = true }) {
                        Icon(Icons.Outlined.Gavel, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("View License & Docs")
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            title = { Text("KODO — GPL-3.0-or-later") },
            text = {
                Text(
                    "KODO — CODE. CREATE. BUILD.\nCopyright (C) 2026 KODO Contributors.\n\nThis program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version.\n\nBuilt with Kotlin, Jetpack Compose, Material 3, Room, DataStore, OkHttp, and Coroutines (Apache-2.0). Full LICENSE, README.md, ARCHITECTURE.md, CONTRIBUTING.md, SECURITY.md, CODE_OF_CONDUCT.md, and CHANGELOG.md are included in the repository root.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = { TextButton(onClick = { showLicenseDialog = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun StorageRow(label: String, bytes: Long) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        MonoBadge(WorkspaceManager.formatBytes(bytes))
    }
}
