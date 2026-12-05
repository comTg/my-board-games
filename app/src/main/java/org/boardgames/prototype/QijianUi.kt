package org.boardgames.prototype

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal data class QPalette(
    val paper: Color, val surface: Color, val surface2: Color, val surface3: Color,
    val ink: Color, val ink2: Color, val muted: Color, val line: Color,
    val green: Color, val green2: Color, val leaf: Color, val leaf2: Color,
    val ochre: Color, val ochreSoft: Color, val gold: Color, val onGreen: Color,
    val shadow: Color, val scheme: ColorScheme,
)

private val QLight = QPalette(
    paper = Color(0xFFF6F7F0), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFEFF3EA), surface3 = Color(0xFFE4EBDF),
    ink = Color(0xFF1C2A23), ink2 = Color(0xFF3B4C43), muted = Color(0xFF62736A), line = Color(0xFFE2E8DE),
    green = Color(0xFF1D4535), green2 = Color(0xFF2F6B52), leaf = Color(0xFFE2ECE0), leaf2 = Color(0xFFD3E3D3),
    ochre = Color(0xFF9B4A32), ochreSoft = Color(0xFFF7EBE1), gold = Color(0xFFC79A52), onGreen = Color(0xFFF6FBF5),
    shadow = Color(0xFF12261C),
    scheme = lightColorScheme(
        primary = Color(0xFF1D4535), onPrimary = Color(0xFFF6FBF5), secondary = Color(0xFF1D4535),
        onSecondary = Color(0xFFF6FBF5), secondaryContainer = Color(0xFFE2ECE0), onSecondaryContainer = Color(0xFF1D4535),
        background = Color(0xFFF6F7F0), onBackground = Color(0xFF1C2A23), surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1C2A23), surfaceVariant = Color(0xFFEFF3EA), onSurfaceVariant = Color(0xFF62736A),
        primaryContainer = Color(0xFFE2ECE0), onPrimaryContainer = Color(0xFF1D4535),
        outline = Color(0xFFA9BCAB), outlineVariant = Color(0xFFE2E8DE), error = Color(0xFF9B4A32),
        errorContainer = Color(0xFFF7EBE1), onErrorContainer = Color(0xFF9B4A32),
    ),
)

private val QDark = QPalette(
    paper = Color(0xFF0F1512), surface = Color(0xFF18211C), surface2 = Color(0xFF1E2923), surface3 = Color(0xFF25332B),
    ink = Color(0xFFE9F0EA), ink2 = Color(0xFFC3D0C7), muted = Color(0xFF8A9C91), line = Color(0xFF2A3730),
    green = Color(0xFF7FCBA6), green2 = Color(0xFF3E8C68), leaf = Color(0xFF1D2E26), leaf2 = Color(0xFF24382E),
    ochre = Color(0xFFE08E72), ochreSoft = Color(0xFF2A1F1B), gold = Color(0xFFE0B872), onGreen = Color(0xFF08130E),
    shadow = Color(0xFF000000),
    scheme = darkColorScheme(
        primary = Color(0xFF7FCBA6), onPrimary = Color(0xFF08130E), secondary = Color(0xFF7FCBA6),
        onSecondary = Color(0xFF08130E), secondaryContainer = Color(0xFF1D2E26), onSecondaryContainer = Color(0xFF7FCBA6),
        background = Color(0xFF0F1512), onBackground = Color(0xFFE9F0EA), surface = Color(0xFF18211C),
        onSurface = Color(0xFFE9F0EA), surfaceVariant = Color(0xFF1E2923), onSurfaceVariant = Color(0xFF8A9C91),
        primaryContainer = Color(0xFF1D2E26), onPrimaryContainer = Color(0xFF7FCBA6),
        outline = Color(0xFF4A5A51), outlineVariant = Color(0xFF2A3730), error = Color(0xFFE08E72),
        errorContainer = Color(0xFF2A1F1B), onErrorContainer = Color(0xFFE08E72),
    ),
)

internal val LocalQ = staticCompositionLocalOf { QLight }

internal val Q: QPalette @Composable get() = LocalQ.current

/** Tinted elevation: the design uses light, coloured shadows instead of 1dp outlines. */
@Composable
internal fun Modifier.qShadow(elevation: Dp, shape: Shape): Modifier {
    val tint = Q.shadow
    return shadow(elevation, shape, clip = false, ambientColor = tint.copy(alpha = .2f), spotColor = tint.copy(alpha = .26f))
}

internal object QType {
    val display = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-.5).sp)
    val title = TextStyle(fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 28.sp)
    val headline = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp)
    val body = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val caption = TextStyle(fontSize = 13.sp, lineHeight = 19.sp)
    val label = TextStyle(fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 15.sp, letterSpacing = 1.5.sp)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp)
}

/** Board surfaces stay warm in both themes, so they never read the page palette. */
internal val QBoardLight = Color(0xFFFFFEFA)
internal val QBoardInk = Color(0xFF1C2A23)
internal val QBoardGreen = Color(0xFF1D4535)
internal val QBoardOchre = Color(0xFF9B4A32)

/** The hero and result cards are always dark green, in both themes. */
private val QHeroInk = Color(0xFFF6FBF5)
private val QHeroMuted = Color(0xFFD6E6D8)
private val QHeroBrush = Brush.linearGradient(listOf(Color(0xFF163A2C), Color(0xFF235741), Color(0xFF2F6B52)))


