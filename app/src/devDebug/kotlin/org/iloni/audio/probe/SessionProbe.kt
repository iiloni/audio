package org.iloni.audio.probe

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import kotlin.math.log10

/** Notes which sessions players announce, and lets [AttachedEffects] follow them if a command turned that on. */
class SessionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val opened =
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> true
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> false
                else -> return
            }
        val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR_BAD_VALUE)
        // Anyone can send this, so keep only what can be a session and a package.
        if (session <= 0) return
        val player = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME).orEmpty().take(MAX_NAME)
        ProbeStore(context).addSessionEvent(
            event(if (opened) "open" else "close", session) {
                put("boot", bootCount(context))
                put("package", player)
                put("contentType", intent.getIntExtra(AudioEffect.EXTRA_CONTENT_TYPE, -1))
            },
        )
        AttachedEffects.onAnnounced(context, opened, session, player)
    }

    companion object {
        private const val MAX_NAME = 200
    }
}

private fun event(
    what: String,
    session: Int,
    more: JsonObjectBuilder.() -> Unit = {},
): JsonObject =
    buildJsonObject {
        put("at", Instant.now().toString())
        put("event", what)
        put("session", session)
        more()
    }.also { Log.i(LOG_TAG, "SESSION $it") }

/** Counts the device's starts. Sessions and their numbers do not outlive one. */
fun bootCount(context: Context): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

/**
 * The session last opened and not closed since, in this [boot], by [player] if one is named. A player that crashed never
 * closed its session, so a result also says when it was announced.
 */
fun lastOpenSession(
    events: List<JsonObject>,
    player: String?,
    boot: Int,
): Int? {
    val open = LinkedHashSet<Int>()
    for (event in events) {
        if (event["boot"]?.jsonPrimitive?.intOrNull != boot) continue
        val session = event["session"]?.jsonPrimitive?.int ?: continue
        when (event["event"]?.jsonPrimitive?.contentOrNull) {
            "open" -> {
                if (player == null || event["package"]?.jsonPrimitive?.contentOrNull == player) {
                    open.remove(session)
                    open.add(session)
                }
            }

            "close" -> {
                open.remove(session)
            }
        }
    }
    return open.lastOrNull()
}

/** What the exaggerated equalizer does. Both only cut, so neither can clip or be too loud. */
enum class Curve(
    val gainDb: (Double) -> Float,
) {
    MUFFLED({ if (it > SPLIT_HZ) -30f else 0f }),
    THIN({ if (it <= SPLIT_HZ) -30f else 0f }),
    QUIET({ -20f }),
    FLAT({ 0f }),
}

private const val SPLIT_HZ = 700.0
const val SPOTIFY = "com.spotify.music"

/** Effects on other apps' sessions. They live as long as the process, or until released. */
object AttachedEffects {
    private val effects = mutableMapOf<Int, DynamicsProcessing>()
    private val cutoffs = bandCutoffsHz(10)

    /** The curve for each new session of [followed], while following. */
    private var following: Curve? = null
    private var followed = SPOTIFY

    @Synchronized
    fun attach(
        context: Context,
        session: Int,
        curve: Curve,
        priority: Int = 0,
        frameMs: Float = DEFAULT_FRAME_MS,
    ): DynamicsProcessing {
        release(session)
        val effect = DynamicsProcessing(priority, session, config(curve, frameMs))
        val store = ProbeStore(context)
        effect.setControlStatusListener { _, granted ->
            store.addSessionEvent(event(if (granted) "control gained" else "control lost", session))
        }
        effect.setEnableStatusListener { _, enabled ->
            store.addSessionEvent(event(if (enabled) "effect enabled" else "effect disabled", session))
        }
        effects[session] = effect
        val status = effect.setEnabled(true)
        check(status == AudioEffect.SUCCESS) { "setEnabled(true) returned $status" }
        store.addSessionEvent(event("attached $curve", session))
        return effect
    }

    private fun config(
        curve: Curve,
        frameMs: Float,
    ) = bandConfig(BandStage.PRE, cutoffs, cutoffs.indices.associateWith { curve.gainDb(cutoffs[it]) }, frameMs)

    @Synchronized
    fun setCurve(
        session: Int,
        curve: Curve,
    ) {
        val effect = requireNotNull(effects[session]) { "Nothing is attached to session $session" }
        cutoffs.forEachIndexed { band, hz -> effect.setPreEqBandAllChannelsTo(band, eqBand(hz, curve.gainDb(hz))) }
    }

    class State(
        val hasControl: Boolean,
        val enabled: Boolean,
        val gainDb: Float,
    )

    /** What the effect itself says now, with the gain of its top band. */
    @Synchronized
    fun check(session: Int): State {
        val effect = requireNotNull(effects[session]) { "Nothing is attached to session $session" }
        val top = effect.getPreEqBandByChannelIndex(0, cutoffs.lastIndex)
        return State(effect.hasControl(), effect.enabled, top.gain)
    }

    @Synchronized
    fun follow(
        curve: Curve?,
        player: String,
    ) {
        following = curve
        followed = player
    }

    @Synchronized
    fun onAnnounced(
        context: Context,
        opened: Boolean,
        session: Int,
        player: String,
    ) {
        val curve = following ?: return
        if (player != followed) return
        if (!opened) {
            release(session)
            return
        }
        val store = ProbeStore(context)
        val started = System.nanoTime()
        runCatching { attach(context, session, curve) }
            .onSuccess {
                val tookMs = (System.nanoTime() - started) / 1e6
                store.addSessionEvent(event("followed", session) { put("attachMs", round2(tookMs)) })
            }.onFailure { store.addSessionEvent(event("follow failed", session) { put("error", it.toString()) }) }
    }

