package com.makeout.app.feature.legal

/**
 * The legal pages are authored once, as HTML, and rendered in-app.
 *
 * Compose has no stable HTML renderer in this version, and the documents only use
 * a handful of block tags, so this converts exactly that subset: `h2`, `p` and
 * `li`. Inline markup (bold, links, the "pending value" span) is reduced to its
 * text. Anything else in the file is ignored rather than dumped on screen.
 */
sealed interface LegalBlock {
    data class Heading(val text: String) : LegalBlock
    data class Paragraph(val text: String) : LegalBlock
    data class Bullet(val text: String) : LegalBlock
}

private val BLOCK = Regex("(?s)<(h2|p|li)[^>]*>(.*?)</\\1>")
private val TAGS = Regex("<[^>]+>")
private val WHITESPACE = Regex("\\s+")

private val ENTITIES = listOf(
    "&nbsp;" to " ",
    "&quot;" to "\"",
    "&#39;" to "'",
    "&apos;" to "'",
    "&lt;" to "<",
    "&gt;" to ">",
    "&mdash;" to "—",
    "&rsquo;" to "’",
    // Ampersand last, so a decoded "&amp;lt;" is not turned into a tag.
    "&amp;" to "&",
)

/** Converts the document body into ordered, renderable blocks. */
fun parseLegalHtml(html: String): List<LegalBlock> =
    BLOCK.findAll(html).mapNotNull { match ->
        val tag = match.groupValues[1].lowercase()
        val text = inlineText(match.groupValues[2])
        if (text.isBlank()) {
            null
        } else {
            when (tag) {
                "h2" -> LegalBlock.Heading(text)
                "li" -> LegalBlock.Bullet(text)
                else -> LegalBlock.Paragraph(text)
            }
        }
    }.toList()

internal fun inlineText(raw: String): String {
    var text = TAGS.replace(raw, "")
    ENTITIES.forEach { (entity, replacement) -> text = text.replace(entity, replacement) }
    return WHITESPACE.replace(text, " ").trim()
}
