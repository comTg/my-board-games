package org.boardgames.prototype

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

private val STAR_LINES = listOf(3, 11)
private const val BoardStart = 0.09f
private const val BoardEnd = 0.952f

/** The result card stays dark in both themes; a loss shifts from green to a muted clay. */
private val QResultInk = Color(0xFFF6FBF5)
private val QResultMuted = Color(0xFFD6E6D8)
private val QResultGold = Color(0xFFE9CF9E)
private val QResultWinBrush = Brush.linearGradient(listOf(Color(0xFF163A2C), Color(0xFF2C6549)))
private val QResultLossBrush = Brush.linearGradient(listOf(Color(0xFF3A2A25), Color(0xFF5C3B30)))
private fun BoardGame.coordinate(index: Int) = "${'A' + (index % width)}${index / width + 1}"
private fun BoardGame.moveLabel(move: Int) = if (this == BoardGame.XIANGQI) {
    "${coordinate(XiangqiRules.from(move))} → ${coordinate(destination(move))}"
} else coordinate(move)

internal fun BoardGame.sideName(stone: Int) = when (this) {
    BoardGame.TIC_TAC_TOE -> if (stone == 1) "叉" else "圈"
    BoardGame.CONNECT_FOUR -> if (stone == 1) "红" else "黄"
    BoardGame.XIANGQI -> if (stone == 1) "红" else "黑"
    BoardGame.FOOTBALL -> if (stone == 1) "先开球" else "后开球"
    BoardGame.QUORIDOR -> if (stone == 1) "圆棋" else "方棋"
    else -> if (stone == 1) "黑" else "白"
}

private fun BoardGame.seatName(stone: Int) = "${sideName(stone)}${if (this == BoardGame.GOMOKU || this == BoardGame.REVERSI) "棋" else "方"}"
private fun xiangqiPieceName(piece: Int) = when (abs(piece)) {
    XiangqiRules.GENERAL -> if (piece > 0) "帅" else "将"
    XiangqiRules.ADVISOR -> if (piece > 0) "仕" else "士"
    XiangqiRules.ELEPHANT -> if (piece > 0) "相" else "象"
    XiangqiRules.HORSE -> "马"
    XiangqiRules.CHARIOT -> "车"
    XiangqiRules.CANNON -> "炮"
    XiangqiRules.SOLDIER -> if (piece > 0) "兵" else "卒"
    else -> ""
}
private fun QijianMatch.canSelect() = canResign() && turn == myStone
internal fun QijianMatch.canResign() = result == null && connection.playable && !pending &&
    (football == null || football.phase == FootballPhase.CHOOSE)

