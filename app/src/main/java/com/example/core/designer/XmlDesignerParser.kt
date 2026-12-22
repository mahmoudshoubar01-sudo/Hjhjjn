package com.example.core.designer

import com.example.core.model.XmlWidgetNode
import java.util.UUID

object XmlDesignerParser {

    fun defaultRoot(): XmlWidgetNode = XmlWidgetNode(
        id = "root",
        tag = "LinearLayout",
        width = "match_parent",
        height = "match_parent",
        paddingDp = 20,
        marginDp = 0,
        orientation = "vertical",
        bgColorHex = "#111821",
        children = listOf(
            XmlWidgetNode(
                id = UUID.randomUUID().toString(),
                tag = "TextView",
                text = "Welcome to CodeForge",
                textSizeSp = 22,
                textColorHex = "#22D3EE",
                paddingDp = 8,
            ),
            XmlWidgetNode(
                id = UUID.randomUUID().toString(),
                tag = "EditText",
                text = "Enter project name…",
                paddingDp = 12,
                marginDp = 8,
            ),
            XmlWidgetNode(
                id = UUID.randomUUID().toString(),
                tag = "Button",
                text = "Forge APK",
                bgColorHex = "#22D3EE",
                textColorHex = "#002027",
                paddingDp = 12,
                marginDp = 8,
            ),
        ),
    )

    fun serialize(root: XmlWidgetNode): String {
        val sb = StringBuilder()
        sb.appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
        writeNode(sb, root, indent = 0, isRoot = true)
        return sb.toString()
    }

    private fun writeNode(sb: StringBuilder, node: XmlWidgetNode, indent: Int, isRoot: Boolean) {
        val pad = "    ".repeat(indent)
        sb.append("$pad<${node.tag}")
        if (isRoot) {
            sb.appendLine(""" xmlns:android="http://schemas.android.com/apk/res/android"""")
        } else {
            sb.appendLine()
        }
        val attrPad = "    ".repeat(indent + 1)
        sb.appendLine("""${attrPad}android:layout_width="${node.width}"""")
        sb.appendLine("""${attrPad}android:layout_height="${node.height}"""")
        if (node.tag == "LinearLayout") {
            sb.appendLine("""${attrPad}android:orientation="${node.orientation}"""")
        }
        if (node.paddingDp > 0) {
            sb.appendLine("""${attrPad}android:padding="${node.paddingDp}dp"""")
        }
        if (node.marginDp > 0) {
            sb.appendLine("""${attrPad}android:layout_margin="${node.marginDp}dp"""")
        }
        if (node.text.isNotEmpty()) {
            val attr = if (node.tag == "EditText") "android:hint" else "android:text"
            sb.appendLine("""$attrPad$attr="${escapeXml(node.text)}"""")
        }
        if (node.tag == "TextView" || node.tag == "Button") {
            sb.appendLine("""${attrPad}android:textSize="${node.textSizeSp}sp"""")
        }
        if (node.textColorHex.isNotBlank() && node.tag in setOf("TextView", "Button")) {
            sb.appendLine("""${attrPad}android:textColor="${node.textColorHex}"""")
        }
        if (node.bgColorHex.isNotBlank()) {
            sb.appendLine("""${attrPad}android:background="${node.bgColorHex}"""")
        }
        if (node.children.isEmpty()) {
            sb.appendLine("$pad/>")
        } else {
            sb.appendLine("$pad>")
            node.children.forEach { writeNode(sb, it, indent + 1, isRoot = false) }
            sb.appendLine("$pad</${node.tag}>")
        }
    }

    fun parse(xml: String): XmlWidgetNode {
        val cleaned = xml.replace(Regex("""<\?xml[\s\S]*?\?>"""), "").trim()
        if (cleaned.isEmpty()) return defaultRoot()
        val rootTag = Regex("""<([A-Za-z][A-Za-z0-9_.]*)""").find(cleaned)?.groupValues?.get(1)
            ?: return defaultRoot()
        val childRegex = Regex("""<(TextView|Button|EditText|ImageView|RecyclerView|FrameLayout)\b([^>]*?)/?>""")
        val children = childRegex.findAll(cleaned).mapIndexed { idx, m ->
            val tag = m.groupValues[1]
            val attrs = m.groupValues[2]
            XmlWidgetNode(
                id = "node_$idx",
                tag = tag,
                text = attrValue(attrs, "android:text") ?: attrValue(attrs, "android:hint").orEmpty(),
                width = attrValue(attrs, "android:layout_width") ?: "match_parent",
                height = attrValue(attrs, "android:layout_height") ?: "wrap_content",
                paddingDp = attrValue(attrs, "android:padding")?.removeSuffix("dp")?.toIntOrNull() ?: 8,
                marginDp = attrValue(attrs, "android:layout_margin")?.removeSuffix("dp")?.toIntOrNull() ?: 6,
                textSizeSp = attrValue(attrs, "android:textSize")?.removeSuffix("sp")?.toIntOrNull() ?: 15,
                textColorHex = attrValue(attrs, "android:textColor") ?: "#E6EDF3",
                bgColorHex = attrValue(attrs, "android:background").orEmpty(),
            )
        }.toList()

        return XmlWidgetNode(
            id = "root",
            tag = rootTag,
            orientation = Regex("""android:orientation="([^"]+)"""").find(cleaned)?.groupValues?.get(1) ?: "vertical",
            paddingDp = Regex("""android:padding="(\d+)dp"""").find(cleaned)?.groupValues?.get(1)?.toIntOrNull() ?: 16,
            bgColorHex = Regex("""android:background="([^"]+)"""").find(cleaned)?.groupValues?.get(1) ?: "#111821",
            children = children.ifEmpty { defaultRoot().children },
        )
    }

    private fun attrValue(attrs: String, name: String): String? =
        Regex("""${Regex.escape(name)}="([^"]*)"""").find(attrs)?.groupValues?.get(1)

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
