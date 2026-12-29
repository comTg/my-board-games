package org.boardgames.prototype

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Pictures packed with the core as plain vector drawable files, because the core has no Android resource table. */
internal enum class PixelArt {
    LOGO, HERO, GOMOKU, REVERSI, TIC, FOUR, XIANGQI, FOOTBALL, QUORIDOR, BOXES, KALAH, PLANES, BANQI, MINES, ICE, DUEL, PASTURE,
    RAT, CAT, DOG, WOLF, LEOPARD, TIGER, LION, ELEPHANT;

    val image: ImageVector by lazy {
        val path = "/art/${name.lowercase()}.xml"
        checkNotNull(PixelArt::class.java.getResourceAsStream(path)) { "Missing $path" }.use { read(name, it) }
    }

    companion object {
        /** Covers what the pixel pictures use: a flat list of filled or stroked paths in #rrggbb. */
        fun read(name: String, source: InputStream): ImageVector {
            val vector = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(source).documentElement
            fun Element.text(key: String) = getAttribute("android:$key").ifEmpty { null }
            fun Element.number(key: String) = checkNotNull(text(key)) { "$name has no $key" }.removeSuffix("dp").toFloat()
            fun Element.paint(key: String) = text(key)?.let {
                require(it.length == 7 && it[0] == '#') { "$name uses an unsupported color $it" }
                SolidColor(Color(0xFF000000 or it.drop(1).toLong(16)))
            }
            val image = ImageVector.Builder(name, vector.number("width").dp, vector.number("height").dp,
                vector.number("viewportWidth"), vector.number("viewportHeight"))
            val children = vector.childNodes
            for (index in 0 until children.length) {
                val path = children.item(index) as? Element ?: continue
                require(path.tagName == "path") { "$name uses an unsupported <${path.tagName}>" }
                val stroke = path.paint("strokeColor")
                image.addPath(
                    PathParser().parsePathString(checkNotNull(path.text("pathData"))).toNodes(),
                    if (path.text("fillType") == "evenOdd") PathFillType.EvenOdd else PathFillType.NonZero,
                    fill = path.paint("fillColor"), stroke = stroke,
                    strokeLineWidth = if (stroke != null) path.number("strokeWidth") else 0f,
                )
            }
            return image.build()
        }
    }
}
