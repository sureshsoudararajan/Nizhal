package com.nizhal.gallery.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal enum class MarkdownBlockKind {
    HEADING,
    BULLET,
    NUMBERED,
    PARAGRAPH,
    RULE
}

internal data class MarkdownBlock(
    val kind: MarkdownBlockKind,
    val text: String = "",
    val level: Int = 0,
    val indentLevel: Int = 0,
    val number: String = ""
)

private val HEADING_REGEX = Regex("""^(#{1,6})\s+(.*)$""")
private val BULLET_REGEX = Regex("""^(\s*)[-*+]\s+(.*)$""")
private val NUMBERED_REGEX = Regex("""^(\s*)(\d+\.)\s+(.*)$""")
private val RULE_REGEX = Regex("""^(?:-\s*){3,}$|^(?:\*\s*){3,}$|^(?:_\s*){3,}$""")
private val INLINE_LINK_REGEX = Regex("""\[([^]]+)]\((https?://[^)\s]+)\)""")

internal fun parseMarkdownBlocks(markdown: String): List<MarkdownBlock> {
    val lines = markdown.replace("\r\n", "\n").lines()
    val blocks = mutableListOf<MarkdownBlock>()
    val paragraphLines = mutableListOf<String>()
    var inCodeFence = false

    fun flushParagraph() {
        if (paragraphLines.isNotEmpty()) {
            blocks.add(MarkdownBlock(kind = MarkdownBlockKind.PARAGRAPH, text = paragraphLines.joinToString(" ")))
            paragraphLines.clear()
        }
    }

    for (rawLine in lines) {
        val trimmedEnd = rawLine.trimEnd()
        val trimmed = trimmedEnd.trim()
        if (trimmed.startsWith("```")) {
            flushParagraph()
            inCodeFence = !inCodeFence
            continue
        }
        if (inCodeFence) {
            if (trimmed.isNotEmpty()) {
                blocks.add(MarkdownBlock(kind = MarkdownBlockKind.PARAGRAPH, text = "`$trimmed`"))
            }
            continue
        }
        if (trimmed.isEmpty()) {
            flushParagraph()
            continue
        }
        if (RULE_REGEX.matches(trimmed)) {
            flushParagraph()
            blocks.add(MarkdownBlock(kind = MarkdownBlockKind.RULE))
            continue
        }
        val heading = HEADING_REGEX.matchEntire(trimmed)
        if (heading != null) {
            flushParagraph()
            blocks.add(
                MarkdownBlock(
                    kind = MarkdownBlockKind.HEADING,
                    level = heading.groupValues[1].length,
                    text = heading.groupValues[2].trim()
                )
            )
            continue
        }
        val bullet = BULLET_REGEX.matchEntire(trimmedEnd)
        if (bullet != null) {
            flushParagraph()
            val indent = (bullet.groupValues[1].length / 2).coerceAtMost(3)
            blocks.add(
                MarkdownBlock(
                    kind = MarkdownBlockKind.BULLET,
                    indentLevel = indent,
                    text = bullet.groupValues[2].trim()
                )
            )
            continue
        }
        val numbered = NUMBERED_REGEX.matchEntire(trimmedEnd)
        if (numbered != null) {
            flushParagraph()
            val indent = (numbered.groupValues[1].length / 2).coerceAtMost(3)
            blocks.add(
                MarkdownBlock(
                    kind = MarkdownBlockKind.NUMBERED,
                    indentLevel = indent,
                    number = numbered.groupValues[2],
                    text = numbered.groupValues[3].trim()
                )
            )
            continue
        }
        paragraphLines.add(trimmed)
    }
    flushParagraph()
    return blocks
}

internal fun parseInlineMarkdown(text: String, codeBackground: Color, linkColor: Color): AnnotatedString = buildAnnotatedString {
    appendInlineSegment(text = text, codeBackground = codeBackground, linkColor = linkColor)
}

