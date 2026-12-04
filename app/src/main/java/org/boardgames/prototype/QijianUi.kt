package org.boardgames.prototype

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal val QPaper = Color(0xFFF8F9F3)
internal val QWhite = Color(0xFFFFFEFA)
internal val QInk = Color(0xFF26362E)
internal val QMuted = Color(0xFF526359)
internal val QGreen = Color(0xFF224638)
internal val QLeaf = Color(0xFFE5EEE1)
internal val QLine = Color(0xFFDCE4D8)
internal val QOchre = Color(0xFF984B34)
private val QWarm = Color(0xFFF6ECE0)
private val QScheme = lightColorScheme(
    primary = QGreen, onPrimary = QWhite, secondary = QGreen, onSecondary = QWhite,
    secondaryContainer = QLeaf, onSecondaryContainer = QGreen, background = QPaper,
    onBackground = QInk, surface = QWhite, onSurface = QInk, onSurfaceVariant = QMuted,
    outline = Color(0xFFA9BCAB), outlineVariant = QLine, error = QOchre,
)

private val tabs = listOf(QijianPage.GAMES, QijianPage.FRIENDS, QijianPage.INVITES)
private fun QijianPage.title() = when (this) {
    QijianPage.GAMES -> "游戏"
    QijianPage.DETAIL -> "棋桌"
    QijianPage.FRIENDS -> "好友"
    QijianPage.PAIR -> "添加好友"
    QijianPage.PAIR_CONFIRM -> "配对"
    QijianPage.FRIEND_DETAIL -> "配对管理"
    QijianPage.INVITES -> "邀请"
    QijianPage.INVITE -> "好友邀请"
    QijianPage.JOIN -> "加入房间"
    QijianPage.MATCH -> "五子棋"
}

private fun QijianPage.parent() = when (this) {
    QijianPage.DETAIL, QijianPage.MATCH, QijianPage.JOIN -> QijianPage.GAMES
    QijianPage.PAIR, QijianPage.PAIR_CONFIRM, QijianPage.FRIEND_DETAIL -> QijianPage.FRIENDS
    QijianPage.INVITE -> QijianPage.INVITES
    else -> null
}

private enum class QDialog { RULES, REVERSI, UNPAIR, CANCEL_PAIR, CANCEL_INVITE, RESIGN, MATCH_MENU }

