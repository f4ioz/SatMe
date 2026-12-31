/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The SSTV cockpit's pure parts: the composition, the reply, the rig's rules, the FSK id, the return check. */
class CockpitSstvTest {

    @Test fun une_composition_se_relit_telle_quelle_et_le_reste_est_borne() {
        val c = CompositionSstv.MODELES.getValue("Réponse").copy(mode = "PD 120", dx = "PA3EKI", rst = "595", loc = "JO22",
            vignette = CompositionSstv.Incrust("recue:SatMe_SSTV_QO-100_20261223_055618Z_ScottieS1.png", 0.6, 0.5, 0.36), fsk = true)
        assertEquals(c, CompositionSstv.lis(CompositionSstv.json(c)))
        // Out of range, unknown, too many: clamped or dropped.
        val o = JSONObject().put("mode", "Inconnu").put("fond", JSONObject().put("src", "fichier:/etc/../etc/passwd").put("zoom", 99).put("cx", -3))
            .put("textes", org.json.JSONArray((1..20).map { JSONObject().put("t", "x".repeat(200)).put("x", 5).put("h", 0.001) }))
            .put("dx", "f4x<y>z").put("vignette", JSONObject().put("src", "recue:../../x.png"))
        val l = CompositionSstv.lis(o)
        assertEquals("Robot 36", l.mode)
        assertEquals("mire", l.fond.src)
        assertEquals(CompositionSstv.ZOOM_MAX, l.fond.zoom, 0.0); assertEquals(0.0, l.fond.cx, 0.0)
        assertEquals(CompositionSstv.TEXTES_MAX, l.textes.size)
        assertTrue(l.textes.all { it.t.length == CompositionSstv.TEXTE_MAX && it.x == 1.0 && it.h == 0.03 })
        assertEquals("F4XYZ", l.dx)
        assertNull(l.vignette)
        for (ok in listOf("mire", "uni", "planche:p1", "recue:SatMe_SSTV_ISS_20261003_135119Z_Robot36.png", "collee:0123456789abcdef0123.png", "fichier:/home/x/photo.jpg"))
            assertTrue(ok, CompositionSstv.srcValide(ok))
        for (non in listOf("", "http://x", "recue:a/../b.png", "collee:XYZ.png", "fichier:relatif.png", "planche:a b"))
            assertFalse(non, CompositionSstv.srcValide(non))
    }

    @Test fun les_champs_sont_remplis_a_l_heure_utc() {
        val c = CompositionSstv.Composition(dx = "pa3eki", rst = "595", loc = "jo22")
        val v = CompositionSstv.Valeurs("f4ioz", "jn18fs", Instant.parse("2026-12-27T18:05:09Z").toEpochMilli())
        assertEquals("PA3EKI DE F4IOZ UR 595 JO22/JN18FS 18:05 UTC 27/12/2026",
            CompositionSstv.remplace("{DX} DE {MOI} UR {RST} {LOC}/{MONLOC} {UTC} {DATE}", c, v))
    }

    @Test fun le_fond_couvre_le_cadre_sans_deformation_et_reste_dans_la_source() {
        // 640×480 into 320×256 (5:4): the full height, the sides cut.
        assertArrayEquals(intArrayOf(20, 0, 600, 480), CompositionSstv.recadrage(640, 480, 320, 256, 1.0, 0.5, 0.5))
        // Zoom 2 on the left quarter: half of that, stuck to the left edge.
        assertArrayEquals(intArrayOf(10, 120, 300, 240), CompositionSstv.recadrage(640, 480, 320, 256, 2.0, 0.25, 0.5))
        assertArrayEquals(intArrayOf(0, 0, 300, 240), CompositionSstv.recadrage(640, 480, 320, 256, 2.0, 0.0, 0.0))
        // A tall portrait: the full width.
        assertArrayEquals(intArrayOf(0, 300, 1000, 800), CompositionSstv.recadrage(1000, 1400, 320, 256, 1.0, 0.5, 0.5))
    }

    @Test fun repondre_reprend_l_identifiant_fsk_le_rst_la_vignette_et_le_mode() {
        val meta = "sat=QO-100\ntime=1798005378809\nmode=Scottie S1\ncomplete=1\nlocator=JN18FS\ncall=F4IOZ\nsource=live\ninput=sdr\nfskid=PA3EKI\n"
        val nom = "SatMe_SSTV_QO-100_20261223_055618Z_ScottieS1.png"
        val shot = SstvMeta.decode(nom, meta)
        val r = CompositionSstv.reponse(shot, 72)
        assertEquals("PA3EKI", r.dx)
        assertEquals("585", r.rst)
        assertEquals("Scottie S1", r.mode)
        assertEquals("recue:$nom", r.vignette!!.src)
        assertEquals(nom, r.repondA)
        assertTrue(r.fsk)
        assertTrue(r.textes.any { it.t.contains("{DX}") } && r.textes.any { it.t.contains("{RST}") })
        // No FSK id: the callsign left to the operator, the rest prefilled.
        val sans = CompositionSstv.reponse(SstvMeta.decode(nom, meta.replace("fskid=PA3EKI\n", "")), null)
        assertEquals("", sans.dx); assertEquals("595", sans.rst); assertEquals("recue:$nom", sans.vignette!!.src)
        assertEquals("535", CompositionSstv.rstDeNote(10))
    }

