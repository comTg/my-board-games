package org.boardgames.prototype

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Coral = Color(0xFFF38175)
private val Sky = Color(0xFF80B2FE)
private fun team(side: Int) = if (side == 1) Coral else Sky

@Composable
internal fun IceTable(match: QijianMatch, ice: IcePosition, enabled: Boolean, select: (Int?) -> Unit) {
    val game = match.game
    val mine = ice.cell(match.myStone)
    val selected = match.lockedAction ?: match.candidate
    var error by remember(ice, enabled) { mutableStateOf<String?>(null) }
    fun label(i: Int) = when (val cell = ice.board[i]) {
        -1 -> "冰洞"
        0 -> "冰面"
        else -> "${game.sideName(cell)}方企鹅"
    }
    QGrid(game, enabled, selected, null, { i ->
        error = when {
            ice.board[i] < 0 -> "这里已经碎了"
            i !in match.legalMoves -> "只能横竖滑一格，或点自己站稳"
            else -> null
        }
        select(i.takeIf { error == null })
    }, { i -> label(i) + when {
        !enabled || i !in match.legalMoves -> ""
        i == mine -> "，站稳"
        else -> "，可滑行"
    } }) { i ->
        val cell = ice.board[i]
        QTile(when {
            cell < 0 -> Color(0xFF172D51)
            cell > 0 -> team(cell)
            selected == i -> Q.gold
            i % 2 == 0 -> Color(0xFFBDEBFA)
            else -> Color(0xFFA4D8F4)
        }, raised = cell >= 0)
        if (cell > 0) QPixelArt(PixelArt.ICE, Modifier.fillMaxSize(.88f))
        if (cell == 0 && enabled && i in match.legalMoves) {
            val arrow = when (i - mine) { -7 -> "↑"; 7 -> "↓"; -1 -> "←"; else -> "→" }
            Text(arrow, fontWeight = FontWeight.Black, fontSize = 22.sp, color = Q.paper)
        }
        if (selected == i) Box(Modifier.fillMaxSize(.84f).border(2.dp, Q.paper))
    }
    val origins = ice.origins
    if (match.last != null && origins != null) {
        fun path(seat: Int, from: Int): String {
            val to = RoundPosition.action(match.last, seat)
            return game.sideName(seat) + " " + game.coordinate(from) + if (from == to) " 站稳" else "→${game.coordinate(to)}"
        }
        QBoardHint("${path(1, origins.first)}　${path(2, origins.second)} · ${ice.event?.label}")
    }
    if (match.result == null && (selected != null || error != null || match.last == null)) QBoardHint(when {
        error != null -> error.orEmpty()
        selected == null -> "点相邻冰格滑行，点自己的企鹅站稳"
        selected == mine -> "原地站稳"
        ice.board[selected] > 0 -> "滑向 ${game.coordinate(selected)} · 对方站稳会反弹"
        else -> "滑向 ${game.coordinate(selected)}"
    })
}

@Composable
internal fun DuelTable(match: QijianMatch, duel: DuelPosition, enabled: Boolean, select: (Int?) -> Unit) {
    val selected = match.lockedAction ?: match.candidate
    val last = match.last
    Row(Modifier.fillMaxWidth().qPanel(Q.surface2).padding(horizontal = 8.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        for (side in 1..2) {
            if (side == 2) QPixelArt(PixelArt.DUEL, Modifier.size(32.dp))
            val fighter = duel.fighter(side)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                QPixelArt(if (side == 1) PixelArt.TIGER else PixelArt.WOLF, Modifier.size(68.dp))
                Text("♥".repeat(fighter.hp) + "♡".repeat(5 - fighter.hp), color = team(side), fontSize = 18.sp,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = "${match.game.sideName(side)}方生命 ${fighter.hp}" })
                if (last != null) {
                    val action = DuelMove.entries[RoundPosition.action(last, side)]
                    val other = DuelMove.entries[RoundPosition.action(last, 3 - side)]
                    Text("${action.label} · 受伤 ${other.damage(action)}", color = Q.ink, style = QType.caption)
                }
            }
        }
    }
    if (match.result != null) return
    val energy = duel.fighter(match.myStone).energy
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (move in DuelMove.entries) {
            val available = energy + move.energy >= 0
            val active = selected == move.ordinal
            val cost = if (move.energy > 0) "+${move.energy}" else move.energy.toString()
            Column(Modifier.weight(1f).qPanel(if (active) Q.gold else Q.surface, stroke = if (active) Q.gold else Q.line)
                .clickable(enabled = enabled && available, role = Role.Button) { select(move.ordinal) }
                .padding(vertical = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(move.label, style = QType.body, fontWeight = FontWeight.Bold,
                    color = if (active) Q.paper else if (available) Q.ink else Q.muted)
                Text(if (available) cost else "不足", style = QType.caption,
                    color = if (active) Q.paper else if (move.energy > 0) Q.green else Q.ochre)
            }
        }
    }
    QBoardHint(when (selected?.let { DuelMove.entries[it] }) {
        null -> "招式下方是体力变化，锁定后同时揭晓"
        DuelMove.STRIKE -> "普攻 · 造成 1 点伤害，克制闪避"
        DuelMove.HEAVY -> "重击 · 造成 2 点伤害，提防闪避反击"
        DuelMove.BLOCK -> "格挡 · 免普攻，减 1 点重击伤害"
        DuelMove.DODGE -> "闪避 · 躲开重击并反击 1 点"
        DuelMove.CHARGE -> "蓄力 · 回复 2 点体力，最多 4 点"
    })
}