@Composable
internal fun QijianApp(state: QijianState, dispatch: (QijianAction) -> Unit, openDiagnostics: () -> Unit) {
    val page = state.page
    val navigate: (QijianPage) -> Unit = { dispatch(QijianAction.Navigate(it)) }
    val parent = page.parent()
    val newInvite = state.invitation?.status == QijianInviteStatus.INCOMING
    val pages = rememberSaveableStateHolder()
    var dialog by rememberSaveable(page) { mutableStateOf<QDialog?>(null) }
    BackHandler(parent != null) { parent?.let(navigate) }

    MaterialTheme(colorScheme = QScheme) {
        Surface(Modifier.fillMaxSize(), color = QPaper) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                AppBar(page, newInvite, navigate, onMenu = { dialog = QDialog.MATCH_MENU },
                    isRoom = state.invitation?.type == QijianInviteType.ROOM)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    pages.SaveableStateProvider(page.name) {
                        Column(
                            Modifier.widthIn(max = if (page == QijianPage.MATCH) 600.dp else 520.dp)
                                .fillMaxWidth().fillMaxHeight().verticalScroll(rememberScrollState())
                                .padding(horizontal = if (page == QijianPage.MATCH) 11.dp else 20.dp)
                                .padding(top = 6.dp, bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (page != QijianPage.PAIR && page != QijianPage.JOIN) {
                                state.message?.let { Message(it) { dispatch(QijianAction.ClearMessage) } }
                            }
                            when (page) {
                                QijianPage.GAMES -> Games(navigate, { dialog = QDialog.REVERSI }, openDiagnostics)
                                QijianPage.DETAIL -> GameDetail(state, dispatch, navigate) { dialog = QDialog.RULES }
                                QijianPage.FRIENDS -> FriendsList(state, dispatch, navigate)
                                QijianPage.PAIR -> PairPage(state, dispatch, navigate)
                                QijianPage.PAIR_CONFIRM -> PairConfirm(state, dispatch, navigate) { dialog = QDialog.CANCEL_PAIR }
                                QijianPage.FRIEND_DETAIL -> FriendDetail(state, navigate) { dialog = QDialog.UNPAIR }
                                QijianPage.INVITES -> InvitesList(state, navigate)
                                QijianPage.INVITE -> InvitePage(state, dispatch, navigate) { dialog = QDialog.CANCEL_INVITE }
                                QijianPage.JOIN -> JoinPage(state, dispatch)
                                QijianPage.MATCH -> QijianMatchPage(state, dispatch, navigate) { dialog = QDialog.RESIGN }
                            }
                        }
                    }
                }
                if (page in tabs) BottomTabs(page, newInvite, navigate)
            }
        }
        dialog?.let { current ->
            val dismiss = { dialog = null }
            val room = state.invitation?.type == QijianInviteType.ROOM
            val (title, detail, confirm) = when (current) {
                QDialog.RULES -> Triple("五子棋规则", "15 × 15 棋盘，黑先白后，无禁手。率先横、竖或斜向连成五颗或更多棋子的一方获胜。棋盘下满且无人连五则为和局。", "知道了")
                QDialog.REVERSI -> Triple("黑白棋 · 筹备中", "在 8 × 8 棋盘上夹住并翻转对方的棋子，争取在终局占据更多格子。当前尚未开放对局。", "知道了")
                QDialog.UNPAIR -> Triple("解除配对？", "解除后不能直接邀请这位好友。此操作仅影响本机，之后可以重新配对。", "解除配对")
                QDialog.CANCEL_PAIR -> Triple("取消配对？", "这次配对请求将结束。你可以重新发起配对。", "取消配对")
                QDialog.CANCEL_INVITE -> if (room) Triple("取消房间？", "好友将不能再使用这个邀请码加入。", "取消房间")
                    else Triple("取消邀请？", "好友将不能再接受这个邀请。", "取消邀请")
                QDialog.RESIGN -> Triple("确认认输？", "对手将赢得这盘棋。确认后不能撤销。", "确认认输")
                QDialog.MATCH_MENU -> Triple("棋局操作", "回到游戏列表不会判负。可从「邀请」返回当前对局。", "回游戏列表")
            }
            val action = when (current) {
                QDialog.UNPAIR -> QijianAction.Unpair.takeIf { state.friendId != null && !state.busy }
                QDialog.CANCEL_PAIR -> QijianAction.CancelPair.takeIf { state.pairPeer != null }
                QDialog.CANCEL_INVITE -> QijianAction.CancelInvite.takeIf { state.invitation?.canCancel() == true }
                QDialog.RESIGN -> QijianAction.Resign.takeIf { state.match?.canResign() == true && !state.busy }
                else -> null
            }
            val destructive = current in listOf(QDialog.UNPAIR, QDialog.CANCEL_PAIR, QDialog.CANCEL_INVITE, QDialog.RESIGN)
            AlertDialog(
                onDismissRequest = { dismiss() }, containerColor = QPaper,
                title = { Text(title, color = QInk) }, text = { QMeta(detail) },
                confirmButton = {
                    QButton(confirm, tone = if (destructive) QTone.DANGER else QTone.PRIMARY,
                        enabled = !destructive || action != null) {
                        dismiss()
                        action?.let(dispatch)
                        if (current == QDialog.MATCH_MENU) navigate(QijianPage.GAMES)
                    }
                },
                dismissButton = if (destructive || current == QDialog.MATCH_MENU) {
                    { QButton(if (current == QDialog.RESIGN) "继续下棋" else "返回", tone = QTone.GHOST) { dismiss() } }
                } else null,
            )
        }
    }
}

@Composable
private fun AppBar(page: QijianPage, incoming: Boolean, navigate: (QijianPage) -> Unit, onMenu: () -> Unit, isRoom: Boolean) {
    val parent = page.parent()
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (parent == null) {
            Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(QLeaf), contentAlignment = Alignment.Center) {
                    QIcon("logo", QGreen)
                }
                Text("棋间", color = QGreen, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, fontSize = 17.sp, letterSpacing = 1.sp)
            }
            QIconButton("mail", if (incoming) "查看邀请，有新邀请" else "查看邀请", badge = incoming) { navigate(QijianPage.INVITES) }
        } else {
            QIconButton("back", "返回") { navigate(parent) }
            Text(if (page == QijianPage.INVITE && isRoom) "邀请码房间" else page.title(),
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center, color = QInk, fontWeight = FontWeight.Bold,
                fontFamily = if (page == QijianPage.MATCH) FontFamily.Serif else FontFamily.Default, fontSize = 16.sp)
            when {
                page == QijianPage.MATCH -> QIconButton("more", "棋局操作", onClick = onMenu)
                page != QijianPage.INVITE && incoming -> QIconButton("mail", "收到新邀请", badge = true) { navigate(QijianPage.INVITE) }
                else -> Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun BottomTabs(page: QijianPage, incoming: Boolean, navigate: (QijianPage) -> Unit) {
    HorizontalDivider(color = QLine)
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp).selectableGroup()) {
        tabs.forEachIndexed { index, tab ->
            val selected = tab == page
            val badge = tab == QijianPage.INVITES && incoming
            val tone = if (selected) QGreen else QMuted
            Column(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
                .selectable(selected = selected, role = Role.Tab) { navigate(tab) }
                .then(if (badge) Modifier.semantics { contentDescription = "邀请，有新邀请" } else Modifier)
                .padding(vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(49.dp, 26.dp).clip(CircleShape).background(if (selected) QLeaf else Color.Transparent),
                    contentAlignment = Alignment.Center) {
                    QIcon(listOf("grid", "friends", "mail")[index], tone)
                    if (badge) Badge(Modifier.align(Alignment.TopEnd).padding(end = 7.dp, top = 2.dp))
                }
                Text(tab.title(), color = tone, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Badge(modifier: Modifier = Modifier) = Box(modifier.size(7.dp).background(QOchre, CircleShape))

@Composable
internal fun QIconButton(icon: String, label: String, enabled: Boolean = true, badge: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        QIcon(icon, if (enabled) QGreen else QMuted.copy(alpha = .5f))
        if (badge) Badge(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp))
    }
}

@Composable
internal fun QHeading(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 4.dp, bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 37.sp, color = QInk)
        subtitle?.let { QMeta(it) }
    }
}

@Composable
internal fun QMeta(text: String, modifier: Modifier = Modifier, color: Color = QMuted, center: Boolean = false) {
    Text(text, modifier, color = color, fontSize = 14.sp, lineHeight = 20.sp,
        textAlign = if (center) TextAlign.Center else TextAlign.Start)
}

@Composable
private fun QTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = QInk, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 23.sp)
}

