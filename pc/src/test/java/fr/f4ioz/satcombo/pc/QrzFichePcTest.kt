/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.QrzReponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The QRZ card of the FT8/FT4 contact: cache, record missing, no credentials, photo host (no network). */
class QrzFichePcTest {

    private fun xml(call: String, image: String = "https://cdn-xml.qrz.com/c/x.jpg") =
        "<QRZDatabase><Callsign><call>$call</call><fname>Ann</fname><name>Lee</name><addr2>York</addr2><country>England</country>" +
            "<grid>IO93lw</grid><image>$image</image><lotw>1</lotw><cqzone>14</cqzone></Callsign></QRZDatabase>"

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

    @Test
    fun une_seule_question_a_qrz_par_indicatif_dans_la_journee() {
        var t = 1_000_000L; var n = 0
        val z = QrzFichePc({ true }, { c -> n++; QrzReponse.lis(xml(c)) }, { jpeg }, { t })
        repeat(5) { z.json("G4ABC/P") }
        assertEquals(1, n)
        val j = z.json("g4abc")
        assertTrue(j.getBoolean("ok")); assertEquals("York", j.getString("qth")); assertEquals("https://www.qrz.com/db/G4ABC", j.getString("lien"))
        assertEquals("14", j.getString("zoneCq")); assertTrue(j.getBoolean("lotw")); assertTrue(j.getBoolean("photo"))
        t += QrzFichePc.DUREE_MS + 1
        z.json("G4ABC"); assertEquals(2, n)
    }

    @Test
    fun cache_borne() {
        var n = 0
        val z = QrzFichePc({ true }, { c -> n++; QrzReponse.lis(xml(c)) }, { jpeg })
        fun ind(i: Int) = "F4" + ('A' + i / 26 % 26) + ('A' + i % 26) + 'Z'
        val total = QrzFichePc.MAX_FICHES + 20
        for (i in 0 until total) z.json(ind(i))
        assertEquals(total, n)
        z.json(ind(total - 1)); assertEquals(total, n)   // recent: still kept
        z.json(ind(0)); assertEquals(total + 1, n)       // the oldest was dropped: asked again
    }

    @Test
    fun fiche_absente_et_echec_sans_exception() {
        var t = 0L; var n = 0
        val z = QrzFichePc({ true }, { n++; if (n == 1) null else QrzReponse.lis("<QRZDatabase><Session><Error>Not found: X</Error></Session></QRZDatabase>") }, { null }, { t })
        var j = z.json("F4IOZ")
        assertTrue(j.getBoolean("absente")); assertFalse(j.getBoolean("ok")); assertTrue(j.getString("raison").isNotBlank())
        // A failure is only kept two minutes.
        z.json("F4IOZ"); assertEquals(1, n)
        t += QrzFichePc.ECHEC_MS + 1
        j = z.json("F4IOZ"); assertEquals(2, n); assertTrue(j.getBoolean("absente"))
        assertTrue(QrzFichePc({ true }, { throw IllegalStateException("boum") }, { null }).json("F4IOZ").getBoolean("absente"))
        assertTrue(z.json("???").getBoolean("absente"))
        assertTrue(z.json("").getBoolean("absente"))
    }

    @Test
    fun sans_identifiants_rien_n_est_demande() {
        var n = 0
        val z = QrzFichePc({ false }, { n++; null }, { n++; jpeg })
        val j = z.json("F4IOZ")
        assertTrue(j.getBoolean("absente")); assertTrue(j.getBoolean("sansCompte"))
        assertNull(z.photo("F4IOZ"))
        assertEquals(0, n)
    }

    @Test
    fun la_photo_seulement_de_qrz_en_https() {
        val urls = ArrayList<String>()
        val adresses = mapOf("G4ABC" to "https://cdn-xml.qrz.com/c/g4abc.jpg", "M0XYZ" to "https://exemple.org/x.jpg",
            "DL1AAA" to "http://cdn-xml.qrz.com/x.jpg", "F5BBB" to "https://qrz.com.evil.org/x.jpg", "EA1CCC" to "https://u:p@cdn-xml.qrz.com/x.jpg")
        val z = QrzFichePc({ true }, { c -> QrzReponse.lis(xml(c, adresses[c].orEmpty())) }, { u -> urls += u; jpeg })
        for (c in listOf("M0XYZ", "DL1AAA", "F5BBB", "EA1CCC")) { assertNull(c, z.photo(c)); assertFalse(c, z.json(c).getBoolean("photo")) }
        assertTrue(urls.isEmpty())
        val p = z.photo("G4ABC")
        assertNotNull(p); assertEquals("image/jpeg", p!!.second)
        z.photo("G4ABC"); assertEquals(1, urls.size)
    }

    @Test
    fun photo_trop_grosse_ou_pas_une_image_refusee() {
        var octets = ByteArray(QrzFichePc.PHOTO_MAX + 1) { 0xFF.toByte() }
        val z = QrzFichePc({ true }, { c -> QrzReponse.lis(xml(c)) }, { octets })
        assertNull(z.photo("G4ABC"))
        octets = "<html>".toByteArray()
        assertNull(QrzFichePc({ true }, { c -> QrzReponse.lis(xml(c)) }, { octets }).photo("G4ABC"))
    }
}