private val tabs = listOf(QijianPage.GAMES, QijianPage.FRIENDS, QijianPage.INVITES)
private fun QijianPage.title() = when (this) {
    QijianPage.GAMES -> "游戏"
    QijianPage.DETAIL -> "棋桌"
    QijianPage.AI_SETUP -> "人机对战"
    QijianPage.FRIENDS -> "好友"
    QijianPage.PAIR -> "添加好友"
    QijianPage.PAIR_CONFIRM -> "配对"
    QijianPage.FRIEND_DETAIL -> "配对管理"
    QijianPage.INVITES -> "邀请"
    QijianPage.INVITE -> "好友邀请"
    QijianPage.JOIN -> "加入房间"
    QijianPage.MATCH -> "对局"
    QijianPage.RELAY -> "中继设置"
}

private fun QijianPage.parent() = when (this) {
    QijianPage.DETAIL, QijianPage.MATCH, QijianPage.JOIN, QijianPage.RELAY -> QijianPage.GAMES
    QijianPage.AI_SETUP -> QijianPage.DETAIL
    QijianPage.PAIR, QijianPage.PAIR_CONFIRM, QijianPage.FRIEND_DETAIL -> QijianPage.FRIENDS
    QijianPage.INVITE -> QijianPage.INVITES
    else -> null
}

/** Drives the direction of the page transition: deeper pages slide in from the right. */
private fun QijianPage.depth() = when (this) {
    QijianPage.GAMES, QijianPage.FRIENDS, QijianPage.INVITES -> 0
    QijianPage.AI_SETUP, QijianPage.PAIR_CONFIRM, QijianPage.FRIEND_DETAIL -> 2
    else -> 1
}

private enum class QDialog { RULES, UNPAIR, CANCEL_PAIR, CANCEL_INVITE, RESIGN, MATCH_MENU }

private fun BoardGame.summary() = when (this) {
    BoardGame.GOMOKU -> "十五路棋盘 · 自由规则"
    BoardGame.REVERSI -> "八行八列 · 翻子比数量"
    BoardGame.TIC_TAC_TOE -> "三行三列 · 先连三子获胜"
    BoardGame.CONNECT_FOUR -> "七列六行 · 投子连四"
    BoardGame.XIANGQI -> "九列十行 · 红方先行"
    BoardGame.FOOTBALL -> "七列五行 · 同时出招，先得三球"
    BoardGame.QUORIDOR -> "九行九列 · 走棋或放墙，先到对面就赢"
}

private fun BoardGame.rules() = when (this) {
    BoardGame.GOMOKU -> "15 × 15 棋盘，黑先白后，无禁手。率先横、竖或斜向连成五颗或更多棋子的一方获胜。棋盘下满且无人连五则为和局。"
    BoardGame.REVERSI -> "8 × 8 棋盘，黑方先行。落子须在横、竖或斜线上夹住至少一颗对方棋子，夹住的棋子都会翻面。无子可落时自动跳过；双方都无子可落时，棋子多的一方获胜，同数为和局。"
    BoardGame.TIC_TAC_TOE -> "3 × 3 棋盘，叉（×）先行，圈（○）后行。在空格中落子，横、竖或斜向率先连成三个相同符号的一方获胜。填满棋盘仍未分胜负则为和局。"
    BoardGame.CONNECT_FOUR -> "7 列 6 行，红方先行。选一列投子，棋子落到该列最低的空格，满列不能投。横、竖或斜向先连成四颗或更多的一方获胜；满盘无人连四则和局。"
    BoardGame.XIANGQI -> "红方先行。先选己方棋子，再选目标；被将军时必须应将。不能让将帅在同一列无子相隔。将死或困毙的一方判负。采用休闲裁决：同一局面第三次出现时，单方长将判负，其余判和；满 512 手未决胜也判和，不裁定竞赛长捉。"
    BoardGame.FOOTBALL -> "7 列 × 5 行球场，每人一名球员，双方同时出招后一起揭晓。持球方可带球、护球或射门（须在对方门前两列），防守方可补位、抢断或封堵。结算顺序固定：先同时移动，再判定抢断，最后沿球路判定射门。抢断落空或被护球挡下，下一回合不能抢断。进球后由丢球方开球。先得 3 球获胜；否则第 24 回合结束后比分高者胜，同分为平局。"
    BoardGame.QUORIDOR -> "9 × 9 棋盘，圆棋先走。每回合走棋或放墙，二选一；先到对面底线即胜。棋子沿横竖走一格，隔墙不可通行；贴着对手且中间没墙时可以直跳，身后被墙或棋盘边缘挡住时才可斜绕。每方 10 堵墙，每堵挡住两条相邻通路，不可交叉、重叠或封死任何一方的路线。局面三次重复或满 256 手判和，同手到线优先。"
}

@Composable
internal fun QijianTheme(content: @Composable () -> Unit) {
    val palette = if (isSystemInDarkTheme()) QDark else QLight
    CompositionLocalProvider(LocalQ provides palette) {
        MaterialTheme(colorScheme = palette.scheme, content = content)
    }
}