@Composable
private fun Eyebrow(text: String, color: Color = QMuted) {
    Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 15.sp, letterSpacing = 1.5.sp)
}

@Composable
internal fun QTag(text: String, quiet: Boolean = false, warm: Boolean = false, dot: Boolean = true) {
    val tone = if (warm) Color(0xFF754331) else if (quiet) QMuted else QGreen
    Row(Modifier.background(if (warm) QWarm else if (quiet) Color(0xFFEDF0E9) else QLeaf, CircleShape)
        .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (dot) Box(Modifier.size(6.dp).background(tone, CircleShape))
        Text(text, color = tone, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

internal enum class QTone { PRIMARY, SECONDARY, OUTLINE, GHOST, DANGER, HERO }

@Composable
internal fun QButton(text: String, modifier: Modifier = Modifier, tone: QTone = QTone.PRIMARY,
                     enabled: Boolean = true, icon: String? = null, onClick: () -> Unit) {
    val shape = if (tone == QTone.HERO) CircleShape else RoundedCornerShape(13.dp)
    val bg = when (tone) {
        QTone.PRIMARY -> QGreen
        QTone.SECONDARY -> QLeaf
        QTone.OUTLINE, QTone.HERO -> QWhite
        QTone.GHOST -> Color.Transparent
        QTone.DANGER -> Color(0xFFF5E9E3)
    }
    val fg = when (tone) {
        QTone.PRIMARY -> QWhite
        QTone.DANGER -> Color(0xFF8B3827)
        else -> QGreen
    }
    Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = shape,
        border = if (tone == QTone.OUTLINE && enabled) androidx.compose.foundation.BorderStroke(1.dp, QLine) else null,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = fg,
            disabledContainerColor = Color(0xFFE9EEE7), disabledContentColor = Color(0xFF57665C))) {
        if (icon != null) {
            QIcon(icon, if (enabled) fg else Color(0xFF57665C), Modifier.size(17.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = if (tone == QTone.HERO) 13.sp else 14.sp,
            lineHeight = 19.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun QCard(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(14.dp), content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(QWhite).border(1.dp, QLine, shape).padding(padding),
        verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
}

@Composable
private fun LinkCard(title: String, subtitle: String, icon: String, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(QWhite).border(1.dp, QLine, shape)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 68.dp).padding(13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(39.dp).background(QLeaf, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { QIcon(icon, QGreen) }
        Column(Modifier.weight(1f)) { QTitle(title); QMeta(subtitle) }
        QIcon("next", if (enabled) QGreen else QMuted.copy(alpha = .5f))
    }
}

@Composable
private fun Banner(text: String, icon: String = "link", warm: Boolean = false) {
    Row(Modifier.fillMaxWidth().background(if (warm) QWarm else QLeaf, RoundedCornerShape(12.dp)).padding(11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        val tone = if (warm) Color(0xFF754331) else QGreen
        QIcon(icon, tone, Modifier.size(17.dp))
        QMeta(text, color = tone)
    }
}

@Composable
private fun Message(text: String, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(QWarm, RoundedCornerShape(12.dp)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        QMeta(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.padding(vertical = 8.dp), color = Color(0xFF754331))
        QIconButton("close", "关闭消息", onClick = onDismiss)
    }
}

@Composable
private fun Section(title: String, caption: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        QTitle(title, Modifier.weight(1f).semantics { heading() })
        caption?.let { QMeta(it) }
    }
}

@Composable
private fun Empty(title: String, subtitle: String, icon: String, button: String, tone: QTone = QTone.PRIMARY, onClick: () -> Unit) {
    QCard(padding = PaddingValues(horizontal = 16.dp, vertical = 23.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(58.dp).background(QLeaf, RoundedCornerShape(21.dp)), contentAlignment = Alignment.Center) {
                QIcon(icon, QGreen, Modifier.size(27.dp))
            }
            QTitle(title)
            QMeta(subtitle, center = true)
            Spacer(Modifier.height(3.dp))
            QButton(button, tone = tone, onClick = onClick)
        }
    }
}

@Composable
private fun Hero(detail: Boolean, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 180.dp).clip(RoundedCornerShape(22.dp))
        .background(Brush.horizontalGradient(listOf(Color(0xFF264A3A), Color(0xFF41664E))))) {
        val artSize = (maxWidth * .43f).coerceIn(90.dp, 166.dp)
        MiniBoard(Modifier.align(Alignment.BottomEnd).offset(x = 9.dp, y = 18.dp).size(artSize).rotate(-15f))
        Column(Modifier.padding(16.dp).widthIn(max = maxWidth - artSize * .75f),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Eyebrow(if (detail) "GOMOKU / 双人对局" else "01 / 好友棋桌", Color(0xFFD8E6D5))
            Text("五子棋", color = QWhite, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                fontSize = 34.sp, lineHeight = 41.sp)
            QMeta(if (detail) "十五路棋盘 · 自由规则" else "黑白落子，五颗连成一线。", color = Color(0xFFD8E6D5))
            Spacer(Modifier.height(3.dp))
            QButton(if (detail) "查看规则" else "进入棋桌", tone = QTone.HERO, icon = if (detail) "book" else "next", onClick = onClick)
        }
    }
}

@Composable
private fun MiniBoard(modifier: Modifier, reversi: Boolean = false) {
    val shape = RoundedCornerShape(if (reversi) 11.dp else 13.dp)
    val edge = if (reversi) Color(0xFF8EAB95) else Color(0xFFAA875E)
    Canvas(modifier.shadow(3.dp, shape).clip(shape).border(1.dp, edge, shape)) {
        val wood = if (reversi) listOf(Color(0xFFB9CDB7), Color(0xFF91AD97)) else listOf(Color(0xFFE7CFAA), Color(0xFFD4B281))
        drawRect(Brush.linearGradient(wood))
        val grid = if (reversi) Color(0xFF698775) else Color(0xFFA47E52)
        if (!reversi) for (i in 0..20) {
            val y = size.height * i / 20f
            drawLine(grid.copy(alpha = .16f), Offset(0f, y), Offset(size.width, y + size.height * .08f), .6.dp.toPx())
        }
        val start = size.width * .12f
        val end = size.width * .88f
        val step = (end - start) / 5
        for (i in 0..5) {
            val p = start + step * i
            drawLine(grid, Offset(p, start), Offset(p, end), .7.dp.toPx())
            drawLine(grid, Offset(start, p), Offset(end, p), .7.dp.toPx())
        }
        val positions = if (reversi) listOf(2 to 2, 3 to 2, 2 to 3, 3 to 3) else listOf(1 to 1, 2 to 2, 3 to 3, 4 to 2, 3 to 1)
        positions.forEachIndexed { i, (x, y) ->
            val black = if (reversi) i == 1 || i == 2 else i < 3
            qDrawStone(Offset(start + x * step, start + y * step), size.width * .069f, black)
        }
    }
}

@Composable
private fun Games(navigate: (QijianPage) -> Unit, reversi: () -> Unit, diagnostics: () -> Unit) {
    QHeading("游戏", "挑一款游戏，约好友下一盘。")
    Hero(false) { navigate(QijianPage.DETAIL) }
    Section("更多游戏", "下一款")
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(QWhite).border(1.dp, QLine, shape)
        .clickable(role = Role.Button, onClick = reversi).padding(13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        MiniBoard(Modifier.size(58.dp), reversi = true)
        Column(Modifier.weight(1f)) { QTitle("黑白棋"); QMeta("翻转棋子，占据更多格子") }
        QTag("筹备中", quiet = true, dot = false)
    }
    Section("加入好友房间")
    LinkCard("输入游戏邀请码", "不用先配对，也能下一盘", "link") { navigate(QijianPage.JOIN) }
    QButton("联机诊断", Modifier.fillMaxWidth(), QTone.GHOST, onClick = diagnostics)
}

private fun QijianState.liveMatch() = match != null && match.result == null
private fun QijianState.canStart() = ready && !busy && !liveMatch() && invitation?.isActive() != true
private fun QijianState.canInvite() = canStart() && online && friendId != null

@Composable
private fun GameDetail(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, rules: () -> Unit) {
    Hero(true, rules)
    Section("和好友开局")
    if (state.friendId != null) {
        QCard { Person(state, "已配对好友") }
        QButton("邀请好友", Modifier.fillMaxWidth(), enabled = state.canInvite(), icon = "mail") { dispatch(QijianAction.Invite) }
    } else {
        QMeta("还没有配对好友。你可以先添加好友，也可以创建临时房间。")
        QButton("添加好友", Modifier.fillMaxWidth(), icon = "plus") { navigate(QijianPage.PAIR) }
    }
    PlayBlocker(state, navigate)
    LinkCard("创建邀请码房间", "分享给好友，加入后直接开局", "share", enabled = state.canStart()) { dispatch(QijianAction.CreateRoom) }
    LinkCard("输入游戏邀请码", "加入好友已经创建的房间", "link") { navigate(QijianPage.JOIN) }
}

@Composable
private fun PlayBlocker(state: QijianState, navigate: (QijianPage) -> Unit) {
    when {
        state.liveMatch() -> LinkCard("返回当前对局", "继续这盘五子棋", "grid") { navigate(QijianPage.MATCH) }
        state.invitation?.isActive() == true -> LinkCard("查看当前邀请", state.invitation.label(), "mail") { navigate(QijianPage.INVITE) }
        !state.ready -> QMeta("联机服务尚未就绪。")
    }
}

@Composable
private fun Avatar(isSelf: Boolean, big: Boolean = false) {
    Box(Modifier.size(if (big) 54.dp else 43.dp)
        .background(if (isSelf) Color(0xFFDCE9DF) else Color(0xFFEEE6D8), RoundedCornerShape(if (big) 17.dp else 14.dp)),
        contentAlignment = Alignment.Center) {
        Text(if (isSelf) "我" else "友", color = if (isSelf) Color(0xFF325245) else Color(0xFF745740),
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = if (big) 24.sp else 20.sp)
    }
}

@Composable
private fun Person(state: QijianState, caption: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(false)
        Column(Modifier.weight(1f)) { QTitle("好友设备"); QMeta(caption) }
        val playing = state.liveMatch() && state.invitation?.type == QijianInviteType.DIRECT && state.invitation.peerId == state.friendId
        QTag(if (playing) "对局中" else if (state.online) "在线" else "暂不可达", quiet = !playing && !state.online)
    }
}

@Composable
private fun FriendsList(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit) {
    QHeading("好友", "配对后，可以直接邀请对方下棋。")
    if (state.friendId != null) {
        QCard { Person(state, "已配对设备") }
        QButton("邀请玩五子棋", Modifier.fillMaxWidth(), enabled = state.canInvite(), icon = "mail") { dispatch(QijianAction.Invite) }
        LinkCard("管理配对", "查看配对身份或解除配对", "link") { navigate(QijianPage.FRIEND_DETAIL) }
        QMeta("「暂不可达」也可能是好友切到了后台，不一定是网络故障。")
        PlayBlocker(state, navigate)
    } else {
        Empty("还没有配对好友", "把配对码分享给好友，双方确认后就能互相邀请。", "friends", "添加好友") { navigate(QijianPage.PAIR) }
    }
    if (state.pairPeer != null) {
        Section("待确认")
        LinkCard("查看配对请求", "双方确认后才保存配对", "link") { navigate(QijianPage.PAIR_CONFIRM) }
    }
}

@Composable
private fun PairPage(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit) {
    QHeading("添加好友", "配对码用于保存好友关系，不会开始游戏。")
    state.message?.let { Message(it) { dispatch(QijianAction.ClearMessage) } }
    if (state.friendId != null) {
        Banner("已经保存一台好友设备。")
        LinkCard("管理配对", "查看配对身份或解除配对", "link") { navigate(QijianPage.FRIEND_DETAIL) }
        return
    }
    if (state.pairPeer != null) {
        LinkCard("查看配对请求", "双方确认后才保存配对", "link") { navigate(QijianPage.PAIR_CONFIRM) }
        return
    }
    QCard {
        QTitle("我的配对码")
        QMeta("好友在「添加好友」中输入这串码。")
        val code = state.pairCode
        if (code != null) {
            CodeBlock(code)
            ShareActions(code, "配对码")
        } else {
            QButton("生成配对码", Modifier.fillMaxWidth(), QTone.SECONDARY, enabled = state.ready && !state.busy) { dispatch(QijianAction.GeneratePairCode) }
        }
    }
    QCard {
        CodeForm("对方的配对码", "粘贴或输入配对码", if (state.busy) "正在请求…" else "请求配对", !state.busy) { dispatch(QijianAction.EnterPair(it)) }
    }
    if (!state.ready) QMeta("联机服务尚未就绪。")
}

@Composable
private fun PairConfirm(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, cancel: () -> Unit) {
    val peer = state.pairPeer
    if (peer == null) {
        if (state.friendId != null) {
            QHeading("配对成功", "已保存这位好友，可以邀请下棋。")
            QCard { Person(state, "已配对") }
            QButton("前往好友列表", Modifier.fillMaxWidth()) { navigate(QijianPage.FRIENDS) }
        } else {
            QHeading("配对未完成", "当前没有待确认的配对请求。")
            QButton("返回添加好友", Modifier.fillMaxWidth()) { navigate(QijianPage.PAIR) }
        }
        return
    }
    val confirmed = state.pairConfirmed
    QHeading(if (confirmed) "等待好友确认" else "确认配对", "只有双方确认后，才会保存这台设备。")
    QCard(padding = PaddingValues(11.dp)) {
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(QLeaf, QPaper, QLeaf)), RoundedCornerShape(12.dp)).padding(13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PairIdentity(true, state.deviceId, Modifier.weight(1f))
            Box(Modifier.size(33.dp).background(QWhite, CircleShape).border(1.dp, QLine, CircleShape), contentAlignment = Alignment.Center) { QIcon("link", QGreen) }
            PairIdentity(false, peer, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            QMeta("对方设备尾号 · ${peer.takeLast(8)}", Modifier.weight(1f))
            QTag(if (confirmed) "你已确认" else "待确认", dot = false)
        }
    }
    Banner(if (confirmed) "等好友也确认后，就能从好友列表邀请。" else "确认这是你认识的好友，再保存这台设备。")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QButton("取消配对", Modifier.weight(1f), QTone.OUTLINE, onClick = cancel)
        QButton(if (confirmed) "已确认" else "确认是好友", Modifier.weight(1f), enabled = state.ready && !confirmed) { dispatch(QijianAction.ConfirmPair) }
    }
}

