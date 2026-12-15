package fr.f4ioz.satcombo.pc

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Lot « carteoccupee » (07/12/2026): a card held by another program is told as such, never as « n'accepte ni 48 ni 44,1 kHz ».
 * A made-up /proc in a temporary folder: no card is opened.
 */
class CarteOccupeeTest {
    private val racine = Files.createTempDirectory("satme-occupee").toFile()
    @After fun fin() { racine.deleteRecursively() }

    private fun hw(carte: Int, contenu: String) {
        val f = File(racine, "proc/asound/card$carte/pcm0c/sub0/hw_params"); f.parentFile.mkdirs(); f.writeText(contenu)
    }
    private fun processus(pid: Long, cmdline: String, comm: String, carte: Int?) {
        val d = File(racine, "proc/$pid"); File(d, "fd").mkdirs()
        File(d, "cmdline").writeText(cmdline.replace(' ', '\u0000')); File(d, "comm").writeText(comm + "\n")
        if (carte != null) Files.createSymbolicLink(File(d, "fd/7").toPath(), java.nio.file.Paths.get("/dev/snd/pcmC${carte}D0c"))
        Files.createSymbolicLink(File(d, "fd/3").toPath(), java.nio.file.Paths.get("/dev/null"))
    }

    @Test fun carte_libre_n_est_pas_occupee() {
        hw(2, "closed")
        assertFalse(CarteOccupee.ouverte(racine, "CODEC [plughw:2,0]"))
        assertNull(CarteOccupee.diagnostic(racine, "CODEC [plughw:2,0]", emptyList(), moi = 1L))
    }

    @Test fun carte_tenue_par_tellusme_est_nommee() {
        hw(2, "access: MMAP_INTERLEAVED\nformat: S16_LE\nrate: 48000 (48000/1)")
        processus(4242, "java -jar tellus.jar --port 8093", "java", 2)
        processus(4300, "firefox", "firefox", null)
        val t = CarteOccupee.detenteurs(racine, "CODEC [plughw:2,0]", moi = 1L)
        assertEquals(listOf(CarteOccupee.Tenue(4242, "TellusMe")), t)
        val m = CarteOccupee.diagnostic(racine, "CODEC [plughw:2,0]", emptyList(), moi = 1L)!!
        assertEquals("carte « CODEC » occupée par un autre logiciel (TellusMe, processus 4242)", m)
        assertFalse(m, m.contains("kHz"))
    }

    @Test fun carte_ouverte_sans_detenteur_lisible_reste_occupee_avec_l_indice() {
        hw(2, "access: RW_INTERLEAVED")
        val m = CarteOccupee.diagnostic(racine, "CODEC [plughw:2,0]", emptyList(), moi = 1L)!!
        assertEquals("carte « CODEC » occupée par un autre logiciel (TellusMe ?)", m)
    }

    @Test fun les_mots_de_java_suffisent() {
        hw(2, "closed")
        val m = CarteOccupee.diagnostic(racine, "CODEC [plughw:2,0]", listOf(javax.sound.sampled.LineUnavailableException("Device or resource busy")), moi = 1L)
        assertTrue(CarteOccupee.estOccupee(m))
        // Another refusal is not « busy ».
        assertNull(CarteOccupee.diagnostic(racine, "CODEC [plughw:2,0]", listOf(javax.sound.sampled.LineUnavailableException("autre chose")), moi = 1L))
    }

    private fun pere(pid: Long, ppid: Long, comm: String) {
        File(racine, "proc/$pid/stat").writeText("$pid ($comm) S $ppid $pid $pid 0 -1 4194560")
    }

    @Test fun l_arecord_de_ce_programme_est_ce_programme() {
        // Lot « carteresiste »: the last resort reads the card by an arecord child; still « this program », never « another software ».
        hw(2, "access: RW_INTERLEAVED")
        processus(55, "java satme-pc", "java", null)
        processus(77, "arecord -q -D plughw:2,0", "arecord", 2); pere(77, 55, "arecord")
        assertNull(CarteOccupee.diagnostic(racine, "CODEC [plughw:2,0]", emptyList(), moi = 55L))
    }

    @Test fun l_arecord_d_un_autre_porte_le_nom_de_son_pere() {
        hw(2, "access: RW_INTERLEAVED")
        processus(4242, "java -jar tellus.jar --port 8093", "java", null)
        processus(4250, "arecord -q -D plughw:2,0", "arecord", 2); pere(4250, 4242, "arecord")
        assertEquals("carte « CODEC » occupée par un autre logiciel (TellusMe, processus 4250)",
            CarteOccupee.diagnostic(racine, "CODEC [plughw:2,0]", emptyList(), moi = 1L))
    }

    @Test fun la_carte_tenue_par_soi_meme_n_est_pas_un_autre_logiciel() {
        hw(2, "access: RW_INTERLEAVED")
        processus(55, "java satme-pc", "java", 2)
        assertNull(CarteOccupee.diagnostic(racine, "CODEC [plughw:2,0]", emptyList(), moi = 55L))
    }
}
