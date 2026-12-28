package org.iloni.audio

import android.content.Context
import android.media.AudioManager
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.dsp.DynamicsProcessingEffects
import org.iloni.audio.dsp.EffectController

/**
 * What lives as long as the process, wired by hand (docs/decisions/0001-architecture.md).
 *
 * Classes take what they need in their constructor and never look it up here. Only Android's entry points, which
 * the system creates, reach it through [AudioApplication.container].
 */
class AppContainer(
    context: Context,
) {
    private val appContext = context.applicationContext

    val appInfo: AppInfo by lazy { AppInfo.of(appContext) }

    val effectController: EffectController by lazy {
        EffectController(DynamicsProcessingEffects(appContext.getSystemService(AudioManager::class.java)))
    }
}
