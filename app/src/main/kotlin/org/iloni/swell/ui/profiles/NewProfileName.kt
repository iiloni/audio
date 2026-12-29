package org.iloni.swell.ui.profiles

import android.content.Context
import org.iloni.swell.data.Profile
import org.iloni.swell.data.name
import org.iloni.swell.routing.Connection
import org.iloni.swell.routing.kindLabel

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
