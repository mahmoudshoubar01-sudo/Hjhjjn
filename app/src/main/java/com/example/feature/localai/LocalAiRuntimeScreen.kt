package com.example.feature.localai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.agent.LocalAgentTool
import com.example.core.index.IndexedSymbol
import com.example.core.index.ProjectIndexSnapshot
import com.example.core.localai.*
import com.example.core.model.ProjectEntity
import com.example.core.privacy.NetworkActivityEntry
import com.example.core.storage.WorkspaceManager
import com.example.core.ui.ForgeTopBar
import com.example.core.ui.MonoBadge
import com.example.core.ui.StatusPill
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeCyan
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File

@Composable
fun LocalAiRuntimeScreen(
    project: ProjectEntity?,
    runtimeStatus: LocalRuntimeStatus,
    models: List<LocalModelEntry>,
    memory: DeviceMemorySnapshot,
    config: LocalInferenceConfig,
    offlineMode: Boolean,
    networkEvents: List<NetworkActivityEntry>,
    projectIndex: ProjectIndexSnapshot?,
    onBack: () -> Unit,
    onSetOfflineMode: (Boolean) -> Unit,
    onClearNetworkEvents: () -> Unit,
    onImportModelClick: () -> Unit,
    onLoadModel: (LocalModelEntry) -> Unit,
    onUnloadModel: () -> Unit,
    onDeleteModel: (LocalModelEntry) -> Unit,
    onUpdateConfig: (LocalInferenceConfig) -> Unit,
    onRefreshRuntime: () -> Unit,
    onRebuildIndex: () -> Unit,
    onOpenSymbolInEditor: (File, Int) -> Unit,
) {
    BackHandler(onBack = onBack)

    var selectedTab by remember { mutableIntStateOf(0) }
    var symbolQuery by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ForgeTopBar(
            title = stringResource(R.string.local_ai_title),
            subtitle = if (offlineMode) "OFFLINE • 100% Local" else "Optional Network Enabled",
            onBack = onBack,
            actions = {
                IconButton(onClick = onRefreshRuntime, modifier = Modifier.testTag("local_ai_refresh_btn")) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh status")
                }
            },
        )

        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Runtime") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Index") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Tools") })
            Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Privacy") })
        }

        when (selectedTab) {
            0 -> RuntimeModelsTab(
                runtimeStatus = runtimeStatus,
                models = models,
                memory = memory,
                config = config,
                onImportModelClick = onImportModelClick,
                onLoadModel = onLoadModel,
                onUnloadModel = onUnloadModel,
                onDeleteModel = onDeleteModel,
                onUpdateConfig = onUpdateConfig,
            )
            1 -> ProjectIndexTab(
                project = project,
                index = projectIndex,
                query = symbolQuery,
                onQueryChange = { symbolQuery = it },
                onRebuildIndex = onRebuildIndex,
                onOpenSymbol = { sym -> onOpenSymbolInEditor(File(sym.absolutePath), sym.line) },
            )
            2 -> ToolRegistryTab()
            3 -> PrivacyAuditTab(
                offlineMode = offlineMode,
                events = networkEvents,
                onSetOfflineMode = onSetOfflineMode,
                onClearEvents = onClearNetworkEvents,
            )
        }
    }
}

