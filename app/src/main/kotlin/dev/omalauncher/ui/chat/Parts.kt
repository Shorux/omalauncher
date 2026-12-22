package dev.omalauncher.ui.chat

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.text.AnnotatedString
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.animation.core.LinearEasing
import dev.omalauncher.chat.ChatWho
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.core.animate
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.omalauncher.R
import dev.omalauncher.theme.Palette

/**
 * Fork: the chat's letters, near the Claude app's (its own faces aren't free): Inter for what's said, Source Serif 4 for
 * titles and the greeting (both SIL OFL 1.1, cut to Latin and Cyrillic; res/font). Variable fonts, a weight each.
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val ChatSans =
    FontFamily(
        listOf(400, 500, 600, 700).map { w ->
            androidx.compose.ui.text.font.Font(R.font.chat_sans, FontWeight(w), variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w)))
        },
    )

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
internal val ChatSerif =
    FontFamily(
        listOf(400, 500, 600).map { w ->
            androidx.compose.ui.text.font.Font(R.font.chat_serif, FontWeight(w), variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w)))
        },
    )

internal val Sans: TextStyle
    @Composable get() = TextStyle(fontFamily = ChatSans, fontSize = 16.sp, lineHeight = 23.sp, color = Palette.foreground)

/** Titles and the greeting, as the Claude app sets them. */
internal val Serif: TextStyle
    @Composable get() = TextStyle(fontFamily = ChatSerif, fontSize = 22.sp, lineHeight = 28.sp, color = Palette.foreground)

internal val CodeStyle: TextStyle
    @Composable get() = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, color = Palette.foreground)

/** As faint as 4.5:1 lets it be on a card on a sheet, in the dark theme too. */
internal val Faint: Color
    @Composable get() = Palette.foreground.copy(alpha = 0.72f)

internal val Container: Color
    @Composable get() = Palette.foreground.copy(alpha = 0.08f)

internal fun copyText(
    context: Context,
    text: String,
) = context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Claude", text))

/** What's said of a wait: most are over before it's worth saying. */
@Composable
internal fun Later(content: @Composable () -> Unit) {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(800)
        on = true
    }
    AnimatedVisibility(on, enter = fadeIn(tween(200))) { content() }
}

@Composable
internal fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    enabled: Boolean = true,
    /** Of a filled one. */
    color: Color = Palette.accent,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(24.dp))
            .background(if (filled) color else Container)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = if (filled) Palette.background else Palette.foreground, textAlign = TextAlign.Center), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** Beside each other, or each on its own line when their words wouldn't fit so. */
@Composable
internal fun Pills(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) = Layout(content, modifier.fillMaxWidth()) { pills, limits ->
    val gap = 8.dp.roundToPx()
    val whole = limits.maxWidth
    val each = (whole - gap * (pills.size - 1)) / pills.size.coerceAtLeast(1)
    val beside = pills.all { it.maxIntrinsicWidth(Constraints.Infinity) <= each }
    val drawn = pills.map { it.measure(Constraints.fixedWidth(if (beside) each else whole)) }
    val height = if (beside) drawn.maxOfOrNull { it.height } ?: 0 else drawn.sumOf { it.height } + gap * (drawn.size - 1).coerceAtLeast(0)
    layout(whole, height) {
        var at = 0
        for (pill in drawn) {
            if (beside) pill.placeRelative(at, 0) else pill.placeRelative(0, at)
            at += gap + if (beside) pill.width else pill.height
        }
    }
}

internal enum class Mark { Back, Right, Plus, Send, Stop, Close, Up, Down, Mic, Search, More, Check }

@Composable
internal fun RoundButton(
    mark: Mark,
    about: String,
    color: Color,
    background: Color = Color.Transparent,
    enabled: Boolean = true,
    size: Int = 48,
    glyph: Int = if (size < 48) 14 else 20,
    shape: Shape = CircleShape,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(size.dp).clip(shape).background(background).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = about },
        contentAlignment = Alignment.Center,
    ) { Glyph(mark, color, glyph) }
}

