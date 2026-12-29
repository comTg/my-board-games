package org.boardgames.prototype

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal val Q = QPalette

internal object QType {
    val display = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp)
    val title = TextStyle(fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 28.sp)
    val headline = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp)
    val body = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val caption = TextStyle(fontSize = 13.sp, lineHeight = 19.sp)
    val label = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp, lineHeight = 15.sp, letterSpacing = 1.1.sp)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 20.sp)
}

/** Light playfields use their own contrasting inks, not the dark UI's accent colors. */
internal val QBoardLight = Color(0xFFFFF4DC)
internal val QBoardGreen = Color(0xFF1D5C4D)
internal val QBoardOchre = Color(0xFF9E462C)

internal class QBoardColors(val light: Color, val grid: Color, val ink: Color)

internal fun qBoardColors(game: BoardGame) = when (game) {
    BoardGame.GOMOKU, BoardGame.XIANGQI, BoardGame.QUORIDOR, BoardGame.BOXES, BoardGame.KALAH, BoardGame.BANQI ->
        QBoardColors(Color(0xFFF0D9AC), Color(0xFF8A6748), Color(0xFF61432E))
    BoardGame.REVERSI, BoardGame.FOOTBALL, BoardGame.JUNGLE, BoardGame.MINES, BoardGame.PASTURE ->
        QBoardColors(Color(0xFFBED7AF), Color(0xFF567654), Color(0xFF25442E))
    BoardGame.TIC_TAC_TOE -> QBoardColors(Color(0xFFF7EAD1), Color(0xFF9E805F), Color(0xFF583F2D))
    BoardGame.ICE, BoardGame.DUEL, BoardGame.CONNECT_FOUR, BoardGame.PLANES -> QBoardColors(Color(0xFFABBCE8), Color(0xFF57699D), Color(0xFF202E53))
}


private val tabs = listOf(QijianPage.GAMES, QijianPage.FRIENDS, QijianPage.INVITES)
private fun QijianPage.title() = when (this) {
    QijianPage.GAMES -> "游戏"
    QijianPage.DETAIL -> "棋桌"
    QijianPage.AI_SETUP -> "人机对战"
    QijianPage.FRIENDS -> "好友"
    QijianPage.PAIR -> "添加好友"
    QijianPage.PAIR_CONFIRM -> "配对"
    QijianPage.FRIEND_DETAIL -> "好友详情"
    QijianPage.CHOOSE_FRIEND -> "选择好友"
    QijianPage.INVITES -> "邀请"
    QijianPage.INVITE -> "好友邀请"
    QijianPage.JOIN -> "加入房间"
    QijianPage.MATCH -> "对局"
    QijianPage.RELAY -> "中继设置"
}

private fun QijianPage.parent() = when (this) {
    QijianPage.DETAIL, QijianPage.MATCH, QijianPage.JOIN, QijianPage.RELAY -> QijianPage.GAMES
    QijianPage.AI_SETUP, QijianPage.CHOOSE_FRIEND -> QijianPage.DETAIL
    QijianPage.PAIR, QijianPage.PAIR_CONFIRM, QijianPage.FRIEND_DETAIL -> QijianPage.FRIENDS
    QijianPage.INVITE -> QijianPage.INVITES
    else -> null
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
    BoardGame.JUNGLE -> "八种动物 · 先闯入对方兽穴获胜"
    BoardGame.BOXES -> "四十条边 · 围住格子就能再画一笔"
    BoardGame.KALAH -> "每边六坑 · 播种收子，进仓多者胜"
    BoardGame.PLANES -> "秘密布阵 · 先击毁三架飞机获胜"
    BoardGame.BANQI -> "首翻定色 · 翻棋或走棋，困住对手"
    BoardGame.MINES -> "十一颗雷 · 找到雷就继续，先得六分胜"
    BoardGame.ICE -> "同时滑行 · 让对手先落水"
    BoardGame.DUEL -> "同时出招 · 猜准攻守，击倒对手"
    BoardGame.PASTURE -> "繁殖或跳跃 · 争夺更多羊群"
}

