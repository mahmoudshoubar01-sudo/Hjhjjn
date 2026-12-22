package com.example.feature.projects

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.ProjectEntity
import com.example.core.model.TemplateType
import com.example.core.ui.*
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun ProjectsScreen(
    projects: List<ProjectEntity>,
    onCreateProject: (String, String, TemplateType) -> Unit,
    onImportZip: () -> Unit,
    onOpenProject: (ProjectEntity) -> Unit,
    onTogglePin: (ProjectEntity) -> Unit,
    onBackupProject: (ProjectEntity) -> Unit,
    onDeleteProject: (ProjectEntity) -> Unit,
    onOpenTemplates: () -> Unit,
    showCreateDialogInitially: Boolean = false,
    onDismissInitialCreate: () -> Unit = {},
) {
    var showCreate by remember { mutableStateOf(showCreateDialogInitially) }
    var search by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<ProjectEntity?>(null) }

    LaunchedEffect(showCreateDialogInitially) {
        if (showCreateDialogInitially) {
            showCreate = true
            onDismissInitialCreate()
        }
    }

    val filtered = remember(projects, search) {
        if (search.isBlank()) projects
        else projects.filter {
            it.name.contains(search, true) || it.language.contains(search, true) || it.packageName.contains(search, true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ForgeTopBar(
            title = "Projects",
            subtitle = "${projects.size} workspace repositories",
            actions = {
                IconButton(onClick = onOpenTemplates, modifier = Modifier.testTag("projects_templates_btn")) {
                    Icon(Icons.Outlined.AutoAwesomeMosaic, contentDescription = "Templates")
                }
                IconButton(onClick = onImportZip, modifier = Modifier.testTag("projects_import_btn")) {
                    Icon(Icons.Outlined.FolderZip, contentDescription = "Import ZIP")
                }
                IconButton(onClick = { showCreate = true }, modifier = Modifier.testTag("projects_new_btn")) {
                    Icon(Icons.Outlined.Add, contentDescription = "New Project", tint = MaterialTheme.colorScheme.primary)
                }
            }
        )

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Filter by name, language, or package…") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.padding(16.dp)) {
                EmptyStatePanel(
                    icon = Icons.Outlined.CreateNewFolder,
                    title = "No projects found",
                    subtitle = "Create a real multi-file Android, Kotlin, PHP, or Web project directly on disk.",
                    actionLabel = "New Project",
                    onAction = { showCreate = true },
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(filtered, key = { it.id }) { project ->
                    ProjectManageCard(
                        project = project,
                        onOpen = { onOpenProject(project) },
                        onPin = { onTogglePin(project) },
                        onBackup = { onBackupProject(project) },
                        onDelete = { deleteCandidate = project },
                    )
                }
            }
        }
    }

    if (showCreate) {
        NewProjectDialog(
            onDismiss = { showCreate = false },
            onCreate = { name, pkg, template ->
                showCreate = false
                onCreateProject(name, pkg, template)
            },
        )
    }

    deleteCandidate?.let { proj ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete '${proj.name}'?") },
            text = { Text("This permanently deletes all project files inside your KODO workspace. Export or back up first if needed.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteProject(proj)
                        deleteCandidate = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ProjectManageCard(
    project: ProjectEntity,
    onOpen: () -> Unit,
    onPin: () -> Unit,
    onBackup: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = project.language.take(2).uppercase(),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        project.packageName,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StatusPill(label = buildStatusLabel(project.buildStatus), color = buildStatusColor(project.buildStatus))
            }

            Text(
                text = project.path,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${project.fileCount} files • ${formatRelativeDate(project.lastModified)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    IconButton(onClick = onPin) {
                        Icon(
                            Icons.Outlined.PushPin,
                            contentDescription = "Pin project",
                            tint = if (project.isPinned) ForgeAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onBackup) {
                        Icon(Icons.Outlined.Archive, contentDescription = "Backup ZIP", modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete project",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NewProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, TemplateType) -> Unit,
) {
    var name by remember { mutableStateOf("MyKodoApp") }
    var pkg by remember { mutableStateOf("com.kodo.mykodoapp") }
    var selected by remember { mutableStateOf(TemplateType.ANDROID_COMPOSE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create New Project") },
        text = {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 420.dp),
            ) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            pkg = "com.kodo.${it.lowercase().filter { c -> c.isLetterOrDigit() }.ifEmpty { "app" }}"
                        },
                        label = { Text("Project Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_project_name_input"),
                    )
                }
                item {
                    OutlinedTextField(
                        value = pkg,
                        onValueChange = { pkg = it },
                        label = { Text("Package Name / ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_project_pkg_input"),
                    )
                }
                item {
                    Text(
                        "Select Template",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(TemplateType.entries) { tpl ->
                    val isSelected = tpl == selected
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable { selected = tpl },
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(tpl.title, style = MaterialTheme.typography.titleSmall)
                                MonoBadge(tpl.language.label)
                            }
                            Text(
                                tpl.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, pkg, selected) },
                modifier = Modifier.testTag("confirm_create_project_btn"),
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
