package org.boardgames.prototype

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlinx.coroutines.delay

/** The approved vertical pitch: 5 columns across, 7 rows up, my attack at the top. */
private const val PitchWidth = 222f
private const val PitchHeight = 360f
private const val CellUnit = 40f
private const val LeftGutter = 16f
private const val TopGutter = 46f
private const val GoalDepth = 30f
private const val PitchInset = 3f

private val PitchLight = Color(0xFFDDF2CB)
private val PitchDark = Color(0xFFB7DE9D)
private val PitchInk = Color(0xFF2F4A1C)
private val PitchGold = Color(0xFFE8A33D)
private val PitchClay = Color(0xFFC23B5E)
private val PeerClay = Color(0xFFE98A6B)
private val PitchShade = Color(0xFF786446)

/** A cell, or the goal box a shot ends in. */
private data class Spot(val cell: Int = -1, val goalRow: Int = 0) {
    val isGoal get() = cell < 0
}

private data class PitchFrame(
    val p1: Int,
    val p2: Int,
    val ball: Spot,
    val path: List<Spot> = emptyList(),
    val block: Int? = null,
    val tackle: Int? = null,
    val goalSide: Int = 0,
)

@Composable
internal fun FootballMatchPage(
    state: QijianState,
    match: QijianMatch,
    dispatch: (QijianAction) -> Unit,
    navigate: (QijianPage) -> Unit,
    resign: () -> Unit,
) {
    val view = match.football ?: return
    val seat = view.seat
    val position = view.position
    val over = position.winner != null
    val difficulty = match.aiDifficulty
    val peerName = if (difficulty != null) "AI" else "好友"
    val playable = match.connection.playable && view.fault == null
    val lost = match.connection == QijianConnection.LOST
    val busy = difficulty == null && state.busy

    // The reveal is a local replay of the last settled round; the model has already moved on.
    val round = view.round
    val revision = round?.outcome?.next?.revision ?: 0
    var shown by remember { mutableIntStateOf(0) }
    var showing by remember { mutableStateOf(false) }
    var step by remember { mutableIntStateOf(-1) }
    var skip by remember { mutableStateOf(false) }
    LaunchedEffect(revision, position.revision) {
        if (position.revision < shown) shown = 0
        if (revision > shown) {
            shown = revision
            step = -1
            skip = false
            showing = true
        }
    }
    val recap = remember(round) {
        round?.let { FootballRules.describe(it.outcome) { side -> if (side == seat) "你" else peerName } }
    }
    val kinds = remember(round) {
        round?.outcome?.let { out ->
            buildList {
                add(0)
                if (out.tackleCell != null) add(1)
                if (out.holderCommand.kind == FootballKind.SHOOT) add(2)
            }
        } ?: emptyList()
    }
    LaunchedEffect(showing, revision, skip) {
        if (!showing || recap == null) return@LaunchedEffect
        if (skip) {
            step = recap.steps.size
            return@LaunchedEffect
        }
        delay(700)
        for (index in recap.steps.indices) {
            step = index
            delay(if (kinds.getOrNull(index) == 2) 1000 else 780)
        }
        step = recap.steps.size
    }
    val revealing = showing && round != null && recap != null && revision == shown
    val revealDone = revealing && recap != null && step >= recap.steps.size

    val iHold = position.holder == seat
    val draft = view.draft
    val draftKind = view.draftKind
    val canChoose = !over && !revealing && playable && view.phase == FootballPhase.CHOOSE && !busy
    var localWhy by remember { mutableStateOf<String?>(null) }
    val why = localWhy ?: view.why

    val pickable = when {
        !canChoose || draftKind == null -> emptySet()
        draftKind == FootballKind.MOVE -> view.legal.move.toSet()
        draftKind == FootballKind.TACKLE -> view.legal.tackle?.toSet() ?: emptySet()
        draftKind == FootballKind.BLOCK -> view.legal.block.toSet()
        else -> emptySet()
    }
    val pickableGoals = if (canChoose && draftKind == FootballKind.SHOOT) view.legal.shoot?.toSet() ?: emptySet()
    else emptySet()
    val guess = draftKind == FootballKind.TACKLE || draftKind == FootballKind.BLOCK
    val selectedCell = draft?.takeIf { it.kind != FootballKind.SHOOT }?.cell
    val selectedGoal = draft?.takeIf { it.kind == FootballKind.SHOOT }?.cell

    val frame = if (revealing) revealFrame(checkNotNull(round).outcome, kinds, step)
    else currentFrame(position, seat, draft)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        FootballBand(view, seat, peerName, over, revealing)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            FootballPitch(
                frame = frame, seat = seat,
                description = pitchDescription(view, frame, seat, peerName),
                pickable = pickable, pickableGoals = pickableGoals, guess = guess,
                selected = selectedCell, selectedGoal = selectedGoal, enabled = canChoose,
            ) { spot ->
                if (!canChoose) return@FootballPitch
                if (spot.isGoal) {
                    if (draftKind != FootballKind.SHOOT) localWhy = "只有射门才选门格"
                    else if (spot.goalRow !in pickableGoals) localWhy = "这是对方的球门"
                    else {
                        localWhy = null
                        dispatch(QijianAction.FootballTarget(spot.goalRow))
                    }
                } else if (draftKind == null) localWhy = "先选指令，再选目标"
                else if (draftKind == FootballKind.GUARD) localWhy = "护球不需要选格"
                else if (draftKind == FootballKind.SHOOT) localWhy = "射门要点上方的门格，或用下方的左角 / 中路 / 右角"
                else if (spot.cell !in pickable) localWhy = "${FootballRules.label(spot.cell)} 不是可用的相邻格"
                else {
                    localWhy = null
                    dispatch(QijianAction.FootballTarget(spot.cell))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            QMeta("我方向上进攻 ↑", Modifier.weight(1f))
            QMeta("↓ 对方向下进攻", Modifier.weight(1f), center = true)
        }
        if (canChoose && draftKind == FootballKind.SHOOT) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                for (row in FootballRules.GOAL_ROWS) {
                    val on = draft?.cell == row
                    QButton(FootballRules.GOAL_NAMES[row - 1], Modifier.weight(1f),
                        if (on) QTone.SECONDARY else QTone.OUTLINE, enabled = row in pickableGoals) {
                        localWhy = null
                        dispatch(QijianAction.FootballTarget(row))
                    }
                }
            }
        }
        FootballHint(view, why, over, revealing, revealDone, step, recap, lost, playable, iHold)
        view.fault?.let { fault ->
            Row(Modifier.fillMaxWidth().qClay(RoundedCornerShape(18.dp), SolidColor(Q.ochreSoft), 3.dp).padding(12.dp)) {
                QMeta(fault, color = Q.ochre)
            }
        }
        when {
            revealing -> FootballReveal(round, recap, kinds, step, seat, peerName)
            over -> Unit
            else -> FootballCommands(view, canChoose, iHold) { kind ->
                localWhy = null
                dispatch(QijianAction.FootballPick(kind))
            }
        }
        if (over && !revealing) FootballResult(match, view, peerName)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                revealing -> {
                    if (revealDone) {
                        QButton("回游戏列表", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
                        QButton(if (over) "查看终场" else "下一回合", Modifier.weight(1.65f)) {
                            showing = false
                            step = -1
                        }
                    } else {
                        QButton("跳过动画", Modifier.fillMaxWidth(), QTone.OUTLINE) { skip = true }
                    }
                }
                over -> {
                    QButton("回游戏列表", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
                    QButton(if (difficulty != null) "再来一局" else "再约一局", Modifier.weight(1.65f),
                        enabled = if (difficulty != null) state.canStartAi() else state.ready && !busy) {
                        dispatch(QijianAction.Rematch)
                    }
                }
                lost -> {
                    QButton("返回大厅", Modifier.weight(1f), QTone.OUTLINE) { navigate(QijianPage.GAMES) }
                    QButton("重新连接", Modifier.weight(1.65f), enabled = !state.busy) { dispatch(QijianAction.Retry) }
                }
                else -> {
                    QButton("认输", Modifier.weight(1f), QTone.GHOST, enabled = match.canResign() && !busy,
                        icon = "flag", onClick = resign)
                    val label = when {
                        view.phase == FootballPhase.LOCKED -> "已锁定"
                        draft == null -> "锁定"
                        else -> "锁定 ${commandLabel(draft, iHold)}"
                    }
                    QButton(label, Modifier.weight(1.65f),
                        enabled = canChoose && draft != null && view.phase == FootballPhase.CHOOSE) {
                        localWhy = null
                        dispatch(QijianAction.FootballLock)
                    }
                }
            }
        }
        if (over && !revealing && difficulty != null) {
            QButton("更换难度", Modifier.fillMaxWidth(), QTone.GHOST, enabled = state.canStartAi()) {
                dispatch(QijianAction.OpenAiSetup(BoardGame.FOOTBALL))
            }
        }
        state.invitation?.takeIf { over && it.status == QijianInviteStatus.INCOMING }?.let { invite ->
            QButton("收到${invite.game.title}邀请", Modifier.fillMaxWidth(), QTone.SECONDARY, icon = "mail") {
                navigate(QijianPage.INVITE)
            }
        }
        if (canChoose && draftKind in setOf(FootballKind.MOVE, FootballKind.TACKLE, FootballKind.BLOCK)) {
            FootballCursor(view, seat) { cell ->
                localWhy = null
                dispatch(QijianAction.FootballTarget(cell))
            }
        }
    }
}

