/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.audio

import fr.f4ioz.satcombo.audio.SortieSon.Carte
import fr.f4ioz.satcombo.audio.SortieSon.Format
import fr.f4ioz.satcombo.audio.SortieSon.Mixer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The sound to the rig on Windows (one mixer per way) and on Linux (one name for both), from made-up mixer lists. */
class SortieSonTest {
    private val MONO = Format(-1, 1)
    private val STEREO = Format(-1, 2)
    /** What Java's DirectSound playback mixers announce: any rate, 8 and 16 bits, mono and stereo. */
    private val directSound = listOf(Format(-1, 1, 8, false), Format(-1, 2, 8, false), MONO, STEREO)

    /** A French Windows with an IC-9700 plugged: its USB codec is « Haut-parleurs (…) » to play and « Microphone (…) » to record. */
    private fun windows(codec: List<Format> = listOf(STEREO)) = listOf(
        Mixer("Port Haut-parleurs (Realtek(R) Audio)"),
        Mixer("Port Haut-parleurs (USB Audio CODEC)"),
        Mixer("Port Microphone (USB Audio CODEC)"),
        Mixer("Primary Sound Driver", "Direct Audio Device: DirectSound Playback", directSound),
        Mixer("Haut-parleurs (Realtek(R) Audio)", "Direct Audio Device: DirectSound Playback", directSound),
        Mixer("Haut-parleurs (USB Audio CODEC)", "Direct Audio Device: DirectSound Playback", codec),
        Mixer("Primary Sound Capture Driver", "Direct Audio Device: DirectSound Capture", entree = true),
        Mixer("Microphone (USB Audio CODEC)", "Direct Audio Device: DirectSound Capture", entree = true),
    )

    private val linux = listOf(
        Mixer("default [default]", "Direct Audio Device: Default Audio Device", listOf(MONO, STEREO, MONO.copy(grosBoutiste = true)), entree = true),
        Mixer("PCH [plughw:0,0]", "Direct Audio Device: HDA Intel PCH", listOf(MONO, STEREO), entree = true),
        Mixer("CODEC [plughw:2,0]", "Direct Audio Device: USB Audio CODEC", listOf(MONO, STEREO), entree = true),
        Mixer("Port CODEC [hw:2]"),
    )

    /** Java Sound as it answers: a line only for a format the mixer announces, else its « Line unsupported ». */
    private fun java(mixers: List<Mixer>): (String, Format) -> String = { nom, f ->
        val m = mixers.first { it.nom == nom }
        if (m.sorties.none { it.canaux == f.canaux && it.bits == f.bits && it.signe == f.signe && it.grosBoutiste == f.grosBoutiste && (it.taux <= 0 || it.taux == f.taux) })
            throw IllegalArgumentException("Line unsupported: interface SourceDataLine supporting format PCM_SIGNED ${f.taux}.0 Hz, 16 bit, " +
                (if (f.canaux == 1) "mono, 2" else "stereo, 4") + " bytes/frame, little-endian")
        "$nom@${f.taux}x${f.canaux}"
    }

    // ---------------------------------------------------------------- the defect, as it was

