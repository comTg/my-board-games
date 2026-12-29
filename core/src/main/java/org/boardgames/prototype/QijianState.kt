package org.boardgames.prototype

internal enum class QijianPage { GAMES, DETAIL, AI_SETUP, FRIENDS, PAIR, PAIR_CONFIRM, FRIEND_DETAIL, CHOOSE_FRIEND, INVITES, INVITE, JOIN, MATCH, RELAY }
internal enum class QijianInviteType { DIRECT, ROOM }
internal enum class QijianInviteStatus {
    SENDING, WAITING, INCOMING, OPENING, STARTED, CANCELLED, DECLINED, EXPIRED, FAILED, BUSY, OUTDATED;

    companion object {
        /** What the answer to an invitation means. Null if there was none. */
        fun answered(status: String?, reachable: Boolean) = when (status) {
            "ok" -> WAITING
            "busy" -> BUSY
            // A friend who still knows us but not this game runs an older build. Otherwise we are no longer paired.
            "invalid" -> if (reachable) OUTDATED else FAILED
            else -> FAILED
        }
    }
}
internal enum class QijianResult { WIN, LOSS, DRAW }
internal enum class QijianConnection {
    LOCAL, ONLINE, RECONNECTING, LOST;

    val playable get() = this == LOCAL || this == ONLINE
}

internal data class QijianState(
    val page: QijianPage = QijianPage.GAMES,
    val ready: Boolean = false,
    val deviceId: String? = null,
    val friends: List<QijianFriend> = emptyList(),
    val selectedFriendId: String? = null,
    val pairCode: String? = null,
    val pairPeer: String? = null,
    val pairConfirmed: Boolean = false,
    val invitation: QijianInvitation? = null,
    val match: QijianMatch? = null,
    val message: String? = null,
    val busy: Boolean = false,
    val selectedGame: BoardGame = BoardGame.GOMOKU,
    val aiDifficulty: AiDifficulty = AiDifficulty.NORMAL,
    val relayAddress: String? = null,
    val canChangeRelay: Boolean = true,
    val relayError: String? = null,
    val talk: TalkState = TalkState(),
)

internal data class QijianInvitation(
    val game: BoardGame,
    val type: QijianInviteType,
    val status: QijianInviteStatus,
    val code: String? = null,
    val peerId: String? = null,
    val expiresAt: Long = 0,
)

internal data class QijianMatch(
    val game: BoardGame,
    val board: List<Int>,
    val legalMoves: Set<Int>,
    val passed: Int?,
    val myStone: Int,
    val turn: Int,
    val last: Int?,
    val winning: List<Int>,
    val result: QijianResult?,
    val connection: QijianConnection,
    val candidate: Int?,
    val pending: Boolean,
    val moveCount: Int,
    val reason: String? = null,
    val aiDifficulty: AiDifficulty? = null,
    val inCheck: Boolean = false,
    val football: FootballView? = null,
    val rules: TurnPosition? = null,
    val quoridorLastFrom: Int? = null,
    val airfield: AirfieldView? = null,
    val resigning: Boolean = false,
    val lockedAction: Int? = null,
    val peerLocked: Boolean = false,
)

internal data class AirfieldView(val fleet: List<PlanesRules.Plane>, val locked: Boolean, val ready: Boolean)

/** Everything the football page draws; the settled round stays for the reveal and the recap. */
internal data class FootballView(
    val seat: Int,
    val position: FootballPosition,
    val legal: FootballLegal,
    val phase: FootballPhase,
    val draftKind: FootballKind?,
    val draft: FootballCommand?,
    val why: String?,
    val fault: String?,
    val round: FootballRound?,
    val peerLocked: Boolean,
)

internal sealed interface QijianAction {
    data class Navigate(val page: QijianPage) : QijianAction
    data class SetRelay(val address: String?) : QijianAction
    data object RetryRelay : QijianAction
    data class OpenAiSetup(val game: BoardGame) : QijianAction
    data class SetAiDifficulty(val difficulty: AiDifficulty) : QijianAction
    data object StartAi : QijianAction
    data class EnterPair(val code: String) : QijianAction
    data class JoinRoom(val code: String) : QijianAction
    data class Select(val index: Int?, val confirmIfSelected: Boolean = false) : QijianAction
    data class PlacePlane(val head: Int, val direction: Int) : QijianAction
    data object ShuffleFleet : QijianAction
    data object UndoPlane : QijianAction
    data object LockFleet : QijianAction
    data object ConfirmPair : QijianAction
    data object CancelPair : QijianAction
    data object GeneratePairCode : QijianAction
    data class OpenFriend(val peer: String) : QijianAction
    data class Unpair(val peer: String) : QijianAction
    data class OpenGame(val game: BoardGame) : QijianAction
    data class Invite(val game: BoardGame, val peer: String) : QijianAction
    data class CreateRoom(val game: BoardGame) : QijianAction
    data object Accept : QijianAction
    data object Decline : QijianAction
    data object CancelInvite : QijianAction
    data class Play(val index: Int) : QijianAction
    data object Resign : QijianAction
    data object Retry : QijianAction
    data object Abandon : QijianAction
    data object Rematch : QijianAction
    data object ClearMessage : QijianAction
    data class Say(val line: TalkLine) : QijianAction
    data class TalkPlayed(val id: Int) : QijianAction
    data class SetLargeTalk(val large: Boolean) : QijianAction
    data class FootballPick(val kind: FootballKind) : QijianAction
    data class FootballTarget(val value: Int) : QijianAction
    data object FootballLock : QijianAction
}