private fun commandLabel(command: FootballCommand, holder: Boolean) = when (command.kind) {
    FootballKind.MOVE -> "${command.kind.title(holder)} ${FootballRules.label(command.cell)}"
    FootballKind.GUARD -> "护球"
    FootballKind.SHOOT -> "射门 ${FootballRules.GOAL_NAMES[command.cell - 1]}"
    FootballKind.TACKLE -> "抢断 ${FootballRules.label(command.cell)}"
    FootballKind.BLOCK -> "封堵 ${FootballRules.label(command.cell)}"
}

private fun currentFrame(position: FootballPosition, seat: Int, draft: FootballCommand?): PitchFrame {
    val shot = draft?.takeIf { it.kind == FootballKind.SHOOT }
    val walk = shot?.let { FootballRules.shotPath(position.cell(seat), it.cell, FootballRules.dir(seat)) }
    return PitchFrame(
        p1 = position.p1, p2 = position.p2, ball = Spot(position.cell(position.holder)), goalSide = seat,
        path = if (shot == null || walk == null) emptyList()
        else listOf(Spot(position.cell(seat))) + walk.map { Spot(it) } + Spot(-1, shot.cell),
    )
}

private fun revealFrame(outcome: FootballOutcome, kinds: List<Int>, step: Int): PitchFrame {
    val moved = step >= 0
    val holderCell = if (moved) outcome.toHolder else outcome.fromHolder
    val defenderCell = if (moved) outcome.toDefender else outcome.fromDefender
    val tackled = kinds.indexOf(1) in 0..step && outcome.tackled
    val shotShown = kinds.indexOf(2) in 0..step
    val p1 = if (outcome.holder == 1) holderCell else defenderCell
    val p2 = if (outcome.holder == 2) holderCell else defenderCell
    var ball = Spot(if (tackled) defenderCell else holderCell)
    var path = emptyList<Spot>()
    val cells = outcome.path
    if (shotShown && cells != null) {
        val cut = outcome.intercept?.let { cells.indexOf(it) + 1 } ?: cells.size
        val walk = cells.take(cut)
        path = listOf(Spot(holderCell)) + walk.map { Spot(it) }
        ball = if (outcome.goal) Spot(-1, outcome.holderCommand.cell) else Spot(walk.lastOrNull() ?: holderCell)
        if (outcome.goal) path = path + Spot(-1, outcome.holderCommand.cell)
    }
    return PitchFrame(
        p1 = p1, p2 = p2, ball = ball, path = path,
        block = if (moved) outcome.blockCell else null,
        tackle = if (kinds.indexOf(1) in 0..step) outcome.tackleCell else null,
        goalSide = outcome.holder,
    )
}