private fun AnnotatedString.Builder.appendInlineSegment(text: String, codeBackground: Color, linkColor: Color) {
    var i = 0
    val len = text.length
    while (i < len) {
        if (text[i] == '`') {
            val end = text.indexOf('`', startIndex = i + 1)
            if (end > i + 1) {
                val startOffset = length
                append(text.substring(i + 1, end))
                addStyle(
                    style = SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground),
                    start = startOffset,
                    end = length
                )
                i = end + 1
                continue
            }
        }
        if (text[i] == '[') {
            val linkMatch = INLINE_LINK_REGEX.matchAt(text, i)
            if (linkMatch != null) {
                val startOffset = length
                append(linkMatch.groupValues[1])
                addStyle(
                    style = SpanStyle(color = linkColor, fontWeight = FontWeight.Medium),
                    start = startOffset,
                    end = length
                )
                i = linkMatch.range.last + 1
                continue
            }
        }
        if (text.startsWith("**", i) || text.startsWith("__", i)) {
            val marker = text.substring(i, i + 2)
            val end = text.indexOf(marker, startIndex = i + 2)
            if (end > i + 2) {
                val startOffset = length
                appendInlineSegment(text.substring(i + 2, end), codeBackground, linkColor)
                addStyle(
                    style = SpanStyle(fontWeight = FontWeight.SemiBold),
                    start = startOffset,
                    end = length
                )
                i = end + 2
                continue
            }
        }
        val canOpenStarItalic = text[i] == '*' && i + 1 < len && text[i + 1] != ' '
        if (canOpenStarItalic) {
            val end = text.indexOf('*', startIndex = i + 1)
            if (end > i + 1 && text[end - 1] != ' ') {
                val startOffset = length
                appendInlineSegment(text.substring(i + 1, end), codeBackground, linkColor)
                addStyle(
                    style = SpanStyle(fontStyle = FontStyle.Italic),
                    start = startOffset,
                    end = length
                )
                i = end + 1
                continue
            }
        }
        val canOpenUnderscore = text[i] == '_' && isWordBoundaryBefore(text, i)
        val hasFollowingNonSpace = i + 1 < len && text[i + 1] != ' '
        if (canOpenUnderscore && hasFollowingNonSpace) {
            val end = findClosingUnderscore(text, i + 1)
            if (end > i + 1) {
                val startOffset = length
                appendInlineSegment(text.substring(i + 1, end), codeBackground, linkColor)
                addStyle(
                    style = SpanStyle(fontStyle = FontStyle.Italic),
                    start = startOffset,
                    end = length
                )
                i = end + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}

private fun isWordBoundaryBefore(text: String, index: Int): Boolean = index == 0 || !text[index - 1].isLetterOrDigit()

private fun findClosingUnderscore(text: String, startIndex: Int): Int {
    var pos = text.indexOf('_', startIndex)
    while (pos != -1) {
        val charBefore = text[pos - 1]
        val atWordEnd = pos + 1 >= text.length || !text[pos + 1].isLetterOrDigit()
        if (charBefore != ' ' && atWordEnd) {
            return pos
        }
        pos = text.indexOf('_', pos + 1)
    }
    return -1
}

@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    bodyStyle: TextStyle = MaterialTheme.typography.bodySmall,
    bodyColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    headingColor: Color = MaterialTheme.colorScheme.onSurface,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val codeBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        blocks.forEachIndexed { index, block ->
            when (block.kind) {
                MarkdownBlockKind.HEADING -> {
                    if (index > 0) Spacer(Modifier.height(4.dp))
                    val style = if (block.level <= 2) {
                        MaterialTheme.typography.titleSmall
                    } else {
                        MaterialTheme.typography.labelLarge
                    }
                    val color = if (block.level <= 2) accentColor else headingColor
                    Text(
                        text = parseInlineMarkdown(block.text, codeBackground, accentColor),
                        style = style.copy(fontWeight = FontWeight.SemiBold),
                        color = color
                    )
                }
                MarkdownBlockKind.BULLET -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indentLevel * 12).dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = if (block.indentLevel == 0) "• " else "◦ ",
                            style = bodyStyle,
                            color = bodyColor
                        )
                        Text(
                            text = parseInlineMarkdown(block.text, codeBackground, accentColor),
                            style = bodyStyle,
                            color = bodyColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                MarkdownBlockKind.NUMBERED -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (block.indentLevel * 12).dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "${block.number} ",
                            style = bodyStyle,
                            color = bodyColor
                        )
                        Text(
                            text = parseInlineMarkdown(block.text, codeBackground, accentColor),
                            style = bodyStyle,
                            color = bodyColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                MarkdownBlockKind.PARAGRAPH -> {
                    Text(
                        text = parseInlineMarkdown(block.text, codeBackground, accentColor),
                        style = bodyStyle,
                        color = bodyColor
                    )
                }
                MarkdownBlockKind.RULE -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                }
            }
        }
    }
}
