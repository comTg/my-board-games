package org.boardgames.prototype

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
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
import kotlin.math.roundToInt

private const val SIDE = 15
private const val CENTER = 112
private val STAR_LINES = listOf(3, 11)
private val BoardStart = 0.09f
private val BoardEnd = 0.952f
private fun coordinate(index: Int) = "${'A' + (index % SIDE)}${index / SIDE + 1}"
private fun stoneName(stone: Int) = if (stone == 1) "黑" else "白"
private fun inBoard(index: Int) = index in 0 until SIDE * SIDE
private fun QijianMatch.canSelect() = canResign() && turn == myStone
internal fun QijianMatch.canResign() = result == null && connection == QijianConnection.ONLINE && !pending

@Composable
internal fun QijianMatchPage(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, resign: () -> Unit) {
    val match = state.match
    if (match == null) {
        QHeading("暂无对局", "邀请好友开始一盘五子棋。")
        QButton("返回游戏", Modifier.fillMaxWidth()) { navigate(QijianPage.GAMES) }
        return
    }
    val result = match.result
    val connected = match.connection == QijianConnection.ONLINE
    val lost = match.connection == QijianConnection.LOST
    val candidate = match.candidate?.takeIf(::inBoard)
    val last = match.last?.takeIf(::inBoard)
    val title = when (result) {
        QijianResult.WIN -> "你赢了"
        QijianResult.LOSS -> "对手赢了"
        QijianResult.DRAW -> "这局和了"
        null -> when {
            lost -> "暂时无法连接"
            !connected -> "正在重新连接"
            match.turn == match.myStone -> "轮到你落子"
            else -> "轮到对手落子"
        }
    }
    val status = when {
        result != null -> "已结束"
        lost -> "未连接"
        !connected -> "重连中"
        else -> "已连接"
    }
    Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, color = QInk, fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
        QTag(status, warm = !connected && result == null, dot = result == null)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Seat(1, match, Modifier.weight(1f))
        Seat(2, match, Modifier.weight(1f))
    }
    val canSelect = match.canSelect() && !state.busy
    // Only the navigation cursor is local. Preselection and committed stones come from state.
    var cursor by remember(match.moveCount, result) { mutableIntStateOf(candidate ?: last ?: CENTER) }
    val selectAt: (Int) -> Unit = { index ->
        if (canSelect && inBoard(index)) {
            cursor = index
            if (match.board.getOrNull(index) == 0) dispatch(QijianAction.Select(index))
        }
    }
    GomokuBoard(match, cursor = cursor.takeIf { canSelect && it != candidate && (candidate != null || match.board.getOrNull(it) != 0) },
        enabled = canSelect, onTap = selectAt)
    val hint = when {
        result != null -> match.reason ?: when (result) {
            QijianResult.DRAW -> "这盘棋以和局结束。"
            else -> if (match.winning.size >= 5) "五子连线，对局结束。" else "对局已结束。"
        }
        lost -> "棋盘保留最后一次确认的局面，不计胜负。"
        !connected -> "保留当前局面，连接恢复前不能落子。"
        match.pending -> candidate?.let { "等待确认 ${coordinate(it)}…" } ?: "等待确认落子…"
        candidate != null -> "已选 ${coordinate(candidate)}，可以重选。"
        last != null -> "第 ${match.moveCount} 手 · ${stoneName(match.board[last])}子 ${coordinate(last)}"
        canSelect -> "黑棋先行，点交叉点预选。"
        else -> "黑棋先行，等待对手落子。"
    }
    QMeta(hint, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            result != null -> {
                QButton("回游戏列表", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
                QButton("再约一局", Modifier.weight(1.65f), enabled = state.ready && !state.busy) { dispatch(QijianAction.Rematch) }
            }
            lost -> {
                QButton("返回大厅", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
                QButton("重新连接", Modifier.weight(1.65f), enabled = !state.busy) { dispatch(QijianAction.Retry) }
            }
            else -> {
                QButton("认输", Modifier.weight(1f), QTone.GHOST, enabled = match.canResign() && !state.busy, icon = "flag", onClick = resign)
                val confirm = when {
                    match.pending -> "正在确认…"
                    candidate != null -> "确认 ${coordinate(candidate)}"
                    else -> "确认落子"
                }
                QButton(confirm, Modifier.weight(1.65f), enabled = canSelect && candidate != null && match.board.getOrNull(candidate) == 0) {
                    dispatch(QijianAction.Play)
                }
            }
        }
    }
    if (canSelect) DirectionControls(match, cursor, selectAt)
}

