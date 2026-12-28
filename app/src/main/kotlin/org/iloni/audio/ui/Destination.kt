package org.iloni.audio.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.iloni.audio.R

/** The places in the navigation bar and rail, in their order. The app starts at the first. */
enum class Destination(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
) {
    Tune(R.string.destination_tune, R.drawable.ic_tune),
    Profiles(R.string.destination_profiles, R.drawable.ic_profiles),
    Settings(R.string.destination_settings, R.drawable.ic_settings),
}
