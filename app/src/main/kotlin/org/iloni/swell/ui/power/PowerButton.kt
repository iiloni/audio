package org.iloni.swell.ui.power

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import org.iloni.swell.R

/** Whether the sound is processed now, and whether the power button can bring that back. */
@Immutable
data class PowerState(
    val status: PowerStatus,
    /** Whether a profile is active, or there is one to resume. */
    val hasProfile: Boolean = true,
) {
    val isOn: Boolean get() = status == PowerStatus.On
}

enum class PowerStatus {
    /** The active profile is applied. */
    On,

    /** Bypass is active, or a profile that acts like it. */
    Bypassed,

    /** The processing is turned off, or failed. */
    Off,
}

/** Switches between Bypass and the last profile. Filled while the sound is processed, and only an outline if not. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PowerButton(
    state: PowerState,
    onChange: (isOn: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val name = stringResource(R.string.processing)
    val bypassed = stringResource(R.string.bypassed)
    val chooseProfile = stringResource(R.string.profile_button_action)
    OutlinedIconToggleButton(
        checked = state.isOn,
        onCheckedChange = onChange,
        // Round in both states, as the toolbar's end is around it.
        shapes = IconButtonDefaults.toggleableShapes(checkedShape = CircleShape),
        modifier =
            modifier.size(48.dp).semantics {
                contentDescription = name
                role = Role.Switch
                // Otherwise "On" or "Off", which screen readers say by themselves.
                if (state.status == PowerStatus.Bypassed) stateDescription = bypassed
                // Only names the click that the button handles.
                if (!state.hasProfile) onClick(label = chooseProfile, action = null)
            },
        colors =
            IconButtonDefaults.outlinedIconToggleButtonColors(
                checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
        border = if (state.isOn) null else BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
    ) {
        Icon(painterResource(R.drawable.ic_power), contentDescription = null)
    }
}
