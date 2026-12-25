package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelArtTest {
    @Test fun everyPictureIsPackedAndReadable() {
        for (art in PixelArt.entries) assertTrue(art.name, art.image.root.size > 0)
    }

    @Test fun keepsTheSizeOfTheDrawable() {
        assertEquals(142f, PixelArt.HERO.image.viewportWidth)
        assertEquals(108f, PixelArt.HERO.image.defaultHeight.value)
    }
}
