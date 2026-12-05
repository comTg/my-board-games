package org.boardgames.prototype

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

private const val Cells = QuoridorRules.SIZE
private const val Anchors = QuoridorRules.WALL_GRID
private val TableGreen = Color(0xFF5B9A45)
private val TableClay = Color(0xFFE98A6B)
private val TableWhite = Color(0xFFFFFFFF)
private val TableGroove = Color(0xFFEFE9DB)
private val WallInk = Color(0xFFB07A48)
private val RecentGold = Color(0xFFE8A33D)
private val PreviewGreen = Color(0xFF4E7A34)
private val PreviewRed = Color(0xFFC23B5E)

private fun coord(cell: Int) = "${'A' + cell % Cells}${cell / Cells + 1}"

private fun anchorName(anchor: Int): String {
    val corner = anchor / Anchors * Cells + anchor % Anchors
    return "${coord(corner)}–${coord(corner + Cells + 1)} 交点"
}

private fun wallName(vertical: Boolean) = if (vertical) "竖墙" else "横墙"
private fun stoneColor(side: Int) = if (side == 1) TableGreen else TableClay
private fun oriented(index: Int, width: Int, flipped: Boolean) = if (flipped) width * width - 1 - index else index
private fun cellAnchor(cell: Int) = (cell / Cells).coerceAtMost(Anchors - 1) * Anchors + (cell % Cells).coerceAtMost(Anchors - 1)
private fun wallLabel(move: Int) = "${anchorName(QuoridorRules.wallAnchor(move))}，${wallName(QuoridorRules.isVerticalWall(move))}"
private fun isDetour(from: Int, to: Int) = abs(from / Cells - to / Cells) == 1 && abs(from % Cells - to % Cells) == 1

