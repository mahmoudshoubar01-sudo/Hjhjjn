package com.example.feature.quality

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
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.ProjectEntity
import com.example.core.quality.*
import com.example.core.storage.WorkspaceManager
import com.example.core.ui.*
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeCyan
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File

@Composable
fun QualityDashboardScreen(
    project: ProjectEntity?,
    stages: List<StageProgress>,
    report: QualityReport?,
    proposedPatches: List<PatchProposal>,
    repairLogs: List<RepairIterationLog>,
    savedReports: List<QualityReportEntity>,
    repairHistory: List<RepairHistoryEntity>,
    isRunning: Boolean,
    executionLogs: List<String> = emptyList(),
    onBack: () -> Unit,
    onRunQualityCheck: (gateProfile: String, autoApply: Boolean, maxIterations: Int) -> Unit,
    onRunAiAutoDev: (prompt: String, maxIterations: Int) -> Unit,
    onAcceptPatch: (PatchProposal) -> Unit,
    onRejectPatch: (PatchProposal) -> Unit,
    onUndoRepair: (String) -> Unit,
    onOpenIssueInEditor: (File, Int) -> Unit,
    onExportReport: (String) -> Unit,
) {
    BackHandler(onBack = onBack)

    var selectedTab by remember { mutableIntStateOf(0) }
    var gateProfile by remember { mutableStateOf("DEBUG") }
    var mode by remember { mutableStateOf(InspectionMode.ANALYZE_ONLY) }
    var maxIterations by remember { mutableIntStateOf(5) }
    var showAutoDevDialog by remember { mutableStateOf(false) }
    var categoryFilter by remember { mutableStateOf("ALL") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ForgeTopBar(
            title = "Testing & Self-Repair",
            subtitle = project?.name ?: "Select a project",
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = { showAutoDevDialog = true },
                    modifier = Modifier.testTag("quality_ai_autodev_btn"),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = "AI Auto Development", tint = ForgeCyan)
                }
                if (report != null) {
                    IconButton(onClick = { onExportReport("json") }) {
                        Icon(Icons.Outlined.DataObject, contentDescription = "Export JSON")
                    }
                    IconButton(onClick = { onExportReport("html") }) {
                        Icon(Icons.Outlined.Html, contentDescription = "Export HTML")
                    }
                    IconButton(onClick = { onExportReport("pdf") }, modifier = Modifier.testTag("export_pdf_btn")) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = "Export PDF")
                    }
                }
            }
        )

        // Control Bar: Mode A vs Mode B + Gate + Max Repair Loops
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = mode == InspectionMode.ANALYZE_ONLY,
                        onClick = { mode = InspectionMode.ANALYZE_ONLY },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        modifier = Modifier.testTag("mode_analyze_only_btn"),
                    ) { Text("Mode A: Analyze", maxLines = 1) }
                    SegmentedButton(
                        selected = mode == InspectionMode.ANALYZE_AND_REPAIR,
                        onClick = { mode = InspectionMode.ANALYZE_AND_REPAIR },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        modifier = Modifier.testTag("mode_analyze_repair_btn"),
                    ) { Text("Mode B: Repair", maxLines = 1) }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = gateProfile == "DEBUG",
                        onClick = { gateProfile = "DEBUG" },
                        label = { Text("DEBUG") },
                    )
                    FilterChip(
                        selected = gateProfile == "RELEASE",
                        onClick = { gateProfile = "RELEASE" },
                        label = { Text("RELEASE") },
                    )
                    Text("Loops: $maxIterations", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = maxIterations.toFloat(),
                        onValueChange = { maxIterations = it.toInt() },
                        valueRange = 1f..5f,
                        steps = 3,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            onRunQualityCheck(gateProfile, mode == InspectionMode.ANALYZE_AND_REPAIR, maxIterations)
                        },
                        enabled = project != null && !isRunning,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("run_quality_check_btn"),
                    ) {
                        if (isRunning) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Icon(Icons.Outlined.VerifiedUser, null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text("Run")
                    }
                }
            }
        }

        TabRow(selectedTabIndex = selectedTab) {
            listOf(
                "Overview",
                "Issues (${report?.issues?.size ?: 0})",
                "Repairs (${proposedPatches.size})",
                "Tests & APK",
            ).forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }

        when (selectedTab) {
            0 -> OverviewTab(
                report = report,
                stages = stages,
                executionLogs = executionLogs.ifEmpty { report?.executionLogs.orEmpty() },
                savedReports = savedReports,
                onOpenAutoDev = { showAutoDevDialog = true },
            )
            1 -> IssuesTab(
                issues = report?.issues.orEmpty(),
                categoryFilter = categoryFilter,
                onSelectFilter = { categoryFilter = it },
                onJumpToFile = onOpenIssueInEditor,
            )
            2 -> RepairsTab(
                proposals = proposedPatches,
                repairLogs = repairLogs,
                repairHistory = repairHistory,
                onAccept = onAcceptPatch,
                onReject = onRejectPatch,
                onUndo = onUndoRepair,
            )
            3 -> TestsAndApkTab(report = report)
        }
    }

    if (showAutoDevDialog) {
        var prompt by remember { mutableStateOf("Create a modern task management Android app named TaskForge") }
        AlertDialog(
            onDismissRequest = { showAutoDevDialog = false },
            title = { Text("AI Auto Development") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Generates a real multi-file project and executes SCAN → ANALYZE → CLASSIFY → PRIORITIZE → BACKUP → REPAIR → BUILD → TEST → VERIFY → REPORT.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        label = { Text("Describe your Android application") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("ai_autodev_prompt_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAutoDevDialog = false
                        onRunAiAutoDev(prompt, maxIterations)
                    },
                    enabled = prompt.isNotBlank(),
                    modifier = Modifier.testTag("start_autodev_btn"),
                ) { Text("Start Pipeline") }
            },
            dismissButton = { TextButton(onClick = { showAutoDevDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun OverviewTab(
    report: QualityReport?,
    stages: List<StageProgress>,
    executionLogs: List<String>,
    savedReports: List<QualityReportEntity>,
    onOpenAutoDev: () -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenAutoDev),
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.RocketLaunch, null, tint = ForgeCyan, modifier = Modifier.size(28.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("AI Auto Development Mode", style = MaterialTheme.typography.titleMedium)
                        Text("Generate → Scan → Analyze → Repair → Verify → Report", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Outlined.ChevronRight, null)
                }
            }
        }

        if (report != null) {
            // Compact Metrics Matrix
            item {
                val crit = report.issues.count { it.priorityTier == PriorityTier.CRITICAL }
                val high = report.issues.count { it.priorityTier == PriorityTier.HIGH }
                val med = report.issues.count { it.priorityTier == PriorityTier.MEDIUM }
                val low = report.issues.count { it.priorityTier == PriorityTier.LOW }
                val passedT = report.testResults.sumOf { it.passed }
                val failedT = report.testResults.sumOf { it.failed }
                val skippedT = report.testResults.sumOf { it.skipped }
                val notRunT = report.testResults.sumOf { it.notRun }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("TESTING METRICS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            StatusPill(report.overallStatus.label, qualityStatusColor(report.overallStatus))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Files", "${report.inspection?.totalFiles ?: 0}", ForgeCyan, Modifier.weight(1f))
                            MetricTile("Crit", "$crit", MaterialTheme.colorScheme.error, Modifier.weight(1f))
                            MetricTile("High", "$high", ForgeAmber, Modifier.weight(1f))
                            MetricTile("Med", "$med", Color(0xFF60A5FA), Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Low", "$low", Color(0xFF94A3B8), Modifier.weight(1f))
                            MetricTile("Fixed", "${report.modifiedFiles.size}", ForgeEmerald, Modifier.weight(1f))
                            MetricTile("Rollback", "${report.rolledBackFiles.size}", ForgeAmber, Modifier.weight(1f))
                            MetricTile("Remain", "${report.issues.size}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            "Tests — Passed: $passedT  •  Failed: $failedT  •  Skipped: $skippedT  •  Not Run: $notRunT",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        val inacc = report.inspection?.inaccessibleFiles?.size ?: 0
                        val unsupp = report.inspection?.unsupportedFiles?.size ?: 0
                        val dbApi = report.inspection?.databaseApiFiles ?: 0
                        Text(
                            "Coverage — DB/API: $dbApi  •  Inaccessible: $inacc  •  Unsupported: $unsupp",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        QualityRow("Build Status", report.compilationStatus)
                        QualityRow("APK Validation", report.apkValidation.status)
                        QualityRow("Device Installation", report.deviceInstallStatus)
                    }
                }
            }

            if (report.unverifiedAreas.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("UNVERIFIED AREAS (HONEST DISCLOSURE)", style = MaterialTheme.typography.labelSmall, color = ForgeAmber)
                            report.unverifiedAreas.forEach { area ->
                                Text("• $area", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        if (executionLogs.isNotEmpty()) {
            item {
                Surface(
                    color = Color(0xFF070A0E),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("EXECUTION LOG", style = MaterialTheme.typography.labelSmall, color = ForgeCyan)
                        executionLogs.takeLast(16).forEach { line ->
                            Text(line, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = Color(0xFFD8E1EA))
                        }
                    }
                }
            }
        }

        item { Text("LIFECYCLE PIPELINE (17 STAGES)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(stages, key = { it.stage.name }) { s ->
            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.stage.title, style = MaterialTheme.typography.bodyMedium)
                        if (s.detail.isNotBlank()) Text(s.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusPill(s.status.label, qualityStatusColor(s.status))
                }
            }
        }

        if (savedReports.isNotEmpty()) {
            item { Text("REPORT HISTORY (${savedReports.size})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(savedReports.take(10), key = { it.id }) { hr ->
                ListItem(
                    headlineContent = { Text("${hr.projectName} • ${hr.buildId}", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall) },
                    supportingContent = { Text("Crit:${hr.criticalCount} High:${hr.errorCount} Med:${hr.warningCount} • Fixed:${hr.repairsApplied}") },
                    trailingContent = { StatusPill(hr.overallStatus, qualityStatusColor(runCatching { QualityStatus.valueOf(hr.overallStatus) }.getOrDefault(QualityStatus.NOT_TESTED))) },
                )
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.1f),
        modifier = modifier.border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(10.dp)),
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun IssuesTab(
    issues: List<QualityIssue>,
    categoryFilter: String,
    onSelectFilter: (String) -> Unit,
    onJumpToFile: (File, Int) -> Unit,
) {
    val filtered = remember(issues, categoryFilter) {
        if (categoryFilter == "ALL") issues else issues.filter { it.category.name == categoryFilter }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(selected = categoryFilter == "ALL", onClick = { onSelectFilter("ALL") }, label = { Text("All (${issues.size})") })
            IssueCategory.entries.forEach { cat ->
                val count = issues.count { it.category == cat }
                if (count > 0) {
                    FilterChip(
                        selected = categoryFilter == cat.name,
                        onClick = { onSelectFilter(cat.name) },
                        label = { Text("${cat.label} ($count)") },
                    )
                }
            }
        }
        if (filtered.isEmpty()) {
            Box(modifier = Modifier.padding(16.dp)) {
                EmptyStatePanel(Icons.Outlined.CheckCircleOutline, "No findings", "Tap Run above to execute full recursive inspection.")
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { issue ->
                    val tierColor = when (issue.priorityTier) {
                        PriorityTier.CRITICAL -> MaterialTheme.colorScheme.error
                        PriorityTier.HIGH -> ForgeAmber
                        PriorityTier.MEDIUM -> ForgeCyan
                        PriorityTier.LOW -> Color(0xFF94A3B8)
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                            .clickable {
                                val f = File(issue.filePath)
                                if (f.isFile) onJumpToFile(f, issue.line)
                            },
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                StatusPill("${issue.priorityTier.label} (${issue.priorityScore})", tierColor)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MonoBadge(issue.findingKind.label)
                                    if (issue.autoRepairable) MonoBadge("FIX")
                                }
                            }
                            Text(issue.title, style = MaterialTheme.typography.titleSmall)
                            Text(issue.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (issue.recommendedFix.isNotBlank()) {
                                Text("Fix: ${issue.recommendedFix}", style = MaterialTheme.typography.bodySmall, color = ForgeEmerald)
                            }
                            Text(
                                "${issue.relativePath}:${issue.line}  •  Affected: ${issue.affectedComponents.size}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RepairsTab(
    proposals: List<PatchProposal>,
    repairLogs: List<RepairIterationLog>,
    repairHistory: List<RepairHistoryEntity>,
    onAccept: (PatchProposal) -> Unit,
    onReject: (PatchProposal) -> Unit,
    onUndo: (String) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (repairLogs.isNotEmpty()) {
            item { Text("REPAIR LOOP ITERATIONS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
            items(repairLogs) { log ->
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Iteration #${log.iteration}", style = MaterialTheme.typography.titleSmall)
                            StatusPill(
                                log.status,
                                if (log.status == "ROLLED_BACK") ForgeAmber else ForgeEmerald,
                            )
                        }
                        Text(log.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (proposals.isEmpty() && repairHistory.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Outlined.Healing,
                    title = "No repair patches queued",
                    subtitle = "Switch to Mode A to inspect proposals safely, or Mode B to apply validated patches with automatic rollback on regression.",
                )
            }
        }
        items(proposals, key = { it.id }) { patch ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(patch.relativePath, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.titleSmall)
                        StatusPill(patch.status, if (patch.isValidated) ForgeEmerald else MaterialTheme.colorScheme.error)
                    }
                    Text(patch.rootCause, style = MaterialTheme.typography.bodySmall)
                    Surface(color = Color(0xFF070A0E), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(patch.unifiedDiff.take(900), fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = Color(0xFFD8E1EA), modifier = Modifier.padding(10.dp))
                    }
                    if (patch.status == "PROPOSED") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onAccept(patch) }, enabled = patch.isValidated) { Text("Accept & Backup") }
                            OutlinedButton(onClick = { onReject(patch) }) { Text("Reject") }
                        }
                    }
                }
            }
        }
        if (repairHistory.isNotEmpty()) {
            item { Text("REPAIR AUDIT HISTORY", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(repairHistory.take(15), key = { it.id }) { rec ->
                ListItem(
                    headlineContent = { Text(rec.relativePath, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall) },
                    supportingContent = { Text("${rec.status} • ${rec.rootCause.take(80)}") },
                    trailingContent = {
                        if (rec.status == "APPLIED" && rec.backupPath != null) {
                            IconButton(onClick = { onUndo(rec.id) }) {
                                Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo repair")
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun TestsAndApkTab(report: QualityReport?) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (report == null) {
            item {
                EmptyStatePanel(Icons.Outlined.Science, "No test run yet", "Tap Run above to execute real available checks and inspect APK integrity.")
            }
            return@LazyColumn
        }
        item { Text("TEST SUITE BREAKDOWN (REAL COUNTS)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
        items(report.testResults) { t ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(t.category, style = MaterialTheme.typography.titleSmall)
                        StatusPill(t.status.label, qualityStatusColor(t.status))
                    }
                    Text(
                        "Passed: ${t.passed}  •  Failed: ${t.failed}  •  Skipped: ${t.skipped}  •  Not Run: ${t.notRun}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    if (t.environmentNote.isNotBlank()) Text(t.environmentNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { Text("APK VALIDATION", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
        item {
            val apk = report.apkValidation
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Genuine APK Check", style = MaterialTheme.typography.titleSmall)
                        StatusPill(apk.status.label, qualityStatusColor(apk.status))
                    }
                    Text(apk.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (apk.isGenuineApk) {
                        Text("Package: ${apk.packageName} v${apk.versionName} (${apk.versionCode})", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall)
                        Text("Size: ${WorkspaceManager.formatBytes(apk.fileSizeBytes)} • Signed: ${apk.isSigned}", style = MaterialTheme.typography.labelSmall)
                        Text("SHA-256: ${apk.sha256.take(24)}…", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun QualityRow(label: String, status: QualityStatus) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        StatusPill(status.label, qualityStatusColor(status))
    }
}

@Composable
private fun qualityStatusColor(status: QualityStatus): Color = when (status) {
    QualityStatus.PASSED -> ForgeEmerald
    QualityStatus.FAILED -> MaterialTheme.colorScheme.error
    QualityStatus.WARNINGS, QualityStatus.BLOCKED_TOOLCHAIN -> ForgeAmber
    QualityStatus.RUNNING -> ForgeCyan
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
