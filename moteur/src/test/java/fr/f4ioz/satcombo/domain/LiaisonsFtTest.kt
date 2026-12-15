package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.location.Maidenhead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiaisonsFtTest {
    /** The messages of F0GOW and PD7JVW with F4IOZ on RS-44 (15 November 2026, FT4), as the station kept them. */
    private val TSV = """
1794746790000	FT4	-2	0.6	1846	F0GOW EB3EPR JN01	EB3EPR	F0GOW	JN01	0	44909
1794746797500	FT4	0	0.3	465	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746805000	FT4	-5	0.8	2613	F0GOW F4IOZ JN18	F4IOZ	F0GOW	JN18	0	44909
1794746805000	FT4	-10	0.4	1613	F0GOW PA3ANG JO32	PA3ANG	F0GOW	JO32	0	44909
1794746812500	FT4	-1	0.3	464	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746820000	FT4	-5	0.9	2591	F0GOW F4IOZ JN18	F4IOZ	F0GOW	JN18	0	44909
1794746827500	FT4	-3	0.3	447	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746842500	FT4	-4	0.3	1150	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746857500	FT4	-2	0.3	1135	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746865000	FT4	-8	1.0	2534	F0GOW F4IOZ JN18	F4IOZ	F0GOW	JN18	0	44909
1794746872500	FT4	-1	0.3	1141	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746880000	FT4	-12	0.7	2148	F4IOZ F0GOW -02	F0GOW	F4IOZ		1	44909
1794746902500	FT4	-9	1.6	2534	F0GOW F4IOZ R-12	F4IOZ	F0GOW		0	44909
1794746917500	FT4	-4	0.8	2553	F0GOW F4IOZ R-12	F4IOZ	F0GOW		0	44909
1794746917500	FT4	-4	0.3	1141	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746925000	FT4	-6	0.6	2102	F4IOZ PD7JVW JO31	PD7JVW	F4IOZ	JO31	0	44909
1794746932500	FT4	-4	0.9	2574	F0GOW F4IOZ R-12	F4IOZ	F0GOW		0	44909
1794746932500	FT4	-4	0.3	1168	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746940000	FT4	1	0.6	2117	F4IOZ PD7JVW JO31	PD7JVW	F4IOZ	JO31	0	44909
1794746947500	FT4	-6	0.8	2587	PD7JVW F4IOZ -06	F4IOZ	PD7JVW		0	44909
1794746947500	FT4	-3	0.3	1177	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746955000	FT4	1	0.6	2126	F4IOZ PD7JVW R-12	PD7JVW	F4IOZ		0	44909
1794746962500	FT4	-6	0.3	1188	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746962500	FT4	-6	0.8	2599	PD7JVW F4IOZ RR73	F4IOZ	PD7JVW		0	44909
1794746970000	FT4	1	0.6	2129	F4IOZ PD7JVW 73	PD7JVW	F4IOZ		0	44909
1794746977500	FT4	-8	0.3	1190	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794746985000	FT4	1	0.4	2047	F4IOZ YO2CMI KN05	YO2CMI	F4IOZ	KN05	0	44909
1794746992500	FT4	-5	0.3	1189	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794747000000	FT4	1	0.4	2047	F4IOZ YO2CMI KN05	YO2CMI	F4IOZ	KN05	0	44909
1794747007500	FT4	-4	0.3	1189	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794747015000	FT4	-1	0.4	2049	F4IOZ YO2CMI KN05	YO2CMI	F4IOZ	KN05	0	44909
1794747022500	FT4	-7	0.3	1190	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794747030000	FT4	0	0.4	2047	F4IOZ YO2CMI KN05	YO2CMI	F4IOZ	KN05	0	44909
1794747037500	FT4	-8	0.3	1189	CQ F0GOW IN96	F0GOW		IN96	0	44909
1794747037500	FT4	-9	0.8	2600	YO2CMI F4IOZ -01	F4IOZ	YO2CMI		0	44909
1794747052500	FT4	-13	0.3	1189	CQ F0GOW IN96	F0GOW		IN96	0	44909
""".trimIndent()

    private val lus = JournalFt.litTout(TSV)
    private val r = LiaisonsFt.analyse(lus, "F4IOZ", emptyMap()) { Maidenhead.centre(it) }

    @Test fun `les contacts de F4IOZ avec F0GOW et PD7JVW sont retrouves`() {
        val pd = r.contacts.single { setOf(it.a, it.b) == setOf("F4IOZ", "PD7JVW") }
        assertTrue(pd.complet); assertTrue(pd.avecMoi)
        assertEquals(listOf("locator", "rapport", "R-rapport", "RR73", "73"), pd.etapes)
        assertEquals("JO31", if (pd.a == "PD7JVW") pd.locA else pd.locB)
        assertNotNull(pd.distanceKm); assertTrue(pd.distanceKm.toString(), pd.distanceKm!! in 300..700)
        val f0 = r.contacts.single { setOf(it.a, it.b) == setOf("F4IOZ", "F0GOW") }
        assertTrue(f0.avecMoi); assertTrue(f0.etapes.first() == "locator")
    }

    @Test fun `chaque message est un lien de l'emetteur (montee) vers celui qui recoit (descente)`() {
        // « PD7JVW F4IOZ -06 »: F4IOZ sends (uplink), PD7JVW hears (downlink); its locator was known since its first message.
        val k = r.liens.single { it.tx == "F4IOZ" && it.rx == "PD7JVW" && it.deMs == 1794746947500L + 7500L }
        assertNotNull(k.txLat); assertNotNull(k.rxLat)
        val retour = r.liens.first { it.tx == "PD7JVW" && it.rx == "F4IOZ" }
        assertEquals(k.rxLat!!, retour.txLat!!, 1e-9)
        // The link fades: whole for 10 s, then out.
        assertEquals(1.0, LiaisonsFt.alpha(k, k.deMs + 5_000), 1e-9)
        assertEquals(0.0, LiaisonsFt.alpha(k, k.finMs + 1), 1e-9)
        assertTrue(LiaisonsFt.alpha(k, k.finMs - 1_000) in 0.1..0.9)
    }

    @Test fun `une station n'est placee qu'a partir du moment ou son locator est connu`() {
        val l = listOf(
            JournalFt.Decode(0L, "FT4", -5, 0.5, 1500, "F4IOZ K1ABC -03", "K1ABC", "F4IOZ", null),
            JournalFt.Decode(7_500L, "FT4", -5, 0.5, 1500, "CQ K1ABC FN42", "K1ABC", null, "FN42"),
            JournalFt.Decode(15_000L, "FT4", -5, 0.5, 1500, "K1ABC F4IOZ R-05", "F4IOZ", "K1ABC", null))
        val x = LiaisonsFt.analyse(l, "F4IOZ", mapOf("F4IOZ" to "JN18")) { Maidenhead.centre(it) }
        assertNull(x.liens[0].txLat)           // K1ABC not located yet
        assertNotNull(x.liens[0].rxLat)        // F4IOZ known from the log
        assertNotNull(x.liens[1].txLat)        // now K1ABC is
        assertEquals("FN42", x.contacts.single().let { if (it.a == "K1ABC") it.locA else it.locB })
    }

    @Test fun `les CQ disent qui a repondu`() {
        val cq = r.cqs.single { it.qui == "F0GOW" }
        assertTrue(cq.nb >= 3); assertEquals("IN96", cq.locator)
        assertTrue(cq.repondus.toString(), "F4IOZ" in cq.repondus && "PA3ANG" in cq.repondus)
        assertFalse(cq.moi)
    }

    @Test fun `le CSV porte les contacts puis les CQ`() {
        val c = LiaisonsFt.csv(r)
        assertTrue(c.startsWith("\uFEFFContact;Début (UTC)")); assertTrue(c.contains("PD7JVW")); assertTrue(c.contains("CQ;Premier (UTC)"))
        assertTrue(LiaisonsFt.csv(r, en = true).contains("Contact;Start (UTC)"))
    }

    // ------------------------------------------------------------ the real exchanges of 15 November 2026 (RS-44, FT4), controlled one by one
    private fun lit(vararg l: String) = JournalFt.litTout(l.joinToString("\n"))
    private fun an(l: List<JournalFt.Decode>, connus: Map<String, String> = emptyMap(), jour: Map<String, String> = emptyMap()) =
        LiaisonsFt.analyse(l, "F4IOZ", connus, jour) { Maidenhead.centre(it) }

    @Test fun `un RR73 entendu seul, deux fois, n'est pas un contact complet`() {
        // EB3EPR → IV3DXW « RR73 » twice, nothing else heard: the exchange itself was not seen (only one side, only a closure).
        val x = an(lit(
            "1794746640000\tFT4\t-6\t0.6\t1484\tIV3DXW EB3EPR RR73\tEB3EPR\tIV3DXW\t\t0\t44909",
            "1794746655000\tFT4\t-5\t0.6\t1477\tIV3DXW EB3EPR RR73\tEB3EPR\tIV3DXW\t\t0\t44909"), jour = mapOf("EB3EPR" to "JN01", "IV3DXW" to "JN65"))
        val c = x.contacts.single()
        assertFalse(c.complet); assertEquals("→", c.cotes); assertEquals(listOf("RR73"), c.etapes)
        assertEquals(LiaisonsFt.ORIGINE_JOUR, c.origA); assertEquals(LiaisonsFt.ORIGINE_JOUR, c.origB)
        assertTrue(c.distanceKm.toString(), c.distanceKm!! in 1000..1150)
    }

    @Test fun `PD7JVW et EA3HAH - un contact vu des deux cotes, complet, avec l'origine de chaque locator`() {
        val x = an(lit(
            "1794746722500\tFT4\t-3\t0.6\t1299\tEA3HAH PD7JVW JO31\tPD7JVW\tEA3HAH\tJO31\t0\t44909",
            "1794746737500\tFT4\t-2\t0.6\t1404\tEA3HAH PD7JVW JO31\tPD7JVW\tEA3HAH\tJO31\t0\t44909",
            "1794746775000\tFT4\t-9\t0.4\t1147\tPD7JVW EA3HAH +07\tEA3HAH\tPD7JVW\t\t0\t44909",
            "1794746782500\tFT4\t0\t0.6\t1405\tEA3HAH PD7JVW R-11\tPD7JVW\tEA3HAH\t\t0\t44909",
            "1794746790000\tFT4\t-7\t0.4\t1147\tPD7JVW EA3HAH RR73\tEA3HAH\tPD7JVW\t\t0\t44909",
            "1794746797500\tFT4\t0\t0.6\t1415\tEA3HAH PD7JVW 73\tPD7JVW\tEA3HAH\t\t0\t44909"), jour = mapOf("EA3HAH" to "JN01"))
        val c = x.contacts.single()
        assertTrue(c.complet); assertEquals("↔", c.cotes)
        assertEquals(listOf("locator", "rapport", "R-rapport", "RR73", "73"), c.etapes)
        assertEquals("PD7JVW", c.a); assertEquals(LiaisonsFt.ORIGINE_PASSAGE, c.origA); assertEquals("JO31", c.locA)
        assertEquals(LiaisonsFt.ORIGINE_JOUR, c.origB); assertEquals("JN01", c.locB)
        assertTrue(c.distanceKm.toString(), c.distanceKm!! in 1100..1300)
    }

    @Test fun `R5AO et RW9ST - le RR73 repete ne fait qu'un contact`() {
        val x = an(lit(
            "1794746730000\tFT4\t-6\t0.5\t194\tRW9ST R5AO KO86\tR5AO\tRW9ST\tKO86\t0\t44909",
            "1794746782500\tFT4\t-10\t0.4\t1052\tR5AO RW9ST -03\tRW9ST\tR5AO\t\t0\t44909",
            "1794746790000\tFT4\t-2\t0.4\t301\tRW9ST R5AO R-14\tR5AO\tRW9ST\t\t0\t44909",
            "1794746797500\tFT4\t-11\t0.5\t910\tR5AO RW9ST RR73\tRW9ST\tR5AO\t\t0\t44909",
            "1794746805000\tFT4\t0\t0.5\t299\tRW9ST R5AO R-14\tR5AO\tRW9ST\t\t0\t44909",
            "1794746812500\tFT4\t-12\t0.4\t911\tR5AO RW9ST RR73\tRW9ST\tR5AO\t\t0\t44909"), jour = mapOf("RW9ST" to "LO91"))
        val c = x.contacts.single()
        assertTrue(c.complet); assertEquals("↔", c.cotes); assertEquals(6, c.messages)
        assertTrue(c.distanceKm.toString(), c.distanceKm!! in 1400..1700)
    }

    @Test fun `F4IOZ et F0GOW - pas de cloture vue, donc pas complet - la distance du passage`() {
        val x = an(lit(
            "1794746805000\tFT4\t-5\t0.8\t2613\tF0GOW F4IOZ JN18\tF4IOZ\tF0GOW\tJN18\t0\t44909",
            "1794746797500\tFT4\t0\t0.3\t465\tCQ F0GOW IN96\tF0GOW\t\tIN96\t0\t44909",
            "1794746820000\tFT4\t-5\t0.9\t2591\tF0GOW F4IOZ JN18\tF4IOZ\tF0GOW\tJN18\t0\t44909",
            "1794746865000\tFT4\t-8\t1.0\t2534\tF0GOW F4IOZ JN18\tF4IOZ\tF0GOW\tJN18\t0\t44909",
            "1794746880000\tFT4\t-12\t0.7\t2148\tF4IOZ F0GOW -02\tF0GOW\tF4IOZ\t\t1\t44909",
            "1794746902500\tFT4\t-9\t1.6\t2534\tF0GOW F4IOZ R-12\tF4IOZ\tF0GOW\t\t0\t44909"))
        val c = x.contacts.single()
        assertFalse(c.complet); assertEquals("↔", c.cotes); assertTrue(c.avecMoi)
        assertEquals(LiaisonsFt.ORIGINE_PASSAGE, c.origA); assertEquals(LiaisonsFt.ORIGINE_PASSAGE, c.origB)
        assertTrue(c.distanceKm.toString(), c.distanceKm!! in 300..450)
        assertEquals(listOf("F4IOZ"), x.cqs.single().repondus)
    }

    @Test fun `M0SAT vers OH5MWL - un 73 isole n'est pas un contact complet`() {
        val x = an(lit("1794746662500\tFT4\t-4\t0.6\t1669\tOH5MWL M0SAT 73\tM0SAT\tOH5MWL\t\t0\t44909"), jour = mapOf("M0SAT" to "IO91", "OH5MWL" to "KP30"))
        val c = x.contacts.single()
        assertFalse(c.complet); assertEquals(0L, c.dureeS); assertEquals("→", c.cotes)
        assertTrue(c.distanceKm.toString(), c.distanceKm!! > 1500)
    }

    @Test fun `la meme case pour les deux stations ne donne pas une distance de 0`() {
        val x = an(lit("0\tFT4\t-4\t0.5\t1500\tK1BBB K1AAA FN42\tK1AAA\tK1BBB\tFN42\t0\t1",
            "7500\tFT4\t-4\t0.5\t1500\tK1AAA K1BBB FN42\tK1BBB\tK1AAA\tFN42\t0\t1"))
        val c = x.contacts.single()
        assertNull(c.distanceKm); assertTrue(LiaisonsFt.csv(x).lines()[1].contains(";;FT4"))
    }

    @Test fun `deux echanges des memes stations a des heures eloignees font deux contacts, A vers B et B vers A un seul`() {
        val x = an(lit(
            "0\tFT4\t-4\t0.5\t1500\tK1BBB K1AAA FN42\tK1AAA\tK1BBB\tFN42\t0\t1",
            "7500\tFT4\t-4\t0.5\t1500\tK1AAA K1BBB -05\tK1BBB\tK1AAA\t\t0\t1",
            "1200000\tFT4\t-4\t0.5\t1500\tK1AAA K1BBB FN31\tK1BBB\tK1AAA\tFN31\t0\t1"))
        assertEquals(2, x.contacts.size)
        assertEquals("↔", x.contacts[0].cotes); assertEquals("→", x.contacts[1].cotes)
    }

    @Test fun `un appel dirige du CQeur n'est pas une reponse a son CQ, un message vers un indicatif masque n'est pas un echange`() {
        val x = an(lit(
            "0\tFT4\t-4\t0.5\t1500\tCQ K1AAA FN42\tK1AAA\t\tFN42\t0\t1",
            "7500\tFT4\t-4\t0.5\t1500\tK1AAA K1BBB FN31\tK1BBB\tK1AAA\tFN31\t0\t1",
            "60000\tFT4\t-4\t0.5\t1500\tK1CCC K1AAA FN20\tK1AAA\tK1CCC\tFN20\t0\t1",
            "67500\tFT4\t-4\t0.5\t1500\t<...> K1AAA -04\tK1AAA\t<...>\t\t0\t1"))
        assertEquals(listOf("K1BBB"), x.cqs.single().repondus)
        assertEquals(2, x.contacts.size)
    }

    /** « F4IOZ AO50RQ »: a callsign shaped like a six-character grid is a call, not a locator (autre logiciel #316). */
    @Test fun `un indicatif a forme de locator de six caracteres n est pas un locator`() {
        fun d(m: String) = JournalFt.Decode(0L, "FT4", 0, 0.0, 1000, m)
        assertEquals("appel", LiaisonsFt.etape(d("F4IOZ AO50RQ")))
        assertEquals("appel", LiaisonsFt.etape(d("<F4IOZ> AO50RQ")))
        assertEquals("locator", LiaisonsFt.etape(d("CQ F0GOW IN96")))
        assertEquals("locator", LiaisonsFt.etape(d("F4IOZ K1ABC FN42")))
    }
}
