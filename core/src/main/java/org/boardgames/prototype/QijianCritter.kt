package org.boardgames.prototype

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp

internal enum class QCritter { CAT, BEAR, BUNNY, FROG, DUCK, PIG, FOX, PANDA }

internal enum class QMood { CALM, HAPPY, SAD }

internal fun BoardGame.critter() = when (this) {
    BoardGame.GOMOKU -> QCritter.CAT
    BoardGame.REVERSI -> QCritter.PANDA
    BoardGame.TIC_TAC_TOE -> QCritter.BUNNY
    BoardGame.CONNECT_FOUR -> QCritter.DUCK
    BoardGame.XIANGQI -> QCritter.FOX
    BoardGame.FOOTBALL -> QCritter.FROG
    BoardGame.QUORIDOR -> QCritter.PIG
    BoardGame.JUNGLE -> QCritter.CAT
    BoardGame.BOXES -> QCritter.BEAR
    BoardGame.KALAH -> QCritter.BUNNY
    BoardGame.PLANES -> QCritter.DUCK
    BoardGame.BANQI -> QCritter.FOX
    BoardGame.MINES -> QCritter.FROG
    BoardGame.ICE -> QCritter.DUCK
    BoardGame.DUEL -> QCritter.CAT
    BoardGame.PASTURE -> QCritter.BUNNY
}

internal val CritterInk = Color(0xFF3A2E28)
private val Blush = Color(0xFFFF8FA3)

private class CritterSkin(
    val fur: List<Color>,
    val ear: List<Color> = fur,
    val inner: Color = Color.Transparent,
    val muzzle: Color = Color.Transparent,
    val snout: List<Color> = emptyList(),
    val beak: List<Color> = emptyList(),
    val nose: Color = Color(0xFFF0808E),
)

private fun skinOf(kind: QCritter) = when (kind) {
    QCritter.CAT -> CritterSkin(
        fur = listOf(Color(0xFFFFF6E6), Color(0xFFFFDFB8), Color(0xFFEFC296)),
        ear = listOf(Color(0xFFFFDDB0), Color(0xFFE7AC78)), inner = Color(0xFFFFB3C1),
    )
    QCritter.BEAR -> CritterSkin(
        fur = listOf(Color(0xFFF8DDC2), Color(0xFFE4B68E), Color(0xFFC9956B)),
        ear = listOf(Color(0xFFDBA97C), Color(0xFFBB8458)), inner = Color(0xFFF8DEC6),
        muzzle = Color(0xFFFFF7EC), nose = CritterInk,
    )
    QCritter.BUNNY -> CritterSkin(
        fur = listOf(Color(0xFFFFFFFF), Color(0xFFFDF5EE), Color(0xFFE7D9CD)),
        ear = listOf(Color(0xFFFFFFFF), Color(0xFFF3E7DC)), inner = Color(0xFFFFC4D0),
    )
    QCritter.FROG -> CritterSkin(
        fur = listOf(Color(0xFFDDF6D3), Color(0xFFB0E49E), Color(0xFF86CA79)), nose = CritterInk,
    )
    QCritter.DUCK -> CritterSkin(
        fur = listOf(Color(0xFFFFF5BF), Color(0xFFFFE17E), Color(0xFFF1C350)),
        beak = listOf(Color(0xFFFFCC92), Color(0xFFFF9E58)), nose = CritterInk,
    )
    QCritter.PIG -> CritterSkin(
        fur = listOf(Color(0xFFFFE4EA), Color(0xFFFFC7D3), Color(0xFFEF9FB3)),
        ear = listOf(Color(0xFFFFCCD8), Color(0xFFEC9EB3)),
        snout = listOf(Color(0xFFFFB4C3), Color(0xFFEE8FA6)), nose = CritterInk,
    )
    QCritter.FOX -> CritterSkin(
        fur = listOf(Color(0xFFFFDDC0), Color(0xFFFFB680), Color(0xFFEC8F54)),
        ear = listOf(Color(0xFFF79C60), Color(0xFFD8753A)), nose = CritterInk,
    )
    QCritter.PANDA -> CritterSkin(
        fur = listOf(Color(0xFFFFFFFF), Color(0xFFFBF6F0), Color(0xFFE1D5C9)),
        ear = listOf(Color(0xFF5E4E47), Color(0xFF3A2E28)), nose = CritterInk,
    )
}

/**
 * Draws a head-only clay critter inside a square of [radius] around [at].
 * Everything is authored in a 100 × 100 unit box, so the shapes match the approved prototype.
 */
