package com.example.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.agent.FileDiff
import com.example.core.editor.DiagnosticsAnalyzer
import com.example.core.editor.SyntaxHighlighter
import com.example.core.model.*
import com.example.core.ui.*
import com.example.feature.ai.UnifiedDiffView
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.syntaxPaletteById

@Composable
fun EditorScreen(
    project: ProjectEntity?,
    tabs: List<EditorTab>,
    activeTabIndex: Int,
    diagnostics: List<BuildDiagnostic>,
    settings: AppSettings,
    buildLogs: List<String>,
    buildProgress: Float?,
    isBuilding: Boolean,
    activeDiffPreview: FileDiff? = null,
    onSelectTab: (Int) -> Unit,
    onCloseTab: (Int) -> Unit,
    onContentChange: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSave: () -> Unit,
    onOpenExplorer: () -> Unit,
    onOpenXmlDesigner: (String) -> Unit,
    onRunBuild: (String) -> Unit,
    onCancelBuild: () -> Unit,
    onOpenSdkManager: () -> Unit,
    onReviewDiff: (String) -> Unit = {},
    onCloseDiff: () -> Unit = {},
    onResolveConflict: (String, Boolean) -> Unit = { _, _ -> },
    onDismissAiBanner: (String) -> Unit = {},
    onUndoLastAgentTask: () -> Unit = {},
) {
    val activeTab = tabs.getOrNull(activeTabIndex)
    val palette = remember(settings.editorThemeId) { syntaxPaletteById(settings.editorThemeId) }

    var showBuildMenu by remember { mutableStateOf(false) }
    var showBuildConsole by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showSymbolsSheet by remember { mutableStateOf(false) }
    var showGoToLine by remember { mutableStateOf(false) }
    var highlightedLine by remember { mutableIntStateOf(1) }

    var textFieldValue by remember(activeTab?.path) {
        mutableStateOf(TextFieldValue(activeTab?.content.orEmpty()))
    }
    LaunchedEffect(activeTab?.content) {
        if (activeTab != null && activeTab.content != textFieldValue.text) {
            val pos = textFieldValue.selection.start.coerceIn(0, activeTab.content.length)
            textFieldValue = TextFieldValue(activeTab.content, TextRange(pos))
        }
    }

    val visualTransformation = remember(activeTab?.language, palette) {
        val lang = activeTab?.language ?: "text"
        VisualTransformation { text ->
            TransformedText(
                SyntaxHighlighter.highlight(text.text, lang, palette),
                OffsetMapping.Identity,
            )
        }
    }

    val currentWordPrefix = remember(textFieldValue) {
        val cursor = textFieldValue.selection.start.coerceIn(0, textFieldValue.text.length)
        val before = textFieldValue.text.substring(0, cursor)
        before.takeLastWhile { it.isLetterOrDigit() || it == '_' }
    }
    val suggestions = remember(activeTab?.language, currentWordPrefix) {
        if (currentWordPrefix.length >= 2 && activeTab != null) {
            DiagnosticsAnalyzer.suggestCompletions(activeTab.language, currentWordPrefix)
        } else emptyList()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ForgeTopBar(
            title = activeTab?.name ?: (project?.name ?: "Code Editor"),
            subtitle = activeTab?.let { "${it.language.uppercase()} • ${it.content.lines().size} lines" } ?: "No open tabs",
            actions = {
                IconButton(onClick = onOpenExplorer, modifier = Modifier.testTag("editor_open_explorer")) {
                    Icon(Icons.Outlined.AccountTree, contentDescription = "Explorer")
                }
                IconButton(onClick = onUndo, enabled = (activeTab?.undoStack?.isNotEmpty() == true)) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo")
                }
                IconButton(onClick = onRedo, enabled = (activeTab?.redoStack?.isNotEmpty() == true)) {
                    Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo")
                }
                IconButton(onClick = onSave, enabled = activeTab != null, modifier = Modifier.testTag("editor_save_btn")) {
                    Icon(Icons.Outlined.Save, contentDescription = "Save")
                }
                Box {
                    IconButton(onClick = { showBuildMenu = true }, modifier = Modifier.testTag("editor_build_btn")) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = "Build actions", tint = MaterialTheme.colorScheme.primary)
                    }
                    DropdownMenu(expanded = showBuildMenu, onDismissRequest = { showBuildMenu = false }) {
                        listOf("Sync Project", "Build Debug APK", "Build Release APK", "Build AAB", "Clean Project").forEach { task ->
                            DropdownMenuItem(
                                text = { Text(task) },
                                onClick = {
                                    showBuildMenu = false
                                    showBuildConsole = true
                                    onRunBuild(task)
                                },
                            )
                        }
                        if (activeTab?.language == "xml") {
                            DropdownMenuItem(
                                text = { Text("Open in XML Designer") },
                                leadingIcon = { Icon(Icons.Outlined.DesignServices, null) },
                                onClick = {
                                    showBuildMenu = false
                                    onOpenXmlDesigner(activeTab.path)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Search & Replace") },
                            leadingIcon = { Icon(Icons.Outlined.FindReplace, null) },
                            onClick = { showBuildMenu = false; showSearchSheet = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Symbols Navigator") },
                            leadingIcon = { Icon(Icons.Outlined.Code, null) },
                            onClick = { showBuildMenu = false; showSymbolsSheet = true },
                        )
                        DropdownMenuItem(
                            text = { Text("Go to Line") },
                            leadingIcon = { Icon(Icons.Outlined.LowPriority, null) },
                            onClick = { showBuildMenu = false; showGoToLine = true },
                        )
                    }
                }
            }
        )

        // File Tabs Strip
        if (tabs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val selected = idx == activeTabIndex
                    val (icon, tint) = fileIconAndColor(tab.name, false)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) palette.background else MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable { onSelectTab(idx) },
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
                            Text(
                                text = if (tab.isModified) "${tab.name} •" else tab.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) palette.plain else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            IconButton(onClick = { onCloseTab(idx) }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Close tab", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }

        // Live AI Sync & External Conflict Banners
        if (activeTab != null && activeTab.hasExternalConflict) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.WarningAmber, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Text(
                        "Disk changed — unsaved edits preserved",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onReviewDiff(activeTab.path) }) { Text("Diff") }
                    TextButton(onClick = { onResolveConflict(activeTab.path, true) }) { Text("Reload") }
                    TextButton(onClick = { onResolveConflict(activeTab.path, false) }) { Text("Keep") }
                }
            }
        } else if (activeTab != null && activeTab.aiModifiedBanner) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text(
                        "Updated by Live AI Agent",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onUndoLastAgentTask) { Text("Undo") }
                    TextButton(onClick = { onDismissAiBanner(activeTab.path) }) { Text("Dismiss") }
                }
            }
        }

        // Main Editor Surface
        if (activeTab == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(20.dp),
                contentAlignment = Alignment.Center,
            ) {
                EmptyStatePanel(
                    icon = Icons.Outlined.Code,
                    title = "Open a file to edit",
                    subtitle = "Browse your project files in the Explorer or create a new Kotlin, Java, XML, or PHP file.",
                    actionLabel = "Open Explorer",
                    onAction = onOpenExplorer,
                )
            }
        } else {
            val lineCount = remember(textFieldValue.text) { maxOf(1, textFieldValue.text.count { it == '\n' } + 1) }
            val vScroll = rememberScrollState()
            val hScroll = rememberScrollState()
            val fontSize = settings.editorFontSizeSp.sp
            val lineHeight = (settings.editorFontSizeSp * 1.55f).sp

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(palette.background),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(vScroll),
                ) {
                    // Gutter Line Numbers
                    Column(
                        modifier = Modifier
                            .background(palette.gutterBackground)
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        for (n in 1..lineCount) {
                            Text(
                                text = n.toString(),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = fontSize,
                                lineHeight = lineHeight,
                                color = if (n == highlightedLine) palette.keyword else palette.gutterText,
                            )
                        }
                    }
                    // Code Text Field
                    BasicTextField(
                        value = textFieldValue,
                        onValueChange = { incoming ->
                            val newVal = applyAutoClose(textFieldValue, incoming)
                            textFieldValue = newVal
                            onContentChange(newVal.text)
                            val lineNow = newVal.text.substring(0, newVal.selection.start.coerceAtMost(newVal.text.length)).count { it == '\n' } + 1
                            highlightedLine = lineNow
                        },
                        textStyle = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            color = palette.plain,
                        ),
                        cursorBrush = SolidColor(palette.keyword),
                        visualTransformation = visualTransformation,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (settings.wordWrap) Modifier else Modifier.horizontalScroll(hScroll))
                            .padding(horizontal = 10.dp, vertical = 12.dp)
                            .testTag("code_editor_input"),
                    )
                }
            }

            // Completion chips
            if (suggestions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    suggestions.forEach { word ->
                        AssistChip(
                            onClick = {
                                val cursor = textFieldValue.selection.start
                                val start = (cursor - currentWordPrefix.length).coerceAtLeast(0)
                                val replaced = textFieldValue.text.replaceRange(start, cursor, word)
                                textFieldValue = TextFieldValue(replaced, TextRange(start + word.length))
                                onContentChange(replaced)
                            },
                            label = { Text(word, fontFamily = JetBrainsMonoFontFamily) },
                        )
                    }
                }
            }

            // Diagnostics Banner
            if (diagnostics.isNotEmpty()) {
                val top = diagnostics.first()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (top.severity == DiagnosticSeverity.ERROR) MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.secondaryContainer
                        )
                        .clickable { highlightedLine = top.line }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (top.severity == DiagnosticSeverity.ERROR) Icons.Outlined.ErrorOutline else Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = if (top.severity == DiagnosticSeverity.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "L${top.line}: ${top.message} (${diagnostics.size} total)",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Mobile Coding Symbol Toolbar
            val symbols = listOf("TAB", "{", "}", "(", ")", "[", "]", "<", ">", "=", ":", ";", "\"", "'", "->", "=>", "/", "$", "@")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                symbols.forEach { sym ->
                    val insert = if (sym == "TAB") "    " else sym
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(38.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val start = textFieldValue.selection.start.coerceIn(0, textFieldValue.text.length)
                                val end = textFieldValue.selection.end.coerceIn(start, textFieldValue.text.length)
                                val updated = textFieldValue.text.replaceRange(start, end, insert)
                                textFieldValue = TextFieldValue(updated, TextRange(start + insert.length))
                                onContentChange(updated)
                            },
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = sym,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        // Build Console Strip
        if (showBuildConsole) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("BUILD CONSOLE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isBuilding) {
                                TextButton(onClick = onCancelBuild) { Text("Cancel") }
                            } else {
                                TextButton(onClick = onOpenSdkManager) { Text("SDK Manager") }
                            }
                            IconButton(onClick = { showBuildConsole = false }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Close console", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (buildProgress != null && isBuilding) {
                        LinearProgressIndicator(progress = { buildProgress }, modifier = Modifier.fillMaxWidth())
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(buildLogs) { line ->
                            Text(
                                text = line,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = when {
                                    line.contains("MISSING") || line.contains("BLOCKED") || line.contains("FAILED") -> MaterialTheme.colorScheme.error
                                    line.contains("SUCCESS") -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSearchSheet && activeTab != null) {
        var find by remember { mutableStateOf("") }
        var replace by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSearchSheet = false },
            title = { Text("Search & Replace") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = find, onValueChange = { find = it }, label = { Text("Find") }, singleLine = true)
                    OutlinedTextField(value = replace, onValueChange = { replace = it }, label = { Text("Replace with") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (find.isNotEmpty()) {
                        val updated = textFieldValue.text.replace(find, replace)
                        textFieldValue = TextFieldValue(updated)
                        onContentChange(updated)
                    }
                    showSearchSheet = false
                }) { Text("Replace All") }
            },
            dismissButton = { TextButton(onClick = { showSearchSheet = false }) { Text("Close") } },
        )
    }

    if (showSymbolsSheet && activeTab != null) {
        val symbols = remember(activeTab.content) {
            DiagnosticsAnalyzer.extractSymbols(activeTab.language, activeTab.content)
        }
        AlertDialog(
            onDismissRequest = { showSymbolsSheet = false },
            title = { Text("Symbols in ${activeTab.name}") },
            text = {
                if (symbols.isEmpty()) Text("No classes, functions, or IDs detected.")
                else LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    items(symbols) { (sym, line) ->
                        ListItem(
                            headlineContent = { Text(sym, fontFamily = JetBrainsMonoFontFamily) },
                            trailingContent = { MonoBadge("L$line") },
                            modifier = Modifier.clickable {
                                highlightedLine = line
                                showSymbolsSheet = false
                            },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSymbolsSheet = false }) { Text("Close") } },
        )
    }

    if (showGoToLine) {
        var lineStr by remember { mutableStateOf(highlightedLine.toString()) }
        AlertDialog(
            onDismissRequest = { showGoToLine = false },
            title = { Text("Go to Line") },
            text = {
                OutlinedTextField(value = lineStr, onValueChange = { lineStr = it.filter(Char::isDigit) }, singleLine = true)
            },
            confirmButton = {
                Button(onClick = {
                    highlightedLine = (lineStr.toIntOrNull() ?: 1).coerceAtLeast(1)
                    showGoToLine = false
                }) { Text("Jump") }
            },
            dismissButton = { TextButton(onClick = { showGoToLine = false }) { Text("Cancel") } },
        )
    }

    activeDiffPreview?.let { diff ->
        AlertDialog(
            onDismissRequest = onCloseDiff,
            title = { Text("Diff Review: ${diff.relativePath}") },
            text = { UnifiedDiffView(diff = diff, maxHeightDp = 340) },
            confirmButton = { TextButton(onClick = onCloseDiff) { Text("Close") } },
        )
    }
}

private fun applyAutoClose(previous: TextFieldValue, incoming: TextFieldValue): TextFieldValue {
    if (incoming.text.length != previous.text.length + 1) return incoming
    val pos = incoming.selection.start
    if (pos <= 0 || pos > incoming.text.length) return incoming
    val inserted = incoming.text[pos - 1]
    val pair = when (inserted) {
        '{' -> '}'
        '(' -> ')'
        '[' -> ']'
        '"' -> '"'
        else -> null
    } ?: return incoming
    val nextChar = incoming.text.getOrNull(pos)
    if (inserted == '"' && nextChar == '"') return incoming
    val updated = incoming.text.substring(0, pos) + pair + incoming.text.substring(pos)
    return TextFieldValue(updated, TextRange(pos))
}
