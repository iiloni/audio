package org.iloni.swell.ui.tune

import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.dsp.ChannelBalance
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.ui.theme.SwellTheme
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.StageRange
import kotlin.math.min
import kotlin.math.roundToInt

/** What [this] does to the soundstage. Null is no processing, which leaves it as it is. */
internal fun ProcessingSettings?.stageImage() =
    StageImage(
        // There is no module yet that makes it wider.
        width = 0f,
        balance = this?.balance ?: ChannelBalance(),
    )

/**
 * A preview of where the sound seems to come from: what the settings do to width and balance, which the music brings to life.
 * It measures nothing, as Android gives apps only a mono copy of the sound.
 *
 * @param stage what is drawn, kept by the caller so that it glides from one profile to the next
 * @param frame the latest capture. A new one draws and does not recompose.
 * @param onTurnSpectrumOn offers the music's part inside the picture. Null once it is there.
 */
@Composable
internal fun SoundstageView(
    image: StageImage,
    stage: Soundstage,
    frame: () -> SpectrumFrame?,
    modifier: Modifier = Modifier,
    onTurnSpectrumOn: (() -> Unit)? = null,
) {
    val latestImage by rememberUpdatedState(image)
    val latestFrame by rememberUpdatedState(frame)
    // It can be scrolled away with the page, and is then still composed.
    var isVisible by remember { mutableStateOf(true) }
    LaunchedEffect(stage) {
        stage.follow(snapshotFlow { StageScene(latestImage, if (isVisible) latestFrame() else null) })
    }
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val painter = remember(colors, density) { StagePainter(colors, density) }
    val description = stageDescription(image)
    Box(
        modifier =
            modifier
                .onVisibilityChanged(minFractionVisible = 0.01f) { isVisible = it }
                .clip(MaterialTheme.shapes.extraLarge)
                .background(colors.surfaceContainerLow)
                .semantics { contentDescription = description },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(Modifier.matchParentSize()) {
            stage.observe()
            with(painter) { draw(stage) }
        }
        PreviewNote(Modifier.align(Alignment.TopCenter))
        if (onTurnSpectrumOn != null) SpectrumOffer(onTurnSpectrumOn)
    }
}

/** Says that this is no measurement, and why on request. */
@Composable
private fun PreviewNote(modifier: Modifier = Modifier) {
    var isHelpOpen by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(R.string.graph_soundstage)
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.soundstage_note),
            // The picture's own description begins with it.
            modifier =
                Modifier
                    .weight(1f)
                    .padding(start = 20.dp, top = 8.dp, bottom = 8.dp)
                    .clearOfPicture()
                    .clearAndSetSemantics {},
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
        )
        HelpButton(title, onClick = { isHelpOpen = true })
    }
    if (isHelpOpen) {
        HelpDialog(title, onDismiss = { isHelpOpen = false }) {
            HelpText(R.string.soundstage_help)
            HelpText(R.string.soundstage_help_mono)
        }
    }
}

/** In a low window the picture comes up to the note, which then keeps to its corner in more lines. */
private fun Modifier.clearOfPicture() =
    layout { measurable, constraints ->
        val widest = if (constraints.maxHeight < LOW.roundToPx()) CORNER.roundToPx() else constraints.maxWidth
        val note = measurable.measure(constraints.copy(minWidth = 0, maxWidth = minOf(widest, constraints.maxWidth)))
        layout(constraints.maxWidth, note.height) { note.placeRelative(0, 0) }
    }

private val LOW = 160.dp
private val CORNER = 80.dp

@Composable
private fun stageDescription(image: StageImage): String {
    val percent = (image.width * 100).roundToInt()
    val balance =
        if (image.leftCut == 0f && image.rightCut == 0f) {
            stringResource(R.string.balance_centered)
        } else {
            stringResource(
                R.string.balance_value,
                ValueUnit.Level.format(image.leftCut * ChannelBalance.RANGE_DB.start),
                ValueUnit.Level.format(image.rightCut * ChannelBalance.RANGE_DB.start),
            )
        }
    return stringResource(R.string.soundstage_description, percent, balance)
}

/** Draws a [Soundstage]. Everything that it needs is made once, as there can be 120 pictures a second. */
private class StagePainter(
    colors: ColorScheme,
    density: Density,
) {
    private val shader =
        RuntimeShader(SOUNDSTAGE_SHADER).apply {
            setColorUniform("uColorLobes", colors.primary.toArgb())
            setColorUniform("uColorCore", colors.secondary.toArgb())
            setColorUniform("uColorAir", colors.tertiary.toArgb())
        }
    private val light = ShaderBrush(shader)
    private val guide = colors.outlineVariant.copy(alpha = 0.45f)
    private val listener = colors.onSurface.copy(alpha = 0.75f)
    private val span = listener.copy(alpha = 0.55f)
    private val guideStroke = Stroke(with(density) { 1.dp.toPx() })
    private val spanStroke = Stroke(with(density) { 1.5.dp.toPx() }, cap = StrokeCap.Round)

    fun DrawScope.draw(stage: Soundstage) {
        shader.setFloatUniform("uResolution", size.width, size.height)
        shader.setFloatUniform("uWidth", stage.width)
        shader.setFloatUniform("uBalance", stage.balance)
        shader.setFloatUniform("uLeftGain", stage.leftGain)
        shader.setFloatUniform("uRightGain", stage.rightGain)
        shader.setFloatUniform("uLow", stage.energy(StageRange.Low))
        shader.setFloatUniform("uMid", stage.energy(StageRange.Mid))
        shader.setFloatUniform("uHigh", stage.energy(StageRange.High))
        drawRect(light)

        // The same place and measure as in the shader.
        val origin = Offset(size.width * 0.5f, size.height * 0.8f)
        val scale = min(size.width * 0.48f, size.height * 0.72f)
        arc(guide, origin, scale * INNER, AHEAD, GUIDE_HALF, guideStroke)
        arc(guide, origin, scale * OUTER, AHEAD, GUIDE_HALF, guideStroke)
        arc(span, origin, scale * OUTER, AHEAD + stage.balance * 20, 16 + stage.width * 63, spanStroke)
        drawCircle(listener, radius = 4.dp.toPx(), center = origin)
    }

    /** From [halfSpan] degrees before [middle] to as much after it. */
    private fun DrawScope.arc(
        color: Color,
        center: Offset,
        radius: Float,
        middle: Float,
        halfSpan: Float,
        stroke: Stroke,
    ) = drawArc(
        color = color,
        startAngle = middle - halfSpan,
        sweepAngle = halfSpan * 2,
        useCenter = false,
        topLeft = Offset(center.x - radius, center.y - radius),
        size = Size(radius * 2, radius * 2),
        style = stroke,
    )

    private companion object {
        /** The listener looks up, which is here in degrees. */
        const val AHEAD = 270f
        const val GUIDE_HALF = 80f
        const val INNER = 0.42f
        const val OUTER = 0.78f
    }
}

@Preview(widthDp = 360, heightDp = 240)
@Composable
private fun NarrowStagePreview() = StagePreview(StageImage())

@Preview(widthDp = 360, heightDp = 240)
@Composable
private fun WideStagePreview() = StagePreview(StageImage(width = 1f))

@Preview(widthDp = 360, heightDp = 240)
@Composable
private fun LeftStagePreview() = StagePreview(StageImage(width = 0.5f, rightCut = 1f))

@Composable
private fun StagePreview(image: StageImage) =
    SwellTheme {
        SoundstageView(image, remember { Soundstage() }, frame = { null })
    }
