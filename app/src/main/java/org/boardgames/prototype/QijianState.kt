package org.boardgames.prototype

internal enum class QijianPage { GAMES, DETAIL, FRIENDS, PAIR, PAIR_CONFIRM, FRIEND_DETAIL, INVITES, INVITE, JOIN, MATCH }
internal enum class QijianInviteType { DIRECT, ROOM }
internal enum class QijianInviteStatus { SENDING, WAITING, INCOMING, OPENING, STARTED, CANCELLED, DECLINED, EXPIRED, FAILED, BUSY }
internal enum class QijianResult { WIN, LOSS, DRAW }
internal enum class QijianConnection { ONLINE, RECONNECTING, LOST }

internal data class QijianState(
    val page: QijianPage = QijianPage.GAMES,
    val ready: Boolean = false,
    val deviceId: String? = null,
    val friendId: String? = null,
    val online: Boolean = false,
    val pairCode: String? = null,
    val pairPeer: String? = null,
    val pairConfirmed: Boolean = false,
    val invitation: QijianInvitation? = null,
    val match: QijianMatch? = null,
    val message: String? = null,
    val busy: Boolean = false,
)

internal data class QijianInvitation(
    val type: QijianInviteType,
    val status: QijianInviteStatus,
    val code: String? = null,
    val peerId: String? = null,
    val expiresAt: Long = 0,
)

internal data class QijianMatch(
    val board: List<Int>,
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
)

internal sealed interface QijianAction {
    data class Navigate(val page: QijianPage) : QijianAction
    data class EnterPair(val code: String) : QijianAction
    data class JoinRoom(val code: String) : QijianAction
    data class Select(val index: Int) : QijianAction
    data object ConfirmPair : QijianAction
    data object CancelPair : QijianAction
    data object GeneratePairCode : QijianAction
    data object Unpair : QijianAction
    data object Invite : QijianAction
    data object CreateRoom : QijianAction
    data object Accept : QijianAction
    data object Decline : QijianAction
    data object CancelInvite : QijianAction
    data object Play : QijianAction
    data object Resign : QijianAction
    data object Retry : QijianAction
    data object Rematch : QijianAction
    data object ClearMessage : QijianAction
}
