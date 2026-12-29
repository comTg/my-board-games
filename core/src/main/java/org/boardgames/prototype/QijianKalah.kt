package org.boardgames.prototype

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val WoodRim = Color(0xFF412416)
private val WoodFace = Color(0xFFAB683D)
private val WoodShine = Color(0xFFE9A867)
private val WoodGrain = Color(0xFF965735)
private val PitDark = Color(0xFF402820)
private val PitFloor = Color(0xFF603B2B)
private val LandingGold = Color(0xFFFFE18A)
private val LastCopper = Color(0xFFF0A664)
private val RedSeed = Color(0xFFFF9471)
private val BlueSeed = Color(0xFF9DDCF2)

// Physical columns include both stores; blue's view is a 180° rotation of the red view.
private fun viewPit(row: Int, column: Int, flipped: Boolean): Int = when (column) {
    0 -> if (flipped) 6 else 13
    7 -> if (flipped) 13 else 6
    else -> if (row == 0) (if (flipped) 6 else 13) - column
        else column - 1 + if (flipped) 7 else 0
}

private fun pitName(pit: Int): String = (if (pit < 7) "红" else "蓝") +
    if (pit % 7 == 6) "仓" else "坑${pit % 7 + 1}"

@Composable
internal fun KalahTable(match: QijianMatch, position: KalahPosition, enabled: Boolean, select: (Int?) -> Unit) {
    val last = match.last
    val flipped = match.myStone == 2
    val legal = remember(position, enabled) { if (enabled) position.legalMoves else emptySet() }
    val candidate = match.candidate?.takeIf { it in legal }
    val preview = remember(position, candidate) { candidate?.let(position::play) }
    val previewRoute = remember(position, candidate) {
        if (candidate == null) emptySet() else buildSet {
            KalahRules.sow(candidate, position.board[candidate], position.turn) { add(it) }
        }
    }
    var invalid by remember(position, enabled) { mutableStateOf<String?>(null) }
    // Local function references can compare equal even when the captured turn has changed.
    // Keep actual lambdas current so a player who started out waiting can tap on their turn.
    val latestTap by rememberUpdatedState<(Int) -> Unit> { pit ->
        if (enabled) {
            invalid = when {
                pit in legal -> null
                pit % 7 == 6 -> "不能从仓里取种"
                pit !in KalahRules.pits(position.turn) -> "只能选己方的坑"
                else -> "这坑没有种子"
            }
            select(pit.takeIf { it in legal })
        }
    }
    val latestCancel by rememberUpdatedState<() -> Unit> {
        if (enabled) {
            invalid = null
            select(null)
        }
    }
    val route = remember(position, last) {
        if (last == null || last !in 0..12 || last == 6) emptyList() else buildList {
            KalahRules.sow(last, position.lastSown, if (last < 6) 1 else 2) { add(it) }
        }
    }
    val pulse = remember { Animatable(1f) }
    var seenPosition by remember { mutableStateOf(position) }
    LaunchedEffect(position, route) {
        val animate = position.moveCount == seenPosition.moveCount + 1 && route.isNotEmpty()
        seenPosition = position
        pulse.snapTo(1f)
        if (animate) {
            pulse.snapTo(0f)
            pulse.animateTo(1f, tween((route.size * 55).coerceIn(220, 720), easing = LinearEasing))
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SowingTrack(3 - match.myStone, right = false)
        Box(Modifier.fillMaxWidth().heightIn(min = 154.dp, max = 330.dp).aspectRatio(1.65f)
            .semantics {
                contentDescription = "播棋棋盘"
                if (candidate != null) customActions = listOf(CustomAccessibilityAction("取消预选") { latestCancel(); true })
            }
            .then(if (enabled) Modifier.pointerInput(flipped) {
                detectTapGestures(onLongPress = { latestCancel() }, onTap = { at ->
                    val row = if (at.y < size.height / 2f) 0 else 1
                    val col = (at.x * 8 / size.width).toInt().coerceIn(0, 7)
                    latestTap(viewPit(row, col, flipped))
                })
            } else Modifier)) {
            Canvas(Modifier.matchParentSize()) {
                val flash = route.getOrNull((pulse.value * route.size).toInt()).takeIf { preview == null }
                drawKalahWood(flipped, legal, candidate, previewRoute, preview?.lastLanding,
                    preview?.lastLanding?.takeIf { preview.lastCaptured > 0 }?.let { 12 - it },
                    last, position.lastLanding, flash)
            }
            Row(Modifier.fillMaxSize()) {
                for (column in 0..7) Column(Modifier.weight(1f).fillMaxHeight()) {
                    val store = column == 0 || column == 7
                    for (row in 0 until if (store) 1 else 2) {
                        val pit = viewPit(row, column, flipped)
                        val count = position.board[pit]
                        val picked = candidate == pit
                        val status = when {
                            preview?.lastLanding == pit -> "，预计末粒落点"
                            picked -> "，已选中"
                            pit == last -> "，上手起坑"
                            position.lastLanding == pit -> "，上手末粒"
                            pit in legal -> "，可播种"
                            else -> ""
                        }
                        val tone = if (pit < 7) RedSeed else BlueSeed
                        Box(Modifier.weight(1f).fillMaxWidth().semantics(mergeDescendants = true) {
                            contentDescription = "${pitName(pit)}，${count}粒$status"
                            if (pit in legal) {
                                role = Role.Button
                                selected = picked
                                onClick(label = if (picked) "确认播种" else "预览播种") { latestTap(pit); true }
                            }
                        }) {
                            Canvas(Modifier.matchParentSize()) { drawSeeds(count, tone) }
                            // The exact count is exposed by the cell's description, not a separate focus stop.
                            Text(count.toString(), Modifier.align(Alignment.Center)
                                .padding(top = if (store) 34.dp else 28.dp).clearAndSetSemantics { },
                                color = tone, fontSize = 13.sp, lineHeight = 14.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        SowingTrack(match.myStone, right = true)
        if (enabled) {
            val hint = invalid ?: when {
                candidate != null && preview != null -> {
                    val detail = when {
                        preview.endedByMoveLimit -> "达手数上限"
                        preview.winner != null -> "本手清盘"
                        preview.lastCaptured > 0 -> "收${preview.lastCaptured}粒"
                        preview.turn == position.turn -> "进仓再播"
                        else -> "末粒到${pitName(checkNotNull(preview.lastLanding))}"
                    }
                    "播${position.board[candidate]}粒 · $detail"
                }
                last != null && position.lastCaptured > 0 -> "上手收${position.lastCaptured}粒 · 选坑播种"
                last != null && position.lastLanding == KalahRules.store(position.turn) -> "末粒进仓 · 再播一次"
                else -> "点坑预览，再点播种"
            }
            Text(hint, Modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = if (invalid == null) LandingGold else RedSeed, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// The local row always sows right, even when the board is rotated for blue.
@Composable
private fun SowingTrack(side: Int, right: Boolean) {
    val color = if (side == 1) RedSeed else BlueSeed
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        val label = if (right) Alignment.CenterEnd else Alignment.CenterStart
        Text(pitName(KalahRules.store(side)), Modifier.align(label).padding(horizontal = 6.dp),
            color = color, style = QType.caption)
        Canvas(Modifier.fillMaxWidth(.75f).height(12.dp)) {
            val step = size.height / 5
            val dir = if (right) 1 else -1
            for (i in 0..5) {
                val x = (i + .5f) * size.width / 6
                drawRect(color, Offset(x - 3 * step, 2 * step), Size(6 * step, step))
                for (j in 1..2) {
                    val left = x + dir * (2.5f - j) * step - step / 2
                    drawRect(color, Offset(left, (2 - j) * step), Size(step, step))
                    drawRect(color, Offset(left, (2 + j) * step), Size(step, step))
                }
            }
        }
    }
}

private fun DrawScope.drawKalahWood(
    flipped: Boolean, legal: Set<Int>, candidate: Int?, route: Set<Int>, landing: Int?, capture: Int?,
    last: Int?, lastLanding: Int?, flash: Int?,
) {
    val col = size.width / 8f
    val row = size.height / 2f
    val px = (col / 18).coerceAtLeast(1f)
    fun slab(x: Float, y: Float, w: Float, h: Float, bevel: Float, color: Color) {
        drawRect(color, Offset(x + bevel, y), Size(w - bevel * 2, h))
        drawRect(color, Offset(x, y + bevel), Size(w, h - bevel * 2))
    }
    slab(0f, 0f, size.width, size.height, px * 2, WoodRim)
    slab(px, px, size.width - px * 2, size.height - px * 4, px * 2, WoodFace)
    drawRect(WoodShine, Offset(3 * px, px), Size(size.width - 6 * px, px))
    for (grain in 0..13) {
        val x = (grain * 41 % 131 + 5) * size.width / 150f
        val y = (grain * 19 % 89 + 4) * size.height / 100f
        drawRect(if (grain % 3 == 0) WoodShine else WoodGrain, Offset(x, y), Size(px * (4 + grain % 7), px / 2))
    }
    drawRect(WoodRim.copy(alpha = .55f), Offset(col, row - px / 2), Size(6 * col, px))
    for (column in 0..7) {
        val store = column == 0 || column == 7
        for (r in 0 until if (store) 1 else 2) {
            val pit = viewPit(r, column, flipped)
            val tone = if (pit < 7) RedSeed else BlueSeed
            val x = column * col + px * 1.1f
            val y = r * row + px * 2.5f
            val w = col - px * 2.2f
            val h = (if (store) size.height else row) - px * (if (store) 7 else 5)
            val edge = when (pit) {
                landing, flash -> LandingGold
                candidate -> Color(0xFFFFF1BA)
                capture -> RedSeed
                last, lastLanding -> LastCopper
                in route -> WoodShine
                else -> WoodRim
            }
            val border = if (pit == landing || pit == candidate || pit == flash) px * 1.6f else px
            slab(x, y + px, w, h, px * 2, WoodShine.copy(alpha = .75f))
            slab(x, y, w, h, px * 2, edge)
            slab(x + border, y + border, w - 2 * border, h - 2 * border, px * 1.3f, PitDark)
            slab(x + 2 * px, y + 3 * px, w - 4 * px, h - 5 * px, px, PitFloor)
            if (store || pit in legal || pit == last || pit == landing) {
                val mark = when (pit) {
                    landing -> LandingGold
                    last -> LastCopper
                    else -> tone
                }
                val width = if (store) w / 2 else px * 2
                drawRect(mark, Offset(x + (w - width) / 2, y + 2 * px), Size(width, px))
            }
        }
    }
}

private fun DrawScope.drawSeeds(count: Int, color: Color) {
    val grain = minOf(size.width / 20, size.height / 35)
    val cap = count.coerceAtMost(9)
    val columns = if (cap <= 4) 2 else 3
    val rows = (cap + columns - 1) / columns
    repeat(cap) { i ->
        val row = i / columns
        val slots = minOf(cap - columns * row, columns)
        val x = center.x + (i % columns - (slots - 1) / 2f) * 4.8f * grain - grain * 1.8f
        val y = center.y - ((rows - row) * 4.5f + 1) * grain
        drawRect(PitDark, Offset(x, y + grain), Size(4 * grain, 2.6f * grain))
        drawRect(color, Offset(x, y + grain), Size(3.6f * grain, 1.8f * grain))
        drawRect(color, Offset(x + grain, y), Size(1.8f * grain, 3.6f * grain))
        drawRect(Color(0xFFFFF3D0), Offset(x + grain * .8f, y + grain * .8f), Size(grain, grain))
    }
}