@Composable
internal fun QuoridorMatchPage(
    state: QijianState,
    match: QijianMatch,
    view: QuoridorView,
    dispatch: (QijianAction) -> Unit,
    navigate: (QijianPage) -> Unit,
    resign: () -> Unit,
) {
    val position = view.position
    val result = match.result
    val difficulty = match.aiDifficulty
    val busy = difficulty == null && state.busy
    val lost = match.connection == QijianConnection.LOST
    val playable = match.connection.playable
    val canSelect = match.canResign() && !busy && match.myStone == position.turn
    val flipped = match.myStone == 2
    val legalSteps = remember(position, canSelect) {
        if (canSelect) position.pawnMoves(position.turn).toSet() else emptySet()
    }
    val ownCell = position.board.indexOf(match.myStone)
    val hasWalls = position.stock[match.myStone - 1] > 0

    // A local draft may be invalid; only valid candidates are sent to the model.
    val initial = match.candidate.takeIf { canSelect }
    var build by remember(match.moveCount, canSelect) { mutableStateOf(initial?.let(QuoridorRules::isWall) == true) }
    var vertical by remember(match.moveCount, canSelect) { mutableStateOf(initial?.let(QuoridorRules::isVerticalWall) == true) }
    var draft by remember(match.moveCount, canSelect) {
        mutableStateOf(initial?.let { if (QuoridorRules.isWall(it)) QuoridorRules.wallAnchor(it) else it })
    }
    var assist by remember { mutableStateOf(false) }
    val activeDraft = draft.takeIf { canSelect }
    val action = activeDraft?.let { if (build) QuoridorRules.wallMove(it, vertical) else it }
    val error = remember(position, action, build, legalSteps) {
        action?.let { if (build) position.wallError(it) else if (it !in legalSteps) "这格不能一步到达，试试亮起的格子" else null }
    }
    val width = if (build) Anchors else Cells
    val startCell = oriented(ownCell, Cells, flipped)
    val cursor = activeDraft?.let { oriented(it, width, flipped) } ?: if (build) cellAnchor(startCell) else startCell
    val hasDetour = legalSteps.any { !QuoridorRules.isWall(it) && isDetour(ownCell, it) }

    fun select(index: Int, isWall: Boolean, axis: Boolean) {
        if (!canSelect || (isWall && !hasWalls)) return
        draft = index
        val next = if (isWall) QuoridorRules.wallMove(index, axis).takeIf { position.wallError(it) == null }
            else index.takeIf { it in legalSteps }
        dispatch(QijianAction.Select(next, confirmIfSelected = false))
    }
    fun changeMode(wall: Boolean) {
        if (!canSelect || build == wall || (wall && !hasWalls)) return
        build = wall
        vertical = false
        draft = null
        dispatch(QijianAction.Select(null))
    }
    fun changeAxis(axis: Boolean) {
        if (!canSelect || vertical == axis) return
        vertical = axis
        activeDraft?.let { select(it, isWall = true, axis = axis) }
    }
    fun moveCursor(dx: Int, dy: Int) {
        val row = cursor / width + dy
        val col = cursor % width + dx
        if (row in 0 until width && col in 0 until width) select(oriented(row * width + col, width, flipped), build, vertical)
    }

    val title = when (result) {
        QijianResult.WIN -> "你赢了"
        QijianResult.LOSS -> if (difficulty != null) "AI 赢了" else "对手赢了"
        QijianResult.DRAW -> "这局和了"
        null -> when {
            lost -> "暂时无法连接"
            !playable -> "正在重新连接"
            match.pending -> "等待确认…"
            position.turn == match.myStone -> "轮到你行动"
            difficulty != null -> "AI 正在思考"
            else -> "轮到对手行动"
        }
    }
    val mode = when {
        difficulty != null -> "人机 · ${difficulty.title}"
        lost -> "未连接"
        !playable -> "重连中"
        else -> "好友联机"
    }
    val peer = if (difficulty == null) "对手" else "AI"
    val resultShape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().then(if (result != null) Modifier.qClay(resultShape, SolidColor(Q.leaf), 6.dp).padding(12.dp) else Modifier)
        .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, color = Q.ink, style = QType.title)
            Column(horizontalAlignment = Alignment.End) {
                QTag(mode, warm = !playable, dot = difficulty == null)
                Text("第 ${match.moveCount} 手", color = Q.muted, style = QType.caption)
            }
        }
        if (result != null) QMeta(match.reason ?: "本局已结束。", color = Q.green)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (side in 1..2) {
                QuoridorSeat(
                    if (side == match.myStone) "你" else peer, side, position.stock[side - 1],
                    result == null && playable && !match.pending && position.turn == side, Modifier.weight(1f),
                )
            }
        }
    }

    QuoridorTable(
        board = position.board, walls = position.walls, last = match.last, lastFrom = view.lastFrom,
        flipped = flipped, legalSteps = legalSteps, build = canSelect && build, vertical = vertical,
        activeDraft = activeDraft, error = error, enabled = canSelect, side = match.myStone,
    ) { select(it, build, vertical) }

    if (result == null) {
        val hint = when {
            lost -> "棋盘保留最后一次确认的局面，不计胜负。"
            !playable -> "连接恢复前不能行动，棋盘保留已确认的局面。"
            match.pending -> "正在等待对方确认这一手。"
            !canSelect -> if (difficulty != null) "AI 正在选择走棋或放墙。" else "等待对手走棋或放墙。"
            error != null && action != null -> "${if (build) wallLabel(action) else coord(action)} · $error"
            action != null && build -> "${wallLabel(action)} · 可以放置，确认后扣 1 堵墙。"
            action != null -> "可移动至 ${coord(action)}，按确认移动提交。"
            build -> "点四格交汇处预览墙，确认前可以换方向。"
            hasDetour -> "对手身后不通，可以从侧面绕过去。"
            !hasWalls -> "墙已用完，点亮格预览移动。"
            else -> "点亮格预览移动，或切到「放墙」。"
        }
        Row(Modifier.fillMaxWidth().qClay(RoundedCornerShape(18.dp), SolidColor(if (error == null) Q.leaf else Q.ochreSoft), 3.dp)
            .padding(horizontal = 11.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (error != null) "不能选" else if (action != null) "预览" else "提示", color = if (error == null) Q.green else Q.ochre,
                fontWeight = FontWeight.Bold, fontSize = 11.sp)
            Text(hint, Modifier.weight(1f), color = if (error == null) Q.green else Q.ochre, style = QType.caption)
        }
    }
    match.last?.let { last ->
        val label = if (QuoridorRules.isWall(last)) wallLabel(last)
            else "${view.lastFrom?.let { "${coord(it)} → " }.orEmpty()}${coord(last)}"
        Text("最近一手 $label", color = Q.muted, style = QType.caption)
    }
    when {
        result != null -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QButton("回游戏列表", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
                QButton(if (difficulty != null) "再来一局" else "再约一局", Modifier.weight(1.35f),
                    enabled = if (difficulty != null) state.canStartAi() else state.ready && !busy) { dispatch(QijianAction.Rematch) }
            }
            if (difficulty != null) QButton("更换难度", Modifier.fillMaxWidth(), QTone.GHOST, enabled = state.canStartAi()) {
                dispatch(QijianAction.OpenAiSetup(match.game))
            }
            state.invitation?.takeIf { it.status == QijianInviteStatus.INCOMING }?.let { invite ->
                QButton("收到${invite.game.title}邀请", Modifier.fillMaxWidth(), QTone.SECONDARY, icon = "mail") {
                    navigate(QijianPage.INVITE)
                }
            }
        }
        lost -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QButton("返回大厅", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
            QButton("重新连接", Modifier.weight(1.35f), enabled = !state.busy) { dispatch(QijianAction.Retry) }
        }
        else -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val config = LocalConfiguration.current
                val stacked = build && (config.screenWidthDp < 340 || config.fontScale > 1.3f)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuoridorChoice("走棋", !build, canSelect, Modifier.weight(1f)) { changeMode(false) }
                    QuoridorChoice("放墙", build, canSelect && hasWalls, Modifier.weight(1f)) { changeMode(true) }
                    if (build && !stacked) {
                        QuoridorChoice("横墙", !vertical, canSelect, Modifier.weight(1f)) { changeAxis(false) }
                        QuoridorChoice("竖墙", vertical, canSelect, Modifier.weight(1f)) { changeAxis(true) }
                    }
                }
                if (stacked) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuoridorChoice("横墙", !vertical, canSelect, Modifier.weight(1f)) { changeAxis(false) }
                    QuoridorChoice("竖墙", vertical, canSelect, Modifier.weight(1f)) { changeAxis(true) }
                }
                QButton(if (build) "确认放墙" else "确认移动", Modifier.fillMaxWidth(),
                    enabled = canSelect && action != null && error == null && action == match.candidate) {
                    if (action != null) dispatch(QijianAction.Play(action))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QButton("方向选点", Modifier.weight(1f).semantics { selected = assist }, QTone.OUTLINE, enabled = canSelect,
                    icon = if (assist) "up" else "down") { assist = !assist }
                QButton("认输", Modifier.weight(1f), QTone.GHOST, enabled = match.canResign() && !busy, icon = "flag", onClick = resign)
            }
            if (assist && canSelect) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    QIconButton("up", "向上选点", cursor / width > 0) { moveCursor(0, -1) }
                    QIconButton("left", "向左选点", cursor % width > 0) { moveCursor(-1, 0) }
                    QIconButton("right", "向右选点", cursor % width < width - 1) { moveCursor(1, 0) }
                    QIconButton("down", "向下选点", cursor / width < width - 1) { moveCursor(0, 1) }
                }
            }
        }
    }
}

