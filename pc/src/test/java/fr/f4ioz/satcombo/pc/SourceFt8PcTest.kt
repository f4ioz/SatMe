/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.SourceFt8
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * FT8/FT4's own source without any card or receiver: the common input fed by hand, the receiver's sound handed as the dongle
 * would, the rig's card opened by a fake that only counts. Nothing is ever opened, keyed or retuned.
 */
class SourceFt8PcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-ft8src-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private val CODEC = "CODEC [plughw:2,0]"
    private var t = 1_800_000_000_000L

    /** The rig's card « opened »: its listener kept, its openings and closings counted. */
    private class FausseCarte {
        var ouvertures = ArrayList<String>(); var fermetures = 0
        var recoit: ((ShortArray, Int, Int) -> Unit)? = null
        var refus: String? = null
        fun ouvre(nom: String, r: (ShortArray, Int, Int) -> Unit): Pair<Pair<Int, () -> Unit>?, String> {
            refus?.let { return null to it }
            ouvertures += nom; recoit = r
            return (48_000 to { fermetures++; recoit = null }) to ""
        }
    }

    private fun bloc(amplitude: Int) = ShortArray(960) { if (it % 2 == 0) amplitude.toShort() else (-amplitude).toShort() }

    private class Banc(val stockage: StockageMemoire, val son: SonPc, val ft8: Ft8Pc, val src: SourceFt8Pc, val carte: FausseCarte)

    private fun banc(stockage: StockageMemoire = StockageMemoire(), poste: String? = CODEC): Banc {
        val son = SonPc()
        val ft8 = Ft8Pc(stockage, null) { t }
        val carte = FausseCarte()
        val src = SourceFt8Pc(ft8, son, stockage, { poste }) { t }
        src.ouvre = { n, r -> carte.ouvre(n, r) }
        son.auditeurs += { pcm, n, rate -> src.deCommune(pcm, n, rate) }
        ft8.demarre("FT4")
        return Banc(stockage, son, ft8, src, carte)
    }

    /** The level FT8 heard last: each source here has its own amplitude. */
    private fun entendu(b: Banc) = Math.round(b.ft8.niveau * 32768f)

    @Test fun autoGardeLEntreeCommuneCommeAvant() {
        val b = banc()
        assertEquals(SourceFt8.AUTO, b.src.choix)
        b.son.prendPour(SdrPc.NOM_SOURCE, 48_000)
        b.src.tic()
        b.son.distribue(bloc(1000), 960, 48_000)
        assertEquals(1000, entendu(b))
        assertEquals(SourceFt8.SDR, b.ft8.sourceRx)
        // Nothing of its own opened in « Auto ».
        assertTrue(b.carte.ouvertures.isEmpty())
    }

    @Test fun sonDuPosteSurLePlutoEnQo100() {
        val b = banc()
        // The Pluto on QO-100 holds the decoders' input (SSTV, channels).
        b.son.prendPour(SdrPc.NOM_SOURCE, 48_000)
        b.src.deSdr(bloc(1000), 960, 48_000)
        b.src.choix = SourceFt8.POSTE
        assertEquals(listOf(CODEC), b.carte.ouvertures)
        assertEquals(SourceFt8.Voie.POSTE_PROPRE, b.src.decision.voie)
        // The rig's card feeds FT8; the receiver's sound (common or straight) no longer does.
        b.carte.recoit!!(bloc(2000), 960, 48_000)
        assertEquals(2000, entendu(b))
        b.son.distribue(bloc(1000), 960, 48_000); b.src.deSdr(bloc(1000), 960, 48_000)
        assertEquals(2000, entendu(b))
        // The common input is left on the receiver: nothing retuned, nothing taken from QO-100.
        assertEquals(SdrPc.NOM_SOURCE, b.son.etat.value.appareil); assertTrue(b.son.etat.value.actif)
        assertEquals(SourceFt8.POSTE, b.ft8.sourceRx)
        val j = b.src.json()
        assertEquals("poste", j.getString("choix")); assertEquals("poste", j.getString("joue")); assertTrue(j.getBoolean("propre"))
        assertEquals(CODEC, j.getString("nom")); assertTrue(j.getDouble("niveau") > 0.0); assertEquals("", j.getString("message"))
        // FT8 stopped: the card let go.
        b.ft8.arrete(); b.src.tic()
        assertEquals(1, b.carte.fermetures); assertNull(b.src.carteTenue)
    }

    @Test fun sdrPrendLeRecepteurMemeQuandLEntreeEstLaCarte() {
        val b = banc()
        b.src.choix = SourceFt8.SDR
        b.src.deSdr(bloc(1000), 960, 48_000)
        b.src.tic()
        b.src.deSdr(bloc(1500), 960, 48_000)
        assertEquals(1500, entendu(b))
        b.son.distribue(bloc(3000), 960, 48_000)
        assertEquals(1500, entendu(b))
        assertTrue(b.carte.ouvertures.isEmpty())
    }

    @Test fun uneSourceAbsenteEstDiteSansBasculer() {
        // SDR chosen, the receiver silent: said, with the SDR tab as the gesture; the card's sound is not taken instead.
        val b = banc()
        b.son.prendPour(SdrPc.NOM_SOURCE, 48_000)
        b.src.choix = SourceFt8.SDR
        assertEquals(SourceFt8.Voie.AUCUNE, b.src.decision.voie)
        assertEquals(SourceFt8.GESTE_SDR, b.src.json().getString("geste"))
        b.son.distribue(bloc(3000), 960, 48_000)
        assertEquals(0, entendu(b))
        // The rig's card unknown: Réglages › Son du poste.
        val c = banc(poste = null)
        c.src.choix = SourceFt8.POSTE
        assertEquals(SourceFt8.Voie.AUCUNE, c.src.decision.voie)
        assertTrue(c.src.decision.message, c.src.decision.message.contains("Réglages › Son du poste"))
        assertEquals(SourceFt8.GESTE_SON_POSTE, c.src.json().getString("geste"))
        // The card refuses (unplugged, held): why, and tried again a little later.
        val d = banc()
        d.carte.refus = "carte son introuvable : $CODEC"
        d.src.choix = SourceFt8.POSTE
        assertTrue(d.src.decision.message, d.src.decision.message.contains("introuvable"))
        d.carte.refus = null
        t += 2_000; d.src.tic()
        assertEquals(SourceFt8.Voie.AUCUNE, d.src.decision.voie)
        t += SourceFt8Pc.ESSAI_MS; d.src.tic(); d.src.tic()
        assertEquals(SourceFt8.Voie.POSTE_PROPRE, d.src.decision.voie); assertEquals(listOf(CODEC), d.carte.ouvertures)
    }

    @Test fun laCarteDuPosteMuetteEstLacheeEtDite() {
        val b = banc()
        b.son.prendPour(SdrPc.NOM_SOURCE, 48_000)
        b.src.choix = SourceFt8.POSTE
        t += SourceFt8Pc.MUET_MS + 1; b.src.tic()
        assertEquals(1, b.carte.fermetures)
        assertEquals(SourceFt8.Voie.AUCUNE, b.src.decision.voie)
        assertTrue(b.src.decision.message, b.src.decision.message.contains("ne donne plus de son"))
    }

    @Test fun lEntreeCommuneQuiOuvreLaCarteLaReprend() {
        val b = banc()
        b.son.prendPour(SdrPc.NOM_SOURCE, 48_000)
        b.src.choix = SourceFt8.POSTE
        assertEquals(CODEC, b.src.carteTenue)
        // The decoders' input about to open the rig's card (the SDR stopped, « Connecter »): FT8 lets go first.
        for (a in b.son.avantOuverture) a(CODEC, true)
        assertNull(b.src.carteTenue); assertEquals(1, b.carte.fermetures)
        // « Libérer la carte son »: not taken again until connected.
        b.src.libere()
        assertEquals(SourceFt8.Voie.AUCUNE, b.src.decision.voie)
        assertTrue(b.src.decision.message.contains("Connecter"))
        assertEquals(1, b.carte.ouvertures.size)
    }

    @Test fun leChoixEstGardeEtLeCalageParChaine() {
        val st = StockageMemoire()
        val b = banc(st)
        b.son.prendPour(SdrPc.NOM_SOURCE, 48_000)
        b.src.tic()
        assertEquals(SourceFt8.SDR, b.ft8.sourceRx)
        b.ft8.calageMs = 300L
        b.src.choix = SourceFt8.POSTE
        assertEquals(SourceFt8.POSTE, b.ft8.sourceRx)
        // The rig's chain has its own lateness, the receiver's is kept for when it comes back.
        assertEquals(0L, b.ft8.calageMs)
        b.ft8.calageMs = -120L
        assertTrue(b.ft8.sourceDepuisMs > 0L)
        b.src.choix = SourceFt8.AUTO; b.src.tic()
        assertEquals(SourceFt8.SDR, b.ft8.sourceRx); assertEquals(300L, b.ft8.calageMs)
        // Kept with the settings.
        b.src.choix = SourceFt8.POSTE
        assertEquals(SourceFt8.POSTE, banc(st).src.choix)
        assertEquals(SourceFt8.AUTO, banc().src.choix)
    }

    @Test fun laSstvGardeQo100PendantLeFt8DuPoste() {
        val st = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee)
        val son = SonPc()
        val s = SonStation(son, st, File(dossier, "enregistrements"), File(dossier, "sstv")) { t }
        val carte = FausseCarte()
        s.sourceFt8.ouvre = { n, r -> carte.ouvre(n, r) }
        s.sourceFt8.cartePoste = { CODEC }
        val sstvSource = s.sstv.source
        s.ft8.demarre("FT4")
        // The Pluto on QO-100 feeds the common input and the SSTV.
        son.prendPour(SdrPc.NOM_SOURCE, 48_000)
        s.sourceFt8.deSdr(bloc(1000), 960, 48_000)
        s.sourceFt8.choix = SourceFt8.POSTE
        s.sstv.ecouteSdr(bloc(1000), 960, 48_000)
        son.distribue(bloc(1000), 960, 48_000)
        assertEquals(SstvPc.SDR, s.sstv.sourceActive)
        // FT8 on the rig's card, the SSTV still on the receiver, its setting untouched, the common input still the receiver.
        carte.recoit!!(bloc(2000), 960, 48_000)
        assertEquals(2000, Math.round(s.ft8.niveau * 32768f))
        assertEquals(SstvPc.SDR, s.sstv.sourceActive); assertEquals(sstvSource, s.sstv.source)
        assertEquals(SdrPc.NOM_SOURCE, son.etat.value.appareil)
        assertFalse(st.qo100.etat.value.auPoste)
        s.sourceFt8.arrete()
        assertEquals(1, carte.fermetures)
    }
}
