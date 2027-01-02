package org.iloni.swell.dsp

/** Whether [name] can be stored and shown as it is: some text of at most [maxLength], without space around it. */
fun isPlainName(
    name: String,
    maxLength: Int,
): Boolean =
    name.isNotBlank() &&
        name == name.trim() &&
        name.length <= maxLength &&
        name.none(Char::isISOControl) &&
        // Half an emoji would be stored as something else.
        name == name.encodeToByteArray().decodeToString()
