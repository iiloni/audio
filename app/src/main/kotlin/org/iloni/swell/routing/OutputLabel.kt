package org.iloni.swell.routing

import android.content.Context
import org.iloni.swell.R

/** What the user calls it: the name of the headphones or the car, or else the kind of output. */
fun DetectedOutput.label(context: Context): String =
    when (this) {
        is DetectedOutput.Known -> connection.label(context)
        is DetectedOutput.UnknownCar -> context.getString(R.string.output_unknown_car)
        DetectedOutput.UnknownBluetooth -> context.getString(R.string.output_bluetooth)
        DetectedOutput.Other -> context.getString(R.string.output_other)
    }

fun Connection.label(context: Context): String =
    when {
        this is Connection.AndroidAuto && name != null -> context.getString(R.string.output_car, name)
        this is Connection.Bluetooth && name != null -> name
        else -> kindLabel(context)
    }

/** The kind of output alone, whatever the device is called. */
fun Connection.kindLabel(context: Context): String =
    context.getString(
        when (this) {
            is Connection.AndroidAuto -> R.string.output_android_auto
            is Connection.Bluetooth -> R.string.output_bluetooth
            Connection.Wired -> R.string.output_wired
            Connection.Speaker -> R.string.output_speaker
        },
    )
