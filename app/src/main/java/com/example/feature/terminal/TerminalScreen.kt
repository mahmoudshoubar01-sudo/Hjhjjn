package com.example.feature.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.*
import com.example.core.storage.WorkspaceManager
import com.example.core.ui.ForgeTopBar
import com.example.core.ui.MonoBadge
import com.example.core.ui.StatusPill
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeCyan
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun TerminalScreen(
    sessions: List<TerminalSession>,
    activeSessionIndex: Int,
    pendingPlan: AiExecutionPlan?,
    executionLogs: List<AiOperationLog>,
    isExecutingPlan: Boolean,
    isAiThinking: Boolean,
    onSelectSession: (Int) -> Unit,
    onAddSession: () -> Unit,
    onRunCommand: (String) -> Unit,
    onCancelProcess: () -> Unit,
    onClearTerminal: () -> Unit,
    onGeneratePlan: (String) -> Unit,
    onExecutePlan: () -> Unit,
    onDismissPlan: () -> Unit,
    onUndoLastBatch: () -> Unit,
    onOpenExplorer: () -> Unit,
    onCopiedNotice: (String) -> Unit,
) {
    var mode by remember { mutableIntStateOf(if (pendingPlan != null) 1 else 0) }
    LaunchedEffect(pendingPlan) {
        if (pendingPlan != null) mode = 1
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ForgeTopBar(
            title = if (mode == 0) "Command Terminal" else "AI Project Executor",
            subtitle = if (mode == 0) sessions.getOrNull(activeSessionIndex)?.workingDir?.substringAfterLast('/')
            else "Validated structured file engine",
            actions = {
                if (mode == 0) {
                    IconButton(onClick = onAddSession, modifier = Modifier.testTag("terminal_add_session")) {
                        Icon(Icons.Outlined.Add, contentDescription = "New session")
                    }
                    IconButton(onClick = onClearTerminal) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear terminal")
                    }
                } else {
                    IconButton(onClick = onUndoLastBatch, modifier = Modifier.testTag("executor_undo_btn")) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo last batch")
                    }
                }
            }
        )

        // Mode Switcher
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            SegmentedButton(
                selected = mode == 0,
                onClick = { mode = 0 },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                icon = { Icon(Icons.Outlined.Terminal, null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("terminal_mode_shell"),
            ) {
                Text("Shell Terminal")
            }
            SegmentedButton(
                selected = mode == 1,
                onClick = { mode = 1 },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                icon = { Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("terminal_mode_ai"),
            ) {
                Text("AI Executor")
            }
        }

        if (mode == 0) {
            RealShellMode(
                sessions = sessions,
                activeSessionIndex = activeSessionIndex,
                onSelectSession = onSelectSession,
                onRunCommand = onRunCommand,
                onCancelProcess = onCancelProcess,
                onCopiedNotice = onCopiedNotice,
            )
        } else {
            AiExecutorMode(
                pendingPlan = pendingPlan,
                executionLogs = executionLogs,
                isExecutingPlan = isExecutingPlan,
                isAiThinking = isAiThinking,
                onGeneratePlan = onGeneratePlan,
                onExecutePlan = onExecutePlan,
                onDismissPlan = onDismissPlan,
                onOpenExplorer = onOpenExplorer,
            )
        }
    }
}

@Composable
private fun RealShellMode(
    sessions: List<TerminalSession>,
    activeSessionIndex: Int,
    onSelectSession: (Int) -> Unit,
    onRunCommand: (String) -> Unit,
    onCancelProcess: () -> Unit,
    onCopiedNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    val session = sessions.getOrNull(activeSessionIndex) ?: return
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(session.lines.size) {
        if (session.lines.isNotEmpty()) {
            listState.animateScrollToItem(session.lines.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Session Tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            sessions.forEachIndexed { idx, s ->
                FilterChip(
                    selected = idx == activeSessionIndex,
                    onClick = { onSelectSession(idx) },
                    label = { Text(s.title, fontFamily = JetBrainsMonoFontFamily) },
                )
            }
            Spacer(Modifier.width(4.dp))
            AssistChip(
                onClick = {
                    val all = session.lines.joinToString("\n") { it.text }
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Terminal Output", all))
                    onCopiedNotice("Terminal output copied.")
                },
                label = { Text("Copy") },
                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(16.dp)) },
            )
        }

        // Terminal Output Buffer
        Surface(
            color = Color(0xFF070A0E),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                items(session.lines, key = { it.id }) { line ->
                    Text(
                        text = line.text,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = when {
                            line.isCommand -> ForgeCyan
                            line.isError -> Color(0xFFFB7185)
                            line.isSuccess -> ForgeEmerald
                            else -> Color(0xFFD8E1EA)
                        },
                    )
                }
            }
        }

        // Quick command chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("ls -la", "pwd", "toolchain", "env", "uname -a", "df -h", "help").forEach { cmd ->
                SuggestionChip(
                    onClick = { onRunCommand(cmd) },
                    label = { Text(cmd, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp) },
                )
            }
        }

        // Input Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("$ enter shell command…", fontFamily = JetBrainsMonoFontFamily) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    onRunCommand(input)
                    input = ""
                }),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("terminal_command_input"),
            )
            if (session.isRunning) {
                FilledTonalIconButton(
                    onClick = onCancelProcess,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Outlined.Stop, contentDescription = "Stop process")
                }
            } else {
                FilledIconButton(
                    onClick = {
                        onRunCommand(input)
                        input = ""
                    },
                    modifier = Modifier.testTag("terminal_send_btn"),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Run command")
                }
            }
        }
    }
}

