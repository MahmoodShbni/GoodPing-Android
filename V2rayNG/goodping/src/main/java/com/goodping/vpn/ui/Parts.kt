package com.goodping.vpn.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Drawn with a round pen on 24 by 24, as in the app for Windows. */
internal object Icons {
    val Power = strokes("power", "M12 3v8M6.6 6.8a8 8 0 1 0 10.8 0")
    val Sliders = strokes("sliders", "M4 7h9M19 7h1M4 17h1M11 17h9M19 7a3 3 0 1 1 -6 0a3 3 0 1 1 6 0M11 17a3 3 0 1 1 -6 0a3 3 0 1 1 6 0")

    /** On the left, where the app for Windows has it. */
    val Back = strokes("back", "M15 5l-7 7 7 7")

    /** To the next screen, which in Persian is on the left. */
    val Next = strokes("next", "M14 6l-6 6 6 6")
    val Alert = strokes("alert", "M12 5v9M12 18.5v.01", 3f)
    val Download = strokes("download", "M12 4v11M7 10.5l5 5 5-5M5 20h14", 2.4f)
    val Check = strokes("check", "M5 12.5l4.5 4.5L19 7.5", 2.6f)
    val Search = strokes("search", "M17 11a6 6 0 1 1 -12 0a6 6 0 1 1 12 0M15.5 15.5L20 20")

    private fun strokes(name: String, path: String, width: Float = 2f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.White),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()
}

/** Whatever can be tapped. */
@Composable
internal fun Tap(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    color: Color = Color.Transparent,
    border: BorderStroke? = null,
    padding: PaddingValues = PaddingValues(0.dp),
    enabled: Boolean = true,
    role: Role = Role.Button,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.6f)
            .clip(shape)
            .background(color)
            .then(if (border == null) Modifier else Modifier.border(border, shape))
            .clickable(enabled = enabled, role = role, onClick = onClick)
            .padding(padding),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** The button that a screen or a pop-up is about. */
@Composable
internal fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Tap(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 54.dp),
        shape = RoundedCornerShape(14.dp),
        color = Palette.Accent,
        padding = PaddingValues(horizontal = 16.dp),
        enabled = enabled,
    ) {
        Text(text, color = Palette.Ink, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
internal fun SecondButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Tap(
        onClick = onClick,
        modifier = modifier.heightIn(min = 50.dp),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, Palette.StrongLine),
        padding = PaddingValues(horizontal = 18.dp),
    ) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun SmallButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Tap(
        onClick = onClick,
        modifier = modifier.heightIn(min = 36.dp),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.5.dp, Palette.StrongLine),
        padding = PaddingValues(horizontal = 14.dp),
        enabled = enabled,
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun Switch(isOn: Boolean) {
    Box(
        modifier = Modifier
            .size(40.dp, 24.dp)
            .clip(CircleShape)
            .background(if (isOn) Palette.SwitchOn else Palette.Idle)
            .padding(3.dp),
        // On is to the left, where the text of the row ends.
        contentAlignment = if (isOn) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(18.dp).background(Color.White, CircleShape))
    }
}

/** @param share from 0 to 1. */
@Composable
internal fun Bar(share: Float, height: Dp, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(Palette.Track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceIn(0f, 1f)).background(Palette.Accent, CircleShape))
    }
}

/** Once around in the given time, again and again. */
@Composable
internal fun turning(millis: Int = 1200): State<Float> =
    rememberInfiniteTransition(label = "turning").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(millis, easing = LinearEasing)),
        label = "angle",
    )

@Composable
internal fun Spinner(modifier: Modifier = Modifier) {
    val angle = turning()
    val color = Palette.Accent
    Canvas(modifier.size(14.dp)) { arc(color, angle.value - 90, 260f, 2.dp.toPx()) }
}

/** A part of the largest circle that fits. */
internal fun DrawScope.arc(color: Color, start: Float, sweep: Float, width: Float) {
    drawArc(
        color = color,
        startAngle = start,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(width / 2, width / 2),
        size = Size(size.width - width, size.height - width),
        style = Stroke(width, cap = StrokeCap.Round),
    )
}

/** The color and the style for all the text in it. */
@Composable
internal fun Styled(color: Color, style: TextStyle = TextStyle.Default, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides color) { ProvideTextStyle(style, content) }
}

@Composable
internal fun Gap(height: Dp) = Spacer(Modifier.height(height))

@Composable
internal fun Space(width: Dp) = Spacer(Modifier.width(width))
