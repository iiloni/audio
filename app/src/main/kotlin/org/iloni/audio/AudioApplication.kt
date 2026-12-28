package org.iloni.audio

import android.app.Application

class AudioApplication : Application() {
    /** Created on first use, so a component that needs none of it starts nothing. */
    val container: AppContainer by lazy { AppContainer(this) }
}
