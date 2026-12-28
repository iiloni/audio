package org.iloni.audio.probe

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val EXTRA_PROBE = "probe"

/** Runs a probe from adb with the tool's screen in front. The manifest lets only holders of DUMP start it. */
class ProbeCommandActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val probe = intent.getStringExtra(EXTRA_PROBE)
        startActivity(Intent(this, ProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (probe != null) ProbeRunner.submit(this, probe, Args.of(intent.extras), inForeground = true)
        finish()
    }
}

/** Runs a probe from adb and leaves the screen as it is, such as while a player is in front. Only for holders of DUMP. */
class ProbeCommandReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val probe = intent.getStringExtra(EXTRA_PROBE) ?: return
        val job = ProbeRunner.submit(context, probe, Args.of(intent.extras), inForeground = false, fromBroadcast = true)
        // Until then the system does not freeze the process. Nothing longer is let in this way.
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            withTimeoutOrNull(BROADCAST_MS) { job.join() }
            pending.finish()
        }
    }

    companion object {
        private const val BROADCAST_MS = 8000L
    }
}