@Composable
internal fun QijianApp(
    state: QijianState,
    dispatch: (QijianAction) -> Unit,
    openDiagnostics: () -> Unit,
    openUpdates: (() -> Unit)? = null,
    hasUpdate: Boolean = false,
) {
    val page = state.page
    val navigate: (QijianPage) -> Unit = { dispatch(QijianAction.Navigate(it)) }
    val parent = page.parent()
    val newInvite = state.invitation?.status == QijianInviteStatus.INCOMING
    val pages = rememberSaveableStateHolder()
    var dialog by rememberSaveable(page) { mutableStateOf<QDialog?>(null) }
    BackHandler(parent != null) { parent?.let(navigate) }
    val palette = if (isSystemInDarkTheme()) QDark else QLight

    CompositionLocalProvider(LocalQ provides palette) {
        MaterialTheme(colorScheme = palette.scheme) {
            Surface(Modifier.fillMaxSize(), color = palette.paper) {
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                    val pageTitle = when (page) {
                        QijianPage.DETAIL -> "${state.selectedGame.title}棋桌"
                        QijianPage.MATCH -> state.match?.game?.title ?: page.title()
                        QijianPage.INVITE -> if (state.invitation?.type == QijianInviteType.ROOM) "邀请码房间" else page.title()
                        else -> page.title()
                    }
                    AppBar(page, pageTitle, newInvite, navigate, openUpdates, hasUpdate) { dialog = QDialog.MATCH_MENU }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        AnimatedContent(
                            targetState = page,
                            transitionSpec = {
                                val forward = targetState.depth() > initialState.depth()
                                val same = targetState.depth() == initialState.depth()
                                val shift = if (forward) 1 else -1
                                if (same) fadeIn(tween(200)) togetherWith fadeOut(tween(140))
                                else (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 5 * shift } +
                                    fadeIn(tween(220))) togetherWith
                                    (slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it / 5 * shift } +
                                        fadeOut(tween(160)))
                            },
                            label = "page",
                        ) { current ->
                            pages.SaveableStateProvider(current.name) {
                                Column(
                                    Modifier.widthIn(max = if (current == QijianPage.MATCH) 600.dp else 520.dp)
                                        .fillMaxWidth().fillMaxHeight().verticalScroll(rememberScrollState())
                                        .padding(horizontal = if (current == QijianPage.MATCH) 11.dp else 20.dp)
                                        .padding(top = 6.dp, bottom = 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (current != QijianPage.PAIR && current != QijianPage.JOIN) {
                                        state.message?.let { Message(it) { dispatch(QijianAction.ClearMessage) } }
                                    }
                                    when (current) {
                                        QijianPage.GAMES -> Games(state, navigate, { dispatch(QijianAction.OpenGame(it)) }, openDiagnostics)
                                        QijianPage.DETAIL -> GameDetail(state, dispatch, navigate) { dialog = QDialog.RULES }
                                        QijianPage.AI_SETUP -> AiSetup(state, dispatch, navigate)
                                        QijianPage.FRIENDS -> FriendsList(state, dispatch, navigate)
                                        QijianPage.PAIR -> PairPage(state, dispatch, navigate)
                                        QijianPage.PAIR_CONFIRM -> PairConfirm(state, dispatch, navigate) { dialog = QDialog.CANCEL_PAIR }
                                        QijianPage.FRIEND_DETAIL -> FriendDetail(state, navigate) { dialog = QDialog.UNPAIR }
                                        QijianPage.INVITES -> InvitesList(state, navigate)
                                        QijianPage.INVITE -> InvitePage(state, dispatch, navigate) { dialog = QDialog.CANCEL_INVITE }
                                        QijianPage.JOIN -> JoinPage(state, dispatch)
                                        QijianPage.MATCH -> QijianMatchPage(state, dispatch, navigate) { dialog = QDialog.RESIGN }
                                        QijianPage.RELAY -> RelayPage(state, dispatch)
                                    }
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
                val local = state.match?.aiDifficulty != null
                val (title, detail, confirm) = when (current) {
                    QDialog.RULES -> Triple("${state.selectedGame.title}规则", state.selectedGame.rules(), "知道了")
                    QDialog.UNPAIR -> Triple("解除配对？", "解除后不能直接邀请这位好友。此操作仅影响本机，之后可以重新配对。", "解除配对")
                    QDialog.CANCEL_PAIR -> Triple("取消配对？", "这次配对请求将结束。你可以重新发起配对。", "取消配对")
                    QDialog.CANCEL_INVITE -> if (room) Triple("取消房间？", "好友将不能再使用这个邀请码加入。", "取消房间")
                        else Triple("取消邀请？", "好友将不能再接受这个邀请。", "取消邀请")
                    QDialog.RESIGN -> Triple("确认认输？", "${if (local) "AI" else "对手"}将赢得这盘棋。确认后不能撤销。", "确认认输")
                    QDialog.MATCH_MENU -> Triple("棋局操作", if (local) "回到游戏列表不会判负。可从游戏列表返回当前对局。"
                        else "回到游戏列表不会判负。可从「邀请」返回当前对局。", "回游戏列表")
                }
                val action = when (current) {
                    QDialog.UNPAIR -> QijianAction.Unpair.takeIf { state.friendId != null && !state.busy }
                    QDialog.CANCEL_PAIR -> QijianAction.CancelPair.takeIf { state.pairPeer != null }
                    QDialog.CANCEL_INVITE -> QijianAction.CancelInvite.takeIf { state.invitation?.canCancel() == true }
                    QDialog.RESIGN -> QijianAction.Resign.takeIf { state.match?.canResign() == true && (local || !state.busy) }
                    else -> null
                }
                val destructive = current in listOf(QDialog.UNPAIR, QDialog.CANCEL_PAIR, QDialog.CANCEL_INVITE, QDialog.RESIGN)
                AlertDialog(
                    onDismissRequest = { dismiss() }, containerColor = palette.surface,
                    title = { Text(title, color = palette.ink, style = QType.title) }, text = { QMeta(detail) },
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
}

@Composable
private fun AppBar(
    page: QijianPage, title: String, incoming: Boolean, navigate: (QijianPage) -> Unit,
    openUpdates: (() -> Unit)?, hasUpdate: Boolean, onMenu: () -> Unit,
) {
    val parent = page.parent()
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (parent == null) {
            Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).background(QHeroBrush), contentAlignment = Alignment.Center) {
                    QIcon("logo", QHeroInk)
                }
                Text("棋间", color = Q.green, style = QType.headline.copy(fontFamily = FontFamily.Serif, letterSpacing = 1.sp))
            }
            Row {
                if (page == QijianPage.GAMES && openUpdates != null) {
                    QIconButton("download", if (hasUpdate) "应用更新，有新版本" else "应用更新",
                        badge = hasUpdate, onClick = openUpdates)
                }
                QIconButton("mail", if (incoming) "查看邀请，有新邀请" else "查看邀请", badge = incoming) { navigate(QijianPage.INVITES) }
            }
        } else {
            QIconButton("back", "返回") { navigate(parent) }
            Text(title,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center, color = Q.ink,
                style = QType.headline.copy(fontFamily = if (page == QijianPage.MATCH) FontFamily.Serif else FontFamily.Default))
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
    val shape = RoundedCornerShape(24.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        .qShadow(8.dp, shape).clip(shape).background(Q.surface).padding(5.dp).selectableGroup()) {
        tabs.forEachIndexed { index, tab ->
            val selected = tab == page
            val badge = tab == QijianPage.INVITES && incoming
            val tone = if (selected) Q.green else Q.muted
            Column(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(19.dp))
                .selectable(selected = selected, role = Role.Tab) { navigate(tab) }
                .then(if (badge) Modifier.semantics { contentDescription = "邀请，有新邀请" } else Modifier)
                .padding(vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(49.dp, 26.dp).clip(CircleShape).background(if (selected) Q.leaf else Color.Transparent),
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
private fun Badge(modifier: Modifier = Modifier) = Box(modifier.size(7.dp).background(Q.ochre, CircleShape))

@Composable
internal fun QIconButton(icon: String, label: String, enabled: Boolean = true, badge: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        QIcon(icon, if (enabled) Q.green else Q.muted.copy(alpha = .5f))
        if (badge) Badge(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp))
    }
}

@Composable
internal fun QHeading(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 4.dp, bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, color = Q.ink, style = QType.display)
        subtitle?.let { QMeta(it) }
    }
}

@Composable
internal fun QMeta(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, center: Boolean = false) {
    Text(text, modifier, color = if (color == Color.Unspecified) Q.muted else color, style = QType.body,
        textAlign = if (center) TextAlign.Center else TextAlign.Start)
}

@Composable
private fun QTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Q.ink, style = QType.headline)
}

@Composable
private fun Eyebrow(text: String, color: Color = Color.Unspecified) {
    Text(text, color = if (color == Color.Unspecified) Q.muted else color, style = QType.label)
}

@Composable
internal fun QTag(text: String, quiet: Boolean = false, warm: Boolean = false, dot: Boolean = true) {
    val tone = if (warm) Q.ochre else if (quiet) Q.muted else Q.green
    Row(Modifier.background(if (warm) Q.ochreSoft else if (quiet) Q.surface2 else Q.leaf, CircleShape)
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
    val q = Q
    val shape = if (tone == QTone.HERO) CircleShape else RoundedCornerShape(15.dp)
    val container = when {
        !enabled -> SolidColor(q.surface3)
        tone == QTone.PRIMARY -> Brush.verticalGradient(listOf(q.green2, q.green))
        tone == QTone.SECONDARY -> SolidColor(q.leaf)
        tone == QTone.OUTLINE || tone == QTone.HERO -> SolidColor(q.surface)
        tone == QTone.GHOST -> SolidColor(Color.Transparent)
        else -> SolidColor(q.ochreSoft)
    }
    val fg = when {
        !enabled -> q.muted
        tone == QTone.PRIMARY -> q.onGreen
        tone == QTone.DANGER -> q.ochre
        else -> q.green
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) .97f else 1f, label = "press")
    Button(onClick, modifier.heightIn(min = 48.dp)
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (tone == QTone.PRIMARY && enabled) Modifier.qShadow(6.dp, shape) else Modifier)
        .clip(shape).background(container, shape),
        enabled = enabled, shape = shape,
        border = if (tone == QTone.OUTLINE && enabled) BorderStroke(1.dp, q.line) else null,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = fg,
            disabledContainerColor = Color.Transparent, disabledContentColor = q.muted),
        interactionSource = interaction) {
        if (icon != null) {
            QIcon(icon, fg, Modifier.size(17.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = if (tone == QTone.HERO) 13.sp else 14.sp,
            lineHeight = 19.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun QCard(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(14.dp), content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.fillMaxWidth().qShadow(2.dp, shape).clip(shape).background(Q.surface).padding(padding),
        verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
}

@Composable
private fun LinkCard(title: String, subtitle: String, icon: String, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().qShadow(2.dp, shape).clip(shape).background(Q.surface)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 68.dp).padding(13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).background(Q.leaf, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) { QIcon(icon, Q.green) }
        Column(Modifier.weight(1f)) { QTitle(title); QMeta(subtitle) }
        Box(Modifier.size(28.dp).background(Q.leaf, CircleShape), contentAlignment = Alignment.Center) {
            QIcon("next", if (enabled) Q.green else Q.muted.copy(alpha = .5f), Modifier.size(16.dp))
        }
    }
}

@Composable
private fun Banner(text: String, icon: String = "link", warm: Boolean = false) {
    val tone = if (warm) Q.ochre else Q.green
    Row(Modifier.fillMaxWidth().background(if (warm) Q.ochreSoft else Q.leaf, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        QIcon(icon, tone, Modifier.size(17.dp))
        QMeta(text, color = tone)
    }
}

@Composable
private fun Message(text: String, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Q.ochreSoft, RoundedCornerShape(14.dp)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        QMeta(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.padding(vertical = 8.dp), color = Q.ochre)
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
            Box(Modifier.size(58.dp).background(Q.leaf, RoundedCornerShape(21.dp)), contentAlignment = Alignment.Center) {
                QIcon(icon, Q.green, Modifier.size(27.dp))
            }
            QTitle(title)
            QMeta(subtitle, center = true)
            Spacer(Modifier.height(3.dp))
            QButton(button, tone = tone, onClick = onClick)
        }
    }
}

@Composable
private fun Hero(game: BoardGame, detail: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = if (detail) 168.dp else 196.dp)
        .qShadow(12.dp, shape).clip(shape).background(QHeroBrush)) {
        Box(Modifier.matchParentSize().drawBehind {
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .18f), Color.Transparent)),
                radius = size.minDimension * .95f, center = Offset(size.width * .12f, 0f))
        })
        val artSize = (maxWidth * .46f).coerceIn(96.dp, 158.dp)
        MiniBoard(Modifier.align(Alignment.BottomEnd).offset(x = 12.dp, y = 20.dp).size(artSize).rotate(-14f), game, 10.dp)
        Column(Modifier.padding(18.dp).widthIn(max = maxWidth - artSize * .8f),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Eyebrow(if (detail) "${game.wireId.uppercase()} / 双人对局" else "01 / 好友棋桌", QHeroMuted)
            Text(game.title, color = QHeroInk, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                fontSize = 34.sp, lineHeight = 41.sp)
            QMeta(if (detail) game.summary() else "黑白落子，五颗连成一线。", color = QHeroMuted)
            Spacer(Modifier.height(3.dp))
            QButton(if (detail) "查看规则" else "进入棋桌", tone = QTone.HERO, icon = if (detail) "book" else "next", onClick = onClick)
        }
    }
}

