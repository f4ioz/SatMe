/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.data.Transmitter
import org.json.JSONArray
import org.json.JSONObject

/**
 * SatMe-PC's third interface, « Facile » (Easy): big buttons (every target at
 * least 56 px), seven tabs on a bottom rail — Satellites, Suivre, Carnet,
 * Décoder, Passages, Station, Réglages — and the rig's and the mast's state always in the header — for someone who wants to pick a satellite,
 * follow it and log a contact.
 *
 * - **A view of its own, not one more CSS filter**: `<div id="facile">` covers the page when
 *   `html[data-ui="facile"]`; the simple and the complete interfaces are left exactly as they were
 *   (no rule here touches them: every selector of [CSS] starts with `#facile` or `html[data-ui="facile"]`).
 * - **One state**: it reads the page's own `E` (api/etat: the satellite followed, its pass, the Doppler,
 *   the transmitters, the rig and the mast), `P` (api/passages) and `C` (api/carnet), and does what the
 *   other tabs do through the same calls (api/suivre, api/favori, api/repos, api/carnet/ajoute…).
 * - **Receive only**: it never calls a transmit endpoint (a test reads the script's addresses). The
 *   header says so; the real stop of a transmission and everything that transmits stay in the complete
 *   interface, one button away.
 * - Theme, corners and density are the page's ([ApparencePagePc]); the texts are `apparence-pc.json`
 *   (keys `fc_…`, French and English). PC only: the phone (SATME_TELEPHONE) never offers it.
 * - No `$` in the script (a Kotlin template).
 */
object FacilePagePc {

    /** The six tabs, in the rail's order: id, icon, French name (the page's texts replace it). */
    val ONGLETS = listOf(
        Triple("satellites", "satellite_alt", "Satellites"),
        Triple("suivre", "explore", "Suivre"),
        Triple("carnet", "menu_book", "Carnet"),
        Triple("decoder", "graphic_eq", "Décoder"),
        Triple("passages", "calendar_month", "Passages"),
        Triple("station", "radio", "Station"),
        Triple("reglages", "settings", "Réglages"))

    /**
     * What a satellite offers, as badges: FM (a voice or data FM transmitter), SSB and CW (a linear transponder carries
     * both; a CW beacon is CW), SSTV (a transmitter named or moded SSTV). From its SatNOGS DB transmitters, the ones
     * declared dead left out.
     */
    fun badges(l: List<Transmitter>): List<String> {
        val b = linkedSetOf<String>()
        for (t in l.filter { it.alive }) {
            val m = (t.mode ?: "").uppercase()
            val d = t.description.uppercase()
            if (m.contains("SSTV") || d.contains("SSTV")) b += "SSTV"
            if (t.isTransponder) { b += "SSB"; b += "CW" }
            else when {
                m == "CW" || m.startsWith("CW") -> b += "CW"
                m == "SSB" || m == "USB" || m == "LSB" -> b += "SSB"
                (m == "FM" || m == "FMN" || m == "NFM" || m == "WFM") && t.baud == null -> b += "FM"
            }
        }
        return listOf("FM", "SSB", "CW", "SSTV").filter { it in b }
    }

    /** `api/modes`: catnum → badges, the satellites with none left out. */
    fun modesJson(connus: Map<Int, List<Transmitter>>): JSONObject {
        val m = JSONObject()
        connus.forEach { (n, l) -> badges(l).takeIf { it.isNotEmpty() }?.let { m.put(n.toString(), JSONArray(it)) } }
        return JSONObject().put("ok", true).put("modes", m)
    }

    /** The addresses the script may call: all of them read, follow, log or tune the reception. Nothing transmits. */
    val ADRESSES_PERMISES = setOf(
        "api/modes", "api/passages", "api/etat", "api/favori", "api/suivre", "api/suivre/rien", "api/emetteur", "api/repos",
        "api/ports", "api/cat/connecter", "api/cat/deconnecter", "api/rotor/connecter", "api/rotor/deconnecter", "api/reconnexion", "api/poste/lecture",
        "api/carnet", "api/carnet/propositions", "api/carnet/station", "api/carnet/ajoute", "api/carnet/depose", "api/qrz", "api/apparence") + FacileDecodeurPc.ADRESSES

    /** The tabs' markup (inside `<body>`, after the page's own). */
    val HTML: String get() = """
<div id="facile" aria-label="Interface facile">
  <header class="fc-tete">
    <h1>SatMe-<span class="c">PC</span> <small data-apt="fc_nom">Facile</small></h1>
    <span class="fc-station" id="fc-station"></span>
    <span class="fc-rx" id="fc-rx" title="On n'émet ici qu'en CW (Décoder › CW), un message par geste. STOP coupe tout. Le reste : l'interface complète." data-apt="fc_rx">Émission désarmée · réception seulement</span>
    <button type="button" class="fc-tx" id="fc-tx" hidden data-apt="fc_tx">TX en cours : STOP (Décoder › CW) ou interface complète</button>
    <button type="button" class="fc-pastille" id="fc-p-poste" data-fc-v="station" title="Le poste (Station)"><i></i><span id="fc-p-poste-t">Poste</span></button>
    <button type="button" class="fc-pastille" id="fc-p-rotor" data-fc-v="station" title="Le rotor (Station)"><i></i><span id="fc-p-rotor-t">Rotor</span></button>
    <span class="bd bd-fc" id="fc-radio" hidden role="button" tabindex="0"></span>
    <span class="fc-esp"></span>
    <span class="fc-heure" id="fc-heure"></span>
    <span class="ui-bascule fc-bascule" role="group" aria-label="Interface">
      <button type="button" data-fc-ui="simple" data-apt="ap_simple">Simple</button><button type="button" data-fc-ui="facile" class="actif" data-apt="ap_facile">Facile</button><button type="button" data-fc-ui="complete" data-apt="fc_complete_btn">Interface complète</button>
    </span>
  </header>
  <div class="fc-bd-pop" id="fc-bd-pop" hidden role="dialog" aria-label="Radio"></div>
  <main class="fc-corps">
    <section class="fc-vue" id="fc-v-satellites" aria-labelledby="fc-t-satellites">
      <div class="fc-barre">
        <input id="fc-cherche" class="fc-champ fc-gros-champ" type="search" autocomplete="off" placeholder="Chercher un satellite : ISS, SO-50…" data-aph="fc_cherche" aria-label="Chercher un satellite">
        <span class="fc-seg" id="fc-sat-portee" role="group" aria-label="Favoris ou tous"><button type="button" class="fc-btn" data-p="fav" data-apt="fc_favoris">★ Favoris</button><button type="button" class="fc-btn" data-p="tous" data-apt="fc_tous">Tous</button></span>
        <span class="fc-seg" id="fc-sat-modes" role="group" aria-label="Mode"><button type="button" class="fc-btn" data-m="FM">FM</button><button type="button" class="fc-btn" data-m="SSB">SSB</button><button type="button" class="fc-btn" data-m="CW">CW</button><button type="button" class="fc-btn" data-m="SSTV">SSTV</button></span>
      </div>
      <div class="fc-liste fc-sats" id="fc-sats" role="list"></div>
    </section>

    <section class="fc-vue" id="fc-v-suivre" hidden>
      <div class="fc-suivre">
        <div class="fc-ciel-boite"><svg id="fc-ciel" viewBox="-110 -110 220 220" preserveAspectRatio="xMidYMid meet" role="img" aria-label="Le ciel : le passage et la position du satellite"></svg></div>
        <div class="fc-suivre-d">
          <div class="fc-carte fc-heros">
            <div class="fc-heros-nom" id="fc-s-nom">—</div>
            <div class="fc-heros-etat" id="fc-s-etat"></div>
            <div class="fc-sens" id="fc-s-sens" hidden></div>
            <div class="fc-trio">
              <div><small data-apt="fc_direction">Direction</small><b id="fc-s-az">—</b></div>
              <div><small data-apt="fc_elevation">Élévation</small><b id="fc-s-el">—</b></div>
              <div><small id="fc-s-fin-l" data-apt="fc_fin">Fin du passage</small><b id="fc-s-fin">—</b></div>
            </div>
          </div>
          <div class="fc-deux">
            <div class="fc-carte"><small data-apt="fc_rx_f">Tu reçois (RX)</small><b class="fc-freq" id="fc-s-dl">—</b><span class="fc-petit" id="fc-s-dop"></span></div>
            <div class="fc-carte"><small data-apt="fc_tx_f">Montée (TX), pour info</small><b class="fc-freq" id="fc-s-ul">—</b><span class="fc-petit" data-apt="fc_tx_note">affichage seulement : rien n'est émis d'ici</span></div>
          </div>
          <div class="fc-ligne"><select id="fc-s-em" class="fc-champ" aria-label="Fréquence suivie" hidden></select></div>
          <div class="fc-petit fc-materiel" id="fc-s-mat"></div>
          <button type="button" class="fc-btn fc-gros fc-primaire" id="fc-s-btn"></button>
        </div>
      </div>
    </section>

    <section class="fc-vue" id="fc-v-carnet" hidden>
      <div class="fc-carnet">
        <div class="fc-colonne">
          <div class="fc-carte fc-saisie">
            <div class="fc-puces" id="fc-c-pre"></div>
            <div class="fc-ligne"><input id="fc-c-call" class="fc-champ fc-indicatif" autocomplete="off" autocapitalize="characters" spellcheck="false" maxlength="20" placeholder="Indicatif" data-aph="fc_indicatif" aria-label="Indicatif du correspondant"></div>
            <div class="fc-puces fc-props" id="fc-c-props"></div>
            <div class="fc-ligne fc-deux-champs"><input id="fc-c-loc" class="fc-champ" autocomplete="off" autocapitalize="characters" maxlength="8" placeholder="Locator (facultatif)" data-aph="fc_locator" aria-label="Locator du correspondant"><input id="fc-c-note" class="fc-champ" autocomplete="off" maxlength="80" placeholder="Note (facultatif)" data-aph="fc_note" aria-label="Note"></div>
            <div class="fc-rapports"><div><small data-apt="fc_rs">Report envoyé</small><div class="fc-seg" id="fc-c-rs" role="group" aria-label="Report envoyé"></div></div><div><small data-apt="fc_rr">Report reçu</small><div class="fc-seg" id="fc-c-rr" role="group" aria-label="Report reçu"></div></div></div>
            <button type="button" class="fc-btn fc-gros fc-primaire" id="fc-c-save" data-apt="fc_enregistrer">Enregistrer le contact</button>
            <div class="fc-msg" id="fc-c-msg" aria-live="polite"></div>
          </div>
        </div>
        <div class="fc-colonne">
          <div class="fc-carte" id="fc-c-qui"></div>
          <div class="fc-carte" id="fc-c-pas"></div>
        </div>
        <div class="fc-colonne">
          <div class="fc-carte fc-bande"><div class="fc-t" data-apt="fc_bande">Dans la bande du satellite</div><select id="fc-b-em" class="fc-champ" aria-label="Fréquence suivie" hidden></select><div id="fc-c-bande"></div><div id="fc-c-pb"></div></div>
          <div class="fc-carte fc-derniers"><div class="fc-t" data-apt="fc_derniers">Derniers contacts</div><div class="fc-der" id="fc-c-der"></div>
            <div class="fc-ligne fc-bas"><a class="fc-btn" id="fc-c-adif" href="carnet.adi" download data-apt="fc_adif">Exporter en ADIF</a><button type="button" class="fc-btn" id="fc-c-depose" data-apt="fc_envoyer">Envoyer au carnet en ligne</button></div>
            <div class="fc-petit" id="fc-c-depot"></div></div>
        </div>
      </div>
    </section>

${FacileDecodeurPc.HTML}
    <section class="fc-vue" id="fc-v-passages" hidden>
      <div class="fc-barre">
        <span class="fc-seg" id="fc-pas-portee" role="group" aria-label="Quels passages"><button type="button" class="fc-btn" data-p="tous" data-apt="fc_tous_sats">Tous les satellites</button><button type="button" class="fc-btn" data-p="fav" data-apt="fc_favoris">★ Favoris</button><button type="button" class="fc-btn" data-p="suivi" data-apt="fc_suivi_seul">Le satellite suivi</button></span>
        <span class="fc-esp"></span><span class="fc-petit" id="fc-pas-n"></span>
      </div>
      <div class="fc-liste fc-pass" id="fc-pass"></div>
    </section>

    <section class="fc-vue" id="fc-v-station" hidden>
      <div class="fc-stations">
        <div class="fc-carte fc-mat" id="fc-poste">
          <div class="fc-t" data-apt="fc_poste_t">Le poste (radio)</div>
          <div class="fc-statut" id="fc-poste-etat"></div><div class="fc-petit" id="fc-poste-detail"></div>
          <div class="fc-trio fc-lect" id="fc-poste-lect" hidden><div><small data-apt="fc_freq">Fréquence</small><b id="fc-poste-f">—</b></div><div><small data-apt="fc_mode">Mode</small><b id="fc-poste-m">—</b></div><div><small data-apt="fc_smetre">Signal (S)</small><b id="fc-poste-s">—</b></div></div>
          <div class="fc-form">
            <label><small data-apt="fc_modele">Modèle du poste</small><select id="fc-poste-modele" class="fc-champ"></select></label>
            <label><small data-apt="fc_port">Port USB</small><span class="fc-ligne fc-nowrap"><select id="fc-poste-port" class="fc-champ"></select><button type="button" class="fc-btn" id="fc-poste-rel" title="Chercher les ports" data-apt-titre="fc_chercher_ports">↻</button></span></label>
          </div>
          <button type="button" class="fc-btn fc-gros fc-primaire" id="fc-poste-btn"></button>
          <div class="fc-msg" id="fc-poste-msg" aria-live="polite"></div>
          <div class="fc-aide" id="fc-poste-aide" hidden></div>
        </div>
        <div class="fc-carte fc-mat" id="fc-rotor">
          <div class="fc-t" data-apt="fc_rotor_t">Le rotor (antenne)</div>
          <div class="fc-statut" id="fc-rotor-etat"></div><div class="fc-petit" id="fc-rotor-detail"></div>
          <div class="fc-trio fc-lect" id="fc-rotor-lect" hidden><div><small data-apt="fc_rot_reel">Position réelle</small><b id="fc-rotor-r">—</b></div><div><small data-apt="fc_rot_cible">Cible</small><b id="fc-rotor-c">—</b></div><div><small data-apt="fc_rot_suit">Suit</small><b id="fc-rotor-s">—</b></div></div>
          <div class="fc-form">
            <label><small data-apt="fc_type">Type de rotor</small><select id="fc-rotor-lien" class="fc-champ"><option value="GS232" data-apt="fc_rot_usb">Contrôleur USB (GS-232)</option><option value="ROTCTLD" data-apt="fc_rot_res">Réseau (rotctld)</option><option value="SIM" data-apt="fc_rot_sim">Essai sans matériel (simulé)</option></select></label>
            <label id="fc-rotor-port-l"><small data-apt="fc_port">Port USB</small><span class="fc-ligne fc-nowrap"><select id="fc-rotor-port" class="fc-champ"></select><button type="button" class="fc-btn" id="fc-rotor-rel" title="Chercher les ports" data-apt-titre="fc_chercher_ports">↻</button></span></label>
            <label id="fc-rotor-res-l" hidden><small data-apt="fc_rot_adr">Adresse et port du réseau</small><span class="fc-ligne fc-nowrap"><input id="fc-rotor-hote" class="fc-champ" autocomplete="off" placeholder="192.168.1.10"><input id="fc-rotor-tcp" class="fc-champ" inputmode="numeric" placeholder="4533" style="max-width:110px"></span></label>
          </div>
          <button type="button" class="fc-btn fc-gros fc-primaire" id="fc-rotor-btn"></button>
          <div class="fc-msg" id="fc-rotor-msg" aria-live="polite"></div>
          <div class="fc-aide" id="fc-rotor-aide" hidden></div>
          <div class="fc-petit" data-apt="fc_rot_note">Ici le rotor ne bouge jamais à la main : il suit le satellite, comme d'habitude. Les déplacements à la main sont dans l'interface complète.</div>
        </div>
        <div class="fc-carte fc-demarrage">
          <div class="fc-t" data-apt="fc_demarrage_t">Au démarrage de SatMe-PC</div>
          <div class="fc-ligne"><button type="button" class="fc-btn" id="fc-reco-btn" aria-pressed="false"></button><button type="button" class="fc-btn" id="fc-reco-rotor" aria-pressed="false"></button></div>
          <div class="fc-petit" id="fc-reco-etat"></div>
          <div class="fc-petit" data-apt="fc_demarrage_d">Le poste et le rotor qui marchaient la dernière fois sont rouverts tout seuls (aucune émission, quelques essais espacés, abandon propre s'ils sont débranchés). Un clic sur « Déconnecter » les laisse tranquilles.</div>
        </div>
      </div>
    </section>

    <section class="fc-vue" id="fc-v-reglages" hidden>
      <div class="fc-reglages">
        <div class="fc-carte"><div class="fc-t" data-apt="fc_reg_theme">Thème</div><div class="fc-themes" id="fc-themes" role="group" aria-label="Thème"></div></div>
        <div class="fc-carte"><div class="fc-t" data-apt="fc_reg_station">Ma station</div><div class="fc-station-l" id="fc-reg-station"></div><div class="fc-petit" data-apt="fc_reg_station_d">L'indicatif, le locator, le poste et le rotor se règlent dans l'interface complète (Réglages).</div>
          <div class="fc-ligne"><button type="button" class="fc-btn" data-ouvre="reglages" data-apt="fc_reg_complets">Tous les réglages</button></div></div>
        <div class="fc-carte"><div class="fc-t" data-apt="fc_reg_interface">Interface</div>
          <div class="fc-ligne"><button type="button" class="fc-btn fc-primaire" data-fc-ui="complete" data-apt="fc_complete_btn">Interface complète</button><button type="button" class="fc-btn" data-fc-ui="simple" data-apt="ap_simple">Simple</button></div>
          <div class="fc-petit" data-apt="fc_reg_interface_d">Le choix est gardé par SatMe-PC. L'interface complète offre aussi l'émission, désarmée ici.</div></div>
      </div>
    </section>
  </main>
  <nav class="fc-rail" id="fc-rail" aria-label="Onglets">
${ONGLETS.joinToString("\n") { (id, ico, nom) -> "    <button type=\"button\" data-fc-v=\"$id\" id=\"fc-t-$id\">${IconesPc.svg(ico, "fc-ico")}<span data-apt=\"fc_t_$id\">$nom</span></button>" }}
  </nav>
</div>
"""

