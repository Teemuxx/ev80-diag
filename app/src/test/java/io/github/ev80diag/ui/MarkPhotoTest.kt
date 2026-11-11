package io.github.ev80diag.ui

import io.github.ev80diag.ui.components.MarkPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review #4: Save or Cancel while a shot is still being shrunk lost the photo or left a file behind. */
class MarkPhotoTest {
    @Test fun whileShrinking_noSaveNoCancel() {
        val p = MarkPhoto().shrinking()
        assertFalse(p.canFinish)
        assertTrue(p.shrunk("/p/m_1.jpg").first.canFinish)
    }

    @Test fun retake_replacesAndDeletesTheOldOne() {
        val (a, _) = MarkPhoto().shrinking().shrunk("/p/a.jpg")
        val (b, toDelete) = a.shrinking().shrunk("/p/b.jpg")
        assertEquals("/p/b.jpg", b.path)
        assertEquals("/p/a.jpg", toDelete)
    }

    @Test fun failedShrink_keepsThePreviousPhoto() {
        val (a, _) = MarkPhoto().shrinking().shrunk("/p/a.jpg")
        val (after, toDelete) = a.shrinking().shrunk(null)
        assertEquals("/p/a.jpg", after.path); assertNull(toDelete); assertTrue(after.canFinish)
    }

    @Test fun remove_givesTheFileToDelete() {
        val (a, _) = MarkPhoto().shrinking().shrunk("/p/a.jpg")
        val (after, toDelete) = a.removed()
        assertNull(after.path); assertEquals("/p/a.jpg", toDelete)
    }
}