@Composable
private fun PairIdentity(self: Boolean, id: String?, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Avatar(self, big = true)
        QTitle(if (self) "你" else "对方设备")
        id?.let { QMeta(it.takeLast(8), center = true) }
    }
}

@Composable
private fun FriendDetail(state: QijianState, navigate: (QijianPage) -> Unit, unpair: () -> Unit) {
    QHeading("配对详情", "配对仅保存在这台设备上。")
    if (state.friendId != null) {
        QCard { Person(state, "设备标识尾号 · ${state.friendId.takeLast(8)}") }
        QButton("解除配对", Modifier.fillMaxWidth(), QTone.DANGER, enabled = !state.busy, onClick = unpair)
    } else QButton("添加好友", Modifier.fillMaxWidth()) { navigate(QijianPage.PAIR) }
}

private fun QijianInvitation.isActive() = when (status) {
    QijianInviteStatus.SENDING, QijianInviteStatus.WAITING, QijianInviteStatus.INCOMING, QijianInviteStatus.OPENING -> true
    else -> false
}

private fun QijianInvitation.canCancel() = status == QijianInviteStatus.SENDING || status == QijianInviteStatus.WAITING

private fun QijianInvitation.label() = when (status) {
    QijianInviteStatus.SENDING -> if (type == QijianInviteType.ROOM) "正在创建房间" else "正在发送"
    QijianInviteStatus.WAITING -> if (type == QijianInviteType.ROOM) "等待好友加入" else "已送达 · 等待接受"
    QijianInviteStatus.INCOMING -> "待接受"
    QijianInviteStatus.OPENING -> "正在开局"
    QijianInviteStatus.STARTED -> "已开局"
    QijianInviteStatus.CANCELLED -> if (type == QijianInviteType.ROOM) "房间已取消" else "邀请已取消"
    QijianInviteStatus.DECLINED -> "邀请已拒绝"
    QijianInviteStatus.EXPIRED -> if (type == QijianInviteType.ROOM) "邀请码已过期" else "邀请已过期"
    QijianInviteStatus.FAILED -> if (type == QijianInviteType.ROOM) "房间连接失败" else "邀请未送达"
    QijianInviteStatus.BUSY -> "好友正在忙"
}

