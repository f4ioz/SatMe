package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertTrue
import org.junit.Test

class AppelantsNotesPageTest {
    /** A station written to the log lately is not offered again in « Qui appeler maintenant », and the card says what was noted. */
    @Test fun `la liste des stations a appeler ecarte les stations notees`() {
        assertTrue(PagePc.HTML.contains("l = l.filter(x => !x.e.note);"))
        assertTrue(Ft8EmissionJs.HTML.contains("id=\"f8q-notes\""))
        assertTrue(Ft8EmissionJs.CODE.contains("'Noté : '"))
    }

    /** The decoded list has a LOS column kept up to date, stations worked in this pass are underlined green, and « Qui appeler » has its filters in one menu. */
    @Test fun `colonne LOS, soulignement vert du passage et filtres en menu`() {
        val h = PagePc.HTML
        assertTrue(h.contains("td class=\"petit f8-los\"") && h.contains("function f8LosMaj()"))
        assertTrue(h.contains("class=\"f8-passage\"") && h.contains(".f8-passage { text-decoration:underline; text-decoration-color:var(--ok)"))
        assertTrue(h.contains("id=\"8-op-fl\"") && h.contains("Filtres ▾"))
        for (id in listOf("8-op-tri", "8-op-neuf", "8-op-pays", "8-op-carre", "8-op-vu", "8-op-vu-l", "8-op-sat")) assertTrue(id, h.contains("id=\"$id\""))
    }

    /** « On m'appelle » keeps only the callers the engine's pile still holds, and never a station whose last message closes the contact (RR73, 73). */
    @Test fun `on m'appelle n'affiche pas les contacts termines`() {
        val c = Ft8EmissionJs.CODE
        assertTrue(c.contains("const encore = pileOn ? new Set((X.pile.appelants || [])"))
        assertTrue(c.contains("const clos = e => /(^|\\s)(RR73|73)$/.test("))
        assertTrue(c.contains("!clos(e) && (!encore || encore.has(baseDe(e.de)))"))
    }
}
