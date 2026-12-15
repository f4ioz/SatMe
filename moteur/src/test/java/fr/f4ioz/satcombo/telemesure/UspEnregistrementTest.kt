package fr.f4ioz.satcombo.telemesure

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * A real recording through the packet receiver (set USP_WAV to a mono 16-bit WAV, USP_DEBITS to « 2400,9600 »): prints what the USP reader
 * finds. Skipped when USP_WAV is not set (the CI has no recording).
 */
class UspEnregistrementTest {
    @Test fun un_enregistrement_reel_est_lu_si_on_en_donne_un() {
        val chemins = (System.getenv("USP_WAV") ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() && File(it).exists() }
        assumeTrue(chemins.isNotEmpty())
        val sortie = StringBuilder()
        for (chemin in chemins) {
            val octets = File(chemin).readBytes()
            // A standard 44-byte header; the rate at offset 24.
            val rate = (octets[24].toInt() and 0xFF) or ((octets[25].toInt() and 0xFF) shl 8) or ((octets[26].toInt() and 0xFF) shl 16)
            val n = (octets.size - 44) / 2
            val pcm = ShortArray(n) { ((octets[44 + 2 * it].toInt() and 0xFF) or (octets[45 + 2 * it].toInt() shl 8)).toShort() }
            sortie.append(File(chemin).name).append("\n")
            for (debit in (System.getenv("USP_DEBITS") ?: "2400,9600").split(',').map { it.trim().toInt() }) {
                val r = RecepteurPaquets(null)
                r.contexte = { RecepteurPaquets.Contexte(essai = true) }
                r.debit = debit
                var k = 0
                while (k < n) { val m = minOf(2048, n - k); r.traiteSon(pcm.copyOfRange(k, k + m), m, rate); k += m }
                val e = r.etat
                sortie.append("  débit $debit : bits ${e.bits}, trames ${e.trames}, crc faux ${e.crcFaux}, USP ${e.uspTrames} trames / ${e.uspEchecs} mots sans trame\n")
                r.trames.take(5).forEach { sortie.append("     ${it.format} ${it.octets.size} octets : ${it.hex().take(80)}\n") }
            }
        }
        File("/tmp/usp-enregistrement.txt").writeText(sortie.toString())
    }
}
