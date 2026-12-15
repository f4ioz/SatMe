/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

/**
 * « Tester en émission » (the sound setting's popup), on the operator's click only: SatMe runs « Régler le niveau » (its guards, the
 * data mode, the Tune, the ALC/Po readings, the PTT released and the modes put back at its end), and while the rig gives no power it
 * fixes what it can, one change at a time, trying again after each: (a) the output card switched to the rig's card found by name,
 * (b) the card's ALSA volume unmuted / raised, (c) USB MOD Level set to 50 % (IC-9700, the existing write), (d) the level climb
 * itself. Every change is logged with its before → after and can be put back ([remet]). Caps: [capEtapeMs] keyed per try,
 * [capTotalMs] keyed in all; STOP ([stop]) ends it at once. Pure: driven by [pas] with a clock, the rig behind a [Banc].
 */
class TestSonEmission(private val banc: Banc, private val horloge: () -> Long = System::currentTimeMillis,
                      val capEtapeMs: Long = 10_000L, val capTotalMs: Long = 30_000L) {

    /** What the test drives; on the PC, the FT8 transmit core and the station. */
    interface Banc {
        /** Starts one « Régler le niveau » try ([usbMod50]: USB MOD Level written to 50 % first); null once started, else why not. */
        fun lance(usbMod50: Boolean): String?
        /** The try is still going (waiting for the data mode, sounding, or putting the modes back). */
        fun enCours(): Boolean
        /** The PTT is held by the try now. */
        fun emet(): Boolean
        /** How the last try ended (null: refused, stopped or cut before a result) and its message. */
        fun fin(): ReglageNiveau.Fin?
        fun message(): String
        /** Ends the try now (PTT first). */
        fun arrete(pourquoi: String)
        /** The chain read now (read only, nothing keyed). */
        fun diagnostic(): List<ChaineSon.Maillon>
        fun menus(): MenusModulation?
        fun usbModEcrivable(): Boolean
        fun ecritUsbMod(valeur: Int): Boolean
        var niveauDb: Int
        /** The output card as set (empty: the rig's, found by name), and the switch to [nom] (null: the present card the diagnosis proposes); null when done, else why not. */
        fun carteReglee(): String?
        fun prendCarte(nom: String?): String?
        /** The card's playback volume; [regleMixer] sets it (percent, unmuted or not); null when done, else why not. */
        fun mixer(): ChaineSon.Mixer?
        fun regleMixer(pourcent: Int, actif: Boolean): String?
        /** The data mode switch (USB-D) the try needs. */
        var donnees: Boolean
    }

    enum class Phase { REPOS, LANCE, ESSAI, FINI }

    /** One change made by the test: what, before, after (for the log and for « Remettre comme avant »). */
    data class Changement(val quoi: String, val avant: String, val apres: String)

    @Volatile var phase = Phase.REPOS; private set
    @Volatile var ok: Boolean? = null; private set
    @Volatile var message = ""; private set
    val journal = java.util.concurrent.CopyOnWriteArrayList<String>()
    val changements = java.util.concurrent.CopyOnWriteArrayList<Changement>()
    @Volatile var emisTotalMs = 0L; private set
    @Volatile var emisEtapeMs = 0L; private set
    @Volatile var essais = 0; private set

    private var dernierPas = Long.MIN_VALUE
    private var usbMod50 = false
    private var carteFaite = false; private var mixerFait = false; private var usbFait = false
    @Volatile private var stopDemande = false
    @Volatile private var raisonStop = ""
    // Before the test: what « Remettre comme avant » brings back.
    private var avantNiveau: Int? = null
    private var avantCarte: String? = null
    private var avantMixer: ChaineSon.Mixer? = null
    private var avantUsb: Int? = null
    private var avantDonnees: Boolean? = null

    val actif: Boolean get() = phase == Phase.LANCE || phase == Phase.ESSAI

    private fun note(s: String) { journal += s; while (journal.size > 60) journal.removeAt(0) }

    /** The operator's click: the test starts at the next [pas]. Null when started, else why not. */
    @Synchronized fun demarre(): String? {
        if (actif) return "un test est déjà en cours"
        if (banc.enCours()) return "un réglage du niveau est déjà en cours"
        journal.clear(); changements.clear(); ok = null; message = ""
        emisTotalMs = 0; emisEtapeMs = 0; essais = 0; dernierPas = Long.MIN_VALUE
        usbMod50 = false; carteFaite = false; mixerFait = false; usbFait = false; stopDemande = false
        avantNiveau = banc.niveauDb; avantCarte = runCatching { banc.carteReglee() }.getOrNull()
        avantMixer = runCatching { banc.mixer() }.getOrNull(); avantUsb = runCatching { banc.menus()?.usbModLevel }.getOrNull()
        avantDonnees = banc.donnees
        // The try needs the rig in its data mode: « Mode données » ticked for the time of the test (put back by « Remettre comme avant »).
        if (!banc.donnees) { banc.donnees = true; changements += Changement("Mode données (USB-D)", "décoché", "coché"); note("« Mode données (USB-D) » coché pour le test") }
        note("test en émission demandé : un essai court (Tune), puis une correction à la fois")
        phase = Phase.LANCE
        return null
    }

    /**
     * STOP (the button, Échap, the core's own stop): nothing else is tried, the try is ended (PTT first) by [Banc.arrete]. Not locked:
     * called from the core's own stop, under the core's lock, while the test's thread may wait for that lock; re-entry does nothing.
     */
    fun stop(pourquoi: String = "arrêt demandé") {
        if (!actif || stopDemande) return
        raisonStop = pourquoi
        stopDemande = true
        runCatching { banc.arrete(pourquoi) }
    }

    private fun finit(bon: Boolean, m: String) {
        ok = bon; message = m; phase = Phase.FINI
        note((if (bon) "✓ " else "✗ ") + m)
    }

    /** One step, every 50 ms or so, from the core's own thread. */
    @Synchronized fun pas() {
        val t = horloge()
        val dt = if (dernierPas == Long.MIN_VALUE) 0L else (t - dernierPas).coerceIn(0L, 1_000L)
        dernierPas = t
        if (stopDemande && actif) { finit(false, "test arrêté ($raisonStop) : PTT relâché"); return }
        when (phase) {
            Phase.REPOS, Phase.FINI -> return
            Phase.LANCE -> {
                // A try needs about 4 s keyed to judge (the climb to the top and its hold): not started without that much left.
                if (emisTotalMs + MIN_ESSAI_MS > capTotalMs) { finit(false, "temps d'émission du test épuisé (" + capTotalMs / 1000 + " s) : " + resteAFaire()); return }
                val err = runCatching { banc.lance(usbMod50) }.getOrElse { it.message ?: "erreur" }
                if (err != null) { finit(false, "essai refusé : $err"); return }
                if (usbMod50) { usbFait = true; usbMod50 = false; val apres = runCatching { banc.menus()?.usbModLevel }.getOrNull()
                    changements += Changement("USB MOD Level", pct(avantUsb), pct(apres ?: Ft8EmissionCoeur.USB_MOD_50))
                    note("USB MOD Level : " + pct(avantUsb) + " → " + pct(apres ?: Ft8EmissionCoeur.USB_MOD_50)) }
                essais++; emisEtapeMs = 0
                note("essai $essais : Tune court, lecture de l'ALC et de Po…")
                phase = Phase.ESSAI
            }
            Phase.ESSAI -> {
                if (banc.emet()) { emisEtapeMs += dt; emisTotalMs += dt }
                if (emisEtapeMs > capEtapeMs || emisTotalMs > capTotalMs) {
                    runCatching { banc.arrete("test : durée d'émission maximale atteinte") }
                    finit(false, "durée d'émission maximale atteinte : PTT relâché")
                    return
                }
                if (banc.enCours()) return
                juge()
            }
        }
    }

    private fun juge() {
        val f = banc.fin()
        val msg = banc.message()
        when (f) {
            ReglageNiveau.Fin.ALC -> finit(true, "modulation trouvée : $msg")
            ReglageNiveau.Fin.MAX_SANS_ALC -> {
                val u = runCatching { banc.menus() }.getOrNull()
                if (!usbFait && usbLoin(u) && banc.usbModEcrivable()) {
                    note("Po présente mais l'ALC ne bouge pas, USB MOD Level à " + pct(u?.usbModLevel) + " : mis à 50 % puis nouvel essai")
                    usbMod50 = true; phase = Phase.LANCE
                } else finit(true, "le poste émet : $msg")
            }
            ReglageNiveau.Fin.SANS_MODULATION -> { note("pas de puissance (Po à 0)"); corrige() }
            else -> finit(false, msg.ifBlank { "essai interrompu" })
        }
    }

    /** The next fix, one at a time; none left: the first link that still fails, for the operator. */
    private fun corrige() {
        val d = runCatching { banc.diagnostic() }.getOrDefault(emptyList())
        val carte = d.firstOrNull { it.id == "carte" }
        if (!carteFaite && carte?.etat == ChaineSon.Etat.KO && carte.action == "carte") {
            carteFaite = true
            val avant = runCatching { banc.carteReglee() }.getOrNull().orEmpty()
            val err = banc.prendCarte(null)
            if (err == null) {
                val apres = runCatching { banc.carteReglee() }.getOrNull().orEmpty()
                changements += Changement("Carte de sortie", avant.ifBlank { "carte du poste" }, apres.ifBlank { "carte du poste" })
                note("carte de sortie : « " + avant.ifBlank { "?" } + " » → « " + apres.ifBlank { "carte du poste" } + " », nouvel essai")
                phase = Phase.LANCE; return
            }
            note("carte de sortie non changée : $err")
        }
        val mix = d.firstOrNull { it.id == "mixer" }
        if (!mixerFait && mix?.etat == ChaineSon.Etat.KO) {
            mixerFait = true
            val avant = runCatching { banc.mixer() }.getOrNull()
            val err = banc.regleMixer(MIXER_CIBLE, true)
            if (err == null) {
                changements += Changement("Volume ALSA", decrit(avant), "$MIXER_CIBLE %, actif")
                note("volume ALSA « " + (avant?.controle ?: "PCM") + " » : " + decrit(avant) + " → $MIXER_CIBLE %, actif ; nouvel essai")
                phase = Phase.LANCE; return
            }
            note("volume ALSA non changé : $err")
        }
        val u = runCatching { banc.menus() }.getOrNull()
        if (!usbFait && banc.usbModEcrivable() && (d.any { it.id == "usbmod" && it.etat == ChaineSon.Etat.KO } || usbLoin(u))) {
            note("USB MOD Level à " + pct(u?.usbModLevel) + " : mis à 50 % puis nouvel essai")
            usbMod50 = true; phase = Phase.LANCE; return
        }
        val p = ChaineSon.premier(d.filter { it.id != "son" || it.etat != ChaineSon.Etat.NON_LU })
        finit(false, "toujours pas de puissance, à faire à la main : " + (p?.let { it.nom + " : " + it.detail } ?: resteAFaire()))
    }

    private fun resteAFaire() = "vérifier sur le poste DATA MOD (SET > Connectors > MOD Input), la source du PTT, le bouton de puissance RF, l'antenne et le ROS"

    /** « Remettre comme avant »: every value this test changed brought back (never while it runs). Null when done, else what failed. */
    @Synchronized fun remet(): String? {
        if (actif) return "test en cours : l'arrêter d'abord"
        if (changements.isEmpty() && (avantNiveau == null || avantNiveau == banc.niveauDb)) return "rien à remettre"
        val echecs = ArrayList<String>()
        for (c in changements.reversed()) when (c.quoi) {
            "Carte de sortie" -> banc.prendCarte(avantCarte.orEmpty())?.let { echecs += "carte : $it" }
            "Volume ALSA" -> avantMixer?.let { m -> banc.regleMixer(m.pourcent ?: MIXER_CIBLE, m.actif != false)?.let { echecs += "volume : $it" } }
            "USB MOD Level" -> avantUsb?.let { if (!banc.ecritUsbMod(it)) echecs += "USB MOD Level non remis" }
            "Mode données (USB-D)" -> avantDonnees?.let { banc.donnees = it }
        }
        avantNiveau?.let { banc.niveauDb = it }
        note("remis comme avant : " + (changements.reversed().joinToString(", ") { it.quoi + " " + it.avant }.ifBlank { "niveau audio" }) +
            ", niveau audio " + (avantNiveau?.let { "$it dB" } ?: ""))
        changements.clear()
        return if (echecs.isEmpty()) null else echecs.joinToString(" ; ")
    }

    companion object {
        const val MIN_ESSAI_MS = 4_000L
        /** The volume the test sets on a muted or very low card. */
        const val MIXER_CIBLE = 80
        fun pct(v: Int?): String = v?.let { Math.round(it * 100f / 255f).toString() + " %" } ?: "?"
        /** USB MOD Level far from 50 %: under 25 % or over 75 %. */
        fun usbLoin(m: MenusModulation?): Boolean = m?.pourcentUsb?.let { it < 25 || it > 75 } == true &&
            (m.dataMod == null || m.dataMod == 3 || m.dataMod == 4)
        private fun decrit(m: ChaineSon.Mixer?): String = m?.let { (it.pourcent?.let { p -> "$p %" } ?: "?") + if (it.actif == false) ", muet" else "" } ?: "?"
    }
}