private fun pitchDescription(view: FootballView, frame: PitchFrame, seat: Int, peerName: String): String {
    val position = view.position
    val mine = position.holder == seat
    val draft = view.draft
    return buildString {
        append("球场：5 列 1 到 5，7 行 A 到 G，我方向上进攻，上下各三格球门。")
        append("比分 ${position.score(seat)} 比 ${position.score(FootballRules.other(seat))}，第 ${position.round} 回合。")
        append("你在 ${FootballRules.label(if (seat == 1) frame.p1 else frame.p2)}，")
        append("$peerName 在 ${FootballRules.label(if (seat == 1) frame.p2 else frame.p1)}。")
        append(if (mine) "我方持球。" else "$peerName 持球。")
        if (draft != null) append("已选 ${commandLabel(draft, mine)}。")
    }
}

@Composable
private fun FootballBand(view: FootballView, seat: Int, peerName: String, over: Boolean, revealing: Boolean) {
    val position = view.position
    val holder = position.holder
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().qClay(shape, SolidColor(Q.surface), 6.dp)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FootballSeat(Modifier.weight(1f), "你", true, holder == seat, position.cooldown(seat),
            when {
                over -> "终场"
                view.phase == FootballPhase.LOCKED || revealing -> "已锁定"
                view.draft != null -> "已选好"
                else -> "选择中"
            })
        Column(Modifier.widthIn(min = 74.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${position.score(seat)} : ${position.score(FootballRules.other(seat))}", color = Q.ink,
                fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 26.sp)
            Text("第 ${position.round} / ${FootballRules.MAX_ROUNDS} 回合", color = Q.muted,
                fontSize = 10.5.sp, lineHeight = 14.sp)
        }
        FootballSeat(Modifier.weight(1f), peerName, false, holder != seat,
            position.cooldown(FootballRules.other(seat)),
            when {
                over -> "终场"
                revealing -> "已揭晓"
                view.peerLocked -> "已锁定"
                else -> "未锁定"
            })
    }
}