@Composable
private fun Seat(stone: Int, match: QijianMatch, modifier: Modifier) {
    val self = match.myStone == stone
    val active = match.result == null && match.turn == stone
    val shape = RoundedCornerShape(12.dp)
    Row(modifier.heightIn(min = 48.dp).background(if (active) QLeaf else Color.Transparent, shape)
        .border(1.dp, if (active) Color(0xFFA9BFA9) else QLine, shape).padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(20.dp)) { qDrawStone(center, size.minDimension * .46f, stone == 1) }
        Column {
            Text("${if (self) "你" else "对手"} · ${stoneName(stone)}棋", color = QInk,
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)
            if (active) Text("当前回合", color = QMuted, fontSize = 11.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun DirectionControls(match: QijianMatch, cursor: Int, selectAt: (Int) -> Unit) {
    val x = cursor % SIDE
    val y = cursor / SIDE
    val at = when (match.board.getOrNull(cursor)) {
        0 -> if (match.candidate == cursor) "已预选" else "空位"
        1 -> "黑子"
        2 -> "白子"
        else -> "不可落子"
    }
    Row(Modifier.fillMaxWidth().border(1.dp, QLine, RoundedCornerShape(12.dp)).padding(start = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        QMeta("方向选点\n${coordinate(cursor)} · $at", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        QIconButton("left", "向左选点", x > 0) { selectAt(cursor - 1) }
        QIconButton("up", "向上选点", y > 0) { selectAt(cursor - SIDE) }
        QIconButton("down", "向下选点", y < SIDE - 1) { selectAt(cursor + SIDE) }
        QIconButton("right", "向右选点", x < SIDE - 1) { selectAt(cursor + 1) }
    }
}

private fun axisStep(side: Float) = side * (BoardEnd - BoardStart) / (SIDE - 1)

@Composable
private fun GomokuBoard(match: QijianMatch, cursor: Int?, enabled: Boolean, onTap: (Int) -> Unit) {
    val shape = RoundedCornerShape(15.dp)
    val wood = Color(0xFFBF9E76)
    val latestTap by rememberUpdatedState(onTap)
    val latest = match.last?.takeIf(::inBoard)
    val description = buildString {
        append("十五乘十五棋盘，共 ${match.moveCount} 手")
        if (latest != null) append("，最近一手 ${coordinate(latest)}")
        if (enabled) append("。点交叉点或使用下方方向按钮选点")
    }
    val axisPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = Color(0xFF523D2D).toArgb()
    } }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).shadow(3.dp, shape).clip(shape).border(1.dp, wood, shape)
        .semantics { contentDescription = description }
        .then(if (enabled) Modifier.pointerInput(Unit) {
            detectTapGestures { point ->
                val origin = size.width * BoardStart
                val step = axisStep(size.width.toFloat())
                val x = ((point.x - origin) / step).roundToInt()
                val y = ((point.y - origin) / step).roundToInt()
                if (x in 0 until SIDE && y in 0 until SIDE) latestTap(y * SIDE + x)
            }
        } else Modifier)) {
        val side = size.width
        val start = side * BoardStart
        val end = side * BoardEnd
        val step = axisStep(side)
        fun position(index: Int) = Offset(start + index % SIDE * step, start + index / SIDE * step)
        drawRect(Brush.linearGradient(listOf(Color(0xFFECD7B5), Color(0xFFDDBE91))))
        val grain = Color(0xFF916C44).copy(alpha = .1f)
        for (i in 0..55) {
            val y = side * i / 55f
            drawLine(grain, Offset(0f, y), Offset(side, y + side * .08f), .6.dp.toPx())
        }
        val grid = Color(0xFF866747)
        axisPaint.textSize = step * .49f
        val labelOffset = side * .035f
        val baseline = -(axisPaint.ascent() + axisPaint.descent()) / 2
        for (i in 0 until SIDE) {
            val axis = start + step * i
            drawLine(grid, Offset(axis, start), Offset(axis, end), .75.dp.toPx())
            drawLine(grid, Offset(start, axis), Offset(end, axis), .75.dp.toPx())
            drawContext.canvas.nativeCanvas.apply {
                drawText(('A' + i).toString(), axis, labelOffset + baseline, axisPaint)
                drawText((i + 1).toString(), labelOffset, axis + baseline, axisPaint)
            }
        }
        val stars = Color(0xFF684B32)
        drawCircle(stars, step * .09f, position(CENTER))
        for (x in STAR_LINES) for (y in STAR_LINES) drawCircle(stars, step * .09f, position(y * SIDE + x))
        match.board.take(SIDE * SIDE).forEachIndexed { index, stone ->
            if (stone == 1 || stone == 2) qDrawStone(position(index), step * .415f, stone == 1)
        }
        val winning = match.winning
        if (match.result != null && winning.size >= 5 && winning.all(::inBoard)) {
            drawLine(QOchre, position(winning.first()), position(winning.last()), step * .22f, StrokeCap.Round)
        }
        latest?.let {
            drawCircle(Color(0xFFFFF6D9), step * .155f, position(it))
            drawCircle(QOchre, step * .155f, position(it), style = Stroke(1.dp.toPx()))
        }
        match.candidate?.takeIf { inBoard(it) && match.board.getOrNull(it) == 0 && match.result == null && match.connection == QijianConnection.ONLINE }?.let {
            val at = position(it)
            drawCircle(QWhite.copy(alpha = .64f), step * .415f, at)
            drawCircle(QGreen, step * .415f, at, style = Stroke(1.7.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))))
        }
        cursor?.takeIf(::inBoard)?.let {
            val radius = step * .49f
            drawRect(QGreen, position(it) - Offset(radius, radius), androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
                style = Stroke(1.4.dp.toPx()))
        }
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
