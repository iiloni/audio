package org.iloni.swell.ui.profiles

import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.ProfileLibrary
import org.iloni.swell.routing.Connection
import org.iloni.swell.routing.DetectedOutput

/** Bypass and then every profile, with the current [output]. */
fun ProfileLibrary.toSwitcherState(
    bypassName: String,
    output: DetectedOutput?,
    outputName: String?,
    isAutoSwitchOn: Boolean,
    canReadBluetooth: Boolean,
): ProfileSwitcherState {
    // What cannot be read acts like Bypass, so that is what is shown.
    val shown = if (profile(activeId) == null) ProfileId.BYPASS else activeId
    val connection = output?.connection
    val isRecognized = connection != null && boundTo(connection) != null
    return ProfileSwitcherState(
        profiles =
            listOf(ProfileItem(ProfileId.BYPASS.itemId, bypassName)) +
                profiles.map { ProfileItem(it.id.itemId, it.name) },
        activeProfileId = shown.itemId,
        output =
            output?.let {
                OutputItem(it.key, outputName.orEmpty(), it.itemKind, isRecognized, canBind = connection != null)
            },
        isAutoSwitchOn = isAutoSwitchOn,
        hint = output?.hint(isRecognized, canReadBluetooth)?.takeIf { isAutoSwitchOn },
    )
}

private val DetectedOutput.itemKind: OutputKind
    get() =
        when (this) {
            is DetectedOutput.UnknownCar -> {
                OutputKind.AndroidAuto
            }

            DetectedOutput.UnknownBluetooth -> {
                OutputKind.Bluetooth
            }

            DetectedOutput.Other -> {
                OutputKind.Other
            }

            is DetectedOutput.Known -> {
                when (connection) {
                    is Connection.AndroidAuto -> OutputKind.AndroidAuto
                    is Connection.Bluetooth -> OutputKind.Bluetooth
                    Connection.Wired -> OutputKind.Wired
                    Connection.Speaker -> OutputKind.Speaker
                }
            }
        }

/** Headphones ask only until they are bound: their name is enough for that, and nobody wants to be asked again. */
private fun DetectedOutput.hint(
    isRecognized: Boolean,
    canReadBluetooth: Boolean,
): OutputHint? =
    when {
        this is DetectedOutput.UnknownCar -> {
            if (canReadBluetooth) OutputHint.CarNotFound else OutputHint.CarNeedsPermission
        }

        canReadBluetooth || isRecognized -> {
            null
        }

        this == DetectedOutput.UnknownBluetooth || connection is Connection.Bluetooth -> {
            OutputHint.KnownByNameOnly
        }

        else -> {
            null
        }
    }

/** The reverse of a [ProfileItem.id] from [toSwitcherState]. */
fun profileIdOf(itemId: String) = ProfileId(itemId.toLong())

private val ProfileId.itemId get() = value.toString()