internal fun DrawScope.qDrawCritter(kind: QCritter, at: Offset, radius: Float, mood: QMood = QMood.CALM) {
    val skin = skinOf(kind)
    val unit = radius * 2f / 100f
    // Tiny badges stay legible by dropping blush, highlights and the second eye glint.
    val detail = radius >= 9.dp.toPx()
    withTransform({
        translate(at.x - radius, at.y - radius)
        scale(unit, unit, Offset.Zero)
    }) {
        ears(kind, skin)
        drawOval(skin.fur[2], Offset(10f, 25f), Size(80f, 70f))
        drawOval(Brush.radialGradient(skin.fur, Offset(37.2f, 39.7f), 66f), Offset(10f, 21.5f), Size(80f, 70f))
        if (detail) soft(34f, 36f, 18f, 9.5f, Color.White, .5f)
        if (kind != QCritter.FROG && kind != QCritter.PANDA) {
            eye(33f, 60f, mood, detail)
            eye(67f, 60f, mood, detail)
        }
        if (detail) {
            soft(21f, 69f, 8.5f, 5.2f, Blush, .55f)
            soft(79f, 69f, 8.5f, 5.2f, Blush, .55f)
        }
        face(kind, skin, mood)
    }
}

@Composable
internal fun QCritter(kind: QCritter, mood: QMood = QMood.CALM, modifier: Modifier = Modifier) {
    Canvas(modifier) { qDrawCritter(kind, center, size.minDimension / 2f, mood) }
}

/** A blurred-looking ellipse: a radial falloff squashed into an oval. */
private fun DrawScope.soft(cx: Float, cy: Float, rx: Float, ry: Float, color: Color, alpha: Float) {
    withTransform({ scale(1f, ry / rx, Offset(cx, cy)) }) {
        val fade = Brush.radialGradient(
            listOf(color.copy(alpha = alpha), color.copy(alpha = alpha), color.copy(alpha = 0f)),
            Offset(cx, cy), rx,
        )
        drawCircle(fade, rx, Offset(cx, cy))
    }
}

private fun DrawScope.eye(x: Float, y: Float, mood: QMood, detail: Boolean) {
    if (mood == QMood.HAPPY) {
        val arc = Path().apply { moveTo(x - 6.5f, y + 1.5f); quadraticBezierTo(x, y - 7f, x + 6.5f, y + 1.5f) }
        drawPath(arc, CritterInk, style = Stroke(3f, cap = StrokeCap.Round))
        return
    }
    drawOval(CritterInk, Offset(x - 5.2f, y - 6.4f), Size(10.4f, 12.8f))
    if (detail) {
        drawCircle(Color.White.copy(alpha = .95f), 2.2f, Offset(x - 1.7f, y - 2.3f))
        drawCircle(Color.White.copy(alpha = .7f), 1.1f, Offset(x + 2f, y + 2.4f))
    }
}

private fun DrawScope.mouth(mood: QMood, y: Float) {
    when (mood) {
        QMood.HAPPY -> {
            val smile = Path().apply { moveTo(43.5f, y - 1f); quadraticBezierTo(50f, y + 6f, 56.5f, y - 1f); close() }
            drawPath(smile, Color(0xFFF0808E))
            drawPath(smile, CritterInk, style = Stroke(2f, join = StrokeJoin.Round))
        }
        QMood.SAD -> drawPath(
            Path().apply { moveTo(45f, y + 2f); quadraticBezierTo(50f, y - 1.6f, 55f, y + 2f) },
            CritterInk, style = Stroke(2.2f, cap = StrokeCap.Round),
        )
        QMood.CALM -> drawPath(
            Path().apply { moveTo(44.5f, y); quadraticBezierTo(47.3f, y + 2.8f, 50f, y); quadraticBezierTo(52.7f, y + 2.8f, 55f, y) },
            CritterInk, style = Stroke(2.2f, cap = StrokeCap.Round),
        )
    }
}

private fun triangle(vararg points: Float) = Path().apply {
    moveTo(points[0], points[1])
    lineTo(points[2], points[3])
    lineTo(points[4], points[5])
    close()
}