@Composable
private fun FootballSeat(modifier: Modifier, name: String, self: Boolean, holder: Boolean, cooling: Boolean, status: String) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        QCritter(if (self) QCritter.FROG else QCritter.FOX, if (holder) QMood.HAPPY else QMood.CALM, Modifier.size(34.dp))
        Column(Modifier.weight(1f)) {
            Text("$name · ${if (holder) "持球" else "防守"}", color = Q.ink, fontWeight = FontWeight.Bold,
                fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
            Text(status, color = Q.muted, fontSize = 10.5.sp, lineHeight = 14.sp, maxLines = 1)
            if (cooling) Text("抢断冷却", color = Q.ochre, fontSize = 10.sp, lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FootballHint(
    view: FootballView, why: String?, over: Boolean, revealing: Boolean, revealDone: Boolean,
    step: Int, recap: FootballRecap?, lost: Boolean, playable: Boolean, iHold: Boolean,
) {
    val draft = view.draft
    val draftKind = view.draftKind
    val phase = when {
        view.fault != null -> "已停止"
        over && !revealing -> "终场"
        revealing -> if (revealDone) "本回合结果" else "揭晓"
        lost || !playable -> "重连中"
        view.phase == FootballPhase.LOCKED -> "已锁定"
        else -> "轮到你出招"
    }
    val text = when {
        revealing && step < 0 -> "双方指令同时揭晓。"
        revealing && recap != null && step < recap.steps.size -> recap.steps[step]
        revealing && recap != null -> recap.text(view.position.first)
        over -> FootballRules.reason(view.position)
        lost -> "保留最后一轮已确认的球场和比分，恢复后从已确认回合继续。"
        view.phase == FootballPhase.LOCKED -> if (view.peerLocked) "对方已锁定，正在揭晓…" else "等对方锁定；揭晓前只显示对方是否锁定。"
        why != null -> why
        draft != null -> "已选：${commandLabel(draft, iHold)}"
        draftKind == FootballKind.MOVE -> "${if (iHold) "带球" else "补位"}：点一个相邻格"
        draftKind == FootballKind.GUARD -> "护球：原地不动，本回合不会被抢断"
        draftKind == FootballKind.SHOOT -> "射门：点上方门格，或用下方的左角 / 中路 / 右角"
        draftKind == FootballKind.TACKLE -> "抢断：猜球会停在哪一个相邻格"
        draftKind == FootballKind.BLOCK -> "封堵：再选一个相邻格封住"
        else -> "先选指令，再选目标，最后锁定"
    }
    val warn = why != null || lost || !playable || view.fault != null
    Row(
        Modifier.fillMaxWidth().qClay(RoundedCornerShape(18.dp), SolidColor(if (warn) Q.ochreSoft else Q.surface), 3.dp)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(phase, Modifier.clip(CircleShape).background(if (warn) Q.ochre else Q.green)
            .padding(horizontal = 8.dp, vertical = 2.dp),
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 15.sp)
        QMeta(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = if (warn) Q.ochre else Q.ink2)
    }
}

@Composable
private fun FootballCommands(view: FootballView, enabled: Boolean, holder: Boolean, pick: (FootballKind) -> Unit) {
    val defs = if (holder) listOf(
        Triple(FootballKind.MOVE, "带球", "移到相邻格"),
        Triple(FootballKind.GUARD, "护球", "原地不被抢"),
        Triple(FootballKind.SHOOT, "射门", "门前两列起脚"),
    ) else listOf(
        Triple(FootballKind.MOVE, "补位", "移到相邻格"),
        Triple(FootballKind.TACKLE, "抢断", "猜球落点"),
        Triple(FootballKind.BLOCK, "封堵", "多封一格"),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        for ((kind, name, sub) in defs) {
            val off = when (kind) {
                FootballKind.SHOOT -> view.legal.shoot == null
                FootballKind.TACKLE -> view.legal.tackle == null
                else -> false
            }
            val on = view.draftKind == kind
            val shape = RoundedCornerShape(20.dp)
            Column(
                Modifier.weight(1f).heightIn(min = 54.dp)
                    .qClay(shape, SolidColor(if (on) Q.leaf else if (off) Q.surface2 else Q.surface), if (on) 6.dp else 3.dp)
                    .then(if (enabled) Modifier.clickable(role = Role.Button) { pick(kind) } else Modifier)
                    .semantics { contentDescription = "$name，$sub${if (off) "，当前不可用" else ""}" }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(name, color = if (on) Q.onGreen else if (off) Q.muted else Q.ink,
                    fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 19.sp)
                Text(sub, color = if (on) Q.green else Q.muted, fontSize = 10.5.sp, lineHeight = 14.sp)
            }
        }
    }
}

@Composable
private fun FootballReveal(
    round: FootballRound?, recap: FootballRecap?, kinds: List<Int>, step: Int, seat: Int, peerName: String,
) {
    if (round == null || recap == null) return
    val holder = round.before.holder
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        FootballRevealCard(Modifier.weight(1f), "你的指令", commandLabel(round.mine, holder == seat), false)
        FootballRevealCard(Modifier.weight(1f), "$peerName 的指令", commandLabel(round.theirs, holder != seat), true)
    }
    val names = listOf("① 移动", "② 抢断", "③ 射门")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        kinds.forEachIndexed { index, kind ->
            val on = step == index
            Text(names[kind], Modifier.clip(CircleShape).background(if (on) Q.green else Q.surface2)
                .padding(horizontal = 8.dp, vertical = 2.dp),
                color = if (on) Q.onGreen else Q.muted, fontSize = 11.sp, lineHeight = 15.sp,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
        }
    }
}

@Composable
private fun FootballRevealCard(modifier: Modifier, title: String, command: String, peer: Boolean) {
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.qClay(shape, SolidColor(Q.surface), 3.dp)
        .padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = Q.ink, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 18.sp)
        Text(command, color = if (peer) Q.ochre else Q.green, fontWeight = FontWeight.Bold,
            fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun FootballResult(match: QijianMatch, view: FootballView, peerName: String) {
    val position = view.position
    val seat = view.seat
    val title = when (match.result) {
        QijianResult.WIN -> "你赢了"
        QijianResult.LOSS -> if (match.aiDifficulty != null) "AI 赢了" else "对手赢了"
        else -> "这局和了"
    }
    val win = match.result == QijianResult.WIN
    val shape = RoundedCornerShape(30.dp)
    val face = if (win) Brush.verticalGradient(listOf(Color(0xFFF6FCEE), Color(0xFFE4F2D4)))
        else Brush.verticalGradient(listOf(Q.surface, Q.surface2))
    Box(Modifier.fillMaxWidth().qClay(shape, face, 10.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        if (win) WinConfetti()
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("终场 · 第 ${position.round} 回合", color = if (win) Q.green else Q.muted, style = QType.label)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, Modifier.semantics { heading() }, color = Q.ink,
                    fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 35.sp)
                QCritter(BoardGame.FOOTBALL.critter(), when (match.result) {
                    QijianResult.WIN -> QMood.HAPPY
                    QijianResult.LOSS -> QMood.SAD
                    else -> QMood.CALM
                }, Modifier.size(58.dp))
            }
            Text(match.reason ?: "对局已结束。", color = Q.ink2, style = QType.caption)
            Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FootballStat(Modifier.weight(1f), "你 ${position.score(seat)}",
                    if (match.result == QijianResult.WIN) "胜" else if (match.result == QijianResult.LOSS) "负" else "平",
                    match.result == QijianResult.WIN)
                FootballStat(Modifier.weight(1f), "$peerName ${position.score(FootballRules.other(seat))}",
                    if (match.result == QijianResult.LOSS) "胜" else if (match.result == QijianResult.WIN) "负" else "平",
                    match.result == QijianResult.LOSS)
            }
        }
    }
}

