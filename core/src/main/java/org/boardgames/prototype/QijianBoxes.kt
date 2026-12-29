package org.boardgames.prototype

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val CanvasUnits = 128f
private const val GridStart = 12f
private const val Pitch = 26f
private val Rim = Color(0xFF653B30)
private val Groove = Color(0xFFA97850)
private val Honey = Color(0xFFFFBC4F)
private val Cream = Color(0xFFFFF0CB)
private val RedDye = Color(0xFFAB3F46)
private val BlueDye = Color(0xFF34638E)
private val RedJam = Color(0xFFFFBC9A)
private val BlueJam = Color(0xFFA7D3E6)

private fun dye(side: Int) = if (side == 1) RedDye else BlueDye
private fun glaze(side: Int) = if (side == 1) RedJam else BlueJam
private fun sideName(side: Int) = if (side == 1) "红方" else "蓝方"
private fun edgeStart(edge: Int) = Offset(GridStart + Pitch * BoxesRules.column(edge), GridStart + Pitch * BoxesRules.row(edge))
private fun edgeLabel(edge: Int): String {
    val row = BoxesRules.row(edge)
    val col = BoxesRules.column(edge)
    return if (BoxesRules.vertical(edge)) "${'A' + col}${row + 1}至${'A' + col}${row + 2}竖边"
    else "${'A' + col}${row + 1}至${'A' + col + 1}${row + 1}横边"
}

private fun edgeAt(point: Offset): Int? {
    var best: Int? = null
    var distance = 8.5f * 8.5f
    for (edge in 0 until BoxesRules.EDGES) {
        val delta = point - edgeStart(edge)
        val vertical = BoxesRules.vertical(edge)
        val along = if (vertical) delta.y else delta.x
        // Stay clear of the dots, where the intended orientation is ambiguous.
        if (along !in 5f..(Pitch - 5f)) continue
        val across = if (vertical) delta.x else delta.y
        val squared = across * across
        if (squared < distance) {
            best = edge
            distance = squared
        } else if (squared == distance) {
            best = null
        }
    }
    return best
}

@Composable
internal fun BoxesTable(match: QijianMatch, position: BoxesPosition, enabled: Boolean, select: (Int?) -> Unit) {
    val candidate = match.candidate?.takeIf { enabled && it in position.legalMoves }
    val preview = remember(position, candidate) { candidate?.let(position::play) }
    val gain = preview?.let { next -> next.cells.indices.count { position.cells[it] == 0 && next.cells[it] != 0 } } ?: 0
    var illegal by remember(position, enabled) { mutableStateOf<Int?>(null) }
    val handleTap by rememberUpdatedState<(Int?) -> Unit>({ edge ->
        if (enabled) {
            val next = edge?.takeIf { it in position.legalMoves }
            illegal = edge.takeIf { next == null }
            select(next)
        }
    })

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BoxWithConstraints(
            Modifier.widthIn(max = 372.dp).fillMaxWidth().aspectRatio(1f)
                .semantics { contentDescription = "点格棋棋盘" },
        ) {
            val unit = maxWidth / CanvasUnits
            val input = if (enabled) Modifier.pointerInput(Unit) {
                detectTapGestures { point ->
                    handleTap(edgeAt(point * (CanvasUnits / size.width)))
                }
            } else Modifier
            Canvas(Modifier.matchParentSize().then(input)) {
                scale(size.width / CanvasUnits, size.height / CanvasUnits, pivot = Offset.Zero) {
                    paintBoxes(position, preview, candidate, match.last, match.myStone)
                }
            }
            // Separate virtual targets, so TalkBack can explore or activate individual edges.
            // Only the canvas takes raw touches; these bounds are for accessibility focus.
            for (edge in 0 until BoxesRules.EDGES) {
                val start = edgeStart(edge)
                val vertical = BoxesRules.vertical(edge)
                val owner = position.board[edge]
                val playable = enabled && edge in position.legalMoves
                Box(
                    Modifier.offset(
                        x = unit * (start.x + if (vertical) -5f else 5f),
                        y = unit * (start.y + if (vertical) 5f else -5f),
                    ).size(unit * (if (vertical) 10f else Pitch - 10f), unit * (if (vertical) Pitch - 10f else 10f))
                        .semantics {
                            contentDescription = buildString {
                                append(edgeLabel(edge))
                                append(if (owner == 0) "，未占" else "，${sideName(owner)}已画")
                                if (edge == match.last) append("，最近一步")
                                if (edge == candidate && gain > 0) append("，将收${gain}格")
                            }
                            if (playable) {
                                role = Role.Button
                                selected = edge == candidate
                                onClick(if (edge == candidate) "提交" else "预览") { handleTap(edge); true }
                            }
                        },
                )
            }
        }
        if (enabled) {
            val hint = when {
                illegal != null -> "这条边已画，请选空边"
                candidate == null -> "点空边预览，再点落笔"
                preview?.winner != null -> "将收 $gain 格并结束 · 再点落笔"
                gain > 0 -> "将收 $gain 格并连走 · 再点落笔"
                else -> "将换手 · 再点落笔"
            }
            Text(hint, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Q.ink, style = QType.caption)
        }
    }
}

