package com.photolens.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.io.InputStream

// ====================== MAIN ======================

@Composable
fun MarkdownContent(
    resId: Int,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val content = remember(resId) {
        try {
            val inputStream: InputStream = context.resources.openRawResource(resId)
            inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            "Error loading content"
        }
    }

    val elements = remember(content) { parseMarkdown(content) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        elements.forEach { element ->
            RenderElement(element)
        }
    }
}

// ====================== MODEL ======================

sealed class MdElement {
    data class Heading(val level: Int, val text: String) : MdElement()
    data class Paragraph(val text: String) : MdElement()
    data class ListItem(val text: String, val ordered: Boolean, val index: Int?) : MdElement()
    data class CodeBlock(val code: String) : MdElement()
    data class Link(val text: String, val url: String) : MdElement()
    data class Image(val alt: String, val url: String) : MdElement()
    data class Table(val rows: List<List<String>>) : MdElement()
}

// ====================== PARSER ======================

fun parseMarkdown(text: String): List<MdElement> {
    val lines = text.lines()
    val result = mutableListOf<MdElement>()

    var i = 0
    while (i < lines.size) {
        val line = lines[i]

        when {
            line.startsWith("---") -> {
                // Ignore separators
            }

            line.startsWith("#") -> {
                val level = line.takeWhile { it == '#' }.length.coerceIn(1, 6)
                val content = line.drop(level).trim()
                result.add(MdElement.Heading(level, content))
            }

            line.startsWith("- ") -> {
                result.add(MdElement.ListItem(line.drop(2), false, null))
            }

            line.matches(Regex("""\d+\.\s.*""")) -> {
                val index = line.substringBefore(".").toIntOrNull()
                val textItem = line.substringAfter(". ")
                result.add(MdElement.ListItem(textItem, true, index))
            }

            line.startsWith("```") -> {
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].startsWith("```")) {
                    code.appendLine(lines[i])
                    i++
                }
                result.add(MdElement.CodeBlock(code.toString()))
            }

            line.startsWith("![") -> {
                val alt = line.substringAfter("![").substringBefore("]")
                val url = line.substringAfter("(").substringBefore(")")
                result.add(MdElement.Image(alt, url))
            }

            line.contains("[") && line.contains("](") -> {
                val textPart = line.substringAfter("[").substringBefore("]")
                val url = line.substringAfter("(").substringBefore(")")
                result.add(MdElement.Link(textPart, url))
            }

            line.contains("|") -> {
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].contains("|")) {
                    rows.add(lines[i].split("|").map { it.trim() })
                    i++
                }
                i--
                result.add(MdElement.Table(rows))
            }

            line.isNotBlank() -> {
                result.add(MdElement.Paragraph(line))
            }
        }

        i++
    }

    return result
}

// ====================== RENDER ======================

@Composable
fun RenderElement(element: MdElement) {
    val context = LocalContext.current

    when (element) {

        is MdElement.Heading -> {
            Text(
                text = element.text,
                style = when (element.level) {
                    1 -> MaterialTheme.typography.headlineLarge
                    2 -> MaterialTheme.typography.headlineMedium
                    3 -> MaterialTheme.typography.headlineSmall
                    else -> MaterialTheme.typography.titleMedium
                },
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .semantics { heading() }
            )
        }

        is MdElement.Paragraph -> {
            Text(
                text = parseInline(element.text),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        is MdElement.ListItem -> {
            Text(
                text = if (element.ordered)
                    "${element.index ?: ""}. ${element.text}"
                else
                    "• ${element.text}",
                modifier = Modifier.padding(start = 8.dp, bottom = 4.dp)
            )
        }

        is MdElement.CodeBlock -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF222222))
                    .padding(8.dp)
            ) {
                Text(
                    text = element.code,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White
                )

                Spacer(Modifier.height(6.dp))

                Button(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("code", element.code))
                }) {
                    Text("Copy Code")
                }
            }
        }

        is MdElement.Link -> {
            val annotated = buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline
                    )
                ) {
                    append(element.text)
                }
            }

            Text(
                text = annotated,
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .semantics {
                        role = Role.Button
                    }
                    .clickable {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(element.url))
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            // ignore
                        }
                    }
            )
        }

        is MdElement.Image -> {
            Text(
                text = "Image: ${element.alt}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }

        is MdElement.Table -> {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                element.rows.forEach { row ->
                    Row {
                        row.forEach { cell ->
                            Text(
                                text = cell,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ====================== INLINE PARSER ======================

fun parseInline(text: String): AnnotatedString {
    return buildAnnotatedString {
        append(text)
    }
}