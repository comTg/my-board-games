package org.boardgames.prototype

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Red = Color(0xFFF47A70)
private val Blue = Color(0xFF83BDFF)
private val Ink = Color(0xFF25233E)
private val Cream = Color(0xFFFFE6B6)

/** One hit map for touch and accessibility. The labels are built from visible tiles only. */
@Composable
private fun Grid(game: BoardGame, enabled: Boolean, preview: Int?, last: Int?, tap: (Int) -> Unit,
                 description: (Int) -> String, tile: @Composable BoxScope.(Int) -> Unit) {
    val latest by rememberUpdatedState(tap)
    val width = game.width
    val height = game.height
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = if (game == BoardGame.BANQI) 222.dp else 446.dp).fillMaxWidth()
            .qPanel(face = Ink, stroke = Q.line).padding(5.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 17.dp)) {
                repeat(width) { col -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(('A' + col).toString(), style = QType.label, color = Q.muted)
                } }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(17.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    repeat(height) { row -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text((row + 1).toString(), fontSize = 10.sp, color = Q.muted)
                    } }
                }
                Column(Modifier.weight(1f).aspectRatio(width.toFloat() / height)
                    .then(if (enabled) Modifier.pointerInput(game) {
                        detectTapGestures { p ->
                            val x = (p.x * width / size.width).toInt()
                            val y = (p.y * height / size.height).toInt()
                            if (x in 0 until width && y in 0 until height) latest(y * width + x)
                        }
                    } else Modifier)) {
                    repeat(height) { row -> Row(Modifier.fillMaxWidth().weight(1f)) {
                        repeat(width) { col ->
                            val i = row * width + col
                            val label = "${game.coordinate(i)}，${description(i)}" + when (i) {
                                preview -> "，已预选"
                                last -> "，最近一手"
                                else -> ""
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().padding(.6.dp).then(when (i) {
                                preview -> Modifier.border(3.dp, Q.gold)
                                last -> Modifier.border(2.dp, Q.green)
                                else -> Modifier
                            }).clearAndSetSemantics {
                                contentDescription = label
                                if (enabled) {
                                    role = Role.Button
                                    selected = i == preview
                                    onClick { latest(i); true }
                                }
                            }, contentAlignment = Alignment.Center) { tile(i) }
                        }
                    } }
                }
            }
        }
    }
}

@Composable
private fun Tile(face: Color, raised: Boolean = true) {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(face)
        if (raised) {
            val d = size.minDimension * .085f
            drawRect(Color.White.copy(.24f), size = Size(size.width, d))
            drawRect(Color.Black.copy(.24f), Offset(0f, size.height - d), Size(size.width, d))
        }
    }
}

@Composable
private fun Hint(text: String) = QMeta(text, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = Q.ink2, center = true)

@Composable
internal fun MinesTable(match: QijianMatch, p: MinesPosition, enabled: Boolean, select: (Int?) -> Unit) {
    val game = match.game
    var error by remember(p, enabled) { mutableStateOf(false) }
    fun label(i: Int) = when (val value = p.board[i]) {
        MinesRules.UNKNOWN -> "未探查"
        9 -> "红方地雷"
        10 -> "蓝方地雷"
        else -> "周围 $value 雷"
    }
    val last = match.last?.let(Reveal::cell)
    Grid(game, enabled, match.candidate, last, { i ->
        error = i !in match.legalMoves
        select(i.takeUnless { error })
    }, ::label) { cell ->
        val v = p.board[cell]
        when {
            v == MinesRules.UNKNOWN -> Tile(if (cell == match.candidate) Color(0xFF955E37) else Color(0xFF528479))
            v >= MinesRules.MINE -> {
                Tile(if (v == 9) Red else Blue)
                QPixelArt(PixelArt.MINES, Modifier.fillMaxSize(.78f))
            }
            else -> {
                Tile(Color(0xFFFFECCE), false)
                Text(v.toString(), color = when (v) {
                    0 -> Color(0xFF908270)
                    1 -> Color(0xFF3558AE)
                    2 -> QBoardGreen
                    else -> Color(0xFFA82F39)
                }, fontSize = 18.sp, fontWeight = FontWeight.Black)
            }
        }
    }
    if (match.result == null) Hint(when {
        error -> "这里已经探过了"
        match.candidate != null -> "${game.coordinate(match.candidate)} · 再点一次探查"
        last == null -> "先找到 6 颗雷获胜，找到雷后继续探查"
        else -> "${game.coordinate(last)} · ${label(last)}" + if (p.board[last] >= 9) "，继续探查" else ""
    })
}

