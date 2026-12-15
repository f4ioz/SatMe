package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.MessagesAprs
import fr.f4ioz.satcombo.domain.AprsOta
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AprsOtaPcTest {
    private class Banc {
        var t = 1_800_000_000_000L
        val recus = ArrayList<MessagesAprs.Message>()
        val envoyes = ArrayList<String>()
        val positions = ArrayList<String>()
        val notes = ArrayList<Pair<AprsOta.QsoOta, Boolean>>()
        var refus: String? = null
        val stockage = StockageMemoire()
        val ota = AprsOtaPc(stockage, { "F4IOZ" }, { "JN18FS" }, { recus.toList() },
            envoieMessage = { voie, texte, _, _ -> refus ?: run { envoyes += "$voie:$texte"; null } },
            envoiePosition = { voie, choix, _, _, _ -> refus ?: run { positions += "$voie:$choix"; null } },
            note = { q, sat -> notes += q to sat; null }, horloge = { t })

        fun bot(texte: String, id: String? = null) {
            t += 3_000
            recus += MessagesAprs.Message(t, "OTA", "F4IOZ-7", texte, id, MessagesAprs.Genre.POUR_MOI, null)
            ota.maj()
        }
    }

    private val geste = true

    @Test fun une_commande_n_est_envoyee_que_sur_un_clic_et_change_l_etat_seulement_si_elle_est_partie() {
        val b = Banc()
        assertEquals("l'émission part d'un clic sur la page de ce PC, pas d'une autre origine", b.ota.envoie("ping", mapOf("texte" to "hi"), "kiss", false))
        assertTrue(b.envoyes.isEmpty()); assertEquals("REPOS", b.ota.json().getString("phase"))
        b.refus = "une trame toutes les 20 s au plus"
        assertEquals("une trame toutes les 20 s au plus", b.ota.envoie("ping", mapOf("texte" to "hi"), "kiss", geste))
        assertEquals("REPOS", b.ota.json().getString("phase"))
        b.refus = null
        assertNull(b.ota.envoie("ping", mapOf("texte" to "hi"), "satellite", geste))
        assertEquals(listOf("satellite:PING hi"), b.envoyes)
        assertEquals("PING_ATTENDU", b.ota.json().getString("phase"))
        assertEquals("commande inconnue ou incomplète", b.ota.envoie("chase", emptyMap(), "kiss", geste))
        assertEquals("commande inconnue ou incomplète", b.ota.envoie("nimporte", emptyMap(), "kiss", geste))
    }

    @Test fun le_bot_repond_par_la_boite_aprs_et_l_etat_suit() {
        val b = Banc()
        b.ota.envoie("ping", emptyMap(), "kiss", geste)
        b.bot("PONG heard on RF")
        assertEquals("PING_OK", b.ota.json().getString("phase")); assertTrue(b.ota.json().getJSONObject("ping").getBoolean("rf"))
        b.ota.envoie("cq", emptyMap(), "kiss", geste)
        b.bot("CQ! 1/1 2 K7ABC-6 DN40bs 45 K0TFU-1 CN87xo 12")
        val h = b.ota.json().getJSONArray("hotes")
        assertEquals(2, h.length()); assertEquals("K7ABC-6", h.getJSONObject(0).getString("station"))
        assertTrue(h.getJSONObject(0).getInt("distanceKm") > 1000)
        // The same message heard again (the bot's retry, no ack from here) counts once.
        b.ota.maj(); assertEquals(2, b.ota.json().getJSONArray("hotes").length())
        assertEquals(4, b.ota.json().getJSONArray("fil").length()) // ping, pong, cq, the hosts' reply
    }

    @Test fun les_messages_des_autres_stations_ou_d_avant_ne_comptent_pas() {
        val b = Banc()
        b.recus += MessagesAprs.Message(b.t - 3_600_000L, "OTA", "F4IOZ", "PONG heard on RF", null, MessagesAprs.Genre.POUR_MOI, null)
        b.recus += MessagesAprs.Message(b.t + 1, "K7ABC", "F4IOZ", "PONG heard on RF", null, MessagesAprs.Genre.POUR_MOI, null)
        b.recus += MessagesAprs.Message(b.t + 2, "OTA", "BLN1", "PONG heard on RF", null, MessagesAprs.Genre.BULLETIN, null)
        b.ota.maj()
        assertEquals("REPOS", b.ota.json().getString("phase")); assertEquals(0, b.ota.json().getJSONArray("fil").length())
    }

    @Test fun un_contact_de_chasseur_complet_se_note_au_carnet_a_la_demande_ou_tout_seul() {
        for (auto in listOf(false, true)) {
            val b = Banc(); b.ota.auto = auto
            assertNull(b.ota.envoie("chase", mapOf("hote" to "K7ABC", "texte" to "hello"), "kiss", geste))
            assertEquals("kiss:CHASE K7ABC hello", b.envoyes.last())
            b.bot("Send a position report within 5 mins to chase K7ABC-6")
            assertTrue(b.ota.json().getInt("restantS") in 290..300)
            assertNull(b.ota.position("kiss", "floue", "OTA", "", false, geste)); assertEquals(listOf("kiss:floue"), b.positions)
            assertEquals("BALISE_ENVOYEE", b.ota.json().getString("phase"))
            b.bot("Now chasing K7ABC-6 DN40fb. aprsota.org/K7ABC/ops/3")
            b.bot("DE K7ABC-6 QSL thx for the contact 73")
            val q = b.ota.json().getJSONArray("qsos").getJSONObject(0)
            assertEquals("CHASSEUR", q.getString("role")); assertEquals("DN40fb", q.getString("carre")); assertEquals("APRS OTA op n° 3 : thx for the contact 73", q.getString("commentaire"))
            if (auto) assertEquals(1, b.notes.size)
            else {
                assertEquals(0, b.notes.size)
                assertNull(b.ota.noter(0, "kiss")); assertEquals("K7ABC", b.notes[0].first.indicatif); assertFalse(b.notes[0].second)
                assertEquals("déjà noté", b.ota.noter(0, "kiss"))
            }
            assertEquals("contact inconnu", b.ota.noter(5, "kiss"))
        }
    }

    @Test fun un_hote_envoie_sa_qsl_par_un_clic_et_le_contact_est_note_cote_hote() {
        val b = Banc()
        b.ota.envoie("host", mapOf("texte" to "op from the park"), "kiss", geste)
        b.bot("Send a position report within 5 mins to go on the air")
        b.ota.position("kiss", "exacte", "", "", false, geste)
        b.bot("F4IOZ-7 is on the air from JN18fs. aprsota.org/F4IOZ")
        assertEquals("EN_L_AIR", b.ota.json().getString("phase")); assertTrue(b.ota.json().getInt("finOpS") in 3_500..3_600)
        b.bot("DE W1XYZ-5 DN40fb greetings from mike")
        assertEquals(1, b.ota.json().getJSONArray("chasseurs").length())
        assertNull(b.ota.envoie("qsl", mapOf("hote" to "W1XYZ", "texte" to "thx 73"), "kiss", geste))
        assertEquals("kiss:QSL W1XYZ thx 73", b.envoyes.last())
        val q = b.ota.json().getJSONArray("qsos").getJSONObject(0)
        assertEquals("HOTE", q.getString("role")); assertEquals("W1XYZ", q.getString("indicatif"))
        assertNull(b.ota.envoie("done", mapOf("texte" to "73"), "kiss", geste))
        assertEquals("OP_FINIE", b.ota.json().getString("phase"))
    }

    @Test fun l_option_de_notation_automatique_est_decochee_d_origine() {
        val b = Banc()
        assertFalse(b.ota.auto); b.ota.auto = true; assertTrue(b.ota.auto)
        assertTrue(b.ota.json().getBoolean("auto"))
    }
}