@Composable
private fun QuoridorChoice(label: String, chosen: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    QButton(label, modifier.semantics { selected = chosen }, if (chosen) QTone.SECONDARY else QTone.OUTLINE, enabled, onClick = onClick)
}

@Composable
private fun QuoridorSeat(name: String, side: Int, walls: Int, active: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    val piece = BoardGame.QUORIDOR.sideName(side)
    val stock = "余墙 $walls"
    Row(modifier.qClay(shape, SolidColor(if (active) Q.leaf else Q.surface), if (active) 6.dp else 3.dp)
        .semantics { contentDescription = "$name · $piece · $stock" }.padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(30.dp)) {
            QCritter(if (side == 1) QCritter.PIG else QCritter.BEAR, if (active) QMood.HAPPY else QMood.CALM, Modifier.matchParentSize())
            Box(Modifier.align(Alignment.BottomEnd).size(16.dp).background(Q.surface, CircleShape), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(12.dp)) { drawPawn(center, side, size.width * .47f) }
            }
        }
        Text("$name · $piece", Modifier.weight(1f), color = Q.ink, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp)
        Text(stock, color = Q.muted, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun QuoridorTable(
    board: List<Int>, walls: List<Int>, last: Int?, lastFrom: Int?, flipped: Boolean, legalSteps: Set<Int>,
    build: Boolean, vertical: Boolean, activeDraft: Int?, error: String?, enabled: Boolean, side: Int,
    onTarget: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().qClay(shape, SolidColor(Q.surface), 8.dp)
        .padding(start = 5.dp, end = 7.dp, top = 7.dp, bottom = 7.dp)) {
        GoalLine("你的终点", side, Modifier.padding(start = 17.dp))
        Row(Modifier.padding(start = 17.dp)) {
            for (column in 0 until Cells) {
                Text(('A' + oriented(column, Cells, flipped) % Cells).toString(), Modifier.weight(1f), color = Q.muted,
                    fontSize = 10.sp, lineHeight = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        Box(Modifier.fillMaxWidth().padding(start = 17.dp).aspectRatio(1f)) {
            val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER } }
            val color = Q.muted
            Canvas(Modifier.matchParentSize()) {
                val step = size.height / Cells
                paint.color = color.toArgb()
                paint.textSize = 10.sp.toPx()
                val x = -8.5.dp.toPx()
                for (row in 0 until Cells) {
                    val label = if (flipped) Cells - row else row + 1
                    drawContext.canvas.nativeCanvas.drawText(label.toString(), x,
                        step * (row + .5f) - (paint.ascent() + paint.descent()) / 2, paint)
                }
            }
            val latestTarget by rememberUpdatedState(onTarget)
            Box(Modifier.matchParentSize().clip(RoundedCornerShape(14.dp)).semantics {
                val describedMoves = legalSteps.sorted().joinToString("、", transform = ::coord)
                contentDescription = "步步为营棋盘，圆棋 ${coord(board.indexOf(1))}，方棋 ${coord(board.indexOf(2))}" +
                    if (build || describedMoves.isEmpty()) "" else "，可移动至 $describedMoves"
            }.then(if (enabled) Modifier.pointerInput(build, flipped) {
                detectTapGestures { at ->
                    fun snap(value: Float, span: Int): Int {
                        val cell = value * Cells / span
                        return if (build) (cell.roundToInt() - 1).coerceIn(0, Anchors - 1)
                        else cell.toInt().coerceIn(0, Cells - 1)
                    }
                    val width = if (build) Anchors else Cells
                    val hit = snap(at.y, size.height) * width + snap(at.x, size.width)
                    latestTarget(oriented(hit, width, flipped))
                }
            } else Modifier)) {
                Canvas(Modifier.matchParentSize()) {
                    val wallPreview = activeDraft?.takeIf { build }?.let { QuoridorRules.wallMove(it, vertical) }
                    drawQuoridor(board, walls, flipped, last, lastFrom, if (build) emptySet() else legalSteps, build,
                        if (build) null else activeDraft, wallPreview, error != null, side)
                }
                if (enabled) {
                    val width = if (build) Anchors else Cells
                    val fraction = if (build) Anchors.toFloat() / Cells else 1f
                    Column(Modifier.align(Alignment.Center).fillMaxSize(fraction)) {
                        for (row in 0 until width) Row(Modifier.weight(1f).fillMaxWidth()) {
                            for (col in 0 until width) {
                                val target = oriented(row * width + col, width, flipped)
                                val picked = target == activeDraft
                                val label = if (build) {
                                    "${anchorName(target)}，${wallName(vertical)}" + if (picked) "，${error ?: "可以放置"}" else ""
                                } else {
                                    val occupant = board[target]
                                    val status = when {
                                        occupant != 0 -> BoardGame.QUORIDOR.sideName(occupant)
                                        target in legalSteps -> "可移动"
                                        else -> "不可移动"
                                    }
                                    "${coord(target)}，$status"
                                }
                                Box(Modifier.weight(1f).fillMaxHeight().semantics {
                                    contentDescription = label
                                    role = Role.Button
                                    selected = picked
                                    onClick { latestTarget(target); true }
                                })
                            }
                        }
                    }
                }
            }
        }
        GoalLine("对手的终点", 3 - side, Modifier.padding(start = 17.dp))
    }
}

@Composable
private fun GoalLine(label: String, side: Int, modifier: Modifier = Modifier) {
    val tone = if (side == 1) Q.green else Q.ochre
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(tone.copy(alpha = .25f)))
        Text(label, color = tone, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 15.sp)
        Box(Modifier.weight(1f).height(1.dp).background(tone.copy(alpha = .25f)))
    }
}

