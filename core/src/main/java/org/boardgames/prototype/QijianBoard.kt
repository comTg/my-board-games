package org.boardgames.prototype

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

private val STAR_LINES = listOf(3, 11)
private const val BoardStart = 0.09f
private const val BoardEnd = 0.952f

internal fun BoardGame.coordinate(index: Int) = "${'A' + (index % width)}${index / width + 1}"
private fun BoardGame.moveLabel(move: Int) = if (this == BoardGame.XIANGQI) {
    "${coordinate(XiangqiRules.from(move))} → ${coordinate(destination(move))}"
} else coordinate(move)

internal fun BoardGame.sideName(stone: Int) = when (this) {
    BoardGame.TIC_TAC_TOE -> if (stone == 1) "叉" else "圈"
    BoardGame.CONNECT_FOUR -> if (stone == 1) "红" else "黄"
    BoardGame.XIANGQI -> if (stone == 1) "红" else "黑"
    BoardGame.FOOTBALL -> if (stone == 1) "先开球" else "后开球"
    BoardGame.QUORIDOR -> if (stone == 1) "圆棋" else "方棋"
    BoardGame.BANQI -> if (stone == 1) "先手" else "后手"
    BoardGame.JUNGLE, BoardGame.BOXES, BoardGame.KALAH, BoardGame.MINES, BoardGame.PLANES,
    BoardGame.ICE, BoardGame.DUEL, BoardGame.PASTURE -> if (stone == 1) "红" else "蓝"
    else -> if (stone == 1) "黑" else "白"
}

