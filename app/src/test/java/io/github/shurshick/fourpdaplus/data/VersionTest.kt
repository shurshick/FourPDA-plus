package io.github.shurshick.fourpdaplus.data

import org.junit.Assert.*
import org.junit.Test
import io.github.shurshick.fourpdaplus.ui.previewableImage

class VersionTest {
    @Test fun ordersVersionsNumerically() {
        assertTrue(versionOrder("0.19.0-dev")!! > versionOrder("0.9.9")!!)
        assertTrue(versionOrder("0.19.0")!! > versionOrder("0.19.0-dev")!!)
        assertTrue(versionOrder("1.0.0")!! > versionOrder("0.99.99")!!)
        assertNull(versionOrder("1.2.3/other"))
        assertNull(versionOrder("not-a-version"))
    }

    @Test fun imageViewerOnlyHandlesSiteImages() {
        assertTrue(previewableImage("https://4pda.to/s/a.jpg"))
        assertTrue(previewableImage("https://s.4pda.to/a.PNG?size=200"))
        assertFalse(previewableImage("https://other.invalid/photo.jpg"))
        assertFalse(previewableImage("http://4pda.to/file.jpg"))
        assertFalse(previewableImage("https://4pda.to/forum/dl/post/12/test.zip"))
    }
}
