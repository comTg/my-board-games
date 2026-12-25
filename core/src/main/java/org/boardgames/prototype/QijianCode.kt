package org.boardgames.prototype

/** A pairing code has no game; legacy room codes are always Gomoku. */
internal data class QijianCode(val peer: String, val token: String, val game: BoardGame? = null) {
    override fun toString() = when (game) {
        null -> "$PAIR.$peer.$token"
        BoardGame.GOMOKU -> "$ROOM_V1.$peer.$token"
        else -> "$ROOM_V2.${game.wireId}.$peer.$token"
    }

    companion object {
        private const val PAIR = "QJ-P1"
        private const val ROOM_V1 = "QJ-G1"
        private const val ROOM_V2 = "QJ-G2"
        val PEER = Regex("[0-9a-f]{64}")
        val TOKEN = Regex("[0-9a-f]{32}")

        fun parse(text: String): QijianCode? {
            if (text.length > 256) return null
            val parts = text.trim().split('.')
            val game = when (parts.first()) {
                PAIR -> { if (parts.size != 3) return null; null }
                ROOM_V1 -> { if (parts.size != 3) return null; BoardGame.GOMOKU }
                ROOM_V2 -> {
                    if (parts.size != 4) return null
                    BoardGame.fromWire(parts[1])?.takeUnless { it == BoardGame.GOMOKU } ?: return null
                }
                else -> return null
            }
            val peer = parts[parts.lastIndex - 1]
            val token = parts.last()
            if (!PEER.matches(peer) || !TOKEN.matches(token)) return null
            return QijianCode(peer, token, game)
        }

        fun error(text: String, pairing: Boolean): String {
            val prefix = text.trimStart().substringBefore('.')
            return when {
                pairing && prefix in setOf(ROOM_V1, ROOM_V2) -> "这是游戏邀请码，请在加入好友房间时使用。"
                !pairing && prefix == PAIR -> "这是配对码，请在添加好友时使用。"
                pairing -> "配对码无效，请核对后重试。"
                else -> "游戏邀请码无效，请核对后重试。"
            }
        }
    }
}