@Composable
private fun InvitesList(state: QijianState, navigate: (QijianPage) -> Unit) {
    QHeading("邀请", "查看发出和收到的好友邀请。")
    state.match?.let {
        LinkCard(if (it.result == null) "返回当前对局" else "查看对局结果",
            if (it.result != null) "五子棋 · 已结束" else if (it.connection == QijianConnection.ONLINE) "继续这盘五子棋"
            else "查看棋盘与重连状态", "grid") { navigate(QijianPage.MATCH) }
    }
    val invitation = state.invitation
    if (invitation != null) {
        val title = when {
            invitation.type == QijianInviteType.ROOM -> "邀请码房间"
            invitation.status == QijianInviteStatus.INCOMING -> "收到五子棋邀请"
            invitation.status == QijianInviteStatus.WAITING || invitation.status == QijianInviteStatus.SENDING -> "发出的五子棋邀请"
            invitation.status == QijianInviteStatus.OPENING -> "五子棋邀请"
            else -> "上一次邀请"
        }
        LinkCard(title, invitation.label(), "mail") { navigate(QijianPage.INVITE) }
    } else if (state.match == null) {
        Empty("暂时没有邀请", "挑一款游戏，就可以邀请好友开局。", "mail", "看看游戏", QTone.SECONDARY) { navigate(QijianPage.GAMES) }
    }
}

