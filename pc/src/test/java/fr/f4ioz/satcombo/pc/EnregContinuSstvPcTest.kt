/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.audio.BilanEnregistrement
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.sstv.SstvEncoder
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * « Toujours enregistrer le son pendant le décodage SSTV »: the sound the decoder hears kept as a recording, started
 * and stopped with it, never doubled with a pass's recording, cut in slices, bounded by its purge; the zones with the
 * pulses of a picture and none decoded found in it, and decoded again.
 */
class EnregContinuSstvPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-enregcontinu-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private val rate = 44_100
    private val debut = 1_793_000_000_000L
    private var t = debut

    private fun station() = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee, { t })

    private fun sonStation(): Pair<SonStation, SonPc> {
        val son = SonPc().apply { horloge = { t } }
        return SonStation(son, station(), File(dossier, "enregistrements"), File(dossier, "sstv"), { t }) to son
    }

    private fun bruit(secondes: Int, graine: Int = 3): ShortArray { val r = Random(graine); return ShortArray(secondes * rate) { r.nextInt(-300, 300).toShort() } }

    /** Hands [pcm] out as the card does, the made-up clock moving with it. */
    private fun verse(son: SonPc, pcm: ShortArray) {
        var i = 0
        val b = ShortArray(2048)
        while (i < pcm.size) {
            val n = minOf(b.size, pcm.size - i)
            System.arraycopy(pcm, i, b, 0, n)
            son.distribue(b, n, rate)
            i += n
            t += n * 1000L / rate
        }
    }

    private fun wavs(s: SonStation) = s.enregistrements().filter { it.name.endsWith(".wav") }

    @Test
    fun l_enregistrement_demarre_et_s_arrete_avec_le_decodeur() {
        val (s, son) = sonStation()
        verse(son, bruit(4))
        assertTrue(s.continuNom.startsWith("SatMe_"))
        val f = wavs(s).single()
        assertEquals(f.name, s.continuNom)
        // Its name is in the list of what this function made.
        assertTrue(f.name in fr.f4ioz.satcombo.sstv.EnregContinu.lit(s.fichierContinu.readText()))
        // At the card's half rate, as a pass's recording, and as long as what was heard.
        val (r, ms) = BilanEnregistrement.dureeWav(f)!!
        assertEquals(rate / 2, r)
        assertTrue("ms=$ms", Math.abs(ms - 4_000L) <= 100L)
        // The decoder switched off: nothing more is written, the file is closed with its sidecar.
        s.sstvActif = false
        verse(son, bruit(3))
        t += 10_000L; s.tic()
        assertEquals("", s.continuNom)
        assertEquals(1, wavs(s).size)
        assertEquals(ms, BilanEnregistrement.dureeWav(f)!!.second)
        assertTrue(BilanEnregistrement.fichierTemps(f).isFile)
        // Silence for 5 s (nothing arrives): closed too, a new file at the next blocks.
        s.sstvActif = true
        verse(son, bruit(1))
        assertTrue(s.continuNom.isNotEmpty())
        t += 6_000L; s.tic()
        assertEquals("", s.continuNom)
        verse(son, bruit(1))
        assertEquals(3, wavs(s).size)
    }

    @Test
    fun la_case_decochee_n_enregistre_rien() {
        val (s, son) = sonStation()
        s.toujoursEnregistrer = { false }
        verse(son, bruit(3))
        assertTrue(wavs(s).isEmpty())
        assertEquals("", s.continuNom)
    }

    @Test
    fun une_tranche_d_une_heure_au_plus() {
        val (s, son) = sonStation()
        verse(son, bruit(2))
        val premier = s.continuNom
        t += 3_600_000L
        verse(son, bruit(2))
        assertTrue(s.continuNom != premier)
        assertEquals(2, wavs(s).size)
        assertEquals(2, fr.f4ioz.satcombo.sstv.EnregContinu.lit(s.fichierContinu.readText()).size)
    }

    @Test
    fun un_enregistrement_de_passage_sur_la_meme_carte_n_est_pas_double() {
        val rateLigne = 48_000
        val signal = ShortArray(rateLigne * 120)
        // One made-up clock for all: the card's.
        val l = LigneVirtuelle(signal, rateLigne, tamponMs = 85)
        val heure = { debut + (l.tNs - 1_000_000_000L) / 1_000_000L }
        val son = SonPc().apply { horloge = heure }
        val s = SonStation(son, StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee, heure),
            File(dossier, "enregistrements"), File(dossier, "sstv"), heure)
        val c = son.lance(l, rateLigne, "carte d'essai", nanos = l::nanos, threads = false)
        // A pass's recording first: it is the record, no second one.
        assertEquals(null, s.demarreEnregistrement())
        repeat(80) { if (c.pasLecture()) c.pasDistribution(0) }
        assertEquals("", s.continuNom)
        assertEquals(1, wavs(s).size)
        s.arreteEnregistrement()
        // Then the decoder alone: the continuous one.
        repeat(80) { if (c.pasLecture()) c.pasDistribution(0) }
        assertTrue(s.continuNom.isNotEmpty())
        val continu = s.continuNom
        assertEquals(2, wavs(s).size)
        // A pass's recording started meanwhile takes over: the continuous one is closed, the sound goes once.
        assertEquals(null, s.demarreEnregistrement())
        repeat(80) { if (c.pasLecture()) c.pasDistribution(0) }
        assertEquals("", s.continuNom)
        assertEquals(3, wavs(s).size)
        assertTrue(wavs(s).any { it.name == continu })
        s.arreteEnregistrement()
        s.arreteContinu()
    }

    // ------------------------------------------------------------------ zones and the purge

    private fun image(m: SstvMode) = IntArray(m.width * m.height) { i -> 0xFF000000.toInt() or if ((i % m.width) < m.width / 2) 0xFFFFFF else 0x2040A0 }

    /** A recording made as the recorder does, from [pcm] heard at [rate]; named from [quand]. */
    private fun ecritEnregistrement(s: SonStation, nom: String, pcm: ShortArray, rate: Int) {
        s.dossierEnregistrements.mkdirs()
        val w = EnregistreurWav(File(s.dossierEnregistrements, nom), rate) { debut }
        var i = 0
        while (i < pcm.size) { val n = minOf(8192, pcm.size - i); w.ajoute(pcm.copyOfRange(i, i + n), n); i += n }
        w.ferme()
    }

    @Test
    fun une_zone_sstv_non_decodee_est_reperee_puis_decodee_depuis_l_enregistrement() {
        val (s, _) = sonStation()
        val m = SstvMode.byName("Robot 36")!!
        // 10 s of noise, a whole picture, 5 s of noise: written as a recording, never heard live (no picture kept).
        val pcm = bruit(10) + SstvEncoder.encode(m, image(m), rate, leadMs = 400.0, trailMs = 400.0) + bruit(5, 4)
        val nom = "SatMe_QO-100_20261226_100000Z.wav"
        ecritEnregistrement(s, nom, pcm, rate)
        s.fichierContinu.writeText("# x\n$nom\n")
        assertTrue(s.images().isEmpty())
        val z = ZonesEnregPc(s)
        val f = File(s.dossierEnregistrements, nom)
        // The pulses are looked for in the background: the first answer is « not yet ».
        var zones = z.zones(f)
        val limite = System.currentTimeMillis() + 60_000L
        while (zones == null && System.currentTimeMillis() < limite) { Thread.sleep(200); zones = z.zones(f) }
        assertNotNull("repérage", zones)
        assertEquals(1, zones!!.size)
        val z0 = zones[0]
        assertTrue("$z0", z0.debutMs in 8_000L..11_500L && z0.finMs in 44_000L..52_000L && z0.tops >= 200)
        assertTrue(File(s.dossierEnregistrements, nom.removeSuffix(".wav") + ".tops").isFile)
        // « Décoder cette zone en SSTV ».
        assertEquals(null, z.decode(f, z0.debutMs, z0.finMs))
        val fin = System.currentTimeMillis() + 120_000L
        while ((s.sstv.etat.value.redecodeProgres >= 0f || s.images().isEmpty()) && System.currentTimeMillis() < fin) Thread.sleep(200)
        val image = s.images().single()
        assertEquals(SstvMeta.NOTE_ENREGISTREMENT, image.note)
        assertEquals(m.name, image.mode)
        assertEquals(nom, image.recording)
        // Its time is where the recording heard it: the start of the recording, plus where it ended.
        val debutFichier = SstvMeta.debutEnregistrement(nom)
        assertTrue("t=${image.timeMs - debutFichier}", image.timeMs - debutFichier in 40_000L..52_000L)
        // The picture clears the mark.
        assertTrue(z.zones(f)!!.isEmpty())
    }

    @Test
    fun la_purge_ne_touche_que_ses_fichiers_et_respecte_les_protections() {
        val (s, _) = sonStation()
        val st = station()
        val maintenant = debut
        val classement = ClassementSstvPc(s.sstv, st, { null }, { null }, { maintenant })
        val o = OptionsSstvPc(st, s, classement, { null }, dossier) { maintenant }
        fun fichier(nom: String, joursAvant: Int, mo: Int = 1) {
            val f = File(s.dossierEnregistrements.apply { mkdirs() }, nom)
            f.writeBytes(ByteArray(mo * 1024))
            File(s.dossierEnregistrements, nom.removeSuffix(".wav") + ".temps").writeText("x")
            f.setLastModified(maintenant - joursAvant * 86_400_000L)
        }
        val vieux = "SatMe_A_20261001_000000Z.wav"; val vieuxImage = "SatMe_B_20261001_010000Z.wav"; val vieuxGarde = "SatMe_C_20261001_020000Z.wav"
        val vieuxJournal = "SatMe_D_20261001_030000Z.wav"; val passage = "SatMe_E_20261001_040000Z.wav"; val recent = "SatMe_F_20261225_000000Z.wav"
        listOf(vieux, vieuxImage, vieuxGarde, vieuxJournal, passage).forEach { fichier(it, 60) }
        fichier(recent, 1)
        // The pass's recording (not made by this function) is not in the list.
        s.fichierContinu.writeText("# x\n$vieux\n$vieuxImage\n$vieuxGarde\n$vieuxJournal\n$recent\n")
        // A picture kept names one of them; one is marked to keep; the journal names one.
        val png = File(s.dossierSstv.apply { mkdirs() }, "SatMe_B_20261001_010500Z_Robot36.png")
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png)
        File(s.dossierSstv, SstvMeta.sidecarName(png.name)).writeText(SstvMeta.encode(SstvMeta.SstvShot(fileName = png.name, satName = "B", timeMs = debut - 50 * 86_400_000L,
            mode = "Robot 36", complete = true, recording = vieuxImage)), Charsets.UTF_8)
        fr.f4ioz.satcombo.sstv.RetentionSon.marqueGarde(File(dossier, "sstv-gardes.txt"), vieuxGarde, true)
        val rangement = fr.f4ioz.satcombo.domain.JournalPassage.Rangement(File(dossier, "journal"))
        rangement.enregistre(fr.f4ioz.satcombo.domain.JournalPassage.Entree(satName = "B", catnum = 1, debutMs = debut - 50 * 86_400_000L,
            finMs = debut - 50 * 86_400_000L + 600_000L, enregistrements = listOf(vieuxJournal)))
        val plan = o.planContinu()
        assertEquals(listOf(vieux), plan.supprimer.map { it.nom })
        assertEquals(1, o.appliqueContinu("essai"))
        val d = s.dossierEnregistrements
        assertFalse(File(d, vieux).exists()); assertFalse(File(d, vieux.removeSuffix(".wav") + ".temps").exists())
        listOf(vieuxImage, vieuxGarde, vieuxJournal, passage, recent).forEach { assertTrue(it, File(d, it).isFile) }
        assertFalse(vieux in fr.f4ioz.satcombo.sstv.EnregContinu.lit(s.fichierContinu.readText()))
        assertTrue(File(d, "retention-sons.log").readText().contains(vieux))
    }
}
