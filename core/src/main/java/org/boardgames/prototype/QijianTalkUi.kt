package org.boardgames.prototype

import android.graphics.Bitmap
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where one player sits on the page, in root pixels. [inset] is the piece that marks the speaker and stays visible. */
internal class TalkSeat(val key: Any, val bounds: Rect, val inset: Dp)

/** One picture above the page: the small one over the seats, or the large one over everything. */
@Stable
internal class TalkLayer {
    /** A picture to draw away from the main thread; it only counts if its effect is still the current one afterwards. */
    class Frame(val effect: TalkEffect, val pixels: TalkPixels, val bitmap: Bitmap, val t: Float, val wipe: Float) {
        fun draw() {
            pixels.clear()
            effect.draw(pixels, t)
            pixels.dissolve(wipe)
            bitmap.setPixels(pixels.buf, 0, pixels.w, 0, 0, pixels.w, pixels.h)
        }
    }

    var effect by mutableStateOf<TalkEffect?>(null)
        private set
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    var pixels: TalkPixels? = null
        private set
    // One is on screen and one may still be on its way there, so the next frame goes into a third.
    private var bitmaps = emptyList<Bitmap>()
    private var turn = 0
    private var last = 0L
    private var age = 0f
    private var wipe = 0f
    private var wiping = false
    private var felt = false

    fun resize(w: Int, h: Int) {
        stop()
        pixels = TalkPixels(w, h)
        bitmaps = List(3) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
    }

    fun start(next: TalkEffect) {
        stop()
        last = 0
        age = 0f
        wipe = 0f
        wiping = false
        felt = false
        effect = next
    }

    fun wipe() { wiping = true }

    fun stop() {
        effect = null
        image = null
    }

    /**
     * Moves on to [now]. A slow frame, such as the very first one, slows the picture down instead of skipping its flight.
     * With [still] the landed picture just appears, waits and leaves.
     */
    fun next(now: Long, still: Boolean): Frame? {
        val current = effect ?: return null
        val step = if (last == 0L) 0f else min((now - last) / 1e9f, LONGEST_STEP)
        last = now
        age += step
        if (wiping) wipe += step / WIPE
        if (wipe >= 1 || age >= (if (still) STILL else current.length)) {
            stop()
            return null
        }
        turn = (turn + 1) % bitmaps.size
        return Frame(current, pixels ?: return null, bitmaps[turn], if (still) current.still else age, wipe)
    }

    /** Returns true once, when the picture lands. */
    fun show(frame: Frame): Boolean {
        if (frame.effect !== effect) return false
        image = frame.bitmap.asImageBitmap()
        if (felt || frame.t < frame.effect.hit) return false
        felt = true
        return true
    }

    private companion object {
        const val LONGEST_STEP = 1 / 15f
        const val WIPE = .16f
        const val STILL = 1.6f
    }
}

/** Runs the pictures of the match page and knows where they start and land. */
@Stable
internal class TalkStage {
    val seats = mutableStateMapOf<Boolean, TalkSeat>()
    /** The page between the app bar and the tray; bubbles stay inside it when a seat is scrolled away. */
    var viewport by mutableStateOf(Rect.Zero)
    var shake by mutableStateOf(Offset.Zero)
        private set
    var heard by mutableStateOf<TalkLine?>(null)
        private set
    var cell by mutableIntStateOf(0)
        private set
    val near = TalkLayer()
    val full = TalkLayer()
    val busy get() = near.effect != null || full.effect != null

    /** Cells are 3dp on phones and grow with the short side, so tablets get the same picture, only larger. */
    fun resize(size: IntSize, density: Density) {
        if (size.width == 0 || size.height == 0) return
        val short = min(size.width, size.height) / density.density
        cell = max(1, (max(3f, short / 140) * density.density).roundToInt())
        for (layer in listOf(near, full)) {
            layer.resize(ceil(size.width / cell.toFloat()).toInt(), ceil(size.height / cell.toFloat()).toInt())
        }
        heard = null
        shake = Offset.Zero
    }

    private fun seat(mine: Boolean): TalkPoint {
        val at = seats[mine]?.bounds?.center ?: Offset(viewport.center.x, if (mine) viewport.bottom else viewport.top)
        val y = if (viewport.isEmpty) at.y else at.y.coerceIn(viewport.top, viewport.bottom)
        return TalkPoint(at.x / cell, y / cell)
    }

    /** The sender only sees a small one, on the seat it was meant for, so the board stays clear. */
    fun send(line: TalkLine, tile: Offset) {
        val from = TalkPoint(tile.x / max(1, cell), tile.y / max(1, cell))
        start(near, line, from, seat(mine = line.kind != TalkKind.THROWN), large = false)
    }

    fun receive(line: TalkLine, large: Boolean) {
        start(if (large) full else near, line, seat(mine = false), seat(mine = line.kind == TalkKind.THROWN), large)
        heard = line
    }

