package org.boardgames.prototype

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class QijianPairQrTest {
    @Test fun renderedCodeDecodesToTheSamePairingPayloadUsedByPaste() {
        val code = QijianCode("a".repeat(64), "b".repeat(32))
        val matrix = encodePairQr(code.toString())
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (minOf(x, y, matrix.width - 1 - x, matrix.height - 1 - y) < 4) assertFalse(matrix[x, y])
        }
        val scale = 5
        val width = matrix.width * scale
        val pixels = IntArray(width * width) { i ->
            if (matrix[(i % width) / scale, (i / width) / scale]) 0xff000000.toInt() else -1
        }
        val decoded = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, width, pixels))))
        assertEquals(code.toString(), decoded.text)
        assertEquals(code, QijianCode.parse(decoded.text))
    }
}
