package org.boardgames.prototype

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One hit map for touch and accessibility. The labels are built from visible tiles only. */
@Composable
internal fun QGrid(game: BoardGame, enabled: Boolean, preview: Int?, last: Int?, tap: (Int) -> Unit,
                 description: (Int) -> String, tile: @Composable BoxScope.(Int) -> Unit) {
    val latest by rememberUpdatedState(tap)
    val width = game.width
    val height = game.height
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = if (game == BoardGame.BANQI) 222.dp else 446.dp).fillMaxWidth()
            .qPanel(face = Color(0xFF25233E), stroke = Q.line).padding(5.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 17.dp)) {
                repeat(width) { col -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(('A' + col).toString(), style = QType.label, color = Q.muted)
                } }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(17.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                    repeat(height) { row -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text((row + 1).toString(), fontSize = 10.sp, color = Q.muted)
                    } }
                }
                Column(Modifier.weight(1f).aspectRatio(width.toFloat() / height)
                    .then(if (enabled) Modifier.pointerInput(game) {
                        detectTapGestures { p ->
                            val x = (p.x * width / size.width).toInt()
                            val y = (p.y * height / size.height).toInt()
                            if (x in 0 until width && y in 0 until height) latest(y * width + x)
                        }
                    } else Modifier)) {
                    repeat(height) { row -> Row(Modifier.fillMaxWidth().weight(1f)) {
                        repeat(width) { col ->
                            val i = row * width + col
                            val label = "${game.coordinate(i)}，${description(i)}" + when (i) {
                                preview -> "，已预选"
                                last -> "，最近一手"
                                else -> ""
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().padding(.6.dp).then(when (i) {
                                preview -> Modifier.border(3.dp, Q.gold)
                                last -> Modifier.border(2.dp, Q.green)
                                else -> Modifier
                            }).clearAndSetSemantics {
                                contentDescription = label
                                if (enabled) {
                                    role = Role.Button
                                    selected = i == preview
                                    onClick { latest(i); true }
                                }
                            }, contentAlignment = Alignment.Center) { tile(i) }
                        }
                    } }
                }
            }
        }
    }
}

@Composable
internal fun QTile(face: Color, raised: Boolean = true) {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(face)
        if (raised) {
            val d = size.minDimension * .085f
            drawRect(Color.White.copy(.24f), size = Size(size.width, d))
            drawRect(Color.Black.copy(.24f), Offset(0f, size.height - d), Size(size.width, d))
        }
    }
}

@Composable
internal fun QBoardHint(text: String) = QMeta(text, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = Q.ink2, center = true)
