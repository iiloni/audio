package org.iloni.swell.ui.profiles

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.iloni.swell.R

/**
 * Opens the switcher. It shows the kind of output, with a dot on one that isn't recognized, and names the profile and the output
 * only for screen readers.
 */
@Composable
fun ProfileButton(
    state: ProfileSwitcherState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description =
        stringResource(
            if (state.needsAttention) {
                R.string.profile_button_description_new_output
            } else {
                R.string.profile_button_description
            },
            state.profileName(),
            state.outputName(),
        )
    val action = stringResource(R.string.profile_button_action)
    FloatingActionButton(
        onClick = onClick,
        modifier =
            modifier.size(56.dp).semantics {
                contentDescription = description
                // Only names the click that the button handles.
                onClick(label = action, action = null)
            },
        // As round as the power button and the toolbar's ends beside it.
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        OutputIcon(state)
    }
}

@Composable
internal fun OutputIcon(state: ProfileSwitcherState) {
    BadgedBox(badge = { if (state.needsAttention) Badge(containerColor = MaterialTheme.colorScheme.tertiary) }) {
        Icon(painterResource(state.output?.kind?.icon ?: R.drawable.ic_output_none), contentDescription = null)
    }
}

@Composable
internal fun ProfileSwitcherState.profileName(): String = activeProfile?.name ?: stringResource(R.string.no_profile)

@Composable
internal fun ProfileSwitcherState.outputName(): String = output?.name ?: stringResource(R.string.no_output)
