package org.iloni.audio.ui.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.iloni.audio.R

/** The active profile and the current output, in one wide button that opens the switcher. */
@Composable
fun ProfilePill(
    state: ProfileSwitcherState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PillSurface(state, onClick, CircleShape, modifier) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutputIcon(state.output)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.profileName(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = state.outputName(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(painterResource(R.drawable.ic_expand), contentDescription = null)
        }
    }
}

/** [ProfilePill] for the narrow navigation rail: the same, one below the other. */
@Composable
fun ProfileRailPill(
    state: ProfileSwitcherState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PillSurface(state, onClick, MaterialTheme.shapes.extraLarge, modifier) {
        Column(
            modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OutputIcon(state.output)
            Text(
                text = state.profileName(),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                text = state.outputName(),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun PillSurface(
    state: ProfileSwitcherState,
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val description =
        stringResource(
            if (state.newOutput == null) {
                R.string.profile_pill_description
            } else {
                R.string.profile_pill_description_new_output
            },
            state.profileName(),
            state.outputName(),
        )
    val action = stringResource(R.string.profile_pill_action)
    Surface(
        onClick = onClick,
        modifier =
            modifier.semantics {
                contentDescription = description
                role = Role.Button
                // Only names the click that the surface handles.
                onClick(label = action, action = null)
            },
        shape = shape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        content = content,
    )
}

/** The kind of output, with a dot on one that isn't recognized. */
@Composable
private fun OutputIcon(output: OutputItem?) {
    BadgedBox(badge = {
        if (output?.isRecognized ==
            false
        ) {
            Badge(containerColor = MaterialTheme.colorScheme.tertiary)
        }
    }) {
        Icon(painterResource(output?.kind?.icon ?: R.drawable.ic_output_none), contentDescription = null)
    }
}

@Composable
private fun ProfileSwitcherState.profileName(): String = activeProfile?.name ?: stringResource(R.string.no_profile)

@Composable
internal fun ProfileSwitcherState.outputName(): String = output?.name ?: stringResource(R.string.no_output)
