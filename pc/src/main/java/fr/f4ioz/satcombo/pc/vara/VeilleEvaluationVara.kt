/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * An unregistered VARA shows, now and then, its window « Free Trial Version Restriction » with two buttons: « Buy
 * Now » and « Continue to Evaluate ». While SatMe runs the modem, this watch presses « Continue to Evaluate » for the
 * operator, the choice the author's window itself offers; the trial's limits stay as they are, and a registered
 * VARA never shows the window. (Taken from TellusMe's, where it was asked on 23/11/2026.)
 *
 * The button's place is read in the program's own form description, so that nothing is guessed from a picture; the
 * click goes through `xdotool` (X11), the pointer put back where it was. Without the button found, or without
 * `xdotool`, nothing is clicked and the operator is told.
 */
class VeilleEvaluationVara(private val exe: File, private val vivante: () -> Boolean, private val note: (String) -> Unit) {
    /** The centre of « Continue to Evaluate » as fractions of the window's client area, null when the form is not found. */
    internal val centre: Pair<Double, Double>? = runCatching { centreDuBouton(exe.readBytes()) }.getOrNull()

    fun lance() {
        if (centre == null) { note("Fenêtre d'évaluation de VARA : bouton introuvable dans ${exe.name}, elle ne sera pas validée toute seule."); return }
        if (System.getenv("DISPLAY").isNullOrEmpty() || commande("xdotool", "version") == null) { note("Fenêtre d'évaluation de VARA : xdotool absent (ou pas d'écran X11), elle ne sera pas validée toute seule."); return }
        Thread({
            while (vivante()) {
                runCatching { passe() }
                Thread.sleep(2_000)
            }
        }, "vara-evaluation").apply { isDaemon = true; start() }
    }

    private fun commande(vararg c: String): String? = runCatching {
        val p = ProcessBuilder(*c).redirectErrorStream(true).start()
        p.outputStream.close()
        val t = p.inputStream.bufferedReader().readText()
        if (p.waitFor(5, TimeUnit.SECONDS)) t else { p.destroyForcibly(); null }
    }.getOrNull()

    private fun passe() {
        val (fx, fy) = centre ?: return
        val ids = commande("xdotool", "search", "--onlyvisible", "--name", "^$TITRE") ?: return
        for (id in ids.lineSequence().map { it.trim() }.filter { it.matches(Regex("\\d+")) }) {
            val g = commande("xdotool", "getwindowgeometry", "--shell", id) ?: continue
            val l = Regex("WIDTH=(\\d+)").find(g)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val h = Regex("HEIGHT=(\\d+)").find(g)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (l < 200 || h < 150) continue
            commande("xdotool", "mousemove", "--window", id, (l * fx).toInt().toString(), (h * fy).toInt().toString(), "click", "1", "mousemove", "restore")
            note("Fenêtre d'évaluation de VARA validée (« Continue to Evaluate »).")
            Thread.sleep(1_500)
        }
    }

    companion object {
        const val TITRE = "Free Trial Version Restriction"
        private const val BOUTON = "Continue to Evaluate"

        private fun cherche(b: ByteArray, m: ByteArray, de: Int, a: Int = b.size): Int {
            var i = de
            while (i <= minOf(a, b.size) - m.size) { var k = 0; while (k < m.size && b[i + k] == m[k]) k++; if (k == m.size) return i; i++ }
            return -1
        }
        private fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
        private fun i32(b: ByteArray, i: Int) = u16(b, i) or (u16(b, i + 2) shl 16)

        /**
         * In a VB6 program's form description: after the button's caption, property 04 holds left, top, width, height
         * (twips, 16 bits each); after the form's name, property 35 holds the client area's left, top, width, height
         * (32 bits each).
         */
        fun centreDuBouton(b: ByteArray): Pair<Double, Double>? {
            val i = cherche(b, (BOUTON + "\u0000").toByteArray(Charsets.US_ASCII), 0); if (i < 0) return null
            val apres = i + BOUTON.length + 1
            val k = (apres until minOf(apres + 8, b.size - 9)).firstOrNull { b[it].toInt() == 0x04 } ?: return null
            val gauche = u16(b, k + 1); val haut = u16(b, k + 3); val larg = u16(b, k + 5); val haut2 = u16(b, k + 7)
            var f = -1; var c = cherche(b, "Form1\u0000".toByteArray(Charsets.US_ASCII), maxOf(0, i - 400), i)
            while (c >= 0) { f = c; c = cherche(b, "Form1\u0000".toByteArray(Charsets.US_ASCII), c + 1, i) }
            if (f < 0) return null
            val p = (f + 6 until minOf(f + 22, b.size - 17)).firstOrNull { b[it].toInt() == 0x35 } ?: return null
            val cl = i32(b, p + 9); val ch = i32(b, p + 13)
            if (cl !in 1_000..40_000 || ch !in 1_000..40_000 || larg !in 200..cl || haut2 !in 100..ch) return null
            val x = (gauche + larg / 2.0) / cl; val y = (haut + haut2 / 2.0) / ch
            return if (x in 0.05..0.95 && y in 0.05..0.95) x to y else null
        }
    }
}
