package com.example.feature.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.*
import com.example.core.storage.WorkspaceManager
import com.example.core.ui.*
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeCyan
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun SdkManagerScreen(
    components: List<SdkComponent>,
    deviceAbi: String,
    statusMessage: String?,
    onBack: () -> Unit,
    onAcceptLicense: (String) -> Unit,
    onInstall: (SdkComponent) -> Unit,
    onRemove: (SdkComponent) -> Unit,
    onRefresh: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ForgeTopBar(
            title = "SDK & JDK Manager",
            subtitle = "Device ABI: $deviceAbi",
            onBack = onBack,
            actions = {
                IconButton(onClick = onRefresh) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh") }
            }
        )
        if (!statusMessage.isNullOrBlank()) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Text(statusMessage, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(components, key = { it.id }) { comp ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(comp.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            StatusPill(
                                label = if (comp.isInstalled) "Installed" else comp.category,
                                color = if (comp.isInstalled) ForgeEmerald else ForgeAmber,
                            )
                        }
                        Text(
                            "${comp.version} • ${if (comp.isInstalled) WorkspaceManager.formatBytes(comp.installedSizeBytes) else comp.sizeLabel} • ${comp.licenseName}",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(comp.statusNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        comp.downloadProgress?.let { p ->
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!comp.licenseAccepted && !comp.isInstalled) {
                                OutlinedButton(onClick = { onAcceptLicense(comp.licenseName) }) {
                                    Text("Accept License")
                                }
                            } else if (comp.isInstalled) {
                                OutlinedButton(
                                    onClick = { onRemove(comp) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                ) { Text("Remove") }
                            } else {
                                Button(onClick = { onInstall(comp) }, enabled = comp.downloadUrl != null && comp.downloadProgress == null) {
                                    Text(if (comp.downloadUrl != null) "Download & Install" else "Manual Import")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ApkManagerScreen(
    artifacts: List<ApkArtifact>,
    keystores: List<KeystoreProfile>,
    onBack: () -> Unit,
    onInstall: (ApkArtifact) -> Unit,
    onShare: (ApkArtifact) -> Unit,
    onDelete: (ApkArtifact) -> Unit,
    onRefresh: () -> Unit,
    onCopiedNotice: (String) -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ForgeTopBar(
            title = "APK & AAB Manager",
            subtitle = "${artifacts.size} artifacts • ${keystores.size} keystores",
            onBack = onBack,
            actions = { IconButton(onClick = onRefresh) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh") } }
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (artifacts.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Outlined.Android,
                        title = "No APK or AAB artifacts yet",
                        subtitle = "Genuine generated APKs placed in KODO's APK folder or project build/outputs will be inspected here using PackageManager.",
                    )
                }
            } else {
                items(artifacts, key = { it.path }) { art ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(art.appName, style = MaterialTheme.typography.titleMedium)
                                StatusPill(if (art.isSigned) "Signed" else "Unsigned", if (art.isSigned) ForgeEmerald else ForgeAmber)
                            }
                            Text(art.packageId, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall, color = ForgeCyan)
                            Text(
                                "v${art.versionName} (${art.versionCode}) • minSdk ${art.minSdk} • ${WorkspaceManager.formatBytes(art.sizeBytes)} • SHA-256: ${art.sha256}…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!art.isAab) {
                                    Button(onClick = { onInstall(art) }) { Text("Install") }
                                }
                                OutlinedButton(onClick = { onShare(art) }) { Text("Share") }
                                IconButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("APK Path", art.path))
                                    onCopiedNotice("Copied artifact path.")
                                }) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy path") }
                                IconButton(onClick = { onDelete(art) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text("KEYSTORES (Workspace/Keystores)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (keystores.isEmpty()) {
                item {
                    Text(
                        "No release keystores imported. Store .jks / .keystore files in your KODO Keystores folder. Credentials are encrypted via Android Keystore and never logged.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(keystores, key = { it.id }) { ks ->
                    ListItem(
                        headlineContent = { Text(ks.alias, fontFamily = JetBrainsMonoFontFamily) },
                        supportingContent = { Text(ks.filePath) },
                        leadingContent = { Icon(Icons.Outlined.Key, null, tint = ForgeAmber) },
                    )
                }
            }
        }
    }
}

@Composable
fun GitManagerScreen(
    project: ProjectEntity?,
    status: GitRepoStatus?,
    onBack: () -> Unit,
    onInitRepo: () -> Unit,
    onRunGit: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var cmd by remember { mutableStateOf("git status") }
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ForgeTopBar(
            title = "Git & GitHub",
            subtitle = project?.name ?: "No active project",
            onBack = onBack,
            actions = { IconButton(onClick = onRefresh) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh") } }
        )
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (project == null) {
                item { EmptyStatePanel(Icons.Outlined.AccountTree, "Select a project", "Open a project to inspect or initialize a Git repository.") }
            } else if (status == null || !status.isRepo) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Outlined.AccountTree,
                        title = "Not a Git repository",
                        subtitle = "Initialize a valid .git directory inside ${project.name} right now (pure-Kotlin, no root required).",
                        actionLabel = "Initialize Git Repo",
                        onAction = onInitRepo,
                    )
                }
            } else {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusPill("branch: ${status.currentBranch}", ForgeEmerald)
                                StatusPill(
                                    if (status.gitBinaryAvailable) "git CLI ready" else "Inspector mode",
                                    if (status.gitBinaryAvailable) ForgeCyan else ForgeAmber,
                                )
                            }
                            if (status.remoteUrl.isNotEmpty()) {
                                Text("Remote: ${status.remoteUrl}", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(status.rawStatus, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = cmd,
                            onValueChange = { cmd = it },
                            label = { Text("Git command") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = { onRunGit(cmd) }) { Text("Run") }
                    }
                }
                item { Text("COMMIT HISTORY (${status.commits.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(status.commits) { c ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MonoBadge(c.hash)
                                Text(c.author, style = MaterialTheme.typography.labelMedium)
                            }
                            Text(c.message, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LogcatScreen(
    entries: List<LogcatEntry>,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var level by remember { mutableStateOf("ALL") }
    var query by remember { mutableStateOf("") }

    val filtered = remember(entries, level, query) {
        entries.filter { e ->
            (level == "ALL" || e.level == level || (level == "CRASH" && e.isCrash)) &&
                (query.isBlank() || e.tag.contains(query, true) || e.message.contains(query, true))
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ForgeTopBar(
            title = "Logcat Debugger",
            subtitle = "${filtered.size} lines • JDWP breakpoints require ADB host",
            onBack = onBack,
            actions = {
                IconButton(onClick = onRefresh) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh logs") }
                IconButton(onClick = onClear) { Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear logs") }
            }
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("ALL", "E", "W", "I", "D", "CRASH").forEach { lv ->
                FilterChip(selected = level == lv, onClick = { level = lv }, label = { Text(lv) })
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Filter tag or message…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyColumn(
            modifier = Modifier.weight(1f).background(Color(0xFF070A0E)),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(filtered, key = { it.id }) { e ->
                val color = when {
                    e.isCrash || e.level == "E" || e.level == "F" -> Color(0xFFFB7185)
                    e.level == "W" -> ForgeAmber
                    e.level == "I" -> ForgeCyan
                    else -> Color(0xFF94A3B8)
                }
                Text(
                    text = "${e.timestamp} ${e.level}/${e.tag}: ${e.message}",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = color,
                )
            }
        }
    }
}

@Composable
fun BuildHistoryScreen(
    records: List<BuildRecordEntity>,
    onBack: () -> Unit,
    onClear: () -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ForgeTopBar(
            title = "Build History",
            subtitle = "${records.size} recorded builds",
            onBack = onBack,
            actions = { IconButton(onClick = onClear) { Icon(Icons.Outlined.DeleteSweep, contentDescription = "Clear history") } }
        )
        if (records.isEmpty()) {
            Box(modifier = Modifier.padding(16.dp)) {
                EmptyStatePanel(Icons.Outlined.History, "No builds recorded", "Trigger Sync or Build from the Code Editor to inspect real build history.")
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(records, key = { it.id }) { rec ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${rec.projectName} — ${rec.taskName}", style = MaterialTheme.typography.titleSmall)
                                StatusPill(buildStatusLabel(rec.status), buildStatusColor(rec.status))
                            }
                            Text(rec.logSummary, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${rec.durationMs} ms • ${formatRelativeDate(rec.timestamp)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TemplatesScreen(
    onBack: () -> Unit,
    onUseTemplate: (TemplateType) -> Unit,
) {
    BackHandler(onBack = onBack)
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ForgeTopBar(title = "Project Templates", subtitle = "Complete multi-file generators", onBack = onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(TemplateType.entries) { tpl ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                        .clickable { onUseTemplate(tpl) },
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.Code, null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tpl.title, style = MaterialTheme.typography.titleMedium)
                            Text(tpl.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        MonoBadge(tpl.category)
                    }
                }
            }
        }
    }
}