@Composable
private fun MiniBoard(modifier: Modifier, game: BoardGame, elevation: Dp = 2.dp) {
    if (game == BoardGame.QUORIDOR) {
        QuoridorMiniBoard(modifier, elevation)
        return
    }
    val intersections = game == BoardGame.GOMOKU
    val shape = RoundedCornerShape(12.dp)
    val (light, dark, grid) = when (game) {
        BoardGame.GOMOKU -> Triple(Color(0xFFE7CFAA), Color(0xFFD4B281), Color(0xFFA47E52))
        BoardGame.REVERSI -> Triple(Color(0xFFB9CDB7), Color(0xFF91AD97), Color(0xFF698775))
        BoardGame.TIC_TAC_TOE -> Triple(QBoardLight, Color(0xFFEFE4D2), Color(0xFFAE9E86))
        BoardGame.CONNECT_FOUR -> Triple(Color(0xFF426F82), Color(0xFF244657), Color(0xFF6D95A5))
        BoardGame.XIANGQI -> Triple(Color(0xFFF3DEB7), Color(0xFFDBB982), Color(0xFF835F39))
        BoardGame.FOOTBALL -> Triple(Color(0xFFE4EFDB), Color(0xFFCFE2C4), Color(0xFF1D4535))
        BoardGame.QUORIDOR -> error("Quoridor uses its own mini board")
    }
    val piecePaint = remember { xiangqiPaint() }
    Canvas(modifier.qShadow(elevation, shape).clip(shape)) {
        drawRect(Brush.linearGradient(listOf(light, dark)))
        if (game == BoardGame.FOOTBALL) {
            val mark = grid.copy(alpha = .32f)
            drawLine(mark, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), .7.dp.toPx())
            drawCircle(mark, size.minDimension * .17f, center, style = Stroke(.7.dp.toPx()))
            val radius = size.minDimension * .16f
            drawCircle(QBoardGreen, radius, Offset(size.width * .5f, size.height * .7f))
            drawRoundRect(QBoardOchre, Offset(size.width * .5f - radius, size.height * .27f - radius),
                Size(radius * 2, radius * 2), CornerRadius(radius * .35f))
            val ball = Offset(size.width * .66f, size.height * .52f)
            drawCircle(QBoardLight, radius * .48f, ball)
            drawCircle(QBoardInk, radius * .48f, ball, style = Stroke(.6.dp.toPx()))
            return@Canvas
        }
        if (game == BoardGame.CONNECT_FOUR) {
            val step = size.minDimension * .115f
            for (y in 0 until 6) for (x in 0 until 7) {
                val at = center + Offset((x - 3) * step, (y - 2.5f) * step)
                val stone = when {
                    y == 5 && x in 1..3 -> if (x == 2) 2 else 1
                    y == 4 && x in 2..3 -> if (x == 3) 2 else 1
                    else -> 0
                }
                if (stone == 0) drawCircle(Color(0xFF193747), step * .42f, at)
                else qDrawMark(game, at, step * .42f, stone)
            }
            return@Canvas
        }
        if (game == BoardGame.XIANGQI) {
            val radius = size.minDimension * .25f
            qDrawXiangqi(center + Offset(radius * .68f, -radius * .55f), radius, -XiangqiRules.CHARIOT, piecePaint)
            qDrawXiangqi(center + Offset(-radius * .68f, radius * .55f), radius, XiangqiRules.GENERAL, piecePaint)
            return@Canvas
        }
        if (intersections) for (i in 0..20) {
            val y = size.height * i / 20f
            drawLine(grid.copy(alpha = .16f), Offset(0f, y), Offset(size.width, y + size.height * .08f), .6.dp.toPx())
        }
        val start = size.width * .12f
        val end = size.width * .88f
        val divisions = if (intersections) 5 else game.size
        val step = (end - start) / divisions
        for (i in 0..divisions) {
            val p = start + step * i
            drawLine(grid, Offset(p, start), Offset(p, end), .7.dp.toPx())
            drawLine(grid, Offset(start, p), Offset(end, p), .7.dp.toPx())
        }
        fun mark(x: Int, y: Int, stone: Int) {
            val origin = if (intersections) start else start + step / 2
            qDrawMark(game, Offset(origin + x * step, origin + y * step), step * .4f, stone)
        }
        when (game) {
            BoardGame.GOMOKU -> {
                mark(1, 1, 1); mark(2, 2, 1); mark(3, 3, 1); mark(4, 2, 2); mark(3, 1, 2)
            }
            BoardGame.REVERSI -> {
                mark(3, 3, 2); mark(4, 4, 2); mark(3, 4, 1); mark(4, 3, 1)
            }
            BoardGame.TIC_TAC_TOE -> {
                mark(0, 0, 1); mark(1, 1, 2); mark(2, 0, 1); mark(1, 0, 2)
            }
        }
    }
}

