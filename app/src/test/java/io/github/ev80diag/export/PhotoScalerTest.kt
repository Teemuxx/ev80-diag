package io.github.ev80diag.export

import io.github.ev80diag.ui.components.PhotoCapture
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoScalerTest {
    @Test fun landscape_largerThanLimit() = assertEquals(1600 to 1200, PhotoScaler.targetSize(4000, 3000))

    @Test fun small_keptAsIs() = assertEquals(1200 to 1600, PhotoScaler.targetSize(1200, 1600))

    @Test fun portrait_largerThanLimit() = assertEquals(1200 to 1600, PhotoScaler.targetSize(3000, 4000))

    @Test fun cancelledCapture_noPhotoPath() {
        val f = Files.createTempFile("photo", ".jpg").toFile().apply { writeBytes(byteArrayOf(1)) }
        assertNull(PhotoCapture.decide(false, f))
    }

    @Test fun emptyOrMissingFile_noPhotoPath() {
        val empty = Files.createTempFile("photo", ".jpg").toFile()
        assertNull(PhotoCapture.decide(true, empty))
        assertNull(PhotoCapture.decide(true, File(empty.parentFile, "does-not-exist.jpg")))
    }

    @Test fun goodCapture_keepsTheFile() {
        val f = Files.createTempFile("photo", ".jpg").toFile().apply { writeBytes(byteArrayOf(1, 2)) }
        assertEquals(f, PhotoCapture.decide(true, f))
    }
}