    private fun start(layer: TalkLayer, line: TalkLine, from: TalkPoint, to: TalkPoint, large: Boolean) {
        val px = layer.pixels ?: return
        layer.start(TalkEffect.of(line, px.w, px.h, from, to, large, (System.nanoTime() and 0xffff).toInt()))
    }

    fun wipe() = full.wipe()

    fun stop() {
        near.stop()
        full.stop()
        heard = null
        shake = Offset.Zero
    }

    /** Plays until nothing is left. Only the drawing leaves the main thread, one frame at a time. */
    suspend fun play(still: Boolean, landed: () -> Unit) {
        while (busy) {
            val now = withFrameNanos { it }
            val frames = listOf(near, full).mapNotNull { layer -> layer.next(now, still)?.let { layer to it } }
            withContext(Dispatchers.Default) { frames.forEach { it.second.draw() } }
            for ((layer, frame) in frames) if (layer.show(frame) && layer === full) landed()
            shake = if (still) Offset.Zero else frames.fold(Offset.Zero) { sum, (_, frame) ->
                if (frame.wipe > 0) sum else sum + frame.effect.shake(frame.t)
            }
        }
        heard = null
    }
}

internal val LocalTalkStage = staticCompositionLocalOf<TalkStage?> { null }

/** Marks where a player sits. A page without seats in view still works: lines then come from its edges. */
internal fun Modifier.talkSeat(mine: Boolean, inset: Dp = 0.dp): Modifier = composed {
    val stage = LocalTalkStage.current
    val key = remember { Any() }
    DisposableEffect(stage, mine) {
        onDispose { if (stage?.seats?.get(mine)?.key === key) stage.seats.remove(mine) }
    }
    onGloballyPositioned { at: LayoutCoordinates ->
        // Unclipped, so a seat that is scrolled away keeps its size.
        val corner = at.positionInRoot()
        val bounds = Rect(corner, Size(at.size.width.toFloat(), at.size.height.toFloat()))
        if (stage != null && stage.seats[mine]?.bounds != bounds) stage.seats[mine] = TalkSeat(key, bounds, inset)
    }
}

internal fun Modifier.talkViewport(stage: TalkStage): Modifier = onGloballyPositioned { stage.viewport = it.boundsInRoot() }

/** The page is knocked about by a hit; the picture on the glass is not. */
internal fun Modifier.talkShake(stage: TalkStage): Modifier = graphicsLayer {
    translationX = stage.shake.x * density
    translationY = stage.shake.y * density
}