    /** Until 2026.12.5: the card set (the capture one on Windows) asked for mono 48 kHz as it is — the operator's message. */
    @Test fun avant_la_carte_de_reception_de_windows_refuse_la_ligne_de_sortie() {
        val w = windows()
        try {
            java(w)("Microphone (USB Audio CODEC)", Format(48_000, 1))
            fail("la carte d'entrée aurait dû refuser")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.startsWith("Line unsupported: interface SourceDataLine supporting format PCM_SIGNED 48000.0 Hz, 16 bit, mono"))
        }
        // And a stereo-only output asked for mono refuses the same way.
        try { java(w)("Haut-parleurs (USB Audio CODEC)", Format(48_000, 1)); fail("mono refusé attendu") } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("Line unsupported"))
        }
    }

    // ---------------------------------------------------------------- the same, repaired

    @Test fun windows_la_sortie_de_la_meme_carte_est_trouvee_et_ouverte_en_stereo() {
        val w = windows()
        val o = SortieSon.ouvre("Microphone (USB Audio CODEC)", 48_000, { w.filter { it.nom == "Microphone (USB Audio CODEC)" } }, { w }, java(w))
        assertEquals("Haut-parleurs (USB Audio CODEC)", o.nom)
        assertEquals("Microphone (USB Audio CODEC)", o.dApres)
        assertEquals(Format(48_000, 2), o.format)
        assertEquals("Haut-parleurs (USB Audio CODEC)@48000x2", o.ligne)
    }

    @Test fun windows_mono_quand_la_sortie_l_offre() {
        val w = windows(directSound)
        val o = SortieSon.ouvre("Microphone (USB Audio CODEC)", 48_000, { emptyList() }, { w }, java(w))
        assertEquals(Format(48_000, 1), o.format)
    }

    /** The label before the parentheses follows Windows's language; only the device's name is compared. */
    @Test fun windows_dans_une_autre_langue_et_avec_un_numero() {
        val en = listOf(Mixer("Speakers (USB Audio CODEC)", sorties = listOf(STEREO)), Mixer("Microphone (USB Audio CODEC)", entree = true),
            Mixer("Speakers (Realtek(R) Audio)", sorties = directSound))
        assertEquals(Carte.Trouvee("Speakers (USB Audio CODEC)", "Microphone (USB Audio CODEC)"), SortieSon.carte("Microphone (USB Audio CODEC)", en))
        val de = listOf(Mixer("Lautsprecher (2- USB Audio CODEC)", sorties = listOf(STEREO)), Mixer("Mikrofon (USB Audio CODEC)", entree = true))
        assertEquals("Lautsprecher (2- USB Audio CODEC)", (SortieSon.carte("Mikrofon (USB Audio CODEC)", de) as Carte.Trouvee).nom)
        // The « Port » mixer of the card (volume only) leads to its output too.
        assertEquals("Haut-parleurs (USB Audio CODEC)", (SortieSon.carte("Port Microphone (USB Audio CODEC)", windows()) as Carte.Trouvee).nom)
        assertEquals("USB Audio CODEC", SortieSon.appareil("Microphone (USB Audio CODEC)"))
        assertEquals("Realtek(R) Audio", SortieSon.appareil("Haut-parleurs (Realtek(R) Audio)"))
        assertEquals(null, SortieSon.appareil("CODEC [plughw:2,0]"))
    }

    @Test fun windows_la_sortie_choisie_elle_meme_est_prise_telle_quelle() {
        assertEquals(Carte.Trouvee("Haut-parleurs (USB Audio CODEC)"), SortieSon.carte("Haut-parleurs (USB Audio CODEC)", windows()))
    }

    @Test fun deux_postes_identiques_il_faut_choisir() {
        val w = listOf(Mixer("Haut-parleurs (USB Audio CODEC)", sorties = listOf(STEREO)), Mixer("Haut-parleurs (2- USB Audio CODEC)", sorties = listOf(STEREO)),
            Mixer("Microphone (3- USB Audio CODEC)", entree = true))
        val c = SortieSon.carte("Microphone (3- USB Audio CODEC)", w) as Carte.Refusee
        assertTrue(c.message, c.message.contains("plusieurs sorties") && c.message.contains("« Haut-parleurs (2- USB Audio CODEC) »") && c.message.contains("Son du poste"))
        assertEquals(2, c.proposees.size)
        // The same number on both sides: that one, without asking.
        val w2 = w + Mixer("Microphone (2- USB Audio CODEC)", entree = true)
        assertEquals("Haut-parleurs (2- USB Audio CODEC)", (SortieSon.carte("Microphone (2- USB Audio CODEC)", w2) as Carte.Trouvee).nom)
    }

    @Test fun une_entree_sans_sortie_est_dite_en_clair() {
        val w = windows().filter { it.nom != "Haut-parleurs (USB Audio CODEC)" }
        val c = SortieSon.carte("Microphone (USB Audio CODEC)", w) as Carte.Refusee
        assertTrue(c.message, c.message.startsWith("la carte « Microphone (USB Audio CODEC) » est une entrée"))
        assertTrue(c.message, c.message.contains("« Haut-parleurs (Realtek(R) Audio) »") && c.message.contains("Réglages › Poste › Son du poste"))
        assertFalse(c.message, c.message.contains("Line unsupported") || c.message.contains("Primary"))
        try { SortieSon.ouvre("Microphone (USB Audio CODEC)", 48_000, { w }, { w }, java(w)); fail() } catch (e: SortieSon.Refus) { assertEquals(c.message, e.message) }
        val absente = SortieSon.carte("Casque (Jabra)", w) as Carte.Refusee
        assertTrue(absente.message.contains("introuvable"))
    }

    // ---------------------------------------------------------------- Linux: nothing changes

    @Test fun linux_la_carte_sert_aux_deux_sens_en_mono_48_kHz_comme_avant() {
        val o = SortieSon.ouvre("CODEC [plughw:2,0]", 48_000, { linux.filter { it.nom == "CODEC [plughw:2,0]" } }, { fail("liste complète inutile"); linux }, java(linux))
        assertEquals("CODEC [plughw:2,0]", o.nom)
        assertEquals("", o.dApres)
        assertEquals(Format(48_000, 1), o.format)
        assertEquals(Format(48_000, 1), SortieSon.ouvre("default [default]", 48_000, { linux }, { linux }, java(linux)).format)
    }

    /** A card read while held shows no format: tried blind in the usual formats, the system's own refusal kept (« busy »). */
    @Test fun linux_formats_inconnus_essayes_a_l_aveugle() {
        val l = listOf(Mixer("CODEC [plughw:2,0]", entree = true, lu = false))
        val essais = ArrayList<Format>()
        try {
            SortieSon.ouvre("CODEC [plughw:2,0]", 48_000, { l }, { l }) { _, f -> essais += f; throw IllegalStateException("Device or resource busy") }
            fail()
        } catch (e: IllegalStateException) { assertEquals("Device or resource busy", e.message) }
        assertEquals(listOf(Format(48_000, 1), Format(48_000, 2), Format(44_100, 1), Format(44_100, 2)), essais)
    }

    @Test fun linux_carte_sans_lecture_refusee_sans_appariement() {
        val l = linux + Mixer("Webcam [plughw:3,0]", entree = true)
        val c = SortieSon.carte("Webcam [plughw:3,0]", l) as Carte.Refusee
        assertTrue(c.message, c.message.contains("est une entrée") && c.message.contains("« CODEC [plughw:2,0] »"))
    }

    // ---------------------------------------------------------------- formats

    @Test fun cascade_des_formats() {
        assertEquals(listOf(Format(48_000, 1), Format(48_000, 2), Format(44_100, 1), Format(44_100, 2)), SortieSon.formats(listOf(MONO, STEREO)))
        assertEquals(listOf(Format(48_000, 2), Format(44_100, 2)), SortieSon.formats(listOf(STEREO, STEREO.copy(bits = 8, signe = false))))
        // Fixed rates only: 44.1 kHz stereo, then what the card has.
        assertEquals(listOf(Format(44_100, 2), Format(32_000, 2), Format(96_000, 2)),
            SortieSon.formats(listOf(Format(44_100, 2), Format(32_000, 2), Format(96_000, 2), Format(4_000, 2))))
        assertEquals(listOf(Format(16_000, 1)), SortieSon.formats(listOf(Format(16_000, 1))))
        // Nothing of ours (big-endian, 24 bits, 6 channels): no format, said by [ouvre].
        val rien = listOf(Format(48_000, 2, 24), Format(48_000, 2, grosBoutiste = true), Format(48_000, 6))
        assertEquals(emptyList<Format>(), SortieSon.formats(rien))
        val m = listOf(Mixer("Sortie (X)", sorties = rien))
        try { SortieSon.ouvre("Sortie (X)", 48_000, { m }, { m }) { _, _ -> "" }; fail() } catch (e: SortieSon.Refus) {
            assertTrue(e.message, e.message!!.contains("n'offre aucune sortie en 16 bits") && e.message!!.contains("48 kHz 24 bits stéréo"))
        }
    }

    /** A format announced but refused when opened: the next one. */
    @Test fun format_annonce_mais_refuse_le_suivant_est_essaye() {
        val m = listOf(Mixer("Haut-parleurs (X)", sorties = listOf(MONO, STEREO)))
        val o = SortieSon.ouvre("Haut-parleurs (X)", 48_000, { m }, { m }) { _, f -> if (f.canaux == 1) throw IllegalArgumentException("Line unsupported") else "ok" }
        assertEquals(Format(48_000, 2), o.format)
    }

    /** A caller that writes mono itself (TellusMe): the card is found, the format never changed under it. */
    @Test fun mono_seul_la_carte_est_trouvee_le_format_n_est_pas_negocie() {
        val w = windows(directSound)
        val o = SortieSon.ouvre("Microphone (USB Audio CODEC)", 48_000, { emptyList() }, { w }, monoSeul = true, essaie = java(w))
        assertEquals("Haut-parleurs (USB Audio CODEC)", o.nom); assertEquals(Format(48_000, 1), o.format)
        val st = windows()
        try { SortieSon.ouvre("Microphone (USB Audio CODEC)", 48_000, { emptyList() }, { st }, monoSeul = true, essaie = java(st)); fail() }
        catch (e: IllegalArgumentException) { assertTrue(e.message!!.contains("Line unsupported")) }
    }

    @Test fun diagnostic_lisible() {
        val d = SortieSon.diagnostic(windows(), "Microphone (USB Audio CODEC)", "Windows 11, Java 21")
        assertTrue(d, d.contains("Carte d'émission réglée : « Microphone (USB Audio CODEC) »"))
        assertTrue(d, d.contains("→ sortie ouverte : « Haut-parleurs (USB Audio CODEC) » (trouvée d'après « Microphone (USB Audio CODEC) ») ; formats essayés : 48 kHz 16 bits stéréo, 44,1 kHz 16 bits stéréo"))
        assertTrue(d, d.contains("- « Microphone (USB Audio CODEC) » : entrée seule"))
        assertTrue(d, d.contains("- « Port Haut-parleurs (USB Audio CODEC) » : ni entrée ni sortie (réglage de volume)"))
        assertTrue(d, d.contains("- « Haut-parleurs (USB Audio CODEC) » : sortie : toute fréquence 16 bits stéréo"))
        assertEquals(listOf("Haut-parleurs (Realtek(R) Audio)", "Haut-parleurs (USB Audio CODEC)"), SortieSon.sortiesProposees(windows()))
    }
}
