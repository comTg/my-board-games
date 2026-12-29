package org.boardgames.prototype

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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private const val JungleWidth = JungleRules.WIDTH
private const val JungleHeight = JungleRules.HEIGHT
private val JungleInk = Color(0xFF292338)
private val JungleMilk = Color(0xFFFFF4D6)
private val JungleGold = Color(0xFFFFE486)
private val JungleRed = Color(0xFFFA9C88)
private val JungleBlue = Color(0xFF91C7F8)
private val JungleRedEdge = Color(0xFFAD4C53)
private val JungleBlueEdge = Color(0xFF3B6195)
private val JungleTarget = Color(0xFF235D56)
private val JungleCapture = Color(0xFF9F203C)
private val JungleNames = listOf("", "鼠", "猫", "狗", "狼", "豹", "虎", "狮", "象")

@Composable
internal fun JungleTable(match: QijianMatch, position: JunglePosition, enabled: Boolean, select: (Int?) -> Unit) {
    val board = position.board
    val flipped = match.myStone == 2
    val active = enabled && position.winner == null && position.turn == match.myStone
    val candidate = match.candidate?.takeIf { active && it in position.legalMoves }
    var localSource by remember(match.moveCount, flipped, active) { mutableStateOf<Int?>(null) }
    var invalid by remember(match.moveCount, flipped, active) { mutableStateOf<Int?>(null) }
    val source = localSource ?: candidate?.let(JungleRules::from)
    val preview = candidate?.let(JungleRules::to)
    val last = match.last?.takeIf(JungleRules::isEncoded)
    val lastFrom = last?.let(JungleRules::from)
    val lastTo = last?.let(JungleRules::to)
    val targets = remember(position, source, active) {
        if (!active || source == null) emptySet()
        else position.legalMoves.filter { JungleRules.from(it) == source }.mapTo(mutableSetOf(), JungleRules::to)
    }
    val latestTap by rememberUpdatedState<(Int) -> Unit> { cell ->
        if (active) {
            invalid = null
            when {
                JungleRules.side(board[cell]) == match.myStone -> {
                    localSource = cell.takeUnless { it == source }
                    select(null)
                }
                source != null && cell in targets -> {
                    localSource = source
                    select(JungleRules.encode(source, cell))
                }
                else -> {
                    localSource = source
                    invalid = cell
                    select(null)
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(JungleWidth.toFloat() / JungleHeight)
            .semantics { contentDescription = "斗兽棋棋盘" }
            .then(if (active) Modifier.pointerInput(flipped) {
                detectTapGestures { point ->
                    if (point.x >= 0 && point.x < size.width && point.y >= 0 && point.y < size.height) {
                        val col = (point.x * JungleWidth / size.width).toInt()
                        val row = (point.y * JungleHeight / size.height).toInt()
                        latestTap(JungleRules.viewCell(row * JungleWidth + col, flipped))
                    }
                }
            } else Modifier)) {
            Canvas(Modifier.matchParentSize()) {
                for (cell in board.indices) {
                    val visual = JungleRules.viewCell(cell, flipped)
                    val w = size.width / JungleWidth
                    val h = size.height / JungleHeight
                    val origin = Offset(w * (visual % JungleWidth), h * (visual / JungleWidth))
                    drawTerrain(cell, origin, Size(w, h), cell == source, cell == lastFrom || cell == lastTo)
                }
            }
            Column(Modifier.matchParentSize()) {
                for (row in 0 until JungleHeight) Row(Modifier.fillMaxWidth().weight(1f)) {
                    for (col in 0 until JungleWidth) {
                        val cell = JungleRules.viewCell(row * JungleWidth + col, flipped)
                        val piece = board[cell]
                        val target = cell in targets
                        val jump = source != null && abs(cell / JungleWidth - source / JungleWidth) +
                            abs(cell % JungleWidth - source % JungleWidth) > 1
                        val label = buildString {
                            append(JungleRules.coord(cell))
                            append(terrainDescription(cell))
                            if (piece != 0) {
                                val side = JungleRules.side(piece)
                                append(if (side == 1) "，红方" else "，蓝方")
                                append("${JungleNames[abs(piece)]}，${abs(piece)} 级")
                                if (JungleRules.trapOwner(cell) == 3 - side) append("，受困，当前 0 级")
                            }
                            if (cell == lastFrom) append("，上一步起点")
                            if (cell == lastTo) append("，上一步终点")
                            if (cell == source) append("，已选起点")
                            if (target) append(when {
                                cell == preview -> "，已预选，再点提交"
                                piece != 0 -> "，可吃子"
                                jump -> "，可跳河"
                                else -> "，可移动"
                            })
                            if (cell == invalid) append("，非法落点")
                        }
                        Box(Modifier.weight(1f).fillMaxHeight().semantics {
                            contentDescription = label
                            if (active) {
                                role = Role.Button
                                selected = cell == source || cell == preview
                                onClick { latestTap(cell); true }
                            }
                        }) {
                            if (piece != 0) JunglePiece(piece, JungleRules.trapped(cell, piece),
                                Modifier.align(Alignment.Center).fillMaxSize(.84f))
                            if (target || cell == source || cell == invalid) Canvas(Modifier.matchParentSize()) {
                                val unit = size.minDimension
                                val inset = unit * .038f
                                val inner = Size(size.width - 2 * inset, size.height - 2 * inset)
                                when {
                                    cell == invalid -> {
                                        drawRect(JungleCapture, Offset(inset, inset), inner, style = Stroke(unit * .077f))
                                        val d = unit * .11f
                                        val x = center.x
                                        val y = center.y
                                        drawLine(JungleCapture, Offset(x - d, y - d), Offset(x + d, y + d), unit * .065f)
                                        drawLine(JungleCapture, Offset(x - d, y + d), Offset(x + d, y - d), unit * .065f)
                                    }
                                    cell == source || cell == preview -> {
                                        drawRect(JungleInk, Offset(inset, inset), inner, style = Stroke(unit * .065f))
                                        val second = inset + unit * .057f
                                        drawRect(JungleGold, Offset(second, second),
                                            Size(size.width - 2 * second, size.height - 2 * second), style = Stroke(unit * .055f))
                                    }
                                    piece != 0 -> drawRect(JungleCapture, Offset(inset, inset), inner, style = Stroke(unit * .07f))
                                    jump -> drawRect(JungleTarget, center - Offset(unit * .11f, unit * .11f),
                                        Size(unit * .22f, unit * .22f), style = Stroke(unit * .05f))
                                    else -> {
                                        drawCircle(JungleMilk, unit * .105f)
                                        drawCircle(JungleTarget, unit * .075f)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (enabled) {
            val animal = source?.let { JungleNames[abs(board[it])] }
            val hint = when {
                invalid != null -> if (source == null) "先点己方动物" else
                    JungleRules.moveError(board, source, invalid!!) ?: "请选择标记的落点"
                source != null && preview != null -> {
                    val effect = when {
                        JungleRules.denOwner(preview) != 0 -> "占领兽穴"
                        board[preview] != 0 -> "吃${JungleNames[abs(board[preview])]}"
                        JungleRules.trapped(preview, board[source]) -> "进入陷阱，降为 0 级"
                        else -> "再点提交"
                    }
                    "$animal ${JungleRules.coord(source)} → ${JungleRules.coord(preview)} · $effect"
                }
                source != null && targets.isEmpty() -> "$animal ${JungleRules.coord(source)} · 无合法走法"
                source != null -> "$animal ${JungleRules.coord(source)} · 点亮格预览"
                else -> "点己方动物，查看走法"
            }
            Text(hint, Modifier.widthIn(max = 420.dp).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                color = if (invalid == null) Q.muted else Q.ochre, style = QType.caption,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun terrainDescription(cell: Int): String {
    val den = JungleRules.denOwner(cell)
    val trap = JungleRules.trapOwner(cell)
    return when {
        den != 0 -> if (den == 1) "，红方兽穴" else "，蓝方兽穴"
        trap != 0 -> if (trap == 1) "，红方陷阱" else "，蓝方陷阱"
        JungleRules.isWater(cell) -> "，河流"
        else -> ""
    }
}

private fun DrawScope.drawTerrain(cell: Int, origin: Offset, span: Size, source: Boolean, recent: Boolean) {
    val den = JungleRules.denOwner(cell)
    val trap = JungleRules.trapOwner(cell)
    val river = JungleRules.isWater(cell)
    val fill = when {
        source -> JungleGold
        recent && !river -> Color(0xFFF8D977)
        den != 0 -> Color(0xFFEAD398)
        trap != 0 -> Color(0xFFE1BD79)
        river -> if (cell % 2 == 0) Color(0xFF65BAE1) else Color(0xFF5CAEDB)
        else -> if (cell % 2 == 0) Color(0xFFB4D785) else Color(0xFFA3CB7E)
    }
    drawRect(fill, origin, span)
    val dx = span.width / 16
    val dy = span.height / 16
    fun pixels(color: Color, x: Int, y: Int, w: Int, h: Int) = drawRect(color,
        origin + Offset(x * dx, y * dy), Size(w * dx, h * dy))
    val seam = if (river) Color(0xFF438FB7) else Color(0xFF6E8C55)
    val bottomRight = origin + Offset(span.width, span.height)
    drawLine(seam, Offset(bottomRight.x, origin.y), bottomRight, dx * .32f)
    drawLine(seam, Offset(origin.x, bottomRight.y), bottomRight, dy * .32f)
    when {
        den != 0 -> {
            pixels(Color(0xFF594753), 2, 7, 12, 7)
            pixels(Color(0xFF594753), 4, 5, 8, 2)
            pixels(JungleMilk, 2, 6, 12, 2)
            pixels(JungleMilk, 3, 8, 3, 5)
            pixels(JungleMilk, 10, 8, 3, 5)
            pixels(if (den == 1) JungleRedEdge else JungleBlueEdge, 7, 1, 6, 3)
            pixels(if (den == 1) JungleRedEdge else JungleBlueEdge, 7, 4, 1, 2)
        }
        trap != 0 -> {
            val pit = Color(0xFF986B45)
            pixels(pit, 3, 5, 2, 6); pixels(pit, 11, 5, 2, 6)
            pixels(pit, 5, 10, 6, 3); pixels(pit, 6, 6, 1, 3); pixels(pit, 9, 6, 1, 3)
        }
        river -> {
            pixels(Color(0xFFACF0EF), 3, 7, 4, 1); pixels(Color(0xFFACF0EF), 8, 6, 4, 1)
            pixels(Color(0xFF85D5EE), 5, 11, 4, 1)
        }
        cell % 3 == 0 -> {
            pixels(Color(0xFF7EB069), 4, 11, 1, 2); pixels(Color(0xFF7EB069), 3, 10, 1, 1)
            pixels(Color(0xFF7EB069), 5, 10, 1, 1)
        }
    }
    if (recent) {
        drawRect(JungleGold, origin + Offset(dx * .65f, dy * .65f),
            Size(span.width - dx * 1.3f, span.height - dy * 1.3f), style = Stroke(dx * .8f))
    }
}

private val JungleDigits = listOf("111101101101111", "010110010010111", "111001111100111", "111001111001111",
    "101101111001001", "111100111001111", "111100111101111", "111001010010010", "111101111101111")

@Composable
private fun JunglePiece(piece: Int, trapped: Boolean, modifier: Modifier = Modifier) {
    val rank = abs(piece)
    val red = piece > 0
    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            val x = size.width / 16
            val y = size.height / 16
            fun pixels(color: Color, col: Int, row: Int, width: Int, height: Int) = drawRect(color,
                Offset(col * x, row * y), Size(width * x, height * y))
            // Stepped arcade tile, with mirrored rank badges as an extra team cue.
            pixels(JungleInk, 0, 2, 16, 12); pixels(JungleInk, 2, 0, 12, 16)
            val face = if (red) JungleRed else JungleBlue
            pixels(face, 1, 2, 14, 12); pixels(face, 2, 1, 12, 14)
            pixels(if (red) JungleRedEdge else JungleBlueEdge, 2, 13, 12, 2)
            pixels(if (red) Color(0xFFFFC3A5) else Color(0xFFC9E5FF), 2, 1, 12, 1)
        }
        JungleSprite(rank, Modifier.align(Alignment.Center).fillMaxSize(.88f))
        Canvas(Modifier.matchParentSize()) {
            val x = size.width / 17
            val y = size.height / 17
            val left = if (red) 11 else 0
            drawRect(JungleInk, Offset(left * x, 10 * y), Size(6 * x, 7 * y))
            JungleDigits[if (trapped) 0 else rank].forEachIndexed { i, digit ->
                if (digit == '1') drawRect(JungleMilk, Offset((left + 1.5f + i % 3) * x, (11 + i / 3) * y), Size(x, y))
            }
        }
    }
}
