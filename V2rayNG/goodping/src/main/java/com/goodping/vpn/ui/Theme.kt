package com.goodping.vpn.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.goodping.vpn.R

/** The color of what is chosen or to be pressed, that of the text on it, and that of the switches, which are white inside. */
@Immutable
internal class Accent(val color: Color, val ink: Color, val switch: Color)

private val Orange = Accent(Color(0xFFFFB547), Color(0xFF1A1206), Color(0xFFC27A0E))

/** Instead of the orange everywhere, for as long as the VPN is connected. */
private val Green = Accent(Color(0xFF4BD88A), Color(0xFF07180F), Color(0xFF1C8F55))

private val LocalAccent = staticCompositionLocalOf { Orange }

/** The colors of GoodPing VPN for Windows. */
internal object Palette {
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalAccent.current.color
    val Ink: Color @Composable @ReadOnlyComposable get() = LocalAccent.current.ink
    val SwitchOn: Color @Composable @ReadOnlyComposable get() = LocalAccent.current.switch

    val Ground = Color(0xFF10151C)
    val Surface = Color(0xFF1B232E)
    val Deep = Color(0xFF171E28)
    val Line = Color(0xFF2C3747)
    val StrongLine = Color(0xFF3A475A)
    val Text = Color(0xFFF2F4F7)
    val Muted = Color(0xFFA9B5C5)
    val Quiet = Color(0xFFB4C0CF)
    val Warning = Color(0xFFFF9D8A)
    val Good = Color(0xFF7FDBA3)
    val Face = Color(0xFF263140)
    val Idle = Color(0xFF46546A)
    val Track = Color(0xFF364355)
    val Purple = Color(0xFFB026FF)
    val Shade = Color(0xCC0A0E13)
}

private val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
    Font(R.font.vazirmatn_extrabold, FontWeight.ExtraBold),
)

/** The app is in Persian on every device, so it always reads from right to left. */
@Composable
internal fun GoodPingTheme(isConnected: Boolean, content: @Composable () -> Unit) {
    val accent = if (isConnected) Green else Orange
    val colors = darkColorScheme(
        primary = accent.color,
        onPrimary = accent.ink,
        background = Palette.Ground,
        onBackground = Palette.Text,
        surface = Palette.Surface,
        onSurface = Palette.Text,
    )
    val density = LocalDensity.current
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Rtl,
            LocalContentColor provides Palette.Text,
            LocalAccent provides accent,
            // Larger than this the numbers of the cards don't fit a phone any more.
            LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f)),
        ) {
            ProvideTextStyle(TextStyle(fontFamily = Vazirmatn, fontSize = 14.sp), content)
        }
    }
}
