package fr.f4ioz.satcombo.pc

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
 * The memory per rig: the sound kept for the rig connected, brought back when it is chosen again, the card found by its
 * name whatever its number, and an absent card said — never another one taken. No port opened, no sound started.
 */
class MemoirePostePcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-memposte-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
    private val son = SonStation(SonPc(), st, File(dossier, "enregistrements"), File(dossier, "sstv"))
    private val tx = EmissionPostePc(st, { null })
    private var branchees = listOf("PCH [plughw:0,0]", "Device [plughw:3,0]", "CODEC [plughw:2,0]")
    private var poste: String? = "TS2000"
    private val ouvertes = mutableListOf<String>()
    // No card held by another program: the test never reads this PC's real /proc (seen 07/12: the CODEC held by SatMe-PC itself).
    private val m = MemoirePostePc(st, { son }, { tx }, { null }, { branchees }, { poste }, { so, n -> ouvertes += n; so.carte = n; null }, { null })

    @Test fun enregistre_a_la_premiere_connexion_et_a_chaque_changement() {
        son.carte = "Device [plughw:3,0]"; tx.carte = "Device [plughw:3,0]"
        m.apresConnexion()
        assertEquals("Device [plughw:3,0]", m.lit("TS2000")?.entree)
        assertEquals("Device [plughw:3,0]", m.lit("TS2000")?.sortie)
        m.carteEntree("CODEC [plughw:2,0]")
        assertEquals("CODEC [plughw:2,0]", m.lit("TS2000")?.entree)
        assertNull(m.lit("IC9700"))
    }

    @Test fun un_changement_sans_poste_reel_ne_retient_rien() {
        poste = null
        m.carteEntree("Device [plughw:3,0]"); m.apresConnexion()
        assertNull(m.lit("TS2000"))
    }

    @Test fun retrouve_les_cartes_par_leur_nom_quand_le_numero_a_change() {
        son.carte = "Device [plughw:3,0]"; tx.carte = "Device [plughw:3,0]"
        m.apresConnexion()
        poste = "IC9700"; son.carte = "CODEC [plughw:2,0]"; tx.carte = ""
        m.apresConnexion()
        // Next start: the cards have other numbers.
        branchees = listOf("PCH [plughw:0,0]", "CODEC [plughw:1,0]", "Device [plughw:2,0]")
        poste = "TS2000"
        m.apresConnexion()
        assertEquals("Device [plughw:2,0]", son.carte)
        // Opened at once, no restart needed (seen 07/12).
        assertEquals("Device [plughw:2,0]", ouvertes.last())
        assertEquals("Device [plughw:2,0]", tx.carte)
        assertEquals("", m.messages["TS2000"].orEmpty())
        poste = "IC9700"
        m.apresConnexion()
        assertEquals("CODEC [plughw:1,0]", son.carte)
        assertEquals("", tx.carte)
        // What was remembered stays as it was: the numbers are looked up, not rewritten by the restore.
        assertEquals("Device [plughw:3,0]", m.lit("TS2000")?.entree)
    }

    @Test fun carte_absente_on_le_dit_et_on_ne_prend_pas_une_autre() {
        son.carte = "Device [plughw:3,0]"; tx.carte = "Device [plughw:3,0]"
        m.apresConnexion()
        son.carte = "CODEC [plughw:2,0]"; tx.carte = "CODEC [plughw:2,0]"
        branchees = listOf("PCH [plughw:0,0]", "CODEC [plughw:2,0]")
        m.apresConnexion()
        assertEquals("CODEC [plughw:2,0]", son.carte)
        assertEquals("CODEC [plughw:2,0]", tx.carte)
        val msg = m.messages["TS2000"].orEmpty()
        assertTrue(msg, msg.contains("« Device [plughw:3,0] » absente"))
        assertTrue(m.versJson().getJSONObject("TS2000").getString("entreeAbsente").isNotBlank())
    }

    @Test fun oublier_vide_la_memoire_du_poste() {
        son.carte = "Device [plughw:3,0]"
        m.apresConnexion()
        m.oublie("TS2000")
        assertNull(m.lit("TS2000"))
        assertTrue(m.versJson().length() == 0)
    }

    @Test fun associer_un_poste_non_connecte_n_ouvre_rien() {
        poste = "IC9700"; son.carte = "CODEC [plughw:2,0]"
        val r = m.associe("TS2000", "Device [plughw:3,0]", "meme")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertTrue(!r.getBoolean("appliquee"))
        assertTrue(ouvertes.isEmpty())
        assertEquals("CODEC [plughw:2,0]", son.carte)
        assertEquals("Device [plughw:3,0]", m.lit("TS2000")?.entree)
        assertEquals("Device [plughw:3,0]", m.lit("TS2000")?.sortie)
        // « automatique » for the output, the card found by its name when the number changed.
        val r2 = m.associe("TS2000", "Device [plughw:9,0]", "auto")
        assertTrue(r2.toString(), r2.getBoolean("ok"))
        assertEquals("Device [plughw:3,0]", m.lit("TS2000")?.entree)
        assertEquals("", m.lit("TS2000")?.sortie)
    }

    @Test fun associer_le_poste_connecte_ouvre_la_carte_tout_de_suite() {
        poste = "TS2000"
        val r = m.associe("TS2000", "Device [plughw:3,0]", "CODEC [plughw:2,0]")
        assertTrue(r.toString(), r.getBoolean("ok"))
        assertTrue(r.getBoolean("appliquee"))
        assertEquals(listOf("Device [plughw:3,0]"), ouvertes)
        assertEquals("CODEC [plughw:2,0]", tx.carte)
        assertEquals("CODEC [plughw:2,0]", m.lit("TS2000")?.sortie)
    }

    @Test fun carte_inconnue_refusee_et_rien_n_est_ecrit() {
        val r = m.associe("TS2000", "Fantome [plughw:7,0]", "")
        assertTrue(!r.getBoolean("ok"))
        assertTrue(r.getString("erreur"), r.getString("erreur").contains("carte inconnue"))
        assertTrue(!m.associe("TS2000", "Device [plughw:3,0]", "Fantome").getBoolean("ok"))
        assertTrue(!m.associe("XYZ", "", "").getBoolean("ok"))
        assertNull(m.lit("TS2000")); assertTrue(ouvertes.isEmpty())
    }

    @Test fun l_association_est_reprise_a_la_connexion_suivante() {
        poste = "IC9700"
        m.associe("TS2000", "Device [plughw:3,0]", "meme")
        m.associe("IC9700", "CODEC [plughw:2,0]", "auto")
        branchees = listOf("PCH [plughw:0,0]", "CODEC [plughw:1,0]", "Device [plughw:2,0]")
        ouvertes.clear()
        poste = "TS2000"; m.apresConnexion()
        assertEquals(listOf("Device [plughw:2,0]"), ouvertes)
        assertEquals("Device [plughw:2,0]", tx.carte)
        // The implicit memory does not overwrite it: a change while connected updates it, nothing else.
        assertEquals("Device [plughw:3,0]", m.lit("TS2000")?.entree)
        assertEquals("CODEC [plughw:2,0]", m.lit("IC9700")?.entree)
    }

    // ---- lot « carteoccupee » (07/12/2026)

    private val msgOccupee = "carte « CODEC » occupée par un autre logiciel (TellusMe ?)"

    @Test fun carte_occupee_n_est_pas_declaree_absente_et_est_reprise_toute_seule_quand_elle_se_libere() {
        poste = "IC9700"
        son.carte = "CODEC [plughw:2,0]"; tx.carte = "CODEC [plughw:2,0]"
        m.apresConnexion()
        // Next connection: the card is there but another program holds it.
        var libre = false
        val essais = mutableListOf<String>()
        var t = 1_000_000L
        val m2 = MemoirePostePc(st, { son }, { tx }, { null }, { branchees }, { poste },
            { so, n -> essais += n; if (libre) { so.carte = n; null } else msgOccupee },
            { n -> if (libre) null else msgOccupee }, { t })
        branchees = listOf("PCH [plughw:0,0]", "CODEC [plughw:2,0]")
        m2.apresConnexion()
        val dit = m2.messages["IC9700"].orEmpty()
        assertTrue(dit, dit.contains("occupée par un autre logiciel"))
        assertFalse(dit, dit.contains("absente") || dit.contains("kHz"))
        assertEquals(1, essais.size)
        // Still held: nothing is tried (no noise), even after the pause.
        t += 6_000; assertFalse(m2.reessaie(t)); assertEquals(1, essais.size)
        // Freed: opened again at the next look, the message goes.
        libre = true
        t += 6_000; assertTrue(m2.reessaie(t))
        assertEquals("CODEC [plughw:2,0]", essais.last())
        assertEquals("", m2.messages["IC9700"].orEmpty())
        // And no more tries afterwards.
        t += 6_000; assertFalse(m2.reessaie(t)); assertEquals(2, essais.size)
    }

    @Test fun le_reessai_attend_la_pause_et_s_arrete_si_le_poste_change() {
        poste = "IC9700"
        son.carte = "CODEC [plughw:2,0]"; tx.carte = "CODEC [plughw:2,0]"
        m.apresConnexion()
        var t = 1_000_000L; val essais = mutableListOf<String>()
        val m2 = MemoirePostePc(st, { son }, { tx }, { null }, { branchees }, { poste }, { _, n -> essais += n; msgOccupee }, { msgOccupee }, { t })
        branchees = listOf("PCH [plughw:0,0]", "CODEC [plughw:2,0]")
        m2.apresConnexion()
        assertFalse(m2.reessaie(t + 1_000))
        poste = null
        assertFalse(m2.reessaie(t + 20_000))
        poste = "IC9700"; libreApres(m2, t + 40_000)
        assertEquals(1, essais.size)
    }

    private fun libreApres(m2: MemoirePostePc, t: Long) { assertFalse(m2.reessaie(t)) }

    @Test fun une_carte_vraiment_absente_reste_dite_absente() {
        poste = "IC9700"
        son.carte = "CODEC [plughw:2,0]"; tx.carte = "CODEC [plughw:2,0]"
        m.apresConnexion()
        branchees = listOf("PCH [plughw:0,0]")
        m.apresConnexion()
        assertTrue(m.messages["IC9700"].orEmpty().contains("absente"))
    }
}
