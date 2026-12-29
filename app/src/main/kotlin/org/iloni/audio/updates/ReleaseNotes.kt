package org.iloni.audio.updates

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * What a release changes, as plain text. Notes are untrusted: the changelog that `scripts/release.py` writes is read line by
 * line, everything else in them is left out, and nothing in them can be tapped or run.
 */
@Serializable
data class ReleaseNotes(
    val sections: List<Section> = emptyList(),
    /** How many changes are not in [sections], as there are too many. */
    val more: Int = 0,
) {
    @Serializable
    data class Section(
        val title: String,
        val changes: List<Change>,
    )

    @Serializable
    data class Change(
        /** The part of the app it is about, if the notes say so. */
        val scope: String?,
        val text: String,
    )

    companion object {
        const val MAX_CHANGES = 10
        private const val MAX_CHARS = 64 * 1024
        private const val MAX_LINE = 600
        private const val MAX_TITLE = 60
        private const val MAX_TEXT = 200

        private val json = Json { ignoreUnknownKeys = true }

        /** A link to the pull request or commit, at the end of a change. */
        private val REFERENCE = Regex("""\s*\(\[[^\]]*]\([^)]*\)\)\s*$""")
        private val SCOPE = Regex("""\*\*((?:\\.|[^*\\])+):\*\*\s+(.+)""")

        /** An escaped character, a code span, a link, bold text or an entity. */
        private val INLINE =
            Regex("""\\([\\\[\]*_~`<>&])|`([^`]*)`|\[((?:\\.|[^\]\\])*)]\([^)]*\)|\*\*|__|&(lt|gt|amp);""")

        /** Characters that would reorder or hide the text around them. */
        private val INVISIBLE = Regex("""[\p{Cc}\u200B\u200E\u200F\u202A-\u202E\u2060-\u2069\uFEFF]""")

        /** Reads GitHub's answer about one release. */
        fun ofAnswer(text: String): ReleaseNotes =
            try {
                parse(json.decodeFromString<ReleaseDto>(text).body.orEmpty())
            } catch (e: SerializationException) {
                throw UpdateException(UpdateProblem.BadRelease, "Malformed answer about a release", e)
            }

        fun parse(markdown: String): ReleaseNotes {
            val sections = mutableListOf<Pair<String, MutableList<Change>>>()
            var count = 0
            var isFolded = false
            for (line in markdown.take(MAX_CHARS).lineSequence().map { it.take(MAX_LINE).trimEnd() }) {
                when {
                    // Other changes, which nobody notices in the app.
                    line.startsWith("<details") -> {
                        isFolded = true
                    }

                    line.startsWith("</details") -> {
                        isFolded = false
                    }

                    isFolded -> {
                        continue
                    }

                    line.startsWith("### ") -> {
                        sections += plain(line.drop(4), MAX_TITLE) to mutableListOf()
                    }

                    // Details of the release, such as its checksum.
                    line.startsWith("## ") || line.startsWith("# ") -> {
                        break
                    }

                    line.startsWith("- ") && sections.isNotEmpty() -> {
                        val change = change(line.drop(2)) ?: continue
                        if (count++ < MAX_CHANGES) sections.last().second += change
                    }
                }
            }
            return ReleaseNotes(
                sections.filter { it.second.isNotEmpty() }.map { (title, changes) -> Section(title, changes) },
                more = maxOf(count - MAX_CHANGES, 0),
            )
        }

        private fun change(line: String): Change? {
            val bare = line.replace(REFERENCE, "")
            val scoped = SCOPE.matchEntire(bare)
            val scope = scoped?.let { plain(it.groupValues[1], MAX_TITLE) }?.ifEmpty { null }
            val text = plain(scoped?.groupValues?.get(2) ?: bare, MAX_TEXT)
            return if (text.isEmpty()) null else Change(scope, text.replaceFirstChar(Char::uppercaseChar))
        }

        private fun plain(
            markdown: String,
            max: Int,
        ): String {
            val text = unmarked(markdown).replace(INVISIBLE, "").trim()
            return if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
        }

        private fun unmarked(markdown: String): String =
            INLINE.replace(markdown) { match ->
                val (escaped, code, link, entity) = match.destructured
                when {
                    escaped.isNotEmpty() -> escaped
                    code.isNotEmpty() -> code
                    link.isNotEmpty() -> unmarked(link)
                    entity == "lt" -> "<"
                    entity == "gt" -> ">"
                    entity == "amp" -> "&"
                    else -> ""
                }
            }
    }
}

@Serializable
private data class ReleaseDto(
    val body: String? = null,
)
