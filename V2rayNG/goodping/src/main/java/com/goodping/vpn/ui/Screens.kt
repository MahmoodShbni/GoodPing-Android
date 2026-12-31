package com.goodping.vpn.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.goodping.vpn.R
import com.goodping.vpn.account.Texts
import com.goodping.vpn.model.AppModel
import com.goodping.vpn.model.Page
import com.goodping.vpn.model.Popup
import com.goodping.vpn.model.Screen
import com.goodping.vpn.tunnel.Status
import kotlinx.coroutines.flow.drop
import com.goodping.vpn.model.Row as ServerRow

/** @param quit puts the app away for good. */
@Composable
internal fun Screens(screen: Screen, model: AppModel, quit: () -> Unit) {
    BackHandler(enabled = screen.page == Page.Settings || screen.page == Page.Apps) { model.goBack() }
    BackHandler(enabled = screen.popup != Popup.None && !screen.mustUpdate) {
        if (screen.popup == Popup.Update) model.postponeUpdate() else model.closePopup()
    }
    Box(Modifier.fillMaxSize().background(Palette.Ground), contentAlignment = Alignment.TopCenter) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                // What lies under a pop-up is out of reach.
                .then(if (screen.popup == Popup.None) Modifier else Modifier.clearAndSetSemantics {}),
            contentAlignment = Alignment.TopCenter,
        ) {
            when (screen.page) {
                Page.Login -> LoginScreen(screen, model)
                Page.Loading -> LoadingScreen(screen, model)
                Page.Home -> HomeScreen(screen, model)
                Page.Settings -> SettingsScreen(screen, model)
                Page.Apps -> AppsScreen(screen, model)
            }
        }
        Popups(screen, model, quit)
    }
}

/** On a tablet the content stays as wide as on a phone. */
internal val PageWidth = Modifier.widthIn(max = 460.dp).fillMaxWidth()

/** A name on the left and buttons on the right, as in the title bar of the app for Windows. */
@Composable
internal fun TitleBar(left: @Composable () -> Unit, right: @Composable () -> Unit = {}) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            left()
            Row(verticalAlignment = Alignment.CenterVertically) { right() }
        }
    }
}

@Composable
internal fun BackTitle(title: String, onBack: () -> Unit) {
    TitleBar(left = {
        val back = stringResource(R.string.back)
        Tap(
            onClick = onBack,
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = back },
            padding = PaddingValues(horizontal = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Back, null, Modifier.size(18.dp), Palette.Quiet)
                Space(8.dp)
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    })
}

@Composable
private fun LoginScreen(screen: Screen, model: AppModel) {
    val text = rememberTextFieldState()
    LaunchedEffect(text) {
        snapshotFlow { text.text.toString() }.drop(1).collect { model.clearLoginError() }
    }
    BoxWithConstraints(PageWidth.navigationBarsPadding().imePadding()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(112.dp).align(Alignment.CenterHorizontally))
            Gap(20.dp)
            Text(
                stringResource(R.string.app_name),
                Modifier.align(Alignment.CenterHorizontally),
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Gap(4.dp)
            Text(stringResource(R.string.login_text), Modifier.align(Alignment.CenterHorizontally), Palette.Muted)
            Gap(32.dp)
            Text(stringResource(R.string.email), fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Gap(8.dp)
            Field(
                state = text,
                label = stringResource(R.string.email),
                options = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Email, imeAction = ImeAction.Go),
                onDone = { model.login(text.text.toString()) },
                direction = LayoutDirection.Ltr,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            )
            if (screen.loginError != null) {
                Gap(8.dp)
                Text(loginError(screen.loginError), Modifier.padding(horizontal = 2.dp), Palette.Warning)
            }
            Gap(16.dp)
            PrimaryButton(
                text = stringResource(if (screen.isLoggingIn) R.string.logging_in else R.string.login),
                onClick = { model.login(text.text.toString()) },
                enabled = !screen.isLoggingIn,
            )
        }
    }
}

/**
 * @param onDone for the button of the keyboard.
 * @param before something in front of the text.
 */
