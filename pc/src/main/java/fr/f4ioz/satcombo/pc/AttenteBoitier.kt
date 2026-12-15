/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.pc.MascottesBoitier.Humeur
import fr.f4ioz.satcombo.pc.MascottesBoitier.Qui
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.util.Random

/**
 * The key box's waiting screen: when no application's page has the focus, the six screens spell S A T / M E and a small
 * satellite, and now and then the three mascots, Gamma, Kepler and Doppler, parade across the keys in a short scene
 * (a stage of 3 × 2 keys drawn as one picture, then cut in six). Light humour, never at a fact's expense.
 */
object AttenteBoitier {
    const val TUILE = ProtocoleMirabox.IMAGE
    const val L = TUILE * 3
    const val H = TUILE * 2
    private val ROW = doubleArrayOf(42.0, 106.0)
    private const val ECHELLE = 0.84

    val FOND_HAUT = Color(0x0B1730); val FOND_BAS = Color(0x1B2A48)
    val MARQUE_1 = Color(0x3FE0C8); val MARQUE_2 = Color(0xA57BFF)

    private fun lerp(a: Double, b: Double, u: Double) = a + (b - a) * u
    private fun borne(u: Double) = u.coerceIn(0.0, 1.0)
    private fun lisse(u: Double) = borne(u).let { it * it * (3 - 2 * it) }
    /** Position from [x0] at [t0] to [x1] at [t1], smoothly. */
    private fun pos(t: Double, t0: Double, t1: Double, x0: Double, x1: Double) = lerp(x0, x1, lisse((t - t0) / (t1 - t0)))
    private fun lineaire(t: Double, t0: Double, t1: Double, x0: Double, x1: Double) = lerp(x0, x1, borne((t - t0) / (t1 - t0)))