private fun BoardGame.rules() = when (this) {
    BoardGame.GOMOKU -> "15 × 15 棋盘，黑先白后，无禁手。率先横、竖或斜向连成五颗或更多棋子的一方获胜。棋盘下满且无人连五则为和局。"
    BoardGame.REVERSI -> "8 × 8 棋盘，黑方先行。落子须在横、竖或斜线上夹住至少一颗对方棋子，夹住的棋子都会翻面。无子可落时自动跳过；双方都无子可落时，棋子多的一方获胜，同数为和局。"
    BoardGame.TIC_TAC_TOE -> "3 × 3 棋盘，叉（×）先行，圈（○）后行。在空格中落子，横、竖或斜向率先连成三个相同符号的一方获胜。填满棋盘仍未分胜负则为和局。"
    BoardGame.CONNECT_FOUR -> "7 列 6 行，红方先行。选一列投子，棋子落到该列最低的空格，满列不能投。横、竖或斜向先连成四颗或更多的一方获胜；满盘无人连四则和局。"
    BoardGame.XIANGQI -> "红方先行。先选己方棋子，再选目标；被将军时必须应将。不能让将帅在同一列无子相隔。将死或困毙的一方判负。采用休闲裁决：同一局面第三次出现时，单方长将判负，其余判和；满 512 手未决胜也判和，不裁定竞赛长捉。"
    BoardGame.FOOTBALL -> "7 列 × 5 行球场，每人一名球员，双方同时出招后一起揭晓。持球方可带球、护球或射门（须在对方门前两列），防守方可补位、抢断或封堵。结算顺序固定：先同时移动，再判定抢断，最后沿球路判定射门。抢断落空或被护球挡下，下一回合不能抢断。进球后由丢球方开球。先得 3 球获胜；否则第 24 回合结束后比分高者胜，同分为平局。"
    BoardGame.QUORIDOR -> "9 × 9 棋盘，圆棋先走。每回合走棋或放墙，二选一；先到对面底线即胜。棋子沿横竖走一格，隔墙不可通行；贴着对手且中间没墙时可以直跳，身后被墙或棋盘边缘挡住时才可斜绕。每方 10 堵墙，每堵挡住两条相邻通路，不可交叉、重叠或封死任何一方的路线。局面三次重复或满 256 手判和，同手到线优先。"
    BoardGame.JUNGLE -> "红方先走。横竖走一格，进敌穴、吃光敌子或让对手无路可走即胜。不能进己穴。\n\n" +
        "象 8、狮 7、虎 6、豹 5、狼 4、狗 3、猫 2、鼠 1。可吃同级或更弱的动物，但鼠能吃象，象不能吃鼠。\n\n" +
        "只有鼠能下水，不能跨岸吃子。狮虎能直跳过河，河中有鼠挡路则不能跳。陷入敌方陷阱时不能吃子，且可被任何敌子吃。\n\n" +
        "同一局面第三次出现或满 256 手未决胜判和。"
    BoardGame.BOXES -> "红方先画。每手连接两个相邻的点，只能横连或竖连。补上最后一条边就占领这一格，并且继续画。\n\n" +
        "一条边可以同时围住两格。40 条边画完，占格多的一方获胜，各占 8 格则和棋。"
    BoardGame.KALAH -> "红方先播。选下排一个有种子的坑，取出全部种子，沿箭头每坑放一粒。经过自己的仓也放一粒，跳过对方的仓。\n\n" +
        "最后一粒进己仓可再播。若落在己方空坑且对坑有子，两坑种子都收进己仓。\n\n" +
        "一方六坑清空立即结束，另一方把余子收进自己的仓。仓内种子多者获胜，同数或满 512 手未决胜判和。"
    BoardGame.PLANES -> "各藏三架飞机。点机头、旋转后放置，不能重叠或越界。也可随机布阵。双方锁定后，红方先轰炸。\n\n" +
        "轮流点敌区一个未打过的格子。圆点表示未中，叉号表示机身，击中机头即击毁，残骸保留。先击毁三架获胜。布阵只留在本机。"
    BoardGame.BANQI -> "先手翻出的颜色归自己。每手翻一枚暗子，或让己方明子横竖走一格。帅、仕、相、车、马、炮、兵依次从强到弱，同级可吃。兵能吃帅，帅不能吃兵。\n\n" +
        "炮吃子必须隔恰好一子，可隔暗子，能打任意明敌。无路可走且无子可翻者负。同一局面出现三次、连续 60 手未翻未吃或满 1024 手判和。好友局由房主保管暗盘。"
    BoardGame.ICE -> "点相邻冰格横竖滑一步，点自己站稳。双方锁定后同时亮招。抢同一格、互换位置都留在原地。\n\n" +
        "撞上站稳的对手，会从原位反弹一格，出界或掉进冰洞就输。离开且无人占据的冰格会碎裂。\n\n" +
        "满 30 回合比横竖相邻的冰格数，多者胜，相同判和。"
    BoardGame.DUEL -> "双方同时出招，初始生命 5、体力 3，体力上限 4。普攻耗 1 打 1，重击耗 2 打 2。\n\n" +
        "格挡回 1 体力，免疫普攻、少受 1 点重击伤害。闪避耗 1，躲开重击并反击 1 点，但躲不开普攻。蓄力回 2 体力。\n\n" +
        "生命归零即倒下，双倒判和。满 20 回合比剩余生命，同血判和。"
    BoardGame.PASTURE -> "红方先走。点自己的羊，再选空地。邻近八格可繁殖，隔两格可跳跃，跳跃会离开原位。可跨过羊和岩石，不能落在岩石上。\n\n" +
        "落点周围八格的敌羊都归你。无路自动跳过。一方清零、双方无路、同一局面出现三次或满 200 手，比羊的数量，同数判和。"
    BoardGame.MINES -> "红方先探。8 × 8 格里藏着 11 颗雷。找到雷得 1 分并继续，先得 6 分获胜。\n\n" +
        "安全格显示周围八格的雷数，含已发现的雷，随后换手。零也只开一格，第一手可以找到雷。好友局由房主保管雷区。"
}

