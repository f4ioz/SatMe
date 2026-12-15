package fr.f4ioz.satcombo.pc

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files

/**
 * Lot « carteresiste » (10/12/2026): a card refused while another program held it is read again once free. No card is opened
 * here: a made-up /proc, a made-up arecord process.
 */
class MixersJavaTest {
    private val racine = Files.createTempDirectory("satme-mixers").toFile()
    @After fun fin() { racine.deleteRecursively() }

    @Test fun le_mixer_est_rebati_seulement_pour_une_carte_libre_qui_refuse_tout() {
        // Refuses everything, has a capture stream, free, never rebuilt: rebuilt.
        assertTrue(MixersJava.doitRebatir(accepte = false, capture = true, occupee = false, dernierMs = null, maintenant = 1_000L))
        // Accepts: kept.
        assertFalse(MixersJava.doitRebatir(accepte = true, capture = true, occupee = false, dernierMs = null, maintenant = 1_000L))
        // Held now: rebuilt now it would refuse everything again.
        assertFalse(MixersJava.doitRebatir(accepte = false, capture = true, occupee = true, dernierMs = null, maintenant = 1_000L))
        // Playback only (HDMI): nothing to read again.
        assertFalse(MixersJava.doitRebatir(accepte = false, capture = false, occupee = false, dernierMs = null, maintenant = 1_000L))
        // Once every 5 s at most.
        assertFalse(MixersJava.doitRebatir(false, true, false, dernierMs = 1_000L, maintenant = 1_000L + MixersJava.PAUSE_MS - 1))
        assertTrue(MixersJava.doitRebatir(false, true, false, dernierMs = 1_000L, maintenant = 1_000L + MixersJava.PAUSE_MS))
    }

    @Test fun une_carte_a_une_voie_de_capture_d_apres_proc() {
        File(racine, "proc/asound/card2/pcm0c/sub0").mkdirs()
        File(racine, "proc/asound/card1/pcm3p/sub0").mkdirs()
        assertTrue(MixersJava.aCapture(racine, "CODEC [plughw:2,0]"))
        assertFalse(MixersJava.aCapture(racine, "NVidia [plughw:1,3]"))
        // Not a card of ALSA's (the sound server's entry, a port).
        assertFalse(MixersJava.aCapture(racine, "Port CODEC [hw:2]"))
        // Linux not readable (Windows): may be tried.
        assertTrue(MixersJava.aCapture(null, "Microphone (USB Audio CODEC)"))
    }

    @Test fun oublier_un_mixer_inconnu_ne_casse_rien() {
        assertFalse(MixersJava.oublie("pas une carte [plughw:99,9]"))
    }

    @Test fun arecord_lit_la_carte_par_son_nom_alsa() {
        assertEquals(listOf("arecord", "-q", "-D", "plughw:2,0", "-f", "S16_LE", "-r", "48000", "-c", "1", "-t", "raw", "-"),
            MixersJava.commandeArecord("CODEC [plughw:2,0]", 48_000))
        assertNull(MixersJava.commandeArecord("alsa_playback.java [default]", 48_000))
    }

    private class FauxProcessus(donnees: ByteArray) : Process() {
        val sortie: InputStream = ByteArrayInputStream(donnees)
        var detruit = false
        override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
        override fun getInputStream(): InputStream = sortie
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int = 0
        override fun waitFor(timeout: Long, unit: java.util.concurrent.TimeUnit): Boolean = detruit
        override fun exitValue(): Int = 0
        override fun destroy() { detruit = true }
    }

    /** A stream that hands its bytes a few at a time, as a pipe does. */
    private class AuCompteGouttes(private val b: ByteArray) : InputStream() {
        private var i = 0
        override fun read(): Int = if (i < b.size) b[i++].toInt() and 0xFF else -1
        override fun read(d: ByteArray, off: Int, len: Int): Int {
            if (i >= b.size) return -1
            val k = minOf(3, len, b.size - i); System.arraycopy(b, i, d, off, k); i += k; return k
        }
    }

    @Test fun la_ligne_arecord_rend_des_blocs_entiers_puis_la_fin() {
        val donnees = ByteArray(10) { it.toByte() }
        val p = FauxProcessus(donnees)
        val l = LigneArecord(p, AuCompteGouttes(donnees))
        val b = ByteArray(8)
        assertEquals(8, l.lit(b, 0, 8))
        assertArrayEquals(ByteArray(8) { it.toByte() }, b)
        // The rest, then the end.
        assertEquals(2, l.lit(b, 0, 8))
        assertEquals(-1, l.lit(b, 0, 8))
        // No buffer figure from a pipe: holes are never guessed from it.
        assertEquals(-1, l.enAttente())
        l.ferme()
        assertTrue(p.detruit)
    }
}
