package org.iloni.swell.diagnostics

import android.content.Context
import org.iloni.swell.BuildConfig

/** Which build is installed. */
data class AppInfo(
    val name: String,
    val applicationId: String,
    val versionName: String,
    val versionCode: Int,
    val isDev: Boolean,
) {
    companion object {
        fun of(context: Context) =
            AppInfo(
                name = context.applicationInfo.loadLabel(context.packageManager).toString(),
                applicationId = BuildConfig.APPLICATION_ID,
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                isDev = BuildConfig.FLAVOR == "dev",
            )
    }
}