@Composable
internal fun QijianTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Q.scheme, content = content)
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
    // Restore drafts on rotation, but never carry a one-time code into a later visit.
    LaunchedEffect(page) {
        for (form in listOf(QijianPage.PAIR, QijianPage.JOIN)) {
            if (page != form) pages.removeState(form.name)
        }
    }
    var dialog by rememberSaveable(page) { mutableStateOf<QDialog?>(null) }
    val stage = remember { TalkStage() }
    val online = page == QijianPage.MATCH && state.match != null && state.match.aiDifficulty == null
    var talking by rememberSaveable(page) { mutableStateOf(false) }
    if (!state.talk.enabled && talking) SideEffect { talking = false }
    BackHandler(parent != null) { parent?.let(navigate) }
    BackHandler(talking) { talking = false }
    QijianTheme { CompositionLocalProvider(LocalTalkStage provides stage) {
        Surface(Modifier.fillMaxSize(), color = Q.paper) { Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().talkShake(stage).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                val pageTitle = when (page) {
                    QijianPage.DETAIL -> "${state.selectedGame.title}棋桌"
                    QijianPage.MATCH -> state.match?.game?.title ?: page.title()
                    QijianPage.INVITE -> if (state.invitation?.type == QijianInviteType.ROOM) "邀请码房间" else page.title()
                    else -> page.title()
                }
                AppBar(page, pageTitle, newInvite, navigate, openUpdates, hasUpdate, talk = if (online) state.talk.enabled else null,
                    talking, onTalk = { talking = !talking }) { dialog = QDialog.MATCH_MENU }
                Box(Modifier.weight(1f).fillMaxWidth().talkViewport(stage), contentAlignment = Alignment.TopCenter) {
                    AnimatedContent(
                        targetState = page,
                        transitionSpec = {
                            fadeIn(tween(140)) togetherWith fadeOut(tween(90))
                        },
                        label = "page",
                    ) { current ->
                        pages.SaveableStateProvider(current.name) {
                            val scroll = rememberScrollState()
                            // A release or a rejected resignation must be visible even when the
                            // lobby was left scrolled down to the last cartridge.
                            LaunchedEffect(state.message, page) {
                                if (state.message != null && current == page &&
                                    (current == QijianPage.GAMES || current == QijianPage.MATCH)) scroll.scrollTo(0)
                            }
                            Column(
                                Modifier.widthIn(max = if (current == QijianPage.MATCH) 600.dp else 520.dp)
                                    .fillMaxWidth().fillMaxHeight().verticalScroll(scroll)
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
                                    QijianPage.FRIEND_DETAIL -> FriendDetail(state, dispatch, navigate) { dialog = QDialog.UNPAIR }
                                    QijianPage.CHOOSE_FRIEND -> ChooseFriend(state, dispatch, navigate)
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
                if (online && talking) TalkTray(state.talk) { line, tile ->
                    dispatch(QijianAction.Say(line))
                    if (line.drawn) stage.send(line, tile)
                    talking = false
                }
                if (page in tabs) BottomTabs(page, newInvite, navigate)
            }
            if (online) TalkOverlay(stage, state.talk) { dispatch(QijianAction.TalkPlayed(it)) }
        } }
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
                QDialog.UNPAIR -> state.selectedFriendId?.takeUnless { state.busy }?.let { QijianAction.Unpair(it) }
                QDialog.CANCEL_PAIR -> QijianAction.CancelPair.takeIf { state.pairPeer != null }
                QDialog.CANCEL_INVITE -> QijianAction.CancelInvite.takeIf { state.invitation?.canCancel() == true }
                QDialog.RESIGN -> QijianAction.Resign.takeIf { state.match?.canResign() == true && (local || !state.busy) }
                else -> null
            }
            val destructive = current in listOf(QDialog.UNPAIR, QDialog.CANCEL_PAIR, QDialog.CANCEL_INVITE, QDialog.RESIGN)
            AlertDialog(
                onDismissRequest = { dismiss() }, containerColor = Q.surface,
                shape = QStepShape,
                title = { Text(title, color = Q.ink, style = QType.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        QMeta(detail)
                        if (current == QDialog.MATCH_MENU && !local) TalkSwitch(state.talk.large) { dispatch(QijianAction.SetLargeTalk(it)) }
                    }
                },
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
    } }
}

@Composable
private fun AppBar(
    page: QijianPage, title: String, incoming: Boolean, navigate: (QijianPage) -> Unit,
    openUpdates: (() -> Unit)?, hasUpdate: Boolean, talk: Boolean?, talking: Boolean, onTalk: () -> Unit, onMenu: () -> Unit,
) {
    val parent = page.parent()
    Row(Modifier.fillMaxWidth().background(Q.bar).heightIn(min = 60.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (parent == null) {
            Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QPixelArt(PixelArt.LOGO, Modifier.size(24.dp))
                Text("棋间", color = Q.ink, style = QType.title)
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
            // Balances the second button on the right, so the title stays in the middle.
            if (talk != null) Spacer(Modifier.size(48.dp))
            Text(title,
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center, color = Q.ink, style = QType.headline)
            if (talk != null) QIconButton("talk", if (talking) "收起互动" else "互动", talk, active = talking, onClick = onTalk)
            when {
                page == QijianPage.MATCH -> QIconButton("more", "棋局操作", onClick = onMenu)
                page != QijianPage.INVITE && incoming -> QIconButton("mail", "收到新邀请", badge = true) { navigate(QijianPage.INVITE) }
                else -> Spacer(Modifier.size(48.dp))
            }
        }
    }
    HorizontalDivider(color = Q.line)
}

@Composable
private fun BottomTabs(page: QijianPage, incoming: Boolean, navigate: (QijianPage) -> Unit) {
    HorizontalDivider(color = Q.line)
    Row(Modifier.fillMaxWidth().background(Q.bar).padding(horizontal = 12.dp).selectableGroup()) {
        tabs.forEachIndexed { index, tab ->
            val selected = tab == page
            val badge = tab == QijianPage.INVITES && incoming
            val tone = if (selected) Q.gold else Q.muted
            Box(Modifier.weight(1f).background(if (selected) Q.surface else Q.bar)
                .heightIn(min = 58.dp).selectable(selected = selected, role = Role.Tab) { navigate(tab) }
                .then(if (badge) Modifier.semantics { contentDescription = "邀请，有新邀请" } else Modifier),
                contentAlignment = Alignment.Center) {
                if (selected) Box(Modifier.align(Alignment.TopCenter).size(26.dp, 2.dp).background(Q.gold))
                Column(Modifier.padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    QIcon(listOf("grid", "friends", "mail")[index], tone)
                    Text(tab.title(), color = tone, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                if (badge) Badge(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 10.dp))
            }
        }
    }
}

@Composable
private fun Badge(modifier: Modifier = Modifier) = Box(modifier.size(7.dp).background(Q.gold))

@Composable
internal fun QIconButton(icon: String, label: String, enabled: Boolean = true, badge: Boolean = false,
                         active: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(48.dp)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }
        .padding(3.dp).qPanel(if (active) Q.leaf else Q.surface2, if (active) Q.green else Q.line, depth = 2.dp), contentAlignment = Alignment.Center) {
        QIcon(icon, if (enabled) Q.green else Q.muted.copy(alpha = .5f))
        if (badge) Badge(Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 9.dp))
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
    Row(Modifier.background(if (warm) Q.ochreSoft else if (quiet) Q.surface2 else Q.leaf, QStepShape)
        .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (dot) Box(Modifier.size(6.dp).background(tone))
        Text(text, color = tone, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

internal enum class QTone { PRIMARY, SECONDARY, OUTLINE, GHOST, DANGER, HERO }

@Composable
internal fun QButton(text: String, modifier: Modifier = Modifier, tone: QTone = QTone.PRIMARY,
                     enabled: Boolean = true, icon: String? = null, onClick: () -> Unit) {
    val primary = enabled && (tone == QTone.PRIMARY || tone == QTone.HERO)
    val container = when {
        !enabled -> Q.surface3
        primary -> Q.gold
        tone == QTone.SECONDARY -> Q.leaf
        tone == QTone.OUTLINE -> Q.surface2
        tone == QTone.DANGER -> Q.ochreSoft
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> Q.muted
        primary -> Q.paper
        tone == QTone.DANGER -> Q.ochre
        tone == QTone.OUTLINE -> Q.ink
        else -> Q.green
    }
    val stroke = when {
        primary -> Color(0xFFFFE6A3)
        tone == QTone.SECONDARY -> Q.leaf2
        tone == QTone.DANGER -> Q.ochre.copy(alpha = .5f)
        else -> Q.line
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Button(onClick, modifier.heightIn(min = 48.dp)
        .graphicsLayer { translationY = if (pressed && enabled) 2.dp.toPx() else 0f }
        .then(if (tone != QTone.GHOST) Modifier.qPanel(container, stroke, 3.dp, if (primary) Q.lip else Q.edge)
        else Modifier.clip(QStepShape)), enabled = enabled, shape = QStepShape,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = fg,
            disabledContainerColor = Color.Transparent, disabledContentColor = Q.muted),
        interactionSource = interaction) {
        if (icon != null) {
            QIcon(icon, fg, Modifier.size(17.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun QCard(modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(15.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().qPanel().padding(padding),
        verticalArrangement = Arrangement.spacedBy(9.dp), content = content)
}

@Composable
private fun LinkCard(title: String, subtitle: String, icon: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().qPanel(Q.surface2, depth = 2.dp)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        QIcon(icon, if (enabled) Q.green else Q.muted, Modifier.size(22.dp))
        Column(Modifier.weight(1f)) { QTitle(title); QMeta(subtitle) }
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            QIcon("next", if (enabled) Q.green else Q.muted.copy(alpha = .5f), Modifier.size(16.dp))
        }
    }
}

@Composable
private fun Banner(text: String, icon: String = "link", warm: Boolean = false) {
    val tone = if (warm) Q.ochre else Q.green
    Row(Modifier.fillMaxWidth().background(if (warm) Q.ochreSoft else Q.leaf, QStepShape).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        QIcon(icon, tone, Modifier.size(17.dp))
        QMeta(text, color = tone)
    }
}

@Composable
private fun Message(text: String, onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Q.ochreSoft, QStepShape).padding(start = 12.dp),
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
private fun Empty(title: String, subtitle: String, glyph: String, button: String, tone: QTone = QTone.PRIMARY, onClick: () -> Unit) {
    QCard(padding = PaddingValues(horizontal = 16.dp, vertical = 23.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(60.dp).qPanel(Q.raise), contentAlignment = Alignment.Center) {
                QIcon(glyph, Q.lavender, Modifier.size(30.dp))
            }
            QTitle(title)
            QMeta(subtitle, center = true)
            Spacer(Modifier.height(3.dp))
            QButton(button, tone = tone, onClick = onClick)
        }
    }
}

@Composable
private fun FeaturedCartridge(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().qPanel(face = Color(0xFF333D66), stroke = Color(0xFF8794C8), depth = 5.dp)
        .heightIn(min = 158.dp).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Eyebrow("01 / GOMOKU", Q.lavender)
            Text("五子棋", color = Q.ink, style = QType.display.copy(fontSize = 32.sp, lineHeight = 38.sp))
            Text("15 路 · 率先连五", color = Q.ink2, style = QType.caption)
            QButton("进入棋桌", onClick = onClick)
        }
        QPixelArt(PixelArt.HERO, Modifier.weight(.95f).heightIn(max = 156.dp).aspectRatio(142f / 108))
    }
}

@Composable
private fun Games(state: QijianState, navigate: (QijianPage) -> Unit, openGame: (BoardGame) -> Unit, diagnostics: () -> Unit) {
    Column(Modifier.padding(top = 8.dp, bottom = 3.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PixelKicker("GAME SELECT")
        Text("游戏大厅", Modifier.semantics { heading() }, color = Q.ink, style = QType.display)
        QMeta("挑一款游戏，和好友或 AI 下一盘。")
    }
    state.match?.takeIf { it.aiDifficulty != null && it.result == null }?.let {
        LinkCard("返回当前对局", "${it.game.title} · 人机对战", "grid") { navigate(QijianPage.MATCH) }
    }
    FeaturedCartridge { openGame(BoardGame.GOMOKU) }
    Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        QTitle("更多游戏", Modifier.weight(1f).semantics { heading() })
        Eyebrow("02 — ${BoardGame.entries.last().cartridgeNumber()}")
    }
    val compact = LocalDensity.current.fontScale < 1.3f && LocalConfiguration.current.screenWidthDp >= 330
    BoardGame.entries.drop(1).chunked(if (compact) 2 else 1).forEach { games ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (game in games) GameCartridge(game, Modifier.weight(1f)) { openGame(game) }
            if (compact && games.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    LinkCard("输入游戏邀请码", "加入好友房间，不用先配对", "link") { navigate(QijianPage.JOIN) }
    RelayLink(state, navigate)
    QButton("联机诊断", Modifier.fillMaxWidth(), QTone.GHOST, onClick = diagnostics)
}

@Composable
private fun PixelKicker(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(9.dp).background(Q.line).padding(end = 2.dp, bottom = 2.dp).background(Q.gold))
        Eyebrow(label, Q.gold)
    }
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
            singleLine = true, enabled = state.canChangeRelay, shape = QStepShape,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        QMeta(when {
            state.relayAddress == null -> "未配置 · 不影响离线人机"
            state.ready -> "已连接中继"
            state.relayError != null -> "连接失败：${state.relayError}"
            else -> "正在连接中继…"
        }, color = if (!state.ready && state.relayError != null) Q.ochre else Color.Unspecified)
        if (!state.canChangeRelay) QMeta("请先结束联机对局、邀请或配对。")
        QButton("保存中继地址", Modifier.fillMaxWidth(), enabled = state.canChangeRelay && input.isNotBlank()) {
            focus.clearFocus()
            dispatch(QijianAction.SetRelay(input))
        }
        if (state.relayAddress != null && !state.ready) {
            QButton("立即重连", Modifier.fillMaxWidth(), QTone.SECONDARY, enabled = state.canChangeRelay) {
                focus.clearFocus()
                dispatch(QijianAction.RetryRelay)
            }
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
private fun GameCartridge(game: BoardGame, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.qPanel(depth = 3.dp).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 56.dp).padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QGameSprite(game, Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(game.cartridgeNumber(), Modifier.clearAndSetSemantics {}, color = Q.muted, style = QType.label)
            Text(game.title, color = Q.ink, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.size(4.dp, 14.dp).background(Q.line).padding(vertical = 2.dp).background(Q.raise))
    }
}

private fun BoardGame.cartridgeNumber() = (ordinal + 1).toString().padStart(2, '0')

private fun QijianState.liveMatch() = match != null && match.result == null
internal fun QijianState.canStartAi() = !liveMatch() && invitation?.isActive() != true
private fun QijianState.canStart() = ready && !busy && canStartAi()

@Composable
private fun GameDetail(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, rules: () -> Unit) {
    val game = state.selectedGame
    PixelKicker("CARTRIDGE ${game.cartridgeNumber()}")
    val layout = when (game) {
        BoardGame.DUEL -> "5 点生命 · 20 回合"
        BoardGame.KALAH -> "12 坑 · 2 仓"
        BoardGame.BOXES -> "5 × 5 个点"
        else -> "${game.width} × ${game.height} · ${game.summary().substringAfter(" · ")}"
    }
    QHeading(game.title, layout)
    QCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QGameSprite(game, Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                QTitle("怎么玩")
                QMeta(game.summary())
            }
        }
        QButton("查看规则", Modifier.fillMaxWidth(), QTone.OUTLINE, icon = "book", onClick = rules)
    }
    Section("选择开局方式")
    QButton("人机对战", Modifier.fillMaxWidth(), icon = "cpu", enabled = state.canStartAi()) {
        dispatch(QijianAction.OpenAiSetup(game))
    }
    Section("和好友开局")
    if (state.friends.isNotEmpty()) {
        val onlyFriend = state.friends.singleOrNull()
        if (onlyFriend != null) QCard { Person(onlyFriend, state) }
        QButton("邀请好友", Modifier.fillMaxWidth(), enabled = state.canStart(), icon = "mail") {
            if (onlyFriend == null) navigate(QijianPage.CHOOSE_FRIEND)
            else dispatch(QijianAction.Invite(game, onlyFriend.id))
        }
    } else {
        QMeta("还没有配对好友。你可以先添加好友，也可以创建临时房间。")
        QButton("添加好友", Modifier.fillMaxWidth(), icon = "plus") { navigate(QijianPage.PAIR) }
    }
    PlayBlocker(state, navigate)
    LinkCard("创建邀请码房间", "分享给好友，加入后直接开局", "share", enabled = state.canStart()) { dispatch(QijianAction.CreateRoom(game)) }
    LinkCard("输入游戏邀请码", "加入好友已经创建的房间", "link") { navigate(QijianPage.JOIN) }
    if (game == BoardGame.QUORIDOR) QuoridorDetailGuide()
}

@Composable
private fun AiSetup(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit) {
    val game = state.selectedGame
    QHeading("${game.title} · 人机对战", when (game) {
        BoardGame.FOOTBALL -> "无需联网。你先开球。"
        BoardGame.ICE, BoardGame.DUEL -> "无需联网。你是红方，双方同时出招。"
        BoardGame.BANQI -> "无需联网。你先翻棋，首翻定色。"
        else -> "无需联网。你执${game.sideName(1)}先行。"
    })
    QCard {
        Section("AI 难度")
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (difficulty in AiDifficulty.entries) {
                val selected = state.aiDifficulty == difficulty
                Row(Modifier.fillMaxWidth().qPanel(if (selected) Q.raise else Q.surface2,
                    stroke = if (selected) Q.gold else Q.line, depth = 0.dp)
                    .heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton) {
                        dispatch(QijianAction.SetAiDifficulty(difficulty))
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(15.dp).border(1.dp, if (selected) Q.gold else Q.muted).padding(4.dp)
                        .background(if (selected) Q.gold else Color.Transparent))
                    QTitle(difficulty.title)
                }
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
    Box(Modifier.size(if (big) 52.dp else 40.dp).qPanel(if (isSelf) Q.leaf else Q.raise), contentAlignment = Alignment.Center) {
        QIcon("friends", if (isSelf) Q.green else Q.lavender, Modifier.size(if (big) 26.dp else 20.dp))
    }
}

private fun QijianFriend.status(state: QijianState) = when {
    state.liveMatch() && state.match?.aiDifficulty == null && state.invitation?.peerId == id -> "对局中"
    reachable == true -> "在线"
    !state.ready -> "未连接中继"
    reachable == null -> "正在检查在线状态…"
    else -> "暂不可达"
}

@Composable
private fun Person(friend: QijianFriend, state: QijianState) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(false)
        QTitle(friend.label, Modifier.weight(1f))
        val status = friend.status(state)
        QTag(status, quiet = status != "在线" && status != "对局中")
    }
}

@Composable
private fun FriendsList(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit) {
    QHeading("好友", "点一位好友，就能选游戏邀请下棋。")
    if (state.pairPeer != null) {
        LinkCard("查看配对请求", "双方确认后才保存配对", "link") { navigate(QijianPage.PAIR_CONFIRM) }
    }
    if (state.friends.isNotEmpty()) {
        QButton("添加好友", Modifier.fillMaxWidth(), icon = "plus") { navigate(QijianPage.PAIR) }
        Section("已配对设备", "${state.friends.size} 台")
        for (friend in state.friends) {
            LinkCard(friend.label, friend.status(state), "friends") { dispatch(QijianAction.OpenFriend(friend.id)) }
        }
        QMeta("「暂不可达」也可能是好友切到了后台。")
    } else {
        Empty("还没有配对好友", "扫好友的二维码，或粘贴好友分享的配对码。", "friends", "添加好友") { navigate(QijianPage.PAIR) }
    }
    RelayLink(state, navigate)
}

@Composable
private fun ChooseFriend(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit) {
    val game = state.selectedGame
    QHeading("邀请玩${game.title}", "选择要邀请的好友设备。")
    for (friend in state.friends) {
        LinkCard(friend.label, friend.status(state), "mail", enabled = state.canStart()) {
            dispatch(QijianAction.Invite(game, friend.id))
        }
    }
    PlayBlocker(state, navigate)
}

@Composable
private fun InviteTile(game: BoardGame, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    Row(modifier.qPanel()
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "邀请玩${game.title}" }
        .heightIn(min = 54.dp).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QGameSprite(game, Modifier.size(32.dp))
        Text(game.title, Modifier.clearAndSetSemantics {}, color = if (enabled) Q.ink else Q.muted,
            fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun PairPage(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit) {
    QHeading("添加好友", "一台显示二维码，另一台扫一扫，双方确认后就能互相邀请。")
    state.message?.let { Message(it) { dispatch(QijianAction.ClearMessage) } }
    if (state.pairPeer != null) {
        LinkCard("查看配对请求", "双方确认后才保存配对", "link") { navigate(QijianPage.PAIR_CONFIRM) }
        return
    }
    if (state.relayAddress == null) RelayLink(state, navigate)
    else if (!state.ready) QMeta("正在连接中继，请稍候。")
    val enabled = state.ready && !state.busy
    val code = state.pairCode
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PairScanButton(Modifier.weight(1f), enabled) { dispatch(QijianAction.EnterPair(it)) }
        QButton(if (code == null) "显示二维码" else "刷新二维码", Modifier.weight(1f), QTone.SECONDARY,
            enabled = enabled) { dispatch(QijianAction.GeneratePairCode) }
    }
    if (code != null) {
        QCard {
            QTitle("我的配对二维码")
            PairQr(code, Modifier.align(Alignment.CenterHorizontally))
            QMeta("请让好友用棋间扫一扫。配对码生成后 5 分钟内有效。")
            ShareActions(code, "配对码")
        }
    }
    QCard {
        CodeForm("对方的配对码", "无法扫码时，可粘贴配对码", if (state.busy) "正在请求…" else "请求配对", enabled) {
            dispatch(QijianAction.EnterPair(it))
        }
    }
}

@Composable
private fun PairConfirm(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, cancel: () -> Unit) {
    val peer = state.pairPeer
    if (peer == null) {
        QHeading("没有待确认的配对", "如需配对，请重新扫码或输入配对码。")
        QButton("返回添加好友", Modifier.fillMaxWidth()) { navigate(QijianPage.PAIR) }
        return
    }
    val confirmed = state.pairConfirmed
    QHeading(if (confirmed) "等待好友确认" else "确认配对", "只有双方确认后，才会保存这台设备。")
    QCard(padding = PaddingValues(11.dp)) {
        Row(Modifier.fillMaxWidth().background(Q.surface2, QStepShape).padding(13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PairIdentity(true, state.deviceId, Modifier.weight(1f))
            Box(Modifier.size(36.dp).background(Q.surface, QStepShape), contentAlignment = Alignment.Center) { QIcon("link", Q.green) }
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
private fun FriendDetail(state: QijianState, dispatch: (QijianAction) -> Unit, navigate: (QijianPage) -> Unit, unpair: () -> Unit) {
    val friend = state.friends.firstOrNull { it.id == state.selectedFriendId }
    if (friend == null) {
        QButton("返回好友列表", Modifier.fillMaxWidth()) { navigate(QijianPage.FRIENDS) }
        return
    }
    QCard { Person(friend, state) }
    Section("邀请下棋", "选择一款")
    BoardGame.entries.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (game in row) {
                InviteTile(game, Modifier.weight(1f), state.canStart()) { dispatch(QijianAction.Invite(game, friend.id)) }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    PlayBlocker(state, navigate)
    QButton("解除配对", Modifier.fillMaxWidth(), QTone.DANGER, enabled = !state.busy, onClick = unpair)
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
    QijianInviteStatus.OUTDATED -> "好友需更新棋间"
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
        Row(Modifier.fillMaxWidth().background(Q.surface2, QStepShape)
            .heightIn(min = 100.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp)) {
            QGameSprite(game, Modifier.size(42.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!room) Eyebrow("${game.wireId.uppercase()} / 好友对局", Q.green)
                QTitle(if (room) "${game.title}房间" else game.title)
                QMeta(if (code != null) {
                    "好友加入后开始 · " + when {
                        game.pairedRounds -> "同时出招"
                        game == BoardGame.FOOTBALL -> "你先开球"
                        else -> "随机先后手"
                    }
                } else game.summary())
            }
        }
        if (!room) {
            invite.peerId?.let { QMeta(friendLabel(it)) }
            if (incoming || waiting) {
                HorizontalDivider(color = Q.line)
                QMeta(when {
                    game.pairedRounds -> "随机分红蓝，双方同时出招。"
                    game != BoardGame.FOOTBALL -> "开局时随机分先后手。"
                    incoming -> "好友先开球，你后开球。"
                    else -> "你先开球，好友后开球。"
                })
            }
        }
        when (status) {
            QijianInviteStatus.SENDING, QijianInviteStatus.OPENING -> Banner(invite.label(), "clock")
            QijianInviteStatus.INCOMING -> Banner("接受后会直接进入棋盘。", "clock")
            QijianInviteStatus.WAITING -> if (!room) Banner("已送达。对方接受后才会开局。", "clock")
            QijianInviteStatus.EXPIRED, QijianInviteStatus.FAILED, QijianInviteStatus.BUSY, QijianInviteStatus.OUTDATED ->
                Banner(invite.label(), "clock", warm = true)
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
internal fun RowScope.RecoveryActions(dispatch: (QijianAction) -> Unit) {
    // Only present while LOST: a successful automatic reconnect dismisses the question.
    var confirm by rememberSaveable { mutableStateOf(false) }
    QButton("放弃本局", Modifier.weight(1f), QTone.OUTLINE) { confirm = true }
    QButton("重新连接", Modifier.weight(1.5f)) { dispatch(QijianAction.Retry) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, containerColor = Q.surface, shape = QStepShape,
        title = { Text("放弃本局？", color = Q.ink, style = QType.title) },
        text = { QMeta("本机将退出这盘棋，不计胜负，不能再恢复。") },
        confirmButton = {
            QButton("确认放弃", tone = QTone.DANGER) {
                confirm = false
                dispatch(QijianAction.Abandon)
            }
        },
        dismissButton = { QButton("继续等待", tone = QTone.GHOST) { confirm = false } },
    )
}

@Composable
private fun CodeForm(label: String, placeholder: String, button: String, enabled: Boolean, submit: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    OutlinedTextField(input, { if (it.length <= 2048) input = it }, Modifier.fillMaxWidth(),
        label = { Text(label) }, placeholder = { Text(placeholder) }, maxLines = 4,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = QStepShape)
    QButton(button, Modifier.fillMaxWidth(), enabled = enabled && input.isNotBlank(), icon = "next") {
        focus.clearFocus()
        submit(input.trim())
    }
}

@Composable
private fun CodeBlock(code: String) {
    Text(code, Modifier.fillMaxWidth().background(Q.surface2, QStepShape).padding(12.dp),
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
internal fun QIcon(name: String, color: Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) {
        val u = size.minDimension / 24f
        val stroke = 1.8f * u
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x: Int, y: Int, a: Int, b: Int) = drawLine(color, point(x.toFloat(), y.toFloat()), point(a.toFloat(), b.toFloat()), stroke, StrokeCap.Square)
        fun poly(vararg points: Int) {
            for (i in 0 until points.size - 2 step 2) line(points[i], points[i + 1], points[i + 2], points[i + 3])
        }
        fun rect(x: Int, y: Int, w: Int, h: Int) = drawRect(color, point(x.toFloat(), y.toFloat()), Size(w * u, h * u), style = Stroke(stroke))
        fun ring(x: Int, y: Int, radius: Float) = drawCircle(color, radius * u, point(x.toFloat(), y.toFloat()), style = Stroke(stroke))
        when (name) {
            "back" -> poly(14, 6, 8, 12, 14, 18)
            "next" -> { line(4, 12, 19, 12); poly(13, 6, 19, 12, 13, 18) }
            "close" -> { line(7, 7, 17, 17); line(17, 7, 7, 17) }
            "more" -> for (x in 5..19 step 7) drawCircle(color, 1.6f * u, point(x.toFloat(), 12f))
            "talk" -> {
                poly(4, 5, 20, 5, 20, 16, 12, 16, 8, 20, 8, 16, 4, 16, 4, 5)
                for (x in 9..15 step 6) drawCircle(color, 1.3f * u, point(x.toFloat(), 10.5f))
            }
            "plus" -> { line(5, 12, 19, 12); line(12, 5, 12, 19) }
            "mail" -> { rect(3, 5, 18, 14); poly(4, 7, 12, 13, 20, 7) }
            "friends" -> {
                ring(9, 8, 3f); poly(3, 20, 3, 17, 5, 15, 13, 15, 15, 17, 15, 20)
                poly(16, 5, 19, 6, 19, 10, 17, 11); poly(18, 15, 21, 17, 21, 20)
            }
            "grid" -> {
                rect(3, 3, 18, 18)
                for (i in listOf(9, 15)) { line(i, 3, i, 21); line(3, i, 21, i) }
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
