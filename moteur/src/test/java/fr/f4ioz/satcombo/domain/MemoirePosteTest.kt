package fr.f4ioz.satcombo.domain

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class MemoirePosteTest {
    private val ts = MemoirePoste.Son(entree = "Device [plughw:3,0]", sortie = "Device [plughw:3,0]")
    private val ic = MemoirePoste.Son(entree = "CODEC [plughw:2,0]", liaison = "USB", sonFi = true, fiTransport = "usb", fiCarte = "CODEC [plughw:2,0]")

    @Test fun enregistre_et_relit_par_poste() {
        var m: String? = null
        m = MemoirePoste.ecrit(m, "TS2000", ts)
        m = MemoirePoste.ecrit(m, "IC9700", ic)
        assertEquals(ts, MemoirePoste.lit(m, "TS2000"))
        assertEquals(ic, MemoirePoste.lit(m, "IC9700"))
        assertNull(MemoirePoste.lit(m, "IC705"))
        assertEquals(listOf("TS2000", "IC9700").toSet(), MemoirePoste.modeles(m).toSet())
    }

    @Test fun oublie_un_seul_poste() {
        val m = MemoirePoste.ecrit(MemoirePoste.ecrit(null, "TS2000", ts), "IC9700", ic)
        val r = MemoirePoste.oublie(m, "TS2000")
        assertNull(MemoirePoste.lit(r, "TS2000"))
        assertEquals(ic, MemoirePoste.lit(r, "IC9700"))
        assertNull(MemoirePoste.lit("pas du json", "TS2000"))
    }

    @Test fun retrouve_la_carte_quand_le_numero_a_change() {
        val r = MemoirePoste.carteActuelle("Device [plughw:3,0]", listOf("PCH [plughw:0,0]", "CODEC [plughw:2,0]", "Device [plughw:1,0]"))
        assertEquals(MemoirePoste.Carte.Trouvee("Device [plughw:1,0]"), r)
        assertEquals(MemoirePoste.Carte.Trouvee("CODEC [plughw:3,0]"),
            MemoirePoste.carteActuelle("CODEC [plughw:2,0]", listOf("CODEC [plughw:3,0]", "Device [plughw:2,0]")))
    }

    @Test fun carte_absente_on_ne_prend_pas_une_autre() {
        val r = MemoirePoste.carteActuelle("Device [plughw:3,0]", listOf("PCH [plughw:0,0]", "CODEC [plughw:2,0]"), "de sortie")
        assertTrue(r is MemoirePoste.Carte.Absente)
        assertTrue((r as MemoirePoste.Carte.Absente).message.contains("absente"))
        assertTrue(r.message.contains("Device"))
    }

    @Test fun deux_cartes_du_meme_nom_aucune_au_hasard() {
        val r = MemoirePoste.carteActuelle("CODEC [plughw:2,0]", listOf("CODEC [plughw:3,0]", "CODEC [plughw:4,0]"))
        assertTrue(r is MemoirePoste.Carte.Absente)
        // The exact name still wins.
        assertEquals(MemoirePoste.Carte.Trouvee("CODEC [plughw:4,0]"),
            MemoirePoste.carteActuelle("CODEC [plughw:4,0]", listOf("CODEC [plughw:3,0]", "CODEC [plughw:4,0]")))
    }

    @Test fun rien_de_retenu() {
        assertEquals(MemoirePoste.Carte.Aucune, MemoirePoste.carteActuelle("", listOf("CODEC [plughw:3,0]")))
        assertEquals("Device", MemoirePoste.nomCourt("Device [plughw:3,0]"))
    }
}
