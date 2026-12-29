package org.iloni.swell.service

import android.app.Application
import android.os.Binder
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import moe.shizuku.server.IShizukuService
import moe.shizuku.server.IShizukuServiceConnection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import rikka.shizuku.Shizuku as Api

/** Shizuku's own client, talking to a server that is made up here. */
@RunWith(AndroidJUnit4::class)
class ShizukuAppTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val shizuku = ShizukuApp(app)
    private val events = CopyOnWriteArrayList<String>()
    private var allowed = true
    private var refusedForGood = false
    private var startsServices = true

    private val service =
        object : Binder() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean {
                events += "grant $code for user ${data.readInt()}"
                return true
            }
        }

    private val server =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(IShizukuService::class.java)) { _, method, arguments ->
            when (method.name) {
                "checkSelfPermission" -> {
                    allowed
                }

                "shouldShowRequestPermissionRationale" -> {
                    refusedForGood
                }

                "addUserService" -> {
                    events += "start"
                    val connection = arguments[0] as IShizukuServiceConnection
                    if (startsServices) connection.connected(service) else connection.died()
                    0
                }

                "removeUserService" -> {
                    events += "end"
                    0
                }

                "asBinder" -> {
                    binder
                }

                else -> {
                    error("Not expected: ${method.name}")
                }
            }
        } as IShizukuService

    private val binder: IBinder =
        object : Binder() {
            init {
                attachInterface(server, "moe.shizuku.server.IShizukuService")
            }

            // The client introduces itself.
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ) = true
        }

    @After
    fun stop() = Api.onBinderReceived(null, app.packageName)

    /** Runs [block] elsewhere, as the client answers on the main thread. */
    private fun <T> await(block: suspend () -> T): T =
        runBlocking {
            val result = async(Dispatchers.Default) { block() }
            withTimeout(10_000) {
                while (!result.isCompleted) {
                    shadowOf(Looper.getMainLooper()).idle()
                    yield()
                }
            }
            result.await()
        }

    @Test
    fun `it says whether it can be used`() {
        assertEquals(ShizukuState.NOT_RUNNING, shizuku.currentState())

        allowed = false
        Api.onBinderReceived(binder, app.packageName)
        assertEquals(ShizukuState.NOT_ALLOWED, shizuku.currentState())
        refusedForGood = true
        assertEquals(ShizukuState.REFUSED, shizuku.currentState())
        allowed = true
        assertEquals(ShizukuState.READY, shizuku.currentState())

        Api.onBinderReceived(null, app.packageName)
        assertEquals(ShizukuState.NOT_RUNNING, shizuku.currentState())
    }

    @Test
    fun `the command runs before its service ends`() {
        Api.onBinderReceived(binder, app.packageName)

        await { shizuku.grantDump() }

        assertEquals(listOf("start", "grant ${DumpGrantService.GRANT} for user 0", "end"), events)
    }

    @Test
    fun `a service that ends at once is no failure`() {
        startsServices = false
        Api.onBinderReceived(binder, app.packageName)

        await { shizuku.grantDump() }

        assertEquals(listOf("start", "end"), events)
    }
}