@Composable
internal fun BanqiTable(match: QijianMatch, p: BanqiPosition, enabled: Boolean, select: (Int?) -> Unit) {
    var source by remember(p, enabled) { mutableStateOf(match.candidate?.takeIf { it >= BanqiRules.MOVE_BASE }?.let(BanqiRules::from)) }
    var invalid by remember(p, enabled) { mutableStateOf(false) }
    val game = match.game
    val candidate = match.candidate
    val paint = remember { xiangqiPaint() }
    val dest = candidate?.let(BanqiRules::to)
    fun target(i: Int) = source?.let { BanqiRules.encode(it, i) }?.takeIf { it in match.legalMoves }
    fun label(i: Int) = when (val piece = p.board[i]) {
        BanqiRules.BACK -> "暗子"
        0 -> "空格"
        else -> (if (piece > 0) "红" else "黑") + xiangqiPieceName(piece)
    }
    Grid(game, enabled, dest, match.last?.let(BanqiRules::to), { i ->
        invalid = false
        when {
            p.board[i] == BanqiRules.BACK -> { source = null; select(i) }
            p.board[i] != 0 && BanqiRules.color(p.board[i]) == p.color(match.myStone) -> {
                source = i.takeUnless { it == source }
                select(null)
            }
            else -> {
                val action = target(i)
                invalid = action == null
                select(action)
            }
        }
    }, { i -> label(i) + when {
        i == source -> "，已选起点"
        target(i) != null -> if (p.board[i] == 0) "，可移动" else "，可吃子"
        else -> ""
    } }) { cell ->
        val piece = p.board[cell]
        Tile(when {
            cell == source -> Q.gold
            target(cell) != null -> Color(0xFF81C8A6)
            piece == BanqiRules.BACK -> Color(0xFFAF6647)
            else -> Color(0xFF755044)
        }, piece == BanqiRules.BACK)
        when (piece) {
            BanqiRules.BACK -> {
                Box(Modifier.fillMaxSize(.70f).border(1.dp, Cream.copy(.65f)), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(6.dp).background(Cream))
                }
            }
            0 -> if (target(cell) != null) Box(Modifier.size(9.dp).background(QBoardGreen))
            else -> Canvas(Modifier.fillMaxSize(.86f)) { qDrawXiangqi(center, size.minDimension / 2, piece, paint) }
        }
    }
    if (match.result == null) Hint(when {
        invalid -> "不能走到这里，选明子后点绿色格"
        candidate != null && candidate < 32 -> "${game.coordinate(candidate)} · 再点一次翻开"
        candidate != null -> "${game.coordinate(BanqiRules.from(candidate))} → ${game.coordinate(BanqiRules.to(candidate))} · 再点一次确认"
        source != null -> "${label(checkNotNull(source))} · 选择绿色目标，或点暗子翻开"
        p.redSeat == 0 -> "翻开第一枚棋子决定双方颜色"
        match.last != null && match.last < BanqiRules.MOVE_BASE -> {
            val cell = BanqiRules.to(match.last)
            "${game.coordinate(cell)} 翻出${label(cell)} · 剩 ${p.unseen.size} 枚暗子"
        }
        else -> "暗子 ${p.unseen.size} 枚 · 点暗子翻开，或选己方明子走棋"
    })
}

