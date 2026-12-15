/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.telemesure.AssemblageSsdv
import fr.f4ioz.satcombo.telemesure.Ssdv
import fr.f4ioz.satcombo.telemesure.SignalPaquets
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** « Réception numérique »: the SSDV picture growing and the voice messages, as the site's live page takes them. */
class NumeriqueSitePcTest {

    @get:Rule val tmp = TemporaryFolder()

    private class Envoi(val methode: String, val url: String, val corps: ByteArray?)
    private val envois = ArrayList<Envoi>()
    private var t = 1_800_000_000_000L

    private fun direct(): Triple<StockageFichier, SitePc, DirectSitePc> {
        val st = StockageFichier(tmp.newFile("r-" + System.nanoTime() + ".properties"))
        val site = SitePc(st, tmp.newFolder(), { false }, { t }, SitePc.Transport { m, u, _, c -> envois += Envoi(m, u, c?.octets()); 200 to "{\"ok\":true}" })
        fr.f4ioz.satcombo.demo.ModulesStation.pose(st, emptySet())
        site.sert("/api/site/essai", "POST") { k -> when (k) { "url" -> "https://example.org/api/publication/{type}"; "jeton" -> "le-jeton"; else -> "" } }
        envois.clear()
        val d = DirectSitePc(st, site, { t })
        site.direct = d
        return Triple(st, site, d)
    }

    private fun photo(paquets: Int): AssemblageSsdv.Photo {
        val a = AssemblageSsdv(null) { t }
        val tous = Ssdv.codeImage(SignalPaquets.mire(160, 112), 160, 112, "F4IOZ", 7).mapNotNull { Ssdv.lis(it) }
        var ph: AssemblageSsdv.Photo? = null
        tous.take(paquets).forEach { p -> t += 100L; ph = a.ajoute(p, t, "HADES-SA").photo }
        return ph!!
    }

    @Test fun `block rows and packets are told as digits`() {
        // Two columns, three rows: a whole row, half of one, none.
        assertEquals("950", NumeriqueSitePc.lignes(booleanArrayOf(true, true, true, false, false, false), 2, 3))
        assertEquals("", NumeriqueSitePc.lignes(null, 2, 3))
        assertEquals("1101", NumeriqueSitePc.paquets(listOf(0, 1, 3), 4))
        assertEquals(4096, NumeriqueSitePc.paquets(emptyList(), 100_000).length)
    }

    @Test fun `the picture's word carries its figures and never more`() {
        val ph = photo(6)
        val (jpeg, vues, taille) = ph.apercu()!!
        val ctx = JSONObject().put("mode", "GENESIS").put("debit", 800).put("snrDb", 11.5)
        val m = NumeriqueSitePc.metaSsdv(ph, vues, taille, ctx)
        assertEquals("HADES-SA", m.getString("sat")); assertEquals("F4IOZ", m.getString("indicatif")); assertEquals(7, m.getInt("numeroImage"))
        assertEquals(6, m.getInt("recus"))
        assertTrue(m.getString("paquets").startsWith("111111"))
        val lg = m.getString("lignes"); assertTrue(lg, lg.startsWith("9") && !lg.endsWith("9"))
        assertEquals("GENESIS", m.getString("mode")); assertEquals(5, m.getInt("dernierNumero"))
        for (k in listOf("jeton", "url", "adresse", "chemin")) assertFalse(k, m.toString().contains(k))
        assertTrue(jpeg.size > 100)
    }

    @Test fun `the picture goes once switched on, at most every period, and again after a new packet`() {
        val (st, _, d) = direct()
        val ph = photo(6)
        d.ssdvRecu(ph); d.tic()
        assertTrue("off: nothing", envois.isEmpty())
        st.edit().putBoolean("site_direct_numerique", true).apply()
        d.ssdvRecu(ph); d.tic()
        val e = envois.single()
        assertTrue(e.url.contains("direct-ssdv")); assertNotNull(e.corps)
        val texte = String(e.corps!!, Charsets.ISO_8859_1)
        assertTrue(texte.contains("\"sat\":\"HADES-SA\"")); assertTrue(texte.contains("filename=\"image.jpg\""))
        // Nothing new: nothing sent; a new packet inside the period waits for it.
        d.tic(); assertEquals(1, envois.size)
        d.ssdvRecu(ph); t += 1_000L; d.tic(); assertEquals(1, envois.size)
        t += 3_000L; d.tic(); assertEquals(2, envois.size)
    }