@Composable
private fun FootballStat(modifier: Modifier, name: String, outcome: String, winner: Boolean) {
    Column(modifier.background(if (winner) Q.leaf else Q.surface2, RoundedCornerShape(16.dp))
        .padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(name, color = if (winner) Q.onGreen else Q.ink, fontWeight = FontWeight.Bold,
            fontSize = 14.sp, lineHeight = 19.sp)
        Text(outcome, color = if (winner) Q.green else Q.muted, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

/** Keyboard and screen-reader path to the same cells the pitch accepts by tap. */
@Composable
private fun FootballCursor(view: FootballView, seat: Int, pick: (Int) -> Unit) {
    val position = view.position
    var cursor by remember(position.revision, view.draftKind) { mutableIntStateOf(position.cell(seat)) }
    val options = when (view.draftKind) {
        FootballKind.MOVE -> view.legal.move
        FootballKind.TACKLE -> view.legal.tackle.orEmpty()
        FootballKind.BLOCK -> view.legal.block
        else -> emptyList()
    }
    fun move(dRow: Int, dColumn: Int) {
        val row = (cursor / FootballRules.COLS + dRow).coerceIn(0, FootballRules.ROWS - 1)
        val column = (cursor % FootballRules.COLS + dColumn * FootballRules.dir(seat)).coerceIn(0, FootballRules.COLS - 1)
        cursor = row * FootballRules.COLS + column
    }
    Row(Modifier.fillMaxWidth().qClay(RoundedCornerShape(22.dp), SolidColor(Q.surface), 4.dp)
        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        QMeta("方向选点\n${FootballRules.label(cursor)} · ${if (cursor in options) "可选" else "不可选"}",
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        QIconButton("left", "向左选点", cursor / FootballRules.COLS > 0) { move(-1, 0) }
        QIconButton("up", "向上选点", cursor % FootballRules.COLS != FootballRules.COLS - 1) { move(0, 1) }
        QIconButton("down", "向下选点", cursor % FootballRules.COLS != 0) { move(0, -1) }
        QIconButton("right", "向右选点", cursor / FootballRules.COLS < FootballRules.ROWS - 1) { move(1, 0) }
    }
    QButton("选择 ${FootballRules.label(cursor)}", Modifier.fillMaxWidth(), QTone.OUTLINE, enabled = cursor in options) {
        pick(cursor)
    }
}

@Composable
private fun FootballPitch(
    frame: PitchFrame,
    seat: Int,
    description: String,
    pickable: Set<Int>,
    pickableGoals: Set<Int>,
    guess: Boolean,
    selected: Int?,
    selectedGoal: Int?,
    enabled: Boolean,
    onSpot: (Spot) -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    val latest by rememberUpdatedState(onSpot)
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }
    Canvas(
        Modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(PitchWidth / PitchHeight)
            .qClay(shape, SolidColor(PitchLight), 8.dp)
            .semantics { contentDescription = description }
            .then(if (enabled) Modifier.pointerInput(seat, pickable, pickableGoals) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    val at = spotAt(up.position, size.width.toFloat(), size.height.toFloat(), seat)
                    val from = spotAt(down.position, size.width.toFloat(), size.height.toFloat(), seat)
                    if (at == null || at != from) return@awaitEachGesture
                    up.consume()
                    latest(at)
                }
            } else Modifier),
    ) {
        val unit = size.width / PitchWidth
        val cell = CellUnit * unit
        val x0 = LeftGutter * unit
        val y0 = TopGutter * unit
        val pitchWidth = FootballRules.ROWS * cell
        val pitchHeight = FootballRules.COLS * cell
        val goalSize = Size(cell - 2 * PitchInset * unit, GoalDepth * unit - 4 * unit)
        fun xOf(row: Int) = x0 + row * cell
        fun yOf(column: Int) = if (seat == 1) y0 + (FootballRules.COLS - 1 - column) * cell else y0 + column * cell
        fun centerOf(cellIndex: Int) =
            Offset(xOf(cellIndex / FootballRules.COLS) + cell / 2, yOf(cellIndex % FootballRules.COLS) + cell / 2)
        fun goalTopLeft(goalRow: Int, top: Boolean) = if (top) {
            Offset(xOf(goalRow) + PitchInset * unit, y0 - GoalDepth * unit - 2 * unit)
        } else Offset(xOf(goalRow) + PitchInset * unit, y0 + pitchHeight + 2 * unit)
        fun goalCenter(goalRow: Int, top: Boolean) =
            goalTopLeft(goalRow, top) + Offset(goalSize.width / 2, goalSize.height / 2)
        fun spotCenter(spot: Spot) =
            if (spot.isGoal) goalCenter(spot.goalRow, frame.goalSide == seat) else centerOf(spot.cell)

        drawRoundRect(Brush.linearGradient(listOf(PitchLight, PitchDark)), Offset(x0, y0),
            Size(pitchWidth, pitchHeight), CornerRadius(10 * unit))
        for (column in 0 until FootballRules.COLS) {
            if (column % 2 == 1) drawRect(PitchDark.copy(alpha = .55f), Offset(x0, yOf(column)), Size(pitchWidth, cell))
        }
        val hair = PitchInk.copy(alpha = .08f)
        for (row in 1 until FootballRules.ROWS) {
            drawLine(hair, Offset(xOf(row), y0), Offset(xOf(row), y0 + pitchHeight), .7.dp.toPx())
        }
        for (column in 1 until FootballRules.COLS) {
            drawLine(hair, Offset(x0, yOf(column)), Offset(x0 + pitchWidth, yOf(column)), .7.dp.toPx())
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(4 * unit, 3 * unit))
        for (top in listOf(true, false)) {
            val zoneTop = if (top) y0 else y0 + pitchHeight - 2 * cell
            val zone = Offset(x0 + 3 * unit, zoneTop + 3 * unit)
            val zoneSize = Size(pitchWidth - 6 * unit, 2 * cell - 6 * unit)
            drawRoundRect(PitchInk.copy(alpha = .035f), zone, zoneSize, CornerRadius(9 * unit))
            drawRoundRect(PitchInk.copy(alpha = .3f), zone, zoneSize, CornerRadius(9 * unit),
                style = Stroke(1.dp.toPx(), pathEffect = dash))
            labelPaint.textSize = 9 * unit
            labelPaint.color = PitchInk.copy(alpha = .6f).toArgb()
            drawContext.canvas.nativeCanvas.drawText("射门区", x0 + pitchWidth / 2,
                if (top) zoneTop + 2 * cell - 6 * unit else zoneTop + 13 * unit, labelPaint)
        }
        val white = Color.White.copy(alpha = .8f)
        drawLine(white, Offset(x0, y0 + 3.5f * cell), Offset(x0 + pitchWidth, y0 + 3.5f * cell), 1.6f * unit)
        drawCircle(white, 20 * unit, Offset(x0 + pitchWidth / 2, y0 + pitchHeight / 2), style = Stroke(1.6f * unit))
        for (top in listOf(true, false)) {
            for (goalRow in FootballRules.GOAL_ROWS) {
                val at = goalTopLeft(goalRow, top)
                drawRoundRect(PitchShade.copy(alpha = .12f), at + Offset(0f, 1.5f * unit), goalSize, CornerRadius(7 * unit))
                drawRoundRect(Color(0xFFFFFDF7), at, goalSize, CornerRadius(7 * unit))
                if ((frame.goalSide == seat) == top && goalRow in pickableGoals) {
                    val chosen = selectedGoal == goalRow
                    drawRoundRect(PitchGold.copy(alpha = if (chosen) .4f else .16f), at, goalSize, CornerRadius(7 * unit))
                    drawRoundRect(if (chosen) PitchClay else PitchGold, at, goalSize, CornerRadius(7 * unit),
                        style = Stroke(if (chosen) 2.2f * unit else 1.5f * unit, pathEffect = if (chosen) null else dash))
                }
                labelPaint.textSize = 10 * unit
                labelPaint.color = PitchInk.copy(alpha = .75f).toArgb()
                drawContext.canvas.nativeCanvas.drawText(FootballRules.GOAL_NAMES[goalRow - 1],
                    at.x + goalSize.width / 2, at.y + goalSize.height / 2 + 3.5f * unit, labelPaint)
            }
        }
        labelPaint.textSize = 10 * unit
        labelPaint.color = PitchInk.copy(alpha = .6f).toArgb()
        drawContext.canvas.nativeCanvas.apply {
            for (row in 0 until FootballRules.ROWS) drawText((row + 1).toString(), xOf(row) + cell / 2, 10.5f * unit, labelPaint)
            for (column in 0 until FootballRules.COLS) {
                drawText(('A' + column).toString(), 8.5f * unit, yOf(column) + cell / 2 + 3.5f * unit, labelPaint)
            }
        }

        fun cellRect(cellIndex: Int, fill: Color, stroke: Color, width: Float, dashed: Boolean) {
            val at = Offset(xOf(cellIndex / FootballRules.COLS) + 4 * unit, yOf(cellIndex % FootballRules.COLS) + 4 * unit)
            val box = Size(cell - 8 * unit, cell - 8 * unit)
            drawRoundRect(fill, at, box, CornerRadius(9 * unit))
            drawRoundRect(stroke, at, box, CornerRadius(9 * unit),
                style = Stroke(width, pathEffect = if (dashed) dash else null))
        }
        val tone = if (guess) PitchClay else PitchInk
        for (cellIndex in pickable) cellRect(cellIndex, tone.copy(alpha = .10f), tone.copy(alpha = .55f), 1.4f * unit, true)
        frame.block?.let { cellRect(it, PitchClay.copy(alpha = .16f), PitchClay, 1.8f * unit, false) }
        frame.tackle?.let { cellRect(it, PitchClay.copy(alpha = .28f), PitchClay, 2.2f * unit, false) }
        selected?.let { cellRect(it, tone.copy(alpha = .28f), tone, 2.2f * unit, false) }
        if (frame.path.size > 1) {
            val points = frame.path.map { spotCenter(it) }
            for (index in 0 until points.size - 1) {
                drawLine(PitchGold, points[index], points[index + 1], 2.6f * unit,
                    pathEffect = if (frame.block == null && frame.tackle == null) null else dash)
            }
        }
        val radius = 14 * unit
        val me = centerOf(if (seat == 1) frame.p1 else frame.p2)
        val peer = centerOf(if (seat == 1) frame.p2 else frame.p1)
        drawCircle(PitchShade.copy(alpha = .18f), radius, me + Offset(0f, radius * .12f))
        drawCircle(Color(0xFFEAF6DE), radius, me)
        drawCircle(PitchInk.copy(alpha = .45f), radius, me, style = Stroke(1.4f * unit))
        qDrawCritter(QCritter.FROG, me, radius * .8f, QMood.HAPPY)
        drawRoundRect(PitchShade.copy(alpha = .18f), peer - Offset(radius, radius) + Offset(0f, radius * .12f),
            Size(radius * 2, radius * 2), CornerRadius(8 * unit))
        drawRoundRect(Color(0xFFFFEFE6), peer - Offset(radius, radius), Size(radius * 2, radius * 2), CornerRadius(8 * unit))
        drawRoundRect(PeerClay, peer - Offset(radius, radius), Size(radius * 2, radius * 2), CornerRadius(8 * unit),
            style = Stroke(1.4f * unit))
        qDrawCritter(QCritter.FOX, peer, radius * .8f, QMood.CALM)
        val ball = spotCenter(frame.ball) + Offset(cell * .275f, cell * .275f)
        drawCircle(PitchShade.copy(alpha = .2f), 6.2f * unit, ball + Offset(0f, 1f * unit))
        drawCircle(Color.White, 6.2f * unit, ball)
        drawCircle(Color(0xFF4A433B), 6.2f * unit, ball, style = Stroke(1.3f * unit))
        drawCircle(Color(0xFF4A433B), .8f * unit, ball + Offset(-2f * unit, -1.2f * unit))
        drawCircle(Color(0xFF4A433B), .8f * unit, ball + Offset(2f * unit, -1.2f * unit))
        drawArc(Color(0xFF4A433B), 20f, 140f, false, ball + Offset(-3f * unit, -1.6f * unit),
            Size(6f * unit, 5f * unit), style = Stroke(1.1f * unit))
    }
}

private fun spotAt(point: Offset, width: Float, height: Float, seat: Int): Spot? {
    val unit = width / PitchWidth
    val cell = CellUnit * unit
    val x0 = LeftGutter * unit
    val y0 = TopGutter * unit
    val pitchHeight = FootballRules.COLS * cell
    val row = floor((point.x - x0) / cell).toInt()
    if (row !in 0 until FootballRules.ROWS) return null
    if (point.y < y0) {
        return if (point.y >= y0 - GoalDepth * unit - 2 * unit && row in FootballRules.GOAL_ROWS) Spot(-1, row) else null
    }
    if (point.y > y0 + pitchHeight) {
        return if (point.y <= y0 + pitchHeight + GoalDepth * unit + 2 * unit && row in FootballRules.GOAL_ROWS) Spot(-1, row) else null
    }
    val index = floor((point.y - y0) / cell).toInt()
    if (index !in 0 until FootballRules.COLS) return null
    val column = if (seat == 1) FootballRules.COLS - 1 - index else index
    return Spot(row * FootballRules.COLS + column)
}
