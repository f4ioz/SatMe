package fr.f4ioz.satcombo.pc

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class LectureImagePcTest {
    private fun png(w: Int, h: Int) = ByteArrayOutputStream().also { o ->
        ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { it.graphics.apply { color = java.awt.Color.RED; fillRect(0, 0, w, h) } }, "png", o)
    }.toByteArray()

    @Test fun un_png_se_lit_comme_avant_et_le_n_importe_quoi_donne_null() {
        assertEquals(40, LectureImagePc.lis(png(40, 20))!!.width)
        assertNull(LectureImagePc.lis(ByteArray(50) { 7 })); assertNull(LectureImagePc.lis(null as ByteArray?))
    }

    @Test fun un_webp_se_lit_par_ffmpeg() {
        val ff = RenduPc.ffmpeg(); assumeTrue("ffmpeg absent", ff != null)
        val d = java.nio.file.Files.createTempDirectory("webp").toFile()
        try {
            java.io.File(d, "a.png").writeBytes(png(64, 32))
            val ok = ProcessBuilder(ff, "-v", "error", "-y", "-i", java.io.File(d, "a.png").path, java.io.File(d, "a.webp").path).start().waitFor() == 0
            assumeTrue("ffmpeg sans WebP", ok)
            val b = java.io.File(d, "a.webp").readBytes()
            assertTrue(LectureImagePc.estWebp(b))
            val i = LectureImagePc.lis(b)!!; assertEquals(64, i.width); assertEquals(32, i.height)
            assertEquals(64, LectureImagePc.lis(java.io.File(d, "a.webp"))!!.width)
        } finally { d.deleteRecursively() }
    }
}
