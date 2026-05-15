package com.photolens.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.io.InputStream

// ====================== MODELS ======================

sealed class MdElement {
    data class Heading(val level: Int, val text: String) : MdElement()
    data class Paragraph(val text: String) : MdElement()
    data class ListItem(val text: String, val ordered: Boolean, val index: Int?, val isChecked: Boolean? = null) : MdElement()
    data class CodeBlock(val code: String, val language: String? = null) : MdElement()
    data class Link(val text: String, val url: String) : MdElement()
    data class Image(val alt: String, val url: String) : MdElement()
    data class Table(val rows: List<List<String>>) : MdElement()
    data class Blockquote(val text: String) : MdElement()
    data class Accordion(val title: String, val content: String) : MdElement()
    object HorizontalRule : MdElement()
}

data class MarkdownAnnotatedString(
    val annotatedString: AnnotatedString,
    val inlineContent: Map<String, InlineTextContent>
)

sealed class InlineSegment {
    data class Plain(val text: String) : InlineSegment()
    data class Link(val text: String, val url: String) : InlineSegment()
}

// ====================== COMPONENTS ======================

@Composable
fun MarkdownContent(
    resId: Int? = null,
    contentText: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val content = remember(resId, contentText) {
        if (contentText != null) contentText
        else if (resId != null) {
            try {
                context.resources.openRawResource(resId).bufferedReader().use { it.readText() }
            } catch (e: Exception) { "Error loading content" }
        } else ""
    }

    val elements = remember(content) { parseMarkdown(content) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        MarkdownBody(elements)
    }
}

@Composable
fun MarkdownBody(elements: List<MdElement>, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        elements.forEach { element ->
            RenderElement(element)
        }
    }
}

@Composable
fun MarkdownText(
    text: String,
    style: TextStyle = LocalTextStyle.current,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val hasLinks = remember(text) { text.contains(Regex("""\[[^\]]+]\([^)]+\)""")) }

    if (hasLinks) {
        val segments = remember(text) { splitTextAndLinks(text) }
        FlowRow(modifier = modifier) {
            segments.forEach { segment ->
                when (segment) {
                    is InlineSegment.Plain -> {
                        val result = remember(segment.text, style, colorScheme) {
                            parseInline(segment.text, context, style, colorScheme)
                        }
                        Text(
                            text = result.annotatedString,
                            inlineContent = result.inlineContent,
                            style = style
                        )
                    }
                    is InlineSegment.Link -> {
                        TextButton(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(segment.url)))
                                } catch (e: Exception) {
                                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                        .setPrimaryClip(ClipData.newPlainText("URL", segment.url))
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = segment.text,
                                style = style.copy(
                                    color = colorScheme.primary,
                                    textDecoration = TextDecoration.Underline
                                )
                            )
                        }
                    }
                }
            }
        }
    } else {
        val result = remember(text, style, colorScheme) { parseInline(text, context, style, colorScheme) }
        Text(
            text = result.annotatedString,
            inlineContent = result.inlineContent,
            style = style,
            modifier = modifier
        )
    }
}

