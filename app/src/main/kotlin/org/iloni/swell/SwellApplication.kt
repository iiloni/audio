package org.iloni.swell

import android.app.Application

class SwellApplication : Application() {
    private val lazyContainer = lazy { AppContainer(this) }

    /** Created on first use, so a component that needs none of it starts nothing. */
    val container: AppContainer by lazyContainer

    /** Android never calls this on a device. Robolectric does after each test, whose work must not reach into the next. */
    override fun onTerminate() {
        if (lazyContainer.isInitialized()) container.close()
        super.onTerminate()
    }
}
