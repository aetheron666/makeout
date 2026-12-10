package com.makeout.app.feature.legal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The legal documents are rendered from their HTML source, so the small parser
 * has to keep structure and drop markup — including the stylesheet, which must
 * never appear as body text.
 */
class LegalTextTest {

    @Test
    fun `headings paragraphs and bullets keep their order and kind`() {
        val blocks = parseLegalHtml(
            """
            <h2>1. Who we are</h2>
            <p>MakeOut is operated by the operator.</p>
            <ul><li>First point</li><li>Second point</li></ul>
            """.trimIndent(),
        )

        assertEquals(4, blocks.size)
        assertEquals(LegalBlock.Heading("1. Who we are"), blocks[0])
        assertEquals(LegalBlock.Paragraph("MakeOut is operated by the operator."), blocks[1])
        assertEquals(LegalBlock.Bullet("First point"), blocks[2])
        assertEquals(LegalBlock.Bullet("Second point"), blocks[3])
    }

    @Test
    fun `inline markup is reduced to text`() {
        val blocks = parseLegalHtml(
            "<p>You can ask for <strong>a copy</strong> of your data and <span class=\"pending\">review</span> it.</p>",
        )

        assertEquals(
            LegalBlock.Paragraph("You can ask for a copy of your data and review it."),
            blocks.single(),
        )
    }

    @Test
    fun `entities are decoded without producing fake tags`() {
        val blocks = parseLegalHtml("<p>Terms &amp; Conditions &lt;3</p>")

        assertEquals(LegalBlock.Paragraph("Terms & Conditions <3"), blocks.single())
    }

    @Test
    fun `a stylesheet never becomes body text`() {
        val blocks = parseLegalHtml(
            """
            <style>body { color: #161616; }</style>
            <h1>Privacy Policy</h1>
            <p>Real content.</p>
            """.trimIndent(),
        )

        assertEquals(listOf(LegalBlock.Paragraph("Real content.")), blocks)
        assertTrue(blocks.none { it.toString().contains("color") })
    }

    @Test
    fun `empty paragraphs are dropped`() {
        assertTrue(parseLegalHtml("<p>   </p><p></p>").isEmpty())
    }
}
