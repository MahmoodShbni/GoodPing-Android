package com.goodping.vpn.ui

import android.content.Context
import android.content.Intent
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.goodping.vpn.R
import com.goodping.vpn.account.AppsMode
import com.goodping.vpn.model.AppModel
import com.goodping.vpn.model.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** An app that the user can open. */
internal class InstalledApp(val packageName: String, val name: String)

/** Per-app: which apps go through the VPN. */
@Composable
internal fun AppsScreen(screen: Screen, model: AppModel) {
    val context = LocalContext.current
    // Those that are chosen already come first, and don't jump there while the user is choosing.
    val first = remember { screen.apps }
    val installed by produceState<List<InstalledApp>?>(null) {
        value = withContext(Dispatchers.IO) { findApps(context, first) }
    }
    Column(PageWidth.fillMaxHeight().imePadding()) {
        BackTitle(stringResource(R.string.apps_screen)) { model.goBack() }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Tabs(
                names = listOf(stringResource(R.string.mode_all), stringResource(R.string.mode_only), stringResource(R.string.mode_except)),
                chosen = screen.appsMode.ordinal,
                onChoose = { model.setAppsMode(AppsMode.entries[it]) },
                modifier = Modifier.padding(top = 8.dp),
                size = 13,
            )
            Gap(10.dp)
            Text(
                stringResource(
                    when (screen.appsMode) {
                        AppsMode.All -> R.string.mode_all_text
                        AppsMode.Only -> if (screen.apps.isEmpty()) R.string.nothing_chosen else R.string.mode_only_text
                        AppsMode.Except -> R.string.mode_except_text
                    }
                ),
                Modifier.padding(horizontal = 2.dp),
                if (screen.appsMode == AppsMode.Only && screen.apps.isEmpty()) Palette.Warning else Palette.Muted,
                fontSize = 13.sp,
            )
            Gap(12.dp)
        }
        if (screen.appsMode != AppsMode.All) AppList(installed, screen.apps, model::toggleApp)
    }
}

/** @param installed null while they are being looked for. */
@Composable
private fun AppList(installed: List<InstalledApp>?, chosen: Set<String>, onToggle: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val search = stringResource(R.string.search)
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column {
        Field(
            text = query,
            onChange = { query = it },
            label = search,
            hint = search,
            options = KeyboardOptions(imeAction = ImeAction.Search),
            actions = KeyboardActions.Default,
            direction = LayoutDirection.Rtl,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(48.dp),
        ) {
            Icon(Icons.Search, null, Modifier.size(20.dp), Palette.Muted)
            Space(8.dp)
        }
        Gap(10.dp)
        val shown = installed?.filter { it.name.contains(query.trim(), true) || it.packageName.contains(query.trim(), true) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 12.dp + bottom)) {
            when {
                shown == null -> item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Spinner() } }
                shown.isEmpty() -> item {
                    Text(
                        stringResource(R.string.no_app_found),
                        Modifier.fillMaxWidth().padding(24.dp),
                        Palette.Muted,
                        textAlign = TextAlign.Center,
                    )
                }

                else -> items(shown, key = { it.packageName }) { app ->
                    AppRow(app, app.packageName in chosen) { onToggle(app.packageName) }
                }
            }
        }
    }
}

@Composable
private fun AppRow(app: InstalledApp, isChosen: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val icon by produceState(IconCache.get(app.packageName), app.packageName) {
        if (value == null) value = withContext(Dispatchers.IO) { loadIcon(context, app.packageName) }
    }
    Tap(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).heightIn(min = 52.dp)
            .semantics { toggleableState = ToggleableState(isChosen) },
        color = Palette.Deep,
        border = BorderStroke(1.5.dp, if (isChosen) Palette.Accent else Palette.Line),
        padding = PaddingValues(horizontal = 14.dp),
        role = Role.Checkbox,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(32.dp)) {
                icon?.let { Image(it, null, Modifier.fillMaxSize()) }
            }
            Space(12.dp)
            Text(app.name, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Space(12.dp)
            val shape = RoundedCornerShape(7.dp)
            Box(
                Modifier.size(22.dp)
                    .background(if (isChosen) Palette.Accent else Color.Transparent, shape)
                    .border(1.5.dp, if (isChosen) Palette.Accent else Palette.Idle, shape),
                Alignment.Center,
            ) {
                if (isChosen) Icon(Icons.Check, null, Modifier.size(16.dp), Palette.Ink)
            }
        }
    }
}

private val IconCache = LruCache<String, ImageBitmap>(300)

private fun loadIcon(context: Context, packageName: String): ImageBitmap? {
    return try {
        val size = (32 * context.resources.displayMetrics.density).toInt()
        context.packageManager.getApplicationIcon(packageName).toBitmap(size, size).asImageBitmap()
            .also { IconCache.put(packageName, it) }
    } catch (_: Exception) {
        // Removed just now, or an icon that can't be drawn.
        null
    }
}

private fun findApps(context: Context, chosen: Set<String>): List<InstalledApp> {
    val packages = context.packageManager
    val order = Collator.getInstance(Locale.forLanguageTag("fa"))
    return packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != context.packageName }
        .map { InstalledApp(it.packageName, it.loadLabel(packages).toString()) }
        .sortedWith(compareByDescending<InstalledApp> { it.packageName in chosen }.then { a, b -> order.compare(a.name, b.name) })
}
