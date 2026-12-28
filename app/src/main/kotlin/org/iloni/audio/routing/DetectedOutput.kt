package org.iloni.audio.routing

/** What the sound goes to, as far as it decides the profile. There is one at a time. */
sealed interface DetectedOutput {
    /** What a profile can be bound to, or null if this does not tell one device from another. */
    val connection: Connection? get() = null

    /** Tells it apart from others, and is the same in the next process. It can have an address, so never log it. */
    val key: String

    data class Known(
        override val connection: Connection,
    ) : DetectedOutput {
        override val key get() = connection.key
    }

    /** Android Auto, in a car that has not shown itself over Bluetooth. */
    data class UnknownCar(
        val reason: Reason,
    ) : DetectedOutput {
        override val key get() = "unknown_car"

        enum class Reason {
            NO_PERMISSION,
            BLUETOOTH_OFF,

            /** Android did not say what is connected. */
            NO_ANSWER,
            NOTHING_CONNECTED,

            /** What is connected says that it is something else, such as headphones. */
            NO_CAR_AMONG_DEVICES,
        }
    }

    /** Bluetooth without an address or a name. */
    data object UnknownBluetooth : DetectedOutput {
        override val key get() = "unknown_bluetooth"
    }

    /** Something that profiles are not for, such as HDMI or a screen that the device casts to. */
    data object Other : DetectedOutput {
        override val key get() = "other"
    }

    val isCar: Boolean get() = this is UnknownCar || connection is Connection.AndroidAuto

    /**
     * Whether it is still the same connection, and at most more or less is known about it: a car that has shown itself
     * by now, or headphones whose address can be read since the permission was given.
     */
    fun isSameAs(other: DetectedOutput): Boolean {
        val mine = connection
        val others = other.connection
        return when {
            mine != null && others != null -> mine.matches(others)
            isCar && other.isCar -> true
            else -> key == other.key || isNamelessOf(other) || other.isNamelessOf(this)
        }
    }

    /** Only with an address, which the permission gives. One that has just a name is another device. */
    private fun isNamelessOf(other: DetectedOutput) =
        this == UnknownBluetooth && (other.connection as? Connection.Bluetooth)?.address != null
}

/** What Android names for media, without regard to cars. */
internal fun MediaOutput.toDetectedOutput(): DetectedOutput =
    when (kind) {
        MediaOutput.Kind.SPEAKER -> {
            DetectedOutput.Known(Connection.Speaker)
        }

        MediaOutput.Kind.WIRED -> {
            DetectedOutput.Known(Connection.Wired)
        }

        MediaOutput.Kind.BLUETOOTH -> {
            val name = name?.take(Connection.MAX_NAME_LENGTH)
            if (address == null && name == null) {
                DetectedOutput.UnknownBluetooth
            } else {
                DetectedOutput.Known(Connection.Bluetooth(address, name))
            }
        }

        MediaOutput.Kind.OTHER -> {
            DetectedOutput.Other
        }
    }
