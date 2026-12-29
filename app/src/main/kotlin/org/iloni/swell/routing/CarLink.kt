package org.iloni.swell.routing

import android.content.Context
import androidx.car.app.connection.CarConnection
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/** How this device is connected to a car's screen, as `CarConnection` says. It does not say which car. */
enum class CarLink {
    NONE,

    /** Android Auto. */
    PROJECTION,

    /** This app runs in the car itself. */
    NATIVE,

    /** A type that this version does not know. */
    OTHER,

    /** `CarConnection` has not said anything, so there is no Android Auto to follow. It can still answer later. */
    NO_ANSWER,
}

/** Needs no permission. Android Auto tells of each change with a broadcast, also while the app is in the background. */
fun carLink(context: Context): Flow<CarLink> =
    callbackFlow {
        // LiveData belongs to the main thread. This flow never waits for it, as that thread may wait for the flow to end.
        val main = ContextCompat.getMainExecutor(context)
        var stop = {}
        val observer =
            Observer<Int> {
                val link =
                    when (it) {
                        CarConnection.CONNECTION_TYPE_NOT_CONNECTED -> CarLink.NONE
                        CarConnection.CONNECTION_TYPE_PROJECTION -> CarLink.PROJECTION
                        CarConnection.CONNECTION_TYPE_NATIVE -> CarLink.NATIVE
                        else -> CarLink.OTHER
                    }
                trySend(link)
            }
        main.execute {
            val type = CarConnection(context).type
            type.observeForever(observer)
            stop = { type.removeObserver(observer) }
        }
        awaitClose { main.execute { stop() } }
    }.conflate().answeringInTime()

/** The first answer asks another app, which may hang. The speaker and headphones must not wait for that. */
internal fun Flow<CarLink>.answeringInTime(): Flow<CarLink> =
    channelFlow {
        val timeout =
            launch {
                delay(ANSWERS_WITHIN)
                send(CarLink.NO_ANSWER)
            }
        collect {
            timeout.cancel()
            send(it)
        }
    }.distinctUntilChanged()

private val ANSWERS_WITHIN = 2.seconds
