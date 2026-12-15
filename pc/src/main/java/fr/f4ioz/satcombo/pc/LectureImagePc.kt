package fr.f4ioz.satcombo.pc

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Reads a picture sent to a sheet (« planche »): JPEG, PNG, GIF, BMP through Java, and WebP through ffmpeg (Java has no WebP reader),
 * converted to PNG on the way. Null when it is none, or a WebP without ffmpeg.
 */
object LectureImagePc {
    fun estWebp(b: ByteArray): Boolean =
        b.size > 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP"

    fun lis(octets: ByteArray?): BufferedImage? {
        if (octets == null) return null
        runCatching { ImageIO.read(octets.inputStream()) }.getOrNull()?.let { return it }
        return if (estWebp(octets)) webp(octets) else null
    }

    fun lis(f: File): BufferedImage? {
        runCatching { ImageIO.read(f) }.getOrNull()?.let { return it }
        return runCatching { f.readBytes() }.getOrNull()?.takeIf { estWebp(it) }?.let { webp(it) }
    }

    private fun webp(octets: ByteArray): BufferedImage? = runCatching {
        val ff = RenduPc.ffmpeg() ?: return null
        val p = ProcessBuilder(ff, "-v", "error", "-i", "pipe:0", "-frames:v", "1", "-f", "image2pipe", "-c:v", "png", "pipe:1")
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        // Fed from a thread: a big picture would fill the pipe both ways.
        val t = Thread { runCatching { p.outputStream.use { it.write(octets) } } }.also { it.isDaemon = true; it.start() }
        val png = p.inputStream.use { it.readBytes() }
        t.join(5000); p.waitFor(); p.destroy()
        if (png.isEmpty()) null else ImageIO.read(png.inputStream())
    }.getOrNull()
}