    // ------------------------------------------------------------------ the letters
    private fun nouvelleToile(): Pair<BufferedImage, Graphics2D> {
        val img = BufferedImage(L, H, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        return img to g
    }

    /** The dark tile of key [i] on the stage: a gradient and the brand's thin border. */
    private fun fondTuile(g: Graphics2D, i: Int) {
        val x = (i % 3) * TUILE; val y = (i / 3) * TUILE
        g.paint = GradientPaint(0f, y.toFloat(), FOND_HAUT, 0f, (y + TUILE).toFloat(), FOND_BAS); g.fillRect(x, y, TUILE, TUILE)
        g.color = Color(0x3FE0C8, false).let { Color(63, 224, 200, 110) }; g.stroke = java.awt.BasicStroke(1f); g.draw(RoundRectangle2D.Double(x + 1.0, y + 1.0, TUILE - 3.0, TUILE - 3.0, 8.0, 8.0))
    }

    private fun lettre(g: Graphics2D, c: String, i: Int, attenue: Boolean) {
        val x = (i % 3) * TUILE; val y = (i / 3) * TUILE
        val f = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(46f); g.font = f
        val fm = g.fontMetrics; val w = fm.stringWidth(c)
        val px = x + (TUILE - w) / 2f; val py = y + (TUILE + fm.ascent - fm.descent) / 2f
        // A soft shadow, then the brand's gradient, so the letter reads from across the desk.
        g.color = Color(0, 0, 0, 110); g.drawString(c, px + 1.5f, py + 1.5f)
        g.paint = if (attenue) GradientPaint(px, py - 34f, MARQUE_1.darker(), px + w, py, MARQUE_2.darker()) else GradientPaint(px, py - 34f, MARQUE_1, px + w, py, MARQUE_2)
        g.drawString(c, px, py)
    }

    /** The mini-satellite of the sixth key: an orbit, two panels, a star. */
    private fun petitSatellite(g: Graphics2D, i: Int) {
        val cx = (i % 3) * TUILE + 32.0; val cy = (i / 3) * TUILE + 34.0
        g.stroke = java.awt.BasicStroke(1.4f); g.color = Color(165, 123, 255, 170)
        g.draw(java.awt.geom.Arc2D.Double(cx - 25, cy - 13, 50.0, 26.0, 20.0, 240.0, java.awt.geom.Arc2D.OPEN))
        val t = g.transform; g.rotate(-0.5, cx, cy)
        g.color = Color(0x2D4FA8); g.fill(RoundRectangle2D.Double(cx - 22, cy - 5, 14.0, 10.0, 2.0, 2.0)); g.fill(RoundRectangle2D.Double(cx + 8, cy - 5, 14.0, 10.0, 2.0, 2.0))
        g.color = Color(0x8FB0FF); g.stroke = java.awt.BasicStroke(.7f); g.drawLine((cx - 15).toInt(), (cy - 5).toInt(), (cx - 15).toInt(), (cy + 5).toInt()); g.drawLine((cx + 15).toInt(), (cy - 5).toInt(), (cx + 15).toInt(), (cy + 5).toInt())
        g.color = Color(0xF2B544); g.fill(RoundRectangle2D.Double(cx - 8, cy - 7, 16.0, 14.0, 4.0, 4.0)); g.color = Color(0xB07A1A); g.stroke = java.awt.BasicStroke(1.2f); g.draw(RoundRectangle2D.Double(cx - 8, cy - 7, 16.0, 14.0, 4.0, 4.0))
        g.color = MARQUE_1; g.fill(Ellipse2D.Double(cx - 2, cy - 2, 4.0, 4.0))
        g.transform = t
        // A star, top right.
        val sx = cx + 22; val sy = cy - 22; val p = Path2D.Double()
        for (k in 0 until 8) { val a = Math.PI / 4 * k; val r = if (k % 2 == 0) 6.0 else 2.0; if (k == 0) p.moveTo(sx + r * Math.cos(a), sy + r * Math.sin(a)) else p.lineTo(sx + r * Math.cos(a), sy + r * Math.sin(a)) }
        p.closePath(); g.color = Color(0xFFC94D); g.fill(p)
    }

    /** The six tiles of « SAT / ME ★ » on a stage of 3 × 2 keys. */
    private fun fondLettres(g: Graphics2D, attenue: Boolean) {
        for (i in 0 until 6) fondTuile(g, i)
        listOf("S", "A", "T", "M", "E").forEachIndexed { i, c -> lettre(g, c, i, attenue) }
        petitSatellite(g, 5)
        if (attenue) { g.color = Color(0, 0, 0, 120); g.fillRect(0, 0, L, H) }
    }

    fun lettres(attenue: Boolean = false): BufferedImage { val (img, g) = nouvelleToile(); fondLettres(g, attenue); g.dispose(); return img }

    /** Key [i]'s 64 × 64 picture cut from the stage. */
    fun tuile(scene: BufferedImage, i: Int): BufferedImage {
        val t = BufferedImage(TUILE, TUILE, BufferedImage.TYPE_INT_RGB)
        t.createGraphics().apply { drawImage(scene, 0, 0, TUILE, TUILE, (i % 3) * TUILE, (i / 3) * TUILE, (i % 3) * TUILE + TUILE, (i / 3) * TUILE + TUILE, null); dispose() }
        return t
    }

    // ------------------------------------------------------------------ small tools for the scenes
    private fun perso(g: Graphics2D, qui: Qui, h: Humeur, x: Double, ligne: Int, t: Double, miroir: Boolean = false, etire: Double = 1.0, dy: Double = 0.0) =
        MascottesBoitier.dessine(g, qui, h, x, ROW[ligne] + dy, ECHELLE, miroir, etire, t)

    /** A speech bubble: [texte] in a small rounded box with its tail, its top at [y], centred on [x] and kept inside the stage. */
    private fun bulle(g: Graphics2D, texte: String, x: Double, y: Double, couleur: Color = Color.WHITE, encre: Color = Color(0x0B1730), taille: Float = 10f) {
        g.font = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(taille); val fm = g.fontMetrics
        val w = fm.stringWidth(texte) + 8.0; val h = fm.height + 1.0
        val bx = (x - w / 2).coerceIn(2.0, L - w - 2.0)
        g.color = couleur; g.fill(RoundRectangle2D.Double(bx, y, w, h, 8.0, 8.0))
        val tail = Path2D.Double(); val tx = x.coerceIn(bx + 6, bx + w - 6)
        tail.moveTo(tx - 3, y + h - .5); tail.lineTo(tx + 1, y + h + 4.0); tail.lineTo(tx + 4, y + h - .5); tail.closePath(); g.fill(tail)
        g.color = encre; g.drawString(texte, (bx + 4).toFloat(), (y + fm.ascent + .5).toFloat())
    }

    private fun notes(g: Graphics2D, x: Double, y: Double, t: Double) { g.font = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(12f); g.color = Color(0xFFC94D); g.drawString("♪", (x + 6 * Math.sin(t * 3)).toFloat(), (y - (t * 14) % 14).toFloat()) }

    // ------------------------------------------------------------------ the scenes
    /** A scene: a name, how long it lasts, and its drawing at time t (seconds) with the words in the user's language. */
    class Scene(val nom: String, val duree: Double, val dessine: (Graphics2D, Double, (String) -> String) -> Unit)

    val SCENES: List<Scene> = listOf(
        // Kepler looks for his antenna; Gamma comes by wearing it.
        Scene("antenne", 10.0) { g, t, tx ->
            val kx = pos(t, 0.0, 3.5, 24.0, 96.0)
            perso(g, Qui.KEPLER, if (t < 3.5) Humeur.REFLECHIT else if (t < 6.8) Humeur.SURPRIS else Humeur.CONTENT, kx, 0, t)
            if (t in 0.4..3.6) bulle(g, tx("bn3_at_antenne1"), kx, 3.0)
            if (t >= 3.0) {
                val gx = pos(t, 3.0, 6.0, 215.0, 96.0)
                perso(g, Qui.GAMMA, if (t > 8.2) Humeur.CLIN else Humeur.RIT, gx, 1, t, miroir = t < 6.0)
                val a = Path2D.Double(); a.moveTo(gx + 8, ROW[1] - 15); a.lineTo(gx + 14, ROW[1] - 25); a.lineTo(gx + 19, ROW[1] - 26)
                g.color = Color(0xB07A1A); g.stroke = java.awt.BasicStroke(2f); g.draw(a); g.color = Color(0xFF6FAE); g.fill(Ellipse2D.Double(gx + 19 - 2.4, ROW[1] - 26 - 2.4, 4.8, 4.8))
                if (t in 4.5..7.0) bulle(g, tx("bn3_at_antenne2"), gx, 68.0)
            }
            if (t in 7.0..9.8) bulle(g, tx("bn3_at_antenne3"), kx, 3.0)
        },
        // Doppler goes by sliding: stretched, blue waves ahead, red behind, and his « Vroum ! » changes pitch.
        Scene("doppler", 9.0) { g, t, tx ->
            val dx = pos(t, 1.0, 4.2, -40.0, 232.0)
            val roule = t in 1.0..4.2
            perso(g, Qui.KEPLER, if (t in 1.5..4.5) Humeur.SURPRIS else if (t > 8.2) Humeur.CONTENT else Humeur.REFLECHIT, 28.0, 1, t)
            perso(g, Qui.GAMMA, if (t in 1.5..4.5) Humeur.OUPS else Humeur.RIT, 164.0, 1, t, miroir = true)
            if (roule) {
                perso(g, Qui.DOPPLER, Humeur.RIT, dx, 0, t, etire = 1.6)
                val u = borne((dx + 40) / 272.0); val taille = (9 + 5 * Math.sin(Math.PI * u)).toFloat()
                bulle(g, tx("bn3_at_vroum"), dx, 3.0, couleur = if (u < .5) MascottesBoitier.BLEU else MascottesBoitier.ROUGE, encre = Color.WHITE, taille = taille)
            }
            if (t in 5.0..8.0) bulle(g, tx("bn3_at_ouf"), 28.0, 68.0)
        },
        // Gamma measures everything and raises a sign: ROS 1.0.
        Scene("ros", 10.0) { g, t, tx ->
            perso(g, Qui.KEPLER, if (t > 3) Humeur.CONTENT else Humeur.NEUTRE, 28.0, 0, t)
            perso(g, Qui.DOPPLER, if (t > 3) Humeur.RIT else Humeur.NEUTRE, 164.0, 0, t, miroir = true)
            perso(g, Qui.GAMMA, if (t in 7.5..9.8) Humeur.CLIN else Humeur.CONTENT, 96.0, 1, t)
            val mont = lisse((t - 1.0) / 1.5); val py = 72 - mont * 46
            if (mont > 0) {
                g.color = Color(0xB07A1A); g.stroke = java.awt.BasicStroke(2f); g.drawLine(80, ROW[1].toInt() - 8, 80, py.toInt() + 18); g.drawLine(112, ROW[1].toInt() - 8, 112, py.toInt() + 18)
                g.color = Color(0xF5F7FA); g.fill(RoundRectangle2D.Double(68.0, py, 56.0, 24.0, 6.0, 6.0)); g.color = Color(0x2A7FAF); g.stroke = java.awt.BasicStroke(1.5f); g.draw(RoundRectangle2D.Double(68.0, py, 56.0, 24.0, 6.0, 6.0))
                val (a, b) = tx("bn3_at_ros").split('|').let { it[0] to it.getOrElse(1) { "" } }
                g.font = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(9f); g.color = Color(0x2A7FAF); g.drawString(a, (96 - g.fontMetrics.stringWidth(a) / 2).toFloat(), (py + 10).toFloat())
                g.font = g.font.deriveFont(14f); g.color = Color(0x0B1730); g.drawString(b, (96 - g.fontMetrics.stringWidth(b) / 2).toFloat(), (py + 21.5).toFloat())
            }
            if (t in 4.0..7.0) bulle(g, tx("bn3_at_parfait"), 28.0, 3.0)
        },
        // Doppler passes Kepler, who shouts that he is never late: the Earth turns too fast.
        Scene("retard", 14.0) { g, t, tx ->
            val kx = lineaire(t, 0.0, 12.5, 22.0, 176.0)
            perso(g, Qui.KEPLER, if (t >= 5.5) Humeur.SURPRIS else Humeur.NEUTRE, kx, 0, t)
            perso(g, Qui.GAMMA, if (t > 12) Humeur.CLIN else if (t > 8) Humeur.RIT else Humeur.CONTENT, 96.0, 1, t)
            if (t in 3.0..5.2) {
                val dx = pos(t, 3.0, 5.2, -40.0, 232.0)
                perso(g, Qui.DOPPLER, Humeur.RIT, dx, 0, t, etire = 1.6)
                bulle(g, tx("bn3_at_vroum"), dx, 3.0, couleur = if (dx < 96) MascottesBoitier.BLEU else MascottesBoitier.ROUGE, encre = Color.WHITE)
            }
            val morceaux = tx("bn3_at_retard").split('|')
            val k = ((t - 5.6) / 1.5).toInt()
            if (t >= 5.6 && k in morceaux.indices) bulle(g, morceaux[k], kx, 3.0, taille = 10f)
        },
        // Gamma and Kepler cross on two rows; Gamma winks.
        Scene("croisement", 10.0) { g, t, tx ->
            val gx = pos(t, 0.5, 8.5, 24.0, 170.0); val kx = pos(t, 0.5, 8.5, 170.0, 24.0)
            perso(g, Qui.GAMMA, if (t in 3.8..6.0) Humeur.CLIN else Humeur.CONTENT, gx, 0, t, dy = 2 * Math.sin(t * 7))
            perso(g, Qui.KEPLER, if (t in 5.0..7.5) Humeur.RIT else Humeur.NEUTRE, kx, 1, t, miroir = true, dy = 2 * Math.sin(t * 7 + 1))
            if (t in 3.2..5.6) bulle(g, tx("bn3_at_salut"), gx, 3.0)
            if (t in 5.2..7.6) bulle(g, tx("bn3_at_he"), kx, 68.0)
        },
        // The parade: all three in a serpentine along the keys, Doppler last, with a tune.
        Scene("cortege", 14.0) { g, t, _ ->
            val u = t / 12.5
            fun place(d: Double): Triple<Double, Int, Boolean>? {
                val v = u - d; if (v < 0 || v > 1) return null
                return if (v <= .5) Triple(lerp(-30.0, 222.0, v / .5), 0, false) else Triple(lerp(222.0, -30.0, (v - .5) / .5), 1, true)
            }
            listOf(Triple(Qui.DOPPLER, .26, Humeur.RIT), Triple(Qui.KEPLER, .13, Humeur.CONTENT), Triple(Qui.GAMMA, 0.0, Humeur.RIT)).forEachIndexed { k, (q, d, h) ->
                place(d)?.let { (x, l, m) ->
                    perso(g, q, h, x, l, t, miroir = m, dy = 2.5 * Math.sin(t * 8 + k * 2), etire = if (q == Qui.DOPPLER) 1.25 else 1.0)
                    if (q == Qui.GAMMA) notes(g, x + 14, ROW[l] - 20, t)
                }
            }
        },
        // Quiet: Kepler and Doppler sleep, Gamma asks for silence; Doppler wakes with a start.
        Scene("dodo", 10.0) { g, t, tx ->
            perso(g, Qui.KEPLER, Humeur.DORT, 28.0, 0, t)
            perso(g, Qui.DOPPLER, if (t > 7) Humeur.SURPRIS else Humeur.DORT, 164.0, 1, t, miroir = true)
            perso(g, Qui.GAMMA, if (t > 8.5) Humeur.CLIN else Humeur.CONTENT, 96.0, 1, t)
            if (t in 1.0..6.0) bulle(g, tx("bn3_at_chut"), 96.0, 68.0)
            if (t in 7.0..9.5) bulle(g, tx("bn3_at_hein"), 164.0, 68.0)
        },
    )

    /** The whole stage of [scene] at time [t] (seconds). */
    fun scene(scene: Scene, t: Double, textes: (String) -> String): BufferedImage {
        val (img, g) = nouvelleToile()
        for (i in 0 until 6) fondTuile(g, i)
        scene.dessine(g, t, textes)
        g.dispose()
        return img
    }
}

/** What the waiting screen reads of the settings, live. */
interface ReglagesAttente {
    val actif: Boolean
    val anime: Boolean
    /** `rare`, `normal` or `souvent`. */
    val frequence: String
    val luminosite: Int
    /** Minutes without a page after which the screen dims to a fixed, dim « SAT ME » (0: never). */
    val attenueApresMin: Int
    /** Minutes after which it goes off (0: never). */
    val eteintApresMin: Int
}

/**
 * The waiting screen's life: « SAT ME » at rest; every 30 to 90 s (the frequency's setting) a short scene of the mascots; after
 * the dimming delay a fixed dim « SAT ME », then dark. [cadre] gives the pictures to show now, or null when nothing changed since the last
 * call: at most [FPS] frames a second, and only a still picture at rest (the box is not kept busy for nothing).
 */
class EcranAttente(
    private val reglages: ReglagesAttente,
    private val textes: (String) -> String,
    private val hasard: Random = Random(),
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    enum class Phase { REPOS, SCENE, ATTENUE, ETEINT, DESACTIVE }
    class Cadre(val phase: Phase, val scene: String?, val tuiles: Array<BufferedImage?>, val luminosite: Int)

    companion object {
        const val FPS = 5
        const val LUM_ATTENUE = 6
        const val MS_PAR_IMAGE = 1000 / FPS
    }

    @Volatile private var debut = horloge()
    private var sceneEnCours: AttenteBoitier.Scene? = null
    private var sceneDebut = 0L
    private var derniere: AttenteBoitier.Scene? = null
    private var prochaine = 0L
    private var cle = ""
    private var dernierMs = 0L
    private val fixe by lazy { AttenteBoitier.lettres(false) }
    private val fixeAttenue by lazy { AttenteBoitier.lettres(true) }

    private fun repos(premier: Boolean): Long {
        val (a, b) = when (reglages.frequence) { "souvent" -> 15 to 40; "rare" -> 120 to 300; else -> 30 to 90 }
        val (lo, hi) = if (premier) (a / 2).coerceAtLeast(8) to (a / 2 + 12) else a to b
        return (lo + hasard.nextInt(hi - lo + 1)) * 1000L
    }

    /** Starts over: a key pressed, the waiting screen just taken. Brightness and animation begin again. */
    fun reveil() {
        val m = horloge(); debut = m; sceneEnCours = null; prochaine = m + repos(true); cle = ""; derniereLum = -1
    }

    /** The waiting screen leaves (an application has the focus): the next call starts afresh. */
    fun arret() { sceneEnCours = null; cle = ""; derniereLum = -1 }

    /** The phase now, and which scene if one is playing. */
    fun phase(): Phase = phaseA(horloge())

    private fun phaseA(m: Long): Phase {
        if (!reglages.actif) return Phase.DESACTIVE
        val min = (m - debut) / 60_000
        if (reglages.eteintApresMin > 0 && min >= reglages.eteintApresMin) return Phase.ETEINT
        if (reglages.attenueApresMin > 0 && min >= reglages.attenueApresMin) return Phase.ATTENUE
        return if (sceneEnCours != null) Phase.SCENE else Phase.REPOS
    }

    fun cadre(): Cadre? {
        val m = horloge()
        // A scene begins, goes on, ends.
        if (reglages.actif && reglages.anime && (reglages.attenueApresMin <= 0 || (m - debut) / 60_000 < reglages.attenueApresMin)) {
            val s = sceneEnCours
            if (s == null && m >= prochaine && prochaine > 0) {
                val choix = AttenteBoitier.SCENES.filter { it !== derniere }; sceneEnCours = choix[hasard.nextInt(choix.size)]; derniere = sceneEnCours; sceneDebut = m
            } else if (s != null && (m - sceneDebut) / 1000.0 >= s.duree) { sceneEnCours = null; prochaine = m + repos(false) }
            if (prochaine == 0L) prochaine = m + repos(true)
        } else sceneEnCours = null
        val phase = phaseA(m)
        val lum = if (phase == Phase.ATTENUE) LUM_ATTENUE else reglages.luminosite
        val k = when (phase) {
            Phase.DESACTIVE, Phase.ETEINT -> phase.name
            Phase.ATTENUE -> "A"
            Phase.REPOS -> "R"
            Phase.SCENE -> "S" + sceneEnCours!!.nom + ((m - sceneDebut) / MS_PAR_IMAGE).toInt()
        }
        // Nothing new: nothing sent. A scene's frames come at most FPS a second.
        if (k == cle && lum == derniereLum) return null
        if (phase == Phase.SCENE && m - dernierMs < MS_PAR_IMAGE - 10) return null
        val tuiles: Array<BufferedImage?> = when (phase) {
            Phase.DESACTIVE, Phase.ETEINT -> arrayOfNulls(6)
            Phase.ATTENUE -> Array(6) { AttenteBoitier.tuile(fixeAttenue, it) }
            Phase.REPOS -> Array(6) { AttenteBoitier.tuile(fixe, it) }
            Phase.SCENE -> AttenteBoitier.scene(sceneEnCours!!, ((m - sceneDebut) / MS_PAR_IMAGE) * MS_PAR_IMAGE / 1000.0, textes).let { toile -> Array(6) { AttenteBoitier.tuile(toile, it) } }
        }
        cle = k; derniereLum = lum; dernierMs = m
        return Cadre(phase, sceneEnCours?.nom, tuiles, lum)
    }
    private var derniereLum = -1
}