/** Drawn rather than from a font, so each sits in the middle of its button. */
@Composable
internal fun Glyph(
    mark: Mark,
    color: Color,
    size: Int,
) = Box(Modifier.size(size.dp).drawBehind { glyph(mark, color) })

private fun DrawScope.glyph(
    mark: Mark,
    color: Color,
) {
    val s = size.width

    fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
    ) = drawLine(color, Offset(x1 * s, y1 * s), Offset(x2 * s, y2 * s), strokeWidth = s * 0.11f, cap = StrokeCap.Round)
    when (mark) {
        Mark.Back -> {
            line(0.12f, 0.5f, 0.88f, 0.5f)
            line(0.12f, 0.5f, 0.44f, 0.18f)
            line(0.12f, 0.5f, 0.44f, 0.82f)
        }
        Mark.Right -> {
            line(0.35f, 0.2f, 0.65f, 0.5f)
            line(0.65f, 0.5f, 0.35f, 0.8f)
        }
        Mark.Plus -> {
            line(0.5f, 0.12f, 0.5f, 0.88f)
            line(0.12f, 0.5f, 0.88f, 0.5f)
        }
        Mark.Send -> {
            line(0.5f, 0.12f, 0.5f, 0.88f)
            line(0.5f, 0.12f, 0.18f, 0.44f)
            line(0.5f, 0.12f, 0.82f, 0.44f)
        }
        Mark.Mic -> {
            drawRoundRect(color, Offset(s * 0.34f, s * 0.05f), Size(s * 0.32f, s * 0.54f), CornerRadius(s * 0.16f), style = androidx.compose.ui.graphics.drawscope.Stroke(s * 0.1f))
            drawArc(color, 0f, 180f, false, Offset(s * 0.18f, s * 0.14f), Size(s * 0.64f, s * 0.6f), style = androidx.compose.ui.graphics.drawscope.Stroke(s * 0.1f, cap = StrokeCap.Round))
            line(0.5f, 0.76f, 0.5f, 0.95f)
        }
        Mark.Search -> {
            drawCircle(color, s * 0.31f, Offset(s * 0.42f, s * 0.42f), style = androidx.compose.ui.graphics.drawscope.Stroke(s * 0.11f))
            line(0.65f, 0.65f, 0.9f, 0.9f)
        }
        Mark.More -> for (y in listOf(0.16f, 0.5f, 0.84f)) drawCircle(color, s * 0.09f, Offset(s * 0.5f, s * y))
        Mark.Stop -> drawRoundRect(color, Offset(s * 0.2f, s * 0.2f), Size(s * 0.6f, s * 0.6f), CornerRadius(s * 0.14f))
        Mark.Close -> {
            line(0.15f, 0.15f, 0.85f, 0.85f)
            line(0.85f, 0.15f, 0.15f, 0.85f)
        }
        Mark.Check -> {
            line(0.14f, 0.54f, 0.4f, 0.8f)
            line(0.4f, 0.8f, 0.88f, 0.26f)
        }
        Mark.Up -> {
            line(0.2f, 0.65f, 0.5f, 0.35f)
            line(0.5f, 0.35f, 0.8f, 0.65f)
        }
        Mark.Down -> {
            line(0.2f, 0.35f, 0.5f, 0.65f)
            line(0.5f, 0.65f, 0.8f, 0.35f)
        }
    }
}

@Composable
internal fun Field(
    state: TextFieldState,
    hint: String,
    modifier: Modifier,
    lines: Int = LINES,
    input: InputTransformation? = null,
    /** An address or a key: no words. */
    plain: Boolean = false,
    /** How many there are, when they're drawn. */
    onLines: ((Int) -> Unit)? = null,
    /** Stands in the hint's place. */
    instead: (@Composable () -> Unit)? = null,
) {
    BasicTextField(
        state = state,
        modifier = modifier,
        inputTransformation = input,
        onTextLayout = onLines?.let { tell -> { drawn -> drawn()?.let { tell(it.lineCount) } } },
        lineLimits = if (lines == 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(maxHeightInLines = lines),
        textStyle = Sans,
        cursorBrush = SolidColor(Palette.accent),
        keyboardOptions = if (plain) KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri) else KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        decorator = { inner ->
            Box {
                if (state.text.isEmpty() && instead == null) BasicText(hint, CURSOR, style = Sans.copy(color = Faint), maxLines = if (lines == 1) 1 else 2, overflow = TextOverflow.Ellipsis)
                inner()
                // Over the field's own, for its button to be pressed.
                if (state.text.isEmpty() && instead != null) Box(CURSOR) { instead() }
            }
        },
    )
}

