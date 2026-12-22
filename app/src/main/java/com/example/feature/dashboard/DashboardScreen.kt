package com.example.feature.dashboard

import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.build.ToolchainReport
import com.example.core.model.*
import com.example.core.storage.WorkspaceManager
import com.example.core.ui.*
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File

private enum class DashboardSort(val label: String) {
    RECENT("Recent"),
    NAME("Name A–Z"),
    FILES("Files"),
}

@Composable
fun DashboardScreen(
    projects: List<ProjectEntity>,
    recentFiles: List<RecentFileEntity>,
    storage: StorageBreakdown?,
    toolchain: ToolchainReport,
    onNewProject: () -> Unit,
    onImportZip: () -> Unit,
    onOpenProject: (ProjectEntity) -> Unit,
    onOpenRecentFile: (File) -> Unit,
    onNavigate: (MainDestination) -> Unit,
    onOpenTool: (ToolScreen) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var isGridMode by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(DashboardSort.RECENT) }

    val filteredProjects = remember(projects, searchQuery, sortMode) {
        val base = if (searchQuery.isBlank()) projects
        else projects.filter {
            it.name.contains(searchQuery, true) ||
                it.packageName.contains(searchQuery, true) ||
                it.language.contains(searchQuery, true)
        }
        when (sortMode) {
            DashboardSort.RECENT -> base.sortedWith(compareByDescending<ProjectEntity> { it.isPinned }.thenByDescending { it.lastModified })
            DashboardSort.NAME -> base.sortedWith(compareByDescending<ProjectEntity> { it.isPinned }.thenBy { it.name.lowercase() })
            DashboardSort.FILES -> base.sortedWith(compareByDescending<ProjectEntity> { it.isPinned }.thenByDescending { it.fileCount })
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // KODO Minimalist Monochrome Hero Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.kodo_mark_mono),
                                    contentDescription = "KODO Logo",
                                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onBackground),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .padding(2.dp),
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.displaySmall,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    letterSpacing = 1.5.sp,
                                )
                                Text(
                                    text = stringResource(R.string.app_tagline),
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    letterSpacing = 1.2.sp,
                                )
                            }
                        }
                        MonoBadge(text = "GPL-3.0")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            label = if (toolchain.canCompileAndroidApk) "TOOLCHAIN READY" else "TOOLCHAIN MISSING",
                            color = if (toolchain.canCompileAndroidApk) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        StatusPill(
                            label = "LOCAL-FIRST",
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onNewProject,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("hero_new_project_button"),
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_new_project), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onImportZip,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("hero_import_zip_button"),
                        ) {
                            Icon(Icons.Outlined.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_import_zip), maxLines = 1)
                        }
                    }
                }
            }
        }

        // Global Search Bar
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = MaterialTheme.colorScheme.onBackground,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dashboard_search_input"),
            )
        }

        // Quick Tools Grid
        item {
            Text(
                text = "KODO WORKBENCH",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
            )
            Spacer(Modifier.height(8.dp))
            val actions = listOf(
                QuickAction(stringResource(R.string.action_templates), Icons.Outlined.GridView) {
                    onOpenTool(ToolScreen.TEMPLATES)
                },
                QuickAction(stringResource(R.string.nav_terminal), Icons.Outlined.Terminal) {
                    onNavigate(MainDestination.TERMINAL)
                },
                QuickAction("Live Agent", Icons.Outlined.AutoAwesome) {
                    onNavigate(MainDestination.AI)
                },
                QuickAction(stringResource(R.string.action_sdk_manager), Icons.Outlined.DownloadForOffline) {
                    onOpenTool(ToolScreen.SDK_MANAGER)
                },
                QuickAction(stringResource(R.string.action_apk_manager), Icons.Outlined.Android) {
                    onOpenTool(ToolScreen.APK_MANAGER)
                },
                QuickAction(stringResource(R.string.action_designer), Icons.Outlined.DesignServices) {
                    onOpenTool(ToolScreen.DESIGNER)
                },
                QuickAction(stringResource(R.string.action_git_manager), Icons.Outlined.AccountTree) {
                    onOpenTool(ToolScreen.GIT_MANAGER)
                },
                QuickAction(stringResource(R.string.action_logcat), Icons.Outlined.BugReport) {
                    onOpenTool(ToolScreen.LOGCAT)
                },
                QuickAction("Quality QA", Icons.Outlined.VerifiedUser) {
                    onOpenTool(ToolScreen.QUALITY)
                },
                QuickAction(stringResource(R.string.action_local_ai), Icons.Outlined.Memory) {
                    onOpenTool(ToolScreen.LOCAL_AI)
                },
                QuickAction(stringResource(R.string.action_build_history), Icons.Outlined.History) {
                    onOpenTool(ToolScreen.BUILD_HISTORY)
                },
                QuickAction(stringResource(R.string.nav_settings), Icons.Outlined.Settings) {
                    onNavigate(MainDestination.SETTINGS)
                },
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { act ->
                            QuickActionTile(
                                action = act,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // Storage Snapshot Card
        if (storage != null) {
            item {
                val usedBytes = storage.projectsBytes + storage.sdkBytes + storage.jdkBytes +
                    storage.buildsBytes + storage.apkBytes + storage.backupsBytes + storage.cacheBytes
                val ratio = if (storage.totalDeviceBytes > 0) {
                    (storage.totalDeviceBytes - storage.freeDeviceBytes).toFloat() / storage.totalDeviceBytes.toFloat()
                } else 0f
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                        .clickable { onNavigate(MainDestination.SETTINGS) },
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Outlined.Storage, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                                Text("KODO Workspace", style = MaterialTheme.typography.titleSmall)
                            }
                            MonoBadge("${WorkspaceManager.formatBytes(usedBytes)} used")
                        }
                        LinearProgressIndicator(
                            progress = { ratio.coerceIn(0f, 1f) },
                            color = MaterialTheme.colorScheme.onBackground,
                            trackColor = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(4.dp)),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Free: ${WorkspaceManager.formatBytes(storage.freeDeviceBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Projects: ${WorkspaceManager.formatBytes(storage.projectsBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // Recently Opened Files Strip
        if (recentFiles.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.recent_files).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    recentFiles.take(10).forEach { rf ->
                        val (icon, _) = fileIconAndColor(rf.fileName, isDirectory = false)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                .clickable { onOpenRecentFile(File(rf.path)) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                                Column {
                                    Text(rf.fileName, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                    Text(
                                        rf.projectName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recent Projects Header with Sort + Grid/List Toggle
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.recent_projects).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { isGridMode = !isGridMode },
                            modifier = Modifier.testTag("dashboard_toggle_layout"),
                        ) {
                            Icon(
                                imageVector = if (isGridMode) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                contentDescription = if (isGridMode) "Switch to list" else "Switch to grid",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        TextButton(onClick = { onNavigate(MainDestination.PROJECTS) }) {
                            Text("All (${projects.size})")
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    DashboardSort.entries.forEach { option ->
                        FilterChip(
                            selected = sortMode == option,
                            onClick = { sortMode = option },
                            label = { Text(option.label) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
        }

        if (filteredProjects.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Outlined.FolderOpen,
                    title = "No matching projects",
                    subtitle = stringResource(R.string.empty_projects),
                    actionLabel = stringResource(R.string.action_new_project),
                    onAction = onNewProject,
                )
            }
        } else if (isGridMode) {
            items(filteredProjects.take(6).chunked(2)) { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { project ->
                        DashboardProjectGridCard(
                            project = project,
                            onClick = { onOpenProject(project) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        } else {
            items(filteredProjects.take(6), key = { it.id }) { project ->
                DashboardProjectCard(
                    project = project,
                    onClick = { onOpenProject(project) },
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

private data class QuickAction(
    val title: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

@Composable
private fun QuickActionTile(action: QuickAction, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = action.onClick)
            .testTag("quick_action_${action.title.lowercase().replace(' ', '_')}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(action.icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
            }
            Text(
                text = action.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DashboardProjectGridCard(
    project: ProjectEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val badgeColor = buildStatusColor(project.buildStatus)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("project_grid_card_${project.name}"),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = project.language.take(2).uppercase(),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (project.isPinned) {
                    Icon(
                        Icons.Outlined.PushPin,
                        contentDescription = "Pinned",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Text(
                text = project.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${project.fileCount} files",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StatusPill(label = buildStatusLabel(project.buildStatus), color = badgeColor)
        }
    }
}

@Composable
fun DashboardProjectCard(
    project: ProjectEntity,
    onClick: () -> Unit,
) {
    val badgeColor = buildStatusColor(project.buildStatus)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("project_card_${project.name}"),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = project.language.take(2).uppercase(),
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (project.isPinned) {
                        Icon(
                            Icons.Outlined.PushPin,
                            contentDescription = "Pinned",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Text(
                    text = project.packageName,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusPill(label = buildStatusLabel(project.buildStatus), color = badgeColor)
                    Text(
                        text = "${project.fileCount} files • ${formatRelativeDate(project.lastModified)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = "Open",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
