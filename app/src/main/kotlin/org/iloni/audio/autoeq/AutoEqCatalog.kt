package org.iloni.audio.autoeq

import java.time.LocalDate

/** How a headphone is worn. The names are those in the catalog's database. */
enum class HeadphoneType { OVER_EAR, IN_EAR, EARBUD }

/** One measurement of a headphone in the catalog. */
data class AutoEqEntry(
    /** Only for [AutoEqCatalog.curve]: another version of the catalog can give the entry another one. */
    val id: Long,
    val name: String,
    /** Who measured it, such as "oratory1990". */
    val source: String,
    /** What it was measured on, where the source has used more than one, such as "GRAS 43AG-7". */
    val rig: String?,
    val type: HeadphoneType,
    /** AutoEq's pick of all measurements of this headphone. Each headphone has exactly one. */
    val recommended: Boolean,
)

/** A source with one of its rigs, and how many curves the catalog has from them. */
data class AutoEqSource(
    val name: String,
    val rig: String?,
    val curves: Int,
)

/** Where the catalog comes from, for its attribution. */
data class AutoEqSnapshot(
    val commit: String,
    val date: LocalDate,
)

/** Narrows a search down. What is null does not matter. */
data class AutoEqFilter(
    val type: HeadphoneType? = null,
    val source: String? = null,
    val rig: RigFilter? = null,
)

/** Only measurements on the rig with this [name], or, if that is null, those whose source does not name one. */
data class RigFilter(
    val name: String?,
)

/** The bundled AutoEq results. It is offline and read-only. */
interface AutoEqCatalog {
    /**
     * The entries that match every word of [query], or all of them if it is blank. A word can be the start of any
     * part of the headphone's name, source, rig or type, however it is spaced: "xm4", "hd600" and "gras" all work.
     * Recommended measurements come first, by name, and then the others. Before both come the headphones whose name alone
     * has every word: for "momentum 4", one that has the 4 only in "GRAS 43AG-7" is not what was meant.
     */
    suspend fun search(
        query: String,
        filter: AutoEqFilter = AutoEqFilter(),
        limit: Int = 100,
    ): List<AutoEqEntry>

    suspend fun sources(): List<AutoEqSource>

    /** The curve of the entry with this [id], or null if there is none. */
    suspend fun curve(id: Long): AutoEqCurve?

    suspend fun snapshot(): AutoEqSnapshot
}
