/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

/**
 * The **CW tab** of SatMe-PC, in the « Modes » workspace beside SSTV, APRS and FT8/FT4: the same frame, the same tiles, no
 * scrolling of the page (the lists scroll in their own boxes), French and English through [ApparencePagePc] (`APT`, keys `cw_*`).
 *
 * - **Reception** — the strip of the rig, the RX and TX frequencies and the satellite (the page's own `.bd`), the audio waterfall
 *   (the note, the traces), the text of the trace followed read by the CW engine (each word tinted by how sure it was read, as in the
 *   skimmer), the validated callsigns, the speed (WPM), the step and the lock on a trace, « his station / my station », the sound's
 *   recording and the QSO noted into the log. The reader is chosen by the **IA setting** (auto / GPU / CPU / classic / none) and
 *   the engine really in use is said on the screen with its load.
 * - **Transmission** — needs a valid callsign only (nothing to arm), one gesture per message, the memories
 *   F1 to F8, the keyboard, the speed, the side tone (the page's own oscillator), STOP (button, Escape) at all times, the longest
 *   message, the simulation (the default: no byte to any rig). The page only asks; the guards are the server's
 *   ([fr.f4ioz.satcombo.pc.CwEmissionPc]). Nothing here repeats, answers or announces.
 *
 * The contact card floating over the tab when a callsign is typed: [FicheCwPc].
 *
 * Plain constants (the contact card's HTML only is put in), and the JS uses no template literal.
 */
object OngletCwPc {

    val CSS = """
  .cwp { padding:8px 12px; display:flex; flex-direction:column; gap:8px; }
  .cwp .carte { margin:0; padding:8px 10px; }
  .cwp-tete { display:flex; flex-wrap:wrap; gap:6px 8px; align-items:center; }
  .cwp-tete .cwp-titre { font-size:15px; white-space:nowrap; }
  .cwp-tete select { max-width:130px; }
  .cwp-esp { flex:1; }
  .cwp-moteur { padding:1px 9px; border-radius:20px; font-size:12px; background:var(--creux); border:1px solid var(--ligne); color:var(--texte-2); white-space:nowrap; }
  .cwp-moteur.gpu { color:var(--ok); border-color:color-mix(in srgb, var(--ok) 50%, transparent); }
  .cwp-moteur.cpu { color:var(--info); border-color:color-mix(in srgb, var(--info) 50%, transparent); }
  .cwp-moteur.repli { color:var(--warn); border-color:color-mix(in srgb, var(--warn) 55%, transparent); }
  .cwp-etat { padding:2px 12px; border-radius:20px; font-weight:800; font-size:12px; letter-spacing:.5px; white-space:nowrap; background:var(--s3); color:var(--texte-2); }
  .cwp-etat.armee { background:color-mix(in srgb, var(--warn) 20%, transparent); color:var(--warn); }
  .cwp-etat.emission { background:var(--tx); color:var(--sur-vif); animation:cwp-pulse 1s ease-in-out infinite; }
  @keyframes cwp-pulse { 50% { opacity:.55; } }
  .cwp-stop { background:var(--danger); color:#fff; border-color:var(--danger); font-weight:800; padding:4px 14px; }
  .cwp-grille { display:flex; flex-direction:column; gap:8px; }
  .cwp-g, .cwp-d { display:flex; flex-direction:column; gap:8px; min-width:0; }
  .cwp-liste { overflow-y:auto; border-radius:8px; background:var(--creux); padding:4px 6px; font-family:var(--mono); font-size:13px; min-height:60px; max-height:200px; }
  .cwp-l { display:grid; grid-template-columns:14px 62px 62px 52px 1fr auto 24px; gap:6px; align-items:baseline; padding:1px 2px; border-bottom:1px solid var(--ligne); cursor:pointer; }
  .cwp-l:hover { background:color-mix(in srgb, var(--rx) 7%, transparent); }
  .cwp-l.suivie { background:color-mix(in srgb, var(--rx) 14%, transparent); }
  .cwp-l.bruit { opacity:.5; } .cwp-l.hors { opacity:.4; }
  .cwp-l .t { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; letter-spacing:.5px; }
  .cwp-l .c { font-weight:800; color:var(--rx); }
  .cwp-l .cwp-cale { padding:0 2px; font-size:12px; line-height:1.2; }
  .cwp-cale-m { padding:1px 8px; font-size:12px; } .cwp-cale-m[aria-pressed="true"] { background:var(--rx); color:var(--sur-vif); border-color:var(--rx); }
  .cwp-cale-msg { min-height:0; } .cwp-cale-msg:empty { display:none; }
  .cwp-pt { display:inline-block; width:10px; height:10px; border-radius:5px; background:var(--texte-3); }
  .cwp-pt.sur { background:var(--ok); } .cwp-pt.probable { background:var(--warn); } .cwp-pt.bruit { background:var(--s3); }
  .cwp-texte { overflow-y:auto; border-radius:8px; background:var(--creux); padding:6px 8px; font-family:var(--mono); font-size:18px; line-height:1.5; letter-spacing:1px; word-break:break-word; min-height:70px; }
  .cwp-texte .vide { font-size:13px; color:var(--texte-2); letter-spacing:0; }
  .cwp-texte .moi { color:var(--tx); display:block; font-size:15px; }
  .cwp-texte .moi small { color:var(--texte-3); margin-right:6px; }
  .cwp-puces { display:flex; flex-wrap:wrap; gap:4px; }
  .cwp-puce { padding:1px 9px; border-radius:20px; background:var(--creux); border:1px solid var(--ligne); font-size:13px; font-weight:700; color:var(--rx); cursor:pointer; }
  .cwp-puce.lui { background:var(--rx); color:var(--sur-vif); }
  .cwp-chiffre { font-size:26px; font-weight:800; line-height:1; } .cwp-chiffre small { font-size:12px; font-weight:400; color:var(--texte-2); }
  .cwp-bloc { display:flex; gap:10px; align-items:center; flex-wrap:wrap; }
  .cwp-d .ligne { margin-top:4px; gap:4px 6px; }
  .cwp-d input[type=text], .cwp-d input:not([type]), .cwp-d input[type=number] { min-width:0; }
  .cwp-macros { display:grid; grid-template-columns:repeat(4, minmax(0,1fr)); gap:4px; }
  .cwp-macros button { padding:4px 4px; font-size:12px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; position:relative; }
  .cwp-macros button b { color:var(--texte-3); margin-right:3px; font-size:10px; }
  .cwp-tx.desarme .cwp-envoi { opacity:.45; pointer-events:none; }
  .cwp-tx.emet { border-color:var(--tx); box-shadow:0 0 0 1px var(--tx); }
  .cwp-saisie { width:100%; box-sizing:border-box; resize:none; font-family:var(--mono); text-transform:uppercase; min-height:38px; }
  .cwp-avert { color:var(--warn); font-size:12px; } .cwp-avert.rouge { color:var(--danger); }
  .cwp-tdb { display:grid; grid-template-columns:repeat(auto-fit, minmax(92px, 1fr)); gap:4px; margin:4px 0; }
  .cwp-tdb div { background:var(--creux); border-radius:6px; padding:3px 6px; line-height:1.15; }
  .cwp-tdb small { display:block; color:var(--texte-3); font-size:10px; } .cwp-tdb b { font-size:14px; font-variant-numeric:tabular-nums; }
  .cwp-tdb .ok b { color:var(--vert); } .cwp-tdb .mal b { color:var(--ambre); }
  .cwp-envoye { font-family:var(--mono); font-size:13px; letter-spacing:1px; min-height:18px; color:var(--tx); word-break:break-word; }
  .cwp-aide > summary { cursor:pointer; font-size:12px; color:var(--texte-2); margin-top:4px; }
  .cwp-vars { display:flex; flex-wrap:wrap; gap:3px; margin:3px 0; } .cwp-vars button { padding:1px 6px; font-size:11px; font-family:var(--mono); }
  .cwp-apercu { font-family:var(--mono); font-size:12px; padding:3px 6px; border-radius:6px; background:var(--creux); word-break:break-word; } .cwp-apercu.mal { color:var(--ambre); }
  .cwp-hist { max-height:64px; overflow-y:auto; font-size:11px; color:var(--texte-2); font-family:var(--mono); }
  .cwp-bk-v { padding:1px 9px; border-radius:20px; font-size:12px; font-weight:800; background:var(--creux); border:1px solid var(--ligne); color:var(--texte-2); white-space:nowrap; }
  .cwp-bk-v.actif { color:var(--ok); border-color:color-mix(in srgb, var(--ok) 50%, transparent); }
  .cwp-bk-v.coupe { color:var(--warn); border-color:color-mix(in srgb, var(--warn) 55%, transparent); }
  .cwp-bk button { padding:3px 9px; font-size:12px; }
  .cwp-fin { background:color-mix(in srgb, var(--ok) 12%, transparent); border-radius:6px; padding:3px 6px; font-size:12px; }
  #cw2-texte .skc-w, #cw2-texte .cwp-appel, .cwp-l .c { cursor:pointer; }
  .cwp-echo { margin:2px 0; } .cwp-echo b { font-size:12px; } .cwp-echo b.ok { color:var(--vert); } .cwp-echo b.mal { color:var(--ambre); }
  .cwp-barre { height:6px; background:var(--creux); border-radius:3px; overflow:hidden; } .cwp-barre i { display:block; height:100%; width:0; background:var(--tx); }
  @media (min-width:1101px) and (min-height:600px) {
    .cwp { height:100%; box-sizing:border-box; }
    .cwp .cwp-grille { flex:1; min-height:0; display:grid; grid-template-columns:minmax(0,1fr) clamp(380px, 30vw, 520px); }
    .cwp .cwp-g, .cwp .cwp-d { min-height:0; }
    .cwp .cwp-traces { flex:1 1 0; min-height:70px; display:flex; flex-direction:column; }
    .cwp .cwp-traces .cwp-liste { flex:1; max-height:none; min-height:0; }
    .cwp .cwp-lisible { flex:1.3 1 0; min-height:90px; display:flex; flex-direction:column; }
    .cwp .cwp-lisible .cwp-texte { flex:1; min-height:0; }
    .cwp .cwp-tx { flex:1 1 auto; min-height:0; overflow-y:auto; }
  }
"""

