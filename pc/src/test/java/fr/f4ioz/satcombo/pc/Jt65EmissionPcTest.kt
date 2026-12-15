package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** JT65 sent for EME with no rig at all: the guards, the periods, the repeats, STOP, the simulation that counts. */
class Jt65EmissionPcTest {
    // 2026-03-10 12:30:20 UTC: an even minute (12:30), twenty seconds in.
    private var t = Instant.parse("2026-03-10T12:30:20Z").toEpochMilli()
    private var decalage: Double? = null

    private fun tx(indicatif: String = "F4IOZ"): Pair<Jt65EmissionPc, ArmementSession> {
        val a = ArmementSession({ indicatif }, { t }, manuel = false)
        val e = Jt65EmissionPc(StockageMemoire(), a, null, { "F4IOZ" }, { "JN18FS" }, { 144_125_000L }, decalageHorloge = { decalage }, horloge = { t })
        return e to a
    }

    private fun avance(e: Jt65EmissionPc, ms: Long, pas: Long = 20) { var f = 0L; while (f < ms) { t += pas; f += pas; e.tic() } }

    @Test fun par_defaut_simule_et_pret_sans_armement_et_rien_ne_part_sans_indicatif() {
        val (e, _) = tx()
        assertEquals("armee", e.json().getString("etat")); assertTrue(e.simulation); assertFalse(e.json().has("mot"))
        val (v, a) = tx("")
        assertEquals("desarmee", v.json().getString("etat")); assertFalse(a.armee)
        val r = v.envoie("cq", "", "", true, 1, geste = true)
        assertNotNull(r); assertTrue(r!!, r.contains("indicatif"))
    }

    @Test fun un_clic_est_exige_meme_pret() {
        val (e, _) = tx()
        val r = e.envoie("cq", "", "", true, 1, geste = false)
        assertTrue(r!!, r.contains("clic"))
    }

    @Test fun un_indicatif_n0call_laisse_l_emission_desarmee_sans_mot_a_taper() {
        val (e, a) = tx("N0CALL"); assertFalse(a.armee); assertEquals("desarmee", e.json().getString("etat"))
    }

    @Test fun un_cq_est_programme_dans_la_prochaine_minute_paire_et_envoye_en_simulation() {
        val (e, _) = tx()
        assertNull(e.envoie("cq", "", "", true, 1, geste = true))
        val j = e.json()
        assertEquals("attente", j.getString("etat"))
        val pr = j.getJSONObject("prochain")
        // The next even minute is 12:32 (12:31 is odd, 12:30 is under way): audio at 12:32:01.
        assertEquals(Instant.parse("2026-03-10T12:32:01Z").toEpochMilli(), pr.getLong("debutMs"))
        assertEquals("CQ F4IOZ JN18", pr.getString("texte"))
        avance(e, 101_000)     // to 12:32:01: the key went down 450 ms before the audio
        assertEquals("emission", e.json().getString("etat"))
        avance(e, 50_000)
        assertEquals("armee", e.json().getString("etat"))
        assertEquals(1, e.envois)
        assertEquals("CQ F4IOZ JN18", e.json().getJSONArray("historique").getJSONObject(0).getString("texte"))
    }

    @Test fun la_periode_impaire_vise_la_minute_impaire() {
        val (e, _) = tx()
        assertNull(e.envoie("reponse", "K1JT", "", false, 1, geste = true))
        assertEquals(Instant.parse("2026-03-10T12:31:01Z").toEpochMilli(), e.json().getJSONObject("prochain").getLong("debutMs"))
        assertEquals("K1JT F4IOZ JN18", e.json().getJSONObject("prochain").getString("texte"))
    }

    @Test fun les_repetitions_se_font_toutes_les_deux_minutes_et_stop_les_coupe() {
        val (e, _) = tx()
        assertNull(e.envoie("cq", "", "", true, 3, geste = true))
        avance(e, 160_000)    // first sent
        assertEquals(1, e.envois); assertEquals(2, e.restantes)
        assertEquals("attente", e.json().getString("etat"))
        e.arrete("STOP")
        assertEquals(0, e.restantes); assertEquals("armee", e.json().getString("etat"))
    }

    @Test fun un_message_qui_ne_se_code_pas_ou_sans_correspondant_est_refuse() {
        val (e, _) = tx()
        assertNotNull(e.envoie("reponse", "", "", true, 1, true))                       // no DX call
        assertNotNull(e.envoie("libre", "", "CECI N EST PAS UN MESSAGE", true, 1, true))
        assertNull(e.envoie("rrr", "", "", true, 1, true))                               // shorthand needs no call
    }

    @Test fun une_horloge_decalee_refuse_l_emission() {
        val (e, _) = tx(); decalage = 2.4
        val r = e.envoie("cq", "", "", true, 1, true)
        assertTrue(r!!, r.contains("horloge"))
    }

    @Test fun les_repetitions_sont_bornees_a_dix() {
        val (e, _) = tx()
        assertNull(e.envoie("cq", "", "", true, 99, true)); assertEquals(10, e.restantes)
    }

    @Test fun stop_coupe_tout_et_la_voie_reelle_ne_veut_pas_de_donnees_en_simulation() {
        val (e, a) = tx(); assertNull(e.envoie("cq", "", "", true, 1, true))
        assertFalse(e.veutDonnees)
        e.arrete("STOP"); assertEquals(0, e.restantes); assertTrue(a.armee); assertEquals("armee", e.json().getString("etat"))
        // Nothing to arm again: the next click is accepted.
        assertNull(e.envoie("cq", "", "", true, 1, true))
    }

    @Test fun l_echo_part_toutes_les_six_secondes_et_previent_la_reception() {
        val (e, _) = tx()
        val departs = ArrayList<Long>(); e.auDebutEcho = { departs += it }
        assertNull(e.envoie("echo", "", "", true, 3, geste = true))
        val j = e.json()
        assertEquals("echo", j.getString("type"))
        // 12:30:20 + 4 s = 12:30:24: the next 6 s boundary after it is 12:30:30.
        assertEquals(Instant.parse("2026-03-10T12:30:30Z").toEpochMilli(), j.getJSONObject("prochain").getLong("debutMs"))
        avance(e, 30_000)
        assertEquals(3, e.envois); assertEquals(3, departs.size)
        assertEquals(6_000L, departs[1] - departs[0])
        assertEquals("armee", e.json().getString("etat"))
    }

    @Test fun les_cycles_d_echo_sont_bornes_a_vingt() {
        val (e, _) = tx()
        assertNull(e.envoie("echo", "", "", true, 99, geste = true)); assertEquals(20, e.restantes)
    }
}