private fun DrawScope.drawPawn(at: Offset, side: Int, radius: Float, ghost: Boolean = false) {
    val tone = stoneColor(side)
    val fill = if (!ghost) tone else if (side == 1) Color(0xFFDDEADA) else Color(0xFFF4E7D9)
    val outline = if (ghost) tone else TableWhite
    val stroke = Stroke(radius * .15f, pathEffect = if (ghost) PathEffect.dashPathEffect(floatArrayOf(radius * .25f, radius * .25f)) else null)
    if (side == 1) {
        if (!ghost) {
            drawCircle(Color(0xFF786446).copy(alpha = .2f), radius, at + Offset(0f, radius * .14f))
            drawCircle(Brush.radialGradient(listOf(tone.lighten(), tone), at - Offset(radius * .25f, radius * .3f), radius * 1.35f), radius, at)
        } else drawCircle(fill, radius, at)
        drawCircle(outline, radius, at, style = stroke)
        if (!ghost) drawCircle(outline, radius * .36f, at, style = Stroke(radius * .13f))
    } else {
        val r = radius * .92f
        val origin = at - Offset(r, r)
        val square = Size(r * 2, r * 2)
        if (!ghost) {
            drawRoundRect(Color(0xFF786446).copy(alpha = .2f), origin + Offset(0f, radius * .14f), square, CornerRadius(r * .45f))
            drawRoundRect(Brush.radialGradient(listOf(tone.lighten(), tone), at - Offset(radius * .25f, radius * .3f), radius * 1.35f),
                origin, square, CornerRadius(r * .45f))
        } else drawRoundRect(fill, origin, square, CornerRadius(r * .45f))
        drawRoundRect(outline, origin, square, CornerRadius(r * .45f), style = stroke)
        if (!ghost) drawRoundRect(outline, at - Offset(r, r) * .36f, square * .36f, CornerRadius(r * .13f), style = Stroke(radius * .13f))
    }
}

