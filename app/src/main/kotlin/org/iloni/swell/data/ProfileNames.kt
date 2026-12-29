package org.iloni.swell.data

import org.iloni.swell.dsp.ProcessingSettings

private val number = Regex(" \\([0-9]{1,6}\\)$")

/** "Car", "Car (2)", "Car (3)" and so on, each short enough to be valid. */
internal fun numberedNames(name: String): Sequence<String> =
    sequence {
        yield(name)
        val base = name.replace(number, "")
        for (n in 2..Int.MAX_VALUE) {
            val suffix = " ($n)"
            var start = base.take(Profile.MAX_NAME_LENGTH - suffix.length)
            if (start.last().isHighSurrogate()) start = start.dropLast(1)
            yield(start.trimEnd() + suffix)
        }
    }

/**
 * What each of these profiles is called here once it is imported. [mine] has the settings of the user's own by name, or null
 * for one that cannot be read. Unless the user lets an import [replace] them, a name that is taken gets a number. A copy
 * that an earlier import has made is used again, rather than made twice.
 */
internal fun importedNames(
    profiles: List<BackupProfile>,
    mine: Map<String, ProcessingSettings?>,
    replace: Boolean,
): Map<String, String> {
    val inBackup = profiles.mapTo(mutableSetOf()) { it.name }
    val given = mutableSetOf<String>()
    return profiles.associate { (name, settings) ->
        val here =
            numberedNames(name)
                .filter { it == name || (it !in inBackup && it !in given) }
                .first { replace || it !in mine || mine[it] == settings }
        given += here
        name to here
    }
}
