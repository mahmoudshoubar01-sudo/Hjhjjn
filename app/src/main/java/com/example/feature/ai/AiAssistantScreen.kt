package com.example.feature.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.agent.*
import com.example.core.model.AiExecutionPlan
import com.example.core.model.AiMessage
import com.example.core.model.AppSettings
import com.example.core.model.ProjectEntity
import com.example.core.ui.ForgeTopBar
import com.example.core.ui.MonoBadge
import com.example.core.ui.StatusPill
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeEmerald

@Composable
fun AiAssistantScreen(
    activeProject: ProjectEntity?,
    messages: List<AiMessage>,
    settings: AppSettings,
    activeFileName: String?,
    isThinking: Boolean,
    agentState: AgentActivityState,
    continuousEvents: List<ContinuousTestEvent>,
    fileVersions: List<FileVersionEntry>,
    agentCommandOutput: List<AgentCommandResult>,
    onSendMessage: (String, Boolean) -> Unit,
    onStagePlan: (AiExecutionPlan) -> Unit,
    onOpenSettings: () -> Unit,
    onSetAgentMode: (AgentControlMode) -> Unit,
    onSetContinuousTesting: (Boolean) -> Unit,
    onRunAgentTask: (String, Int) -> Unit,
    onPauseAgent: () -> Unit,
    onResumeAgent: () -> Unit,
    onCancelAgent: () -> Unit,
    onRespondAgentApproval: (Boolean) -> Unit,
    onUndoLastAgentTask: () -> Unit,
    onRunAgentCommand: (String) -> Unit,
    onRefreshVersions: () -> Unit,
    onRestoreVersion: (FileVersionEntry) -> Unit,
    onOpenExplorer: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var includeActiveFile by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    val providerLabel = when (settings.aiProvider) {
        "gemini_rest" -> if (settings.hasGeminiKey) "Gemini BYO-Key" else "Gemini (Key Missing)"
        "openai_compatible" -> if (settings.hasOpenAiKey) "OpenAI-Compatible" else "Custom (Key Missing)"
        else -> "Local Analyzer & Planner"
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && selectedTab == 1) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ForgeTopBar(
            title = if (selectedTab == 0) "Live AI Agent" else "AI Assistant",
            subtitle = providerLabel,
            actions = {
                IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("ai_settings_btn")) {
                    Icon(Icons.Outlined.Tune, contentDescription = "AI Settings")
                }
            }
        )

        PrimaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(if (agentState.isRunning) "Live Agent •" else "Live Agent") },
                modifier = Modifier.testTag("ai_tab_agent"),
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Chat") },
                modifier = Modifier.testTag("ai_tab_chat"),
            )
        }

        if (selectedTab == 0) {
            LiveAgentPanel(
                project = activeProject,
                settings = settings,
                state = agentState,
                continuousEvents = continuousEvents,
                fileVersions = fileVersions,
                commandOutput = agentCommandOutput,
                onSetMode = onSetAgentMode,
                onSetContinuousTesting = onSetContinuousTesting,
                onRunTask = onRunAgentTask,
                onPause = onPauseAgent,
                onResume = onResumeAgent,
                onCancel = onCancelAgent,
                onRespondApproval = onRespondAgentApproval,
                onUndoLastTask = onUndoLastAgentTask,
                onRunCommand = onRunAgentCommand,
                onRefreshVersions = onRefreshVersions,
                onRestoreVersion = onRestoreVersion,
                onOpenExplorer = onOpenExplorer,
            )
            return@Column
        }

        // Privacy Consent Notice
        if (settings.aiProvider != "local_planner" && !settings.aiConsentExternalSend) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.PrivacyTip, null, tint = ForgeAmber, modifier = Modifier.size(18.dp))
                    Text(
                        "External file send is disabled. Enable consent in Settings before sending code to remote AI.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenSettings) { Text("Settings") }
                }
            }
        }

        // Messages
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(messages, key = { it.id }) { msg ->
                val align = if (msg.isUser) Alignment.End else Alignment.Start
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = align) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (msg.isUser) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .widthIn(max = 330.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (!msg.isUser && msg.provider.isNotEmpty()) {
                                MonoBadge(msg.provider)
                            }
                            Text(
                                text = msg.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            msg.plan?.let { plan ->
                                Button(
                                    onClick = { onStagePlan(plan) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Outlined.RocketLaunch, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open Plan in Executor")
                                }
                            }
                        }
                    }
                }
            }
            if (isThinking) {
                item {
                    StatusPill("Analyzing…", ForgeEmerald)
                }
            }
        }

        // Quick Prompts & Context Toggle
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (activeFileName != null) {
                    FilterChip(
                        selected = includeActiveFile,
                        onClick = { includeActiveFile = !includeActiveFile },
                        label = { Text("Attach $activeFileName") },
                        leadingIcon = { Icon(Icons.Outlined.AttachFile, null, modifier = Modifier.size(16.dp)) },
                    )
                }
                listOf(
                    "Find bugs in active file",
                    "Generate a PHP e-commerce store named MyStore",
                    "Explain Jetpack Compose state",
                    "Security checklist for Android",
                ).forEach { q ->
                    AssistChip(onClick = { input = q }, label = { Text(q) })
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask KODO AI…") },
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).testTag("ai_chat_input"),
                )
                FilledIconButton(
                    onClick = {
                        onSendMessage(input, includeActiveFile)
                        input = ""
                    },
                    enabled = input.isNotBlank() && !isThinking,
                    modifier = Modifier.testTag("ai_send_btn"),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send prompt")
                }
            }
        }
    }
}
