package org.iloni.swell.autoeq

import java.text.Normalizer

/**
 * Turns what someone types into a query for the catalog's full-text index.
 *
 * tools/autoeq-sync indexes a name from the start of each of its parts to its end, without spaces and punctuation:
 * "Sony WF-1000XM4" as sonywf1000xm4, wf1000xm4, 1000xm4, xm4 and 4. A typed word then matches as the start of one
 * of these, however either side is spaced. [fold] and [MAX_LENGTH] must do the same as `fold` and `MAX_TERM` there.
 */
internal object SearchTerms {
    const val MAX_LENGTH = 24

    /** More than any name has. SQLite refuses a query of some thousand words, such as a document pasted by mistake. */
    private const val MAX_WORDS = 32

    private val whitespace = Regex("\\s+")
    private val marks = Regex("\\p{Mn}+")

    /** The query that finds entries with all words of [text], or null if it has no letter or digit. */
    fun match(text: String): String? =
        text
            .split(whitespace)
            .map { word -> fold(word).filter(Char::isLetterOrDigit).take(MAX_LENGTH) }
            .filter(String::isNotEmpty)
            .distinct()
            .take(MAX_WORDS)
            // Letters and digits only, so nothing typed is taken for the index's own syntax. Those words of it
            // that have none (AND, OR, NOT, NEAR) are upper case.
            .joinToString(" ") { "$it*" }
            .ifEmpty { null }

    fun fold(text: String): String =
        Normalizer
            .normalize(text, Normalizer.Form.NFKD)
            .replace(marks, "")
            .lowercase()
            // The one letter in the catalog that does not decompose.
            .replace('ø', 'o')
}
