/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The guard of the VARA SAT page (/vara-sat), after TellusMe's PageVaraTest: what it asks the server, and that only a click may make the modem transmit. */
class PageVaraSatTest {
    private val js = String(PageVaraSat.sert("GET", "/vara-sat/page.js")!!.corps, Charsets.UTF_8)
    private val html = String(PageVaraSat.sert("GET", "/vara-sat")!!.corps, Charsets.UTF_8)

    @Test fun `la page et son script seulement`() {
        assertNotNull(PageVaraSat.sert("GET", "/vara-sat/"))
        assertEquals("text/javascript; charset=utf-8", PageVaraSat.sert("GET", "/vara-sat/page.js")!!.type)
        for (c in listOf("/vara-sat/page.html", "/vara-sat/../page.html", "/vara-sat/PageVaraSat.class", "/vara-satx", "/vara-sat/autre.js")) assertNull(c, PageVaraSat.sert("GET", c))
        assertNull(PageVaraSat.sert("POST", "/vara-sat"))
        // Its own script, nothing from elsewhere, nothing inline.
        assertEquals(1, Regex("<script").findAll(html).count()); assertTrue(html.contains("<script src=\"/vara-sat/page.js\"></script>"))
        assertFalse(html.contains("http://") || html.contains("https://")); assertFalse(Regex("\\son[a-z]+=").containsMatchIn(html))
    }

    @Test fun `seules ces routes, et l emission sur un clic`() {
        // Every route the page names; the emission ones only through « emets » (directly, or through « ouvre », which confirms the air first).
        assertEquals(setOf("api/vara", "api/vara/spectre", "api/vara/", "api/vara/session/stop", "api/vara/fichier/stop", "api/vara/fichier",
            "api/vara/winlink/compte", "api/vara/winlink/oublie", "api/vara/winlink/passerelle", "api/vara/winlink/depose", "api/vara/winlink/efface",
            "api/vara/winlink/message", "api/vara/winlink/piece", "api/qo100/accorde"), Regex("'(api/[a-z0-9/]+)'").findAll(js).map { it.groupValues[1] }.toSet())
        val directs = Regex("emets\\('([a-z/]+)'").findAll(js).map { it.groupValues[1] }.toSet()
        val ouverts = Regex("ouvre\\('([a-z/]+)'").findAll(js).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("session/prolonge", "texte", "fichier/envoie"), directs)
        assertEquals(setOf("session/ouvre", "winlink/connecte"), ouverts)
        assertEquals(VaraSatPc.ROUTES_EMISSION.toSet(), (directs + ouverts).map { "/api/vara/$it" }.toSet())
        // « emets » is written in a click handler, or once in « ouvre », which only click handlers call.
        for (l in js.lines().filter { it.contains("emets(") && !it.startsWith("const emets") }) assertTrue(l, Regex("^\\$\\('[a-z-]+'\\)\\.onclick = |^  return emets\\(chemin, p\\);$").containsMatchIn(l))
        for (l in js.lines().filter { Regex("\\bouvre\\(").containsMatchIn(it) && !it.startsWith("function ouvre") }) assertTrue(l, Regex("^\\$\\('[a-z-]+'\\)\\.onclick = \\(\\) => ouvre\\('").containsMatchIn(l))
        // No key sends anything, nothing waits to send: the timers only read.
        for (m in listOf("keydown", "keyup", "keypress", "onsubmit", "setTimeout(", "<form")) { assertFalse(m, js.contains(m)); assertFalse(m, html.contains(m)) }
        for (l in js.lines().filter { it.contains("setInterval(") }) assertFalse(l, l.contains("ecris(") || l.contains("emets(") || l.contains("ouvre("))
        assertFalse(js.substringAfter("function sonde()").substringBefore("\n").contains("ecris("))
        // STOP asks nothing before stopping; on the air, the session asks a confirmation first.
        assertTrue(js.contains("\$('stop').onclick = () => ecris('api/vara/session/stop', {}).then(dis);"))
        assertTrue(js.substringAfter("function ouvre(chemin, p) {").substringBefore("\n}").contains("confirm("))
        assertTrue(js.contains("\$('plus').onclick = () => emets('session/prolonge', { min: '10' });"))
        // A file leaves on its button's click only; choosing it, or stopping one, sends nothing on its own.
        assertTrue(js.contains("\$('envoie-fichier').onclick = () => emets('fichier/envoie', { nom: E.pret.nom }, E.pret.octets)"))
        for (l in js.lines().filter { it.contains("choix').onchange") || it.contains("fichiers').onclick") }) assertFalse(l, l.contains("emets("))
        assertTrue(html.contains("<input id=\"choix\" type=\"file\" hidden>"))
        // Winlink: the connection is a click; reading, writing, the account and tuning the receiver never transmit.
        assertTrue(js.contains("\$('wl-connecte').onclick = () => ouvre('winlink/connecte', { passerelle: \$('wl-pass').value });"))
        for (l in js.lines().filter { it.contains("winlink/") && !it.contains("winlink/connecte") }) assertFalse(l, l.contains("emets(") || l.contains("ouvre("))
        // The Winlink password: a password field, sent once in the request's body (not its address), the field emptied at once; never stored by the page.
        assertTrue(html.contains("<input id=\"wl-mdp\" type=\"password\" maxlength=\"64\" autocomplete=\"off\""))
        assertTrue(js.contains("\$('wl-mdp-ok').onclick = () => { const m = \$('wl-mdp').value; \$('wl-mdp').value = ''; ecris('api/vara/winlink/compte', {}, new URLSearchParams({ mdp: m }).toString()).then(dis); };"))
        assertEquals(1, Regex("wl-mdp'\\)\\.value").findAll(js).count() - 1)
        for (m in listOf("localStorage", "console.")) assertFalse(m, js.contains(m))
        // The modem's commands are the server's business: the page names none.
        for (m in listOf("CONNECT ", "CQFRAME", "LISTEN ON", "PTT ON", "TUNE")) assertFalse(m, js.contains(m))
    }
}