@Composable
private fun InvitePage(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, cancel: () -> Unit) {
    val invite = state.invitation
    if (invite == null) { InvitesList(state, navigate); return }
    val room = invite.type == QijianInviteType.ROOM
    val status = invite.status
    val incoming = status == QijianInviteStatus.INCOMING
    val waiting = status == QijianInviteStatus.WAITING
    val code = invite.code?.takeIf { room && waiting }
    val title = when {
        incoming -> "收到五子棋邀请"
        waiting && !room -> "等待好友接受"
        else -> invite.label()
    }
    val subtitle = when {
        incoming -> "好友想和你下一盘。"
        code != null -> "把游戏邀请码发给好友。这不会自动保存配对。"
        waiting && !room -> "对方回应后，棋桌会自动打开。"
        status == QijianInviteStatus.OPENING -> "正在准备双方的棋盘。"
        else -> null
    }
    QHeading(title, subtitle)
    QCard(padding = PaddingValues(17.dp)) {
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(QLeaf, Color(0xFFF1F4EB))), RoundedCornerShape(14.dp))
            .heightIn(min = 100.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            MiniBoard(Modifier.size(58.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!room) Eyebrow("GOMOKU / 好友对局", QGreen)
                QTitle(if (room) "五子棋房间" else "五子棋")
                QMeta(if (code != null) "好友加入后开始 · 你执黑" else "十五路棋盘 · 自由规则")
            }
        }
        if (!room && (incoming || waiting)) {
            HorizontalDivider(color = QLine)
            QMeta(if (incoming) "好友执黑先行，你执白。" else "你执黑先行，好友执白。")
        }
        when (status) {
            QijianInviteStatus.SENDING, QijianInviteStatus.OPENING -> Banner(invite.label(), "clock")
            QijianInviteStatus.INCOMING -> Banner("接受后会直接进入棋盘。", "clock")
            QijianInviteStatus.WAITING -> if (!room) Banner("已送达。对方接受后才会开局。", "clock")
            QijianInviteStatus.EXPIRED, QijianInviteStatus.FAILED, QijianInviteStatus.BUSY -> Banner(invite.label(), "clock", warm = true)
            else -> Unit
        }
        val expiry = if (waiting || incoming) invite.expiresAt else 0L
        var now by remember(expiry) { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(expiry) {
            while (now < expiry) {
                delay(1000)
                now = System.currentTimeMillis()
            }
        }
        val codeUsable = expiry <= 0L || now < expiry
        if (code != null && codeUsable) CodeBlock(code)
        if (expiry > 0L) {
            val seconds = ((expiry - now).coerceAtLeast(0L) + 999) / 1000
            QMeta(if (seconds == 0L) "有效时间已到" else if (room) "剩余 ${seconds / 60} 分 ${seconds % 60} 秒 · 仅能使用一次" else "剩余 $seconds 秒")
        }
        if (code != null && codeUsable) ShareActions(code, "游戏邀请码")
        when {
            incoming -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QButton("拒绝", Modifier.weight(1f), QTone.OUTLINE, enabled = !state.busy && codeUsable) { dispatch(QijianAction.Decline) }
                QButton("接受邀请", Modifier.weight(1f), enabled = state.ready && !state.busy && codeUsable) { dispatch(QijianAction.Accept) }
            }
            invite.canCancel() -> QButton(if (room) "取消房间" else "取消邀请", Modifier.fillMaxWidth(), tone = QTone.OUTLINE, onClick = cancel)
            status == QijianInviteStatus.STARTED && state.match != null -> QButton("查看棋局", Modifier.fillMaxWidth()) { navigate(QijianPage.MATCH) }
            !invite.isActive() -> QButton("回邀请列表", Modifier.fillMaxWidth(), QTone.OUTLINE) { navigate(QijianPage.INVITES) }
        }
    }
}

