package fr.f4ioz.satcombo.pc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class CascadeJournalTest {
    private fun wav(rate: Int, secondes: Int, hz: Double): ByteArray {
        val n = rate * secondes
        val b = ByteBuffer.allocate(44 + 2 * n).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + 2 * n).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(2 * n)
        val r = java.util.Random(1)
        for (i in 0 until n) b.putShort((Math.sin(2 * Math.PI * hz * i / rate) * 8000 + r.nextGaussian() * 300).toInt().toShort())
        return b.array()
    }

    @Test fun une_note_de_1500_hz_allume_la_bonne_colonne_pendant_toute_la_duree() {
        val j = JSONObject(CascadeJournal.calcule(wav(24_000, 12, 1500.0)))
        assertTrue(j.toString().take(80), j.getBoolean("ok"))
        val cols = j.getInt("colonnes"); val lignes = j.getInt("lignes")
        assertEquals(256, cols)
        // About 12 s at a row every 0.384 s.
        assertTrue("lignes $lignes", lignes in 28..34)
        val d = Base64.getDecoder().decode(j.getString("donnees"))
        assertEquals(lignes * cols, d.size)
        val colAttendue = ((1500 - j.getInt("basse")) * cols / (j.getInt("haute") - j.getInt("basse")))
        var allumees = 0
        for (r in 4 until lignes - 2) {
            var meilleure = 0; for (k in 0 until cols) if ((d[r * cols + k].toInt() and 0xFF) > (d[r * cols + meilleure].toInt() and 0xFF)) meilleure = k
            if (Math.abs(meilleure - colAttendue) <= 2) allumees++
        }
        assertTrue("allumées $allumees sur ${lignes - 6}", allumees >= lignes - 8)
    }

    @Test fun un_fichier_qui_n_est_pas_un_wav_donne_une_erreur_propre() {
        val j = JSONObject(CascadeJournal.calcule(ByteArray(100)))
        assertEquals(false, j.getBoolean("ok"))
    }
}