    val HTML = """
<div class="vue" id="v-cw" hidden>
<div class="cwp">
  <div class="carte cwp-tete">
    <b class="cwp-titre">CW</b>
    <button class="primaire" id="cw2-marche" onclick="cw2Marche()" data-apt="cw_ecouter">Écouter</button>
    <button class="arret" id="cw2-arret" hidden onclick="cw2Marche()" data-apt="cw_arreter">Arrêter</button>
    <span class="bascule-c" id="cw2-qui" role="group"><button id="cw2-q-lui" class="actif" onclick="cw2Qui('lui')" data-apt="cw_sa_station">Sa station</button><button id="cw2-q-moi" onclick="cw2Qui('moi')" data-apt="cw_ma_station">Ma station</button></span>
    <label class="petit" for="cw2-ia" data-apt="cw_ia">IA</label>
    <select id="cw2-ia" onchange="cw2Ia(this.value)" title="Quel lecteur lit la CW : la carte graphique, le processeur, le décodeur classique, ou rien" data-aptt="cw_t_ia">
      <option value="auto" data-apt="cw_ia_auto">auto</option><option value="gpu">GPU</option><option value="cpu">CPU</option><option value="classique" data-apt="cw_ia_classique">classique</option><option value="aucune" data-apt="cw_ia_aucune">aucune</option></select>
    <span class="cwp-moteur" id="cw2-moteur"></span>
    <button onclick="post('api/cw?efface=1').then(cw2Tic)" data-apt="cw_effacer">Effacer</button>
    <button class="discret" id="cw2-bil-ouvre" onclick="cw2BilOuvre()" title="Bilan CW du passage : mes messages, les échos revenus, les stations entendues, les QSO notés et la cause probable (lecture seule)" data-aptt="cw_t_bilan" data-apt="cw_bilan">📋 Bilan</button>
    <button class="discret" id="cw2-q-ouvre" onclick="cwqOuvre()" title="Ouvre la fenêtre flottante du QSO CW : indicatif, reports, texte décodé, message qui part, mémoires Alt+1 à Alt+6, STOP" data-aptt="cw_q_t_ouvre" data-apt="cw_q_ouvre">🗔 Fenêtre QSO</button>
    ${ModeDirectJs.BOUTON}
    <span class="cwp-esp"></span>
    <span class="bd bd-sb" id="cw2-radio" hidden role="button" tabindex="0"></span>
    <span class="cwp-etat" id="cw2-etat" role="status" aria-live="polite">INDICATIF MANQUANT</span>
    <button class="cwp-stop" id="cw2-stop" onclick="cw2Stop()" title="Coupe la manipulation et relâche le PTT (Échap)" data-aptt="cw_t_stop" data-apt="cw_stop">■ STOP</button>
  </div>
  <div class="f8-diag ambre" id="cw2-poste" role="status" hidden></div>
  ${ModeDirectJs.bandeau("cw")}
  <div class="cwp-grille">
    <div class="cwp-g">
      <div class="carte"><div class="ca-slot" data-ca-mode="cw"></div><div class="petit" id="cw2-info" style="margin-top:3px"></div></div>
      <div class="carte cwp-traces">
        <div class="paire"><b data-apt="cw_traces">Notes entendues</b><span class="petit" id="cw2-ntraces"></span><span class="cwp-esp"></span>
          <button class="cwp-cale-m" id="cw2-cale-m" aria-pressed="false" onclick="cw2CaleMode()" title="Le prochain clic sur la chute d’eau CW cale ma montée pour que mon écho tombe sur cette note (une fréquence seulement, rien n’est émis). 🎯 sur une ligne fait de même." data-aptt="cw_t_cale_m" data-apt="cw_cale_m">🎯 Se caler au clic</button>
          <button class="cwp-cale-m" id="cw2-cale-annule" hidden onclick="cw2AlAction('annule')" title="Remet le décalage d’émission d’avant le calage" data-aptt="cw_t_cale_annule" data-apt="cw_cale_annule">↶ Annuler le calage</button>
          <span id="cw2-leg"></span></div>
        <div class="petit cwp-cale-msg" id="cw2-cale-msg" aria-live="polite"></div>
        <div class="cwp-liste" id="cw2-liste"></div>
      </div>
      <div class="carte cwp-lisible">
        <div class="paire"><b id="cw2-t-titre" data-apt="cw_decode">Texte décodé</b><span class="petit" id="cw2-t-info"></span></div>
        <div class="cwp-texte" id="cw2-texte"></div>
      </div>
    </div>
    <div class="cwp-d">
      <div class="carte">
        <div class="cwp-bloc">
          <div><div class="cwp-chiffre"><span id="cw2-wpm">–</span> <small>WPM</small></div></div>
          <div><div class="cwp-chiffre"><span id="cw2-hz">–</span> <small>Hz</small></div></div>
          <div class="petit" id="cw2-snr"></div>
        </div>
        <div class="ligne"><span class="petit" data-apt="cw_pas">Pas</span>
          <button onclick="cw2Pas(-1)" aria-label="moins">−</button>
          <select id="cw2-pas" style="flex:none"><option>1</option><option>5</option><option selected>10</option><option>50</option></select><span class="petit">Hz</span>
          <button onclick="cw2Pas(1)" aria-label="plus">+</button>
          <label class="petit" style="margin-left:auto"><input type="checkbox" id="cw2-verrou" onchange="cw2Verrou(this.checked)"> <span data-apt="cw_verrou">verrouiller sur cette trace</span></label></div>
        <div class="petit" style="margin-top:6px" data-apt="cw_valides">Indicatifs validés</div>
        <div class="cwp-puces" id="cw2-valides"></div>
      </div>
      <div class="carte" id="cw2-qso">
        <div class="ligne" style="margin-top:0"><b data-apt="cw_qso">QSO</b><span class="petit" id="cw2-qso-etat"></span></div>
        <div class="ligne"><input id="cw2-call" placeholder="Indicatif" data-aptp="cw_ph_indicatif" style="flex:1;text-transform:uppercase;max-width:120px" oninput="cw2Lui(this.value)"><input id="cw2-loc" placeholder="Locator" data-aptp="cw_ph_loc" style="max-width:76px">
          <span class="petit">↑</span><input id="cw2-rs" value="599" style="max-width:48px" title="Le report envoyé ({RST}) : pris du signal mesuré quand tu cliques un indicatif décodé ; modifiable" data-aptt="cw_t_rs" oninput="this.dataset.main = '1'" onchange="cw2Regle('rst=' + enc(this.value))"><span class="petit">↓</span><input id="cw2-rr" value="599" style="max-width:48px"></div>
        <div class="ligne cwp-fin" id="cw2-fin" hidden><span id="cw2-fin-t" style="flex:1"></span><button class="primaire" onclick="cw2FinNote()" data-apt="cw_noter">Noter au carnet</button><button onclick="cw2FinNon()" aria-label="Ne pas noter" title="Ne pas noter">✕</button></div>
        <div class="ligne"><input id="cw2-note" placeholder="Note" data-aptp="cw_ph_note" style="flex:1"><button class="primaire" onclick="cw2Note()" data-apt="cw_noter">Noter au carnet</button></div>
        <div class="ligne rec-l"><button class="rouge rec-b" onclick="enregistre()">● Enregistrer le son</button><span class="val rec-d"></span><span class="petit rec-m"></span></div>
      </div>
      <div class="carte" id="cw2-cle">
        <details id="cw2-cle-d">
          <summary><b>🔑 Ma manipulation (la clé du poste)</b> <span class="petit" id="cw2-cle-r"></span></summary>
          <div class="petit aide">La CW que tu manipules sur le poste (IC-9700, TS-2000…) lue par SatMe, <b>en lecture seule</b> : rien n’est envoyé au poste. Elle s’affiche sous « Ma station ».</div>
          <div class="ligne"><span class="petit">Lecture</span>
            <select id="cw2-cle-s" style="flex:none" onchange="cw2CleReg('source=' + this.value)"><option value="aucune">aucune</option><option value="audio">audio du poste (note de contrôle)</option><option value="serie">ligne série (la clé câblée)</option></select></div>
          <div class="ligne" id="cw2-cle-a" hidden><span class="petit">Note de contrôle du poste</span><input id="cw2-cle-ton" type="number" min="300" max="1000" style="max-width:70px" onchange="cw2CleReg('ton=' + this.value)"><span class="petit">Hz (carte son = audio du poste)</span></div>
          <div id="cw2-cle-b" hidden>
            <div class="ligne"><span class="petit">Port</span><select id="cw2-cle-p" style="flex:1;min-width:0" onchange="cw2CleReg('port=' + enc(this.value))"></select>
              <span class="petit">ligne</span><select id="cw2-cle-l" style="flex:none" onchange="cw2CleReg('ligne=' + this.value)"></select></div>
            <div class="ligne"><label class="petit" title="Coché : la clé appuyée met la ligne à l’état bas"><input type="checkbox" id="cw2-cle-i" onchange="cw2CleReg('inverse=' + (this.checked ? 1 : 0))"> inverser (clé appuyée = ligne basse)</label>
              <span class="petit" id="cw2-cle-e" style="color:var(--ambre)"></span></div>
            <div class="petit aide">Câblage : une patte de la clé sur la ligne choisie de l’adaptateur USB-série, l’autre sur sa masse (GND), de préférence par un optocoupleur. Un adaptateur à part : un port déjà pris par le CAT ou le PTT est refusé. SatMe n’écrit rien sur le port.</div>
          </div>
          <div class="ligne"><span class="cwp-led" id="cw2-cle-led" title="Clé appuyée" style="width:12px;height:12px;border-radius:6px;background:#22303C;display:inline-block"></span>
            <span class="petit" id="cw2-cle-w"></span><button style="margin-left:auto;padding:3px 9px" onclick="cw2CleReg('efface=1')" title="Effacer le texte">✕</button></div>
          <div class="cwp-envoye" id="cw2-cle-t" style="max-height:60px;overflow-y:auto"></div>
        </details>
      </div>
      <div class="carte" id="cw2-al">
        <details id="cw2-al-d">
          <summary><b data-apt="cw_al_titre">📐 Aligner la montée (écho)</b> <span class="petit" id="cw2-al-r"></span></summary>
          <div class="petit" data-apt="cw_al_aide">Sur un transpondeur linéaire : l’écho de ta propre note est mesuré dans la descente, le décalage d’émission qu’il faut est proposé, et c’est toi qui l’appliques (ou pas). Rien n’est changé tout seul. Coupe la note de contrôle du poste (moniteur) pour une mesure juste.</div>
          <div class="ligne">
            <button id="cw2-al-cw" onclick="cw2AlAction('cw')" title="Après avoir envoyé toi-même un message CW (carte ci-dessus), mesure son écho. Rien n’est émis par ce bouton." data-aptt="cw_al_t_cw" data-apt="cw_al_cw">Mesurer l’écho de mon message</button>
            <button id="cw2-al-tune" onclick="cw2AlTune()" title="Une porteuse de quelques secondes au plus (le Tune de l’onglet FT8/FT4, avec ses garde-fous : limite de puissance, STOP, refus si le poste émet déjà), puis l’écho est mesuré." data-aptt="cw_al_t_tune" data-apt="cw_al_tune">Tune (porteuse courte) + mesurer</button>
            <button class="cwp-stop" onclick="cw2Stop(); cw2AlAction('stop')" title="Coupe le Tune et relâche le PTT" data-apt="cw_stop">■ STOP</button>
          </div>
          <div class="ligne"><span class="petit" data-apt="cw_al_plafond">Plafond du décalage (Hz)</span><input id="cw2-al-plaf" type="number" min="200" max="2500" style="max-width:76px" onchange="cw2AlAction('plafond=' + this.value)">
            <span class="petit" id="cw2-al-info"></span></div>
          <div class="cwp-avert" id="cw2-al-msg" aria-live="polite"></div>
          <div class="ligne" id="cw2-al-prop" hidden><span id="cw2-al-txt"></span>
            <button class="primaire" id="cw2-al-ok" onclick="cw2AlAction('applique')" data-apt="cw_al_appliquer">Appliquer</button></div>
          <div class="ligne"><button id="cw2-al-annule" onclick="cw2AlAction('annule')" hidden title="Remet le décalage d’émission d’avant" data-apt="cw_al_annuler">Annuler (revenir à l’ancienne valeur)</button></div>
          <div class="petit" id="cw2-al-j" style="max-height:70px;overflow-y:auto"></div>
        </details>
      </div>
      <div class="carte cwp-tx desarme" id="cw2-tx">
        <div class="ligne" style="margin-top:0"><b data-apt="cw_emettre">Émettre en CW</b><span class="pw-aff"></span><span class="petit" id="cw2-voie"></span></div>
        <div class="ligne" id="cw2-arm-l"><span class="petit" id="cw2-arm-t"></span></div>
        <div class="ligne cwp-bk" id="cw2-bk-l" hidden>
          <span class="petit" data-apt="cw_bk" title="Le break-in (BK-IN) du poste, relu régulièrement : sans lui, le manipulateur du poste ne fait que la tonalité locale, rien ne part." data-aptt="cw_t_bk">Break-in</span><b class="cwp-bk-v" id="cw2-bk-v">–</b>
          <select id="cw2-bk-s" style="flex:none" onchange="cw2BreakIn(this.value)" title="Régler le break-in du poste à la main" data-aptt="cw_t_bk_s"><option value="0" data-apt="cw_bk_0">coupé</option><option value="1" data-apt="cw_bk_1">semi</option><option value="2" data-apt="cw_bk_2">full</option></select>
          <span class="petit" id="cw2-mt-v" style="margin-left:auto"></span>
          <button id="cw2-mt-b" hidden onclick="cw2MonteeCw()"></button>
        </div>
        <div class="cwp-avert" id="cw2-msg" aria-live="polite"></div>
        <div class="cwp-tdb" id="cw2-tdb" title="Le tableau de bord de l’émission : état, vitesse, numéro d’ordre, messages envoyés et relus"></div>
        <div class="ligne cwp-echo" id="cw2-echo-l" title="Ma propre note cherchée dans la descente pendant le message et juste après (écoute seulement). Coupe la note de contrôle du poste pour une mesure juste." data-aptt="cw_t_echo"><span class="petit" data-apt="cw_echo">Écho de soi</span><b id="cw2-echo">–</b><span class="petit" id="cw2-echo-p" style="margin-left:auto"></span></div>
        <div class="cwp-envoi">
          <div class="cwp-macros" id="cw2-macros"></div>
          <details class="cwp-aide" id="cw2-aide">
            <summary data-apt="cw_aide_titre">✎ Créer ou modifier une mémoire (assistant)</summary>
            <div class="ligne"><select id="cw2-a-n" style="flex:none" onchange="cw2AideCharge()"></select>
              <select id="cw2-a-modele" style="flex:1;min-width:0" onchange="cw2AideModele()"><option value="">— partir d’un modèle —</option></select></div>
            <div class="petit" id="cw2-a-info"></div>
            <div class="ligne"><input id="cw2-a-nom" maxlength="16" placeholder="Nom court (bouton)" style="max-width:130px" oninput="cw2AideApercu()">
              <textarea class="cwp-saisie" id="cw2-a-texte" rows="2" maxlength="200" spellcheck="false" placeholder="CQ CQ DE {MOI} K" oninput="cw2AideApercu()" style="flex:1"></textarea></div>
            <div class="cwp-vars" id="cw2-a-vars"></div>
            <div class="cwp-apercu" id="cw2-a-apercu"></div>
            <div class="ligne"><button class="primaire" onclick="cw2AideEnregistre()">Enregistrer dans la mémoire</button><span class="petit" id="cw2-a-etat"></span></div>
            <div class="ligne"><span class="petit">Mes champs</span>
              <input id="cw2-m-nom" placeholder="prénom {NOM}" maxlength="16" style="max-width:110px" onchange="cw2Regle('nom=' + enc(this.value))">
              <input id="cw2-m-qth" placeholder="ville {QTH}" maxlength="20" style="max-width:120px" onchange="cw2Regle('qth=' + enc(this.value))">
              <span class="petit">n° suivant {NR}</span><input id="cw2-m-nr" type="number" min="1" max="9999" style="max-width:68px" onchange="cw2Regle('nr=' + this.value)"></div>
            <div class="petit aide">Rien ne part d’ici : l’aperçu montre le texte une fois les champs remplis et sa durée. Envoyer reste un clic sur la mémoire, poste armé. Clic droit sur un bouton : l’éditer ici.</div>
          </details>
          <div class="ligne"><textarea class="cwp-saisie" id="cw2-saisie" rows="2" maxlength="200" placeholder="Texte à manipuler (Ctrl+Entrée pour envoyer)" data-aptp="cw_ph_saisie" spellcheck="false"></textarea></div>
          <div class="ligne"><button class="primaire" onclick="cw2EnvoieLibre()" data-apt="cw_envoyer">Envoyer ce texte</button>
            <span class="petit" id="cw2-duree"></span>
            <label class="petit" style="margin-left:auto"><input type="checkbox" id="cw2-side" onchange="cw2Regle('sidetone=' + (this.checked ? 1 : 0))" checked> <span data-apt="cw_sidetone">écoute de contrôle</span></label>
            <label class="petit" title="Décale la note de contrôle du PC : positif = plus tard, négatif = plus tôt (0 par défaut). Pour la caler sur ce que tu entends du poste." data-aptt="cw_t_note_ms"><span data-apt="cw_note_ms">retard de la note (ms)</span> <input id="cw2-note-ms" type="number" min="-500" max="500" step="10" style="max-width:64px" onchange="cw2NoteRegle(this.value)"></label></div>
          <div class="ligne"><span class="petit" data-apt="cw_vitesse">Vitesse</span><input type="range" id="cw2-v" min="5" max="50" value="18" style="flex:1" oninput="g('cw2-vv').textContent = this.value" onchange="cw2Regle('wpm=' + this.value)"><span class="petit"><b id="cw2-vv">18</b> WPM</span>
            <button type="button" id="cw2-meme-v" hidden onclick="cw2MemeVitesse()" title="Reprend la vitesse mesurée de la station choisie pour ma vitesse d’émission (un réglage, rien n’est émis)" data-aptt="cw_t_meme_v"></button>
            <label class="petit" style="margin-left:auto" title="Coché : la vitesse est envoyée au manipulateur du poste à la connexion et quand tu la changes (jamais en boucle). Décoché : le poste garde sa propre vitesse, SatMe n'y touche pas." data-aptt="cw_t_manip_poste"><input type="checkbox" id="cw2-manip" onchange="cw2Regle('manip=' + (this.checked ? 1 : 0))" checked> <span data-apt="cw_manip_poste">manipulateur interne du poste</span></label></div>
          <div class="ligne"><span class="petit" data-apt="cw_duree_max">Durée max. par message</span>
            <select id="cw2-dmax" style="flex:none" onchange="cw2Regle('duree=' + this.value)"><option value="15">15 s</option><option value="30">30 s</option><option value="60">60 s</option><option value="120">120 s</option><option value="180">180 s</option></select>
            <label class="petit" style="margin-left:auto" title="Simulation : aucun octet n’est envoyé au poste ; la manipulation est seulement comptée et entendue dans la page." data-aptt="cw_t_sim"><input type="checkbox" id="cw2-sim" onchange="cw2Sim(this.checked)" checked> <span data-apt="cw_simulation">simulation</span></label></div>
          <div class="ligne" id="cw2-bk-r" hidden><span class="petit" data-apt="cw_bk_pour" title="Si le break-in du poste est coupé au moment d’envoyer : SatMe le met ainsi pour le message, puis le remet comme avant." data-aptt="cw_t_bk_pour">Break-in pour la CW</span>
            <select id="cw2-bk-cw" style="flex:none" onchange="cw2Regle('bkcw=' + this.value)"><option value="1" data-apt="cw_bk_1">semi</option><option value="2" data-apt="cw_bk_2">full</option><option value="0" data-apt="cw_bk_ne_pas">ne pas toucher</option></select>
            <label class="petit" style="margin-left:auto" title="Coché : le break-in activé pour un message n’est pas remis comme avant à la fin." data-aptt="cw_t_bk_laisse"><input type="checkbox" id="cw2-bk-laisse" onchange="cw2Regle('bklaisse=' + (this.checked ? 1 : 0))"> <span data-apt="cw_bk_laisse">le laisser activé</span></label></div>
          <details class="cwp-aide" id="cw2-son">
            <summary data-apt="cw_son_titre">🎚 Manipulation en mode son</summary>
            <div class="petit aide" data-apt="cw_son_aide">Pour la CW envoyée en tonalité (son du poste en BLU, Pluto QO-100) : des fronts adoucis contre les claquements, et le poids des signes. Le manipulateur du poste (CI-V) garde ses propres réglages.</div>
            <div class="ligne"><span class="petit" data-apt="cw_son_rampe">Fronts</span><input type="range" id="cw2-son-r" min="2" max="10" step="0.5" value="5" style="flex:1" oninput="txt('cw2-son-rv', this.value + ' ms')" onchange="cw2Regle('rampe=' + this.value)"><b class="petit" id="cw2-son-rv" style="min-width:48px">5 ms</b></div>
            <div class="ligne"><span class="petit" data-apt="cw_son_poids">Poids</span><input type="range" id="cw2-son-p" min="30" max="70" step="1" value="50" style="flex:1" oninput="txt('cw2-son-pv', this.value + ' %')" onchange="cw2Regle('poids=' + this.value)"><b class="petit" id="cw2-son-pv" style="min-width:48px">50 %</b></div>
            <div class="ligne"><span class="petit" data-apt="cw_pal">Palettes</span><select id="cw2-pal" style="flex:none" onchange="cw2Regle('palettes=' + this.value)"><option value="B" data-apt="cw_pal_b">iambique B</option><option value="A" data-apt="cw_pal_a">iambique A</option><option value="pioche" data-apt="cw_pal_pioche">pioche</option></select>
              <label class="petit" title="Points et traits échangés (gaucher, ou palettes montées à l’envers)" data-aptt="cw_t_pal_inv"><input type="checkbox" id="cw2-pal-inv" onchange="cw2Regle('inverse=' + (this.checked ? 1 : 0))"> <span data-apt="cw_pal_inv">inversées</span></label></div>
            <div class="ligne"><span class="petit" data-apt="cw_pal_maintien" title="Break-in : l’émission reste tenue ce temps après la dernière marque, puis le PTT est rendu" data-aptt="cw_t_pal_maintien">Maintien</span><input type="range" id="cw2-pal-m" min="50" max="2000" step="50" value="600" style="flex:1" oninput="txt('cw2-pal-mv', this.value + ' ms')" onchange="cw2Regle('maintien=' + this.value)"><b class="petit" id="cw2-pal-mv" style="min-width:48px">600 ms</b></div>
            <div class="petit aide" data-apt="cw_pal_aide">Palettes et pioche depuis la page (boutons · − Touche, ou Ctrl gauche / Ctrl droit) : par le Pluto (QO-100, mode CW), sur le PC de la station seulement. Avec l’IC-9700, la CW part en texte par son manipulateur interne : la clé se branche sur le poste.</div>
            <div class="ligne"><span class="petit" id="cw2-son-info"></span><button type="button" style="margin-left:auto" onclick="f8sonOuvre()" title="Le niveau envoyé, l’ALC et la puissance du poste, et « Pourquoi pas de modulation ? »" data-aptt="cw_t_son_reglage" data-apt="cw_son_reglage">🎚 Réglage du son d’émission…</button></div>
          </details>
          <div class="cwp-barre" id="cw2-barre" hidden><i id="cw2-bar"></i></div>
          <div class="cwp-envoye" id="cw2-envoye"></div>
        </div>
        <div class="cwp-hist" id="cw2-envois" title="Ce qui est parti, et ce que le décodeur relit de la manipulation"></div>
        <div class="cwp-hist" id="cw2-hist"></div>
      </div>
    </div>
  </div>
${FicheCwPc.HTML}<dialog class="f8bil" id="cw2-bil-dlg" aria-labelledby="cw2-bil-titre">
  <div class="f8bil-tete"><b id="cw2-bil-titre" data-apt="cw_bilan_titre">Bilan CW du passage</b><span class="petit" id="cw2-bil-sous"></span>
    <button class="discret" onclick="g('cw2-bil-dlg').close()" aria-label="Fermer" title="Fermer">✕</button></div>
  <div class="f8bil-corps" id="cw2-bil-corps"></div>
</dialog></div>
</div>
"""