@Composable
internal fun QijianMatchPage(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, resign: () -> Unit) {
    val match = state.match
    if (match == null) {
        QHeading("暂无对局", "挑一款游戏，和好友或 AI 对战。")
        QButton("返回游戏", Modifier.fillMaxWidth()) { navigate(QijianPage.GAMES) }
        return
    }
    if (match.football != null) {
        FootballMatchPage(state, match, dispatch, navigate, resign)
        return
    }
    if (match.game == BoardGame.QUORIDOR) {
        match.quoridor?.let { QuoridorMatchPage(state, match, it, dispatch, navigate, resign) }
        return
    }
    val result = match.result
    val playable = match.connection.playable
    val lost = match.connection == QijianConnection.LOST
    val difficulty = match.aiDifficulty
    val busy = difficulty == null && state.busy
    val game = match.game
    val candidate = match.candidate
    val last = match.last
    val title = when (result) {
        QijianResult.WIN -> "你赢了"
        QijianResult.LOSS -> if (difficulty != null) "AI 赢了" else "对手赢了"
        QijianResult.DRAW -> "这局和了"
        null -> when {
            lost -> "暂时无法连接"
            !playable -> "正在重新连接"
            match.turn == match.myStone -> "轮到你落子"
            difficulty != null -> "AI 正在思考"
            else -> "轮到对手落子"
        }
    }
    val status = when {
        difficulty != null -> "人机 · ${difficulty.title}"
        result != null -> "已结束"
        lost -> "未连接"
        !playable -> "重连中"
        else -> "已连接"
    }
    if (result == null) {
        Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, color = Q.ink, style = QType.title)
            QTag(status, warm = !playable, dot = difficulty == null)
        }
    } else {
        RiseIn { ResultCard(match, title) }
    }
    if (result == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Seat(1, match, Modifier.weight(1f))
            Seat(2, match, Modifier.weight(1f))
        }
    }
    val canSelect = match.canSelect() && !busy
    val chess = game == BoardGame.XIANGQI
    val columnDrop = game == BoardGame.CONNECT_FOUR
    // Focus and the first half of an Xiangqi move are local; a complete candidate is model state.
    var source by remember(game, match.moveCount, canSelect) {
        mutableIntStateOf(if (chess && candidate != null) XiangqiRules.from(candidate) else -1)
    }
    var cursor by remember(game, match.moveCount, result) {
        val first = match.legalMoves.firstOrNull()
        mutableIntStateOf(candidate?.let(game::destination) ?: last?.let(game::destination) ?: when (game) {
            BoardGame.XIANGQI -> first?.let(XiangqiRules::from) ?: game.cells - 1
            BoardGame.REVERSI -> first ?: game.cells / 2
            BoardGame.CONNECT_FOUR -> game.cells - (game.width + 1) / 2
            else -> game.cells / 2
        })
    }
    fun moveAt(index: Int): Int? = when {
        chess -> if (source >= 0) XiangqiRules.encode(source, index).takeIf { it in match.legalMoves } else null
        columnDrop -> match.legalMoves.firstOrNull { it % game.width == index % game.width }
        else -> index.takeIf { it in match.legalMoves }
    }
    fun selectAt(index: Int, confirmIfSelected: Boolean = false) {
        if (!canSelect || index !in match.board.indices) return
        val move = moveAt(index)
        cursor = if (columnDrop && move != null) move else index
        if (chess && XiangqiRules.side(match.board[index]) == match.myStone) {
            source = if (source == index) -1 else index
            dispatch(QijianAction.Select(null))
        } else if (move != null) {
            dispatch(QijianAction.Select(move, confirmIfSelected = confirmIfSelected))
        }
    }
    val candidateCell = candidate?.let(game::destination)
    MatchBoard(match, source = source.takeIf { it >= 0 },
        cursor = cursor.takeIf { canSelect && it != candidateCell && (chess || candidate != null || moveAt(it) == null) },
        enabled = canSelect) { index -> selectAt(index, confirmIfSelected = true) }
    if (chess && match.inCheck && result == null && playable) {
        QMeta("${game.seatName(match.turn)}被将军。", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Q.ochre)
    }
    val hint = when {
        lost -> "棋盘保留最后一次确认的局面，不计胜负。"
        !playable -> "保留当前局面，连接恢复前不能落子。"
        match.pending -> candidate?.let { "等待确认 ${game.moveLabel(it)}…" } ?: "等待确认对手响应…"
        candidate != null -> "已选 ${game.moveLabel(candidate)}。${if (columnDrop) "再点同一列" else "再点同一处"}或按下方按钮确认。"
        match.passed != null -> "${game.seatName(match.passed)}无子可落，自动跳过。"
        chess && canSelect && source >= 0 -> "已选 ${game.coordinate(source)} 的${xiangqiPieceName(match.board[source])}，请选择目标。"
        chess && canSelect -> "先选己方棋子，再选目标位置。"
        columnDrop && canSelect -> "点一列预选，棋子会落到该列最低空格。"
        game == BoardGame.REVERSI && canSelect -> "单击圆点预选，再点同一处确认落子。"
        !canSelect -> if (last == null) "${game.seatName(1)}先行，等待对手落子。" else "等待对手落子。"
        game == BoardGame.GOMOKU -> "单击交叉点预选，再点同一处确认落子。"
        else -> "单击空格预选，再点同一处确认落子。"
    }
    if (result == null) {
        Row(Modifier.fillMaxWidth().background(Q.surface2, RoundedCornerShape(13.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(6.dp).background(Q.green, CircleShape))
            QMeta(hint, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = Q.ink2)
        }
        if (last != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Chip("第 ${match.moveCount} 手")
                Chip("最近一手 ${game.moveLabel(last)}")
                if (game == BoardGame.GOMOKU) Chip("无禁手")
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            result != null -> {
                QButton("回游戏列表", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
                QButton(if (difficulty != null) "再来一局" else "再约一局", Modifier.weight(1.65f),
                    enabled = if (difficulty != null) state.canStartAi() else state.ready && !busy) { dispatch(QijianAction.Rematch) }
            }
            lost -> {
                QButton("返回大厅", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
                QButton("重新连接", Modifier.weight(1.65f), enabled = !state.busy) { dispatch(QijianAction.Retry) }
            }
            else -> {
                QButton("认输", Modifier.weight(1f), QTone.GHOST, enabled = match.canResign() && !busy, icon = "flag", onClick = resign)
                val confirm = when {
                    match.pending -> "正在确认…"
                    candidate != null -> "确认 ${game.moveLabel(candidate)}"
                    chess -> "确认走棋"
                    else -> "确认落子"
                }
                QButton(confirm, Modifier.weight(1.65f), enabled = canSelect && candidate != null && candidate in match.legalMoves) {
                    candidate?.let { dispatch(QijianAction.Play(it)) }
                }
            }
        }
    }
    if (result != null && difficulty != null) {
        QButton("更换难度", Modifier.fillMaxWidth(), QTone.GHOST, enabled = state.canStartAi()) {
            dispatch(QijianAction.OpenAiSetup(game))
        }
    }
    state.invitation?.takeIf { result != null && it.status == QijianInviteStatus.INCOMING }?.let { invite ->
        QButton("收到${invite.game.title}邀请", Modifier.fillMaxWidth(), QTone.SECONDARY, icon = "mail") {
            navigate(QijianPage.INVITE)
        }
    }
    if (canSelect) {
        DirectionControls(match, cursor, moveAt(cursor) != null) { index ->
            if (chess) cursor = index else selectAt(index)
        }
        if (chess) {
            val ownPiece = XiangqiRules.side(match.board[cursor]) == match.myStone
            QButton(if (ownPiece) "选择棋子 ${game.coordinate(cursor)}" else "选择目标 ${game.coordinate(cursor)}",
                Modifier.fillMaxWidth(), QTone.OUTLINE, enabled = ownPiece || moveAt(cursor) != null) { selectAt(cursor) }
        }
    }
}

@Composable
private fun Seat(stone: Int, match: QijianMatch, modifier: Modifier) {
    val self = match.myStone == stone
    val active = match.result == null && match.turn == stone
    val shape = RoundedCornerShape(16.dp)
    Row(modifier.heightIn(min = 56.dp).qShadow(2.dp, shape).clip(shape)
        .background(if (active) Brush.verticalGradient(listOf(Q.leaf, Q.surface)) else SolidColor(Q.surface), shape)
        .then(if (active) Modifier.border(1.4.dp, Q.leaf2, shape) else Modifier)
        .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        val piecePaint = remember { xiangqiPaint() }
        Box(Modifier.size(34.dp).background(if (self) Q.surface3 else Q.ochreSoft, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(20.dp)) {
                val radius = size.minDimension * .46f
                if (match.game == BoardGame.XIANGQI) qDrawXiangqi(center, radius, if (stone == 1) 1 else -1, piecePaint)
                else qDrawMark(match.game, center, radius, stone)
            }
        }
        Column(Modifier.weight(1f)) {
            val name = if (self) "你" else if (match.aiDifficulty != null) "AI" else "对手"
            Text("$name · ${match.game.seatName(stone)}", color = Q.ink,
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
            val caption = if (match.game == BoardGame.REVERSI) {
                "${match.board.count { it == stone }} 子${if (active) " · 当前回合" else ""}"
            } else if (active) "当前回合" else if (match.result == null) "等待中" else null
            if (caption != null) Text(caption, color = Q.muted, fontSize = 11.sp, lineHeight = 15.sp)
        }
        if (active) {
            Box(Modifier.size(16.dp).background(Q.leaf2, CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.size(8.dp).background(Q.green, CircleShape))
            }
        }
    }
}

@Composable
private fun Chip(text: String) {
    Text(text, Modifier.qShadow(2.dp, CircleShape).clip(CircleShape).background(Q.surface)
        .padding(horizontal = 10.dp, vertical = 4.dp),
        color = Q.ink2, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, lineHeight = 16.sp)
}

/** The result card rises into place so the end of a game reads as an event, not a state change. */
@Composable
private fun RiseIn(content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val progress by animateFloatAsState(if (shown) 1f else 0f, tween(360, easing = FastOutSlowInEasing), label = "rise")
    Box(Modifier.graphicsLayer { alpha = progress; translationY = (1f - progress) * 22.dp.toPx() }) { content() }
}

@Composable
private fun ResultCard(match: QijianMatch, title: String) {
    val game = match.game
    val shape = RoundedCornerShape(26.dp)
    val brush = if (match.result == QijianResult.LOSS) QResultLossBrush else QResultWinBrush
    Box(Modifier.fillMaxWidth().qShadow(12.dp, shape).clip(shape).background(brush)
        .semantics { liveRegion = LiveRegionMode.Polite }) {
        Box(Modifier.matchParentSize().drawBehind {
            drawCircle(Brush.radialGradient(listOf(QResultGold.copy(alpha = .42f), Color.Transparent)),
                radius = size.minDimension * .62f, center = Offset(size.width * .92f, 0f))
        })
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("对局结束 · 第 ${match.moveCount} 手", color = QResultGold, style = QType.label)
            Text(title, Modifier.semantics { heading() }, color = QResultInk, fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 35.sp)
            Text(match.reason ?: "对局已结束。", color = QResultMuted, style = QType.caption)
            val peer = 3 - match.myStone
            val peerName = if (match.aiDifficulty != null) "AI" else "对手"
            Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResultStat("你 · ${game.seatName(match.myStone)}", outcome(match.result, self = true), match.result == QijianResult.WIN, Modifier.weight(1f))
                ResultStat("$peerName · ${game.seatName(peer)}", outcome(match.result, self = false), match.result == QijianResult.LOSS, Modifier.weight(1f))
            }
        }
    }
}

private fun outcome(result: QijianResult?, self: Boolean) = when (result) {
    QijianResult.WIN -> if (self) "胜" else "负"
    QijianResult.LOSS -> if (self) "负" else "胜"
    else -> "和"
}

@Composable
private fun ResultStat(name: String, outcome: String, winner: Boolean, modifier: Modifier) {
    Column(modifier.background(Color.White.copy(alpha = .12f), RoundedCornerShape(13.dp))
        .padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(name, color = if (winner) QResultGold else QResultInk, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 19.sp)
        Text(outcome, color = QResultMuted, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun DirectionControls(match: QijianMatch, cursor: Int, legal: Boolean, selectAt: (Int) -> Unit) {
    val game = match.game
    val x = cursor % game.width
    val y = cursor / game.width
    val piece = match.board[cursor]
    val columnDrop = game == BoardGame.CONNECT_FOUR
    val at = when {
        match.candidate?.let(game::destination) == cursor -> "已预选"
        legal -> if (game == BoardGame.XIANGQI) "可走到此处" else "可落子"
        game == BoardGame.XIANGQI && piece != 0 -> "${game.seatName(XiangqiRules.side(piece))}${xiangqiPieceName(piece)}"
        columnDrop -> "该列已满"
        piece != 0 -> game.seatName(piece)
        else -> "不可落子"
    }
    Row(Modifier.fillMaxWidth().border(1.dp, Q.line, RoundedCornerShape(12.dp)).padding(start = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        QMeta("方向选点\n${game.coordinate(cursor)} · $at", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        QIconButton("left", "向左选点", x > 0) { selectAt(cursor - 1) }
        if (!columnDrop) {
            QIconButton("up", "向上选点", y > 0) { selectAt(cursor - game.width) }
            QIconButton("down", "向下选点", y < game.height - 1) { selectAt(cursor + game.width) }
        }
        QIconButton("right", "向右选点", x < game.width - 1) { selectAt(cursor + 1) }
    }
}

@Composable
private fun MatchBoard(
    match: QijianMatch, source: Int?, cursor: Int?, enabled: Boolean, onTap: (Int) -> Unit,
) {
    val game = match.game
    val chess = game == BoardGame.XIANGQI
    val columnDrop = game == BoardGame.CONNECT_FOUR
    val intersections = chess || game == BoardGame.GOMOKU
    val xDivisions = if (intersections) game.width - 1 else game.width
    val yDivisions = if (intersections) game.height - 1 else game.height
    val (light, dark, grid) = when (game) {
        BoardGame.GOMOKU -> Triple(Color(0xFFECD7B5), Color(0xFFDDBE91), Color(0xFF866747))
        BoardGame.REVERSI -> Triple(Color(0xFFA9C7AE), Color(0xFF81A68C), Color(0xFF486851))
        BoardGame.TIC_TAC_TOE -> Triple(QBoardLight, Color(0xFFEFE4D2), Color(0xFF977E63))
        BoardGame.CONNECT_FOUR -> Triple(Color(0xFF426F82), Color(0xFF244657), Color(0xFF567A8D))
        BoardGame.XIANGQI -> Triple(Color(0xFFF3DEB7), Color(0xFFDBB982), Color(0xFF835F39))
        BoardGame.FOOTBALL -> Triple(Color(0xFFE4EFDB), Color(0xFFD9E8CD), Color(0xFF1D4535))
        BoardGame.QUORIDOR -> error("Quoridor uses its own board")
    }
    val shape = RoundedCornerShape(18.dp)
    val latestTap by rememberUpdatedState(onTap)
    // A new stone settles with a short spring; the win line grows once, when the game ends.
    val drop = remember { Animatable(1f) }
    val winGrowth = remember { Animatable(1f) }
    var seenMoves by remember { mutableIntStateOf(-1) }
    LaunchedEffect(match.moveCount) {
        if (seenMoves in 0 until match.moveCount) {
            drop.snapTo(.55f)
            drop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow))
        }
        seenMoves = match.moveCount
    }
    LaunchedEffect(match.winning.firstOrNull()) {
        if (match.winning.isNotEmpty()) {
            winGrowth.snapTo(0f)
            winGrowth.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
        }
    }
    val description = buildString {
        append(when (game) {
            BoardGame.GOMOKU -> "十五乘十五棋盘"
            BoardGame.REVERSI -> "八乘八棋盘"
            BoardGame.TIC_TAC_TOE -> "三乘三棋盘"
            BoardGame.CONNECT_FOUR -> "七乘六棋盘"
            BoardGame.XIANGQI -> "九乘十棋盘"
            BoardGame.FOOTBALL -> "七列五行球场"
            BoardGame.QUORIDOR -> "九乘九棋盘"
        })
        append("，共 ${match.moveCount} 手")
        match.last?.let { append("，最近一手 ${game.moveLabel(it)}") }
        if (enabled) {
            append(when {
                chess -> "。先选己方棋子，再选目标"
                columnDrop -> "。点列选择投子位置"
                intersections -> "。点交叉点选位"
                else -> "。点格子选位"
            })
            append(if (columnDrop) "，再点同一列确认" else "，再点同一处确认")
            append("，也可使用下方方向和确认按钮")
        }
    }
    val axisPaint = remember(grid) { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = (if (columnDrop) QBoardLight else QBoardInk).toArgb()
    } }
    val piecePaint = remember { xiangqiPaint() }
    Canvas(Modifier.fillMaxWidth().aspectRatio(game.width.toFloat() / game.height).qShadow(6.dp, shape).clip(shape).border(1.dp, grid, shape)
        .semantics { contentDescription = description }
        .then(if (enabled) Modifier.pointerInput(game, match.moveCount) {
            fun cellAt(point: Offset): Int? {
                fun axis(value: Float, length: Int, divisions: Int): Int {
                    val relative = (value / length - BoardStart) * divisions / (BoardEnd - BoardStart)
                    return if (intersections) relative.roundToInt() else floor(relative).toInt()
                }
                val x = axis(point.x, size.width, xDivisions)
                val y = axis(point.y, size.height, yDivisions)
                return if (x in 0 until game.width && y in 0 until game.height) y * game.width + x else null
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val up = waitForUpOrCancellation()
                val index = up?.let { cellAt(it.position) }
                if (up == null || index == null || up.id != down.id || index != cellAt(down.position)) return@awaitEachGesture
                up.consume()
                latestTap(index)
            }
        } else Modifier)) {
        val start = Offset(size.width * BoardStart, size.height * BoardStart)
        val end = Offset(size.width * BoardEnd, size.height * BoardEnd)
        val dx = (end.x - start.x) / xDivisions
        val dy = (end.y - start.y) / yDivisions
        val step = minOf(dx, dy)
        val inset = if (intersections) 0f else .5f
        fun xAt(index: Int) = start.x + (index + inset) * dx
        fun yAt(index: Int) = start.y + (index + inset) * dy
        fun position(index: Int) = Offset(xAt(index % game.width), yAt(index / game.width))
        fun line(a: Offset, b: Offset) = drawLine(grid, a, b, .75.dp.toPx())
        drawRect(Brush.linearGradient(listOf(light, dark)))
        if (game == BoardGame.GOMOKU) {
            val grain = grid.copy(alpha = .1f)
            for (i in 0..55) {
                val y = size.height * i / 55f
                drawLine(grain, Offset(0f, y), Offset(size.width, y + size.height * .08f), .6.dp.toPx())
            }
            val stars = Color(0xFF684B32)
            drawCircle(stars, step * .09f, position(match.board.size / 2))
            for (x in STAR_LINES) for (y in STAR_LINES) drawCircle(stars, step * .09f, position(y * game.width + x))
        }
        if (columnDrop) {
            for (index in match.board.indices) {
                drawCircle(Color(0xFF193747), step * .44f, position(index))
                drawCircle(Color(0xFF6D95A5), step * .44f, position(index), style = Stroke(.8.dp.toPx()))
            }
        } else {
            for (i in 0..xDivisions) {
                val x = start.x + dx * i
                if (chess && i in 1 until xDivisions) {
                    line(Offset(x, start.y), Offset(x, yAt(4)))
                    line(Offset(x, yAt(5)), Offset(x, end.y))
                } else line(Offset(x, start.y), Offset(x, end.y))
            }
            for (i in 0..yDivisions) {
                val y = start.y + dy * i
                line(Offset(start.x, y), Offset(end.x, y))
            }
        }
        if (chess) {
            for (row in listOf(0, 7)) {
                line(Offset(xAt(3), yAt(row)), Offset(xAt(5), yAt(row + 2)))
                line(Offset(xAt(5), yAt(row)), Offset(xAt(3), yAt(row + 2)))
            }
            piecePaint.color = grid.toArgb()
            piecePaint.textSize = step * .47f
            val river = (yAt(4) + yAt(5) - piecePaint.ascent() - piecePaint.descent()) / 2
            drawContext.canvas.nativeCanvas.apply {
                drawText("楚 河", xAt(2), river, piecePaint)
                drawText("漢 界", xAt(6), river, piecePaint)
            }
        }
        axisPaint.textSize = minOf(step * .49f, (if (chess) 11 else 13).sp.toPx())
        val baseline = -(axisPaint.ascent() + axisPaint.descent()) / 2
        // On the intersection board, keep labels outside the edges of the occupied outer rank/file.
        val labelX = size.width * if (chess) .025f else .041f
        val labelY = size.height * if (chess) .028f else .041f
        drawContext.canvas.nativeCanvas.apply {
            for (i in 0 until game.width) drawText(('A' + i).toString(), xAt(i), labelY + baseline, axisPaint)
            for (i in 0 until game.height) drawText((i + 1).toString(), labelX, yAt(i) + baseline, axisPaint)
        }
        val targets = when {
            !enabled -> emptyList()
            chess && source != null -> match.legalMoves.filter { XiangqiRules.from(it) == source }.map(game::destination)
            game == BoardGame.REVERSI || columnDrop -> match.legalMoves
            else -> emptyList()
        }
        for (index in targets) {
            drawCircle(QBoardLight.copy(alpha = .85f), step * .10f, position(index))
            drawCircle(QBoardGreen, step * .10f, position(index), style = Stroke(1.dp.toPx()))
        }
        val landed = match.last?.let(game::destination)
        // The spring overshoots past 1, so keep it inside the ranges a colour and a stone accept.
        val settle = drop.value.coerceIn(.5f, 1.08f)
        val fade = drop.value.coerceIn(0f, 1f)
        match.board.forEachIndexed { index, stone ->
            if (stone != 0) {
                val radius = step * .415f * if (index == landed) settle else 1f
                if (chess) qDrawXiangqi(position(index), radius, stone, piecePaint)
                else qDrawMark(game, position(index), radius, stone)
                if (chess && index in targets) drawCircle(QBoardGreen, step * .46f, position(index), style = Stroke(2.dp.toPx()))
            }
        }
        if (chess && source != null && enabled) {
            drawCircle(QBoardGreen, step * .48f, position(source), style = Stroke(2.dp.toPx()))
        }
        val winning = match.winning
        if (winning.isNotEmpty()) {
            val from = position(winning.first())
            val to = position(winning.last())
            drawLine(QBoardOchre, from, from + (to - from) * winGrowth.value.coerceIn(0f, 1f), minOf(step * .22f, 5.dp.toPx()), StrokeCap.Round)
        }
        match.last?.let {
            val destination = position(game.destination(it))
            if (chess) {
                drawCircle(QBoardOchre.copy(alpha = .8f * fade), step * .14f, position(XiangqiRules.from(it)), style = Stroke(1.5.dp.toPx()))
                drawCircle(QBoardOchre.copy(alpha = fade), step * .46f, destination, style = Stroke(1.5.dp.toPx()))
            } else {
                val at = destination + if (game == BoardGame.TIC_TAC_TOE) Offset(step * .34f, step * .34f) else Offset.Zero
                val radius = if (game == BoardGame.TIC_TAC_TOE) 4.dp.toPx() else step * .145f
                drawCircle(Color(0xFFFFF6D9).copy(alpha = fade), radius, at)
                drawCircle(QBoardOchre.copy(alpha = fade), radius, at, style = Stroke(1.dp.toPx()))
            }
        }
        match.candidate?.takeIf { it in match.legalMoves && match.connection.playable }?.let {
            val at = position(game.destination(it))
            if (!chess) drawCircle(QBoardLight.copy(alpha = .64f), step * .415f, at)
            if (game == BoardGame.TIC_TAC_TOE || columnDrop) qDrawMark(game, at, step * .31f, match.myStone)
            drawCircle(if (columnDrop) QBoardLight else QBoardGreen, step * .46f, at, style = Stroke(1.7.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))))
        }
        cursor?.let {
            val radius = step * .48f
            drawRect(QBoardGreen, position(it) - Offset(radius, radius), Size(radius * 2, radius * 2),
                style = Stroke(1.4.dp.toPx()))
        }
    }
}

internal fun xiangqiPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Typeface.create("sans-serif", Typeface.BOLD)
    textAlign = Paint.Align.CENTER
}