    @Test fun `a voice message ended is sent once, as a WAV, and not a test one`() {
        val (st, _, d) = direct()
        st.edit().putBoolean("site_direct_numerique", true).apply()
        val wav = tmp.newFile("m.wav").apply { writeBytes(ByteArray(3200) { 1 }) }
        fun msg(nom: String, essai: Boolean = false) = JSONObject().put("nom", nom).put("sat", "HADES-SA").put("debut", t - 60_000L).put("miseAJour", t - 30_000L)
            .put("duree", 12.0).put("recus", org.json.JSONArray(listOf(0, 1, 2))).put("manquants", org.json.JSONArray()).put("essai", essai)
        d.voixJournal = { listOf(msg("20261107-1-HADES-SA"), msg("essai-1", true)) }
        d.voixWav = { wav }
        d.tic()
        for (i in 0 until 100) { if (envois.isNotEmpty()) break; Thread.sleep(20) }
        val e = envois.single()
        assertTrue(e.url.contains("direct-voix"))
        val texte = String(e.corps!!, Charsets.ISO_8859_1)
        assertTrue(texte.contains("audio/wav")); assertTrue(texte.contains("20261107-1-HADES-SA")); assertFalse(texte.contains("essai-1"))
        Thread.sleep(100); t += 20_000L; d.tic(); Thread.sleep(150)
        assertEquals("once only", 1, envois.size)
    }

    @Test fun `a voice message still being received waits for its end`() {
        val (st, _, d) = direct()
        st.edit().putBoolean("site_direct_numerique", true).apply()
        d.voixJournal = { listOf(JSONObject().put("nom", "x").put("miseAJour", t - 2_000L).put("recus", org.json.JSONArray(listOf(0, 1)))) }
        d.voixWav = { tmp.newFile("y.wav").apply { writeBytes(ByteArray(10)) } }
        d.tic(); Thread.sleep(150)
        assertTrue(envois.isEmpty())
    }

    @Test fun `a voice goes as Opus when it can be made, and as the WAV when not`() {
        val (st, _, d) = direct()
        st.edit().putBoolean("site_direct_numerique", true).apply()
        val wav = tmp.newFile("o.wav").apply { writeBytes(ByteArray(3200) { 1 }) }
        val ogg = tmp.newFile("o.opus").apply { writeBytes("OggS".toByteArray() + ByteArray(100)) }
        fun msg(nom: String) = JSONObject().put("nom", nom).put("sat", "HADES-SA").put("debut", t - 60_000L).put("miseAJour", t - 30_000L)
            .put("duree", 12.0).put("recus", org.json.JSONArray(listOf(0, 1, 2))).put("manquants", org.json.JSONArray()).put("essai", false)
        d.voixJournal = { listOf(msg("a-1")) }; d.voixWav = { wav }; d.voixOpus = { ogg }
        d.tic()
        for (i in 0 until 100) { if (envois.isNotEmpty()) break; Thread.sleep(20) }
        val a = String(envois.single().corps!!, Charsets.ISO_8859_1)
        assertTrue(a.contains("audio/ogg") && a.contains("filename=\"voix.opus\"")); assertFalse(a.contains("audio/wav"))
        // No Opus maker: the WAV, as before.
        envois.clear(); Thread.sleep(100); t += 20_000L
        d.voixJournal = { listOf(msg("a-2")) }; d.voixOpus = { null }
        d.tic()
        for (i in 0 until 100) { if (envois.isNotEmpty()) break; Thread.sleep(20) }
        val b = String(envois.single().corps!!, Charsets.ISO_8859_1)
        assertTrue(b.contains("audio/wav") && b.contains("filename=\"voix.wav\""))
    }

    @Test fun `ffmpeg really makes an Ogg Opus file from a WAV when it is there`() {
        org.junit.Assume.assumeTrue(RenduPc.ffmpeg() != null)
        val wav = tmp.newFile("r.wav")
        // One second of 8 kHz mono 16-bit silence-ish tone.
        val pcm = ByteArray(16000) { (if (it % 2 == 0) (it / 2 % 50) else 0).toByte() }
        val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(pcm.size)
        wav.writeBytes(h.array() + pcm)
        val o = DirectSitePc.opus(wav) ?: return
        val b = o.readBytes()
        assertEquals("OggS", String(b, 0, 4)); assertTrue(String(b, 0, 200, Charsets.ISO_8859_1).contains("OpusHead")); assertTrue(b.size < wav.length())
    }
}
