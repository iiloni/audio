package org.iloni.swell.diagnostics

import org.iloni.swell.routing.BluetoothAddress

/** How a text of Diagnostics calls what is personal. Everything personal has to go through here to get into one. */
interface Names {
    fun app(packageName: String): String

    fun device(name: String): String

    fun address(address: BluetoothAddress): String

    fun profile(name: String): String
}

/** For the user's own screen. */
object RealNames : Names {
    override fun app(packageName: String) = packageName

    override fun device(name: String) = name

    override fun address(address: BluetoothAddress) = address.value

    override fun profile(name: String) = name
}

/**
 * For what leaves the device: "device 1", "device 2" and so on. The same thing has the same number everywhere in one text, so
 * that it still shows what belongs together, and it says nothing about the thing itself. Make a new one for each text.
 */
class NumberedNames : Names {
    private val seen = mutableMapOf<String, MutableList<String>>()

    override fun app(packageName: String) = numbered("app", packageName)

    override fun device(name: String) = numbered("device", name)

    override fun address(address: BluetoothAddress) = numbered("address", address.value)

    override fun profile(name: String) = numbered("profile", name)

    private fun numbered(
        kind: String,
        value: String,
    ): String {
        val known = seen.getOrPut(kind) { mutableListOf() }
        if (value !in known) known += value
        return "$kind ${known.indexOf(value) + 1}"
    }
}

private val anyAddress =
    Regex("(?<![0-9a-f])[0-9a-f]{2}([:_-][0-9a-f]{2}){5}(?![0-9a-f])", RegexOption.IGNORE_CASE)

/** The last look at a text before it leaves the device, for an address in a message of the system. */
fun withoutAddresses(text: String): String = text.replace(anyAddress, "[address]")