internal fun DrawScope.qDrawXiangqi(at: Offset, radius: Float, piece: Int, paint: Paint) {
    val ink = if (piece > 0) Color(0xFF9C362D) else Color(0xFF26362E)
    drawCircle(Color(0x46352A1C), radius, at + Offset(0f, radius * .11f))
    drawCircle(Color(0xFFFFE8BC), radius, at)
    drawCircle(ink, radius * .9f, at, style = Stroke(radius * .09f))
    paint.color = ink.toArgb()
    paint.textSize = radius * 1.18f
    drawContext.canvas.nativeCanvas.drawText(xiangqiPieceName(piece), at.x, at.y - (paint.ascent() + paint.descent()) / 2, paint)
}

internal fun DrawScope.qDrawMark(game: BoardGame, at: Offset, radius: Float, stone: Int) {
    if (game == BoardGame.CONNECT_FOUR) {
        val edge = if (stone == 1) Color(0xFF992D2D) else Color(0xFF966319)
        val bright = if (stone == 1) Color(0xFFF67F6C) else Color(0xFFFFE18A)
        val base = if (stone == 1) Color(0xFFC64238) else Color(0xFFE5A82E)
        drawCircle(Brush.radialGradient(listOf(bright, base), at - Offset(radius * .25f, radius * .3f), radius * 1.3f), radius, at)
        drawCircle(edge, radius, at, style = Stroke(radius * .085f))
        drawCircle(edge.copy(alpha = .45f), radius * .73f, at, style = Stroke(radius * .055f))
    } else if (game != BoardGame.TIC_TAC_TOE) {
        qDrawStone(at, radius, stone == 1)
    } else if (stone == 1) {
        val diagonal = radius * .65f
        drawLine(QBoardGreen, at - Offset(diagonal, diagonal), at + Offset(diagonal, diagonal), radius * .21f, StrokeCap.Round)
        drawLine(QBoardGreen, at + Offset(-diagonal, diagonal), at + Offset(diagonal, -diagonal), radius * .21f, StrokeCap.Round)
    } else {
        drawCircle(QBoardOchre, radius * .79f, at, style = Stroke(radius * .18f))
    }
}

internal fun DrawScope.qDrawStone(at: Offset, radius: Float, black: Boolean) {
    val colors = if (black) listOf(Color(0xFF566057), Color(0xFF252E28), Color(0xFF101813))
        else listOf(Color(0xFFFFFEF8), Color(0xFFF6EDDC), Color(0xFFECE0C8))
    val edge = if (black) Color(0xFF18231E) else Color(0xFFA48C70)
    drawCircle(Color(0x40382817), radius, at + Offset(radius * .08f, radius * .18f))
    drawCircle(Brush.radialGradient(colors, at - Offset(radius * .27f, radius * .34f), radius * 1.42f), radius, at)
    drawCircle(edge, radius, at, style = Stroke(.65.dp.toPx()))
}