/** Fork: the cursor stands before the first letter of what's only a hint, not on it. */
private val CURSOR = Modifier.padding(start = 3.dp)

/** A sheet at its top goes down with the finger, and away when let go of far enough or fast. */
private class Pull : NestedScrollConnection {
    var by by mutableFloatStateOf(0f)
        private set

    /** How much higher than at first a half sheet was drawn, and could be. */
    var up by mutableFloatStateOf(0f)
        private set
    var room = 0f

    var gone by mutableStateOf(false)
        private set

    var height = 1

    private fun move(y: Float): Offset {
        val to = (by + y).coerceIn(0f, height.toFloat())
        val used = to - by
        by = to
        return Offset(0f, used)
    }

    override fun onPreScroll(
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (available.y >= 0) return Offset.Zero
        if (by > 0) return move(available.y)
        val more = minOf(-available.y, room - up)
        if (more <= 0) return Offset.Zero
        up += more
        return Offset(0f, -more)
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ) = if (source == NestedScrollSource.UserInput && available.y > 0) move(available.y) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (by == 0f && up > 0f && up < room) {
            settle(if (available.y < -200 || available.y < 600 && up > room * 0.3f) room else 0f)
            return available
        }
        if (by == 0f) return Velocity.Zero
        if (available.y > 1000 || by > height * 0.2f && available.y > -600) leave(available.y) else animate(by, 0f, animationSpec = SLIDES) { value, _ -> by = value }
        return available
    }

    private suspend fun settle(to: Float) = animate(up, to, animationSpec = SLIDES) { value, _ -> up = value }

    suspend fun grow() {
        if (up < room) settle(room)
    }

    suspend fun leave(speed: Float = 0f) {
        animate(by, height.toFloat(), speed.coerceAtLeast(0f), SLIDES) { value, _ -> by = value.coerceIn(0f, height.toFloat()) }
        gone = true
    }

    private companion object {
        /** It doesn't swing past its place: there's nothing under a sheet. */
        val SLIDES = spring(Spring.DampingRatioNoBouncy, 500f, 1f)
    }
}

/** Makes a half [Sheet] as high as it can be: something in it was opened. */
internal val LocalGrow = staticCompositionLocalOf<() -> Unit> { {} }

/** How high a half one is at first. */
private const val HALF = 0.62f

