package org.boardgames.prototype

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal object QPalette {
    val paper = Color(0xFF151A30)
    val bar = Color(0xFF1B223B)
    val surface = Color(0xFF252D4A)
    val surface2 = Color(0xFF202841)
    val surface3 = Color(0xFF2C354F)
    val raise = Color(0xFF303A5E)
    val ink = Color(0xFFF0EEFA)
    val ink2 = Color(0xFFDDE2F5)
    val muted = Color(0xFFB9C1DC)
    val line = Color(0xFF56628B)
    val edge = Color(0xFF0C1020)
    val green = Color(0xFF8DE7C5)
    val onGreen = Color(0xFFCBF7E6)
    val leaf = Color(0xFF243E46)
    val leaf2 = Color(0xFF456B6D)
    val ochre = Color(0xFFFFB9B6)
    val ochreSoft = Color(0xFF482D41)
    val gold = Color(0xFFFFD25D)
    val lip = Color(0xFF9F6C27)
    val lavender = Color(0xFFC8C0FF)
    val scheme = darkColorScheme(
        primary = gold, onPrimary = paper, primaryContainer = raise, onPrimaryContainer = ink,
        secondary = green, onSecondary = paper, secondaryContainer = leaf, onSecondaryContainer = onGreen,
        background = paper, onBackground = ink, surface = surface, onSurface = ink,
        surfaceVariant = surface2, onSurfaceVariant = muted, surfaceTint = gold,
        outline = line, outlineVariant = line, error = ochre, errorContainer = ochreSoft, onErrorContainer = ochre,
    )
}

internal val QStepShape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val n = with(density) { 5.dp.roundToPx().toFloat() }.coerceAtMost(minOf(w, h) / 2f)
        return Outline.Generic(Path().apply {
            moveTo(0f, n); lineTo(n, n); lineTo(n, 0f); lineTo(w - n, 0f)
            lineTo(w - n, n); lineTo(w, n); lineTo(w, h - n); lineTo(w - n, h - n)
            lineTo(w - n, h); lineTo(n, h); lineTo(n, h - n); lineTo(0f, h - n); close()
        })
    }
}

/** Reserves space for the hard lower edge so it does not overlap the next touch target. */
internal fun Modifier.qPanel(
    face: Color = QPalette.surface,
    stroke: Color = QPalette.line,
    depth: Dp = 3.dp,
    ledge: Color = QPalette.edge,
): Modifier = padding(bottom = depth).drawBehind {
    if (depth > 0.dp) {
        val outline = QStepShape.createOutline(size, layoutDirection, this)
        translate(top = depth.toPx()) { drawOutline(outline, ledge) }
    }
}.clip(QStepShape).background(face).border(1.dp, stroke, QStepShape)

@Composable
internal fun QPixelArt(art: PixelArt, modifier: Modifier = Modifier) {
    Image(rememberVectorPainter(art.image), contentDescription = null, modifier = modifier)
}

@Composable
internal fun QGameSprite(game: BoardGame, modifier: Modifier = Modifier) {
    QPixelArt(when (game) {
        BoardGame.GOMOKU -> PixelArt.GOMOKU
        BoardGame.REVERSI -> PixelArt.REVERSI
        BoardGame.TIC_TAC_TOE -> PixelArt.TIC
        BoardGame.CONNECT_FOUR -> PixelArt.FOUR
        BoardGame.XIANGQI -> PixelArt.XIANGQI
        BoardGame.FOOTBALL -> PixelArt.FOOTBALL
        BoardGame.QUORIDOR -> PixelArt.QUORIDOR
        BoardGame.JUNGLE -> PixelArt.TIGER
        BoardGame.BOXES -> PixelArt.BOXES
        BoardGame.KALAH -> PixelArt.KALAH
        BoardGame.PLANES -> PixelArt.PLANES
        BoardGame.BANQI -> PixelArt.BANQI
        BoardGame.MINES -> PixelArt.MINES
        BoardGame.ICE -> PixelArt.ICE
        BoardGame.DUEL -> PixelArt.DUEL
        BoardGame.PASTURE -> PixelArt.PASTURE
    }, modifier)
}

private val jungleAnimals = listOf(PixelArt.RAT, PixelArt.CAT, PixelArt.DOG, PixelArt.WOLF,
    PixelArt.LEOPARD, PixelArt.TIGER, PixelArt.LION, PixelArt.ELEPHANT)

@Composable
internal fun JungleSprite(rank: Int, modifier: Modifier = Modifier) = QPixelArt(jungleAnimals[rank - 1], modifier)