    val JS = """
// ------------------------------------------------------------------ the CW tab (OngletCwPc)
let CW2 = { tx: null, sk: null, cw: null, qui: 'lui', verrouHz: 0, suivie: 0, marche: false, msgId: 0, ctx: null, side: null, vu: '' };
const cw2T = (k, fr) => APT(['cw', k].join('_'), fr);
/** Titles and placeholders in the page's language (the texts of apparence-pc.json, keys cw_*). */
function cw2Textes() {
  document.querySelectorAll('#v-cw [data-aptt]').forEach(e => { const t = APP.textes[e.dataset.aptt]; if (t) e.title = t; });
  document.querySelectorAll('#v-cw [data-aptp]').forEach(e => { const t = APP.textes[e.dataset.aptp]; if (t) e.placeholder = t; });
  document.querySelectorAll('#v-cw [data-apt]').forEach(e => { const t = APP.textes[e.dataset.apt]; if (t) e.textContent = t; });
}
function cw2Ouvert() { const v = g('v-cw'); return !!v && !v.hidden; }
async function cw2Get(u) { try { const r = await fetch(u); return r.ok ? await r.json() : null; } catch (x) { return null; } }
// A gesture of the operator on this page: the marker the server demands of anything that arms or transmits.
async function cw2Geste(u) { try { return await (await fetch(u, { method: 'POST', headers: { 'X-SatMe-Geste': 'clic' } })).json(); } catch (x) { return null; } }
async function cw2Marche() {
  const on = !CW2.marche;
  const ia = (CW2.sk && CW2.sk.pc && CW2.sk.pc.iaReglage) || 'auto';
  await post('api/cw?on=' + (on ? 1 : 0));
  if (ia !== 'aucune') await post('api/skimmer/on?on=' + (on ? 1 : 0));
  cw2Tic();
}
async function cw2Ia(v) { await post('api/skimmer/reglages?ia=' + v); cw2Tic(); }
function cw2Qui(q) { CW2.qui = q; cw2Rend(); }
async function cw2AlAction(a) {
  const q = a.includes('=') ? a : a + '=1';
  const j = await cw2Geste('api/alignement?' + q);
  if (j) CW2.al = j;
  cw2AlRend();
}
async function cw2AlTune() {
  if (!confirm(cw2T('al_c_tune', 'Une porteuse de quelques secondes va être émise par le poste (puissance limitée par ta limite de puissance), puis l’écho sera mesuré. STOP l’arrête à tout moment. Continuer ?'))) return;
  cw2AlAction('tune');
}
// « Se caler sur le correspondant »: a click on a station's trace sets my uplink so that my echo falls on its note. A frequency only.
async function cw2Cale(hz) {
  CW2.caleClic = false; cw2CaleRend();
  if (!(hz > 0)) return;
  const j = await cw2Geste('api/alignement?cale=' + Math.round(hz));
  if (j) CW2.al = j;
  txt('cw2-cale-msg', j ? (j.erreur || j.message || '') : '');
  cw2AlRend();
}
function cw2CaleMode() { CW2.caleClic = !CW2.caleClic; cw2CaleRend(); }
function cw2CaleRend() {
  const b = g('cw2-cale-m'); b.setAttribute('aria-pressed', CW2.caleClic ? 'true' : 'false');
  const a = CW2.al; g('cw2-cale-annule').hidden = !(a && a.peutAnnuler);
  b.hidden = !(a && !a.absent && a.transpondeur != null);
}
// The CW waterfall's click (ChuteAudioJs « ca-clic »): a mark as always; a calage only when « Se caler au clic » was pressed just before.
document.addEventListener('ca-clic', ev => {
  if (!CW2.caleClic || !ev.target || !ev.target.closest || !ev.target.closest('#v-cw')) return;
  cw2Cale(ev.detail && ev.detail.hz);
});
function cw2AlRend() {
  cw2CaleRend();
  const a = CW2.al; if (!a || a.absent) { g('cw2-al').hidden = !!(a && a.absent); return; }
  const lin = a.transpondeur != null;
  txt('cw2-al-r', lin ? a.transpondeur + ' · ' + (a.modeRx || '?') : cw2T('al_pas_lin', 'pas de transpondeur linéaire suivi'));
  if (document.activeElement !== g('cw2-al-plaf')) g('cw2-al-plaf').value = a.plafond;
  txt('cw2-al-info', cw2T('al_cible', 'visé : note CW') + ' ' + a.cibleCw + ' Hz · ' + cw2T('al_tx', 'décalage d’émission') + ' ' + (a.tx >= 0 ? '+' : '−') + Math.abs(a.tx) + ' Hz');
  txt('cw2-al-msg', a.refus || a.message || '');
  g('cw2-al-cw').disabled = !lin; g('cw2-al-tune').disabled = !lin || a.enCours;
  const p = a.proposition, bloc = g('cw2-al-prop');
  bloc.hidden = !p;
  if (p) {
    const s = d => (d >= 0 ? '+' : '−') + Math.abs(d);
    txt('cw2-al-txt', cw2T('al_echo', 'Écho') + ' ' + p.echo + ' Hz / ' + p.cible + ' Hz → ' + (p.decision === 'PROPOSE' ? cw2T('al_prop', 'décalage proposé') + ' ' + s(p.delta) + ' Hz (' + s(p.ancien) + ' → ' + s(p.nouveau) + ')' : p.decision === 'DEJA_ALIGNE' ? cw2T('al_deja', 'déjà aligné') : cw2T('al_plafond_dep', 'au-dessus du plafond : rien proposé')));
    g('cw2-al-ok').hidden = p.decision !== 'PROPOSE';
  }
  g('cw2-al-annule').hidden = !a.peutAnnuler;
  txt('cw2-al-j', (a.journal || []).slice().reverse().join(' | '));
}
async function cw2Tic() {
  if (!cw2Ouvert()) return;
  if (!CW2.textes && window.APP && APP.lu !== false && Object.keys(APP.textes || {}).length) { CW2.textes = 1; cw2Textes(); }
  const suivie = CW2.suivie || 0;
  const [sk, cw, tx, al, ec] = await Promise.all([cw2Get('api/skimmer' + (suivie ? '?trace=' + suivie : '')), cw2Get('api/cw'), cw2Get('api/cw/tx?panneau=1'), cw2Get('api/alignement'), cw2Get('api/cw/echo')]);
  if (al) CW2.al = al;
  if (ec) CW2.echo = ec;
  if (sk) CW2.sk = sk;
  if (cw) { CW2.cw = cw; CW = cw; }
  if (tx) CW2.tx = tx;
  cw2Rend();
  cw2AlRend();
  cw2Poste();
}
// The rig's mode when the CW was activated (put in CW, decoders stopped for it), or a downlink left out of CW while it listens.
function cw2Poste() {
  const el = g('cw2-poste'), p = CW2.cw && CW2.cw.posteCw;
  if (!el) return;
  el.hidden = !p;
  if (!p) return;
  el.classList.toggle('fait', !!p.fait); el.classList.toggle('ambre', !p.fait);
  el.innerHTML = '<span class="ico">' + (p.fait ? '📻' : '⚠') + '</span><span><b>Mode du poste</b> — ' + esc(p.texte) + '</span>';
}
// « Aligner la montée »: every button is a click of this page; the server decides and journals; nothing is applied by itself.
function cw2Traces() {
  const sk = CW2.sk; if (!sk || !sk.traces) return [];
  return sk.traces.slice().sort((a, b) => a.hz - b.hz);
}
/** The trace followed: the locked one (the nearest to the locked pitch), else the strongest one that is not noise. */
function cw2Choisie(l) {
  if (CW2.verrouHz) { const p = l.filter(t => Math.abs(t.hz - CW2.verrouHz) < 40).sort((a, b) => Math.abs(a.hz - CW2.verrouHz) - Math.abs(b.hz - CW2.verrouHz)); return p[0] || null; }
  const u = l.filter(t => !t.bruit); return u.sort((a, b) => b.snr - a.snr)[0] || null;
}
function cw2Mots(txt, conf) {
  conf = conf || ''; let h = '', i = 0;
  for (const w of txt.split(/( )/)) { if (w) h += w === ' ' ? ' ' : SkC.mot(w, conf.substr(i, w.length) || '9'.repeat(w.length), '', false); i += w.length; }
  return h;
}
function cw2Rend() {
  const sk = CW2.sk, cw = CW2.cw, p = (sk && sk.pc) || {}, mo = p.moteur || {};
  const actif = !!((cw && cw.on) || p.actif);
  CW2.marche = actif;
  g('cw2-marche').hidden = actif; g('cw2-arret').hidden = !actif;
  g('cw2-qui').querySelectorAll('button').forEach(b => b.classList.toggle('actif', b.id === 'cw2-q-' + CW2.qui));
  if (document.activeElement !== g('cw2-ia')) g('cw2-ia').value = p.iaReglage || 'auto';
  // The engine really in use, in words, with its load.
  const m = g('cw2-moteur'), u = mo.utilise || 'classique';
  const nom = { gpu: cw2T('m_gpu', 'IA · carte graphique'), cpu: cw2T('m_cpu', 'IA · processeur'), classique: cw2T('m_classique', 'décodeur classique'), aucune: cw2T('m_aucune', 'une seule note (classique)') }[u];
  const ch = sk && sk.charge ? sk.charge : null;
  m.className = 'cwp-moteur ' + (mo.repli ? 'repli ' : '') + u;
  m.textContent = nom + (mo.repli ? ' ⚠' : '') + (actif && ch ? ' · ' + Math.round(ch.pct) + ' % · ' + ch.traces + '/' + ch.limite : '');
  m.title = (mo.dit || '') + (p.materiel && p.materiel.carte ? ' — ' + p.materiel.carte : '') + (mo.repli ? ' — ' + cw2T('m_repli', 'repli automatique, sans coupure') : '');
  // The list of notes.
  const l = cw2Traces(), ch0 = cw2Choisie(l);
  CW2.suivie = ch0 ? ch0.id : 0;
  const montre = l.filter(t => !t.bruit);
  txt('cw2-ntraces', actif ? montre.length + ' ' + cw2T('n_traces', 'note(s)') : cw2T('coupe', 'coupé'));
  g('cw2-liste').innerHTML = !montre.length ? '<span class="petit">' + esc(actif ? cw2T('rien', 'Rien d’entendu pour l’instant.') : cw2T('appuyer', 'Appuie sur Écouter : le décodeur lit le son de la carte son.')) + '</span>' :
    montre.map(t => '<div class="cwp-l' + (ch0 && t.id === ch0.id ? ' suivie' : '') + (t.hors ? ' hors' : '') + '" data-id="' + t.id + '" data-hz="' + t.hz + '" data-snr="' + t.snr + '"><span class="cwp-pt ' + (t.fiab || 'douteux') + '"></span><span>' + t.hz + ' Hz</span><span>' +
      (t.wpm || '') + ' wpm</span><span>' + t.snr + ' dB</span><span class="t">' + cw2Mots((t.txt || '').slice(-48), (t.conf || '').slice(-48)) + '</span><span class="c">' +
      esc(t.statut === 'VALIDE' ? t.call : '') + '</span><button type="button" class="cwp-cale" data-hz="' + t.hz + '" title="' + esc(cw2T('t_cale', 'Caler ma montée pour que mon écho tombe sur cette note (rien n’est émis)')) + '">🎯</button></div>').join('');
  for (const e of g('cw2-liste').querySelectorAll('.cwp-l')) e.onclick = () => { CW2.verrouHz = +e.dataset.hz; g('cw2-verrou').checked = true; post('api/skimmer/choisis?id=' + e.dataset.id).then(cw2Tic); };
  for (const b of g('cw2-liste').querySelectorAll('.cwp-cale')) b.onclick = ev => { ev.stopPropagation(); cw2Cale(+b.dataset.hz); };
  // A callsign on a line: {CALL} and the report from its signal (the line's click locks the trace as well).
  for (const e of g('cw2-liste').querySelectorAll('.cwp-l')) { const c = e.querySelector('.c'); if (c && c.textContent) c.addEventListener('click', () => cw2Appel(c.textContent, +e.dataset.snr)); }
  g('cw2-leg').innerHTML = typeof SkC !== 'undefined' ? SkC.legende() : '';
  // The speed, the pitch, the signal.
  const w = ch0 ? ch0.wpm : (cw && cw.wpm) || 0, hz = ch0 ? ch0.hz : (cw && cw.ton) || 0;
  txt('cw2-wpm', w ? String(w) : '–'); txt('cw2-hz', hz ? String(hz) : '–');
  txt('cw2-snr', ch0 ? ch0.snr + ' dB' + (ch0.fiab ? ' · ' + ch0.fiab : '') : '');
  // « Même vitesse (N WPM) »: the station chosen's measured speed, offered for mine.
  CW2.wpmLui = w >= 4 && w <= 70 ? Math.max(5, Math.min(50, Math.round(w))) : 0;
  const mv = g('cw2-meme-v'); mv.hidden = !CW2.wpmLui;
  if (CW2.wpmLui) mv.textContent = cw2T('meme_v', 'même vitesse') + ' (' + CW2.wpmLui + ' WPM)';
  // The text: his station (the trace followed) or mine (what I sent).
  const T = g('cw2-texte'), bas = T.scrollTop + T.clientHeight >= T.scrollHeight - 8;
  txt('cw2-t-titre', CW2.qui === 'moi' ? cw2T('mes_msgs', 'Mes messages') : cw2T('decode', 'Texte décodé'));
  let h = '';
  if (CW2.qui === 'moi') {
    const hs = (CW2.tx && CW2.tx.historique) || [];
    h = hs.length ? hs.map(x => '<span class="moi"><small>' + new Date(x.t).toISOString().slice(11, 19) + ' ' + x.wpm + ' wpm' + (x.simule ? ' · ' + cw2T('simule', 'simulé') : '') + '</small>' + esc(x.texte) + '</span>').join('') :
      '<span class="vide">' + esc(cw2T('aucun_msg', 'Rien envoyé pour l’instant.')) + '</span>';
    const ck = CW2.cle && CW2.cle.source !== 'aucune' && CW2.cle.texte;
    if (ck) h += '<span class="moi"><small>' + cw2T('cle_lue', 'clé lue') + (CW2.cle.wpm ? ' · ' + CW2.cle.wpm + ' wpm' : '') + '</small>' + esc(CW2.cle.texte) + '</span>';
    txt('cw2-t-info', '');
  } else { const tl = cw2TexteLui(); h = tl.h; txt('cw2-t-info', tl.info); }
  if (T.dataset.h !== h) { T.dataset.h = h; T.innerHTML = h; if (bas) T.scrollTop = T.scrollHeight; }
  // The callsigns the skimmer validated.
  const st = ((sk && sk.stations) || []).filter(s => s.statut === 'VALIDE').slice(0, 14);
  g('cw2-valides').innerHTML = st.map(s => '<span class="cwp-puce' + (g('cw2-call').value.toUpperCase() === s.call ? ' lui' : '') + '" data-c="' + esc(s.call) + '" data-hz="' + s.hz + '" data-snr="' + s.snr + '" title="' + s.hz + ' Hz · ' + s.wpm + ' wpm · ' + s.snr + ' dB">' + esc(s.call) + '</span>' + (typeof lmLienCw === 'function' ? lmLienCw(s.call, s.hz) : '')).join('') ||
    '<span class="petit">' + esc(cw2T('aucun_valide', 'Aucun pour l’instant.')) + '</span>';
  for (const e of g('cw2-valides').querySelectorAll('.cwp-puce')) e.onclick = () => { g('cw2-call').value = e.dataset.c; cw2Appel(e.dataset.c, +e.dataset.snr); CW2.verrouHz = +e.dataset.hz; g('cw2-verrou').checked = true; cw2Tic(); };
  txt('cw2-info', ((cw && cw.ton) ? cw.ton + ' Hz · ' : '') + (mo.dit || ''));
  cw2RendTx();
  cwfRend();
}
/** His station's text as read now (the trace followed by the skimmer, else the classic decoder): HTML and a word of where from. Also the QSO window's. */
function cw2TexteLui() {
  const sk = CW2.sk, cw = CW2.cw, p = (sk && sk.pc) || {}, ch0 = cw2Choisie(cw2Traces());
  const vide = '<span class="vide">' + esc(cw2T('rien', 'Rien d’entendu pour l’instant.')) + '</span>';
  if (sk && sk.selection && ch0 && p.iaReglage !== 'aucune' && p.actif)
    return { h: cw2Mots(sk.selection.texte || '', sk.selection.conf || '') || vide, info: ch0.hz + ' Hz' + (sk.selection.neur ? ' · IA' : '') };
  if (cw && cw.present)
    return { h: (cw.mots || []).map(x => x.g === 'INDICATIF' && x.c ? '<b class="cwp-appel" style="color:var(--rx)">' + esc(x.m) + '</b>' : x.g === 'CARRE' ? '<span style="color:var(--warn)">' + esc(x.m) + '</span>' : x.g === 'REPORT' ? '<span style="color:var(--ok)">' + esc(x.m) + '</span>' : esc(x.m)).join(' ') || vide,
      info: cw2T('classique_seul', 'décodeur classique') };
  return { h: vide, info: '' };
}
function cw2Pas(sens) {
  const pas = +g('cw2-pas').value * sens, hz0 = +g('cw2-hz').textContent || (CW2.cw && CW2.cw.ton) || 700, hz = Math.max(200, Math.min(3300, hz0 + pas));
  post('api/cw?ton=' + hz).then(() => { if (CW2.verrouHz) CW2.verrouHz = hz; return post('api/skimmer/choisis?hz=' + hz); }).then(cw2Tic);
}
function cw2Verrou(on) { CW2.verrouHz = on ? (+g('cw2-hz').textContent || 0) : 0; cw2Tic(); }
function cw2Lui(c) { clearTimeout(CW2.luiT); CW2.luiT = setTimeout(() => cw2Regle('lui=' + encodeURIComponent(c)), 400); cwfSaisie(c); }
async function cw2Note() {
  const c = g('cw2-call').value.trim(); if (!c) { txt('cw2-qso-etat', cw2T('qso_indicatif', 'l’indicatif ?')); return; }
  const n = ('CW ' + (CW2.cw && CW2.cw.wpm ? CW2.cw.wpm + ' WPM ' : '') + g('cw2-note').value).trim();
  const j = await post('api/carnet/ajoute?c=' + enc(c) + '&l=' + enc(g('cw2-loc').value) + '&rs=' + enc(g('cw2-rs').value) + '&rr=' + enc(g('cw2-rr').value) + '&n=' + enc(n));
  if (j && j.ok) { txt('cw2-qso-etat', c.toUpperCase() + ' ' + cw2T('enregistre', 'enregistré')); g('cw2-call').value = ''; g('cw2-loc').value = ''; g('cw2-note').value = ''; g('cw2-rs').value = '599'; g('cw2-rs').dataset.main = ''; g('cw2-rr').value = '599'; cw2Lui(''); }
  else txt('cw2-qso-etat', (j && j.erreur) || cw2T('qso_refus', 'refusé (indicatif et satellite suivi ?)'));
  // « Direct (sans satellite) »: noted on the ground, on the rig's frequency and mode.
  if (j && j.ok && typeof DRC !== 'undefined' && DRC.on) txt('cw2-qso-etat', c.toUpperCase() + ' ' + cw2T('enregistre', 'enregistré') + ' (terrestre)');
}
// « Bilan CW du passage » (api/cw/bilan, read only), in a dialog: the tab's own layout is unchanged.
async function cw2BilOuvre() {
  let j = null;
  try { j = await (await fetch('api/cw/bilan')).json(); } catch (x) { j = null; }
  const d = g('cw2-bil-dlg'); if (!d) return;
  if (d.parentNode !== document.body) document.body.appendChild(d);
  cw2BilRend(j);
  if (!d.open) d.showModal();
}
function cw2BilRend(j) {
  const c = g('cw2-bil-corps');
  if (!j || j.ok === false) { txt('cw2-bil-sous', ''); c.innerHTML = '<p class="large">' + esc((j && j.erreur) || cw2T('bilan_rien', 'pas de réponse du serveur')) + '</p>'; return; }
  const hh = t => t ? new Date(t).toISOString().slice(11, 16) : '?';
  txt('cw2-bil-sous', (j.sat || cw2T('bilan_sans_sat', 'sans satellite suivi')) + ' · ' + hh(j.debutMs) + '–' + hh(j.finMs) + ' UTC');
  const pc = j.mesurees ? Math.round(j.echos * 100 / j.mesurees) : 0, S = j.stations || [], Q = j.qsos || [];
  c.innerHTML = '<div class="large"><h4>' + esc(cw2T('bilan_cause', 'Cause probable')) + '</h4><ul class="f8bil-causes">' + (j.causes || []).map(x => '<li class="' + (x.ok ? 'ok' : 'ko') + '">' + esc(x.texte) + '</li>').join('') + '</ul></div>' +
    '<div class="large"><h4>' + esc(cw2T('bilan_emissions', 'Mes messages')) + '</h4>' + j.emissions + ' ' + esc(cw2T('bilan_envoyes', 'envoyé(s) au poste')) + (j.simulees ? ' · ' + j.simulees + ' ' + esc(cw2T('bilan_simules', 'simulé(s)')) : '') +
      ' · <b>' + j.echos + '</b> ' + esc(cw2T('bilan_echos', 'écho(s) reçu(s)')) + (j.mesurees ? ' / ' + j.mesurees + ' (' + pc + ' %)' : '') + (j.dbMoyen != null ? ' · ' + j.dbMoyen + ' dB' : '') +
      (j.echosFaibles ? ' · ' + j.echosFaibles + ' ' + esc(cw2T('bilan_faibles', 'faible(s)')) : '') + (j.echosDecales ? ' · ' + j.echosDecales + ' ' + esc(cw2T('bilan_decales', 'décalé(s) de plus de 100 Hz')) : '') +
      '<div class="f8bil-taux"><i style="width:' + pc + '%"></i></div></div>' +
    '<div><h4>' + esc(cw2T('bilan_qsos', 'QSO notés')) + ' (' + Q.length + ')</h4><div class="f8bil-liste">' + (Q.length ? '<table>' + Q.map(x => '<tr><td><b>' + esc(x) + '</b></td></tr>').join('') + '</table>' : '<p class="petit">' + esc(cw2T('bilan_aucun', 'aucun')) + '</p>') + '</div></div>' +
    '<div><h4>' + esc(cw2T('bilan_stations', 'Stations entendues')) + ' (' + S.length + ')</h4><div class="f8bil-liste">' + (S.length ? '<table><tr><th>' + esc(cw2T('bilan_indicatif', 'Indicatif')) + '</th><th>SNR</th><th>WPM</th></tr>' +
      S.map(s => '<tr><td><b>' + esc(s.c) + '</b></td><td>' + s.snr + ' dB</td><td>' + (s.wpm || '') + '</td></tr>').join('') + '</table>' : '<p class="petit">' + esc(cw2T('bilan_aucune', 'aucune')) + '</p>') + '</div></div>';
}
// A decoded callsign clicked: it becomes {CALL}/{LUI} (checked by the server) and the report comes from its signal, still editable.
async function cw2Appel(mot, snr) {
  mot = String(mot || '').trim(); if (!mot) return;
  const j = await cw2Geste('api/cw/tx/reglage?appel=' + enc(mot) + (snr === snr && snr != null ? '&snr=' + snr : ''));
  if (!j) return;
  if (j.ok === false) { txt('cw2-qso-etat', j.erreur || ''); return; }
  CW2.tx = j; g('cw2-call').value = j.lui; cwfSaisie(j.lui);
  if (g('cw2-rs').dataset.main !== '1') g('cw2-rs').value = j.rst;
  txt('cw2-qso-etat', '{CALL} = ' + j.lui + ' · RST ' + j.rst);
  cw2RendTx();
}
// After a closing memory (TU, 73, SK): the contact is offered to the log; only this click notes it.
function cw2FinRend(t) {
  const f = t.finQso, b = g('cw2-fin');
  b.hidden = !(f && f.t !== CW2.finVu && Date.now() - f.t < 600000);
  if (!b.hidden) txt('cw2-fin-t', cw2T('fin_qso', 'QSO terminé avec') + ' ' + f.lui + ' (' + f.rst + ')' + (f.simule ? ' · ' + cw2T('simule', 'simulé') : '') + ' — ' + cw2T('fin_noter', 'le noter au carnet ?'));
}
function cw2FinNote() {
  const f = CW2.tx && CW2.tx.finQso; if (!f) return;
  CW2.finVu = f.t; g('cw2-fin').hidden = true;
  if (!g('cw2-call').value.trim()) g('cw2-call').value = f.lui;
  if (g('cw2-rs').dataset.main !== '1') g('cw2-rs').value = f.rst;
  return cw2Note();
}
function cw2FinNon() { const f = CW2.tx && CW2.tx.finQso; if (f) CW2.finVu = f.t; g('cw2-fin').hidden = true; }
// ---------------------------------------------------------------- transmitting (the server decides; the page asks and shows)
async function cw2MemeVitesse() { if (CW2.wpmLui) await cw2Regle('wpmComme=' + CW2.wpmLui); }
async function cw2Regle(q) { const j = await cw2Geste('api/cw/tx/reglage?' + q); if (j && j.ok) CW2.tx = j; cw2RendTx(); return j; }
async function cw2Sim(sim) {
  if (!sim && !(await msgDemande(cw2T('c_reel', 'Quitter la simulation : le message sera manipulé par le poste (CI-V 17, USB). Continuer ?')))) { g('cw2-sim').checked = true; return; }
  const j = await cw2Regle('simulation=' + (sim ? 1 : 0)); if (j && j.ok === false) { txt('cw2-msg', j.erreur || ''); }
}
// The rig's own settings, by a click: its break-in, and the leg that transmits put in CW (held for the satellite) or given back.
async function cw2ReglePoste(q) {
  const j = await cw2Geste('api/cw/tx/reglage?' + q);
  if (j && j.ok === false) { if (j.tx) CW2.tx = j.tx; cw2RendTx(); txt('cw2-msg', j.erreur || ''); } else if (j) { CW2.tx = j; txt('cw2-msg', ''); cw2RendTx(); }
}
function cw2BreakIn(v) { g('cw2-bk-s').blur(); return cw2ReglePoste('breakin=' + v); }
function cw2MonteeCw() { return cw2ReglePoste('monteecw=' + (g('cw2-mt-b').dataset.on === '0' ? 0 : 1)); }
function cw2RendPoste(t) {
  const bk = t.breakIn, mt = t.montee || {}, absent = !bk || bk.pourquoiPas === 'pas de poste';
  g('cw2-bk-l').hidden = absent; g('cw2-bk-r').hidden = absent || !bk.pilote;
  if (absent) return;
  const v = g('cw2-bk-v'), noms = [cw2T('bk_0', 'coupé'), cw2T('bk_1', 'semi'), cw2T('bk_2', 'full')];
  v.textContent = bk.pilote ? (bk.valeur == null ? cw2T('bk_nl', 'non lisible') : noms[bk.valeur]) : bk.texte;
  v.className = 'cwp-bk-v' + (bk.valeur === 0 ? ' coupe' : bk.valeur > 0 ? ' actif' : '');
  v.title = bk.pilote && bk.ageS != null ? cw2T('bk_lu', 'lu sur le poste il y a') + ' ' + bk.ageS + ' s' + (bk.aRemettre ? ' · ' + cw2T('bk_remis', 'activé pour le message : sera remis comme avant') : '') : (bk.pourquoiPas || '');
  const s = g('cw2-bk-s'); s.hidden = !bk.pilote;
  if (document.activeElement !== s && bk.valeur != null) s.value = String(bk.valeur);
  if (document.activeElement !== g('cw2-bk-cw')) g('cw2-bk-cw').value = String(bk.pourCw);
  g('cw2-bk-laisse').checked = !!bk.laisse;
  txt('cw2-mt-v', bk.pilote && mt.mode ? (mt.satellite ? cw2T('mt_montee', 'montée') : cw2T('mt_poste', 'poste')) + ' : ' + mt.mode + (mt.tenue ? ' · ' + cw2T('mt_tenue', 'tenue') : '') : '');
  const b = g('cw2-mt-b'), passer = !mt.cw;
  b.hidden = !bk.pilote || !mt.mode || (mt.cw && !mt.tenue);
  b.dataset.on = passer ? '1' : '0';
  b.textContent = passer ? (mt.satellite ? cw2T('mt_passer_montee', 'Passer la montée en CW') : cw2T('mt_passer_poste', 'Passer le poste en CW')) : cw2T('mt_remettre', 'Remettre le mode d’origine');
  b.title = passer ? cw2T('t_mt_passer', 'La voie d’émission seule passe en CW (la réception garde son mode) ; tenu pour ce satellite jusqu’au retrait.') : cw2T('t_mt_remettre', 'La voie d’émission reprend le mode du transpondeur.');
}
async function cw2Stop() { cw2SideStop(); await fetch('api/cw/tx/stop', { method: 'POST' }).catch(() => null); cw2Tic(); }
async function cw2EnvoieMemoire(n) {
  const j = await cw2Geste('api/cw/tx/envoie?m=' + n);
  cw2ApresEnvoi(j);
}
async function cw2EnvoieLibre() {
  const t = g('cw2-saisie').value.trim().toUpperCase(); if (!t) return;
  // No box: the click sends. The route (simulation or radio) is shown in cw2-voie, the message in the status line.
  const j = await cw2Geste('api/cw/tx/envoie?confirme=1&texte=' + enc(t));
  if (j && j.ok) g('cw2-saisie').value = '';
  cw2ApresEnvoi(j);
}
function cw2ApresEnvoi(j) {
  if (j && j.tx) CW2.tx = j.tx;
  txt('cw2-msg', j && j.ok === false ? (j.erreur || '') : '');
  cw2RendTx();
}
function cw2RendTx() {
  cw2AideInit();
  const t = CW2.tx; if (!t || t.absent) { g('cw2-tx').hidden = !!(t && t.absent); return; }
  const e = t.etat;
  const pa = g('cw2-etat');
  pa.className = 'cwp-etat ' + (e === 'emission' ? 'emission' : e === 'armee' ? 'armee' : '');
  pa.textContent = e === 'emission' ? cw2T('e_emission', 'EN ÉMISSION') + (t.voieSimulee ? ' · ' + cw2T('simule', 'simulé') : '') : e === 'armee' ? cw2T('e_armee', 'ÉMISSION PRÊTE') : cw2T('e_desarmee', 'INDICATIF MANQUANT');
  const bloc = g('cw2-tx');
  bloc.classList.toggle('desarme', e === 'desarmee'); bloc.classList.toggle('emet', e === 'emission');
  txt('cw2-arm-t', e === 'desarmee' ? cw2T('arm_manque', 'Indicatif manquant (Réglages › Station) : rien ne part') : cw2T('arm_pour', 'Émission pour') + ' ' + t.indicatif);
  txt('cw2-voie', t.voieSimulee ? cw2T('voie_sim', 'simulation (aucun octet vers un poste)') : cw2T('voie_poste', 'poste IC-9700 (CI-V 17, USB)'));
  if (document.activeElement !== g('cw2-v')) { g('cw2-v').value = t.wpm; txt('cw2-vv', String(t.wpm)); }
  if (document.activeElement !== g('cw2-dmax')) g('cw2-dmax').value = String(t.dureeMaxS);
  g('cw2-sim').checked = !!t.simulation; g('cw2-side').checked = !!t.sidetone;
  g('cw2-manip').checked = t.manipPoste !== false;
  const lui = g('cw2-call');
  // The memories F1..F8 (the key of the same name when this tab is shown).
  const mac = g('cw2-macros'), cle = t.memoires.map(m => m.nom + '|' + m.texte).join('~') + e;
  if (mac.dataset.cle !== cle) {
    mac.dataset.cle = cle;
    mac.innerHTML = t.memoires.map((m, i) => '<button type="button" data-n="' + (i + 1) + '" title="' + esc(m.texte) + '"><b>' + (i < 8 ? 'F' + (i + 1) : '⇧F' + (i - 7)) + '</b>' + esc(m.nom) + '</button>').join('');
    for (const b of mac.querySelectorAll('button')) {
      b.onclick = () => cw2EnvoieMemoire(+b.dataset.n);
      b.oncontextmenu = ev => { ev.preventDefault(); cw2AideOuvre(+b.dataset.n); };
    }
  }
  cw2RendTdb(t);
  cw2RendSon(t);
  cw2RendEcho();
  cw2FinRend(t);
  cw2RendPoste(t);
  const sv = g('cw2-saisie').value.trim();
  txt('cw2-duree', sv ? '≈ ' + Math.round(cw2Duree(sv, t.wpm) / 100) / 10 + ' s' : '');
  const msg = t.message, barre = g('cw2-barre');
  barre.hidden = !msg;
  txt('cw2-envoye', msg ? (msg.fait || '') + '▮' : '');
  if (msg) {
    g('cw2-bar').style.width = Math.min(100, 100 * msg.ecouleMs / msg.dureeMs) + '%';
    if (CW2.msgId !== msg.id && msg.depuisPriseMs != null) { CW2.msgId = msg.id; if (t.sidetone) cw2Side(msg.plan, msg.depuisPriseMs, t.ton); }
  } else { cw2SideStop(); }
  const l = [];
  if (t.pourquoiPas) l.push(t.pourquoiPas);
  if (t.dernierRefus) l.push(t.dernierRefus);
  if (!g('cw2-msg').textContent || t.dernierRefus) txt('cw2-msg', l.filter(x => x).join(' · '));
  g('cw2-envois').innerHTML = (t.historique || []).slice(-4).reverse().map(x => esc(new Date(x.t).toISOString().slice(11, 19) + ' ' + x.wpm + ' WPM' + (x.simule ? ' (sim.)' : '') + ' ' + x.texte) +
    ' <span style="color:var(--' + (x.identique ? 'vert' : 'ambre') + ')">' + (x.identique ? '✓ relu identique' : '≠ relu : ' + esc(x.relu || '?')) + '</span>').join('<br>');
  g('cw2-hist').innerHTML = (t.journal || []).slice(0, 6).map(x => esc(new Date(x.t).toISOString().slice(11, 19) + ' ' + x.quoi + ' : ' + x.resultat)).join('<br>');
  // The floating QSO window reads the same state (FenetreCwPc).
  if (typeof cwqRend === 'function') cwqRend();
}
/** « Manipulation en mode son »: the edges and the weight as set (settings only; the tone keyers read them). */
function cw2RendSon(t) {
  const s = t.son; if (!s) return;
  const r = g('cw2-son-r'), p = g('cw2-son-p');
  if (document.activeElement !== r) { r.value = s.rampe; txt('cw2-son-rv', s.rampe + ' ms'); }
  if (document.activeElement !== p) { p.value = s.poids; txt('cw2-son-pv', s.poids + ' %'); }
  txt('cw2-son-info', cw2T('son_rapport', 'point/espace') + ' ' + s.rapport);
  // The paddles from the page (the tone ways): iambic A/B or a straight key, swapped, the break-in's hold.
  const pl = t.palettes; if (!pl) return;
  const ps = g('cw2-pal'), pi = g('cw2-pal-inv'), pm = g('cw2-pal-m');
  if (document.activeElement !== ps) ps.value = pl.mode;
  pi.checked = !!pl.inverse;
  if (document.activeElement !== pm) { pm.value = pl.maintien; txt('cw2-pal-mv', pl.maintien + ' ms'); }
}
/** « Écho de soi »: the verdict of the last message (provisional while it goes out) and the pass's count. Listening only. */
function cw2RendEcho() {
  const e = CW2.echo, b = g('cw2-echo'); if (!b) return;
  g('cw2-echo-l').hidden = !e || e.absent;
  if (!e || e.absent) return;
  b.textContent = (e.texte || '–') + (e.provisoire ? ' …' : '');
  b.className = e.recu ? (e.faible ? 'mal' : 'ok') : (e.db != null ? 'mal' : '');
  const p = e.passage;
  txt('cw2-echo-p', p ? (p.sat ? p.sat + ' · ' : '') + p.echos + '/' + p.emissions + ' ' + cw2T('echo_passage', 'écho(s) ce passage') : '');
}
/** The duration of a text at a speed, as the server counts it (units of 1200/wpm ms): for the preview only. */
function cw2RendTdb(t) {
  const st = t.stats || {}, rx = (CW2.cw && CW2.cw.wpm) || 0;
  const c = (k, v, cl) => '<div' + (cl ? ' class="' + cl + '"' : '') + '><small>' + k + '</small><b>' + v + '</b></div>';
  const dernier = (t.historique || []).slice(-1)[0];
  g('cw2-tdb').innerHTML = c('Vitesse envoi', t.wpm + ' WPM') + c('Vitesse reçue', rx ? rx + ' WPM' : '–') + c('Prochain n°', t.nrTexte || '–') +
    c('Messages', (st.messages || 0) + (st.reels ? ' (' + st.reels + ' réels)' : '')) + c('Temps émis', (st.secondes || 0) + ' s') +
    c('Relecture', dernier ? (dernier.identique ? '✓ identique' : '≠ à vérifier') : '–', dernier ? (dernier.identique ? 'ok' : 'mal') : '') +
    c('Voie', t.voieSimulee ? 'simulation' : 'poste');
  for (const [id, v] of [['cw2-m-nom', t.nom], ['cw2-m-qth', t.qth], ['cw2-m-nr', t.nr]]) { const e = g(id); if (e && document.activeElement !== e) e.value = v == null ? '' : String(v); }
}
// The memory helper: a model, the fields as buttons, a preview from the server (nothing is sent).
function cw2AideOuvre(n) { g('cw2-aide').open = true; g('cw2-a-n').value = String(n); cw2AideCharge(); g('cw2-a-texte').focus(); }
function cw2AideInit() {
  const t = CW2.tx; if (!t || !t.memoires || g('cw2-a-n').dataset.pret === String(t.memoires.length)) return;
  g('cw2-a-n').dataset.pret = String(t.memoires.length);
  g('cw2-a-n').innerHTML = t.memoires.map((m, i) => '<option value="' + (i + 1) + '">' + (i < 8 ? 'F' + (i + 1) : '⇧F' + (i - 7)) + ' · ' + esc(m.nom) + '</option>').join('');
  g('cw2-a-modele').innerHTML = '<option value="">— partir d’un modèle —</option>' + (t.modeles || []).map((m, i) => '<option value="' + i + '">' + esc(m.nom) + '</option>').join('');
  g('cw2-a-vars').innerHTML = (t.champs || []).map(c => '<button type="button" title="' + esc(c.aide) + '" onclick="cw2AideInsere(\'{' + c.nom + '}\')">{' + c.nom + '}</button>').join('') +
    ['AR', 'SK', 'BK', 'KN', 'BT', 'AS'].map(p => '<button type="button" title="prosigne" onclick="cw2AideInsere(\'&lt;' + p + '&gt;\')">&lt;' + p + '&gt;</button>').join('');
  cw2AideCharge();
}
function cw2AideCharge() {
  const t = CW2.tx, m = t && t.memoires[+g('cw2-a-n').value - 1]; if (!m) return;
  g('cw2-a-nom').value = m.nom; g('cw2-a-texte').value = m.texte; g('cw2-a-modele').value = ''; txt('cw2-a-info', ''); cw2AideApercu();
}
function cw2AideModele() {
  const t = CW2.tx, i = g('cw2-a-modele').value, m = t && i !== '' ? t.modeles[+i] : null; if (!m) return;
  g('cw2-a-texte').value = m.texte; if (!g('cw2-a-nom').value.trim()) g('cw2-a-nom').value = m.nom.slice(0, 16); txt('cw2-a-info', m.aide); cw2AideApercu();
}
function cw2AideInsere(x) {
  const e = g('cw2-a-texte'), a = e.selectionStart == null ? e.value.length : e.selectionStart, b = e.selectionEnd == null ? a : e.selectionEnd;
  e.value = e.value.slice(0, a) + x + e.value.slice(b); e.focus(); e.selectionStart = e.selectionEnd = a + x.length; cw2AideApercu();
}
let cw2AideMin = 0;
function cw2AideApercu() {
  clearTimeout(cw2AideMin);
  cw2AideMin = setTimeout(async () => {
    const x = g('cw2-a-texte').value.trim(), el = g('cw2-a-apercu');
    if (!x) { el.textContent = ''; el.className = 'cwp-apercu'; return; }
    let j = null; try { j = await (await fetch('api/cw/tx/apercu?texte=' + enc(x))).json(); } catch (e) { return; }
    if (!j) return;
    el.className = 'cwp-apercu' + (j.texte == null || j.tropLong ? ' mal' : '');
    el.textContent = j.texte == null ? '⚠ ' + (j.raison || '') : j.texte + '  ·  ' + j.caracteres + ' car. · ≈ ' + Math.round(j.dureeMs / 100) / 10 + ' s à ' + j.wpm + ' WPM' + (j.tropLong ? ' · TROP LONG' : '');
  }, 250);
}
async function cw2AideEnregistre() {
  const n = g('cw2-a-n').value, j = await cw2Regle('memoire=' + n + '&nom=' + enc(g('cw2-a-nom').value) + '&texteMemoire=' + enc(g('cw2-a-texte').value));
  txt('cw2-a-etat', j && j.ok ? 'enregistré' : msgRaison(j)); if (j && j.ok) { g('cw2-a-n').dataset.pret = ''; cw2AideInit(); g('cw2-a-n').value = n; }
}
// The key keyed on the rig, read only: the choice of reading, the line, and what is read.
async function cw2CleReg(q) { let j = null; try { j = await (await fetch('api/cw/cle?' + q, { method: 'POST', headers: { 'X-SatMe-Geste': 'clic' } })).json(); } catch (x) { return; } if (j) { CW2.cle = j; cw2CleRend(true); } }
async function cw2CleTic() {
  if (!cw2Ouvert()) return;
  try { CW2.cle = await (await fetch('api/cw/cle' + (g('cw2-cle-d').open ? '' : '?ports=0'))).json(); } catch (x) { return; }
  cw2CleRend(false);
}
function cw2CleRend(force) {
  const c = CW2.cle; if (!c || c.absent) { g('cw2-cle').hidden = !!(c && c.absent); return; }
  const s = g('cw2-cle-s'); if (document.activeElement !== s) s.value = c.source;
  g('cw2-cle-a').hidden = c.source !== 'audio'; g('cw2-cle-b').hidden = c.source !== 'serie';
  txt('cw2-cle-r', c.source === 'aucune' ? '' : c.source === 'audio' ? '· audio' : '· ' + (c.ouvert ? c.port + ' ' + c.ligne : 'en attente du port'));
  const t = g('cw2-cle-ton'); if (document.activeElement !== t) t.value = c.ton;
  if (c.ports && document.activeElement !== g('cw2-cle-p')) {
    const p = g('cw2-cle-p'), cle = c.ports.join('|') + '|' + c.port;
    if (p.dataset.cle !== cle) { p.dataset.cle = cle; p.innerHTML = '<option value="">— choisir un port —</option>' + c.ports.concat(c.port && c.ports.indexOf(c.port) < 0 ? [c.port] : []).map(x => '<option' + (x === c.port ? ' selected' : '') + '>' + esc(x) + '</option>').join(''); }
  }
  const l = g('cw2-cle-l'); if (!l.options.length) l.innerHTML = (c.lignes || []).map(x => '<option>' + x + '</option>').join('');
  if (document.activeElement !== l) l.value = c.ligne;
  g('cw2-cle-i').checked = !!c.inverse; txt('cw2-cle-e', c.erreur || '');
  g('cw2-cle-led').style.background = c.marque ? 'var(--tx)' : '#22303C';
  txt('cw2-cle-w', c.source === 'aucune' ? 'pas de lecture' : (c.wpm ? c.wpm + ' WPM' : 'en écoute'));
  txt('cw2-cle-t', c.texte || '');
}
function cw2Duree(texte, wpm) {
  const C = { A: '.-', B: '-...', C: '-.-.', D: '-..', E: '.', F: '..-.', G: '--.', H: '....', I: '..', J: '.---', K: '-.-', L: '.-..', M: '--', N: '-.', O: '---', P: '.--.', Q: '--.-', R: '.-.', S: '...', T: '-', U: '..-', V: '...-', W: '.--', X: '-..-', Y: '-.--', Z: '--..',
    '0': '-----', '1': '.----', '2': '..---', '3': '...--', '4': '....-', '5': '.....', '6': '-....', '7': '--...', '8': '---..', '9': '----.', '/': '-..-.', '?': '..--..', '.': '.-.-.-', ',': '--..--', '=': '-...-', '+': '.-.-.', '-': '-....-' };
  let u = 0;
  texte.toUpperCase().split(/ +/).filter(Boolean).forEach((m, i) => {
    if (i) u += 7;
    const s = m.replace(/<([A-Z]{2})>/g, function (_, a) { return '\u0001' + a + '\u0002'; });
    let k = 0; const syms = [];
    while (k < s.length) { if (s[k] === '\u0001') { const f = s.indexOf('\u0002', k); syms.push(s.slice(k + 1, f).split('').map(c => C[c] || '').join('')); k = f + 1; } else { syms.push(C[s[k]] || ''); k++; } }
    syms.forEach((c, j) => { if (j) u += 3; for (let q = 0; q < c.length; q++) { if (q) u += 1; u += c[q] === '.' ? 1 : 3; } });
  });
  return u * 1200 / wpm + 3 * 1200 / wpm + 300;
}
// The side tone: this page's own oscillator, keyed by the plan the server computed. It never touches the rig.
function cw2Side(plan, ecoule, hz) {
  cw2SideStop();
  try {
    // [ecoule]: ms since the rig took the message. Learnt late, the whole note is shifted by that delay (never cut at its start);
    // learnt more than 2 s late, nothing is played rather than a note out of step.
    if (!(ecoule >= 0) || ecoule > 2000) return;
    const AC = window.AudioContext || window.webkitAudioContext; if (!AC) return;
    const ctx = CW2.ctx || (CW2.ctx = new AC());
    if (ctx.state === 'suspended') ctx.resume();
    const o = ctx.createOscillator(), gn = ctx.createGain();
    o.frequency.value = hz || 700; gn.gain.value = 0; o.connect(gn); gn.connect(ctx.destination);
    const now = ctx.currentTime, a = 0.005;
    // The operator's offset (ms, + = later) lines the note up on what he hears from the rig.
    let t = Math.max(now + 0.01, now - ecoule / 1000 + cw2NoteDecalage() / 1000);
    CW2.noteT0 = t;
    for (const el of plan) {
      const d = el[1] / 1000;
      if (el[0]) { gn.gain.setValueAtTime(0, t); gn.gain.linearRampToValueAtTime(0.2, t + a); gn.gain.setValueAtTime(0.2, Math.max(t + a, t + d - a)); gn.gain.linearRampToValueAtTime(0, t + d); }
      t += d;
    }
    o.start(); o.stop(t + 0.5);
    CW2.side = { o: o, gn: gn };
  } catch (x) {}
}
function cw2NoteDecalage() { try { const v = parseInt(localStorage.getItem('cw2NoteMs'), 10); return v === v ? Math.max(-500, Math.min(500, v)) : 0; } catch (x) { return 0; } }
function cw2NoteRegle(v) { try { localStorage.setItem('cw2NoteMs', String(Math.max(-500, Math.min(500, parseInt(v, 10) || 0)))); } catch (x) {} }
function cw2SideStop() {
  const s = CW2.side; CW2.side = null;
  if (s) { try { s.gn.gain.cancelScheduledValues(0); s.gn.gain.value = 0; s.o.stop(); } catch (x) {} }
}
// A word of the decoded text clicked: taken for {CALL} when it is a callsign (the server checks), with the followed trace's signal.
document.addEventListener('click', ev => {
  const w = ev.target && ev.target.closest ? ev.target.closest('#cw2-texte .skc-w, #cw2-texte .cwp-appel') : null;
  if (!w || CW2.qui === 'moi') return;
  const l = cw2Traces(), ch = cw2Choisie(l);
  cw2Appel(w.textContent, ch ? ch.snr : undefined);
});
document.addEventListener('keydown', ev => {
  if (!cw2Ouvert()) return;
  if (ev.key.length === 2 && ev.key[0] === 'F' && ev.key[1] >= '1' && ev.key[1] <= '8' && !ev.ctrlKey && !ev.altKey) { const b = g('cw2-macros').querySelector('button[data-n="' + (+ev.key.slice(1) + (ev.shiftKey ? 8 : 0)) + '"]'); if (b) { ev.preventDefault(); b.click(); } }
  else if (ev.key === 'Enter' && ev.ctrlKey && document.activeElement === g('cw2-saisie')) { ev.preventDefault(); cw2EnvoieLibre(); }
});
try { g('cw2-note-ms').value = String(cw2NoteDecalage()); } catch (x) {}
setInterval(cw2CleTic, 700);
setInterval(cw2Tic, 1200);
"""
}