/** Covers the whole window, but only takes touches while something is stuck to the glass. */
@Composable
internal fun BoxScope.TalkOverlay(stage: TalkStage, talk: TalkState, played: (Int) -> Unit) {
    val density = LocalDensity.current
    val view = LocalView.current
    val resolver = LocalContext.current.contentResolver
    val still = remember(stage.busy) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    DisposableEffect(stage) { onDispose { stage.stop() } }
    LaunchedEffect(talk.incoming, stage.cell, talk.large) {
        val shot = talk.incoming
        if (shot != null && stage.cell > 0) {
            stage.receive(shot.line, talk.large)
            played(shot.id)
        }
    }
    LaunchedEffect(stage.busy) {
        stage.play(still) { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    }
    Canvas(Modifier.matchParentSize().onSizeChanged { stage.resize(it, density) }) {
        for (layer in listOf(stage.near, stage.full)) {
            layer.image?.let {
                drawImage(it, dstSize = IntSize(it.width * stage.cell, it.height * stage.cell), filterQuality = FilterQuality.None)
            }
        }
    }
    talk.theirs?.let { key(it.id) { TalkWords(stage, it, mine = false) } }
    talk.mine?.let { key(it.id) { TalkWords(stage, it, mine = true) } }
    stage.heard?.let { line ->
        val covered = stage.full.effect != null
        // One tap wipes the glass, and never reaches the board hidden underneath.
        Box((if (covered) Modifier.matchParentSize().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume()
                stage.wipe()
                do {
                    val event = awaitPointerEvent()
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        } else Modifier.size(1.dp)).semantics {
            contentDescription = "对手：${line.text}"
            liveRegion = LiveRegionMode.Polite
            if (covered) onClick("擦掉") { stage.wipe(); true }
        })
    }
}

/** A bubble over the speaker's name; the piece beside it shows who is talking. */
@Composable
private fun TalkWords(stage: TalkStage, bubble: TalkBubble, mine: Boolean) {
    val seat = stage.seats[mine]
    val density = LocalDensity.current
    val face = if (bubble.fault) Q.ochre else if (mine) Q.green else Color(0xFFFFF4DC)
    val grown = remember { Animatable(.7f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, tween(120)) }
    val view = stage.viewport
    val bounds = seat?.bounds ?: Rect(Offset(view.center.x - with(density) { 90.dp.toPx() }, if (mine) view.bottom else view.top),
        with(density) { Size(180.dp.toPx(), 46.dp.toPx()) })
    val inset = with(density) { (seat?.inset ?: 0.dp).toPx() }
    val top = if (view.isEmpty) bounds.top else bounds.top.coerceIn(view.top, max(view.top, view.bottom - bounds.height))
    Box(Modifier.offset { IntOffset((bounds.left + inset).roundToInt(), top.roundToInt()) }
        .size(with(density) { (bounds.width - inset).toDp() }, with(density) { bounds.height.toDp() })
        .graphicsLayer { scaleX = grown.value; scaleY = grown.value }
        .drawBehind {
            // A pixel tail pointing back at the piece, then a body whose corners are too small to let the name show through.
            val step = 2.dp.toPx()
            val middle = size.height / 2
            for (i in 0 until 2) drawRect(face, Offset(i * step, middle - (i + 1) * step), Size(step + 1, (i + 1) * 2 * step))
            drawRect(face, Offset(2 * step, step), Size(size.width - 2 * step, size.height - 2 * step))
            drawRect(face, Offset(3 * step, 0f), Size(size.width - 4 * step, size.height))
        }
        .padding(start = 8.dp, end = 6.dp)
        .clearAndSetSemantics {
            contentDescription = if (bubble.fault) bubble.text else "${if (mine) "你" else "对手"}说：${bubble.text}"
            if (!mine || bubble.fault) liveRegion = LiveRegionMode.Polite
        }, contentAlignment = Alignment.Center) {
        Text(bubble.text, color = Color(0xFF2B2440), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2,
            fontSize = if (bubble.fault) 13.sp else 16.sp, lineHeight = if (bubble.fault) 17.sp else 20.sp)
    }
}

/** Two rows of pictures and two of words. The bar on top runs down while the next throw is cooling. */
@Composable
internal fun TalkTray(talk: TalkState, send: (TalkLine, Offset) -> Unit) {
    var wait by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(talk.readyAt) {
        while (true) {
            wait = clamp((talk.readyAt - System.currentTimeMillis()) / QijianTalk.COOLDOWN.toFloat())
            if (wait == 0f) break
            withFrameNanos { }
        }
    }
    val cooled by remember { derivedStateOf { wait == 0f } }
    val narrow = LocalConfiguration.current.screenWidthDp < 350
    Column(Modifier.fillMaxWidth().background(Q.bar).drawBehind {
        drawRect(Q.line, size = Size(size.width, 1.dp.toPx()))
        drawRect(Q.gold, size = Size(size.width * wait, 2.dp.toPx()))
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(horizontal = 12.dp).padding(top = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            val (drawn, words) = TalkLine.entries.partition { it.drawn }
            for (row in drawn.chunked(if (narrow) 4 else 6)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (line in row) TalkTile(line, cooled, Modifier.weight(1f)) { send(line, it) }
            }
            for (row in words.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (line in row) Box(Modifier.weight(1f).heightIn(min = 48.dp).qPanel(Q.surface2, depth = 0.dp)
                    .clickable(role = Role.Button) { send(line, Offset.Zero) }.padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center) {
                    // Balanced, so four characters in large text split two and two.
                    Text(line.text, color = Q.ink, textAlign = TextAlign.Center,
                        style = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp, lineBreak = LineBreak.Heading))
                }
            }
        }
    }
}

@Composable
private fun TalkTile(line: TalkLine, enabled: Boolean, modifier: Modifier, onClick: (Offset) -> Unit) {
    val image = remember(line) { Bitmap.createBitmap(TalkSprites.of(line), 16, 16, Bitmap.Config.ARGB_8888).asImageBitmap() }
    var center by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.height(54.dp).onGloballyPositioned { center = it.boundsInRoot().center }
        .qPanel(Q.surface, depth = 0.dp)
        .clickable(enabled = enabled, role = Role.Button) { onClick(center) }
        .semantics { contentDescription = line.text }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(38.dp)) {
            // Whole pixels only, or some columns of the icon come out wider than others.
            val scale = max(1, (size.minDimension / 16).toInt())
            val left = ((size.width - 16 * scale) / 2).roundToInt()
            drawImage(image, dstOffset = IntOffset(left, left), dstSize = IntSize(16 * scale, 16 * scale),
                alpha = if (enabled) 1f else .32f, filterQuality = FilterQuality.None)
        }
    }
}

@Composable
internal fun TalkSwitch(large: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(large, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text("好友的大动画", Modifier.weight(1f), color = Q.ink, style = QType.headline)
        Box(Modifier.size(42.dp, 24.dp).background(if (large) Q.green else Q.line).padding(1.dp)
            .background(if (large) Q.leaf else Q.surface3).padding(4.dp),
            contentAlignment = if (large) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(14.dp).background(if (large) Q.green else Q.muted))
        }
    }
}