private fun Color.lighten() = Color(
    red = red + (1f - red) * .38f, green = green + (1f - green) * .38f, blue = blue + (1f - blue) * .38f, alpha = alpha,
)

private fun DrawScope.drawQuoridor(
    board: List<Int>, walls: List<Int>, flipped: Boolean = false, last: Int? = null, lastFrom: Int? = null,
    legal: Set<Int> = emptySet(), showAnchors: Boolean = false, pawnDraft: Int? = null, wallDraft: Int? = null,
    invalid: Boolean = false, side: Int = 1,
) {
    val step = size.minDimension / Cells
    fun centerAt(index: Int, width: Int): Offset {
        val view = oriented(index, width, flipped)
        val inset = if (width == Cells) .5f else 1f
        return Offset((view % width + inset) * step, (view / width + inset) * step)
    }
    fun tile(at: Offset, half: Float, fill: Color, stroke: Stroke? = null) {
        val start = at - Offset(half, half)
        val dimensions = Size(half * 2f, half * 2f)
        val corner = CornerRadius(step * .1f)
        if (stroke == null) drawRoundRect(fill, start, dimensions, corner)
        else drawRoundRect(fill, start, dimensions, corner, style = stroke)
    }
    fun wall(move: Int, color: Color, thickness: Float, span: Float, dash: PathEffect? = null) {
        val at = centerAt(QuoridorRules.wallAnchor(move), Anchors)
        val reach = if (QuoridorRules.isVerticalWall(move)) Offset(0f, span * step) else Offset(span * step, 0f)
        drawLine(color, at - reach, at + reach, thickness * step, cap = StrokeCap.Round, pathEffect = dash)
    }
    drawRect(TableGroove)
    val lastCell = last?.takeUnless(QuoridorRules::isWall)
    val own = board.indexOf(side)
    for (cell in board.indices) {
        val at = centerAt(cell, Cells)
        val tone = when (cell / Cells) {
            0 -> Color(0xFFE3F0D2)
            Cells - 1 -> Color(0xFFFFE7DA)
            else -> if (cell % 2 == 0) Color(0xFFFFFDF7) else Color(0xFFF6F0E3)
        }
        tile(at, step * .475f, tone)
        if (cell == lastCell || cell == lastFrom) tile(at, step * .41f, RecentGold, Stroke(step * .055f))
        if (cell in legal) {
            drawCircle(Color(0xFFD9EAC8), step * .36f, at)
            if (abs(cell % Cells - own % Cells) + abs(cell / Cells - own / Cells) == 1) {
                drawCircle(Color(0xFF4E7A34), step * .085f, at)
            } else rotate(45f, at) {
                val r = step * .09f
                drawRoundRect(Color(0xFF4E7A34), at - Offset(r, r), Size(r * 2, r * 2), CornerRadius(r * .28f), style = Stroke(step * .05f))
            }
        }
    }
    if (showAnchors) for (anchor in 0 until Anchors * Anchors) drawCircle(Color(0xFFA9B89C), step * .05f, centerAt(anchor, Anchors))
    for (move in walls) {
        if (move == last) wall(move, Color(0xFFF0C06A), .23f, .88f)
        wall(move, WallInk, .16f, .89f)
    }
    board.forEachIndexed { cell, stone -> if (stone != 0) drawPawn(centerAt(cell, Cells), stone, step * .31f) }
    if (pawnDraft != null) {
        val at = centerAt(pawnDraft, Cells)
        if (invalid) tile(at, step * .4f, PreviewRed, Stroke(step * .055f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(step * .10f, step * .07f))))
        else drawPawn(at, side, step * .31f, ghost = true)
    }
    if (wallDraft != null) {
        wall(wallDraft, TableWhite, .26f, .84f)
        wall(wallDraft, if (invalid) PreviewRed else PreviewGreen, .18f, .83f,
            PathEffect.dashPathEffect(floatArrayOf(step * .19f, step * .14f)))
    }
}

