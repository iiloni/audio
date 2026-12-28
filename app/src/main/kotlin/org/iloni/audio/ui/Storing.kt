package org.iloni.audio.ui

import android.content.Context
import android.database.SQLException
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.iloni.audio.R
import java.io.IOException

/** Runs what stores something, and says so if that fails. It goes on when the user moves to another screen meanwhile. */
class Storing(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    operator fun invoke(action: suspend () -> Unit): Job =
        scope.launch {
            try {
                action()
            } catch (_: IOException) {
                say(R.string.change_failed)
            } catch (_: SQLException) {
                say(R.string.change_failed)
            }
        }

    fun say(
        @StringRes text: Int,
    ) = say(context.getString(text))

    /** From any thread, and also once the screen or its activity is gone. */
    fun say(text: String) =
        ContextCompat.getMainExecutor(context).execute {
            Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
        }
}

@Composable
fun rememberStoring(): Storing {
    val context = LocalContext.current
    val scope = LocalLifecycleOwner.current.lifecycleScope
    return remember(context, scope) { Storing(context, scope) }
}