@Composable
private fun AiExecutorMode(
    pendingPlan: AiExecutionPlan?,
    executionLogs: List<AiOperationLog>,
    isExecutingPlan: Boolean,
    isAiThinking: Boolean,
    onGeneratePlan: (String) -> Unit,
    onExecutePlan: () -> Unit,
    onDismissPlan: () -> Unit,
    onOpenExplorer: () -> Unit,
) {
    var prompt by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("Describe the project or files to generate") },
                placeholder = { Text("e.g. Create a complete PHP e-commerce website named MyStore with assets, admin, includes, and SQL schema.") },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_executor_prompt_input"),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onGeneratePlan(prompt) },
                    enabled = prompt.isNotBlank() && !isAiThinking && !isExecutingPlan,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("ai_generate_plan_btn"),
                ) {
                    if (isAiThinking) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Icon(Icons.Outlined.PlaylistAddCheck, null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("Generate Plan")
                }
            }
        }

        // Prompt Examples
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "PHP Store" to "Create a complete PHP e-commerce website named MyStore with assets/css, assets/js, includes, admin, and database schema SQL.",
                    "Compose App" to "Create an Android Jetpack Compose project named TaskForge",
                    "Java XML App" to "Create an Android Java XML project named ClassicNote",
                    "Web Starter" to "Create a modern HTML CSS JS website named ForgeLanding",
                ).forEach { (label, fullPrompt) ->
                    AssistChip(
                        onClick = { prompt = fullPrompt },
                        label = { Text(label) },
                    )
                }
            }
        }

        // Execution Plan Preview Card
        if (pendingPlan != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("EXECUTION PREVIEW", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            MonoBadge(pendingPlan.sourceLabel)
                        }
                        Text(pendingPlan.projectName, style = MaterialTheme.typography.titleLarge)
                        Text(pendingPlan.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill("${pendingPlan.dirCount} dirs", ForgeAmber)
                            StatusPill("${pendingPlan.fileCount} files", ForgeCyan)
                            StatusPill(WorkspaceManager.formatBytes(pendingPlan.estimatedBytes), ForgeEmerald)
                        }
                        if (pendingPlan.conflictCount > 0) {
                            Text(
                                text = "⚠ ${pendingPlan.conflictCount} existing files will be backed up before overwriting.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ForgeAmber,
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        pendingPlan.operations.take(18).forEach { op ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MonoBadge(if (op.operationType == AiOperationType.CREATE_DIR || op.operationType == AiOperationType.CREATE_PROJECT) "DIR" else "FILE")
                                Text(
                                    text = op.relativePath,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onDismissPlan,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = onExecutePlan,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ai_execute_all_btn"),
                            ) {
                                Text("Execute All")
                            }
                        }
                    }
                }
            }
        }

        // Live Execution Log
        if (executionLogs.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF070A0E),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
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
                            Text("EXECUTION LOG", style = MaterialTheme.typography.labelSmall, color = ForgeCyan)
                            if (isExecutingPlan) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                TextButton(onClick = onOpenExplorer) {
                                    Text("Open Explorer")
                                }
                            }
                        }
                        executionLogs.forEach { log ->
                            val prefix = when (log.status) {
                                "DONE" -> "[✓]"
                                "FAILED" -> "[✗]"
                                "SKIPPED" -> "[!]"
                                else -> "[•]"
                            }
                            val color = when (log.status) {
                                "DONE" -> ForgeEmerald
                                "FAILED" -> Color(0xFFFB7185)
                                "SKIPPED" -> ForgeAmber
                                else -> Color(0xFFD8E1EA)
                            }
                            Text(
                                text = "$prefix ${log.message}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                color = color,
                            )
                        }
                    }
                }
            }
        }
    }
}