@Composable
internal fun QuoridorMiniBoard(modifier: Modifier, elevation: Dp) {
    val shape = RoundedCornerShape(14.dp)
    Canvas(modifier.qClay(shape, SolidColor(TableGroove), elevation)) {
        drawQuoridor(DetailBoard, DetailWalls)
    }
}

// A static example from the guide, not a practice match or a second rules implementation.
private val DetailBoard = List(Cells * Cells) { when (it) { 22 -> 1; 63 -> 2; else -> 0 } }
private val DetailWalls = listOf(QuoridorRules.wallMove(7 * Anchors, vertical = false))

@Composable
internal fun QuoridorDetailHero(rules: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(Modifier.fillMaxWidth().qClay(shape, SolidColor(Q.surface), 8.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QTag("棋桌 07 · 双人对局", dot = false)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("步步为营", Modifier.semantics { heading() }, color = Q.ink, style = QType.display)
                QMeta("先到对面就赢", color = Q.green)
                QMeta("九行九列 · 每人 10 堵墙")
            }
            QuoridorMiniBoard(Modifier.fillMaxWidth(.33f).widthIn(max = 132.dp).aspectRatio(1f), 2.dp)
        }
        QButton("查看规则", tone = QTone.OUTLINE, icon = "book", onClick = rules)
    }
}

@Composable
internal fun QuoridorDetailGuide() {
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().qClay(shape, SolidColor(Q.surface), 6.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("最快的一步，不一定是向前", Modifier.semantics { heading() }, color = Q.ink, style = QType.headline)
        QMeta("你在 E3，对手在 A8。直接走到 E2，对手下一手就能到 A9；先在 A8 和 B8 下方横放一堵墙，就能让对手绕路。")
        Text("跳与绕", color = Q.ink, style = QType.headline)
        QMeta("正贴着对手且中间没墙，可以直跳；对手身后被墙或边缘挡住时，才可以斜绕。")
        Text("墙不能封死路", color = Q.ink, style = QType.headline)
        QMeta("一堵墙挡两条相邻通路。墙不能重叠或交叉，双方都必须留有通往终点的路线。")
    }
}