@Composable
private fun JoinPage(state: QijianState, dispatch: (QijianAction) -> Unit) {
    QHeading("加入好友房间", "输入好友分享的游戏邀请码；配对码不能用于开局。")
    state.message?.let { Message(it) { dispatch(QijianAction.ClearMessage) } }
    PlayBlocker(state) { dispatch(QijianAction.Navigate(it)) }
    QCard {
        CodeForm("游戏邀请码", "粘贴或输入邀请码", "加入对局", !state.busy && !state.liveMatch() && state.invitation?.isActive() != true) {
            dispatch(QijianAction.JoinRoom(it))
        }
    }
}

@Composable
private fun CodeForm(label: String, placeholder: String, button: String, enabled: Boolean, submit: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    OutlinedTextField(input, { if (it.length <= 2048) input = it }, Modifier.fillMaxWidth(),
        label = { Text(label) }, placeholder = { Text(placeholder) }, maxLines = 4,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(11.dp))
    QButton(button, Modifier.fillMaxWidth(), enabled = enabled && input.isNotBlank(), icon = "next") {
        focus.clearFocus()
        submit(input.trim())
    }
}

@Composable
private fun CodeBlock(code: String) {
    Text(code, Modifier.fillMaxWidth().background(Color(0xFFEEF2EB), RoundedCornerShape(11.dp)).padding(12.dp),
        color = QGreen, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
}

@Composable
private fun ShareActions(code: String, label: String) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QButton("复制", Modifier.weight(1f), QTone.OUTLINE, icon = "copy") {
            val clip = ClipData.newPlainText(label, code)
            // Suppress the Android clipboard preview for one-time tokens.
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
        }
        QButton(if (label == "配对码") "分享配对码" else "分享邀请码", Modifier.weight(1f), QTone.SECONDARY, icon = "share") {
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code)
            context.startActivity(Intent.createChooser(intent, "分享$label"))
        }
    }
}