    @Test fun le_poste_refuse_sans_confirmation_hors_bande_sur_l_iss_en_sous_bande_satellite_et_au_dela_de_sa_minuterie() {
        fun d(hz: Long?, s: Double = 36.0, sat: Boolean = false, tot: Int = 180, confirme: Boolean = true, niveau: Int = -12, ind: String = "F4IOZ") =
            ReglesSstvPoste.refus(ReglesSstvPoste.Demande(hz, s, ind, niveau, tot, sat, confirme))
        assertNull(d(145_500_000L))
        assertTrue(d(145_500_000L, confirme = false)!!.contains("confirm"))
        assertTrue(d(145_500_000L, ind = "")!!.contains("indicatif"))
        assertTrue(d(null)!!.contains("inconnue"))
        assertTrue(d(147_000_000L)!!.contains("hors des bandes"))
        assertTrue(d(145_800_000L, sat = true)!!.contains("ISS"))
        assertTrue(d(145_900_000L)!!.contains("vers un satellite"))
        assertNull(d(145_900_000L, sat = true))
        assertNull(d(435_300_000L, sat = true))
        assertTrue(d(145_500_000L, s = 189.0)!!.contains("relâche"))
        assertNull(d(145_500_000L, s = 126.0))
        assertTrue(d(145_500_000L, niveau = 0)!!.contains("niveau"))
    }

    @Test fun l_identifiant_fsk_suit_l_image_et_se_relit() {
        val m = SstvMode.byName("Robot 36")!!
        val px = IntArray(m.width * m.height) { 0x808080 }
        val sans = ProgrammeSstv(listOf(m to px), 11_025)
        val avec = ProgrammeSstv(listOf(m to px), 11_025, fsk = "F4IOZ")
        assertTrue(avec.totalEchantillons > sans.totalEchantillons)
        val pcm = ShortArray(avec.totalEchantillons.toInt())
        var o = 0
        val buf = ShortArray(2048)
        while (true) { val n = avec(buf); if (n <= 0) break; System.arraycopy(buf, 0, pcm, o, n); o += n }
        assertEquals(pcm.size, o)
        // The decoder of SatMe reads it back from the end of the programme.
        var lu: String? = null
        val f = FskId(11_025) { lu = it.texte }
        val fin = pcm.copyOfRange(sans.totalEchantillons.toInt() - 2_000, pcm.size)
        f.ajoute(fin, fin.size); f.ajoute(ShortArray(11_025), 11_025)
        assertEquals("F4IOZ", lu)
        // Not a callsign: nothing sent.
        assertEquals(sans.totalEchantillons, ProgrammeSstv(listOf(m to px), 11_025, fsk = "%%").totalEchantillons)
    }

    @Test fun le_retour_mesure_la_ressemblance_le_glissement_et_la_couleur() {
        val w = 320; val h = 256
        val img = IntArray(w * h) { i -> val x = i % w; val y = i / w; if ((x / 40 + y / 32) % 2 == 0) 0xF0E0D0 else 0x202020 }
        val meme = RetourSstv.compare(img, w, h, img, w, h)
        assertEquals(100, meme.note); assertEquals(0, meme.decalageX); assertEquals(0, meme.couleur)
        // Received 16 px to the right and a little bluish, at another size.
        val rw = 640; val rh = 512
        val rec = IntArray(rw * rh) { i -> val x = (i % rw) / 2 - 16; val y = (i / rw) / 2
            val p = if (x < 0) 0x202020 else img[y * w + x]
            ((p shr 16 and 0xFF) - 10).coerceAtLeast(0) shl 16 or (p and 0x00FF00) or minOf(255, (p and 0xFF) + 30) }
        val e = RetourSstv.compare(img, w, h, rec, rw, rh)
        assertEquals(16, e.decalageX); assertEquals(0, e.decalageY)
        assertTrue(e.note > 85)
        assertTrue(e.db > 15 && e.dr < 0)
        // Another picture altogether: a low mark.
        val autre = IntArray(w * h) { i -> if ((i % w) < w / 2) 0xFFFFFF else 0 }
        assertTrue(RetourSstv.compare(img, w, h, autre, w, h).note < 70)
        assertNotNull(RetourSstv.compare(img, w, h, autre, w, h))
    }
}
