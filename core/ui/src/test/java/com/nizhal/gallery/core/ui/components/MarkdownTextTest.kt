package com.nizhal.gallery.core.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTextTest {

    @Test
    fun parseMarkdownBlocks_handlesHeadingsBulletsRulesAndParagraphs() {
        val sample = """
            ## [1.5.0] - 2026-12-25

            ### Added
            - **Encrypted OCR:** Stores `ocr_indexed_text.encryptedText` securely.
              - Nested bullet item
            1. First step

            ---
            Plain summary line.
        """.trimIndent()

        val blocks = parseMarkdownBlocks(sample)
        assertEquals(
            listOf(
                MarkdownBlock(kind = MarkdownBlockKind.HEADING, level = 2, text = "[1.5.0] - 2026-12-25"),
                MarkdownBlock(kind = MarkdownBlockKind.HEADING, level = 3, text = "Added"),
                MarkdownBlock(
                    kind = MarkdownBlockKind.BULLET,
                    indentLevel = 0,
                    text = "**Encrypted OCR:** Stores `ocr_indexed_text.encryptedText` securely."
                ),
                MarkdownBlock(kind = MarkdownBlockKind.BULLET, indentLevel = 1, text = "Nested bullet item"),
                MarkdownBlock(kind = MarkdownBlockKind.NUMBERED, indentLevel = 0, number = "1.", text = "First step"),
                MarkdownBlock(kind = MarkdownBlockKind.RULE),
                MarkdownBlock(kind = MarkdownBlockKind.PARAGRAPH, text = "Plain summary line.")
            ),
            blocks
        )
    }

    @Test
    fun parseInlineMarkdown_stylesBoldItalicCodeAndLinksWithoutRawMarkers() {
        val rendered = parseInlineMarkdown(
            text = "**Bold text**, *italic*, _word_, `ocr_indexed_text`, and [Nizhal](https://github.com/sureshsoudararajan/Nizhal).",
            codeBackground = Color.LightGray,
            linkColor = Color.Blue
        )

        val plain = rendered.text
        assertEquals("Bold text, italic, word, ocr_indexed_text, and Nizhal.", plain)
        assertFalse(plain.contains("**"))
        assertFalse(plain.contains("`"))
        assertFalse(plain.contains("[Nizhal]"))

        assertTrue(
            rendered.spanStyles.any {
                it.item.fontWeight == FontWeight.SemiBold && plain.substring(it.start, it.end) == "Bold text"
            }
        )
        assertTrue(rendered.spanStyles.any { it.item.fontStyle == FontStyle.Italic && plain.substring(it.start, it.end) == "italic" })
        assertTrue(rendered.spanStyles.any { it.item.fontStyle == FontStyle.Italic && plain.substring(it.start, it.end) == "word" })
        assertTrue(
            rendered.spanStyles.any {
                it.item.fontFamily == FontFamily.Monospace && plain.substring(it.start, it.end) == "ocr_indexed_text"
            }
        )
        assertTrue(rendered.spanStyles.any { it.item.color == Color.Blue && plain.substring(it.start, it.end) == "Nizhal" })
    }

    @Test
    fun parseInlineMarkdown_preservesUnderscoresInsideIdentifiers() {
        val rendered = parseInlineMarkdown(
            text = "Keep MEDIA_TYPE_VIDEO and MIGRATION_3_4 untouched.",
            codeBackground = Color.LightGray,
            linkColor = Color.Blue
        )

        assertEquals("Keep MEDIA_TYPE_VIDEO and MIGRATION_3_4 untouched.", rendered.text)
        assertTrue(rendered.spanStyles.isEmpty())
    }
}