@Composable
private fun Games(state: QijianState, navigate: (QijianPage) -> Unit, openGame: (BoardGame) -> Unit, diagnostics: () -> Unit) {
    QHeading("游戏", "挑一款游戏，和好友或 AI 下一盘。")
    state.match?.takeIf { it.aiDifficulty != null && it.result == null }?.let {
        LinkCard("返回当前对局", "${it.game.title} · 人机对战", "grid") { navigate(QijianPage.MATCH) }
    }
    Hero(BoardGame.GOMOKU, detail = false) { openGame(BoardGame.GOMOKU) }
    Section("更多游戏")
    for (game in BoardGame.entries.filterNot { it == BoardGame.GOMOKU }) {
        GameRow(game) { openGame(game) }
    }
    Section("加入好友房间")
    RelayLink(state, navigate)
    LinkCard("输入游戏邀请码", "不用先配对，也能下一盘", "link") { navigate(QijianPage.JOIN) }
    QButton("联机诊断", Modifier.fillMaxWidth(), QTone.GHOST, onClick = diagnostics)
}

@Composable
private fun RelayLink(state: QijianState, navigate: (QijianPage) -> Unit) {
    LinkCard("中继设置", if (state.relayAddress == null) "联机前，请和好友配置同一个中继" else "已配置 · 地址仅保存在本机", "link") {
        navigate(QijianPage.RELAY)
    }
}

