package org.iloni.audio.routing

import android.content.Context
import org.iloni.audio.R

/** What the user calls it: the name of the headphones or the car, or else the kind of output. */
fun DetectedOutput.label(context: Context): String =
    when (this) {
        is DetectedOutput.Known -> connection.label(context)
        is DetectedOutput.UnknownCar -> context.getString(R.string.output_unknown_car)
        DetectedOutput.UnknownBluetooth -> context.getString(R.string.output_bluetooth)
        DetectedOutput.Other -> context.getString(R.string.output_other)
    }

fun Connection.label(context: Context): String =
    when (this) {
        is Connection.AndroidAuto -> {
            name?.let { context.getString(R.string.output_car, it) } ?: context.getString(R.string.output_android_auto)
        }

        is Connection.Bluetooth -> {
            name ?: context.getString(R.string.output_bluetooth)
        }

        Connection.Wired -> {
            context.getString(R.string.output_wired)
        }

        Connection.Speaker -> {
            context.getString(R.string.output_speaker)
        }
    }