/** From the bottom, over the whole screen: call it last in a Box that fills it. */
@Composable
internal fun Sheet(
    title: String,
    onDismiss: () -> Unit,
    /** As high as it can be, and what's in it scrolls by itself: for a long list. */
    tall: Boolean = false,
    /** What's in it scrolls by itself, too, but it's no higher than that, and at first leaves the talk in sight; drawn up it's as high as it can be. */
    half: Boolean = false,
    /** Under the title. */
    about: String? = null,
    /** A page within it: its button goes back to what was there, and it stays as high as it was. */
    onBack: (() -> Unit)? = null,
    /** How much of its title is there, while one page takes another's place. */
    shown: () -> Float = { 1f },
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrolls = Modifier.verticalScroll(rememberScrollState())
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    BackHandler(onBack = onBack ?: onDismiss)
    val away = remember { Animatable(1f) }
    // Compose ends it at once where the phone's animations are off.
    LaunchedEffect(Unit) { away.animateTo(0f, spring(Spring.DampingRatioNoBouncy, 380f, 0.0005f)) }
    val pull = remember { Pull() }
    val scope = rememberCoroutineScope()
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(pull.gone) { if (pull.gone) dismiss() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        // Beside the sheet, not around it: what's pressed takes all that's in it as its own words. Its button says the same.
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = 0.5f * (1 - away.value) * (1 - pull.by / pull.height)) }
                .pointerInput(Unit) { detectTapGestures { scope.launch { pull.leave() } } },
        )
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(top = 24.dp)
                .then(if (half) Modifier.halfHigh(pull, onBack != null) else Modifier)
                .onSizeChanged { pull.height = it.height.coerceAtLeast(1) }
                .graphicsLayer { translationY = away.value * size.height + pull.by }
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(Raised)
                // Touches stay in it, without it being something to press.
                .pointerInput(Unit) { detectTapGestures {} }
                .semantics { paneTitle = title }
                .nestedScroll(pull)
                .then(if (tall) Modifier.fillMaxHeight() else if (half) Modifier else scrolls)
                // What scrolls by itself goes on under the system's bar.
                .then(if (half) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(bottom = 16.dp))
                .padding(start = 16.dp, end = 16.dp, top = 10.dp),
        ) {
            // By this it's pulled down.
            Column((if (tall || half) scrolls else Modifier).fillMaxWidth()) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(CircleShape).background(Palette.foreground.copy(alpha = 0.3f)))
                Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp).heightIn(min = 48.dp).graphicsLayer { alpha = shown() }) {
                    Column(Modifier.align(Alignment.Center).padding(horizontal = 52.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(title, Modifier.semantics { heading() }, style = Sans.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center), maxLines = 6, overflow = TextOverflow.Ellipsis)
                        if (about != null) BasicText(about, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint, textAlign = TextAlign.Center))
                    }
                    if (onBack != null) {
                        RoundButton(Mark.Back, stringResource(R.string.chat_back), Palette.foreground, onClick = onBack)
                    } else {
                        RoundButton(Mark.Close, stringResource(R.string.chat_close), Palette.foreground, glyph = 16) { scope.launch { pull.leave() } }
                    }
                }
            }
            CompositionLocalProvider(LocalGrow provides { scope.launch { pull.grow() } }) { content() }
        }
    }
}

private fun Modifier.halfHigh(
    pull: Pull,
    /** No lower than it was. */
    stays: Boolean,
) =
    layout { it, limits ->
        val whole = limits.maxHeight
        val at = (whole * HALF).toInt()
        val now = (at + pull.up.toInt()).coerceAtMost(whole)
        val drawn = it.measure(limits.copy(minHeight = if (stays) pull.height.coerceAtMost(now) else 0, maxHeight = now))
        pull.room = (if (drawn.height < now) drawn.height - at else whole - at).coerceAtLeast(0).toFloat()
        layout(drawn.width, drawn.height) { drawn.place(0, 0) }
    }

/** Under the button at the end of a screen's top row: call it last in a Box that fills the screen. */
@Composable
internal fun DropMenu(
    name: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    // Put away, it goes back into its button; when something in it is chosen, that's what comes.
    var leaving by remember { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismiss)
    BackHandler { leaving = true }
    val there = remember { Animatable(0f) }
    LaunchedEffect(leaving) {
        there.animateTo(if (leaving) 0f else 1f, tween(if (leaving) 120 else 160, easing = FastOutSlowInEasing))
        if (leaving) dismiss()
    }
    val close = stringResource(R.string.chat_close)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null, role = Role.Button) { leaving = true }.semantics { contentDescription = close })
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars))
                .padding(top = 60.dp, start = 12.dp, end = 12.dp, bottom = 12.dp)
                .graphicsLayer {
                    alpha = there.value
                    scaleX = 0.85f + 0.15f * there.value
                    scaleY = scaleX
                    transformOrigin = TransformOrigin(1f, 0f)
                }.shadow(8.dp, RoundedCornerShape(24.dp))
                // Lighter than the cards it lies over.
                .background(Palette.foreground.copy(alpha = 0.15f).compositeOver(Palette.background))
                .pointerInput(Unit) { detectTapGestures {} }
                .semantics { paneTitle = name }
                .verticalScroll(rememberScrollState())
                .widthIn(min = 200.dp, max = 320.dp)
                .width(IntrinsicSize.Max)
                .padding(6.dp),
            content = content,
        )
    }
}

@Composable
internal fun SheetHeading(text: String) = BasicText(text, Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 6.dp).semantics { heading() }, style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))