@Composable
private fun RuntimeModelsTab(
    runtimeStatus: LocalRuntimeStatus,
    models: List<LocalModelEntry>,
    memory: DeviceMemorySnapshot,
    config: LocalInferenceConfig,
    onImportModelClick: () -> Unit,
    onLoadModel: (LocalModelEntry) -> Unit,
    onUnloadModel: () -> Unit,
    onDeleteModel: (LocalModelEntry) -> Unit,
    onUpdateConfig: (LocalInferenceConfig) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Engine Status Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("ON-DEVICE ENGINE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        StatusPill(
                            label = if (runtimeStatus.nativeBinaryFound) "NATIVE READY" else "BINARY MISSING",
                            color = if (runtimeStatus.nativeBinaryFound) ForgeEmerald else ForgeAmber,
                        )
                    }
                    Text(runtimeStatus.engineLabel, style = MaterialTheme.typography.titleSmall)
                    if (!runtimeStatus.nativeBinaryFound) {
                        Text(
                            "GGUF header verification, RAM checks, and local project-aware planning work immediately. To stream tokens from a local LLM, place an ARM64 llama.cpp `llama-cli` executable in `Models/bin/` inside your KODO workspace.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (runtimeStatus.loadedModelName != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonoBadge("Active: ${runtimeStatus.loadedModelName}")
                            TextButton(onClick = onUnloadModel) { Text("Unload RAM") }
                        }
                    }
                }
            }
        }

        // Device RAM & CPU Config Card
        item {
            val usedPct = if (memory.totalRamBytes > 0) {
                ((memory.totalRamBytes - memory.availableRamBytes).toFloat() / memory.totalRamBytes.toFloat()).coerceIn(0f, 1f)
            } else 0f
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.device_memory_title).uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        MonoBadge("${memory.primaryAbi} • ${memory.cpuCores} cores")
                    }
                    LinearProgressIndicator(progress = { usedPct }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)))
                    Text(
                        "Free RAM: ${WorkspaceManager.formatBytes(memory.availableRamBytes)} / ${WorkspaceManager.formatBytes(memory.totalRamBytes)}" +
                            if (memory.isLowMemory) " (LOW MEMORY)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (memory.isLowMemory) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("Context length: ${config.contextLength} tokens", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = config.contextLength.toFloat(),
                        onValueChange = { onUpdateConfig(config.copy(contextLength = it.toInt())) },
                        valueRange = 512f..8192f,
                        steps = 14,
                    )
                    Text("CPU threads: ${config.cpuThreads} / ${memory.cpuCores}", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = config.cpuThreads.toFloat(),
                        onValueChange = { onUpdateConfig(config.copy(cpuThreads = it.toInt())) },
                        valueRange = 1f..memory.cpuCores.toFloat().coerceAtLeast(1f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.low_memory_mode), style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = config.lowMemoryMode,
                            onCheckedChange = { onUpdateConfig(config.copy(lowMemoryMode = it, contextLength = if (it) 1024 else config.contextLength)) },
                        )
                    }
                }
            }
        }

        // Import Model Action
        item {
            Button(
                onClick = onImportModelClick,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("import_gguf_btn"),
            ) {
                Icon(Icons.Outlined.UploadFile, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.import_gguf_model))
            }
        }

        // Model Profiles Legend
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LocalModelProfile.entries.forEach { profile ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(modifier = Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(profile.label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${models.count { it.profile == profile }}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = if (profile == LocalModelProfile.VISION && models.none { it.metadata.hasVisionSupport }) ForgeAmber else ForgeCyan,
                            )
                        }
                    }
                }
            }
        }

        if (models.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Text(
                        "No local GGUF models imported yet. Import a compatible quantized .gguf file via Android Storage Access Framework. Text-only models cannot inspect images.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        } else {
            items(models, key = { it.id }) { m ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().border(1.dp, if (m.isLoaded) ForgeEmerald else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(m.metadata.modelName.ifBlank { m.fileName }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            StatusPill(
                                m.compatibility.label,
                                when (m.compatibility) {
                                    ModelCompatibilityStatus.COMPATIBLE -> ForgeEmerald
                                    ModelCompatibilityStatus.TIGHT_RAM -> ForgeAmber
                                    else -> MaterialTheme.colorScheme.error
                                },
                            )
                        }
                        Text(
                            "${m.profile.label} • ${m.metadata.architecture} • ${m.metadata.quantizationHint} • GGUF v${m.metadata.formatVersion} • Vision: ${if (m.metadata.hasVisionSupport) "Yes" else "No"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "Size: ${WorkspaceManager.formatBytes(m.sizeBytes)} • Est. RAM: ${WorkspaceManager.formatBytes(m.estimatedRamBytes)} • sha=${m.sha256.take(8)}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (m.isLoaded) {
                                OutlinedButton(onClick = onUnloadModel, modifier = Modifier.heightIn(min = 48.dp)) { Text("Unload") }
                            } else {
                                Button(
                                    onClick = { onLoadModel(m) },
                                    enabled = m.compatibility != ModelCompatibilityStatus.INSUFFICIENT_RAM && m.compatibility != ModelCompatibilityStatus.INVALID_FORMAT,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text("Select / Load") }
                            }
                            TextButton(onClick = { onDeleteModel(m) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectIndexTab(
    project: ProjectEntity?,
    index: ProjectIndexSnapshot?,
    query: String,
    onQueryChange: (String) -> Unit,
    onRebuildIndex: () -> Unit,
    onOpenSymbol: (IndexedSymbol) -> Unit,
) {
    val hits = remember(index, query) { index?.searchSymbols(query).orEmpty() }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Search classes, functions, XML IDs…") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).testTag("index_search_input"),
                )
                FilledTonalButton(onClick = onRebuildIndex, enabled = project != null, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Index")
                }
            }
        }
        if (index == null) {
            item {
                Text(
                    "Tap 'Index' to build an incremental local index of symbols, imports, dependencies, entities, APIs, and duplicate blocks.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IndexStat("Files", index.fileCount, Modifier.weight(1f))
                    IndexStat("Symbols", index.symbols.size, Modifier.weight(1f))
                    IndexStat("Deps", index.dependencies.size, Modifier.weight(1f))
                    IndexStat("Dupes", index.duplicates.size, Modifier.weight(1f))
                }
            }
            if (index.architectureMap.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("ARCHITECTURE MAP", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            index.architectureMap.forEach { (layer, files) ->
                                Text("$layer: ${files.size} file(s)", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            items(hits, key = { "${it.relativePath}:${it.line}:${it.name}" }) { sym ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().clickable { onOpenSymbol(sym) },
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MonoBadge(sym.kind.label)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sym.name, fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("${sym.relativePath}:${sym.line}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IndexStat(label: String, value: Int, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier) {
        Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value.toString(), fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ToolRegistryTab() {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            Text(
                "${LocalAgentTool.entries.size} validated workspace tools available to the Local AI Agent (zero unrestricted shell access).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(LocalAgentTool.entries, key = { it.id }) { tool ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tool.id, fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(tool.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (tool.requiresConfirm) {
                        StatusPill("CONFIRM", ForgeAmber)
                    } else {
                        MonoBadge(tool.category)
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyAuditTab(
    offlineMode: Boolean,
    events: List<NetworkActivityEntry>,
    onSetOfflineMode: (Boolean) -> Unit,
    onClearEvents: () -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().border(1.dp, if (offlineMode) ForgeEmerald else ForgeAmber, RoundedCornerShape(16.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        if (offlineMode) Icons.Outlined.WifiOff else Icons.Outlined.Wifi,
                        null,
                        tint = if (offlineMode) ForgeEmerald else ForgeAmber,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.offline_mode_title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.offline_mode_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = offlineMode, onCheckedChange = onSetOfflineMode, modifier = Modifier.testTag("offline_mode_switch"))
                }
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.network_audit_title).uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (events.isNotEmpty()) {
                    TextButton(onClick = onClearEvents) { Text("Clear") }
                }
            }
        }
        if (events.isEmpty()) {
            item {
                Text("Zero outbound requests recorded. Core IDE runs without accounts, telemetry, Firebase, or cloud servers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(events, key = { it.id }) { ev ->
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ev.purpose, style = MaterialTheme.typography.labelLarge)
                            Text("${ev.target} — ${ev.detail}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(if (ev.allowed) "ALLOWED" else "BLOCKED", if (ev.allowed) ForgeAmber else ForgeEmerald)
                    }
                }
            }
        }
    }
}
