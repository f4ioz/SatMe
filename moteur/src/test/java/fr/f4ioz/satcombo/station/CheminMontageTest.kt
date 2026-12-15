/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.station.ActiviteMontage.Lectures
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheminMontageTest {

    private fun o(vararg p: Any?) = JSONObject().also { j -> for (i in p.indices step 2) j.put(p[i] as String, p[i + 1]) }

    private fun bandes(ol: Double = 9750e6, poste: Boolean = true) = o("bandes", JSONArray(listOfNotNull(
        o("nom", "QO-100 descente · LNB 9750 → clé SDR", "actif", true, "sdr", true, "catRx", false, "catTx", false, "ol", ol, "fiBas", 739e6),
        o("nom", "Chaîne QO-100 · réception", "actif", true, "sdr", false, "catRx", true, "catTx", false, "ol", 10344973000.0, "fiBas", 144027000.0).takeIf { poste },
    )))

    /** The day: the SDR receiver is the node's (the Pluto), the node's MiniTiouner in error, the rig not connected. */
    private fun lectureNoeud() = Lectures(
        etat = o("convertisseurs", o("rxOl", 9750e6), "cat", o("connecte", false, "modele", "IC9700")),
        sdr = o("recepteur", "noeud", "actif", true, "ciel", 10489655313.0, "tuner", "SDR du SatMe-Node · PlutoSDR Rev.C (Z7010-AD9364)"),
        datv = o("ok", true, "recepteur", "minitiouner", "actif", false, "noeud", "192.168.0.49:8090", "noeudMateriel", o("sdr", "pluto", "datv", "minitiouner"),
            "erreur", "erreur sur le node : LongMynd : USB TS Data Read -1 · USB Cmd Write failure -1 · USB Cmd Write failure -1"),
        qo100 = o("olRx", 10344973000.0, "surBalise", false), conversion = bandes())

    /** The plan of the day: the Pluto on the PC, the LNB twin to the MiniTiouner and to the DX Patrol, the FT-818. */
    private fun planDuJour(): Montage.Chaine {
        val b = Montage.Bati("p1")
        val pc = b.ajoute("pc"); val ic = b.ajoute("ic9700"); val pl = b.ajoute("pluto"); val mt = b.ajoute("minitiouner"); val nd = b.ajoute("satme-node")
        val pa = b.ajoute("parabole-qo100"); val lnb = b.ajoute("lnb-twin"); val dx = b.ajoute("dxp-down-mk4"); val ft = b.ajoute("ft818")
        b.relie(pa, "lnb", lnb, "entree"); b.relie(lnb, "sortie1", mt, "lnb_a"); b.relie(lnb, "sortie2", dx, "entree"); b.relie(dx, "sortie", ft, "ant")
        b.relie(ic, "usb", pc, "usb"); b.relie(pl, "usb", pc, "usb"); b.relie(mt, "usb", nd, "usb"); b.relie(nd, "lan", pc, "lan")
        return b.chaine()
    }

    private fun activite(l: Lectures) = ActiviteMontage.depuis(l)
    private fun sansDanger(c: Montage.Chaine) = VerificationMontage.verifie(c).none { it.niveau == VerificationMontage.Niveau.DANGER }

    @Test fun `le Pluto du Node avec l'oscillateur 9750 donne le chemin parabole LNB Pluto Node PC`() {
        val a = activite(lectureNoeud())
        assertTrue(a.rx.toString(), "sdr:pluto" in a.rx && "noeud" in a.rx)
        assertEquals("noeud", a.liaisons["sdr:pluto"])
        val ch = a.chemins.single { it.fonction == "sdr" }
        assertEquals(listOf("parabole QO-100", "LNB 9750", "Pluto", "SatMe-Node", "PC"), ch.maillons.map { it.nom })
        assertEquals("QO-100 réception : LNB 9750 → Pluto (SatMe-Node) → PC", ch.texte)
        assertEquals("QO-100 réception : LNB 9750 → Pluto (SatMe-Node) → PC", a.resume.first())
        assertTrue(a.resume.none { it.startsWith("Réception SDR") })
    }

    @Test fun `calé sur la balise quand SatMe le dit`() {
        val l = lectureNoeud(); val q = l.qo100!!.put("surBalise", true)
        val a = activite(Lectures(l.etat, l.sdr, l.datv, qo100 = q, conversion = l.conversion))
        assertEquals("QO-100 réception : LNB 9750 → Pluto (SatMe-Node) → PC, calé sur la balise", a.resume.first())
    }

    @Test fun `les écarts du jour sont dits en clair avec leur bouton`() {
        val c = planDuJour(); val a = activite(lectureNoeud())
        val r = CheminMontage.ecarts(c, a)
        val textes = r.map { it.texte }
        assertTrue(textes.toString(), textes.any { it == "Le Pluto est utilisé par le SatMe-Node, mais le plan ne le relie pas au Node (il le branche directement sur le PC)" })
        assertTrue(textes.toString(), textes.any { it == "La réception QO-100 passe par le SDR (OL 9750), mais le plan ne relie pas le LNB au Pluto" })
        assertTrue(textes.toString(), textes.any { it.startsWith("« MiniTiouner") && "en erreur" in it && "USB Cmd Write failure -1" in it })
        assertTrue(r.all { it.niveau == VerificationMontage.Niveau.ATTENTION })
        assertTrue(r.filter { "plan ne" in it.texte }.all { it.correctif != null })
        assertNull(r.single { "en erreur" in it.texte }.correctif)
    }

    @Test fun `mettre le plan à jour ajoute les liens et laisse le reste`() {
        val c = planDuJour(); val a = activite(lectureNoeud())
        var x = c
        for (k in CheminMontage.ecarts(c, a).mapNotNull { it.correctif }) x = CheminMontage.corrige(x, a, k) ?: x
        val reste = CheminMontage.ecarts(x, a)
        assertTrue(reste.toString(), reste.none { "plan ne" in it.texte })
        val ids = x.elements.associate { it.id to it.modele }
        // The Pluto no longer on the PC, on the node; the LNB reaches it through a splitter and a DC block (the MiniTiouner powers it).
        assertTrue(x.liens.none { setOf(it.de.element, it.vers.element).let { s -> "e3" in s && "e1" in s } })
        assertTrue(x.liens.any { setOf(it.de.element, it.vers.element) == setOf("e3", "e5") })
        assertTrue(ids.values.toString(), "repartiteur" in ids.values && "dc-block" in ids.values)
        assertTrue(sansDanger(x))
        // The rest of the plan is still there.
        assertTrue(c.liens.all { l -> x.liens.any { it.de == l.de && it.vers == l.vers } || (l.de.element == "e3" || l.vers.element == "e3") || (l.de.element == "e7" && l.de.port == "sortie1") })
        val al = ActiviteMontage.allume(x, a)
        assertEquals(ActiviteMontage.Etat.RX, al.elements["e6"])   // the dish
        assertEquals(ActiviteMontage.Etat.RX, al.elements["e7"])   // the LNB
        assertEquals(ActiviteMontage.Etat.RX, al.elements["e3"])   // the Pluto
        assertEquals(ActiviteMontage.Etat.RX, al.elements["e5"])   // the node
        assertEquals(ActiviteMontage.Etat.REPOS, al.elements["e8"]) // the DX Patrol rests
        assertEquals(ActiviteMontage.Etat.REPOS, al.elements["e2"]) // the IC-9700 rests
    }

    @Test fun `avant la mise à jour le plan allume la fin du chemin sans inventer de liens`() {
        val c = planDuJour(); val a = activite(lectureNoeud())
        val al = ActiviteMontage.allume(c, a)
        assertEquals(ActiviteMontage.Etat.RX, al.elements["e3"])
        // The Pluto's cable to the PC is not lit: it is on the node.
        val l8 = c.liens.single { setOf(it.de.element, it.vers.element) == setOf("e3", "e1") }.id
        assertEquals(ActiviteMontage.Etat.REPOS, al.liens[l8])
    }

    @Test fun `un élément absent du plan est un écart avec son correctif`() {
        val vide = Montage.Bati("v"); val pc = vide.ajoute("pc"); val pl = vide.ajoute("pluto"); vide.relie(pl, "usb", pc, "usb")
        val a = activite(lectureNoeud())
        val r = CheminMontage.ecarts(vide.chaine(), a)
        assertTrue(r.toString(), r.any { "aucun LNB" in it.texte || "n'en dessine aucun" in it.texte })
        assertTrue(r.any { it.texte.startsWith("Le SatMe-Node est utilisé") })
        val x = CheminMontage.corrige(vide.chaine(), a, r.first { "LNB" in it.texte }.correctif!!)
        assertNotNull(x)
        assertTrue(x!!.elements.any { Montage.modele(it)?.genre == Montage.Genre.LNB })
    }

    @Test fun `une ligne de conversion active sans LNB dans le plan est dite`() {
        val b = Montage.Bati("v"); val pc = b.ajoute("pc"); val ic = b.ajoute("ic9700"); b.relie(ic, "usb", pc, "usb")
        val l = Lectures(etat = o("convertisseurs", o("rxOl", 9750e6), "cat", o("connecte", false)), conversion = bandes(poste = false))
        val a = activite(l)
        assertTrue(a.chemins.isEmpty())
        val r = CheminMontage.ecarts(b.chaine(), a)
        assertTrue(r.toString(), r.any { "ligne de conversion" in it.texte && "aucun LNB" in it.texte && it.correctif != null })
        val x = CheminMontage.corrige(b.chaine(), a, r.first().correctif!!)
        assertTrue(x!!.elements.any { it.modele == "lnb-pll" })
    }

    @Test fun `le Pluto en USB sur le PC n'a pas de node`() {
        val l = Lectures(etat = o("convertisseurs", o("rxOl", 9750e6), "cat", o("connecte", false)),
            sdr = o("recepteur", "pluto", "actif", true, "ciel", 10489700000.0, "tuner", "PlutoSDR"), conversion = bandes(poste = false))
        val a = activite(l)
        assertEquals("QO-100 réception : LNB 9750 → Pluto → PC", a.chemins.single().texte)
        assertTrue(a.chemins.single().maillons.none { it.type == CheminMontage.Type.NOEUD })
        assertNull(a.liaisons["sdr:pluto"])
        val b = Montage.Bati("p"); val pc = b.ajoute("pc"); val pl = b.ajoute("pluto"); val pa = b.ajoute("parabole-qo100"); val lnb = b.ajoute("lnb-pll")
        b.relie(pa, "lnb", lnb, "entree"); b.relie(lnb, "sortie", pl, "rx"); b.relie(pl, "usb", pc, "usb")
        assertTrue(CheminMontage.ecarts(b.chaine(), a).isEmpty())
        val al = ActiviteMontage.allume(b.chaine(), a)
        assertTrue(al.elements.toString(), al.elements.values.all { it == ActiviteMontage.Etat.RX || it == ActiviteMontage.Etat.RELIE })
        // Without the LNB cable: the difference said.
        val sans = b.chaine().let { c -> c.copy(liens = c.liens.filter { it.vers.element != "e2" || it.vers.port != "rx" }) }
        val r = CheminMontage.ecarts(sans, a)
        assertTrue(r.toString(), r.single().texte.contains("ne relie pas le LNB au Pluto") && r.single().correctif != null)
        val x = CheminMontage.corrige(sans, a, r.single().correctif!!)!!
        assertTrue(CheminMontage.ecarts(x, a).isEmpty())
        // A free output of a single-output LNB: through a bias-T since nothing else powers it.
        assertTrue(x.elements.any { it.modele == "bias-t" })
    }

    @Test fun `le poste par le DX Patrol en 2 m`() {
        val l = Lectures(etat = o("convertisseurs", o("rxOl", 10344973000.0), "cat", o("connecte", true, "modele", "IC9700", "dl", 144682313.0)),
            qo100 = o("olRx", 10344973000.0, "surBalise", true), conversion = bandes(poste = true))
        val a = ActiviteMontage.Activite(rx = setOf("cat"), mhz = mapOf("ciel-rx" to 10489.655))
        val f = CheminMontage.faits(l, a)
        val ch = CheminMontage.deduit(f).single()
        assertEquals("poste", ch.fonction)
        assertEquals(listOf(CheminMontage.Type.ANTENNE, CheminMontage.Type.LNB, CheminMontage.Type.CONVERTISSEUR, CheminMontage.Type.POSTE, CheminMontage.Type.PC), ch.maillons.map { it.type })
        assertEquals("QO-100 réception : LNB 9750 → convertisseur (OL 10344,973) → IC-9700 → PC", ch.texte)
        // The plan feeds the FT-818, not the IC-9700: said.
        val a2 = a.copy(chemins = listOf(ch), faits = f)
        val r = CheminMontage.ecarts(planDuJour(), a2)
        val ecart = r.single { it.texte == "Le plan ne relie pas « convertisseur » à « IC-9700 »" }
        // Its output already goes to the FT-818: no button offered, the cable is for the owner to draw.
        assertNull(ecart.correctif)
        // With the output free, it is mended to the 2 m port.
        val libre = planDuJour().let { c -> c.copy(liens = c.liens.filter { it.de.element != "e8" || it.de.port != "sortie" }) }
        val r2 = CheminMontage.ecarts(libre, a2)
        val x = CheminMontage.corrige(libre, a2, r2.single { "IC-9700" in it.texte }.correctif!!)!!
        assertTrue(x.liens.any { it.de == Montage.Bout("e8", "sortie") && it.vers == Montage.Bout("e2", "ant144") })
        assertTrue(CheminMontage.ecarts(x, a2).none { "ne relie pas" in it.texte })
    }

    @Test fun `la clé RTL locale sur 70 cm`() {
        val l = Lectures(sdr = o("recepteur", "rtl", "actif", true, "ciel", 437550000.0, "tuner", "R820T"), etat = o("convertisseurs", o("rxOl", 0.0)))
        val a = activite(l)
        assertEquals("Réception SDR : antenne 70 cm → clé RTL-SDR → PC, 437,550 MHz", a.chemins.single().texte)
        assertEquals("Réception SDR : antenne 70 cm → clé RTL-SDR → PC, 437,550 MHz", a.resume.first())
        val b = Montage.Bati("p"); val pc = b.ajoute("pc"); val rtl = b.ajoute("rtl-sdr"); val y = b.ajoute("yagi-70cm")
        b.relie(y, "ant", rtl, "rx"); b.relie(rtl, "usb", pc, "usb")
        assertTrue(CheminMontage.ecarts(b.chaine(), a).isEmpty())
    }

    @Test fun `aucun récepteur aucun chemin aucun écart`() {
        val a = activite(Lectures(sdr = o("recepteur", "pluto", "actif", false), etat = o("cat", o("connecte", false))))
        assertTrue(a.chemins.isEmpty())
        assertTrue(a.vide)
        assertTrue(CheminMontage.ecarts(planDuJour(), a).isEmpty())
        assertTrue(CheminMontage.deduit(CheminMontage.Faits()).isEmpty())
        assertEquals(emptyList<Any>(), CheminMontage.json(emptyList(), planDuJour()).toList())
        // A file or the test generator: no hardware, no path.
        assertTrue(activite(Lectures(sdr = o("recepteur", "fichier", "actif", true))).chemins.isEmpty())
    }

    @Test fun `le noeud dont le matériel n'est pas annoncé est reconnu par le nom du récepteur`() {
        assertEquals("pluto", CheminMontage.carte("noeud", "SDR du SatMe-Node · PlutoSDR Rev.C", ""))
        assertEquals("bladerf", CheminMontage.carte("noeud", "", "bladerf"))
        assertEquals("autre", CheminMontage.carte("noeud", "", ""))
        assertNull(CheminMontage.carte("generateur", "", ""))
    }

    @Test fun `un écart absent si le plan est complet et que le Pluto est sur le node`() {
        val b = Montage.Bati("p"); val pc = b.ajoute("pc"); val pl = b.ajoute("pluto"); val nd = b.ajoute("satme-node"); val pa = b.ajoute("parabole-qo100"); val lnb = b.ajoute("lnb-pll")
        b.relie(pa, "lnb", lnb, "entree"); b.relie(lnb, "sortie", pl, "rx"); b.relie(pl, "usb", nd, "usb"); b.relie(nd, "lan", pc, "lan")
        val a = activite(lectureNoeud().let { Lectures(it.etat, it.sdr, it.datv.also { d -> d!!.remove("erreur") }, qo100 = it.qo100, conversion = bandes(poste = false)) })
        assertTrue(CheminMontage.ecarts(b.chaine(), a).toString(), CheminMontage.ecarts(b.chaine(), a).isEmpty())
        val al = ActiviteMontage.allume(b.chaine(), a)
        assertFalse(al.liens.values.any { it == ActiviteMontage.Etat.REPOS })
    }
}