@Composable
internal fun Choice(
    title: String,
    about: String?,
    on: Boolean,
    onClick: () -> Unit,
) = Choice(title, about, on, one = false, onClick = onClick)

/** [one]: of several to pick from, rather than a way somewhere. */
@Composable
internal fun Choice(
    title: String,
    about: String?,
    on: Boolean,
    one: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Palette.accent.copy(alpha = 0.22f) else Color.Transparent).then(if (one) Modifier.selectable(on, role = Role.RadioButton, onClick = onClick) else Modifier.semantics { if (on) selected = true }.clickable(role = Role.Button, onClick = onClick)).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(title, style = Sans.copy(fontWeight = FontWeight.Medium))
            // Plain on the chosen one's color, too.
            if (!about.isNullOrEmpty()) BasicText(about, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = if (on) Palette.foreground.copy(alpha = 0.9f) else Faint))
        }
        // Its place is kept, so the words don't move.
        if (one) Box(Modifier.padding(start = 10.dp).size(18.dp)) { if (on) Glyph(Mark.Check, Palette.foreground, 18) } else if (on) Glyph(Mark.Check, Palette.accent, 18)
    }
}

@Composable
internal fun Switch(
    title: String,
    on: Boolean,
    about: String? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            BasicText(title, style = Sans)
            if (about != null) BasicText(about, style = Sans.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Faint))
        }
        Toggle(on, null)
    }
}

@Composable
internal fun Toggle(
    on: Boolean,
    onClick: (() -> Unit)?,
) = Box(
    Modifier
        .size(52.dp, 32.dp)
        .clip(CircleShape)
        .background(if (on) Palette.accent else Palette.foreground.copy(alpha = 0.18f))
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(4.dp),
    contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
) { Box(Modifier.size(24.dp).clip(CircleShape).background(Palette.background)) }

/** Fork: a state's color, beside its words. */
@Composable
internal fun Spot(
    color: Color,
    size: Int = 8,
) = Box(Modifier.size(size.dp).clip(CircleShape).background(color))

@Composable
internal fun Pulse(
    color: Color = Tone.working,
    size: Int = 10,
) {
    val strength by rememberInfiniteTransition().animateFloat(0.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse))
    Box(Modifier.size(size.dp).alpha(strength).clip(CircleShape).background(color))
}

/** Someone's at it: a drop comes apart into two, which go round each other and run together again, as in Claude Duet. */
@Composable
internal fun Dots(color: Color = Palette.accent) {
    val turn by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)))
    Box(
        Modifier.size(18.dp).drawBehind {
            // Apart for most of the turn, one for the rest of it.
            val apart = ((0.62f - cos(2 * Math.PI * turn).toFloat()) / 1.62f).coerceAtLeast(0f)
            val angle = 2 * Math.PI * (turn + 0.12 * sin(2 * Math.PI * turn))
            // As much of it in two as in one.
            val r = size.width * (0.27f - 0.075f * apart)
            val off = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * (size.width * 0.3f * apart)
            drawCircle(color, r, center + off)
            drawCircle(color, r, center - off)
            neck(center + off, center - off, r)?.let { drawPath(it, color) }
        },
    )
}

/** What still holds two drops of the same size together, thinner the further apart they are. */
private fun neck(
    one: Offset,
    other: Offset,
    r: Float,
): Path? {
    val gap = (other - one).getDistance()
    if (gap < r * 0.05f || gap > r * 2.9f) return null
    val along = (other - one) / gap
    val across = Offset(-along.y, along.x)
    // Where it leaves each of them: at their widest while they're one, near each other's side when it's about to break.
    val far = (gap / (r * 2.9f)).coerceIn(0f, 1f)
    val from = Math.PI / 2 * (1 - 0.45 * far)
    val reach = along * (r * cos(from).toFloat())
    val wide = across * (r * sin(from).toFloat())
    val thin = (one + other) / 2f
    val waist = across * (r * (1f - far) * (1f - far * 0.4f))
    return Path().apply {
        moveTo((one + reach + wide).x, (one + reach + wide).y)
        quadraticTo((thin + waist).x, (thin + waist).y, (other - reach + wide).x, (other - reach + wide).y)
        lineTo((other - reach - wide).x, (other - reach - wide).y)
        quadraticTo((thin - waist).x, (thin - waist).y, (one + reach - wide).x, (one + reach - wide).y)
        close()
    }
}