@Composable
internal fun Field(
    state: TextFieldState,
    label: String,
    options: KeyboardOptions,
    direction: LayoutDirection,
    modifier: Modifier = Modifier,
    onDone: (() -> Unit)? = null,
    hint: String = "",
    before: @Composable () -> Unit = {},
) {
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        BasicTextField(
            state = state,
            modifier = modifier.semantics { contentDescription = label },
            textStyle = LocalTextStyle.current.copy(color = Palette.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium),
            keyboardOptions = options,
            onKeyboardAction = onDone?.let { done -> KeyboardActionHandler { done() } },
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = SolidColor(Palette.Accent),
            decorator = { field ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Palette.StrongLine)
                        .padding(1.5.dp)
                        .clip(RoundedCornerShape(12.5.dp))
                        .background(Palette.Deep)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    before()
                    Box(Modifier.weight(1f)) {
                        if (state.text.isEmpty() && hint.isNotEmpty()) Text(hint, color = Palette.Muted)
                        field()
                    }
                }
            },
        )
    }
}

@Composable
private fun LoadingScreen(screen: Screen, model: AppModel) {
    Column(
        modifier = PageWidth
            .fillMaxHeight()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 28.dp, end = 28.dp, bottom = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(172.dp), contentAlignment = Alignment.Center) {
            Comet(Modifier.fillMaxSize())
            val breath by rememberInfiniteTransition(label = "breath").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "breath",
            )
            Image(
                painterResource(R.drawable.logo),
                null,
                Modifier.padding(top = 8.dp).size(92.dp).graphicsLayer {
                    scaleX = 0.92f + 0.08f * breath
                    scaleY = scaleX
                    alpha = 0.8f + 0.2f * breath
                },
            )
        }
        Gap(32.dp)
        Text(
            stringResource(R.string.loading_title),
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
        Gap(6.dp)
        Text(stringResource(R.string.loading_text), color = Palette.Muted, textAlign = TextAlign.Center)
        Gap(26.dp)
        Box(Modifier.heightIn(min = 50.dp)) {
            if (screen.maySkip) SecondButton(stringResource(R.string.loading_skip), model::skipLoading)
        }
    }
}

/** A bright head, and a tail that fades out around the circle. */
@Composable
private fun Comet(modifier: Modifier) {
    val angle = turning()
    val accent = Palette.Accent
    Canvas(modifier) {
        val width = 4.dp.toPx()
        val radius = size.minDimension / 2 - 2.dp.toPx() - width / 2
        drawCircle(Palette.Surface, radius, style = Stroke(width))
        // The gradient begins on the right, and the head is where it ends.
        rotate(angle.value - 90) {
            drawCircle(
                brush = Brush.sweepGradient(
                    0f to Color.Transparent,
                    0.3f to Palette.Purple.copy(alpha = 0f),
                    0.65f to Palette.Purple,
                    1f to accent,
                ),
                radius = radius,
                style = Stroke(width),
            )
            drawCircle(accent, 5.dp.toPx(), center.copy(x = center.x + radius))
        }
    }
}

