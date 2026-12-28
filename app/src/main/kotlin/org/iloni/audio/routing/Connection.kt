package org.iloni.audio.routing

/** A way the sound can leave the device, as far as a profile can be bound to it. */
sealed interface Connection {
    /** Tells connections apart: two with the same key are the same one, whatever they are called by now. */
    val key: String

    /**
     * Whether both may be the same device. A Bluetooth device's name counts only where one side has no address, as two
     * devices can share it.
     */
    fun matches(other: Connection): Boolean =
        key == other.key ||
            (
                this is Bluetooth &&
                    other is Bluetooth &&
                    name != null &&
                    name == other.name &&
                    (address == null || other.address == null)
            )

    /**
     * A car that shows Android Auto, by wire or through a wireless adapter. Only the Bluetooth address of its head unit tells
     * which one it is. A car without one is unknown and cannot be bound.
     */
    data class AndroidAuto(
        val car: BluetoothAddress,
        val name: String? = null,
    ) : Connection {
        init {
            requireName(name)
        }

        override val key get() = "android_auto:${car.value}"
    }

    /** Known by its [address], and by its [name] only as long as there is no address. */
    data class Bluetooth(
        val address: BluetoothAddress?,
        val name: String? = null,
    ) : Connection {
        init {
            requireName(name)
            require(address != null || name != null) { "A Bluetooth device needs an address or a name" }
        }

        override val key get() = if (address != null) "bluetooth:${address.value}" else "bluetooth_name:$name"
    }

    /** USB-C or 3.5 mm. */
    data object Wired : Connection {
        override val key get() = "wired"
    }

    data object Speaker : Connection {
        override val key get() = "speaker"
    }

    companion object {
        /** Bluetooth's own limit, in bytes there. */
        const val MAX_NAME_LENGTH = 248

        private fun requireName(name: String?) =
            require(name == null || (name.isNotBlank() && name.length <= MAX_NAME_LENGTH)) {
                "A device's name is blank or too long"
            }
    }
}

/** An address is personal, so this does not print it: read [value] to store or compare it, and never log that. */
@JvmInline
value class BluetoothAddress private constructor(
    val value: String,
) {
    override fun toString() = "BluetoothAddress(hidden)"

    companion object {
        private val format = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")

        /** What Android gives to apps that may not see an address, for every device alike. */
        private val placeholders = setOf("00:00:00:00:00:00", "02:00:00:00:00:00")

        /** Null for anything that does not tell one device from the others. */
        fun parse(text: String): BluetoothAddress? {
            val address = text.uppercase()
            return if (format.matches(address) && address !in placeholders) BluetoothAddress(address) else null
        }
    }
}
