/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.io.File

/**
 * The probe for the box (not SatMe-PC): lists the Mirabox N3's hidraw nodes, opens it, sets the light, puts the
 * numbers 1 to 6 on the screens (saved as PNG too), prints every event for [secondes] seconds, then clears and closes.
 * Usage: `java -cp "DOSSIER_LIB/(étoile)" fr.f4ioz.satcombo.pc.SondeBoitierKt [secondes] [dossier des PNG]`.
 * Touches only 6603:1003; no network, no station.
 */
fun main(args: Array<String>) {
    val secondes = args.getOrNull(0)?.toIntOrNull() ?: 60
    val dossier = File(args.getOrNull(1) ?: (System.getProperty("user.home") + "/Documents/essai-boitier-n3"))
    System.setProperty("java.awt.headless", "true")
    val noeuds = HidrawLinux.cherche(ProtocoleMirabox.VENDEUR, ProtocoleMirabox.PRODUIT)
    noeuds.forEach { println("nœud ${it.chemin} canal constructeur=${it.canalConstructeur} droits=${HidrawLinux.diagnostic(it) ?: "ok"} (${it.nom})") }
    val b = try { OuvreurMiraboxLinux.ouvre(60) } catch (e: BoitierAbsent) { println("boîtier absent"); return }
    catch (e: BoitierSansDroits) { println("pas de droits sur ${e.message}. Règle udev :\n  " + HidrawLinux.regleUdev()); return }
    catch (e: BoitierOccupe) { println("boîtier tenu par un autre programme"); return }
    println("ouvert : ${b.description}")
    try {
        b.efface(null)
        for (i in 0 until b.description.touchesEcran) {
            val im = IconesBoitier.touche(IconesBoitier.Glyphe.AUCUN, "${i + 1}", "écran $i", IconesBoitier.CYAN)
            IconesBoitier.png(im, File(dossier, "ecran-${i + 1}.png"))
            b.afficher(i, im)
        }
        for (p in listOf(100, 20, 60)) { b.luminosite(p); Thread.sleep(600) }
        println("Appuyez sur les touches, tournez et appuyez les molettes ($secondes s)…")
        val fin = System.currentTimeMillis() + secondes * 1000L
        while (System.currentTimeMillis() < fin && b.connecte) {
            val e = b.prochain(200) ?: continue
            println(when (e) {
                is BoitierTouches.Evenement.Touche -> "touche ${e.index} " + if (e.appuyee) "appuyée" else "relâchée"
                is BoitierTouches.Evenement.Rotation -> "molette ${e.rotatif} tourne " + (if (e.crans > 0) "→ (+)" else "← (−)")
                is BoitierTouches.Evenement.Appui -> "molette ${e.rotatif} " + if (e.appuye) "enfoncée" else "relâchée"
            })
        }
    } finally {
        runCatching { b.efface(null) }
        b.close()
        println("fermé")
    }
}