@Composable
private fun HomeScreen(screen: Screen, model: AppModel) {
    Column(PageWidth.fillMaxHeight()) {
        TitleBar(
            left = {
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.app_name), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    if (screen.isRefreshing) {
                        val refreshing = stringResource(R.string.refreshing)
                        Space(10.dp)
                        Spinner(Modifier.semantics { contentDescription = refreshing })
                    }
                }
            },
            right = {
                Tap(model::askLogout, Modifier.heightIn(min = 48.dp), padding = PaddingValues(horizontal = 10.dp)) {
                    Text(stringResource(R.string.logout), color = Palette.Quiet, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                val settings = stringResource(R.string.settings)
                Tap(model::openSettings, Modifier.size(48.dp).semantics { contentDescription = settings }) {
                    Icon(Icons.Sliders, null, Modifier.size(20.dp), Palette.Quiet)
                }
                Space(4.dp)
            },
        )
        Tabs(screen.nim, model::pickTab)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // On a low screen the button scrolls along with the servers.
            val isLow = maxHeight < 400.dp
            Column {
                if (!isLow) Dial(screen, model)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 12.dp)) {
                    if (isLow) item(key = "dial") { Dial(screen, model) }
                    if (screen.rows.isNotEmpty()) {
                        item(key = "head") { ListHead(screen, model) }
                    }
                    items(screen.rows, key = { it.id }) { Server(it, model::pickServer) }
                    if (screen.rows.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                stringResource(R.string.problem_no_servers),
                                Modifier.fillMaxWidth().padding(top = 24.dp),
                                Palette.Muted,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
        LeftOver(screen, model::openSettings)
    }
}

/** @param names of the choices, from the right. */
@Composable
internal fun Tabs(names: List<String>, chosen: Int, onChoose: (Int) -> Unit, modifier: Modifier = Modifier, size: Int = 15) {
    Row(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.Surface).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        names.forEachIndexed { index, name ->
            val isOn = index == chosen
            Tap(
                onClick = { onChoose(index) },
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).semantics { selected = isOn },
                color = if (isOn) Palette.Accent else Color.Transparent,
                role = Role.Tab,
            ) {
                Text(name, color = if (isOn) Palette.Ink else Palette.Quiet, fontSize = size.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Tabs(nim: Boolean, onPick: (Boolean) -> Unit) {
    Tabs(
        names = listOf(stringResource(R.string.tab_vip), stringResource(R.string.tab_nim)),
        chosen = if (nim) 1 else 0,
        onChoose = { onPick(it == 1) },
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
    )
}

@Composable
private fun Dial(screen: Screen, model: AppModel) {
    val isOn = screen.status == Status.On
    val action = stringResource(
        when (screen.status) {
            Status.On -> R.string.disconnect
            Status.Connecting -> R.string.cancel_connecting
            Status.Off -> R.string.connect
        }
    )
    Column(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Tap(
            onClick = model::toggle,
            modifier = Modifier.size(152.dp).semantics { contentDescription = action },
            shape = CircleShape,
            color = Palette.Surface,
        ) {
            if (screen.status == Status.Connecting) {
                val angle = turning()
                val color = Palette.Accent
                DialRing(false) { arc(color, angle.value - 90, 100f, it) }
            } else {
                DialRing(isOn) {}
            }
            Icon(Icons.Power, null, Modifier.size(46.dp), if (isOn) Palette.Ink else Palette.Text)
        }
        Gap(10.dp)
        Text(
            status(screen.status),
            color = if (isOn) Palette.Accent else Palette.Text,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Text(
            hint(screen),
            color = if (screen.hasError) Palette.Warning else Palette.Muted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** @param more is drawn on the ring, with a pen of the same width. */
@Composable
private fun DialRing(isOn: Boolean, more: DrawScope.(Float) -> Unit) {
    val ring = if (isOn) Palette.Accent else Palette.Line
    val face = if (isOn) Palette.Accent else Palette.Face
    Canvas(Modifier.fillMaxSize()) {
        val width = 6.dp.toPx()
        drawCircle(ring, (size.minDimension - width) / 2, style = Stroke(width))
        more(width)
        drawCircle(face, size.minDimension / 2 - 19.dp.toPx())
    }
}

@Composable
private fun ListHead(screen: Screen, model: AppModel) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.server_count, Texts.digits(screen.rows.size)),
            Modifier.padding(horizontal = 2.dp),
            Palette.Muted,
            fontSize = 13.sp,
        )
        SmallButton(
            text = stringResource(if (screen.isTesting) R.string.testing else R.string.test_all),
            onClick = { model.testAll() },
            enabled = !screen.isTesting,
        )
    }
}

@Composable
private fun Server(row: ServerRow, onPick: (String) -> Unit) {
    val name = label(row)
    Tap(
        onClick = { onPick(row.id) },
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp).heightIn(min = 46.dp).semantics { selected = row.isPicked },
        color = Palette.Deep,
        border = BorderStroke(1.5.dp, if (row.isPicked) Palette.Accent else Palette.Line),
        padding = PaddingValues(horizontal = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(if (row.isPicked) Palette.Accent else Palette.Idle, CircleShape))
            Space(10.dp)
            Text(name, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Space(10.dp)
            when {
                row.isTesting -> Spinner()
                row.ping != null -> CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(stringResource(R.string.ping, row.ping), color = Palette.Good, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                row.isSilent -> Text(stringResource(R.string.silent), color = Palette.Warning, fontSize = 13.sp)
            }
        }
    }
}

/** Where the app for Windows has its switches: what is left of the subscription. */
@Composable
private fun LeftOver(screen: Screen, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Palette.Deep)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Line))
        Tap(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(0.dp)) {
            Row(Modifier.height(68.dp), verticalAlignment = Alignment.CenterVertically) {
                val unlimited = stringResource(R.string.unlimited)
                val size = Texts.size(screen.left)
                Amount(
                    title = stringResource(R.string.days_left),
                    amount = if (screen.expire > 0) "${Texts.digits(screen.daysLeft)} ${stringResource(R.string.day_unit)}" else unlimited,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.Line))
                Amount(
                    title = stringResource(R.string.traffic_left),
                    amount = if (screen.total > 0) "${size.number} ${unit(size)}" else unlimited,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)))
    }
}

@Composable
private fun Amount(title: String, amount: String, modifier: Modifier) {
    Column(modifier.padding(horizontal = 18.dp)) {
        Text(title, color = Palette.Muted, fontSize = 12.sp, maxLines = 1)
        Text(amount, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
