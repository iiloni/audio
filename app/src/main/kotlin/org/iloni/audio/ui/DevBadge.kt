package org.iloni.audio.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.iloni.audio.R

/** Tells Audio Dev from Audio, in the light blue of its launcher icon whatever the theme's colors are. */
@Composable
fun DevBadge(modifier: Modifier = Modifier) {
    val accent =
        Brush.horizontalGradient(
            0f to colorResource(R.color.dev_accent_start),
            0.55f to colorResource(R.color.dev_accent_mid),
            1f to colorResource(R.color.dev_accent_end),
        )
    Surface(
        modifier = modifier.border(2.dp, accent, CircleShape),
        shape = CircleShape,
        color = colorResource(R.color.dev_deep),
        contentColor = colorResource(R.color.dev_background_start),
    ) {
        Text(
            text = stringResource(R.string.dev_badge),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}