private fun DrawScope.ears(kind: QCritter, skin: CritterSkin) {
    val earBrush = Brush.verticalGradient(skin.ear, 0f, 60f)
    when (kind) {
        QCritter.CAT -> {
            drawPath(Path().apply { moveTo(13f, 46f); lineTo(15f, 15f); quadraticBezierTo(16f, 9f, 22f, 11f); lineTo(46f, 28f); close() }, earBrush)
            drawPath(Path().apply { moveTo(87f, 46f); lineTo(85f, 15f); quadraticBezierTo(84f, 9f, 78f, 11f); lineTo(54f, 28f); close() }, earBrush)
            drawPath(triangle(21f, 31f, 22f, 19f, 34f, 27f), skin.inner.copy(alpha = .85f))
            drawPath(triangle(79f, 31f, 78f, 19f, 66f, 27f), skin.inner.copy(alpha = .85f))
        }
        QCritter.BEAR, QCritter.PANDA -> {
            drawCircle(earBrush, 15f, Offset(20f, 28f))
            drawCircle(earBrush, 15f, Offset(80f, 28f))
            if (kind == QCritter.BEAR) {
                drawCircle(skin.inner, 7.5f, Offset(20f, 29f))
                drawCircle(skin.inner, 7.5f, Offset(80f, 29f))
            }
        }
        QCritter.BUNNY -> {
            for (side in listOf(-1f, 1f)) {
                val cx = 50f + side * 17f
                withTransform({ rotate(side * 12f, Offset(cx, 22f)) }) {
                    drawOval(earBrush, Offset(cx - 10f, 0f), Size(20f, 44f))
                    drawOval(skin.inner.copy(alpha = .85f), Offset(cx - 4.8f, 9f), Size(9.6f, 28f))
                }
            }
        }
        QCritter.FROG -> {
            val bulge = Brush.radialGradient(skin.fur, Offset(27f, 28f), 22f)
            drawCircle(bulge, 15f, Offset(27f, 32f))
            drawCircle(bulge, 15f, Offset(73f, 32f))
        }
        QCritter.DUCK -> drawPath(
            Path().apply { moveTo(42f, 24f); quadraticBezierTo(45f, 11f, 53f, 16f); quadraticBezierTo(50f, 21f, 54f, 25f); close() },
            Brush.radialGradient(skin.fur, Offset(46f, 14f), 22f),
        )
        QCritter.PIG -> {
            drawPath(Path().apply { moveTo(16f, 43f); lineTo(19f, 19f); quadraticBezierTo(20f, 14f, 25f, 16f); lineTo(43f, 28f); close() }, earBrush)
            drawPath(Path().apply { moveTo(84f, 43f); lineTo(81f, 19f); quadraticBezierTo(80f, 14f, 75f, 16f); lineTo(57f, 28f); close() }, earBrush)
        }
        QCritter.FOX -> {
            drawPath(Path().apply { moveTo(14f, 47f); lineTo(15f, 16f); quadraticBezierTo(16f, 11f, 21f, 13f); lineTo(46f, 29f); close() }, earBrush)
            drawPath(Path().apply { moveTo(86f, 47f); lineTo(85f, 16f); quadraticBezierTo(84f, 11f, 79f, 13f); lineTo(54f, 29f); close() }, earBrush)
            drawPath(triangle(20f, 26f, 20f, 17f, 31f, 23f), CritterInk.copy(alpha = .85f))
            drawPath(triangle(80f, 26f, 80f, 17f, 69f, 23f), CritterInk.copy(alpha = .85f))
        }
    }
}

private fun DrawScope.face(kind: QCritter, skin: CritterSkin, mood: QMood) {
    fun nose(cx: Float = 50f, cy: Float = 66f, rx: Float = 3f, ry: Float = 2.3f) =
        drawOval(skin.nose, Offset(cx - rx, cy - ry), Size(rx * 2, ry * 2))
    when (kind) {
        QCritter.CAT, QCritter.BUNNY -> {
            nose()
            mouth(mood, 70f)
        }
        QCritter.BEAR -> {
            drawOval(skin.muzzle, Offset(37f, 61f), Size(26f, 19f))
            nose(cy = 66f, rx = 4f, ry = 2.9f)
            mouth(mood, 70.5f)
        }
        QCritter.FROG -> {
            for (side in listOf(-1f, 1f)) {
                val cx = 50f + side * 23f
                drawCircle(Color.White, 8.8f, Offset(cx, 32f))
                drawCircle(CritterInk, 5f, Offset(cx + side * -1f, 33f))
                drawCircle(Color.White, 1.8f, Offset(cx + side * -1.6f, 31.2f))
            }
            drawPath(Path().apply { moveTo(38f, 68f); quadraticBezierTo(50f, 76f, 62f, 68f) },
                CritterInk, style = Stroke(2.6f, cap = StrokeCap.Round))
        }
        QCritter.DUCK -> drawPath(
            Path().apply { moveTo(37f, 66f); quadraticBezierTo(50f, 59f, 63f, 66f); quadraticBezierTo(50f, 76f, 37f, 66f); close() },
            Brush.verticalGradient(skin.beak, 59f, 76f),
        )
        QCritter.PIG -> {
            drawOval(Brush.verticalGradient(skin.snout, 58.6f, 75.4f), Offset(38f, 58.6f), Size(24f, 16.8f))
            drawOval(Color(0xFFC96A83).copy(alpha = .8f), Offset(43.6f, 64.1f), Size(4f, 5.8f))
            drawOval(Color(0xFFC96A83).copy(alpha = .8f), Offset(52.4f, 64.1f), Size(4f, 5.8f))
        }
        QCritter.FOX -> {
            soft(27f, 74f, 13f, 9.5f, Color(0xFFFFF9F1), .95f)
            soft(73f, 74f, 13f, 9.5f, Color(0xFFFFF9F1), .95f)
            nose(rx = 3.2f, ry = 2.4f)
            mouth(mood, 70f)
        }
        QCritter.PANDA -> {
            for (side in listOf(-1f, 1f)) {
                val cx = 50f + side * 17f
                withTransform({ rotate(side * 18f, Offset(cx, 60f)) }) {
                    drawOval(skin.ear[1], Offset(cx - 10f, 48f), Size(20f, 24f))
                }
                drawCircle(Color.White, 3.5f, Offset(cx + side * -1.4f, 58.4f))
                drawCircle(CritterInk, 1.9f, Offset(cx + side * -2.4f, 59.6f))
            }
            nose(rx = 3.2f, ry = 2.4f)
            mouth(mood, 70f)
        }
    }
}
