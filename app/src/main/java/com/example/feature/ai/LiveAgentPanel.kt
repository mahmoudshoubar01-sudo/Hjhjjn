package com.example.feature.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.agent.*
import com.example.core.model.AppSettings
import com.example.core.model.ProjectEntity
import com.example.core.ui.MonoBadge
import com.example.core.ui.StatusPill
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeCyan
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun LiveAgentPanel(
    project: ProjectEntity?,
    settings: AppSettings,
    state: AgentActivityState,
    continuousEvents: List<ContinuousTestEvent>,
    fileVersions: List<FileVersionEntry>,
    commandOutput: List<AgentCommandResult>,
    onSetMode: (AgentControlMode) -> Unit,
    onSetContinuousTesting: (Boolean) -> Unit,
    onRunTask: (String, Int) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRespondApproval: (Boolean) -> Unit,
    onUndoLastTask: () -> Unit,
    onRunCommand: (String) -> Unit,
    onRefreshVersions: () -> Unit,
    onRestoreVersion: (FileVersionEntry) -> Unit,
    onOpenExplorer: () -> Unit,
) {
    var taskInput by remember { mutableStateOf("") }
    var cmdInput by remember { mutableStateOf("") }
    var showVersionsDialog by remember { mutableStateOf(false) }

    val activeMode = remember(settings.agentControlMode) {
        runCatching { AgentControlMode.valueOf(settings.agentControlMode) }.getOrDefault(AgentControlMode.ASSISTED)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Active Project & Mode Header Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("ACTIVE WORKSPACE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = project?.name ?: "No project selected",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconButton(
                                onClick = { onRefreshVersions(); showVersionsDialog = true },
                                modifier = Modifier.testTag("agent_versions_btn"),
                            ) {
                                Icon(Icons.Outlined.History, contentDescription = "Version history")
                            }
                            IconButton(
                                onClick = onOpenExplorer,
                                modifier = Modifier.testTag("agent_explorer_btn"),
                            ) {
                                Icon(Icons.Outlined.AccountTree, contentDescription = "Open explorer")
                            }
                        }
                    }

                    // Control Mode Selector
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        AgentControlMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = activeMode == mode,
                                onClick = { onSetMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(idx, AgentControlMode.entries.size),
                                modifier = Modifier.testTag("agent_mode_${mode.name.lowercase()}"),
                            ) {
                                Text(mode.label, maxLines = 1, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    Text(
                        text = activeMode.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // Continuous Testing Switch
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Continuous Testing", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Auto-check saved files (debounced, no full rebuild per keystroke)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.continuousTestingEnabled,
                            onCheckedChange = onSetContinuousTesting,
                            modifier = Modifier.testTag("agent_continuous_test_switch"),
                        )
                    }
                }
            }
        }

        // Task Input Card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = taskInput,
                        onValueChange = { taskInput = it },
                        label = { Text("Describe a feature or fix to implement directly") },
                        placeholder = { Text("e.g., Add a professional login and registration system") },
                        minLines = 2,
                        maxLines = 4,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("agent_task_input"),
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            "Add a professional login and registration system",
                            "Add a Settings screen",
                            "Create a Room/Repository data layer",
                            "Add an API client",
                            "Audit and fix errors",
                        ).forEach { quick ->
                            AssistChip(
                                onClick = { taskInput = quick },
                                label = { Text(quick.take(28) + if (quick.length > 28) "…" else "") },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                val prompt = taskInput.trim()
                                if (prompt.isNotEmpty()) {
                                    onRunTask(prompt, 5)
                                    taskInput = ""
                                }
                            },
                            enabled = project != null && taskInput.isNotBlank() && !state.isRunning,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("agent_run_task_btn"),
                        ) {
                            Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Execute on Project")
                        }
                        OutlinedButton(
                            onClick = onUndoLastTask,
                            enabled = !state.isRunning,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("agent_undo_task_btn"),
                        ) {
                            Icon(Icons.Outlined.Undo, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Undo")
                        }
                    }
                }
            }
        }

        // Pending Approval Request Card (with Diff Viewer!)
        state.pendingApproval?.let { req ->
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, ForgeAmber, RoundedCornerShape(16.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.GppMaybe, null, tint = ForgeAmber)
                            Text(
                                text = "APPROVAL REQUIRED",
                                style = MaterialTheme.typography.labelLarge,
                                color = ForgeAmber,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(req.title, style = MaterialTheme.typography.titleSmall)
                        Text(req.reason, style = MaterialTheme.typography.bodySmall)
                        if (req.isCommand && req.command.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "$ ${req.command}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                        req.diff?.let { d ->
                            if (d.lines.isNotEmpty()) {
                                UnifiedDiffView(diff = d, maxHeightDp = 220)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { onRespondApproval(true) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("agent_approve_btn"),
                            ) {
                                Icon(Icons.Outlined.Check, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Approve")
                            }
                            OutlinedButton(
                                onClick = { onRespondApproval(false) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("agent_reject_btn"),
                            ) {
                                Icon(Icons.Outlined.Close, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Skip")
                            }
                        }
                    }
                }
            }
        }

        // Live Task Controls & Metrics Matrix
        if (state.isRunning || state.phases.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("LIVE AI ACTIVITY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = state.taskPrompt.ifBlank { state.currentPhaseTitle },
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            MonoBadge("${state.elapsedMs / 1000}s")
                        }
                        if (state.currentFile.isNotBlank()) {
                            Text(
                                text = "Current file: ${state.currentFile}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = ForgeCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (state.isRunning) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (state.isPaused) {
                                    Button(onClick = onResume, modifier = Modifier.heightIn(min = 48.dp)) {
                                        Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Resume")
                                    }
                                } else {
                                    OutlinedButton(onClick = onPause, modifier = Modifier.heightIn(min = 48.dp)) {
                                        Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Pause")
                                    }
                                }
                                OutlinedButton(
                                    onClick = onCancel,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Cancel")
                                }
                            }
                        }

                        // Compact Metrics Strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AgentMetricChip("Read", state.filesRead.size.toString(), Modifier.weight(1f))
                            AgentMetricChip("New", state.filesCreated.size.toString(), Modifier.weight(1f))
                            AgentMetricChip("Edit", state.filesModified.size.toString(), Modifier.weight(1f))
                            AgentMetricChip("Del", state.filesDeleted.size.toString(), Modifier.weight(1f))
                            AgentMetricChip("Fix", "${state.repairAttempts}/${state.maxRepairAttempts}", Modifier.weight(1f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusPill(
                                label = "Build: ${state.buildStatusLabel}",
                                color = when {
                                    state.buildStatusLabel == "PASSED" -> ForgeEmerald
                                    state.buildStatusLabel.contains("FAIL") -> MaterialTheme.colorScheme.error
                                    else -> ForgeAmber
                                },
                            )
                            StatusPill(
                                label = "Tests: ${state.testStatusLabel}",
                                color = when {
                                    state.testStatusLabel.startsWith("PASSED") -> ForgeEmerald
                                    state.testStatusLabel.startsWith("FAIL") -> MaterialTheme.colorScheme.error
                                    else -> ForgeAmber
                                },
                            )
                        }

                        // Phase Checklist
                        HorizontalDivider()
                        state.phases.forEach { phase ->
                            val tint = when (phase.status) {
                                PhaseStatus.COMPLETED -> ForgeEmerald
                                PhaseStatus.RUNNING -> ForgeCyan
                                PhaseStatus.FAILED -> MaterialTheme.colorScheme.error
                                PhaseStatus.WAITING, PhaseStatus.NOT_RUN, PhaseStatus.ROLLED_BACK -> ForgeAmber
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "[${phase.status.badge}]",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = tint,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = phase.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (phase.detail.isNotBlank()) {
                                    Text(
                                        text = phase.detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 120.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Execution Logs
        if (state.logs.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text("EXECUTION LOG", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        state.logs.takeLast(18).forEach { line ->
                            Text(
                                text = line,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = when {
                                    line.contains("[FAILED]") -> MaterialTheme.colorScheme.error
                                    line.contains("[COMPLETED]") -> ForgeEmerald
                                    line.contains("[ROLLED BACK]") || line.contains("[NOT RUN]") -> ForgeAmber
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }
        }

        // Continuous Testing Live Events
        if (continuousEvents.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("CONTINUOUS TEST EVENTS", style = MaterialTheme.typography.labelSmall, color = ForgeCyan)
                        continuousEvents.take(5).forEach { ev ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(ev.relativePath, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                StatusPill(ev.statusLabel, if (ev.errorCount > 0) MaterialTheme.colorScheme.error else if (ev.warningCount > 0) ForgeAmber else ForgeEmerald)
                            }
                        }
                    }
                }
            }
        }

        // Allowlisted Agent Terminal Runner
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("ALLOWLISTED AGENT SHELL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = cmdInput,
                            onValueChange = { cmdInput = it },
                            placeholder = { Text("ls -la, toolchain, git status…") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).testTag("agent_cmd_input"),
                        )
                        FilledTonalButton(
                            onClick = {
                                if (cmdInput.isNotBlank()) {
                                    onRunCommand(cmdInput.trim())
                                    cmdInput = ""
                                }
                            },
                            enabled = project != null && cmdInput.isNotBlank(),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("agent_cmd_run_btn"),
                        ) {
                            Text("Run")
                        }
                    }
                    commandOutput.take(3).forEach { cmd ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "$ ${cmd.command}  [exit ${cmd.exitCode ?: "—"}]",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    color = if (cmd.exitCode == 0) ForgeEmerald else ForgeAmber,
                                )
                                if (cmd.outputPreview.isNotBlank()) {
                                    Text(cmd.outputPreview, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Final Task Report Card
        state.lastReport?.let { report ->
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, if (report.finalStatus == PhaseStatus.COMPLETED) ForgeEmerald else ForgeAmber, RoundedCornerShape(16.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("FINAL TASK REPORT", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            StatusPill(report.finalStatus.badge, if (report.finalStatus == PhaseStatus.COMPLETED) ForgeEmerald else ForgeAmber)
                        }
                        Text(report.summary, style = MaterialTheme.typography.bodySmall)
                        Text("Inspected: ${report.filesInspected.size} • Created: ${report.filesCreated.size} • Modified: ${report.filesModified.size} • Deleted: ${report.filesDeleted.size}", style = MaterialTheme.typography.labelMedium)
                        Text("Build: ${report.buildStatusLabel} • Tests: ${report.testStatusLabel}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (report.backupLocations.isNotEmpty()) {
                            Text("Backups saved: ${report.backupLocations.size} (Backups/versions)", style = MaterialTheme.typography.labelSmall, color = ForgeCyan)
                        }
                        if (report.remainingErrors.isNotEmpty()) {
                            Text("Remaining errors (${report.remainingErrors.size}):", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                            report.remainingErrors.take(4).forEach { err ->
                                Text("• $err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showVersionsDialog) {
        AlertDialog(
            onDismissRequest = { showVersionsDialog = false },
            title = { Text("File Version History") },
            text = {
                if (fileVersions.isEmpty()) {
                    Text("No file backups recorded yet. Edits made by the Live AI Agent are versioned automatically.")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(fileVersions, key = { it.versionId }) { entry ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(entry.relativePath, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${entry.reason} • ${entry.sha256.take(8)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TextButton(onClick = { onRestoreVersion(entry); showVersionsDialog = false }) {
                                        Text("Restore")
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showVersionsDialog = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun AgentMetricChip(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun UnifiedDiffView(diff: FileDiff, maxHeightDp: Int = 280) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(diff.relativePath, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("+${diff.addedCount} / -${diff.removedCount}", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = ForgeEmerald)
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                contentPadding = PaddingValues(6.dp),
            ) {
                items(diff.lines) { line ->
                    val bg = when (line.type) {
                        DiffLineType.ADDED -> Color(0x2822C55E)
                        DiffLineType.REMOVED -> Color(0x28EF4444)
                        DiffLineType.HEADER -> Color(0x2038BDF8)
                        DiffLineType.CONTEXT -> Color.Transparent
                    }
                    val prefix = when (line.type) {
                        DiffLineType.ADDED -> "+"
                        DiffLineType.REMOVED -> "-"
                        DiffLineType.HEADER -> ""
                        DiffLineType.CONTEXT -> " "
                    }
                    Text(
                        text = "$prefix ${line.text}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = when (line.type) {
                            DiffLineType.ADDED -> ForgeEmerald
                            DiffLineType.REMOVED -> MaterialTheme.colorScheme.error
                            DiffLineType.HEADER -> ForgeCyan
                            DiffLineType.CONTEXT -> MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.background(bg).padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}