@Composable
fun RenderElement(element: MdElement) {
    val context = LocalContext.current

    when (element) {
        is MdElement.HorizontalRule -> {
            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
        }

        is MdElement.Accordion -> {
            var expanded by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            stateDescription = if (expanded) "Expanded" else "Collapsed"
                        }
                        .clickable { expanded = !expanded }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = element.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null
                    )
                }
                if (expanded) {
                    Box(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                        val subElements = remember(element.content) { parseMarkdown(element.content) }
                        MarkdownBody(subElements)
                    }
                }
            }
        }

        is MdElement.Blockquote -> {
            Row(modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth()) {
                Box(modifier = Modifier.width(4.dp).height(IntrinsicSize.Min).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)).padding(vertical = 2.dp)) {
                    Spacer(modifier = Modifier.fillMaxHeight())
                }
                MarkdownText(
                    text = element.text,
                    style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant),
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
        }

        is MdElement.Heading -> {
            MarkdownText(
                text = element.text,
                style = when (element.level) {
                    1 -> MaterialTheme.typography.headlineLarge
                    2 -> MaterialTheme.typography.headlineMedium
                    3 -> MaterialTheme.typography.headlineSmall
                    4 -> MaterialTheme.typography.titleLarge
                    else -> MaterialTheme.typography.titleMedium
                }.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(vertical = 8.dp).semantics { heading() }
            )
        }

        is MdElement.Paragraph -> {
            MarkdownText(
                text = element.text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        is MdElement.ListItem -> {
            Row(modifier = Modifier.padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (element.isChecked != null) {
                    Checkbox(checked = element.isChecked, onCheckedChange = null, modifier = Modifier.size(24.dp).padding(end = 8.dp))
                } else {
                    Text(
                        text = if (element.ordered) "${element.index ?: ""}. " else "• ",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                MarkdownText(text = element.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
            }
        }

        is MdElement.CodeBlock -> {
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF1E1E1E)).padding(12.dp)) {
                if (element.language != null) {
                    Text(text = element.language.uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.Gray, modifier = Modifier.padding(bottom = 4.dp))
                }
                Text(text = element.code, fontFamily = FontFamily.Monospace, color = Color(0xFFD4D4D4), fontSize = 13.sp)
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    IconButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("code", element.code))
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy code", tint = Color.Gray, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        is MdElement.Link -> {
            Button(
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(element.url)))
                    } catch (e: Exception) {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("URL", element.url))
                    }
                },
                modifier = Modifier.padding(vertical = 4.dp),
                shape = RoundedCornerShape(8.dp)
            ) { Text(element.text) }
        }

        is MdElement.Image -> {
            Card(modifier = Modifier.padding(vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Image, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(text = "Image: ${element.alt}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        is MdElement.Table -> {
            Card(modifier = Modifier.padding(vertical = 8.dp).fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shape = RoundedCornerShape(4.dp)) {
                Column {
                    element.rows.forEachIndexed { rowIndex, row ->
                        val isHeader = rowIndex == 0
                        Row(modifier = Modifier.fillMaxWidth().background(if (isHeader) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)) {
                            row.forEach { cell ->
                                Box(modifier = Modifier.weight(1f).padding(8.dp)) {
                                    MarkdownText(text = cell, style = if (isHeader) MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        if (rowIndex < element.rows.size - 1) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

// ====================== PARSERS ======================

fun splitTextAndLinks(text: String): List<InlineSegment> {
    val segments = mutableListOf<InlineSegment>()
    val linkRegex = Regex("""\[([^\]]+)]\(([^)]+)\)""")
    var lastEnd = 0
    for (match in linkRegex.findAll(text)) {
        if (match.range.first > lastEnd) {
            segments.add(InlineSegment.Plain(text.substring(lastEnd, match.range.first)))
        }
        segments.add(InlineSegment.Link(match.groupValues[1], match.groupValues[2]))
        lastEnd = match.range.last + 1
    }
    if (lastEnd < text.length) {
        segments.add(InlineSegment.Plain(text.substring(lastEnd)))
    }
    return segments
}

fun parseMarkdown(text: String): List<MdElement> {
    val lines = text.lines()
    val result = mutableListOf<MdElement>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i].trim()
        when {
            line.startsWith("---") || line.startsWith("***") || line.startsWith("___") -> {
                if (line.all { it == '-' || it == '*' || it == '_' || it == ' ' }) result.add(MdElement.HorizontalRule)
                else result.add(MdElement.Paragraph(line))
            }
            line.startsWith("#") -> {
                val level = line.takeWhile { it == '#' }.length.coerceIn(1, 6)
                result.add(MdElement.Heading(level, line.drop(level).trim()))
            }
            line.startsWith("{(") -> {
                val titleEnd = line.indexOf(")(")
                if (titleEnd != -1) {
                    val title = line.substring(2, titleEnd)
                    var content = line.substring(titleEnd + 2)
                    if (content.endsWith(")}")) {
                        result.add(MdElement.Accordion(title, content.removeSuffix(")}").trim()))
                    } else {
                        val sb = StringBuilder().appendLine(content)
                        i++
                        while (i < lines.size) {
                            val nextLine = lines[i]
                            if (nextLine.trimEnd().endsWith(")}")) {
                                sb.append(nextLine.trimEnd().removeSuffix(")}").trim())
                                break
                            } else sb.appendLine(nextLine)
                            i++
                        }
                        result.add(MdElement.Accordion(title, sb.toString().trimEnd()))
                    }
                } else result.add(MdElement.Paragraph(line))
            }
            line.startsWith(">") -> {
                val content = StringBuilder()
                var j = i
                while (j < lines.size && (lines[j].trim().startsWith(">") || lines[j].trim().isBlank())) {
                    content.appendLine(lines[j].trim().removePrefix(">").trim())
                    j++
                }
                i = j - 1
                result.add(MdElement.Blockquote(content.toString().trim()))
            }
            line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ") -> {
                val content = line.drop(2)
                when {
                    content.startsWith("[ ] ") -> result.add(MdElement.ListItem(content.drop(4), false, null, isChecked = false))
                    content.startsWith("[x] ") || content.startsWith("[X] ") -> result.add(MdElement.ListItem(content.drop(4), false, null, isChecked = true))
                    else -> result.add(MdElement.ListItem(content, false, null))
                }
            }
            line.matches(Regex("""\d+\.\s.*""")) -> {
                result.add(MdElement.ListItem(line.substringAfter(". "), true, line.substringBefore(".").toIntOrNull()))
            }
            line.startsWith("```") -> {
                val language = line.drop(3).trim()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code.appendLine(lines[i])
                    i++
                }
                result.add(MdElement.CodeBlock(code.toString().trimEnd(), language.ifBlank { null }))
            }
            line.startsWith("![") -> {
                result.add(MdElement.Image(line.substringAfter("![").substringBefore("]"), line.substringAfter("(").substringBefore(")")))
            }
            line.startsWith("[") && line.contains("](") && line.endsWith(")") -> {
                result.add(MdElement.Link(line.substringAfter("[").substringBefore("]("), line.substringAfter("](").substringBeforeLast(")")))
            }
            line.startsWith("|") -> {
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    val cells = lines[i].trim().split("|").filter { it.isNotBlank() }.map { it.trim() }
                    if (cells.isNotEmpty() && !cells.all { it.all { c -> c == '-' || c == ':' } }) rows.add(cells)
                    i++
                }
                i--
                if (rows.isNotEmpty()) result.add(MdElement.Table(rows))
            }
            line.isNotBlank() -> result.add(MdElement.Paragraph(line))
        }
        i++
    }
    return result
}

fun parseInline(text: String, context: Context, style: TextStyle, colorScheme: ColorScheme): MarkdownAnnotatedString {
    val inlineContent = mutableMapOf<String, InlineTextContent>()
    val annotatedString = buildAnnotatedString {
        fun appendStyled(input: String) {
            var i = 0
            while (i < input.length) {
                when {
                    input.startsWith("**", i) || input.startsWith("__", i) -> {
                        val end = input.indexOf(input.substring(i, i+2), i + 2)
                        if (end != -1) {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendStyled(input.substring(i + 2, end)) }
                            i = end + 2; continue
                        }
                    }
                    input.startsWith("*", i) || input.startsWith("_", i) -> {
                        val end = input.indexOf(input.substring(i, i+1), i + 1)
                        if (end != -1) {
                            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendStyled(input.substring(i + 1, end)) }
                            i = end + 1; continue
                        }
                    }
                    input.startsWith("~~", i) -> {
                        val end = input.indexOf("~~", i + 2)
                        if (end != -1) {
                            withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { appendStyled(input.substring(i + 2, end)) }
                            i = end + 2; continue
                        }
                    }
                    input.startsWith("`", i) -> {
                        val end = input.indexOf("`", i + 1)
                        if (end != -1) {
                            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color.LightGray.copy(alpha = 0.2f), color = Color.Red.copy(alpha = 0.8f))) {
                                append(input.substring(i + 1, end))
                            }
                            i = end + 1; continue
                        }
                    }
                    input.startsWith("[", i) -> {
                        val linkEnd = input.indexOf("]", i + 1)
                        if (linkEnd != -1 && input.startsWith("(", linkEnd + 1)) {
                            val urlEnd = input.indexOf(")", linkEnd + 2)
                            if (urlEnd != -1) {
                                val linkText = input.substring(i + 1, linkEnd)
                                val url = input.substring(linkEnd + 2, urlEnd)
                                val id = "link_${url.hashCode()}_${i}"
                                appendInlineContent(id, alternateText = linkText)
                                inlineContent[id] = InlineTextContent(
                                    Placeholder(width = (linkText.length + 2).em * 0.55f, height = 1.4.em, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)
                                ) {
                                    Button(
                                        onClick = {
                                            try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                            catch (e: Exception) { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("URL", url)) }
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(26.dp),
                                        shape = RoundedCornerShape(6.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = colorScheme.primary, contentColor = colorScheme.onPrimary)
                                    ) {
                                        Text(text = linkText, fontSize = (style.fontSize.value * 0.8).sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                                i = urlEnd + 1; continue
                            }
                        }
                    }
                }
                append(input[i]); i++
            }
        }
        appendStyled(text)
    }
    return MarkdownAnnotatedString(annotatedString, inlineContent)
}