@Composable
internal fun PastureTable(match: QijianMatch, p: PasturePosition, enabled: Boolean, select: (Int?) -> Unit) {
    val game = match.game
    val candidate = match.candidate
    var source by remember(p.ply, enabled) { mutableStateOf(candidate?.let(PastureRules::from)) }
    var error by remember(p.ply, enabled) { mutableStateOf<String?>(null) }
    val dest = candidate?.let(PastureRules::to)
    val converts = dest?.let(p::converts).orEmpty()
    fun option(i: Int) = source?.let { PastureRules.encode(it, i) }?.takeIf { it in match.legalMoves }
    fun label(i: Int) = when (val cell = p.board[i]) {
        -1 -> "岩石"
        0 -> option(i)?.let { if (PastureRules.jumps(it)) "可跳跃" else "可繁殖" } ?: "草地"
        else -> "${game.sideName(cell)}方羊" + when (i) { source -> "，起点"; in converts -> "，将转化"; else -> "" }
    }
    QGrid(game, enabled, dest, match.last?.let(PastureRules::to), { i ->
        val move = option(i)
        error = when {
            p.board[i] == match.myStone -> {
                source = i.takeUnless { it == source }
                null
            }
            i == PastureRules.ROCK -> "不能落在岩石上"
            source == null -> "先选自己的羊"
            move == null -> "请选择两格以内的空地"
            else -> null
        }
        select(move)
    }, ::label) { i ->
        val cell = p.board[i]
        QTile(when {
            cell > 0 -> team(cell)
            i == dest -> Q.gold
            i % 2 == 0 -> Color(0xFF8EBD77)
            else -> Color(0xFFA0C983)
        })
        when {
            cell > 0 -> QPixelArt(PixelArt.PASTURE, Modifier.fillMaxSize(.80f))
            cell < 0 -> Box(Modifier.fillMaxSize(.70f).qPanel(Color(0xFF78788D), Q.paper, 4.dp))
            else -> option(i)?.let { move ->
                if (PastureRules.jumps(move)) Box(Modifier.fillMaxSize(.42f).border(2.dp, Q.paper))
                else Box(Modifier.fillMaxSize(.30f).background(Q.paper, CircleShape))
            }
        }
        if (i == source || i in converts) Box(Modifier.fillMaxSize().border(3.dp, Q.gold))
    }
    fun moveLabel(move: Int) = (if (PastureRules.jumps(move)) "跳跃" else "繁殖") +
        " ${game.coordinate(PastureRules.from(move))}→${game.coordinate(PastureRules.to(move))}"
    QBoardHint(when {
        error != null -> error.orEmpty()
        candidate != null -> "${moveLabel(candidate)} · 转化 ${converts.size} 只"
        source != null -> "圆点繁殖，方框跳跃"
        match.passed != null -> "${game.sideName(match.passed)}方无路，自动跳过"
        match.last != null -> "最近一手 · ${moveLabel(match.last)}"
        else -> "先选自己的羊，再选空地"
    })
}
