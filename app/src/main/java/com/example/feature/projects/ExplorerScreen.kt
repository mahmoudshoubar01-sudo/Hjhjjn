package com.example.feature.projects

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.FileNode
import com.example.core.model.FileSortOrder
import com.example.core.model.ProjectEntity
import com.example.core.storage.WorkspaceManager
import com.example.core.ui.*
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File

@Composable
fun ExplorerScreen(
    project: ProjectEntity?,
    currentDirPath: String,
    items: List<FileNode>,
    sortOrder: FileSortOrder,
    clipboardNode: Pair<FileNode, Boolean>?,
    onBack: () -> Unit,
    onNavigateDir: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onOpenFile: (File) -> Unit,
    onOpenXmlDesigner: (String) -> Unit,
    onRefresh: () -> Unit,
    onSetSortOrder: (FileSortOrder) -> Unit,
    onCreateEntry: (String, Boolean) -> Unit,
    onRename: (FileNode, String) -> Unit,
    onDuplicate: (FileNode) -> Unit,
    onDelete: (FileNode) -> Unit,
    onCopy: (FileNode) -> Unit,
    onMove: (FileNode) -> Unit,
    onPaste: () -> Unit,
    onExportZip: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var search by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf<Boolean?>(null) } // true=dir, false=file
    var renameNode by remember { mutableStateOf<FileNode?>(null) }
    var deleteNode by remember { mutableStateOf<FileNode?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }

    val filtered = remember(items, search) {
        if (search.isBlank()) items
        else items.filter { it.name.contains(search, true) }
    }

    val relPath = remember(project, currentDirPath) {
        if (project == null) ""
        else currentDirPath.removePrefix(project.path).trimStart('/').ifEmpty { "/" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ForgeTopBar(
            title = project?.name ?: "Explorer",
            subtitle = relPath,
            onBack = onBack,
            actions = {
                IconButton(onClick = { showCreateDialog = false }, modifier = Modifier.testTag("explorer_new_file")) {
                    Icon(Icons.Outlined.NoteAdd, contentDescription = "New File")
                }
                IconButton(onClick = { showCreateDialog = true }, modifier = Modifier.testTag("explorer_new_folder")) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = "New Folder")
                }
                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.Outlined.Sort, contentDescription = "Sort")
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        FileSortOrder.entries.forEach { order ->
                            DropdownMenuItem(
                                text = { Text(order.label) },
                                onClick = {
                                    onSetSortOrder(order)
                                    showSortMenu = false
                                },
                                leadingIcon = {
                                    if (order == sortOrder) Icon(Icons.Outlined.Check, null)
                                },
                            )
                        }
                    }
                }
                IconButton(onClick = onExportZip) {
                    Icon(Icons.Outlined.IosShare, contentDescription = "Export ZIP")
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                }
            }
        )

        // Breadcrumb + Up Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (project != null && currentDirPath != project.path) {
                TextButton(onClick = onNavigateUp, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.ArrowUpward, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Up")
                }
            }
            Text(
                text = relPath,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (clipboardNode != null) {
                AssistChip(
                    onClick = onPaste,
                    label = { Text("Paste") },
                    leadingIcon = { Icon(Icons.Outlined.ContentPaste, null, modifier = Modifier.size(16.dp)) },
                )
            }
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search current folder…") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.padding(16.dp)) {
                EmptyStatePanel(
                    icon = Icons.Outlined.FolderOpen,
                    title = "Empty directory",
                    subtitle = "Create a new source file or subfolder here.",
                    actionLabel = "New File",
                    onAction = { showCreateDialog = false },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.path }) { node ->
                    ExplorerRow(
                        node = node,
                        onOpen = {
                            if (node.isDirectory) onNavigateDir(node.path)
                            else onOpenFile(File(node.path))
                        },
                        onDesignXml = { onOpenXmlDesigner(node.path) },
                        onRename = { renameNode = node },
                        onDuplicate = { onDuplicate(node) },
                        onCopy = { onCopy(node) },
                        onMove = { onMove(node) },
                        onDelete = { deleteNode = node },
                    )
                }
            }
        }
    }

    showCreateDialog?.let { isDir ->
        var input by remember { mutableStateOf(if (isDir) "utils" else "Helper.kt") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = null },
            title = { Text(if (isDir) "Create Directory" else "Create File") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(if (isDir) "Folder name" else "File name (e.g. Main.kt)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (input.isNotBlank()) onCreateEntry(input.trim(), isDir)
                    showCreateDialog = null
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = null }) { Text("Cancel") }
            },
        )
    }

    renameNode?.let { node ->
        var input by remember { mutableStateOf(node.name) }
        AlertDialog(
            onDismissRequest = { renameNode = null },
            title = { Text("Rename '${node.name}'") },
            text = {
                OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(onClick = {
                    if (input.isNotBlank()) onRename(node, input.trim())
                    renameNode = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameNode = null }) { Text("Cancel") } },
        )
    }

    deleteNode?.let { node ->
        AlertDialog(
            onDismissRequest = { deleteNode = null },
            title = { Text("Delete '${node.name}'?") },
            text = { Text("This action removes the selected ${if (node.isDirectory) "directory and all contents" else "file"} from disk.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(node)
                        deleteNode = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteNode = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ExplorerRow(
    node: FileNode,
    onOpen: () -> Unit,
    onDesignXml: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val (icon, tint) = fileIconAndColor(node.name, node.isDirectory)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = if (node.isDirectory) {
                    "${node.childCount} items • ${formatRelativeDate(node.lastModified)}"
                } else {
                    "${WorkspaceManager.formatBytes(node.sizeBytes)} • ${node.extension.uppercase().ifEmpty { "FILE" }} • ${formatRelativeDate(node.lastModified)}"
                }
                Text(
                    text = meta,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "File options")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    if (!node.isDirectory && node.extension == "xml") {
                        DropdownMenuItem(
                            text = { Text("Open in UI Designer") },
                            leadingIcon = { Icon(Icons.Outlined.DesignServices, null) },
                            onClick = { menuExpanded = false; onDesignXml() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                        onClick = { menuExpanded = false; onRename() },
                    )
                    DropdownMenuItem(
                        text = { Text("Duplicate") },
                        leadingIcon = { Icon(Icons.Outlined.FileCopy, null) },
                        onClick = { menuExpanded = false; onDuplicate() },
                    )
                    DropdownMenuItem(
                        text = { Text("Copy") },
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                        onClick = { menuExpanded = false; onCopy() },
                    )
                    DropdownMenuItem(
                        text = { Text("Move") },
                        leadingIcon = { Icon(Icons.Outlined.DriveFileMove, null) },
                        onClick = { menuExpanded = false; onMove() },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menuExpanded = false; onDelete() },
                    )
                }
            }
        }
    }
}