/** So large that words need the room others would share with them. */
internal val largeText: Boolean
    @Composable get() = LocalDensity.current.fontScale > 1.3f

/** For how long it has gone on, in words: 4 с, 2 мин 48 с. */
@Composable
internal fun lasts(at: Long): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val seconds = ((now - at) / 1000).coerceAtLeast(0).toInt()
    return if (seconds < 60) stringResource(R.string.chat_seconds, seconds) else if (seconds < 3600 && !largeText) stringResource(R.string.chat_minutes_seconds, seconds / 60, seconds % 60) else duration(now - at)
}

/** A line that goes out softly where there's no more room for it. */
@Composable
internal fun OneLine(
    text: AnnotatedString,
    modifier: Modifier,
    style: TextStyle,
) {
    if (largeText) return BasicText(text, modifier, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
    var cut by remember { mutableStateOf(false) }
    BasicText(
        text,
        modifier.graphicsLayer { compositingStrategy = if (cut) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
            drawContent()
            if (cut) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), size.width - 40.dp.toPx(), size.width), blendMode = BlendMode.DstIn)
        },
        style = style,
        onTextLayout = { cut = it.hasVisualOverflow },
        softWrap = false,
        maxLines = 1,
        overflow = TextOverflow.Clip,
    )
}

/** Around what belongs together, and lighter than a card. */
@Composable
internal fun Modifier.outlined() = RoundedCornerShape(16.dp).let { clip(it).border(1.dp, Palette.foreground.copy(alpha = 0.14f), it) }

/** Between two rows of such. */
@Composable
internal fun Modifier.lineAbove(there: Boolean): Modifier {
    val color = Palette.foreground.copy(alpha = 0.1f)
    return if (there) drawBehind { drawRect(color, size = Size(size.width, 1.dp.toPx())) } else this
}

/** Minutes and seconds from [at], counting on. */
@Composable
internal fun since(at: Long): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    return ((now - at) / 1000).coerceAtLeast(0).let { "%d:%02d".format(it / 60, it % 60) }
}

@Composable
internal fun Chip(
    text: String,
    on: Boolean = false,
    onClick: () -> Unit,
) {
    Box(Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) Palette.accent else Container).semantics { if (on) selected = true }.clickable(role = Role.Button, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        BasicText(text, Modifier.widthIn(max = 220.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 19.sp, color = if (on) Palette.background else Palette.foreground), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A few plain words of what something means. */
@Composable
internal fun Meaning(text: String) = BasicText(text, Modifier.padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 8.dp), style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))

@Composable
internal fun Meter(
    title: String,
    value: String,
    percent: Int,
) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(title, Modifier.padding(end = 12.dp), style = Sans.copy(fontSize = 15.sp, lineHeight = 20.sp))
            BasicText(value, style = Sans.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Faint))
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Palette.foreground.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(percent.coerceIn(0, 100) / 100f).fillMaxHeight().clip(CircleShape).background(fullness(percent)))
        }
    }
}

internal fun folderName(cwd: String) = cwd.replaceFirst("/root", "~")

/** Fork: the app's words, which name Claude, about [who]. */
@Composable
internal fun wordsOf(
    who: ChatWho,
    id: Int,
) = who.said(stringResource(id))

/** Its picture, as Linux's apps have it, for where its name is known or said. */
@Composable
internal fun WhoMark(
    who: ChatWho,
    size: Int,
    said: String? = who.title,
) {
    val context = LocalContext.current
    val picture = remember(who) { context.assets.open("icons/agent-${who.bin}.png").use(BitmapFactory::decodeStream).asImageBitmap() }
    Image(picture, said, Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.28f).dp)), filterQuality = FilterQuality.High)
}

@Composable
internal fun WhoAction(
    who: ChatWho,
    onClick: () -> Unit,
) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(18.dp),
) {
    WhoMark(who, 32, null)
    BasicText(who.title, style = Sans)
}