@Composable
private fun RelayPage(state: QijianState, dispatch: (QijianAction) -> Unit) {
    var input by rememberSaveable(state.relayAddress) { mutableStateOf(state.relayAddress.orEmpty()) }
    val focus = LocalFocusManager.current
    QHeading("联机中继", "和好友填写同一个 iroh 中继地址。地址不会放进配对码或邀请码。")
    QCard {
        OutlinedTextField(input, { if (it.length <= 512) input = it }, Modifier.fillMaxWidth(),
            label = { Text("HTTPS 中继地址") }, placeholder = { Text("https://relay.example.org") },
            singleLine = true, enabled = state.canChangeRelay, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        QMeta(when {
            state.relayAddress == null -> "未配置 · 不影响离线人机"
            state.ready -> "已连接中继"
            else -> "正在连接中继…"
        })
        if (!state.canChangeRelay) QMeta("请先结束联机对局、邀请或配对。")
        QButton("保存中继地址", Modifier.fillMaxWidth(), enabled = state.canChangeRelay && input.isNotBlank()) {
            focus.clearFocus()
            dispatch(QijianAction.SetRelay(input))
        }
        if (state.relayAddress != null) {
            QButton("清除中继地址", Modifier.fillMaxWidth(), QTone.GHOST, enabled = state.canChangeRelay) {
                focus.clearFocus()
                dispatch(QijianAction.SetRelay(null))
            }
        }
    }
}

@Composable
private fun GameRow(game: BoardGame, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().qShadow(2.dp, shape).clip(shape).background(Q.surface)
        .clickable(role = Role.Button, onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MiniBoard(Modifier.size(48.dp), game)
        Column(Modifier.weight(1f)) { QTitle(game.title); QMeta(game.summary()) }
        Box(Modifier.size(28.dp).background(Q.leaf, CircleShape), contentAlignment = Alignment.Center) {
            QIcon("next", Q.green, Modifier.size(16.dp))
        }
    }
}

private fun QijianState.liveMatch() = match != null && match.result == null
internal fun QijianState.canStartAi() = !liveMatch() && invitation?.isActive() != true
private fun QijianState.canStart() = ready && !busy && canStartAi()
private fun QijianState.canInvite() = canStart() && online && friendId != null

@Composable
private fun GameDetail(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, rules: () -> Unit) {
    val game = state.selectedGame
    if (game == BoardGame.QUORIDOR) QuoridorDetailHero(rules) else Hero(game, detail = true, onClick = rules)
    LinkCard("人机对战", "可选难度，无需联网", "cpu", enabled = state.canStartAi()) {
        dispatch(QijianAction.OpenAiSetup(game))
    }
    Section("和好友开局")
    if (state.friendId != null) {
        QCard { Person(state, "已配对好友") }
        QButton("邀请好友", Modifier.fillMaxWidth(), enabled = state.canInvite(), icon = "mail") { dispatch(QijianAction.Invite(game)) }
    } else {
        QMeta("还没有配对好友。你可以先添加好友，也可以创建临时房间。")
        QButton("添加好友", Modifier.fillMaxWidth(), icon = "plus") { navigate(QijianPage.PAIR) }
    }
    PlayBlocker(state, navigate)
    LinkCard("创建邀请码房间", "分享给好友，加入后直接开局", "share", enabled = state.canStart()) { dispatch(QijianAction.CreateRoom(game)) }
    LinkCard("输入游戏邀请码", "加入好友已经创建的房间", "link") { navigate(QijianPage.JOIN) }
    if (game == BoardGame.QUORIDOR) QuoridorDetailGuide()
}

private fun BoardGame.seatLine(first: String, second: String) = if (this == BoardGame.FOOTBALL)
    "$first 先开球，$second 后开球。" else "${first}执${sideName(1)}先行，${second}执${sideName(2)}。"

@Composable
private fun AiSetup(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit) {
    val game = state.selectedGame
    QHeading("${game.title} · 人机对战", if (game == BoardGame.FOOTBALL) "无需联网。你先开球。" else "无需联网。你执${game.sideName(1)}先行。")
    QCard {
        Section("AI 难度")
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (difficulty in AiDifficulty.entries) {
                FilterChip(
                    modifier = Modifier.weight(1f),
                    selected = state.aiDifficulty == difficulty,
                    onClick = { dispatch(QijianAction.SetAiDifficulty(difficulty)) },
                    label = { Text(difficulty.title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
                )
            }
        }
        QMeta(state.aiDifficulty.description(game))
    }
    val available = state.canStartAi()
    QButton("开始对局", Modifier.fillMaxWidth(), enabled = available) { dispatch(QijianAction.StartAi) }
    if (!available) PlayBlocker(state, navigate)
}

@Composable
private fun PlayBlocker(state: QijianState, navigate: (QijianPage) -> Unit) {
    val match = state.match
    val invite = state.invitation
    when {
        match != null && match.result == null -> LinkCard("返回当前对局", "继续这盘${match.game.title}", "grid") { navigate(QijianPage.MATCH) }
        invite?.isActive() == true -> LinkCard("查看当前邀请", "${invite.game.title} · ${invite.label()}", "mail") { navigate(QijianPage.INVITE) }
        state.relayAddress == null -> RelayLink(state, navigate)
        !state.ready -> QMeta("联机服务尚未就绪。")
    }
}

@Composable
private fun Avatar(isSelf: Boolean, big: Boolean = false) {
    Box(Modifier.size(if (big) 54.dp else 43.dp)
        .background(if (isSelf) Q.leaf else Q.ochreSoft, RoundedCornerShape(if (big) 17.dp else 14.dp)),
        contentAlignment = Alignment.Center) {
        Text(if (isSelf) "我" else "友", color = if (isSelf) Q.green else Q.ochre,
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = if (big) 24.sp else 20.sp)
    }
}

@Composable
private fun Person(state: QijianState, caption: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(false)
        Column(Modifier.weight(1f)) { QTitle("好友设备"); QMeta(caption) }
        val playing = state.liveMatch() && state.match?.aiDifficulty == null &&
            state.invitation?.type == QijianInviteType.DIRECT && state.invitation.peerId == state.friendId
        QTag(if (playing) "对局中" else if (state.online) "在线" else "暂不可达", quiet = !playing && !state.online)
    }
}

@Composable
private fun FriendsList(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit) {
    QHeading("好友", "配对后，可以直接邀请对方下棋。")
    if (state.friendId != null) {
        QCard { Person(state, "已配对设备") }
        Section("邀请下棋", "选择一款")
        BoardGame.entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (game in row) {
                    InviteTile(game, Modifier.weight(1f), state.canInvite()) { dispatch(QijianAction.Invite(game)) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        LinkCard("管理配对", "查看配对身份或解除配对", "link") { navigate(QijianPage.FRIEND_DETAIL) }
        QMeta("「暂不可达」也可能是好友切到了后台，不一定是网络故障。")
        PlayBlocker(state, navigate)
    } else {
        Empty("还没有配对好友", "把配对码分享给好友，双方确认后就能互相邀请。", "friends", "添加好友") { navigate(QijianPage.PAIR) }
    }
    if (state.friendId == null || state.relayAddress != null) RelayLink(state, navigate)
    if (state.pairPeer != null) {
        Section("待确认")
        LinkCard("查看配对请求", "双方确认后才保存配对", "link") { navigate(QijianPage.PAIR_CONFIRM) }
    }
}

@Composable
private fun InviteTile(game: BoardGame, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(15.dp)
    Row(modifier.qShadow(2.dp, shape).clip(shape).background(Q.surface)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "邀请玩${game.title}" }
        .heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MiniBoard(Modifier.size(30.dp), game)
        Text(game.title, Modifier.clearAndSetSemantics {}, color = if (enabled) Q.ink else Q.muted,
            fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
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
    if (state.relayAddress == null) RelayLink(state, navigate)
    else if (!state.ready) QMeta("联机服务尚未就绪。")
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
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Q.leaf, Q.paper, Q.leaf)), RoundedCornerShape(12.dp)).padding(13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PairIdentity(true, state.deviceId, Modifier.weight(1f))
            Box(Modifier.size(33.dp).background(Q.surface, CircleShape).border(1.dp, Q.line, CircleShape), contentAlignment = Alignment.Center) { QIcon("link", Q.green) }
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
    val onlineMatch = state.match?.takeIf { it.aiDifficulty == null }
    onlineMatch?.let {
        LinkCard(if (it.result == null) "返回当前对局" else "查看对局结果",
            if (it.result != null) "${it.game.title} · 已结束" else if (it.connection == QijianConnection.ONLINE) "继续这盘${it.game.title}"
            else "${it.game.title} · 查看棋盘与重连状态", "grid") { navigate(QijianPage.MATCH) }
    }
    val invitation = state.invitation
    if (invitation != null) {
        val game = invitation.game.title
        val title = when {
            invitation.type == QijianInviteType.ROOM -> "${game}邀请码房间"
            invitation.status == QijianInviteStatus.INCOMING -> "收到${game}邀请"
            invitation.status == QijianInviteStatus.WAITING || invitation.status == QijianInviteStatus.SENDING -> "发出的${game}邀请"
            else -> "${game}邀请"
        }
        LinkCard(title, invitation.label(), "mail") { navigate(QijianPage.INVITE) }
    } else if (onlineMatch == null) {
        Empty("暂时没有邀请", "挑一款游戏，就可以邀请好友开局。", "mail", "看看游戏", QTone.SECONDARY) { navigate(QijianPage.GAMES) }
    }
}

@Composable
private fun InvitePage(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, cancel: () -> Unit) {
    val invite = state.invitation
    if (invite == null) { InvitesList(state, navigate); return }
    val game = invite.game
    val room = invite.type == QijianInviteType.ROOM
    val status = invite.status
    val incoming = status == QijianInviteStatus.INCOMING
    val waiting = status == QijianInviteStatus.WAITING
    val code = invite.code?.takeIf { room && waiting }
    val title = when {
        incoming -> "收到${game.title}邀请"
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
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Q.leaf, Q.surface2)), RoundedCornerShape(14.dp))
            .heightIn(min = 100.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            MiniBoard(Modifier.size(58.dp), game)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!room) Eyebrow("${game.wireId.uppercase()} / 好友对局", Q.green)
                QTitle(if (room) "${game.title}房间" else game.title)
                QMeta(if (code != null) {
                    if (game == BoardGame.FOOTBALL) "好友加入后开始 · 你先开球" else "好友加入后开始 · 你执${game.sideName(1)}先行"
                } else game.summary())
            }
        }
        if (!room && (incoming || waiting)) {
            HorizontalDivider(color = Q.line)
            val (first, second) = if (incoming) "好友" to "你" else "你" to "好友"
            QMeta(game.seatLine(first, second))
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
                QButton("接受邀请", Modifier.weight(1f), enabled = state.ready && !state.busy && !state.liveMatch() && codeUsable) { dispatch(QijianAction.Accept) }
            }
            invite.canCancel() -> QButton(if (room) "取消房间" else "取消邀请", Modifier.fillMaxWidth(), tone = QTone.OUTLINE, onClick = cancel)
            status == QijianInviteStatus.STARTED && state.match != null && state.match.aiDifficulty == null ->
                QButton("查看棋局", Modifier.fillMaxWidth()) { navigate(QijianPage.MATCH) }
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
    Text(code, Modifier.fillMaxWidth().background(Q.surface2, RoundedCornerShape(11.dp)).padding(12.dp),
        color = Q.green, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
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
        val stroke = 1.8f * u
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
            "download" -> { poly(5, 15, 5, 20, 19, 20, 19, 15); poly(8, 10, 12, 14, 16, 10); line(12, 4, 12, 14) }
            "book" -> { poly(12, 7, 9, 5, 3, 5, 3, 18, 9, 18, 12, 20, 15, 18, 21, 18, 21, 5, 15, 5, 12, 7, 12, 20) }
            "clock" -> { ring(12, 12, 8f); poly(12, 7, 12, 12, 15, 14) }
            "cpu" -> {
                rect(6, 6, 12, 12)
                for (i in listOf(10, 14)) { line(i, 3, i, 6); line(i, 18, i, 21); line(3, i, 6, i); line(18, i, 21, i) }
            }
            "flag" -> { poly(5, 21, 5, 4, 9, 4, 14, 7, 19, 6, 19, 14, 14, 15, 9, 12, 5, 12) }
            "left" -> { line(5, 12, 19, 12); poly(11, 6, 5, 12, 11, 18) }
            "right" -> { line(5, 12, 19, 12); poly(13, 6, 19, 12, 13, 18) }
            "up" -> { line(12, 5, 12, 19); poly(6, 11, 12, 5, 18, 11) }
            "down" -> { line(12, 5, 12, 19); poly(6, 13, 12, 19, 18, 13) }
        }
    }
}
