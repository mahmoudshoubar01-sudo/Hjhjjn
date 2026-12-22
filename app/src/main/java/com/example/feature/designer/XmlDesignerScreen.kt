package com.example.feature.designer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.designer.XmlDesignerParser
import com.example.core.model.XmlWidgetNode
import com.example.core.ui.ForgeTopBar
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.UUID

@Composable
fun XmlDesignerScreen(
    xmlPath: String?,
    onBack: () -> Unit,
    onSaveXml: (String) -> Unit,
) {
    BackHandler(onBack = onBack)

    var root by remember(xmlPath) {
        val loaded = xmlPath?.let { p ->
            val f = File(p)
            if (f.exists()) runCatching { XmlDesignerParser.parse(f.readText()) }.getOrNull() else null
        }
        mutableStateOf(loaded ?: XmlDesignerParser.defaultRoot())
    }
    var xmlText by remember(root) { mutableStateOf(XmlDesignerParser.serialize(root)) }
    var selectedId by remember { mutableStateOf<String?>(root.children.firstOrNull()?.id) }
    var viewMode by remember { mutableIntStateOf(0) } // 0 = Visual, 1 = XML
    var tabletPreview by remember { mutableStateOf(false) }

    val selectedNode = root.children.firstOrNull { it.id == selectedId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        ForgeTopBar(
            title = "UI Designer",
            subtitle = xmlPath?.substringAfterLast('/') ?: "activity_designed.xml",
            onBack = onBack,
            actions = {
                IconButton(onClick = { tabletPreview = !tabletPreview }) {
                    Icon(
                        if (tabletPreview) Icons.Outlined.PhoneAndroid else Icons.Outlined.TabletAndroid,
                        contentDescription = "Toggle screen size",
                    )
                }
                IconButton(onClick = { onSaveXml(XmlDesignerParser.serialize(root)) }) {
                    Icon(Icons.Outlined.Save, contentDescription = "Save XML", tint = MaterialTheme.colorScheme.primary)
                }
            }
        )

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            SegmentedButton(selected = viewMode == 0, onClick = {
                if (viewMode == 1) root = XmlDesignerParser.parse(xmlText)
                viewMode = 0
            }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Visual Preview") }
            SegmentedButton(selected = viewMode == 1, onClick = {
                xmlText = XmlDesignerParser.serialize(root)
                viewMode = 1
            }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("XML Source") }
        }

        if (viewMode == 1) {
            OutlinedTextField(
                value = xmlText,
                onValueChange = { xmlText = it },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp),
            )
        } else {
            // Widget Palette
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("TextView", "Button", "EditText", "ImageView", "RecyclerView", "FrameLayout").forEach { tag ->
                    AssistChip(
                        onClick = {
                            val node = XmlWidgetNode(
                                id = UUID.randomUUID().toString(),
                                tag = tag,
                                text = when (tag) {
                                    "TextView" -> "Sample Text"
                                    "Button" -> "Action Button"
                                    "EditText" -> "Input Hint"
                                    else -> ""
                                },
                                bgColorHex = if (tag == "Button") "#22D3EE" else "",
                                textColorHex = if (tag == "Button") "#002027" else "#E6EDF3",
                            )
                            root = root.copy(children = root.children + node)
                            selectedId = node.id
                        },
                        label = { Text("+ $tag") },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Interactive Device Preview
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = if (tabletPreview) 520.dp else 300.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(parseHexColor(root.bgColorHex, Color(0xFF111821)))
                                .border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(22.dp))
                                .padding(root.paddingDp.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            root.children.forEach { child ->
                                val isSel = child.id == selectedId
                                val borderColor = if (isSel) MaterialTheme.colorScheme.primary else Color.Transparent
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(child.marginDp.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.5.dp, borderColor, RoundedCornerShape(10.dp))
                                        .clickable { selectedId = child.id },
                                ) {
                                    when (child.tag) {
                                        "TextView" -> Text(
                                            text = child.text.ifEmpty { "TextView" },
                                            color = parseHexColor(child.textColorHex, Color.White),
                                            fontSize = child.textSizeSp.sp,
                                            modifier = Modifier.padding(child.paddingDp.dp),
                                        )
                                        "Button" -> Surface(
                                            color = parseHexColor(child.bgColorHex, Color(0xFF22D3EE)),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(child.paddingDp.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = child.text.ifEmpty { "Button" },
                                                    color = parseHexColor(child.textColorHex, Color(0xFF002027)),
                                                    fontSize = child.textSizeSp.sp,
                                                )
                                            }
                                        }
                                        "EditText" -> Surface(
                                            color = Color(0xFF1F2B38),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = child.text.ifEmpty { "EditText" },
                                                color = Color(0xFF8B9AAF),
                                                modifier = Modifier.padding(child.paddingDp.dp),
                                            )
                                        }
                                        "ImageView" -> Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(80.dp)
                                                .background(Color(0xFF1F2B38), RoundedCornerShape(10.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Outlined.Image, null, tint = Color(0xFF22D3EE))
                                        }
                                        else -> Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(54.dp)
                                                .background(Color(0xFF17202B), RoundedCornerShape(8.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(child.tag, color = Color(0xFF8B9AAF), fontFamily = JetBrainsMonoFontFamily)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Properties Inspector
                if (selectedNode != null) {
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
                                    Text("PROPERTIES: ${selectedNode.tag}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    IconButton(onClick = {
                                        root = root.copy(children = root.children.filterNot { it.id == selectedNode.id })
                                        selectedId = root.children.firstOrNull()?.id
                                    }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove widget", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                                OutlinedTextField(
                                    value = selectedNode.text,
                                    onValueChange = { updated ->
                                        root = root.copy(children = root.children.map {
                                            if (it.id == selectedNode.id) it.copy(text = updated) else it
                                        })
                                    },
                                    label = { Text("Text / Hint") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = selectedNode.paddingDp.toString(),
                                        onValueChange = { v ->
                                            val dp = v.filter(Char::isDigit).toIntOrNull() ?: 0
                                            root = root.copy(children = root.children.map {
                                                if (it.id == selectedNode.id) it.copy(paddingDp = dp.coerceIn(0, 64)) else it
                                            })
                                        },
                                        label = { Text("Padding dp") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    OutlinedTextField(
                                        value = selectedNode.textSizeSp.toString(),
                                        onValueChange = { v ->
                                            val sp = v.filter(Char::isDigit).toIntOrNull() ?: 14
                                            root = root.copy(children = root.children.map {
                                                if (it.id == selectedNode.id) it.copy(textSizeSp = sp.coerceIn(10, 42)) else it
                                            })
                                        },
                                        label = { Text("Size sp") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun parseHexColor(hex: String, fallback: Color): Color {
    return runCatching {
        if (hex.isBlank()) fallback else Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(fallback)
}
