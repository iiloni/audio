package org.iloni.audio.ui.profiles

import android.content.Context
import org.iloni.audio.data.Profile
import org.iloni.audio.data.name
import org.iloni.audio.routing.Connection
import org.iloni.audio.routing.kindLabel

/** What a profile that is made for this connection is called: like the device, or like the kind of output. */
fun Connection.newProfileName(context: Context): String {
    val name =
        name
            .orEmpty()
            .filterNot(Char::isISOControl)
            .trim()
            .take(Profile.MAX_NAME_LENGTH)
            // Not half an emoji.
            .dropLastWhile(Char::isHighSurrogate)
            .trim()
    return name.takeIf(Profile::isValidName) ?: kindLabel(context)
}
