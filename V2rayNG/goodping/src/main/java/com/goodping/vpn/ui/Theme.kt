package com.goodping.vpn.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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

/** The colors of GoodPing VPN for Windows. */
internal object Palette {
    val Ground = Color(0xFF10151C)
    val Surface = Color(0xFF1B232E)
    val Deep = Color(0xFF171E28)
    val Line = Color(0xFF2C3747)
    val StrongLine = Color(0xFF3A475A)
    val Text = Color(0xFFF2F4F7)
    val Muted = Color(0xFFA9B5C5)
    val Quiet = Color(0xFFB4C0CF)
    val Accent = Color(0xFFFFB547)
    val Ink = Color(0xFF1A1206)
    val Warning = Color(0xFFFF9D8A)
    val Good = Color(0xFF7FDBA3)
    val Face = Color(0xFF263140)
    val Idle = Color(0xFF46546A)
    val SwitchOn = Color(0xFFC27A0E)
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
internal fun GoodPingTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Palette.Accent,
        onPrimary = Palette.Ink,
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
            // Larger than this the numbers of the cards don't fit a phone any more.
            LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f)),
        ) {
            ProvideTextStyle(TextStyle(fontFamily = Vazirmatn, fontSize = 14.sp), content)
        }
    }
}
