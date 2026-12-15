package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A CSS id selector cannot start with a digit (`#8-liste` throws a SyntaxError in querySelector). Seen 07/12: the FT8 tab
 * threw it every second. The page's ids that start with a digit are reached by `g('8-liste')`, never by `#8…`.
 */
class SelecteursCssTest {
    @Test fun aucun_selecteur_id_ne_commence_par_un_chiffre() {
        val dossier = File("src/main/java/fr/f4ioz/satcombo/demo")
        val motif = Regex("""querySelector(All)?\(\s*['"`][^'"`]*#[0-9]""")
        val fautes = dossier.walk().filter { it.isFile && it.name.endsWith(".kt") }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, l -> if (motif.containsMatchIn(l)) "${f.name}:${i + 1}: ${l.trim().take(120)}" else null }
        }.toList()
        assertTrue(fautes.joinToString("\n"), fautes.isEmpty())
    }
}