@Composable
internal fun PlanesTable(match: QijianMatch, p: PlanesPosition, enabled: Boolean, select: (Int?) -> Unit,
                         dispatch: (QijianAction) -> Unit) {
    val view = checkNotNull(match.airfield)
    val game = match.game
    val placing = !view.locked && match.result == null
    var head by remember(view.fleet, placing) { mutableStateOf<Int?>(null) }
    var dir by remember(placing) { mutableIntStateOf(0) }
    var own by remember(placing, view.ready) { mutableStateOf(false) }
    var repeated by remember(p, own) { mutableStateOf(false) }
    val home = !view.ready || own
    val plane = head?.let { PlanesRules.plane(it, dir) }
    val fits = plane != null && view.fleet.none(plane::overlaps)
    val shots = p.shots(if (home) 3 - match.myStone else match.myStone)
    val last = match.last?.let(Reveal::cell)?.takeIf { (p.turn == match.myStone) == home }
    val canPlace = placing && match.connection.playable && !match.pending
    val names = listOf("未中", "机身", "击毁")
    if (view.ready) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        for (mine in listOf(false, true)) QButton(if (mine) "我的阵地" else "敌方空域", Modifier.weight(1f),
            if (mine == own) QTone.SECONDARY else QTone.OUTLINE) {
            if (mine && enabled) select(null)
            own = mine
        }
    }
    fun part(i: Int) = if (home) PlanesRules.answer(view.fleet, i) else 0
    Grid(game, (canPlace && view.fleet.size < 3) || (!home && enabled), if (placing) head else match.candidate, last, { i ->
        if (placing) head = i else {
            repeated = i !in match.legalMoves
            select(i.takeUnless { repeated })
        }
    }, { i -> when {
        shots[i] != PlanesRules.UNKNOWN -> names[shots[i]]
        part(i) == PlanesRules.HEAD -> "我方机头"
        part(i) == PlanesRules.BODY -> "我方机身"
        home -> "空域"
        else -> "未轰炸"
    } }) { i ->
        val part = part(i)
        val preview = plane != null && i in plane.cells
        Tile(when {
            preview -> if (fits) Q.green else Red
            part == PlanesRules.HEAD -> Q.gold
            part == PlanesRules.BODY -> Blue
            shots[i] != PlanesRules.UNKNOWN -> Ink
            else -> Color(0xFF384974)
        }, part != 0 || preview)
        when (shots[i]) {
            PlanesRules.MISS -> Box(Modifier.size(5.dp).background(Q.muted))
            PlanesRules.BODY -> Text("×", color = if (home) Ink else Red, fontSize = 20.sp, fontWeight = FontWeight.Black)
            PlanesRules.HEAD -> QPixelArt(PixelArt.PLANES, Modifier.fillMaxSize(.92f))
            else -> if (part == PlanesRules.HEAD || head == i) Box(Modifier.size(7.dp).background(Ink))
        }
    }
    if (placing) {
        Hint("${view.fleet.size} / 3 · " + when {
            view.fleet.size == 3 -> "锁定后不能再调整"
            head == null -> "点格子放机头，或随机布阵"
            plane == null -> "飞机越界，试试旋转"
            !fits -> "不能与其他飞机重叠"
            else -> "机头 ${game.coordinate(plane.head)} · 确认放置"
        })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            QButton("随机", Modifier.weight(1f), QTone.OUTLINE, enabled = canPlace) { dispatch(QijianAction.ShuffleFleet) }
            QButton("撤回", Modifier.weight(1f), QTone.OUTLINE, enabled = canPlace && view.fleet.isNotEmpty()) { dispatch(QijianAction.UndoPlane) }
            QButton("旋转${"↑→↓←"[dir]}", Modifier.weight(1.25f), QTone.OUTLINE, enabled = canPlace && view.fleet.size < 3) { dir = (dir + 1) % 4 }
            QButton("放置", Modifier.weight(1f), QTone.SECONDARY, enabled = canPlace && fits && view.fleet.size < 3) {
                plane?.let { dispatch(QijianAction.PlacePlane(it.head, dir)) }
            }
        }
    } else if (match.result == null && view.ready) {
        val action = match.last
        Hint(when {
            repeated -> "这里已轰炸过，换一个目标"
            match.candidate != null -> "${game.coordinate(match.candidate)} · 再点一次轰炸"
            home -> "黄色为机头 · 切回敌方空域轰炸"
            action == null -> "选择敌方空域 · 圆点未中，叉号命中机身"
            else -> (if (p.turn == match.myStone) "对方" else "你") + "轰炸 ${game.coordinate(Reveal.cell(action))} · ${names[Reveal.value(action)]}"
        })
    }
}
