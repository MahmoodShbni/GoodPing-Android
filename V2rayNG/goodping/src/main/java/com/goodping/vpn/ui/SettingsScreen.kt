package com.goodping.vpn.ui

import android.annotation.SuppressLint
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon as SystemIcon
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.goodping.vpn.R
import com.goodping.vpn.account.Texts
import com.goodping.vpn.model.AppModel
import com.goodping.vpn.model.Screen
import com.goodping.vpn.tunnel.QuickTile
import java.time.ZoneId

@Composable
internal fun SettingsScreen(screen: Screen, model: AppModel) {
    // The list ends above the buttons of Android, which are hard to see on top of it.
    Column(PageWidth.fillMaxHeight().navigationBarsPadding()) {
        BackTitle(stringResource(R.string.settings)) { model.goBack() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        ) {
            DaysCard(screen)
            Gap(14.dp)
            TrafficCard(screen)
            Gap(14.dp)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Text(
                    freshness(screen),
                    Modifier.weight(1f),
                    if (screen.isStale) Palette.Warning else Palette.Muted,
                    fontSize = 13.sp,
                )
                SmallButton(stringResource(R.string.refresh), { model.refresh() }, enabled = !screen.isRefreshing)
            }
            Gap(22.dp)
            Text(
                stringResource(R.string.connection_settings),
                Modifier.padding(horizontal = 4.dp),
                fontSize = 13.sp,
                color = Palette.Muted,
            )
            Gap(8.dp)
            ConnectionSettings(screen, model)
            Gap(20.dp)
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.account), color = Palette.Muted, fontSize = 12.sp)
                    SelectionContainer {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(screen.user, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Space(12.dp)
                SecondButton(stringResource(R.string.logout), model::askLogout)
            }
            Gap(14.dp)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 4.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.version, screen.version), color = Palette.Muted, fontSize = 13.sp)
                if (screen.update != null) {
                    SmallButton(stringResource(R.string.update_to, screen.update.version), model::offerUpdate)
                }
            }
        }
    }
}

@Composable
private fun DaysCard(screen: Screen) {
    val hasEnd = screen.expire > 0
    Card(Palette.Accent) {
        Styled(Palette.Ink) {
            Text(stringResource(R.string.days_left), fontWeight = FontWeight.Bold)
            Number(
                number = if (hasEnd) Texts.digits(screen.daysLeft) else stringResource(R.string.unlimited),
                unit = if (hasEnd) stringResource(R.string.day_unit) else "",
                isWord = !hasEnd,
            )
            Text(
                if (hasEnd) {
                    stringResource(R.string.until, date(Texts.day(screen.expire, ZoneId.systemDefault())))
                } else {
                    stringResource(R.string.no_end)
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun TrafficCard(screen: Screen) {
    val hasLimit = screen.total > 0
    Card(Palette.Surface) {
        Text(stringResource(R.string.traffic_left), color = Color(0xFFC6D0DC), fontWeight = FontWeight.Bold)
        if (hasLimit) {
            val left = Texts.size(screen.left)
            val total = Texts.size(screen.total)
            Number(left.number, stringResource(R.string.unit_of_total, unit(left), total.number, unit(total)), false)
            Gap(6.dp)
            Bar(screen.left.toFloat() / screen.total, 10.dp)
            Gap(4.dp)
        } else {
            Number(stringResource(R.string.unlimited), "", true)
        }
    }
}

@Composable
private fun Card(color: Color, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(color).padding(horizontal = 22.dp, vertical = 20.dp)
    ) { content() }
}

@Composable
private fun Number(number: String, unit: String, isWord: Boolean) {
    Row {
        Text(
            number,
            Modifier.alignByBaseline(),
            fontSize = if (isWord) 44.sp else 64.sp,
            lineHeight = 84.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
        Space(10.dp)
        Text(unit, Modifier.alignByBaseline(), fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** What there is on a phone and not in Windows. */
@Composable
private fun ConnectionSettings(screen: Screen, model: AppModel) {
    val context = LocalContext.current
    var isExempt by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        isExempt = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        onPauseOrDispose {}
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Palette.Surface)) {
        Line(stringResource(R.string.apps_title), apps(screen), model::openApps)
        Divider()
        Line(
            title = stringResource(R.string.auto_start),
            text = stringResource(R.string.auto_start_text),
            onClick = { model.setAutoStart(!screen.autoStart) },
            isOn = screen.autoStart,
        )
        Divider()
        if (isExempt) {
            Line(stringResource(R.string.battery), stringResource(R.string.battery_done), null)
        } else {
            Line(stringResource(R.string.battery), stringResource(R.string.battery_text), { askForBattery(context) })
        }
        Divider()
        Line(stringResource(R.string.always_on), stringResource(R.string.always_on_text), {
            open(context, Intent(Settings.ACTION_VPN_SETTINGS))
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Divider()
            Line(stringResource(R.string.tile), stringResource(R.string.tile_text), { addTile(context) })
        }
    }
}

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(Palette.Line))

/**
 * @param onClick null for a line that only tells something.
 * @param isOn not null for a switch.
 */
@Composable
private fun Line(title: String, text: String, onClick: (() -> Unit)?, isOn: Boolean? = null) {
    val content: @Composable () -> Unit = {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold)
                Text(text, color = Palette.Muted, fontSize = 12.5.sp)
            }
            Space(12.dp)
            when {
                isOn != null -> Switch(isOn)
                onClick != null -> Icon(Icons.Next, null, Modifier.size(18.dp), Palette.Quiet)
                else -> Icon(Icons.Check, null, Modifier.size(18.dp), Palette.Good)
            }
        }
    }
    if (onClick == null) {
        content()
    } else {
        Tap(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().then(
                if (isOn == null) Modifier else Modifier.semantics { toggleableState = ToggleableState(isOn) }
            ),
            shape = RoundedCornerShape(0.dp),
            padding = PaddingValues(0.dp),
            role = if (isOn == null) Role.Button else Role.Switch,
        ) { content() }
    }
}

private fun open(context: Context, intent: Intent): Boolean {
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

@SuppressLint("BatteryLife") // A VPN that the user has turned on is what it is for.
private fun askForBattery(context: Context) {
    val question = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
    if (!open(context, question)) open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun addTile(context: Context) {
    context.getSystemService(StatusBarManager::class.java).requestAddTileService(
        ComponentName(context, QuickTile::class.java),
        context.getString(R.string.app_name),
        SystemIcon.createWithResource(context, R.drawable.ic_notification),
        context.mainExecutor,
    ) {}
}