@Composable
private fun QIcon(name: String, color: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val stroke = 1.65f * u
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x: Int, y: Int, a: Int, b: Int) = drawLine(color, point(x.toFloat(), y.toFloat()), point(a.toFloat(), b.toFloat()), stroke, StrokeCap.Round)
        fun poly(vararg points: Int) {
            for (i in 0 until points.size - 2 step 2) line(points[i], points[i + 1], points[i + 2], points[i + 3])
        }
        fun rect(x: Int, y: Int, w: Int, h: Int) = drawRoundRect(color, point(x.toFloat(), y.toFloat()), Size(w * u, h * u), CornerRadius(2 * u), style = Stroke(stroke))
        fun ring(x: Int, y: Int, radius: Float) = drawCircle(color, radius * u, point(x.toFloat(), y.toFloat()), style = Stroke(stroke))
        when (name) {
            "back" -> poly(14, 6, 8, 12, 14, 18)
            "next" -> { line(4, 12, 19, 12); poly(13, 6, 19, 12, 13, 18) }
            "close" -> { line(7, 7, 17, 17); line(17, 7, 7, 17) }
            "more" -> for (x in 5..19 step 7) drawCircle(color, 1.6f * u, point(x.toFloat(), 12f))
            "plus" -> { line(5, 12, 19, 12); line(12, 5, 12, 19) }
            "mail" -> { rect(3, 5, 18, 14); poly(4, 7, 12, 13, 20, 7) }
            "friends" -> {
                ring(9, 8, 3f); poly(3, 20, 3, 17, 5, 15, 13, 15, 15, 17, 15, 20)
                poly(16, 5, 19, 6, 19, 10, 17, 11); poly(18, 15, 21, 17, 21, 20)
            }
            "grid", "logo" -> {
                if (name == "grid") rect(3, 3, 18, 18)
                for (i in if (name == "grid") listOf(9, 15) else listOf(5, 12, 19)) {
                    line(i, 3, i, 21); line(3, i, 21, i)
                }
                if (name == "logo") for (x in 5..19 step 7) for (y in 5..19 step 7) drawCircle(color, 1.6f * u, point(x.toFloat(), y.toFloat()))
            }
            "link" -> { poly(10, 8, 14, 4, 18, 4, 19, 8, 15, 12); poly(14, 16, 10, 20, 6, 20, 5, 16, 9, 12); line(9, 15, 15, 9) }
            "copy" -> { rect(8, 8, 12, 13); poly(4, 16, 4, 4, 15, 4) }
            "share" -> { poly(5, 13, 5, 20, 19, 20, 19, 13); poly(8, 8, 12, 4, 16, 8); line(12, 4, 12, 15) }
            "book" -> { poly(12, 7, 9, 5, 3, 5, 3, 18, 9, 18, 12, 20, 15, 18, 21, 18, 21, 5, 15, 5, 12, 7, 12, 20) }
            "clock" -> { ring(12, 12, 8f); poly(12, 7, 12, 12, 15, 14) }
            "flag" -> { poly(5, 21, 5, 4, 9, 4, 14, 7, 19, 6, 19, 14, 14, 15, 9, 12, 5, 12) }
            "left" -> { line(5, 12, 19, 12); poly(11, 6, 5, 12, 11, 18) }
            "right" -> { line(5, 12, 19, 12); poly(13, 6, 19, 12, 13, 18) }
            "up" -> { line(12, 5, 12, 19); poly(6, 11, 12, 5, 18, 11) }
            "down" -> { line(12, 5, 12, 19); poly(6, 13, 12, 19, 18, 13) }
        }
    }
}