    /** The style: nothing here touches the other interfaces (a test checks every selector starts with `#facile` or `html[data-ui="facile"]`). */
    const val CSS = """
  /* ---------------------------------------------------------------- the Facile interface (FacilePagePc) */
  #facile { display:none; }
  html[data-ui="facile"] body > :not(#facile):not(dialog):not(script):not(style) { display:none !important; }
  html[data-ui="facile"] body { padding:0; overflow:hidden; }
  html[data-ui="facile"] #facile { --fc-cible:56px; --fc-r:var(--r3); position:fixed; inset:0; z-index:50; display:flex; flex-direction:column; background:var(--s0); color:var(--texte);
    font-size:18px; line-height:1.3; }
  #facile * { box-sizing:border-box; }
  #facile [hidden] { display:none !important; }
  #facile .fc-tete { display:flex; align-items:center; gap:12px; flex-wrap:wrap; padding:6px 16px; min-height:60px; background:var(--s1); border-bottom:1px solid var(--ligne); flex:none; }
  #facile .fc-tete h1 { margin:0; font-size:22px; font-weight:800; letter-spacing:.3px; white-space:nowrap; }
  #facile .fc-tete h1 .c { background:linear-gradient(90deg, var(--rx), var(--info) 60%, var(--mark)); -webkit-background-clip:text; background-clip:text; color:transparent; }
  #facile .fc-tete .bd { font-size:15px; cursor:pointer; order:9; flex:1 0 100%; justify-content:flex-start; overflow:hidden; text-overflow:ellipsis; padding-top:2px; border-top:1px solid var(--ligne); }
  #facile .fc-bd-pop { position:absolute; z-index:70; right:16px; padding:12px 16px; border-radius:var(--fc-r); background:var(--s2); border:1px solid var(--ligne-forte); box-shadow:var(--ombre-pop); font-size:15px; max-width:min(520px, 92vw); } #facile .fc-bd-pop[hidden] { display:none; } #facile .fc-tete .bd .bd-v { font-size:16px; } #facile .fc-tete .bd .bd-f em { font-size:11px; }
  #facile .fc-tete h1 small { font-size:13px; font-weight:700; color:var(--texte-2); letter-spacing:.5px; text-transform:uppercase; margin-left:4px; }
  #facile .fc-station { color:var(--texte-2); font-size:15px; white-space:nowrap; }
  #facile .fc-rx { display:inline-flex; align-items:center; gap:8px; padding:6px 14px; border-radius:999px; background:color-mix(in srgb, var(--ok) 14%, var(--s2)); border:1px solid color-mix(in srgb, var(--ok) 55%, transparent);
    color:var(--ok); font-weight:700; font-size:14px; }
  #facile .fc-rx::before { content:''; width:10px; height:10px; border-radius:50%; background:var(--ok); }
  #facile .fc-tx { min-height:var(--fc-cible); padding:0 16px; border-radius:var(--fc-r); border:2px solid var(--tx); background:var(--tx); color:#fff; font-weight:800; font-size:15px; cursor:pointer; }
  #facile .fc-esp { flex:1; }
  #facile .fc-heure { font-family:var(--mono); font-variant-numeric:tabular-nums; font-size:20px; color:var(--texte); }
  #facile .fc-bascule { border-radius:var(--fc-r); }
  #facile .fc-bascule button { min-height:var(--fc-cible); padding:0 14px; font-size:15px; }
  #facile .fc-corps { flex:1; min-height:0; position:relative; }
  #facile .fc-vue { position:absolute; inset:0; padding:14px 18px; display:flex; flex-direction:column; gap:12px; min-height:0; overflow:hidden; }
  #facile .fc-vue[hidden] { display:none; }
  #facile .fc-rail { display:grid; grid-template-columns:repeat(7, minmax(0, 1fr)); gap:6px; padding:6px 10px; flex:none; background:var(--s1); border-top:1px solid var(--ligne); }
  #facile .fc-rail button { display:flex; flex-direction:column; align-items:center; justify-content:center; gap:2px; min-height:72px; border:2px solid transparent; border-radius:var(--fc-r); background:transparent;
    color:var(--texte-2); font-size:15px; font-weight:700; cursor:pointer; }
  #facile .fc-rail button:hover { background:var(--s3); color:var(--texte); }
  #facile .fc-rail button.actif { background:color-mix(in srgb, var(--rx) 14%, transparent); color:var(--rx); border-color:color-mix(in srgb, var(--rx) 55%, transparent); }
  #facile .fc-ico { width:30px; height:30px; fill:currentColor; flex:none; }
  #facile .fc-btn { display:inline-flex; align-items:center; justify-content:center; gap:8px; min-height:var(--fc-cible); min-width:var(--fc-cible); padding:0 18px; border:2px solid var(--ligne-forte); border-radius:var(--fc-r);
    background:var(--s2); color:var(--texte); font-size:18px; font-weight:700; text-decoration:none; cursor:pointer; font-family:inherit; }
  #facile .fc-btn:hover { background:var(--s3); }
  #facile .fc-btn:focus-visible, #facile .fc-champ:focus-visible, #facile .fc-rail button:focus-visible, #facile .fc-lecteur:focus-visible { outline:3px solid var(--info); outline-offset:2px; }
  #facile .fc-btn[aria-pressed="true"] { background:color-mix(in srgb, var(--rx) 20%, var(--s2)); border-color:var(--rx); color:var(--rx); }
  #facile .fc-btn:disabled { opacity:.45; cursor:not-allowed; }
  #facile .fc-primaire { background:var(--rx); border-color:var(--rx); color:var(--sur-vif); }
  #facile .fc-primaire:hover { filter:brightness(1.08); background:var(--rx); }
  #facile .fc-arret { background:color-mix(in srgb, var(--warn) 18%, var(--s2)); border-color:var(--warn); color:var(--warn); }
  #facile .fc-gros { min-height:64px; font-size:22px; }
  #facile .fc-champ { min-height:var(--fc-cible); padding:0 14px; border:2px solid var(--ligne-forte); border-radius:var(--fc-r); background:var(--creux); color:var(--texte); font-size:18px; font-family:inherit; min-width:0; width:100%; }
  #facile .fc-gros-champ { flex:1; min-width:200px; }
  #facile .fc-indicatif { min-height:68px; font-size:34px; font-weight:800; letter-spacing:2px; text-transform:uppercase; font-family:var(--mono); }
  #facile .fc-seg { display:inline-flex; gap:6px; flex-wrap:wrap; }
  #facile .fc-barre { display:flex; gap:10px; align-items:center; flex-wrap:wrap; flex:none; }
  #facile .fc-liste { flex:1; min-height:0; overflow-y:auto; padding-right:4px; }
  #facile .fc-sats { display:grid; grid-template-columns:repeat(auto-fill, minmax(360px, 1fr)); gap:10px; align-content:start; }
  #facile .fc-sat { display:grid; grid-template-columns:auto 1fr auto; align-items:center; gap:12px; padding:10px 12px; border:2px solid var(--ligne); border-radius:var(--fc-r); background:var(--s2); min-height:76px; }
  #facile .fc-sat.suivi { border-color:var(--rx); background:color-mix(in srgb, var(--rx) 9%, var(--s2)); }
  #facile .fc-sat.encours .fc-q { color:var(--ok); font-weight:800; }
  #facile .fc-sat-t b { font-size:22px; display:block; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  #facile .fc-q { display:block; font-size:15px; color:var(--texte-2); font-variant-numeric:tabular-nums; }
  #facile .fc-bs { display:inline-flex; gap:4px; margin-left:6px; vertical-align:2px; }
  #facile .fc-b { font-style:normal; font-size:12px; font-weight:800; padding:2px 7px; border-radius:999px; background:var(--creux); border:1px solid var(--ligne-forte); color:var(--texte-2); letter-spacing:.4px; }
  #facile .fc-b.FM { color:var(--info); border-color:var(--info); } #facile .fc-b.SSB { color:var(--rx); border-color:var(--rx); }
  #facile .fc-b.CW { color:var(--warn); border-color:var(--warn); } #facile .fc-b.SSTV { color:var(--mark); border-color:var(--mark); }
  #facile .fc-etoile { font-size:28px; padding:0; color:var(--texte-3); }
  #facile .fc-etoile[aria-pressed="true"] { color:var(--sat); }
  #facile .fc-vide { padding:30px; text-align:center; color:var(--texte-2); font-size:20px; grid-column:1 / -1; }
  #facile .fc-carte { background:var(--s2); border:1px solid var(--ligne); border-radius:var(--fc-r); padding:12px 14px; min-width:0; }
  #facile .fc-carte small, #facile .fc-rapports small { display:block; font-size:13px; color:var(--texte-2); font-weight:600; letter-spacing:.3px; margin-bottom:2px; }
  #facile .fc-t { font-size:13px; font-weight:800; letter-spacing:1px; text-transform:uppercase; color:var(--texte-2); margin-bottom:6px; }
  #facile .fc-petit { font-size:14px; color:var(--texte-2); }
  #facile .fc-msg { min-height:22px; font-size:16px; color:var(--ok); font-weight:600; }
  #facile .fc-msg.err { color:var(--warn); }
  #facile .fc-ligne { display:flex; gap:10px; align-items:center; flex-wrap:wrap; }
  #facile .fc-carte .fc-petit + .fc-ligne { margin-top:10px; }
  #facile .fc-suivre { flex:1; min-height:0; display:grid; grid-template-columns:minmax(260px, 1fr) minmax(380px, 1.2fr); gap:18px; }
  #facile .fc-ciel-boite { min-height:0; display:grid; place-items:center; background:var(--creux); border:1px solid var(--ligne); border-radius:var(--fc-r); padding:8px; }
  #facile .fc-ciel-boite svg { width:100%; height:100%; max-height:100%; }
  #facile .fc-suivre-d { display:flex; flex-direction:column; gap:12px; min-height:0; overflow-y:auto; }
  #facile .fc-heros-nom { font-size:44px; font-weight:800; line-height:1.05; }
  #facile .fc-heros-etat { font-size:20px; color:var(--texte-2); margin:4px 0 8px; }
  #facile .fc-heros-etat.vivant { color:var(--ok); font-weight:700; }
  #facile .fc-sens { display:inline-flex; align-items:center; gap:10px; font-size:34px; font-weight:900; letter-spacing:1px; padding:4px 16px; border-radius:var(--fc-r); margin-bottom:8px; }
  #facile .fc-sens.monte { background:color-mix(in srgb, var(--ok) 18%, transparent); color:var(--ok); }
  #facile .fc-sens.descend { background:color-mix(in srgb, var(--warn) 18%, transparent); color:var(--warn); }
  #facile .fc-trio { display:grid; grid-template-columns:repeat(3, 1fr); gap:10px; }
  #facile .fc-trio b, #facile .fc-deux b { display:block; font-size:28px; font-variant-numeric:tabular-nums; }
  #facile .fc-deux { display:grid; grid-template-columns:1fr 1fr; gap:12px; }
  #facile .fc-freq { font-family:var(--mono); color:var(--rx); }
  #facile .fc-carnet { flex:1; min-height:0; display:grid; grid-template-columns:minmax(0, 1.05fr) minmax(0, .95fr) minmax(0, 1.1fr); gap:14px; }
  #facile .fc-colonne { display:flex; flex-direction:column; gap:12px; min-height:0; min-width:0; }
  #facile .fc-saisie { display:flex; flex-direction:column; gap:10px; flex:1; min-height:0; overflow-y:auto; }
  #facile .fc-puces { display:flex; gap:6px; flex-wrap:wrap; }
  #facile .fc-puce { padding:6px 12px; border-radius:999px; background:var(--creux); border:1px solid var(--ligne-forte); font-size:15px; font-weight:600; color:var(--texte); white-space:nowrap; }
  #facile .fc-puce.alerte { border-color:var(--warn); color:var(--warn); }
  #facile .fc-props { min-height:var(--fc-cible); }
  #facile .fc-props button { min-height:var(--fc-cible); padding:0 14px; border-radius:var(--fc-r); border:2px solid var(--ligne-forte); background:var(--s3); color:var(--texte); font-size:17px; font-weight:700; cursor:pointer; font-family:inherit; }
  #facile .fc-props button small { font-size:13px; color:var(--texte-2); font-weight:500; margin-left:6px; display:inline; }
  #facile .fc-deux-champs > * { flex:1; }
  #facile .fc-rapports { display:grid; grid-template-columns:1fr 1fr; gap:12px; }
  #facile .fc-rapports .fc-seg .fc-btn { padding:0 12px; min-width:var(--fc-cible); }
  #facile .fc-qui-call { font-size:30px; font-weight:800; font-family:var(--mono); }
  #facile .fc-qui-nom { font-size:22px; font-weight:700; }
  #facile .fc-qui-lieu { font-size:17px; color:var(--texte-2); }
  #facile .fc-qui-dist { font-size:26px; font-weight:800; color:var(--rx); margin-top:4px; }
  #facile .fc-nouveau { color:var(--ok); font-weight:800; }
  #facile .fc-fait { color:var(--warn); font-weight:700; }
  #facile .fc-pas-compte { font-size:32px; font-weight:800; font-variant-numeric:tabular-nums; color:var(--rx); }
  #facile .fc-pas-l { font-size:17px; color:var(--texte-2); }
  #facile .fc-pas-l b { color:var(--texte); }
  #facile .fc-bande { flex:none; }
  #facile .fc-bande .fc-champ { min-height:var(--fc-cible); margin:2px 0 4px; font-size:16px; }
  #facile .fc-lecteur { position:relative; height:68px; margin:6px 6px 0; border-radius:var(--fc-r); background:var(--creux); border:2px solid var(--ligne-forte); touch-action:none; cursor:ew-resize; user-select:none; }
  #facile .fc-lecteur.lecture { cursor:default; opacity:.85; height:38px; }
  #facile .fc-lecteur .fc-centre { position:absolute; left:50%; top:6px; bottom:6px; width:2px; background:var(--ligne-forte); }
  #facile .fc-lecteur .fc-curseur { position:absolute; top:-6px; bottom:-6px; width:18px; margin-left:-9px; border-radius:9px; background:var(--rx); box-shadow:0 0 0 3px color-mix(in srgb, var(--rx) 30%, transparent); }
  #facile .fc-lecteur.lecture .fc-curseur { background:var(--tx); box-shadow:0 0 0 3px color-mix(in srgb, var(--tx) 25%, transparent); width:10px; margin-left:-5px; top:-4px; bottom:-4px; }
  #facile .fc-lecteur .fc-trace { position:absolute; top:10px; bottom:10px; width:3px; margin-left:-1px; border-radius:2px; background:var(--mark); opacity:.9; }
  #facile .fc-pb { position:relative; height:22px; margin:8px 6px 0; border-radius:var(--fc-r); background:var(--creux); border:2px solid var(--ligne-forte); overflow:hidden; }
  #facile .fc-pb .fc-pb-bande { position:absolute; top:0; bottom:0; background:color-mix(in srgb, var(--ok) 22%, transparent); }
  #facile .fc-pb .fc-pb-bord { position:absolute; top:0; bottom:0; background:color-mix(in srgb, var(--warn) 30%, transparent); }
  #facile .fc-pb .fc-pb-point { position:absolute; top:3px; bottom:3px; min-width:3px; border-radius:2px; background:var(--tx); opacity:.85; }
  #facile .fc-pb .fc-pb-balise { position:absolute; top:2px; bottom:2px; width:3px; margin-left:-1px; background:var(--mark); }
  #facile .fc-pb .fc-pb-curs { position:absolute; top:-2px; bottom:-2px; width:8px; margin-left:-4px; border-radius:4px; background:var(--rx); }
  #facile .fc-pb-txt { font-size:14px; color:var(--texte-2); padding:2px 6px 0; }
  #facile .fc-pb-txt.fc-pb-hors { color:var(--warn); font-weight:700; }
  #facile .fc-bornes { display:flex; justify-content:space-between; font-size:13px; color:var(--texte-2); font-family:var(--mono); padding:2px 6px 6px; }
  #facile .fc-bande-lib { font-size:14px; font-weight:700; color:var(--texte-2); margin-top:6px; }
  #facile .fc-bande-val { font-size:20px; font-weight:700; font-variant-numeric:tabular-nums; }
  #facile .fc-pas-boutons { display:grid; grid-template-columns:1fr 1fr 1fr; gap:8px; margin-top:6px; }
  #facile .fc-fm-jauge { position:relative; height:38px; margin:8px 6px 0; border-radius:var(--fc-r); background:var(--creux); border:2px solid var(--ligne-forte); }
  #facile .fc-fm-jauge .fc-centre { position:absolute; left:50%; top:4px; bottom:4px; width:2px; background:var(--ligne-forte); }
  #facile .fc-fm-jauge .fc-curseur { position:absolute; top:-4px; bottom:-4px; width:10px; margin-left:-5px; border-radius:5px; background:var(--rx); }
  #facile .fc-derniers { flex:1; min-height:0; display:flex; flex-direction:column; }
  #facile .fc-der { flex:1; min-height:0; overflow-y:auto; font-size:16px; }
  #facile .fc-der div { display:grid; grid-template-columns:auto 1fr auto; gap:10px; padding:5px 2px; border-bottom:1px solid var(--ligne); }
  #facile .fc-der b { font-family:var(--mono); }
  #facile .fc-der span { color:var(--texte-2); white-space:nowrap; }
  #facile .fc-bas { margin-top:8px; flex:none; flex-wrap:nowrap; }
  #facile .fc-bas .fc-btn { flex:1; padding:0 10px; font-size:16px; text-align:center; }
  #facile .fc-pass { display:flex; flex-direction:column; gap:8px; }
  #facile .fc-ps { display:grid; grid-template-columns:70px 1fr auto auto; align-items:center; gap:14px; padding:6px 12px; border:2px solid var(--ligne); border-radius:var(--fc-r); background:var(--s2); min-height:76px; }
  #facile .fc-ps.suivi { border-color:var(--rx); }
  #facile .fc-ps b { font-size:22px; } #facile .fc-ps .fc-q { font-size:15px; }
  #facile .fc-ps-h { font-size:22px; font-weight:700; font-variant-numeric:tabular-nums; text-align:right; }
  #facile .fc-pastille { display:inline-flex; align-items:center; gap:8px; min-height:var(--fc-cible); padding:0 14px; border-radius:var(--fc-r); border:2px solid var(--ligne-forte); background:var(--s2); color:var(--texte); font-size:15px; font-weight:700; cursor:pointer; font-family:inherit; white-space:nowrap; }
  #facile .fc-pastille i { width:12px; height:12px; border-radius:50%; background:var(--texte-3); flex:none; }
  #facile .fc-pastille.ok i { background:var(--ok); } #facile .fc-pastille.essai i { background:var(--warn); animation:fc-clig 1s ease-in-out infinite alternate; } #facile .fc-pastille.err i { background:var(--danger); }
  #facile .fc-pastille.ok { border-color:color-mix(in srgb, var(--ok) 55%, transparent); } #facile .fc-pastille.err { border-color:var(--danger); }
  @keyframes fc-clig { from { opacity:.35; } to { opacity:1; } }
  #facile .fc-stations { flex:1; min-height:0; display:grid; grid-template-columns:1fr 1fr; grid-template-rows:minmax(0, 1fr) auto; gap:14px; }
  #facile .fc-mat { display:flex; flex-direction:column; gap:10px; min-height:0; overflow-y:auto; }
  #facile .fc-demarrage { grid-column:1 / -1; }
  #facile .fc-statut { font-size:30px; font-weight:800; display:flex; align-items:center; gap:10px; }
  #facile .fc-statut i { width:18px; height:18px; border-radius:50%; background:var(--texte-3); flex:none; }
  #facile .fc-statut.ok i { background:var(--ok); } #facile .fc-statut.ok { color:var(--ok); } #facile .fc-statut.essai i { background:var(--warn); } #facile .fc-statut.essai { color:var(--warn); }
  #facile .fc-statut.err i { background:var(--danger); } #facile .fc-statut.err { color:var(--danger); }
  #facile .fc-form { display:flex; flex-direction:column; gap:8px; }
  #facile .fc-form label { display:block; }
  #facile .fc-nowrap { flex-wrap:nowrap; }
  #facile .fc-lect b { font-size:22px; }
  #facile .fc-aide { padding:10px 12px; border-left:5px solid var(--warn); border-radius:var(--r2); background:color-mix(in srgb, var(--warn) 10%, var(--s2)); font-size:16px; }
  #facile .fc-aide b { display:block; margin-bottom:2px; }
  #facile .fc-reglages { display:grid; grid-template-columns:repeat(auto-fit, minmax(340px, 1fr)); gap:14px; align-content:start; overflow-y:auto; }
  #facile .fc-themes { display:grid; grid-template-columns:repeat(3, 1fr); gap:8px; }
  #facile .fc-theme { display:flex; flex-direction:column; gap:6px; padding:8px; min-height:var(--fc-cible); background:var(--s0); border:3px solid var(--ligne); border-radius:var(--fc-r); color:var(--texte); font-size:16px; font-weight:700; cursor:pointer; text-align:left; font-family:inherit; }
  #facile .fc-theme[aria-pressed="true"] { border-color:var(--rx); }
  #facile .fc-theme i { display:block; height:14px; border-radius:7px; background:linear-gradient(90deg, var(--rx) 33%, var(--tx) 33% 66%, var(--mark) 66%); }
  #facile .fc-station-l { font-size:20px; line-height:1.5; margin-bottom:6px; }
  @media (max-width: 1700px) { html[data-ui="facile"] #facile .fc-station { display:none; } #facile .fc-rx { font-size:13px; padding:6px 10px; } #facile .fc-tete { gap:8px; } }
  @media (max-width: 1100px) {
    html[data-ui="facile"] #facile .fc-carnet { grid-template-columns:1fr 1fr; overflow-y:auto; }
    html[data-ui="facile"] #facile .fc-colonne:nth-child(3) { grid-column:1 / -1; }
  }
  @media (max-width: 800px) {
    html[data-ui="facile"] #facile { font-size:17px; }
    #facile .fc-tete { padding:4px 10px; min-height:52px; gap:8px; }
    #facile .fc-station, #facile .fc-heure { display:none; }
    #facile .fc-rx { font-size:12px; padding:4px 10px; }
    #facile .fc-bascule button:first-child { display:none; }
    #facile .fc-vue { padding:10px; overflow-y:auto; }
    #facile .fc-sats { grid-template-columns:1fr; }
    #facile .fc-liste { overflow:visible; }
    #facile .fc-suivre, #facile .fc-carnet, #facile .fc-reglages { display:flex; flex-direction:column; overflow:visible; flex:none; }
    #facile .fc-ciel-boite { height:min(70vw, 300px); flex:none; }
    #facile .fc-suivre-d, #facile .fc-saisie, #facile .fc-der { overflow:visible; }
    #facile .fc-colonne { flex:none; }
    #facile .fc-heros-nom { font-size:34px; }
    #facile .fc-ps { grid-template-columns:56px 1fr auto; } #facile .fc-ps .fc-btn { grid-column:1 / -1; }
    #facile .fc-rail button { min-height:64px; font-size:10px; padding:0; }
    #facile .fc-stations { display:flex; flex-direction:column; overflow:visible; }
    #facile .fc-mat { overflow:visible; flex:none; }
    #facile .fc-pastille { padding:0 10px; font-size:13px; }
    #facile .fc-freq { font-size:21px; } #facile .fc-trio b, #facile .fc-deux b { font-size:21px; } #facile .fc-tete h1 small { display:none; }
    #facile .fc-bas { flex-wrap:wrap; } #facile .fc-ico { width:26px; height:26px; }
    #facile .fc-rail { padding:4px 4px; gap:2px; }
    #facile .fc-indicatif { font-size:28px; }
  }
"""