private fun BoardGame.seatName(stone: Int) = "${sideName(stone)}${if (this == BoardGame.GOMOKU || this == BoardGame.REVERSI) "棋" else "方"}"
private fun QijianMatch.seatLabel(stone: Int): String {
    val banqi = rules as? BanqiPosition ?: return game.seatName(stone)
    return when (banqi.color(stone)) {
        1 -> "红方"
        2 -> "黑方"
        else -> game.sideName(stone)
    }
}
internal fun xiangqiPieceName(piece: Int) = when (abs(piece)) {
    XiangqiRules.GENERAL -> if (piece > 0) "帅" else "将"
    XiangqiRules.ADVISOR -> if (piece > 0) "仕" else "士"
    XiangqiRules.ELEPHANT -> if (piece > 0) "相" else "象"
    XiangqiRules.HORSE -> "马"
    XiangqiRules.CHARIOT -> "车"
    XiangqiRules.CANNON -> "炮"
    XiangqiRules.SOLDIER -> if (piece > 0) "兵" else "卒"
    else -> ""
}
private fun QijianMatch.canSelect() = canResign() && airfield?.ready != false &&
    (if (game.pairedRounds) lockedAction == null else turn == myStone)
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
    val result = match.result
    val playable = match.connection.playable
    val lost = match.connection == QijianConnection.LOST
    val difficulty = match.aiDifficulty
    val busy = difficulty == null && state.busy
    val game = match.game
    val candidate = match.candidate
    val last = match.last
    val verb = when (game) {
        BoardGame.JUNGLE -> "移动"
        BoardGame.BOXES -> "画线"
        BoardGame.KALAH -> "播种"
        BoardGame.PLANES -> "轰炸"
        BoardGame.BANQI -> "行动"
        BoardGame.MINES -> "探查"
        BoardGame.ICE -> "滑行"
        BoardGame.DUEL -> "出招"
        BoardGame.PASTURE -> "扩张"
        else -> "落子"
    }
    val title = when (result) {
        QijianResult.WIN -> "你赢了"
        QijianResult.LOSS -> if (difficulty != null) "AI 赢了" else "对手赢了"
        QijianResult.DRAW -> "这局和了"
        null -> when {
            lost -> "暂时无法连接"
            !playable -> "正在重新连接"
            match.lockedAction != null -> when {
                difficulty != null -> "AI 正在出招"
                match.peerLocked -> "正在揭晓…"
                else -> "已锁定，等待对手"
            }
            game.pairedRounds -> if (match.peerLocked) "对手已锁定" else "选择你的行动"
            match.pending -> "等待确认…"
            match.airfield?.locked == false -> "布置你的飞机"
            match.airfield?.ready == false -> "等待对手布阵"
            match.turn == match.myStone -> "轮到你$verb"
            difficulty != null -> "AI 正在思考"
            else -> "轮到对手$verb"
        }
    }
    val status = when {
        difficulty != null -> "人机 · ${difficulty.title}"
        result != null -> "已结束"
        lost -> "未连接"
        !playable -> "重连中"
        else -> "已连接"
    }
    if (result == null && match.rules !is QuoridorPosition) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Seat(1, match, Modifier.weight(1f))
            Text("VS", color = Q.muted, style = QType.label)
            Seat(2, match, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(if (playable) Q.gold else Q.ochre))
            Text(title, Modifier.weight(1f).semantics { heading() }, color = Q.ink, style = QType.headline)
            if (game.pairedRounds) Text("第 ${match.moveCount + 1} 回合", color = Q.muted, style = QType.caption)
            else if (match.rules != null) Text("第 ${match.moveCount} 手", color = Q.muted, style = QType.caption)
            QTag(status, warm = !playable, quiet = playable, dot = difficulty == null)
        }
    }
    val canSelect = match.canSelect() && !busy
    if (match.rules != null) {
        val select: (Int?) -> Unit = { dispatch(QijianAction.Select(it, confirmIfSelected = !game.pairedRounds)) }
        when (val rules = match.rules) {
            is JunglePosition -> JungleTable(match, rules, canSelect, select)
            is BoxesPosition -> BoxesTable(match, rules, canSelect, select)
            is KalahPosition -> KalahTable(match, rules, canSelect, select)
            is PlanesPosition -> PlanesTable(match, rules, canSelect, select, dispatch)
            is BanqiPosition -> BanqiTable(match, rules, canSelect, select)
            is MinesPosition -> MinesTable(match, rules, canSelect, select)
            is IcePosition -> IceTable(match, rules, canSelect, select)
            is DuelPosition -> DuelTable(match, rules, canSelect, select)
            is PasturePosition -> PastureTable(match, rules, canSelect, select)
            is QuoridorPosition -> {
                QuoridorMatchPage(state, match, rules, dispatch, navigate, resign)
                return
            }
        }
        if (result != null) ResultCard(match, title)
        else if (!playable) QMeta("棋盘保留最后一次确认的局面，断线不计胜负。")
        MatchActions(state, match, canSelect, verb, dispatch, navigate, resign)
        return
    }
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
    if (result != null) ResultCard(match, title)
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
        QMeta(hint, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = Q.ink2)
        if (last != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Chip("第 ${match.moveCount} 手")
                Chip("最近一手 ${game.moveLabel(last)}")
            }
        }
    }
    MatchActions(state, match, canSelect, verb, dispatch, navigate, resign)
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
private fun MatchActions(
    state: QijianState, match: QijianMatch, canSelect: Boolean, verb: String,
    dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, resign: () -> Unit,
) {
    val game = match.game
    val candidate = match.candidate
    val result = match.result
    val difficulty = match.aiDifficulty
    val busy = difficulty == null && state.busy
    val lost = match.connection == QijianConnection.LOST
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
                if (match.airfield?.ready == false) {
                    QButton(if (match.airfield.locked) "已锁定" else "锁定布阵", Modifier.weight(1.65f),
                        enabled = !match.airfield.locked && match.airfield.fleet.size == 3 && match.connection.playable && !busy) { dispatch(QijianAction.LockFleet) }
                    return@Row
                }
                val confirm = when {
                    match.lockedAction != null -> "已锁定"
                    game.pairedRounds -> "锁定行动"
                    match.rules is PasturePosition && candidate != null -> if (PastureRules.jumps(candidate)) "确认跳跃" else "确认繁殖"
                    match.pending -> "正在确认…"
                    match.rules is BanqiPosition && candidate != null -> if (candidate < 32) "确认翻开" else "确认走棋"
                    match.rules != null -> "确认$verb"
                    candidate != null -> "确认 ${game.moveLabel(candidate)}"
                    game == BoardGame.XIANGQI -> "确认走棋"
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
}

@Composable
private fun Seat(stone: Int, match: QijianMatch, modifier: Modifier) {
    val self = match.myStone == stone
    val active = match.result == null && when {
        !match.game.pairedRounds -> match.turn == stone
        self -> match.lockedAction == null
        else -> !match.peerLocked
    }
    Row(modifier.talkSeat(self, 27.dp).heightIn(min = 46.dp).qPanel(stroke = if (active) Q.gold else Q.line, depth = 0.dp)
        .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        val piecePaint = remember { xiangqiPaint() }
        val banqiColor = (match.rules as? BanqiPosition)?.color(stone)
        if (banqiColor == 0) QPixelArt(PixelArt.BANQI, Modifier.size(19.dp))
        else Canvas(Modifier.size(19.dp)) {
            val radius = size.minDimension * .47f
            if (match.game == BoardGame.XIANGQI || banqiColor != null) {
                qDrawXiangqi(center, radius, if ((banqiColor ?: stone) == 1) 1 else -1, piecePaint)
            } else qDrawMark(match.game, center, radius, stone)
        }
        Column(Modifier.weight(1f)) {
            val name = if (self) "你" else if (match.aiDifficulty != null) "AI" else "对手"
            Text("$name · ${match.seatLabel(stone)}", color = Q.ink,
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
            val caption = when (val rules = match.rules) {
                is PasturePosition -> "${rules.count(stone)} 只羊"
                is DuelPosition -> rules.fighter(stone).let { "生命 ${it.hp} · 体力 ${it.energy}" }
                is IcePosition -> "相邻冰格 ${rules.exits(stone)}"
                is MinesPosition -> "找到 ${rules.score(stone)} 颗雷"
                is PlanesPosition -> "击毁 ${rules.score(stone)} / 3"
                is BanqiPosition -> if (rules.redSeat == 0) null else
                    "明子 ${rules.board.count { BanqiRules.color(it) == rules.color(stone) }} 枚"
                is JunglePosition -> "${rules.board.count { JungleRules.side(it) == stone }} 子"
                is BoxesPosition -> "${rules.cells.count { it == stone }} 格"
                is KalahPosition -> "仓内 ${rules.board[KalahRules.store(stone)]} 粒"
                else -> if (match.game == BoardGame.REVERSI) {
                    "${match.board.count { it == stone }} 子${if (active) " · 当前回合" else ""}"
                } else if (active) "当前回合" else if (match.result == null) "等待中" else null
            }
            if (caption != null) Text(caption, color = Q.muted, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun Chip(text: String) {
    Text(text, Modifier.qPanel(Q.surface2, depth = 0.dp).padding(horizontal = 11.dp, vertical = 5.dp),
        color = Q.ink2, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, lineHeight = 16.sp)
}

@Composable
private fun ResultCard(match: QijianMatch, title: String) {
    val game = match.game
    val win = match.result == QijianResult.WIN
    Box(Modifier.fillMaxWidth().qPanel(Q.surface, stroke = if (win) Q.gold else Q.line, depth = 4.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }) {
        if (win) WinConfetti()
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("对局结束 · 第 ${match.moveCount} ${if (game.pairedRounds) "回合" else "手"}", color = if (win) Q.gold else Q.muted, style = QType.label)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, Modifier.weight(1f).semantics { heading() }, color = if (win) Q.gold else Q.ink,
                    fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp)
                QGameSprite(game, Modifier.size(24.dp))
            }
            Text(match.reason ?: "对局已结束。", color = Q.ink2, style = QType.caption)
            val peer = 3 - match.myStone
            val peerName = if (match.aiDifficulty != null) "AI" else "对手"
            Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ResultStat("你 · ${match.seatLabel(match.myStone)}", outcome(match.result, self = true), match.result == QijianResult.WIN, Modifier.weight(1f).talkSeat(true))
                ResultStat("$peerName · ${match.seatLabel(peer)}", outcome(match.result, self = false), match.result == QijianResult.LOSS, Modifier.weight(1f).talkSeat(false))
            }
        }
    }
}

/** A short pixel burst along the edge of the result card; it never takes input and carries no semantics. */
@Composable
internal fun BoxScope.WinConfetti() {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val t = progress.value
    if (t >= 1f) return
    val accents = listOf(Q.gold, Q.green, Q.lavender)
    Canvas(Modifier.matchParentSize()) {
        var seed = 20261
        fun next(): Float {
            seed = (seed * 1103515245 + 12345) and 0x7FFFFFFF
            return seed / 0x7FFFFFFF.toFloat()
        }
        repeat(12) {
            val x = (.75f + next() * .24f) * size.width
            val radius = (2.2f + next() * 2.4f).dp.toPx()
            val wait = next() * .3f
            if (t < wait) return@repeat
            val fall = ((t - wait) / (1f - wait)).coerceIn(0f, 1f)
            val y = -size.height * .12f + fall * size.height * 1.1f
            drawRect(accents[it % accents.size].copy(alpha = .9f * (1f - fall * fall)),
                Offset(x, y), Size(radius, radius))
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
    Column(modifier.background(if (winner) Q.leaf else Q.surface2, QStepShape)
        .padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(name, color = if (winner) Q.onGreen else Q.ink, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 19.sp)
        Text(outcome, color = if (winner) Q.green else Q.muted, fontSize = 11.sp, lineHeight = 15.sp)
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
    Row(Modifier.fillMaxWidth().qPanel(depth = 0.dp)
        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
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
    val colors = qBoardColors(game)
    val light = colors.light
    val grid = colors.grid
    val latestTap by rememberUpdatedState(onTap)
    // A new stone settles with a short spring; the win line grows once, when the game ends.
    val drop = remember { Animatable(1f) }
    val winGrowth = remember { Animatable(1f) }
    var seenMoves by remember { mutableIntStateOf(-1) }
    LaunchedEffect(match.moveCount) {
        if (seenMoves in 0 until match.moveCount) {
            drop.snapTo(.85f)
            drop.animateTo(1f, tween(100))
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
            else -> error("$game uses a dedicated board")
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
        color = colors.ink.toArgb()
    } }
    val piecePaint = remember { xiangqiPaint() }
    Canvas(Modifier.fillMaxWidth().aspectRatio(game.width.toFloat() / game.height).qPanel(light, stroke = grid, depth = 3.dp)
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
        drawRect(light)
        if (game == BoardGame.GOMOKU) {
            drawCircle(grid, step * .09f, position(match.board.size / 2))
            for (x in STAR_LINES) for (y in STAR_LINES) drawCircle(grid, step * .09f, position(y * game.width + x))
        }
        if (columnDrop) {
            for (index in match.board.indices) {
                drawCircle(Color(0xFF9CCBEA), step * .44f, position(index))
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
        val settle = drop.value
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
            drawLine(QBoardOchre, from, from + (to - from) * winGrowth.value.coerceIn(0f, 1f), minOf(step * .22f, 5.dp.toPx()), StrokeCap.Square)
        }
        match.last?.let {
            val destination = position(game.destination(it))
            if (chess) {
                drawCircle(QBoardOchre.copy(alpha = .8f * fade), step * .14f, position(XiangqiRules.from(it)), style = Stroke(1.5.dp.toPx()))
                drawCircle(QBoardOchre.copy(alpha = fade), step * .46f, destination, style = Stroke(1.5.dp.toPx()))
            } else {
                val marker = step * .23f
                val at = destination + Offset(step * .22f, -step * .43f)
                drawRect(QBoardOchre.copy(alpha = fade), at, Size(marker, marker))
                drawRect(Color(0xFFFFD25D).copy(alpha = fade), at + Offset(marker * .23f, marker * .23f), Size(marker * .54f, marker * .54f))
            }
        }
        match.candidate?.takeIf { it in match.legalMoves && match.connection.playable }?.let {
            val at = position(game.destination(it))
            if (game == BoardGame.TIC_TAC_TOE || columnDrop) {
                drawCircle(QBoardLight.copy(alpha = .64f), step * .415f, at)
                qDrawMark(game, at, step * .31f, match.myStone)
            } else if (!chess) {
                val radius = step * .415f
                // Fade the stone as one layer; its overlapping strips would show through each other.
                drawContext.canvas.nativeCanvas.apply {
                    val layer = saveLayerAlpha(at.x - radius, at.y - radius, at.x + radius, at.y + radius, 175)
                    qDrawMark(game, at, radius, match.myStone)
                    restoreToCount(layer)
                }
            }
            val span = step * .86f
            drawRect(if (columnDrop) QBoardLight else QBoardGreen, at - Offset(span / 2, span / 2), Size(span, span),
                style = Stroke(1.7.dp.toPx()))
        }
        cursor?.let {
            drawCircle(QBoardGreen, step * .48f, position(it), style = Stroke(2.dp.toPx()))
        }
    }
}

internal fun xiangqiPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    typeface = Typeface.create("sans-serif", Typeface.BOLD)
    textAlign = Paint.Align.CENTER
}

internal fun DrawScope.qDrawXiangqi(at: Offset, radius: Float, piece: Int, paint: Paint) {
    val ink = if (piece > 0) Color(0xFFC62F3B) else Color(0xFF3B2A22)
    drawCircle(Color(0xFFFFE8BF), radius, at)
    drawCircle(ink, radius * .86f, at, style = Stroke(radius * .12f))
    paint.color = ink.toArgb()
    paint.textSize = radius * 1.18f
    drawContext.canvas.nativeCanvas.drawText(xiangqiPieceName(piece), at.x, at.y - (paint.ascent() + paint.descent()) / 2, paint)
}

internal fun DrawScope.qDrawMark(game: BoardGame, at: Offset, radius: Float, stone: Int) {
    if (game == BoardGame.JUNGLE || game == BoardGame.BOXES || game == BoardGame.KALAH || game == BoardGame.PLANES ||
        game == BoardGame.MINES || game == BoardGame.PASTURE || game.pairedRounds) {
        if (stone == 1) drawPixelDisc(at, radius, Color(0xFF922F40), Color(0xFFE46961), Color(0xFFFFB692))
        else drawPixelDisc(at, radius, Color(0xFF324585), Color(0xFF5889E2), Color(0xFF9BCCFF))
    } else if (game == BoardGame.CONNECT_FOUR) {
        val edge = if (stone == 1) Color(0xFFB8394E) else Color(0xFFC98A2B)
        val bright = if (stone == 1) Color(0xFFFFA7B4) else Color(0xFFFFEEB0)
        val base = if (stone == 1) Color(0xFFF26B7E) else Color(0xFFF7C348)
        drawPixelDisc(at, radius, edge, base, bright)
    } else if (game != BoardGame.TIC_TAC_TOE) {
        qDrawStone(at, radius, stone == 1)
    } else if (stone == 1) {
        val diagonal = radius * .68f
        drawLine(QBoardGreen, at - Offset(diagonal, diagonal), at + Offset(diagonal, diagonal), radius * .24f, StrokeCap.Square)
        drawLine(QBoardGreen, at + Offset(-diagonal, diagonal), at + Offset(diagonal, -diagonal), radius * .24f, StrokeCap.Square)
    } else {
        drawCircle(QBoardOchre, radius * .78f, at, style = Stroke(radius * .22f))
    }
}

internal fun DrawScope.qDrawStone(at: Offset, radius: Float, black: Boolean) {
    if (black) drawPixelDisc(at, radius, Color(0xFF17192A), Color(0xFF25273F), Color(0xFF60698A))
    else drawPixelDisc(at, radius, Color(0xFF9A7A57), Color(0xFFFFF0D5), Color(0xFFFFFCF1))
}

private fun DrawScope.drawPixelDisc(at: Offset, radius: Float, edge: Color, face: Color, light: Color) {
    val unit = radius / 5f
    val left = at.x - radius
    val top = at.y - radius
    fun strip(color: Color, x: Int, y: Int, w: Int, h: Int) = drawRect(color,
        Offset(left + x * unit, top + y * unit), Size(w * unit, h * unit))
    strip(edge, 2, 0, 6, 10)
    strip(edge, 1, 1, 8, 8)
    strip(edge, 0, 2, 10, 6)
    strip(face, 2, 1, 6, 8)
    strip(face, 1, 2, 8, 6)
    strip(light, 2, 2, 5, 1)
    strip(light, 2, 3, 1, 1)
}
