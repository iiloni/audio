package org.iloni.audio.ui.banners

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.diagnostics.BatteryUse
import org.iloni.audio.diagnostics.Conflict
import org.iloni.audio.dsp.SessionState
import org.iloni.audio.service.ProcessedSession
import org.iloni.audio.service.ServiceFailure
import org.iloni.audio.ui.SystemScreens

/** Whether the processing should run, and why it does not although it should. */
data class MainSwitch(
    val isOn: Boolean,
    val failure: ServiceFailure? = null,
)

/** What a conflict is about, and the way to the screen where the user can do something about it. */
@Composable
fun ConflictBanner(
    conflict: Conflict,
    battery: BatteryUse,
    screens: SystemScreens,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (title, text, action) =
        when (conflict) {
            Conflict.Battery -> {
                Triple(
                    R.string.battery_title,
                    if (battery == BatteryUse.Restricted) R.string.battery_text_restricted else R.string.battery_text,
                    R.string.battery_action,
                )
            }

            Conflict.SoundAssistant -> {
                Triple(R.string.assistant_title, R.string.assistant_text, R.string.assistant_action)
            }

            Conflict.SamsungEffects -> {
                Triple(R.string.samsung_title, R.string.samsung_text, R.string.samsung_action)
            }
        }
    Notice(
        title = stringResource(title),
        text = stringResource(text),
        icon = if (conflict == Conflict.Battery) R.drawable.ic_warning else R.drawable.ic_info,
        action = stringResource(action),
        onAction = {
            when (conflict) {
                Conflict.Battery -> screens.openBattery(battery)
                Conflict.SoundAssistant -> screens.openSoundAssistant()
                Conflict.SamsungEffects -> screens.openSound()
            }
        },
        onDismiss = onDismiss,
        modifier = modifier,
    )
}

/** For Tune, so that a new installation says why nothing sounds different. */
@Composable
fun NotRunningNotice(
    switch: MainSwitch,
    onTurnOn: () -> Unit,
    modifier: Modifier = Modifier,
) = Notice(
    title = stringResource(if (switch.failure == null) R.string.processing_off_title else R.string.failure_title),
    text = stringResource(switch.failure?.text ?: R.string.processing_off_text),
    icon = if (switch.failure == null) R.drawable.ic_info else R.drawable.ic_warning,
    action = stringResource(if (switch.failure == null) R.string.turn_on_processing else R.string.try_again),
    onAction = onTurnOn,
    onDismiss = null,
    modifier = modifier,
)

/**
 * For Tune, as long as another app controls the sound of [session]. Android does not say which app that is.
 *
 * @param player what the user knows the player as, or null if that is unknown.
 */
@Composable
fun HeldByOtherNotice(
    session: ProcessedSession,
    player: String?,
    modifier: Modifier = Modifier,
) = Notice(
    title =
        when {
            session.isGlobalMix -> stringResource(R.string.held_title_mix)
            player != null -> stringResource(R.string.held_title, player)
            else -> stringResource(R.string.held_title_unknown)
        },
    text =
        if ((session.effect as? SessionState.HeldByOther)?.goesOnByItself == false) {
            stringResource(R.string.held_text_play_again)
        } else {
            stringResource(R.string.held_text)
        },
    icon = R.drawable.ic_warning,
    action = null,
    onAction = {},
    onDismiss = null,
    modifier = modifier,
)

internal val ServiceFailure.text
    get() =
        when (this) {
            ServiceFailure.START_REFUSED -> R.string.processing_refused
            ServiceFailure.ERROR -> R.string.processing_failed
        }

/**
 * @param action what its button does, or null if the app can do nothing about it.
 * @param onDismiss hides it for good. Null for what goes away by itself.
 */
@Composable
private fun Notice(
    title: String,
    text: String,
    icon: Int,
    action: String?,
    onAction: () -> Unit,
    onDismiss: (() -> Unit)?,
    modifier: Modifier = Modifier,
) = Card(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    colors =
        CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
) {
    Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(painterResource(icon), contentDescription = null)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (action == null && onDismiss == null) return@Column
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (action != null) Button(onClick = onAction) { Text(action) }
                if (onDismiss != null) {
                    // The default outline is lost on this container.
                    val color = MaterialTheme.colorScheme.onTertiaryContainer
                    OutlinedButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
                        border = BorderStroke(1.dp, color),
                    ) {
                        Text(stringResource(R.string.dismiss))
                    }
                }
            }
        }
    }
}