    @Synchronized
    fun release(session: Int) {
        effects.remove(session)?.release()
    }

    @Synchronized
    fun releaseAll() {
        following = null
        effects.values.forEach { it.release() }
        effects.clear()
    }

    @Synchronized
    fun toJson() =
        buildJsonObject {
            put("following", following?.name)
            for ((session, effect) in effects) {
                put(session.toString(), runCatching { effect.stateJson() }.getOrElse { JsonObject(emptyMap()) })
            }
        }
}

/** Probe D: which sessions players announce, and whether an effect on one, or on session 0, reaches their sound. */
suspend fun ProbeRun.sessions() {
    val store = ProbeStore(context)
    val player = args.text("package", SPOTIFY)
    val curve = Curve.valueOf(args.text("curve", "muffled").uppercase())

    fun session(): Int =
        when (val wanted = args.text("session", "last")) {
            "last" -> {
                requireNotNull(
                    lastOpenSession(store.sessionEvents(), player, bootCount(context)),
                ) { "$player has announced no session" }
            }

            else -> {
                requireNotNull(wanted.toIntOrNull()) { "session must be a number or last" }
            }
        }

    when (val action = args.text("action", "list")) {
        "list" -> {}

        "attach" -> {
            step("attach") {
                val session = session()
                put("session", session)
                store
                    .sessionEvents()
                    .lastOrNull {
                        it["event"] == JsonPrimitive("open") &&
                            it["session"] == JsonPrimitive(session)
                    }?.let { put("announcedAt", it["at"] ?: JsonNull) }
                put("curve", curve.name)
                val effect =
                    AttachedEffects.attach(context, session, curve, args.int("priority") ?: 0, frameMs)
                put("state", effect.stateJson())
            }
        }

        "set" -> {
            step("set") {
                val session = session()
                put("session", session)
                put("curve", curve.name)
                AttachedEffects.setCurve(session, curve)
            }
        }

        "follow" -> {
            step("follow") {
                AttachedEffects.follow(curve, player)
                put("package", player)
                val open = lastOpenSession(store.sessionEvents(), player, bootCount(context))
                put("attachedNow", open)
                if (open != null) put("state", AttachedEffects.attach(context, open, curve).stateJson())
            }
        }

        "release" -> {
            step("release") { AttachedEffects.releaseAll() }
        }

        "measure" -> {
            step("measure") { measureOther(session()).forEach { (name, value) -> put(name, value) } }
        }

        else -> {
            error("Unknown action: $action")
        }
    }
    step("sessions") {
        put("events", JsonArray(store.sessionEvents().takeLast(SHOWN_EVENTS)))
        put("attached", AttachedEffects.toJson())
        put("players", audioManager.activePlaybackConfigurations.size)
    }
}

/**
 * Compares the sound of another app with the effect flat and with it cutting, over several turns, as music changes by
 * itself. The change should be near -20 dB for QUIET, and the treble should fall against the bass for MUFFLED.
 */
private suspend fun ProbeRun.measureOther(session: Int): JsonObject {
    val turns = args.int("turns") ?: DEFAULT_TURNS
    return LevelMeter(audioManager, session, useMic, settleMs).use { meter ->
        AttachedEffects.attach(context, session, Curve.FLAT, args.int("priority") ?: 0, frameMs)
        val curves = listOf(Curve.FLAT, Curve.QUIET, Curve.MUFFLED)
        val readings = curves.associateWith { mutableListOf<Pair<Reading, Double?>>() }
        try {
            repeat(turns) {
                for (curve in curves) {
                    AttachedEffects.setCurve(session, curve)
                    readings.getValue(curve) += meter.read() to meter.trebleOverBassDb()
                }
            }
        } finally {
            AttachedEffects.release(session)
        }
        buildJsonObject {
            put("session", session)
            put("turns", turns)
            put("mixRate", meter.mixRateHz)
            meter.errors.forEach { (name, error) -> put("${name}Error", error) }
            for ((curve, list) in readings) {
                put(
                    curve.name,
                    buildJsonObject {
                        for (tap in listOf(Tap.MIX, Tap.SESSION)) {
                            val levels = list.mapNotNull { it.first[tap] }
                            if (levels.isNotEmpty()) put("${tap.name.lowercase()}Db", round2(levels.average()))
                        }
                        val balance = list.mapNotNull { it.second }
                        if (balance.isNotEmpty()) put("mixTrebleOverBassDb", round2(balance.average()))
                        put("readings", JsonArray(list.map { it.first.toJson() }))
                    },
                )
            }
        }
    }
}

/** How much treble the mix has against bass, averaged over a second of captures. */
private suspend fun LevelMeter.trebleOverBassDb(): Double? {
    val rate = mixRateHz ?: return null
    var bass = 0.0
    var treble = 0.0
    repeat(CAPTURES) {
        val bins = mixSpectrum() ?: return null
        val binHz = rate / 2.0 / bins.size
        bins.forEachIndexed { bin, magnitude ->
            val hz = bin * binHz
            val power = magnitude.toDouble() * magnitude
            if (hz in 40.0..500.0) {
                bass += power
            } else if (hz in 1500.0..10_000.0) {
                treble += power
            }
        }
        delay(CAPTURE_MS)
    }
    return if (bass > 0 && treble > 0) 10 * log10(treble / bass) else null
}

private const val SHOWN_EVENTS = 20
private const val DEFAULT_TURNS = 4
private const val CAPTURES = 20
private const val CAPTURE_MS = 50L