    /** The script: reads the page's E, P and C, draws the tabs, does what the other tabs do through the same addresses. */
    const val JS = """
// ------------------------------------------------------------------ the Facile interface (FacilePagePc): one state with the other interfaces (E, P, C)
var FC = { dernierNom: '', onglet: 'satellites', portee: 'fav', mode: '', filtre: '', modes: {}, modesLu: false, dernier: 0, sigSats: '', sigPass: '', passPortee: 'tous',
  rs: '', rr: '', cw: null, props: [], lieu: null, hist: null, qrz: null, qrzPour: '', cible: null, cibleMs: 0, glisse: false, envoiMs: 0 };
const FC_ONGLETS = ['satellites', 'suivre', 'carnet', 'decoder', 'passages', 'station', 'reglages'];
const fcOn = () => document.documentElement.dataset.ui === 'facile' && !window.SATME_TELEPHONE;
const fcT = (k, fr) => APT(k, fr);
const fcPlein = s => String(s || '').toUpperCase().replace(/\s/g, '');
const fcMhz = hz => hz == null ? '—' : (hz / 1e6).toFixed(hz % 1000 === 0 ? 3 : 4).replace('.', ',');
const fcKhz = hz => (hz >= 0 ? '+' : '−') + (Math.abs(hz) / 1000).toFixed(1).replace('.', ',') + ' kHz';
function fcRose(az) {
  const r = fcT('fc_rose', 'N,NNE,NE,ENE,E,ESE,SE,SSE,S,SSO,SO,OSO,O,ONO,NO,NNO').split(',');
  return r[Math.round(((az % 360) + 360) % 360 / 22.5) % 16];
}
function fcMsg(id, t, err) { const e = g(id); e.textContent = t; e.classList.toggle('err', !!err); }
function fcSauve(k, x) { try { localStorage.setItem(k, x); } catch (e) {} }
function fcLis(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }

/** A tab shown; the others hidden. */
function fcVue(n) {
  if (!FC_ONGLETS.includes(n)) n = 'satellites';
  FC.onglet = n; fcSauve('satme.facile.onglet', n);
  FC_ONGLETS.forEach(x => { g('fc-v-' + x).hidden = x !== n; const b = g('fc-t-' + x); b.classList.toggle('actif', x === n); if (x === n) b.setAttribute('aria-current', 'page'); else b.removeAttribute('aria-current'); });
  if (n === 'satellites') { fcModesCharge(); g('fc-cherche').focus(); }
  if (n === 'station') { fcStationOuvre(); }
  if (n === 'decoder') { fdecOuvre(); }
  if (n === 'carnet') { chargeCarnet(); fcRapports(); g('fc-c-call').focus(); }
  fcRend(true);
}
/** The badges of every satellite, asked once (they change with the SatNOGS DB only). */
async function fcModesCharge() {
  if (FC.modesLu) return;
  try { const j = await (await fetch('api/modes')).json(); if (j && j.ok) { FC.modes = j.modes || {}; FC.modesLu = true; FC.sigSats = ''; fcRend(true); } } catch (x) {}
}
/** The satellites with a pass under way or to come, once each, the soonest first. */
function fcSatsListe() {
  const n = Date.now(), vus = new Set(), l = [];
  (P || []).filter(p => p.los > n).sort((a, b) => a.aos - b.aos).forEach(p => { if (!vus.has(p.catnum)) { vus.add(p.catnum); l.push(p); } });
  return l;
}
function fcBadges(n) { return FC.modes[String(n)] || []; }
function fcQuand(p, n) {
  return n >= p.aos ? fcT('fc_en_cours', 'Passage en cours') + ' · ' + fcT('fc_fin_dans', 'fin dans') + ' ' + duree(p.los - n) :
    fcT('fc_dans', 'Dans') + ' ' + duree(p.aos - n) + ' · ' + fcT('fc_elmax', 'élévation max') + ' ' + Math.round(p.elMax) + '°';
}
function fcSatsRend() {
  const n = Date.now(), suivi = E && E.suivi ? E.suivi.catnum : -1, f = fcPlein(FC.filtre).replace(/[^A-Z0-9]/g, '');
  const l = fcSatsListe().filter(p => (FC.portee === 'tous' || p.fav) && (!FC.mode || fcBadges(p.catnum).includes(FC.mode)) &&
    (!f || p.nom.toUpperCase().replace(/[^A-Z0-9]/g, '').includes(f))).slice(0, 120);
  const sig = [FC.portee, FC.mode, f, suivi, FC.modesLu, l.map(p => p.catnum + (p.fav ? '*' : '') + (n >= p.aos ? '!' : '')).join(',')].join('|');
  if (sig !== FC.sigSats) {
    FC.sigSats = sig;
    g('fc-sats').innerHTML = l.map(p => '<div class="fc-sat' + (p.catnum === suivi ? ' suivi' : '') + (n >= p.aos ? ' encours' : '') + '" role="listitem" data-n="' + p.catnum + '">' +
      '<button type="button" class="fc-btn fc-etoile" data-act="fav" aria-pressed="' + !!p.fav + '" aria-label="' + escA(fcT('fc_fav', 'Favori')) + '">' + (p.fav ? '★' : '☆') + '</button>' +
      '<div class="fc-sat-t"><b>' + esc(p.nom) + '<span class="fc-bs">' + fcBadges(p.catnum).map(b => '<i class="fc-b ' + b + '">' + b + '</i>').join('') + '</span></b><span class="fc-q" data-aos="' + p.aos + '" data-los="' + p.los + '" data-el="' + p.elMax + '"></span></div>' +
      '<button type="button" class="fc-btn ' + (p.catnum === suivi ? '' : 'fc-primaire') + '" data-act="suivre">' + (p.catnum === suivi ? fcT('fc_suivi', 'Suivi ✓') : fcT('fc_suivre', 'Suivre')) + '</button></div>').join('') ||
      '<div class="fc-vide">' + (FC.portee === 'fav' && !f && !FC.mode ? fcT('fc_aucun_fav', 'Aucun favori : touche « Tous » puis ☆ pour en choisir.') : fcT('fc_aucun', 'Aucun satellite ne correspond.')) + '</div>';
  }
  g('fc-sats').querySelectorAll('[data-aos]').forEach(e => { const p = { aos: +e.dataset.aos, los: +e.dataset.los, elMax: +e.dataset.el }; txt2(e, fcQuand(p, n)); });
}
function txt2(e, t) { if (e.textContent !== t) e.textContent = t; }
function fcPortees() {
  document.querySelectorAll('#fc-sat-portee [data-p]').forEach(b => b.setAttribute('aria-pressed', b.dataset.p === FC.portee));
  document.querySelectorAll('#fc-sat-modes [data-m]').forEach(b => b.setAttribute('aria-pressed', b.dataset.m === FC.mode));
  document.querySelectorAll('#fc-pas-portee [data-p]').forEach(b => b.setAttribute('aria-pressed', b.dataset.p === FC.passPortee));
}

// ---- Suivre
function fcSuivreRend() {
  const n = Date.now(), s = E && E.suivi, p = E && E.position, pa = E && E.passage;
  const btn = g('fc-s-btn');
  if (!s) {
    txt('fc-s-nom', fcT('fc_aucun_suivi', 'Aucun satellite suivi'));
    txt('fc-s-etat', fcT('fc_aucun_suivi_d', 'Choisis un satellite : le poste et le rotor le suivront.'));
    g('fc-s-sens').hidden = true;
    ['fc-s-az', 'fc-s-el', 'fc-s-fin', 'fc-s-dl', 'fc-s-ul'].forEach(i => txt(i, '—')); txt('fc-s-dop', '');
    g('fc-ciel').innerHTML = cielSvg();
    btn.className = 'fc-btn fc-gros fc-primaire';
    if (FC.dernier) { txt('fc-s-btn', fcT('fc_reprendre', 'Reprendre') + ' : ' + (FC.dernierNom || FC.dernier)); btn.dataset.act = 'reprendre'; }
    else { txt('fc-s-btn', fcT('fc_choisir', 'Choisir un satellite')); btn.dataset.act = 'choisir'; }
    g('fc-s-em').hidden = true; txt('fc-s-mat', fcMateriel());
    return;
  }
  FC.dernier = s.catnum; FC.dernierNom = s.nom; fcSauve('satme.facile.dernier', String(s.catnum)); fcSauve('satme.facile.dernierNom', s.nom);
  txt('fc-s-nom', s.nom);
  const enCours = pa && n >= pa.aos && n <= pa.los;
  const sens = g('fc-s-sens');
  if (enCours && p) {
    const monte = p.vitesse < 0;
    sens.hidden = false; sens.className = 'fc-sens ' + (monte ? 'monte' : 'descend');
    txt2(sens, monte ? '↗ ' + fcT('fc_monte', 'MONTE') : '↘ ' + fcT('fc_descend', 'DESCEND'));
    txt('fc-s-etat', fcT('fc_en_cours', 'Passage en cours')); g('fc-s-etat').className = 'fc-heros-etat vivant';
  } else {
    sens.hidden = true; g('fc-s-etat').className = 'fc-heros-etat';
    txt('fc-s-etat', pa ? fcT('fc_prochain', 'Prochain passage dans') + ' ' + duree(pa.aos - n) + ' · ' + hm(pa.aos) + ' · ' + fcT('fc_se_leve', 'se lève au') + ' ' + fcRose(pa.azAos) + ' · ' + fcT('fc_monte_a', 'monte à') + ' ' + Math.round(pa.elMax) + '°'
      : fcT('fc_pas_de_passage', 'Pas de passage prévu pour le moment.'));
  }
  txt('fc-s-az', p ? Math.round(p.az) + '° ' + fcRose(p.az) : '—');
  txt('fc-s-el', p ? Math.round(p.el) + '°' : '—');
  txt('fc-s-fin-l', enCours ? fcT('fc_fin', 'Fin du passage') : fcT('fc_debut', 'Début du passage'));
  txt('fc-s-fin', pa ? (enCours ? duree(pa.los - n) + ' · ' + hm(pa.los) : duree(pa.aos - n) + ' · ' + hm(pa.aos)) : '—');
  fcDoppler('fc-s-dl', 'fc-s-dop', 'fc-s-ul');
  g('fc-ciel').innerHTML = cielSvg();
  const em = g('fc-s-em'), ems = E.emetteurs || [];
  em.hidden = ems.length < 2;
  const opts = ems.map((t, i) => '<option value="' + i + '">' + esc(t.desc + (t.mode ? ' · ' + t.mode : '')) + '</option>').join('');
  if (em.dataset.vu !== opts) { em.dataset.vu = opts; em.innerHTML = opts; }
  if (document.activeElement !== em) em.value = String(E.emetteur);
  btn.className = 'fc-btn fc-gros fc-arret'; btn.dataset.act = 'arreter';
  txt('fc-s-btn', fcT('fc_arreter', 'Arrêter le suivi'));
  txt('fc-s-mat', fcMateriel());
}
function fcMateriel() {
  if (!E) return '';
  const c = E.cat, r = E.rotor;
  return fcT('fc_poste', 'Poste') + ' : ' + (c && c.connecte ? c.modele + (c.simule ? ' (' + fcT('fc_simule', 'simulé') + ')' : '') : fcT('fc_non_connecte', 'non connecté')) + ' · ' +
    fcT('fc_rotor', 'Rotor') + ' : ' + (r && r.connecte ? (r.az == null ? '—' : Math.round(r.az) + '° / ' + Math.round(r.el || 0) + '°') + (r.simule ? ' (' + fcT('fc_simule', 'simulé') + ')' : '') : fcT('fc_non_connecte', 'non connecté'));
}
/** The Doppler, read only: the frequency heard here, the shift from the satellite's own, the uplink the page computes. */
function fcDoppler(idDl, idDop, idUl) {
  const tr = E && E.emetteurs && E.emetteurs[E.emetteur], dl = E && E.ciel ? E.ciel.dl : null, ul = E && E.ciel ? E.ciel.ul : null;
  txt(idDl, dl == null ? '—' : fcMhz(dl) + ' MHz'); if (idUl) txt(idUl, ul == null ? '—' : fcMhz(ul) + ' MHz');
  let dop = '';
  if (tr && dl != null && tr.dlBas) {
    const rest = tr.lineaire && tr.dlHaut ? (E.repos != null ? E.repos : (tr.dlBas + tr.dlHaut) / 2) : tr.dlBas;
    const cal = E.reglageSat ? E.reglageSat.calib : 0;
    dop = fcT('fc_doppler', 'Doppler') + ' ' + fcKhz(dl - rest - cal) + ' · ' + fcT('fc_au_sat', 'au satellite') + ' ' + fcMhz(rest) + ' MHz';
  }
  txt(idDop, dop);
}

// ---- Passages
function fcPassagesRend() {
  const n = Date.now(), suivi = E && E.suivi ? E.suivi.catnum : -1;
  let l = (P || []).filter(p => p.los > n);
  if (FC.passPortee === 'fav') l = l.filter(p => p.fav);
  if (FC.passPortee === 'suivi') l = ((E && E.passagesSuivi) || []).filter(p => p.los > n).map(p => Object.assign({ catnum: suivi }, p));
  l = l.slice().sort((a, b) => a.aos - b.aos).slice(0, 80);
  txt('fc-pas-n', l.length + ' ' + fcT('fc_passages', 'passages'));
  const sig = FC.passPortee + '|' + suivi + '|' + l.map(p => p.catnum + ':' + p.aos).join(',');
  if (sig !== FC.sigPass) {
    FC.sigPass = sig;
    g('fc-pass').innerHTML = l.map(p => '<div class="fc-ps' + (p.catnum === suivi ? ' suivi' : '') + '" data-n="' + p.catnum + '"><div>' + rosace(p.trace, p.elMax, 62) + '</div>' +
      '<div><b>' + esc(p.nom) + '</b><span class="fc-q" data-aos="' + p.aos + '" data-los="' + p.los + '" data-el="' + p.elMax + '"></span></div>' +
      '<div class="fc-ps-h">' + hm(p.aos) + '<span class="fc-q">' + fcT('fc_jusqua', 'jusqu’à') + ' ' + hm(p.los) + '</span></div>' +
      '<button type="button" class="fc-btn ' + (p.catnum === suivi ? '' : 'fc-primaire') + '" data-act="suivre">' + (p.catnum === suivi ? fcT('fc_suivi', 'Suivi ✓') : fcT('fc_suivre', 'Suivre')) + '</button></div>').join('') ||
      '<div class="fc-vide">' + fcT('fc_aucun_passage', 'Aucun passage à venir.') + '</div>';
  }
  g('fc-pass').querySelectorAll('[data-aos]').forEach(e => { txt2(e, fcQuand({ aos: +e.dataset.aos, los: +e.dataset.los, elMax: +e.dataset.el }, n)); });
}

// ---- Carnet: the form
function fcCw() {
  if (FC.cw !== null) return FC.cw;
  const tr = E && E.emetteurs && E.emetteurs[E.emetteur];
  return !!(tr && /CW/i.test(tr.mode || '') && !tr.lineaire);
}
function fcRapports() {
  const cw = fcCw(), l = cw ? ['599', '589', '579', '559', '449'] : ['59', '57', '55', '53', '51'];
  if (!l.includes(FC.rs)) FC.rs = l[0];
  if (!l.includes(FC.rr)) FC.rr = l[0];
  const h = k => l.map(x => '<button type="button" class="fc-btn" data-k="' + k + '" data-v="' + x + '" aria-pressed="' + (FC[k] === x) + '">' + x + '</button>').join('');
  const a = h('rs'), b = h('rr');
  if (g('fc-c-rs').dataset.vu !== a) { g('fc-c-rs').dataset.vu = a; g('fc-c-rs').innerHTML = a; }
  if (g('fc-c-rr').dataset.vu !== b) { g('fc-c-rr').dataset.vu = b; g('fc-c-rr').innerHTML = b; }
}
function fcPre() {
  const s = E && E.suivi, tr = E && E.emetteurs && E.emetteurs[E.emetteur], dl = E && E.ciel ? E.ciel.dl : null;
  const h = (s ? '<span class="fc-puce">🛰 ' + esc(s.nom) + '</span>' : '<span class="fc-puce alerte">' + esc(fcT('fc_choisis_sat', 'Choisis d’abord un satellite')) + '</span>') +
    '<span class="fc-puce">🕒 ' + new Date().toISOString().slice(11, 16) + ' UTC</span>' +
    (dl != null ? '<span class="fc-puce">' + fcMhz(dl) + ' MHz</span>' : '') +
    (tr && (tr.mode || tr.poste) ? '<span class="fc-puce">' + esc(tr.poste || tr.mode) + '</span>' : '');
  if (g('fc-c-pre').dataset.vu !== h) { g('fc-c-pre').dataset.vu = h; g('fc-c-pre').innerHTML = h; }
  g('fc-c-save').disabled = !s;
}
let fcMinuteur = null, fcMinuteurQrz = null;
function fcCherche() {
  clearTimeout(fcMinuteur); clearTimeout(fcMinuteurQrz);
  fcMinuteur = setTimeout(async () => {
    const saisie = fcPlein(v('fc-c-call')), b = base(saisie);
    if (b.length < 3 || !/[0-9]/.test(b)) { FC.props = []; FC.lieu = null; FC.hist = null; FC.qrz = null; fcPropsRend(); fcQuiRend(); return; }
    let j = null;
    try { j = await (await fetch('api/carnet/propositions?c=' + enc(saisie))).json(); } catch (x) { return; }
    if (fcPlein(v('fc-c-call')) !== saisie) return;
    FC.lieu = j && j.base ? j : null; FC.etat = j && j.etat;
    FC.props = (j.propositions || []).filter(p => p.c !== saisie).slice(0, 5);
    fcPropsRend();
    let h = null;
    try { h = await (await fetch('api/carnet/station?c=' + enc(b))).json(); } catch (x) {}
    if (fcPlein(v('fc-c-call')) !== saisie) return;
    FC.hist = h; fcLocAuto(); fcQuiRend();
    // The directory (QRZ) a moment later, when it is set up: name, place, square.
    fcMinuteurQrz = setTimeout(async () => {
      let f = null;
      try { f = await (await fetch('api/qrz?c=' + enc(saisie))).json(); } catch (x) {}
      if (fcPlein(v('fc-c-call')) !== saisie) return;
      FC.qrz = f && f.ok ? f : null; FC.qrzPour = saisie; fcLocAuto(); fcQuiRend();
    }, 500);
  }, 150);
}
/** The square of the station, filled in when the operator has not typed one: the directory's, else the log's most frequent. */
function fcLocAuto() {
  const l = g('fc-c-loc');
  if (l.dataset.tape === '1') return;
  const q = FC.qrz && FC.qrzPour === fcPlein(v('fc-c-call')) ? FC.qrz : null, h = FC.hist;
  const x = (q && q.carre) || (h && h.carres && h.carres[0]) || '';
  if (x && l.value !== x) l.value = x;
}
function fcPropsRend() {
  g('fc-c-props').innerHTML = FC.props.map((p, i) => '<button type="button" data-i="' + i + '">' + esc(p.c) + '<small>' + [p.nm ? esc(p.nm.split(' ')[0]) : '', esc(p.l)].filter(x => x).join(' · ') + '</small></button>').join('');
}
function fcQuiRend() {
  const c = fcPlein(v('fc-c-call')), q = FC.qrz && FC.qrzPour === c ? FC.qrz : null, h = FC.hist, ls = FC.lieu;
  const bloc = g('fc-c-qui');
  if (!c) { bloc.innerHTML = '<div class="fc-t">' + esc(fcT('fc_le_contact', 'Le contact')) + '</div><div class="fc-petit">' + esc(fcT('fc_le_contact_d', 'Tape un indicatif : son nom, son lieu, la distance et le cap apparaissent ici.')) + '</div>'; return; }
  const der = h && h.contacts && h.contacts[0];
  const nom = q ? q.nom : der && der.nm ? der.nm : '';
  const lieu = q ? [q.qth, q.etat, q.pays].filter(x => x).join(' · ') : der && der.qth ? der.qth : (ls && ls.py ? ls.py : '');
  const loc = v('fc-c-loc') || (q && q.carre) || '';
  const moi = E && E.observateur;
  let ou = null, faible = false;
  const ct = carreLL(loc);
  if (ct && moi) ou = versLui(moi, ct);
  else if (q && q.km != null) ou = q;
  else if (h && h.km != null && !(ls && ls.op)) ou = h;
  else if (ls && ls.clat != null && moi) { ou = versLui(moi, { lat: ls.clat, lon: ls.clon }); faible = true; }
  const etat = h && h.total ? '<div class="fc-fait">' + esc(fcT('fc_deja', 'Déjà contacté')) + ' ' + h.total + ' ' + esc(h.total > 1 ? fcT('fc_fois', 'fois') : fcT('fc_fois1', 'fois')) +
    (h.sats && h.sats.length ? ' · ' + esc(h.sats[0]) : '') + '</div>' : '<div class="fc-nouveau">' + esc(fcT('fc_nouveau', 'Nouveau contact !')) + '</div>';
  bloc.innerHTML = '<div class="fc-t">' + esc(fcT('fc_le_contact', 'Le contact')) + '</div>' +
    '<div class="fc-qui-call">' + (ls && ls.dr ? '<span title="' + escA(ls.py || '') + '">' + esc(ls.dr) + '</span> ' : '') + esc(q && q.indicatif ? q.indicatif : c) + '</div>' +
    (nom ? '<div class="fc-qui-nom">' + esc(nom) + '</div>' : '') +
    (lieu ? '<div class="fc-qui-lieu">' + esc(lieu) + '</div>' : '') + (loc ? '<div class="fc-qui-lieu">' + esc(fcT('fc_locator_l', 'Locator')) + ' ' + esc(loc.toUpperCase()) + '</div>' : '') +
    (ou && ou.km != null ? '<div class="fc-qui-dist">' + (faible ? '≈ ' : '') + ou.km.toLocaleString('fr-FR') + ' km · ' + esc(fcT('fc_cap', 'cap')) + ' ' + ou.azimut + '° ' + esc(ou.rose || fcRose(ou.azimut)) + '</div>' : '') + etat;
}
function fcPassageRend() {
  const n = Date.now(), pa = E && E.passage, s = E && E.suivi, p = E && E.position;
  const bloc = g('fc-c-pas');
  if (!s || !pa) { const h = '<div class="fc-t">' + esc(fcT('fc_le_passage', 'Le passage')) + '</div><div class="fc-petit">' + esc(fcT('fc_pas_de_sat', 'Aucun satellite suivi.')) + '</div>'; if (bloc.dataset.vu !== h) { bloc.dataset.vu = h; bloc.innerHTML = h; } return; }
  const enCours = n >= pa.aos && n <= pa.los;
  const h = '<div class="fc-t">' + esc(fcT('fc_le_passage', 'Le passage')) + ' · ' + esc(s.nom) + '</div>' +
    '<div class="fc-pas-compte">' + (enCours ? 'LOS ' + esc(fcT('fc_dans_min', 'dans')) + ' ' + duree(pa.los - n) : 'AOS ' + esc(fcT('fc_dans_min', 'dans')) + ' ' + duree(pa.aos - n)) + '</div>' +
    '<div class="fc-pas-l">AOS <b>' + hm(pa.aos) + '</b> (' + esc(fcRose(pa.azAos)) + ' ' + Math.round(pa.azAos) + '°) → LOS <b>' + hm(pa.los) + '</b> (' + esc(fcRose(pa.azLos)) + ' ' + Math.round(pa.azLos) + '°)</div>' +
    '<div class="fc-pas-l">' + esc(fcT('fc_elmax', 'élévation max')) + ' <b>' + Math.round(pa.elMax) + '°</b>' + (p ? ' · ' + esc(fcT('fc_maintenant', 'maintenant')) + ' <b>' + Math.round(p.az) + '° ' + esc(fcRose(p.az)) + '</b> / <b>' + Math.round(p.el) + '°</b>' : '') + '</div>';
  if (bloc.innerHTML !== h && bloc.dataset.vu !== h) { bloc.dataset.vu = h; bloc.innerHTML = h; }
}

// ---- Carnet: where in the satellite's band (a linear transponder: the cursor; an FM channel: its Doppler shift)
function fcBandeRend() {
  const bloc = g('fc-c-bande'), tr = E && E.emetteurs && E.emetteurs[E.emetteur], dl = E && E.ciel ? E.ciel.dl : null;
  const titre = '';
  const em = g('fc-b-em'), ems = (E && E.emetteurs) || [];
  em.hidden = !E || !E.suivi || ems.length < 2;
  const opts = ems.map((t, i) => '<option value="' + i + '">' + esc(t.desc + (t.mode ? ' · ' + t.mode : '')) + '</option>').join('');
  if (em.dataset.vu !== opts) { em.dataset.vu = opts; em.innerHTML = opts; }
  if (E && document.activeElement !== em) em.value = String(E.emetteur);
  if (!E || !E.suivi || !tr) { bloc.dataset.sig = ''; const h = titre + '<div class="fc-petit">' + esc(fcT('fc_bande_rien', 'Suis un satellite pour voir où tu es dans sa bande.')) + '</div>'; if (bloc.dataset.vu !== h) { bloc.dataset.vu = h; bloc.innerHTML = h; } return; }
  const lin = tr.lineaire && tr.dlBas && tr.dlHaut && tr.dlHaut > tr.dlBas;
  const cal = E.reglageSat ? E.reglageSat.calib : 0;
  if (!lin) {
    bloc.dataset.sig = '';
    const dec = dl != null && tr.dlBas ? dl - tr.dlBas - cal : null;
    const f = dec == null ? 0.5 : Math.max(0, Math.min(1, 0.5 + dec / 2 / (dl > 300e6 ? 12000 : 6000)));
    const h = titre + (ems.length < 2 ? '<div class="fc-petit">' + esc(tr.desc) + '</div>' : '') + '<div class="fc-bande-val">' + fcMhz(tr.dlBas) + ' MHz <span class="fc-petit">' + esc(tr.mode || '') + '</span></div>' +
      '<div class="fc-fm-jauge" aria-hidden="true"><span class="fc-centre"></span><span class="fc-curseur" style="left:' + (100 * f).toFixed(1) + '%"></span></div>' +
      '<div class="fc-bande-lib">' + esc(fcT('fc_doppler_ici', 'Chez toi, avec le Doppler')) + '</div><div class="fc-bande-val">' + fcMhz(dl) + ' MHz' + (dec == null ? '' : ' <span class="fc-petit">(' + fcKhz(dec) + ')</span>') + '</div>' +
      '<div class="fc-petit">' + esc(fcT('fc_fm_note', 'Un seul canal FM : le poste suit le Doppler tout seul.')) + '</div>';
    if (bloc.dataset.vu !== h) { bloc.dataset.vu = h; bloc.innerHTML = h; }
    return;
  }
  // A linear transponder: the downlink bar with its cursor (receive), the uplink bar following it (read only).
  const rest = FC.cible != null && Date.now() - FC.cibleMs < 1800 ? FC.cible : (E.repos != null ? E.repos : (tr.dlBas + tr.dlHaut) / 2);
  const f = Math.max(0, Math.min(1, (rest - tr.dlBas) / (tr.dlHaut - tr.dlBas)));
  const fu = tr.inverse ? 1 - f : f;
  const sig = tr.desc + '|' + tr.dlBas + '|' + tr.dlHaut + '|' + tr.ulBas + '|' + tr.ulHaut + '|' + tr.inverse;
  if (bloc.dataset.sig !== sig) {
    bloc.dataset.sig = sig; bloc.dataset.vu = '';
    bloc.innerHTML = titre + '<div class="fc-petit">' + (ems.length < 2 ? esc(tr.desc) : '') + (tr.inverse ? ' ' + esc(fcT('fc_inverseur', 'inverseur')) : '') + '</div>' +
      '<div class="fc-bande-lib">' + esc(fcT('fc_descente', 'Descente (tu écoutes)')) + '</div>' +
      '<div class="fc-lecteur" id="fc-lect" role="slider" tabindex="0" aria-label="' + escA(fcT('fc_curseur', 'Fréquence d’écoute dans la bande')) + '" aria-valuemin="' + tr.dlBas + '" aria-valuemax="' + tr.dlHaut + '"><span class="fc-centre"></span><span class="fc-curseur" id="fc-curs"></span></div>' +
      '<div class="fc-bornes"><span>' + fcMhz(tr.dlBas) + '</span><span>' + fcMhz((tr.dlBas + tr.dlHaut) / 2) + '</span><span>' + fcMhz(tr.dlHaut) + '</span></div>' +
      '<div class="fc-bande-val" id="fc-b-val"></div><div class="fc-petit" id="fc-b-dop"></div>' +
      '<div class="fc-pas-boutons"><button type="button" class="fc-btn" data-pas="-1000">◀ 1 kHz</button><button type="button" class="fc-btn" data-pas="0">' + esc(fcT('fc_centre', 'Centre')) + '</button><button type="button" class="fc-btn" data-pas="1000">1 kHz ▶</button></div>' +
      (tr.ulBas ? '<div class="fc-bande-lib">' + esc(fcT('fc_montee', 'Montée (suit, rien n’est émis d’ici)')) + '</div><div class="fc-lecteur lecture" aria-hidden="true"><span class="fc-curseur" id="fc-curs-u"></span></div>' +
      '<div class="fc-bornes"><span>' + fcMhz(tr.inverse ? tr.ulHaut : tr.ulBas) + '</span><span id="fc-b-ul"></span><span>' + fcMhz(tr.inverse ? tr.ulBas : tr.ulHaut) + '</span></div>' : '');
  }
  g('fc-curs').style.left = (100 * f).toFixed(2) + '%';
  const u = g('fc-curs-u'); if (u) u.style.left = (100 * fu).toFixed(2) + '%';
  g('fc-lect').setAttribute('aria-valuenow', Math.round(rest));
  txt('fc-b-val', fcMhz(rest) + ' MHz ' + fcT('fc_au_sat', 'au satellite') + ' · ' + Math.round((rest - tr.dlBas) / 1000) + ' kHz ' + fcT('fc_du_bas', 'du bas'));
  txt('fc-b-dop', (dl != null ? fcT('fc_chez_toi', 'Chez toi') + ' ' + fcMhz(dl) + ' MHz (' + fcT('fc_doppler', 'Doppler') + ' ' + fcKhz(dl - rest - cal) + ')' : '') + (E.repos == null ? ' · ' + fcT('fc_milieu', 'au milieu') : ''));
  const ul = g('fc-b-ul'); if (ul) txt('fc-b-ul', E.ciel && E.ciel.ul != null ? fcMhz(E.ciel.ul) : '');
  // The contacts of this satellite in the last hour, as ticks on the bar.
  const t0 = Date.now() - 3600e3, marques = (typeof C !== 'undefined' ? C : []).filter(x => x.sat === E.suivi.nom && x.t > t0 && x.dl).map(x => (x.dl * 1e6 - tr.dlBas) / (tr.dlHaut - tr.dlBas)).filter(x => x >= 0 && x <= 1);
  const lect = g('fc-lect'), cle = marques.map(x => x.toFixed(3)).join(',');
  if (lect.dataset.marques !== cle) { lect.dataset.marques = cle; lect.querySelectorAll('.fc-trace').forEach(e => e.remove()); marques.forEach(x => { const e = document.createElement('span'); e.className = 'fc-trace'; e.style.left = (100 * x) + '%'; lect.appendChild(e); }); }
}
/** The reception tuned from the cursor: the same call as the USB wheel and the Suivi tab's rest buttons (api/repos, a shift from where the rest is). */
function fcAccorde(cibleHz) {
  const tr = E && E.emetteurs && E.emetteurs[E.emetteur];
  if (!tr || !tr.lineaire || !tr.dlBas || !tr.dlHaut) return;
  cibleHz = Math.round(Math.max(tr.dlBas, Math.min(tr.dlHaut, cibleHz)));
  const ici = E.repos != null ? E.repos : (tr.dlBas + tr.dlHaut) / 2, d = cibleHz - ici;
  FC.cible = cibleHz; FC.cibleMs = Date.now();
  if (Math.abs(d) >= 1) { const q = fetch('api/repos?d=' + d, { method: 'POST' }); if (q && q.catch) q.catch(() => {}); setTimeout(tic, 150); }
  fcBandeRend();
}
function fcLecteurHz(ev) {
  const tr = E.emetteurs[E.emetteur], r = g('fc-lect').getBoundingClientRect();
  const f = Math.max(0, Math.min(1, (ev.clientX - r.left) / r.width));
  return tr.dlBas + f * (tr.dlHaut - tr.dlBas);
}
/** The transponder bar of the engine (E.bande): the downlink in the band, the margins out of band, the zone, the FT4/FT8 points and the beacons. Nothing when the edges are not known. */
function fcPbRend() {
  const bloc = g('fc-c-pb'), b = E && E.bande;
  if (!bloc) return;
  if (!b) { if (bloc.dataset.vu !== '') { bloc.dataset.vu = ''; bloc.innerHTML = ''; } return; }
  const m = b.marge * 100, l = 100 - 2 * m, bord = b.pres * l;
  const pc = x => (100 * x).toFixed(2) + '%';
  let h = '<div class="fc-pb" aria-hidden="true"><span class="fc-pb-bande" style="left:' + m + '%;width:' + l + '%"></span>' +
    '<span class="fc-pb-bord" style="left:' + m + '%;width:' + bord + '%"></span><span class="fc-pb-bord" style="left:' + (m + l - bord) + '%;width:' + bord + '%"></span>';
  (b.points || []).forEach(p => { h += p.balise ? '<span class="fc-pb-balise" title="' + escA(p.nom) + '" style="left:' + pc(p.pos) + '"></span>'
    : '<span class="fc-pb-point" title="' + escA(p.nom) + '" style="left:' + pc(p.pos - (p.largeur || 0) / 2) + ';width:' + pc(p.largeur || 0.015) + '"></span>'; });
  h += '<span class="fc-pb-curs" style="left:' + pc(b.pos) + '"></span></div>';
  const kh = hz => (Math.abs(hz) / 1000).toFixed(1).replace('.', ',') + ' kHz';
  const t = b.zone === 'HORS_BANDE' ? fcT('fc_pb_hors', 'Hors bande') + ' : ' + kh(b.hors)
    : b.zone === 'PRES_DU_BORD' ? fcT('fc_pb_bord', 'Près du bord de la bande') : fcT('fc_pb_dans', 'Dans la bande');
  h += '<div class="fc-pb-txt' + (b.zone === 'HORS_BANDE' ? ' fc-pb-hors' : '') + '">' + esc(t) + ' · ' + fcKhz(b.ecart) + ' ' + esc(fcT('fc_pb_centre', 'du centre')) +
    (b.inverse ? ' · ' + esc(fcT('fc_inverseur', 'inverseur')) : '') + (b.ul != null ? ' · ' + esc(fcT('fc_pb_montee', 'montée')) + ' ' + fcMhz(b.ul) : '') + '</div>';
  if (bloc.dataset.vu !== h) { bloc.dataset.vu = h; bloc.innerHTML = h; }
}
function fcCarnetRend() {
  fcPre(); fcRapports(); fcPassageRend();
  if (!FC.glisse) fcBandeRend();
  fcPbRend();
  const l = (typeof C !== 'undefined' ? C : []).slice(0, 30);
  const h = l.map(x => '<div><b>' + esc(x.c) + '</b><span>' + esc(x.sat) + ' · ' + esc(x.md) + ' · ' + esc(x.rs) + '/' + esc(x.rr) + '</span><span>' + new Date(x.t).toISOString().slice(11, 16) + '</span></div>').join('') ||
    '<div class="fc-petit">' + esc(fcT('fc_aucun_contact', 'Pas encore de contact.')) + '</div>';
  if (g('fc-c-der').dataset.vu !== h) { g('fc-c-der').dataset.vu = h; g('fc-c-der').innerHTML = h; }
  g('fc-c-depose').hidden = !(typeof C !== 'undefined' && C.some(x => !x.envoye));
}
async function fcEnregistre() {
  const c = fcPlein(v('fc-c-call'));
  if (!c) { fcMsg('fc-c-msg', fcT('fc_il_faut_indicatif', 'Il faut un indicatif.'), true); g('fc-c-call').focus(); return; }
  if (!E || !E.suivi) { fcMsg('fc-c-msg', fcT('fc_choisis_sat', 'Choisis d’abord un satellite'), true); return; }
  const tr = E.emetteurs && E.emetteurs[E.emetteur], dl = E.ciel ? E.ciel.dl : null, nom = E.suivi.nom;
  const j = await post('api/carnet/ajoute?c=' + enc(c) + '&l=' + enc(v('fc-c-loc')) + '&rs=' + enc(FC.rs) + '&rr=' + enc(FC.rr) + '&n=' + enc(v('fc-c-note')));
  if (j && j.ok) {
    fcMsg('fc-c-msg', c + ' ' + fcT('fc_enregistre', 'enregistré') + ' · ' + nom + (dl != null ? ' · ' + fcMhz(dl) + ' MHz' : '') + (tr && tr.mode ? ' ' + tr.mode : ''));
    ['fc-c-call', 'fc-c-loc', 'fc-c-note'].forEach(i => g(i).value = ''); g('fc-c-loc').dataset.tape = '';
    FC.props = []; FC.lieu = null; FC.hist = null; FC.qrz = null; fcPropsRend(); fcQuiRend();
    chargeCarnet(); g('fc-c-call').focus();
  } else fcMsg('fc-c-msg', (j && j.erreur) || fcT('fc_pas_enregistre', 'Pas enregistré.'), true);
}

// ---- Réglages
function fcReglagesRend() {
  const sig = APP.d.theme;
  if (g('fc-themes').dataset.vu !== sig) {
    g('fc-themes').dataset.vu = sig;
    g('fc-themes').innerHTML = AP_THEMES.map(t => '<button type="button" class="fc-theme" data-t="' + t + '"' + (t === 'auto' ? '' : ' data-theme="' + t + '"') + ' aria-pressed="' + (t === APP.d.theme) + '"><i></i>' + esc(APT('ap_th_' + t, t)) + '</button>').join('');
  }
  g('fc-reg-station').innerHTML = esc(E ? [E.indicatif, E.locator].filter(x => x).join(' · ') : '') + '<br><span class="fc-petit">' + esc(fcMateriel()) + '</span>';
}
function fcEntete() {
  txt('fc-station', E ? [E.indicatif, E.locator].filter(x => x).join(' · ') : '');
  txt('fc-heure', hm(Date.now(), true) + (utc() ? ' UTC' : ''));
  g('fc-tx').hidden = g('h-tx').hidden;
  fcPastilles();
}
function fcRend(force) {
  if (!fcOn() || !E) return;
  fcEntete(); fcPortees();
  if (FC.onglet === 'satellites') fcSatsRend();
  if (FC.onglet === 'suivre') fcSuivreRend();
  if (FC.onglet === 'carnet') fcCarnetRend();
  if (FC.onglet === 'passages') fcPassagesRend();
  if (FC.onglet === 'station') fcStationRend();
  if (FC.onglet === 'decoder') fdRend();
  if (FC.onglet === 'reglages') fcReglagesRend();
  if (force) window.dispatchEvent(new Event('resize'));
}

// ---- Events
function fcLie() {
  document.querySelectorAll('#facile [data-fc-v]').forEach(b => b.onclick = () => fcVue(b.dataset.fcV));
  fcStationLie();
  document.querySelectorAll('#facile [data-fc-ui]').forEach(b => b.onclick = () => apRegle('interface', b.dataset.fcUi));
  document.querySelectorAll('#facile [data-ouvre]').forEach(b => b.onclick = async () => { await apRegle('interface', 'complete'); vue(b.dataset.ouvre); });
  g('fc-tx').onclick = () => apRegle('interface', 'complete');
  g('fc-cherche').oninput = () => { FC.filtre = g('fc-cherche').value; fcRend(); };
  g('fc-sat-portee').onclick = ev => { const b = ev.target.closest('[data-p]'); if (b) { FC.portee = b.dataset.p; fcSauve('satme.facile.portee', FC.portee); fcRend(); } };
  g('fc-sat-modes').onclick = ev => { const b = ev.target.closest('[data-m]'); if (b) { FC.mode = FC.mode === b.dataset.m ? '' : b.dataset.m; fcRend(); } };
  g('fc-pas-portee').onclick = ev => { const b = ev.target.closest('[data-p]'); if (b) { FC.passPortee = b.dataset.p; fcRend(); } };
  const suivreOuFav = async ev => {
    const b = ev.target.closest('[data-act]'), ligne = ev.target.closest('[data-n]'); if (!b || !ligne) return;
    const n = +ligne.dataset.n;
    if (b.dataset.act === 'fav') { const p = (P || []).find(x => x.catnum === n); await post('api/favori?catnum=' + n + '&on=' + (p && p.fav ? 0 : 1)); await chargeListe(); fcRend(); }
    if (b.dataset.act === 'suivre') { await post('api/suivre?catnum=' + n); FC.dernier = n; FC.sigSats = ''; FC.sigPass = ''; if (!E || !E.suivi || E.suivi.catnum !== n) { try { E = await (await fetch('api/etat')).json(); } catch (x) {} } fcVue('suivre'); }
  };
  g('fc-sats').onclick = suivreOuFav; g('fc-pass').onclick = suivreOuFav;
  g('fc-s-btn').onclick = async () => {
    const a = g('fc-s-btn').dataset.act;
    if (a === 'arreter') { if (E && E.suivi) { FC.dernier = E.suivi.catnum; FC.dernierNom = E.suivi.nom; } await post('api/suivre/rien'); }
    else if (a === 'reprendre' && FC.dernier) await post('api/suivre?catnum=' + FC.dernier);
    else fcVue('satellites');
    FC.sigSats = ''; fcRend();
  };
  g('fc-s-em').onchange = async () => { await post('api/emetteur?i=' + g('fc-s-em').value); };
  g('fc-b-em').onchange = async () => { await post('api/emetteur?i=' + g('fc-b-em').value); FC.cible = null; g('fc-c-bande').dataset.sig = ''; };
  // The log
  const call = g('fc-c-call');
  call.oninput = () => { g('fc-c-loc').dataset.tape = ''; fcQuiRend(); fcCherche(); };
  call.onkeydown = ev => { if (ev.key === 'Enter') fcEnregistre(); };
  g('fc-c-loc').oninput = () => { g('fc-c-loc').dataset.tape = g('fc-c-loc').value ? '1' : ''; fcQuiRend(); };
  g('fc-c-loc').onkeydown = g('fc-c-note').onkeydown = ev => { if (ev.key === 'Enter') fcEnregistre(); };
  g('fc-c-props').onclick = ev => { const b = ev.target.closest('[data-i]'); if (!b) return; const p = FC.props[+b.dataset.i]; if (!p) return; call.value = p.c; if (p.l && g('fc-c-loc').dataset.tape !== '1') g('fc-c-loc').value = p.l; FC.props = []; fcPropsRend(); fcQuiRend(); fcCherche(); };
  const rap = ev => { const b = ev.target.closest('[data-k]'); if (b) { FC[b.dataset.k] = b.dataset.v; g('fc-c-rs').dataset.vu = ''; g('fc-c-rr').dataset.vu = ''; fcRapports(); } };
  g('fc-c-rs').onclick = rap; g('fc-c-rr').onclick = rap;
  g('fc-c-save').onclick = fcEnregistre;
  g('fc-c-depose').onclick = async () => { fcMsg('fc-c-depot', fcT('fc_envoi', 'envoi…')); const j = await post('api/carnet/depose'); fcMsg('fc-c-depot', j && j.dit ? j.dit : ''); chargeCarnet(); };
  // The band's cursor: a drag or a click tunes the reception (api/repos); the arrows and the buttons move it by 1 kHz (Shift: 5).
  const bande = g('fc-c-bande');
  bande.addEventListener('pointerdown', ev => {
    const l = ev.target.closest('#fc-lect'); if (!l) return;
    FC.glisse = true; l.setPointerCapture(ev.pointerId); fcAccorde(fcLecteurHz(ev)); ev.preventDefault();
  });
  bande.addEventListener('pointermove', ev => {
    if (!FC.glisse) return;
    FC.cible = fcLecteurHz(ev); FC.cibleMs = Date.now();
    if (Date.now() - FC.envoiMs > 200) { FC.envoiMs = Date.now(); fcAccorde(FC.cible); } else fcBandeRend();
  });
  const fin = ev => { if (!FC.glisse) return; FC.glisse = false; if (g('fc-lect')) fcAccorde(fcLecteurHz(ev)); };
  bande.addEventListener('pointerup', fin); bande.addEventListener('pointercancel', () => { FC.glisse = false; });
  bande.addEventListener('keydown', ev => {
    const l = ev.target.closest('#fc-lect'); if (!l || !E) return;
    const tr = E.emetteurs[E.emetteur], rest = E.repos != null ? E.repos : (tr.dlBas + tr.dlHaut) / 2, pas = ev.shiftKey ? 5000 : 1000;
    if (ev.key === 'ArrowLeft' || ev.key === 'ArrowDown') { fcAccorde((FC.cible != null && Date.now() - FC.cibleMs < 1800 ? FC.cible : rest) - pas); ev.preventDefault(); }
    if (ev.key === 'ArrowRight' || ev.key === 'ArrowUp') { fcAccorde((FC.cible != null && Date.now() - FC.cibleMs < 1800 ? FC.cible : rest) + pas); ev.preventDefault(); }
    if (ev.key === 'Home') { fcAccorde(tr.dlBas); ev.preventDefault(); } if (ev.key === 'End') { fcAccorde(tr.dlHaut); ev.preventDefault(); }
  });
  bande.addEventListener('click', ev => {
    const b = ev.target.closest('[data-pas]'); if (!b || !E) return;
    const tr = E.emetteurs[E.emetteur]; if (!tr || !tr.lineaire) return;
    const rest = FC.cible != null && Date.now() - FC.cibleMs < 1800 ? FC.cible : (E.repos != null ? E.repos : (tr.dlBas + tr.dlHaut) / 2);
    fcAccorde(b.dataset.pas === '0' ? (tr.dlBas + tr.dlHaut) / 2 : rest + (+b.dataset.pas));
  });
  g('fc-themes').onclick = ev => { const b = ev.target.closest('[data-t]'); if (b) { apRegle('theme', b.dataset.t); g('fc-themes').dataset.vu = ''; } };
}
/** The texts in the station's language once the page has them (called by apTextes). */
function fcTextes() {
  document.querySelectorAll('#facile [data-aph]').forEach(e => { if (APP.textes[e.dataset.aph]) e.placeholder = APP.textes[e.dataset.aph]; });
  document.querySelectorAll('#facile [data-apt-titre]').forEach(e => { if (APP.textes[e.dataset.aptTitre]) e.title = APP.textes[e.dataset.aptTitre]; });
  FC.sigModeles = '';
  FC.sigSats = ''; FC.sigPass = '';
}
(function () {
  if (window.SATME_TELEPHONE || !g('facile')) return;
  FC.portee = fcLis('satme.facile.portee') === 'tous' ? 'tous' : 'fav';
  FC.dernier = +(fcLis('satme.facile.dernier') || 0) || 0; FC.dernierNom = fcLis('satme.facile.dernierNom') || '';
  fcLie();
  const o = fcLis('satme.facile.onglet'); if (o && FC_ONGLETS.includes(o)) FC.onglet = o;
  setInterval(() => { if (fcOn()) fcRend(); }, 1000);
  window.addEventListener('keydown', ev => {
    if (!fcOn() || ev.ctrlKey || ev.altKey || ev.metaKey || !'1234567'.includes(ev.key) || ev.key.length !== 1 || ['INPUT', 'SELECT', 'TEXTAREA'].includes(ev.target.tagName || '')) return;
    fcVue(FC_ONGLETS[+ev.key - 1]); ev.stopPropagation();
  }, true);
})();

// ---- Station: the rig and the mast, connected from here (the page's own addresses), their state always shown
// What the connection asks, per model of the list: the page's model, and for a lone FT-817 or IC-705 the pair's one side.
const FC_MODELES = [['IC9700', 'Icom IC-9700', 'IC9700', 0], ['IC9100', 'Icom IC-9100', 'IC9100', 0], ['IC910', 'Icom IC-910H', 'IC910', 0], ['TS2000', 'Kenwood TS-2000', 'TS2000', 0],
  ['FT817', 'Yaesu FT-817', 'PAIRE', 0], ['IC705', 'Icom IC-705', 'PAIRE', 1], ['THD72', 'Kenwood TH-D72', 'THD72', 0], ['SIM', 'Essai sans matériel (IC-9700 simulé)', 'SIM', 0]];
FC.ports = []; FC.essai = { poste: false, rotor: false }; FC.sigModeles = '';
/** The state of a rig or a mast in one word: ok, essai (trying), err (failed, with the reason), off. */
function fcEtatMat(quoi) {
  const d = E && E[quoi === 'poste' ? 'cat' : 'rotor'], r = E && E.reco && E.reco[quoi === 'poste' ? 'cat' : 'rotor'];
  if (!d) return { k: 'non', t: fcT('fc_non_connecte', 'non connecté') };
  if (FC.essai[quoi]) return { k: 'essai', t: fcT('fc_essai', 'Essai en cours…') };
  if (d.connecte) return { k: d.muet ? 'err' : 'ok', t: d.muet ? fcT('fc_muet', 'Connecté mais muet') : fcT('fc_connecte', 'Connecté') };
  if (r && (r.etat === 'essai' || r.etat === 'attente')) return { k: 'essai', t: fcT('fc_reco_en_cours', 'Reconnexion au démarrage…') + (r.sur ? ' ' + Math.max(r.essai, 1) + '/' + r.sur : '') };
  const st = String(d.statut || '');
  if (/^échec|^echec|erreur|error/i.test(st)) return { k: 'err', t: fcT('fc_echec', 'Échec') };
  if (r && r.etat === 'abandon') return { k: 'err', t: fcT('fc_non_connecte', 'non connecté') };
  if (quoi === 'rotor' && r && r.memo && !(E.reco && E.reco.autoRotor)) return { k: 'non', t: fcT('fc_memorise_non_reco', 'mémorisé, non reconnecté au démarrage') };
  return { k: 'non', t: fcT('fc_non_connecte', 'non connecté') };
}
function fcModeleNom(m) { const x = FC_MODELES.find(y => y[2] === m && (m !== 'PAIRE')) || FC_MODELES.find(y => y[0] === m); return m === 'PAIRE' ? 'FT-817 / IC-705' : x ? x[1] : m; }
function fcPastilles() {
  [['poste', 'fc-p-poste', fcT('fc_poste', 'Poste')], ['rotor', 'fc-p-rotor', fcT('fc_rotor', 'Rotor')]].forEach(([q, id, nom]) => {
    const e = fcEtatMat(q), b = g(id), d = E && E[q === 'poste' ? 'cat' : 'rotor'];
    const t = nom + (e.k === 'ok' && q === 'poste' && d.modele ? ' ' + fcModeleNom(d.modele) : e.k === 'ok' ? '' : ' · ' + e.t);
    b.className = 'fc-pastille ' + e.k; txt2(g(id + '-t'), t);
  });
}
/** What to do, in plain words, for a failure said by SatMe-PC (its French words, like the page's own « cxGenre »). */
function fcGenre(t) {
  const x = String(t || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
  if (/demonstration/.test(x)) return 'demo';
  if (/aucun port|aucun adaptateur|port introuvable|no device|aucun port serie|absent/.test(x)) return 'port';
  if (/refuse|autorise|permission|denied|dialout/.test(x)) return 'acces';
  if (/repond|reponse|muet|silen|aucune reponse/.test(x)) return 'muet';
  if (/interface d'un autre|port d'un poste/.test(x)) return 'autre_poste';
  if (/ouvr|open/.test(x)) return 'ouverture';
  return 'autre';
}
function fcAideRend(quoi, raison, genre) {
  const a = g('fc-' + quoi + '-aide');
  if (!raison && !genre) { a.hidden = true; return; }
  const k = genre || fcGenre(raison);
  const faire = fcT('fc_f_' + k + '_' + quoi, fcT('fc_f_' + k, ''));
  a.hidden = false;
  a.innerHTML = '<b>' + esc(fcT('fc_pourquoi_' + k, 'Ça n’a pas marché')) + '</b>' + (raison ? '<div>' + esc(raison) + '</div>' : '') + (faire ? '<div>' + esc(faire) + '</div>' : '');
}
async function fcPortsCharge() {
  try { FC.ports = await (await fetch('api/ports')).json(); } catch (x) { FC.ports = []; }
  FC.sigPorts = ''; fcStationRend();
}
function fcStationOuvre() { fcPortsCharge(); fcRend(); }
/** The ports for a list: the adapter's own name first; the likely one for the model marked and chosen when nothing is. */
function fcPortsListe(sel, prefere, modeleId) {
  const chiffres = (modeleId.match(/\d{3,4}/) || [''])[0];
  const probable = i => chiffres && FC.ports[i] && new RegExp('ic-?' + chiffres, 'i').test(FC.ports[i].serie || FC.ports[i].libelle || '');
  const h = '<option value="-1">' + esc(FC.ports.length ? fcT('fc_choisir_port', '— choisir le port —') : fcT('fc_aucun_port', 'aucun port USB trouvé')) + '</option>' +
    FC.ports.map((p, i) => '<option value="' + p.index + '">' + (probable(i) ? '★ ' : '') + esc(p.libelle) + '</option>').join('');
  if (sel.dataset.vu !== h) {
    sel.dataset.vu = h; const avant = sel.value; sel.innerHTML = h;
    let v0 = avant && avant !== '-1' && FC.ports.some(p => String(p.index) === avant) ? avant : null;
    if (v0 === null && prefere != null && FC.ports.some(p => p.index === prefere)) v0 = String(prefere);
    if (v0 === null) { const i = FC.ports.findIndex((p, k) => probable(k) && (p.serie || '').trim().toUpperCase().replace(/_/g, ' ').endsWith(' A')); const j = i >= 0 ? i : FC.ports.findIndex((p, k) => probable(k)); if (j >= 0) v0 = String(FC.ports[j].index); }
    sel.value = v0 === null ? '-1' : v0;
  }
}
/** The port the memory of the last connection points at, found again by identity (the adapter, not its number). */
function fcPortMemo(m) {
  if (!m || !m.cle) return null;
  const n = s => String(s || '').trim().toLowerCase().replace(/_/g, ' ');
  const p = FC.ports.find(x => n(x.cle) === n(m.cle) && x.port === m.port);
  return p ? p.index : null;
}
function fcStationRend() {
  if (!E) return;
  // The rig
  const e = fcEtatMat('poste'), c = E.cat, r = E.reco || {};
  const mem = r.cat && r.cat.memo;
  const modeles = FC_MODELES.map(m => '<option value="' + m[0] + '">' + esc(m[1]) + '</option>').join('');
  const sm = g('fc-poste-modele');
  if (sm.dataset.vu !== modeles) { sm.dataset.vu = modeles; sm.innerHTML = modeles; const m0 = c && c.connecte ? c.modele : mem ? mem.modele : (c && c.modele) || 'IC9700'; sm.value = FC_MODELES.some(y => y[0] === m0) ? m0 : (m0 === 'PAIRE' ? 'FT817' : 'IC9700'); }
  const choix = FC_MODELES.find(y => y[0] === sm.value) || FC_MODELES[0];
  const pp = g('fc-poste-port'); fcPortsListe(pp, fcPortMemo(mem), choix[0]);
  pp.disabled = sm.value === 'SIM'; g('fc-poste-port').parentElement.parentElement.hidden = sm.value === 'SIM';
  g('fc-poste-etat').className = 'fc-statut ' + e.k; g('fc-poste-etat').innerHTML = '<i></i>' + esc(e.t);
  let det = c ? String(c.statut || '') : '';
  if (r.cat && r.cat.etat === 'abandon' && !c.connecte) det = fcT('fc_reco_abandon', 'Au démarrage, SatMe-PC n’a pas pu rouvrir le poste') + (r.cat.texte === 'absent' ? ' : ' + fcT('fc_f_absent', 'câble débranché ou poste éteint') : r.cat.texte ? ' : ' + r.cat.texte : '') + '.';
  txt('fc-poste-detail', det);
  const lect = g('fc-poste-lect'); lect.hidden = !(c && c.connecte);
  if (c && c.connecte) {
    const dl = c.dl != null ? c.dl : E.ciel && E.ciel.dl;
    txt('fc-poste-f', dl != null ? fcMhz(dl) + ' MHz' : '—'); txt('fc-poste-m', c.mode || (FC.lect && FC.lect.mode) || '—');
    const s = FC.lect && FC.lect.smetre != null ? FC.lect.smetre : null;
    txt('fc-poste-s', s == null ? '—' : s <= 9 ? 'S' + Math.round(s) : 'S9+' + Math.round((s - 9) * 10));
  }
  const btn = g('fc-poste-btn'), on = c && c.connecte;
  btn.className = 'fc-btn fc-gros ' + (on ? 'fc-arret' : 'fc-primaire'); btn.dataset.act = on ? 'deco' : 'co'; btn.disabled = FC.essai.poste;
  txt('fc-poste-btn', FC.essai.poste ? fcT('fc_essai', 'Essai en cours…') : on ? fcT('fc_deconnecter', 'Déconnecter') : fcT('fc_connecter', 'Connecter'));
  // The mast
  const er = fcEtatMat('rotor'), ro = E.rotor;
  const lien = g('fc-rotor-lien');
  if (!lien.dataset.init && ro) { lien.dataset.init = '1'; lien.value = ro.simule ? 'SIM' : ro.lien === 'ROTCTLD' ? 'ROTCTLD' : 'GS232'; g('fc-rotor-hote').value = ro.hote || ''; g('fc-rotor-tcp').value = ro.tcp || ''; }
  g('fc-rotor-port-l').hidden = lien.value !== 'GS232'; g('fc-rotor-res-l').hidden = lien.value !== 'ROTCTLD';
  fcPortsListe(g('fc-rotor-port'), fcPortMemo(r.rotor && r.rotor.memo) != null ? fcPortMemo(r.rotor.memo) : (ro && ro.port >= 0 ? ro.port : null), 'rotor');
  g('fc-rotor-etat').className = 'fc-statut ' + er.k; g('fc-rotor-etat').innerHTML = '<i></i>' + esc(er.t);
  let dr = ro ? String(ro.statut || '') : '';
  if (r.rotor && r.rotor.etat === 'abandon' && !ro.connecte) dr = fcT('fc_reco_abandon_r', 'Au démarrage, SatMe-PC n’a pas pu rouvrir le rotor') + (r.rotor.texte === 'absent' ? ' : ' + fcT('fc_f_absent', 'câble débranché ou poste éteint') : r.rotor.texte ? ' : ' + r.rotor.texte : '') + '.';
  txt('fc-rotor-detail', dr);
  const lr = g('fc-rotor-lect'); lr.hidden = !(ro && ro.connecte);
  if (ro && ro.connecte) {
    const f = (a, b) => a == null ? '—' : Math.round(a) + '° / ' + Math.round(b || 0) + '°';
    txt('fc-rotor-r', f(ro.az, ro.el)); txt('fc-rotor-c', f(ro.azCible, ro.elCible));
    txt('fc-rotor-s', ro.attente ? fcT('fc_attend_lever', 'attend le lever') : ro.suit ? fcT('fc_oui', 'oui') : fcT('fc_non', 'non'));
  }
  const br = g('fc-rotor-btn'), onr = ro && ro.connecte;
  br.className = 'fc-btn fc-gros ' + (onr ? 'fc-arret' : 'fc-primaire'); br.dataset.act = onr ? 'deco' : 'co'; br.disabled = FC.essai.rotor;
  txt('fc-rotor-btn', FC.essai.rotor ? fcT('fc_essai', 'Essai en cours…') : onr ? fcT('fc_deconnecter', 'Déconnecter') : fcT('fc_connecter', 'Connecter'));
  // At the start
  const rb = g('fc-reco-btn'), auto = !(E.reco && E.reco.auto === false);
  rb.setAttribute('aria-pressed', auto); txt('fc-reco-btn', (auto ? '✓ ' : '') + fcT('fc_reco', 'Reconnecter au démarrage') + ' : ' + (auto ? fcT('fc_oui', 'oui') : fcT('fc_non', 'non')));
  const rr = g('fc-reco-rotor'), autoR = !!(E.reco && E.reco.autoRotor);
  rr.setAttribute('aria-pressed', autoR); txt('fc-reco-rotor', (autoR ? '✓ ' : '') + fcT('fc_reco_rotor', 'Reconnecter le rotor au démarrage') + ' : ' + (autoR ? fcT('fc_oui', 'oui') : fcT('fc_non', 'non')));
  const ms = [mem ? fcT('fc_poste', 'Poste') + ' : ' + fcModeleNom(mem.modele) : '', r.rotor && r.rotor.memo ? fcT('fc_rotor', 'Rotor') + ' : ' + (r.rotor.memo.modele === 'ROTCTLD' ? 'rotctld' : 'GS-232') : ''].filter(x => x);
  txt('fc-reco-etat', ms.length ? fcT('fc_retenu', 'Retenu') + ' : ' + ms.join(' · ') : fcT('fc_rien_retenu', 'Rien de retenu pour le moment.'));
}
/** A connection followed to its end: the result said in words, and what to do when it failed (nothing else is sent). */
async function fcConnecte(quoi, url) {
  FC.essai[quoi] = true; fcMsg('fc-' + quoi + '-msg', fcT('fc_connexion', 'Connexion…')); fcAideRend(quoi, '', ''); fcStationRend();
  const cle = quoi === 'poste' ? 'cat' : 'rotor';
  try {
    const j = await post(url), n = j && j.essai;
    if (!n) { fcMsg('fc-' + quoi + '-msg', fcT('fc_pas_de_reponse', 'SatMe-PC n’a pas répondu.'), true); return; }
    const fin = Date.now() + 25000; let d = null;
    while (Date.now() < fin) {
      await new Promise(r => setTimeout(r, 500));
      let e; try { e = await (await fetch('api/etat')).json(); } catch (x) { continue; }
      d = e && e[cle]; if (e) E = e;
      if (d && d.essaiFini >= n) break; d = null;
    }
    if (!d) { fcMsg('fc-' + quoi + '-msg', fcT('fc_delai', 'Pas de réponse au bout de 25 secondes.'), true); fcAideRend(quoi, '', 'delai'); return; }
    if (!d.connecte) { const raison = String(d.statut || '').replace(/^échec : /, ''); fcMsg('fc-' + quoi + '-msg', fcT('fc_pas_connecte', 'Pas connecté.'), true); fcAideRend(quoi, raison + ((d.diag || []).length ? ' · ' + d.diag.slice(-2).join(' · ') : ''), ''); return; }
    if (quoi === 'poste' && !d.simule) {
      // A port that opens is not yet a rig that answers: its link guard says so within a few seconds.
      for (let i = 0; i < 8; i++) {
        await new Promise(r => setTimeout(r, 750));
        try { const e2 = await (await fetch('api/etat')).json(); E = e2; if (e2.cat && e2.cat.muet) { fcMsg('fc-poste-msg', fcT('fc_muet', 'Connecté mais muet'), true); fcAideRend('poste', e2.cat.liaison || e2.cat.statut || '', 'muet'); return; } } catch (x) {}
      }
    }
    fcMsg('fc-' + quoi + '-msg', fcT('fc_test_ok', 'Connexion réussie : ') + String(d.statut || ''));
  } finally { FC.essai[quoi] = false; fcStationRend(); fcPastilles(); }
}
function fcStationLie() {
  const sm = g('fc-poste-modele');
  sm.onchange = () => { g('fc-poste-port').dataset.vu = ''; fcAideRend('poste', '', ''); fcStationRend(); };
  g('fc-poste-rel').onclick = fcPortsCharge; g('fc-rotor-rel').onclick = fcPortsCharge;
  g('fc-rotor-lien').onchange = () => { fcAideRend('rotor', '', ''); fcStationRend(); };
  g('fc-poste-btn').onclick = async () => {
    if (g('fc-poste-btn').dataset.act === 'deco') { await post('api/cat/deconnecter'); fcMsg('fc-poste-msg', fcT('fc_deconnecte', 'Déconnecté.')); fcAideRend('poste', '', ''); return; }
    const m = FC_MODELES.find(y => y[0] === g('fc-poste-modele').value) || FC_MODELES[0], port = g('fc-poste-port').value;
    if (m[0] !== 'SIM' && (port === '-1' || port === '')) { fcMsg('fc-poste-msg', fcT('fc_choisis_port', 'Choisis d’abord le port USB du poste.'), true); fcAideRend('poste', '', 'port'); return; }
    // A lone FT-817 or IC-705: the pair's RX side only (the TX side left empty).
    const u = m[0] === 'SIM' ? 'api/cat/connecter?modele=SIM' : 'api/cat/connecter?modele=' + m[2] + '&port=' + enc(port) + '&baud=0&portTx=-1&rxIc705=' + (m[2] === 'PAIRE' ? m[3] : 0) + '&txIc705=0&bandeTx=0';
    fcConnecte('poste', u);
  };
  g('fc-rotor-btn').onclick = async () => {
    if (g('fc-rotor-btn').dataset.act === 'deco') { await post('api/rotor/deconnecter'); fcMsg('fc-rotor-msg', fcT('fc_deconnecte', 'Déconnecté.')); fcAideRend('rotor', '', ''); return; }
    const l = g('fc-rotor-lien').value, port = g('fc-rotor-port').value;
    if (l === 'GS232' && (port === '-1' || port === '')) { fcMsg('fc-rotor-msg', fcT('fc_choisis_port', 'Choisis d’abord le port USB du poste.'), true); fcAideRend('rotor', '', 'port'); return; }
    const ro = E && E.rotor;
    fcConnecte('rotor', 'api/rotor/connecter?lien=' + (l === 'ROTCTLD' ? 'ROTCTLD' : 'GS232') + '&sim=' + (l === 'SIM' ? 1 : 0) + '&port=' + enc(l === 'GS232' ? port : (ro ? ro.port : 0)) + '&baud=' + (ro ? ro.baud : 9600) + '&hote=' + enc(v('fc-rotor-hote')) + '&tcp=' + enc(v('fc-rotor-tcp')));
  };
  g('fc-reco-rotor').onclick = async () => { const a = !!(E && E.reco && E.reco.autoRotor); await post('api/reconnexion?rotor=' + (a ? 0 : 1)); try { E = await (await fetch('api/etat')).json(); } catch (x) {} fcStationRend(); };
  g('fc-reco-btn').onclick = async () => { const auto = !(E && E.reco && E.reco.auto === false); await post('api/reconnexion?auto=' + (auto ? 0 : 1)); try { E = await (await fetch('api/etat')).json(); } catch (x) {} fcStationRend(); };
  // The IC-9700's read-only reading (frequency, mode, S-meter) while this tab is open.
  setInterval(async () => {
    if (!fcOn() || FC.onglet !== 'station' || !E || !E.cat || !E.cat.connecte || E.cat.modele !== 'IC9700' || E.cat.simule) { FC.lect = null; return; }
    try { const j = await (await fetch('api/poste/lecture')).json(); FC.lect = j && j.ok ? j : null; } catch (x) { FC.lect = null; }
  }, 2500);
}
/** Called by the appearance when the interface changes: the Facile one is drawn (or left). */
function fcInterface(actif) {
  if (window.SATME_TELEPHONE) return;
  const h = document.documentElement;
  if (actif) { fcVue(FC.onglet); chargeListe(); }
  document.querySelectorAll('#facile [data-fc-ui]').forEach(b => b.classList.toggle('actif', b.dataset.fcUi === h.dataset.ui));
}
"""
}