private fun DrawScope.tile(color: Color, x: Float, y: Float, w: Float, h: Float) {
    drawRect(color, Offset(x, y), Size(w, h))
}

private fun DrawScope.paintBoxes(position: BoxesPosition, preview: BoxesPosition?, candidate: Int?, last: Int?, side: Int) {
    // Stepped corners and a dark bottom edge make the board read as a little wooden tray.
    tile(Rim, 4f, 0f, 120f, 128f)
    tile(Rim, 0f, 4f, 128f, 120f)
    tile(Color(0xFFCC8A50), 2f, 5f, 124f, 118f)
    tile(Honey, 5f, 2f, 118f, 3f)
    tile(Color(0xFFF4D29B), 6f, 6f, 116f, 116f)
    for (i in 0..2) {
        tile(Color(0xFFDDA564), 49f + i * 13f, 7f, 7f, 1f)
        tile(Color(0xFFDDA564), 70f - i * 13f, 120f, 7f, 1f)
    }
    for (x in listOf(5f, 121f)) for (y in listOf(5f, 121f)) tile(Rim, x, y, 2f, 2f)

    for (cell in position.cells.indices) {
        val col = cell % BoxesRules.CELLS
        val row = cell / BoxesRules.CELLS
        val x = GridStart + Pitch * col + 2f
        val y = GridStart + Pitch * row + 2f
        val owner = position.cells[cell]
        val shown = preview?.cells?.get(cell) ?: owner
        val draft = owner == 0 && shown != 0
        val face = when {
            draft -> Color(0xFFFFD766)
            owner != 0 -> glaze(owner)
            (row + col) % 2 == 0 -> Color(0xFFFFE7BB)
            else -> Color(0xFFF9DCAC)
        }
        tile(face, x, y, Pitch - 4f, Pitch - 4f)
        if (shown != 0) {
            tile(if (draft) Cream else dye(shown), x + 1f, y + 1f, 2f, 2f)
            tile(if (draft) Cream else dye(shown), x + 19f, y + 19f, 2f, 2f)
            honeyJar(x + 5f, y + 4f, shown, draft)
        } else {
            tile(Color(0xFFF0CA91), x + 10f, y + 10f, 2f, 2f)
        }
    }

    fun edgeTile(edge: Int, color: Color, thickness: Float, start: Float, length: Float) {
        val (x, y) = edgeStart(edge)
        if (BoxesRules.vertical(edge)) tile(color, x - thickness / 2f, y + start, thickness, length)
        else tile(color, x + start, y - thickness / 2f, length, thickness)
    }
    for (edge in position.board.indices) {
        val owner = position.board[edge]
        when {
            edge == candidate -> {
                edgeTile(edge, Rim, 6f, 1f, Pitch - 2f)
                edgeTile(edge, dye(side), 4f, 2f, Pitch - 4f)
                for (i in 0..3) edgeTile(edge, Cream, 2f, 4f + 5f * i, 3f)
            }
            owner == 0 -> edgeTile(edge, Groove, 1f, 2f, Pitch - 4f)
            else -> {
                if (edge == last) edgeTile(edge, Honey, 8f, 2f, Pitch - 4f)
                edgeTile(edge, dye(owner), 4f, 1f, Pitch - 2f)
                edgeTile(edge, if (edge == last) Cream else glaze(owner), 2f, 7f, Pitch - 14f)
            }
        }
    }
    for (row in 0 until BoxesRules.DOTS) for (col in 0 until BoxesRules.DOTS) {
        val x = GridStart + Pitch * col
        val y = GridStart + Pitch * row
        tile(Rim, x - 2f, y - 3f, 4f, 6f)
        tile(Rim, x - 3f, y - 2f, 6f, 4f)
        tile(Honey, x - 1f, y - 1f, 2f, 2f)
    }
}

private fun DrawScope.honeyJar(x: Float, y: Float, side: Int, draft: Boolean) {
    val ink = if (draft) Groove else dye(side)
    tile(ink, x + 2f, y, 8f, 3f)
    tile(ink, x + 1f, y + 3f, 10f, 10f)
    tile(ink, x, y + 5f, 12f, 6f)
    tile(Cream, x + 2f, y + 2f, 8f, 2f)
    tile(Honey, x + 2f, y + 5f, 8f, 6f)
    tile(Cream, x + 2f, y + 5f, 2f, 2f)
    // Different silhouettes as well as colours for the two teams: diamond / bars.
    if (side == 1) {
        tile(ink, x + 6f, y + 6f, 1f, 5f)
        tile(ink, x + 4f, y + 8f, 5f, 1f)
    } else {
        tile(ink, x + 5f, y + 7f, 1f, 4f)
        tile(ink, x + 8f, y + 7f, 1f, 4f)
    }
}
