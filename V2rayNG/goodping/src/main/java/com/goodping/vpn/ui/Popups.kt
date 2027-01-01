package com.goodping.vpn.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.goodping.vpn.BuildConfig
import com.goodping.vpn.R
import com.goodping.vpn.account.Texts
import com.goodping.vpn.model.AppModel
import com.goodping.vpn.model.Popup
import com.goodping.vpn.model.Screen
import com.goodping.vpn.model.UpdateError

@Composable
internal fun Popups(screen: Screen, model: AppModel, quit: () -> Unit) {
    when (screen.popup) {
        Popup.None -> {}
        Popup.Banned, Popup.Renew -> SupportPopup(screen, model)
        Popup.Logout -> LogoutPopup(model)
        Popup.Update -> UpdatePopup(screen, model, quit)
    }
}

@Composable
private fun Sheet(title: String, text: String, icon: ImageVector?, content: @Composable ColumnScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Shade)
            // Nothing below it can be tapped.
            .pointerInput(Unit) { detectTapGestures {} }
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Palette.Surface)
                .border(1.dp, Palette.StrongLine, RoundedCornerShape(22.dp))
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 22.dp)
                .semantics { paneTitle = title },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (icon != null) {
                Box(Modifier.size(60.dp).background(Palette.Accent, CircleShape), Alignment.Center) {
                    Icon(icon, null, Modifier.size(32.dp), Palette.Ink)
                }
                Gap(16.dp)
            }
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            Gap(8.dp)
            Text(text, color = Palette.Quiet, lineHeight = 25.sp, textAlign = TextAlign.Center)
            content()
        }
    }
}

@Composable
private fun SupportPopup(screen: Screen, model: AppModel) {
    val context = LocalContext.current
    val isBanned = screen.popup == Popup.Banned
    Sheet(
        title = blockTitle(screen.block),
        text = stringResource(if (isBanned) R.string.banned_text else R.string.renew_text),
        icon = Icons.Alert,
    ) {
        Gap(4.dp)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text("@${BuildConfig.SUPPORT}", color = Palette.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Gap(20.dp)
        PrimaryButton(stringResource(R.string.message_support), { openSupport(context) })
        Gap(10.dp)
        SecondButton(stringResource(R.string.close), model::closePopup, Modifier.fillMaxWidth())
    }
}

@Composable
private fun LogoutPopup(model: AppModel) {
    Sheet(stringResource(R.string.logout_question), stringResource(R.string.logout_text), null) {
        Gap(20.dp)
        PrimaryButton(stringResource(R.string.logout), model::logout)
        Gap(10.dp)
        SecondButton(stringResource(R.string.cancel), model::closePopup, Modifier.fillMaxWidth())
    }
}

@Composable
private fun UpdatePopup(screen: Screen, model: AppModel, quit: () -> Unit) {
    val version = screen.update?.version.orEmpty()
    val share = screen.updateShare
    Sheet(
        title = stringResource(if (screen.mustUpdate) R.string.update_required else R.string.update_available),
        text = stringResource(
            if (screen.mustUpdate) R.string.update_required_text else R.string.update_available_text, screen.version, version
        ),
        icon = Icons.Download,
    ) {
        Gap(20.dp)
        if (share != null) {
            Bar(share / 100f, 8.dp)
            Gap(14.dp)
        }
        if (screen.updateError != null) {
            Text(
                stringResource(
                    when (screen.updateError) {
                        UpdateError.Download -> R.string.download_failed
                        UpdateError.Install -> R.string.install_failed
                    }
                ),
                color = Palette.Warning,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
            Gap(12.dp)
        }
        PrimaryButton(
            text = if (share == null) stringResource(R.string.update) else stringResource(R.string.downloading, Texts.digits(share)),
            onClick = { model.installUpdate() },
            enabled = share == null,
        )
        if (screen.updateError != null) {
            Gap(10.dp)
            SecondButton(stringResource(R.string.download_in_browser), model::openUpdateInBrowser, Modifier.fillMaxWidth())
        }
        Gap(10.dp)
        if (screen.mustUpdate) {
            SecondButton(stringResource(R.string.quit), quit, Modifier.fillMaxWidth())
        } else {
            SecondButton(stringResource(R.string.update_later), model::postponeUpdate, Modifier.fillMaxWidth())
        }
    }
}

/** Opens Telegram, or its page when it isn't installed. */
private fun openSupport(context: Context) {
    for (link in listOf("tg://resolve?domain=${BuildConfig.SUPPORT}", "https://t.me/${BuildConfig.SUPPORT}")) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, link.toUri()))
            return
        } catch (_: ActivityNotFoundException) {
            // The next one.
        }
    }
}
