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
 * The **EME tab** of SatMe-PC (« Modes » workspace, a module of its own, off until switched on): the Moon followed for
 * Earth-Moon-Earth work. Tiles (where it is, how far, what the echo costs against the perigee, its Doppler, the phase, the
 * Sun's closeness), five charts (elevation and azimuth over 48 h, the sky, distance and path loss over 30 days, declination
 * and the day's highest elevation, the echo's Doppler) and the windows and events beside them. A calculation drawn on
 * canvases: nothing keys, nothing moves ([ApiEme], `GET /api/eme`).
 *
 * Plain constants: no Kotlin template, and the JS uses no template literal.
 */
object OngletEmePc {

    val CSS = """
  .emep { padding:8px 12px; display:flex; flex-direction:column; gap:8px; }
  .emep-barre { display:flex; gap:10px; align-items:center; flex-wrap:wrap; }
  .emep-barre select, .emep-barre input { padding:2px 6px; }
  .emep-tuiles { display:grid; grid-template-columns:repeat(auto-fit, minmax(118px, 1fr)); gap:6px; }
  .emep-t { background:var(--s2); border:1px solid var(--ligne); border-radius:var(--r3); padding:4px 9px; line-height:1.2; min-width:0; }
  .emep-t small { display:block; color:var(--texte-3); font-size:10px; text-transform:uppercase; letter-spacing:.4px; }
  .emep-t b { font-size:17px; font-variant-numeric:tabular-nums; white-space:nowrap; }
  .emep-t .emep-s { display:block; font-size:11px; color:var(--texte-2); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .emep-t.ok b { color:var(--ok); } .emep-t.mal b { color:var(--warn); } .emep-t.rouge b { color:var(--tx, #FF5A36); }
  .emep-grille { display:grid; grid-template-columns:1fr; gap:8px; }
  .emep-c { margin:0; padding:6px 8px; display:flex; flex-direction:column; min-height:0; min-width:0; }
  .emep-c > b { font-size:12px; color:var(--texte-2); flex:none; }
  .emep-c canvas { width:100%; flex:1; min-height:140px; display:block; }
  .emep-droite { margin:0; padding:6px 8px; display:flex; flex-direction:column; min-height:0; min-width:0; overflow:hidden; }
  .emep-liste { flex:1; min-height:0; overflow:auto; font-size:12px; }
  .emep-liste table { width:100%; border-collapse:collapse; font-variant-numeric:tabular-nums; }
  .emep-liste td, .emep-liste th { padding:2px 4px; text-align:right; white-space:nowrap; }
  .emep-liste th { color:var(--texte-3); font-weight:500; font-size:10px; position:sticky; top:0; background:var(--s2); }
  .emep-liste td:first-child, .emep-liste th:first-child { text-align:left; }
  .emep-liste tr.en-cours td { color:var(--ok); font-weight:700; }
  .emep-liste .mal { color:var(--warn); }
  .emep-ong { display:flex; gap:3px; flex-wrap:wrap; margin-bottom:5px; flex:none; }
  .emep-ong button { flex:1; padding:3px 5px; font-size:11px; white-space:nowrap; background:var(--s1); border:1px solid var(--ligne); color:var(--texte-2); border-radius:var(--r2); }
  .emep-ong button[aria-selected=true] { border-color:var(--rx); color:var(--rx); background:color-mix(in srgb, var(--rx) 8%, transparent); }
  .emep-pan { flex:1; min-height:0; overflow:auto; font-size:12px; } .emep-pan[hidden] { display:none; }
  .emep-pan .ligne { margin:4px 0; flex-wrap:wrap; } .emep-pan input, .emep-pan select { max-width:100%; }
  .emep-jt { font-family:var(--mono); font-size:12px; padding:2px 0; display:flex; gap:6px; border-bottom:1px solid var(--ligne); cursor:default; }
  .emep-jt span:first-child { color:var(--texte-3); width:42px; flex:none; } .emep-jt .db { width:34px; text-align:right; flex:none; color:var(--texte-2); } .emep-jt .tx { flex:1; min-width:0; word-break:break-word; }
  .emep-jt.cq .tx { color:var(--ok); } .emep-jt.moi { background:color-mix(in srgb, var(--tx) 14%, transparent); } .emep-jt .tx b { cursor:pointer; text-decoration:underline dotted; }
  .emep-tx-etat { padding:2px 10px; border-radius:20px; font-weight:800; font-size:11px; background:var(--creux); }
  .emep-tx-etat.armee { background:color-mix(in srgb, var(--warn) 22%, transparent); color:var(--warn); } .emep-tx-etat.emission { background:var(--tx); color:var(--sur-vif); }
  .emep-msg { display:grid; grid-template-columns:repeat(3, 1fr); gap:4px; margin:4px 0; } .emep-msg button { padding:4px; font-size:12px; } .emep-msg button.actif { background:var(--tx); color:var(--sur-vif); border-color:var(--tx); }
  .emep-evt { font-size:12px; padding:2px 0; display:flex; gap:6px; } .emep-evt span:first-child { width:72px; color:var(--texte-3); flex:none; }
  .emep-pl { width:min(1180px,96vw); }
  .emep-pl-ong { display:flex; gap:3px; } .emep-pl-ong button { padding:3px 10px; font-size:11px; background:var(--s1); border:1px solid var(--ligne); color:var(--texte-2); border-radius:var(--r2); }
  .emep-pl-ong button[aria-selected=true] { border-color:var(--rx); color:var(--rx); background:color-mix(in srgb, var(--rx) 8%, transparent); }
  .emep-pl-corps { display:grid; grid-template-columns:minmax(250px,300px) minmax(0,1fr); gap:12px; height:min(600px,66vh); margin-top:8px; }
  .emep-pl-gauche { display:flex; flex-direction:column; gap:6px; min-height:0; overflow:auto; }
  .emep-pl-grille { display:grid; grid-template-columns:repeat(7, 1fr); gap:3px; font-size:11px; }
  .emep-pl-grille .js { color:var(--texte-3); text-align:center; font-size:10px; }
  .emep-pl-grille button { padding:0; height:30px; border-radius:var(--r2); border:1px solid transparent; color:#fff; font-variant-numeric:tabular-nums; line-height:1.05; font-size:11px; display:flex; flex-direction:column; align-items:center; justify-content:center; }
  .emep-pl-grille button.vide { background:var(--creux); color:var(--texte-3); }
  .emep-pl-grille button[aria-pressed=true] { border-color:var(--texte); box-shadow:0 0 0 1px var(--texte); }
  .emep-pl-grille button small { font-size:9px; opacity:.85; }
  .emep-pl-leg { display:flex; gap:6px; align-items:center; flex-wrap:wrap; font-size:10px; color:var(--texte-2); }
  .emep-pl-leg i { display:inline-block; width:14px; height:10px; border-radius:2px; vertical-align:-1px; }
  .emep-pl .emep-liste { min-height:0; }
  .emep-pl .note { display:inline-block; min-width:30px; padding:0 5px; border-radius:20px; color:#fff; font-weight:700; text-align:center; }
  @media (max-width:760px) { .emep-pl-corps { grid-template-columns:1fr; height:auto; } }
  @media (min-width:1101px) and (min-height:600px) {
    .emep { height:100%; box-sizing:border-box; }
    .emep .emep-grille { flex:1; min-height:0; grid-template-columns:minmax(0,1fr) minmax(0,1fr) minmax(0,1fr) clamp(300px, 22vw, 380px); grid-template-rows:minmax(0,1fr) minmax(0,1fr); }
    .emep .emep-c canvas { min-height:0; }
    .emep .emep-el { grid-column:1 / 3; grid-row:1; } .emep .emep-pol { grid-column:3; grid-row:1; }
    .emep .emep-dist { grid-column:1; grid-row:2; } .emep .emep-dec { grid-column:2; grid-row:2; } .emep .emep-dop { grid-column:3; grid-row:2; }
    .emep .emep-droite { grid-column:4; grid-row:1 / 3; }
  }
"""

    val HTML = """
<div class="vue" id="v-eme" hidden>
<div class="plein emep">
  <div class="emep-barre">
    <b style="font-size:15px">🌙 EME · suivi de la Lune</b>
    <label class="petit">Bande <select id="eme-bande" onchange="emeRegle()"><option value="50">50 MHz</option><option value="144" selected>144 MHz</option><option value="222">222 MHz</option><option value="432">432 MHz</option><option value="1296">1296 MHz</option><option value="2320">2320 MHz</option><option value="3400">3,4 GHz</option><option value="5760">5,7 GHz</option><option value="10368">10 GHz</option></select></label>
    <label class="petit" title="Une fenêtre EME : la Lune au-dessus de cette élévation">Élévation minimale <input id="eme-elmin" type="number" min="-5" max="60" value="10" style="width:56px" onchange="emeRegle()"> °</label>
    <button type="button" id="eme-rotor-b" onclick="emeRotor()" title="Pointer le rotor sur la Lune et le suivre (un clic ; Réglages › Rotor pour le rotor)">🎯 Suivre la Lune</button>
    <span class="petit" id="eme-rotor"></span>
    <button type="button" onclick="emePlOuvre()" title="Les 14, 30 ou 90 prochains jours : une note par jour et les meilleures fenêtres, pour toi seul ou en commun avec un correspondant (un calcul, rien ne bouge)">📅 Planificateur</button>
    <label class="petit" title="Une alerte quand une fenêtre s'ouvre, qu'une station t'appelle ou qu'un nouveau pays se fait entendre"><input type="checkbox" id="eme-alertes" onchange="emeAlertesRegle()"> alertes</label>
    <label class="petit"><input type="checkbox" id="eme-alertes-son" onchange="emeAlertesRegle()"> son</label>
    <span class="petit" id="eme-etat" style="margin-left:auto"></span>
  </div>
  <div class="emep-tuiles" id="eme-tuiles"></div>
  <div class="emep-grille plein-corps">
    <div class="carte emep-c emep-el"><b>Élévation et azimut · 48 h <span class="petit" style="font-weight:400">(vert : au-dessus du minimum ; jaune : le Soleil)</span></b><canvas id="eme-el" aria-label="Élévation et azimut de la Lune sur 48 heures"></canvas></div>
    <div class="carte emep-c emep-pol"><b>Le ciel · la trace de la Lune</b><canvas id="eme-pol" aria-label="Trace de la Lune dans le ciel"></canvas></div>
    <div class="carte emep-c emep-dist"><b>Distance et dégradation · 30 jours <span class="petit" style="font-weight:400">(perte de l'écho contre le périgée)</span></b><canvas id="eme-dist" aria-label="Distance de la Lune sur 30 jours"></canvas></div>
    <div class="carte emep-c emep-dec"><b>Déclinaison et élévation maximale du jour · 30 jours</b><canvas id="eme-dec" aria-label="Déclinaison de la Lune sur 30 jours"></canvas></div>
    <div class="carte emep-c emep-dop"><b>Doppler de l'écho · 48 h</b><canvas id="eme-dop" aria-label="Doppler de l'écho sur 48 heures"></canvas></div>
    <div class="carte emep-droite">
      <div class="emep-ong" role="tablist" aria-label="EME">
        <button type="button" id="eme-b-fen" role="tab" data-p="eme-p-fen" aria-selected="true">Fenêtres</button>
        <button type="button" id="eme-b-dx" role="tab" data-p="eme-p-dx" aria-selected="false" title="Les fenêtres communes avec une station et le décalage de polarisation">DX · sked</button>
        <button type="button" id="eme-b-jt" role="tab" data-p="eme-p-jt" aria-selected="false" title="Le JT65 entendu sur la carte son">JT65 écoute</button>
        <button type="button" id="eme-b-tx" role="tab" data-p="eme-p-tx" aria-selected="false" title="Émettre en JT65 : un clic, un message">✉ Émettre</button>
        <button type="button" id="eme-b-ed" role="tab" data-p="eme-p-ed" aria-selected="false" title="Le test d'écho de la Lune et le Doppler suivi sur le poste">Écho · Doppler</button>
      </div>
      <div class="emep-pan" id="eme-p-fen">
        <b style="color:var(--texte-2)">Fenêtres EME · 7 jours</b>
        <div class="emep-liste" id="eme-fen" style="max-height:48%"></div>
        <b style="color:var(--texte-2);display:block;margin-top:6px">Périgées, apogées, phases</b>
        <div class="emep-liste" id="eme-evt" style="max-height:30%"></div>
        <div class="petit" id="eme-plan" style="margin-top:6px"></div>
      </div>
      <div class="emep-pan" id="eme-p-dx" hidden>
        <div class="ligne"><input id="eme-dx" placeholder="Locator du correspondant (JO20, FN42…)" maxlength="8" style="flex:1;text-transform:uppercase" onchange="emeDx()"></div>
        <div class="petit" id="eme-dx-etat"></div>
        <div class="emep-liste" id="eme-dx-fen" style="max-height:44%"></div>
        <canvas id="eme-dx-sked" style="width:100%;height:96px;display:none;margin-top:4px" aria-label="Courbes de la fenêtre commune : polarisation, libration relative, largeur Doppler"></canvas>
        <div class="petit" id="eme-dx-sked-l"></div>
        <div class="petit aide" style="margin-top:6px">Les fenêtres où la Lune est au-dessus de l’élévation minimale <b>chez toi et chez lui</b> (le « sked » EME). Le décalage de polarisation est la partie géométrique ; la rotation de Faraday s’y ajoute (non calculée).</div>
      </div>
      <div class="emep-pan" id="eme-p-jt" hidden>
        <div class="ligne"><label><input type="checkbox" id="eme-jt-on" onchange="emeJtRegle('actif=' + (this.checked ? 1 : 0))"> <b>Écouter le JT65</b></label>
          <select id="eme-jt-m" onchange="emeJtRegle('sousMode=' + this.value)" title="Écart des tons : A (178 Hz), B (355 Hz), C (711 Hz)"><option value="1">JT65A</option><option value="2">JT65B</option><option value="4">JT65C</option></select>
          <button style="padding:2px 8px" onclick="g('eme-jt-liste').innerHTML=''" title="Vider la fenêtre">✕</button></div>
        <div class="petit" id="eme-jt-etat"></div>
        <div id="eme-jt-liste" style="margin-top:4px"></div>
        <div class="petit aide" style="margin-top:6px">Le son de la carte son (onglet Son), une minute décodée à la fin de chaque minute UTC. Un décodeur Reed-Solomon à effacements : un peu moins sensible que WSJT-X (de l’ordre de −22 dB contre −25 dB), il lit les signaux lisibles. Un clic sur un indicatif le met dans « DX ».</div>
      </div>
      <div class="emep-pan" id="eme-p-ed" hidden>
        <b style="color:var(--texte-2)">Doppler suivi sur le poste</b>
        <div class="ligne"><select id="eme-dp-mode" onchange="emeDpRegle('mode=' + this.value)" title="Mon écho : le récepteur suit mon écho, l’émetteur reste sur la fréquence nominale. Chez le DX : l’émetteur est en plus pré-compensé pour que le correspondant t’entende sur sa fréquence nominale"><option value="echo">mon écho</option><option value="dx">chez le DX</option></select>
          <input id="eme-dp-nom" placeholder="144.125" style="width:88px" onchange="emeDpRegle('nominal=' + Math.round(parseFloat(this.value.replace(',', '.')) * 1e6))" title="La fréquence EME nominale, en MHz (où les signaux doivent tomber)"><span class="petit">MHz nominale</span></div>
        <div class="ligne"><button class="primaire" id="eme-dp-marche" onclick="emeDpMarche()">Suivre la Lune sur le poste</button><span class="petit" id="eme-dp-etat"></span></div>
        <div class="petit" id="eme-dp-cibles"></div>
        <div class="petit aide">Le poste est mis en <b>split</b> (VFO A reçoit, VFO B émet, hors du mode satellite) et ses deux fréquences suivent la Lune, <b>jamais pendant qu’il émet</b> et jamais pendant qu’un satellite le pilote. Éteint à chaque démarrage ; l’arrêt remet la fréquence nominale. Le locator du correspondant (mode « chez le DX ») est celui de l’onglet DX · sked.</div>
        <b style="color:var(--texte-2);display:block;margin-top:8px">Bilan de liaison de l’écho</b>
        <div class="ligne"><span class="petit">P</span><input id="eme-l-p" value="500" style="width:56px" onchange="emeLiaison()"><span class="petit">W · gain émission</span><input id="eme-l-gt" value="20" style="width:44px" onchange="emeLiaison()"><span class="petit">dBi · réception</span><input id="eme-l-gr" value="20" style="width:44px" onchange="emeLiaison()"><span class="petit">dBi</span></div>
        <div class="ligne"><span class="petit">bruit du système</span><input id="eme-l-t" value="300" style="width:56px" onchange="emeLiaison()"><span class="petit">K · pertes de câble</span><input id="eme-l-pe" value="1" style="width:44px" onchange="emeLiaison()"><span class="petit">dB (chaque sens)</span></div>
        <div class="petit" id="eme-l-res"></div>
        <b style="color:var(--texte-2);display:block;margin-top:8px">Test d’écho</b>
        <div class="ligne"><span class="petit">Ton</span><input id="eme-ec-ton" type="number" min="500" max="2500" style="width:70px" onchange="emeEcRegle('ton=' + this.value)"><span class="petit">Hz · cycles</span>
          <select id="eme-ec-fois"><option>1</option><option>5</option><option selected>10</option><option>20</option></select>
          <button class="rouge" onclick="emeEcEnvoie()" title="Un ton de 2,3 s, puis l’écoute de l’écho, toutes les 6 s">Émettre l’écho</button>
          <button class="rouge emep-stop" onclick="emeTxStop()" title="Coupe l’émission et relâche le PTT (Échap)">■ STOP</button>
          <button style="padding:2px 8px" onclick="emeEcRegle('efface=1')" title="Vider la moyenne">✕</button></div>
        <div class="petit" id="eme-ec-etat"></div>
        <div class="emep-t" style="margin:4px 0"><small>Écho (moyenne)</small><b id="eme-ec-snr">–</b><span class="emep-s" id="eme-ec-det"></span></div>
        <canvas id="eme-ec-spec" style="width:100%;height:96px;display:block" aria-label="Spectre de l’écho"></canvas>
        <canvas id="eme-ec-env" style="width:100%;height:64px;display:block;margin-top:4px" aria-label="Enveloppe de l’écho dans le temps"></canvas>
        <div class="emep-liste" id="eme-ec-cycles" style="max-height:90px;margin-top:4px"></div>
        <div class="petit aide">Un ton de 2,3 s part, la Lune le renvoie 2,5 s plus tard. <b>Rapport</b> de l’écho dans 2500 Hz, <b>décalage</b> à la fréquence du ton (le Doppler qui reste : réglage du poste), <b>largeur</b> (l’étalement Doppler de la libration) et <b>délai</b> (l’aller-retour). STOP et Échap coupent. L’écho est très faible : c’est la moyenne de plusieurs cycles qui le fait sortir.</div>
      </div>
      <div class="emep-pan" id="eme-p-tx" hidden>
        <div class="ligne"><span class="emep-tx-etat" id="eme-tx-etat">INDICATIF MANQUANT</span><span class="petit" id="eme-tx-voie"></span>
          <button class="rouge" style="margin-left:auto;padding:3px 10px" onclick="emeTxStop()" title="Coupe l’émission et relâche le PTT (Échap)">STOP</button></div>
        <div class="petit" id="eme-tx-info"></div>
        <div class="emep-msg" id="eme-tx-msg">
          <button type="button" data-m="cq" title="CQ INDICATIF LOCATOR">CQ</button><button type="button" data-m="reponse" title="DX INDICATIF LOCATOR">Réponse</button><button type="button" data-m="ooo" title="Le même message, synchro inversée : « je te copie, tes signaux sont lisibles »">+ OOO</button>
          <button type="button" data-m="ro" title="Message court : compte rendu et accusé">RO</button><button type="button" data-m="rrr" title="Message court : accusé de réception">RRR</button><button type="button" data-m="73" title="Message court : fin de contact">73</button>
        </div>
        <div class="ligne"><span class="petit">DX</span><input id="eme-tx-dx" placeholder="indicatif" maxlength="12" style="max-width:110px;text-transform:uppercase" oninput="emeTxApercu()">
          <input id="eme-tx-libre" placeholder="ou texte libre standard" maxlength="40" style="flex:1" oninput="emeTxApercu()" title="Deux indicatifs et un locator, un report −NN, RO, RRR ou 73"></div>
        <div class="ligne"><span class="petit">Période</span><label class="petit"><input type="radio" name="eme-per" value="1" checked> 1re (minutes paires)</label><label class="petit"><input type="radio" name="eme-per" value="0"> 2e (impaires)</label>
          <span class="petit">× </span><select id="eme-tx-fois" title="Un message toutes les deux minutes, jusqu’à STOP"><option>1</option><option>2</option><option>3</option><option>5</option><option>10</option></select></div>
        <div class="ligne"><button class="rouge" id="eme-tx-envoi" onclick="emeTxEnvoie()" style="flex:1">Émettre à la prochaine période</button><button class="rouge emep-stop" onclick="emeTxStop()" title="Coupe l’émission et relâche le PTT (Échap)">■ STOP</button></div>
        <div class="petit" id="eme-tx-apercu"></div>
        <div class="petit" id="eme-tx-prochain" style="color:var(--warn)"></div>
        <div class="cwp-barre" id="eme-tx-barre" hidden style="height:6px;background:var(--creux);border-radius:3px;overflow:hidden"><i id="eme-tx-bar" style="display:block;height:100%;width:0;background:var(--tx)"></i></div>
        <div class="ligne"><span class="petit">Son</span><input type="range" id="eme-tx-niv" min="-40" max="-3" value="-12" style="flex:1" onchange="emeTxRegle('niveau=' + this.value)"><span class="petit" id="eme-tx-nivv"></span>
          <span class="petit">décalage</span><input id="eme-tx-df" type="number" min="-400" max="400" style="width:64px" onchange="emeTxRegle('df=' + this.value)"><span class="petit">Hz</span>
          <select id="eme-tx-m" onchange="emeTxRegle('sousMode=' + this.value)"><option value="1">A</option><option value="2">B</option><option value="4">C</option></select></div>
        <div class="ligne"><label class="petit" title="Simulation : le son est fabriqué puis jeté, aucune clé ne part"><input type="checkbox" id="eme-tx-sim" onchange="emeTxSim(this.checked)" checked> simulation</label>
          <label class="petit" title="Le poste passe en mode données (USB-D) pour prendre le son USB"><input type="checkbox" id="eme-tx-don" onchange="emeTxRegle('donnees=' + (this.checked ? 1 : 0))"> mode données (USB-D)</label></div>
        <div class="petit" id="eme-tx-son"></div>
        <div class="emep-liste" id="eme-tx-hist" style="max-height:80px;margin-top:4px"></div>
        <b style="color:var(--texte-2);display:block;margin-top:6px">Noter le QSO au carnet</b>
        <div class="ligne"><input id="eme-q-c" placeholder="indicatif" maxlength="12" style="width:100px;text-transform:uppercase"><input id="eme-q-l" placeholder="locator" maxlength="8" style="width:72px;text-transform:uppercase">
          <span class="petit">↑</span><input id="eme-q-rs" value="O" maxlength="4" style="width:44px"><span class="petit">↓</span><input id="eme-q-rr" value="O" maxlength="4" style="width:44px"></div>
        <div class="ligne"><input id="eme-q-n" placeholder="note" style="flex:1"><button class="primaire" onclick="emeQso()">Noter en EME</button></div>
        <div class="petit" id="eme-q-etat"></div>
        <div class="petit aide" style="margin-top:6px">Simulé d’origine (la voie réelle se choisit par un clic de cette page). <b>Un clic envoie un message</b> à la prochaine période choisie ; « × n » le répète toutes les deux minutes (10 au plus), jusqu’à STOP. Le poste reste sur <b>ta fréquence EME</b> (Doppler compris) ; SatMe ne l’y règle pas.</div>
      </div>
    </div>
  </div>
</div>
<dialog id="eme-pl" class="dlg-mt emep-pl" aria-labelledby="eme-pl-t" onclick="if (event.target === this) this.close()">
  <div class="ligne" style="margin-top:0;flex-wrap:wrap;gap:8px"><b id="eme-pl-t">📅 Planificateur EME</b>
    <div class="emep-pl-ong" role="group" aria-label="Période" id="eme-pl-j"><button type="button" data-j="14">14 jours</button><button type="button" data-j="30">30 jours</button><button type="button" data-j="90">90 jours</button></div>
    <label class="petit"><input type="radio" name="eme-pl-q" value="seul" checked onchange="emePlCharge()"> pour moi</label>
    <label class="petit"><input type="radio" name="eme-pl-q" value="dx" onchange="emePlCharge()"> en commun avec</label>
    <input id="eme-pl-dx" placeholder="locator DX" maxlength="8" style="width:86px;text-transform:uppercase" onchange="emePlDx()">
    <span class="petit" id="eme-pl-etat"></span>
    <button class="discret" style="margin-left:auto" onclick="g('eme-pl').close()" aria-label="Fermer" title="Fermer (Échap)">✕</button></div>
  <div class="emep-pl-corps">
    <div class="emep-pl-gauche">
      <div class="emep-pl-grille" id="eme-pl-grille" aria-label="Note de chaque jour"></div>
      <div class="emep-pl-leg"><span>note du jour :</span><i style="background:var(--creux)"></i>aucune fenêtre <i style="background:hsl(0 55% 38%)"></i>0 <i style="background:hsl(62 55% 38%)"></i>50 <i style="background:hsl(125 55% 38%)"></i>100 · ↓ périgée ○ pleine ● nouvelle</div>
      <div class="petit aide">La note d’une fenêtre (sur 100) mêle la <b>hauteur</b> de la Lune (la plus basse des deux en commun), la <b>dégradation</b> contre le périgée, le <b>bruit du ciel</b> (Soleil près de la Lune ; Sgr A* sous 1 GHz), la <b>largeur Doppler</b> (libration), la <b>durée</b> et, en commun, la <b>polarisation</b>. Un guide pour choisir, pas une prévision des signaux. Un clic sur un jour ne montre que ses fenêtres. Rien ne bouge : ni rotor, ni poste.</div>
    </div>
    <div class="emep-liste" id="eme-pl-liste"></div>
  </div>
</dialog>
</div>
"""

    val JS = """
// ---------------------------------------------------------------- the EME tab: the Moon followed (a calculation, nothing keyed)
const EME = { d: null, bande: 144, elMin: 10, vu: 0 };
try { const b = +localStorage.getItem('eme-bande'), e = localStorage.getItem('eme-elmin'); if (b) EME.bande = b; if (e !== null && e !== '' && !isNaN(+e)) EME.elMin = +e; } catch (x) {}
function emeOuvert() { const v = g('v-eme'); return !!v && !v.hidden; }
function emeRegle() {
  EME.bande = +g('eme-bande').value; EME.elMin = +g('eme-elmin').value || 0;
  try { localStorage.setItem('eme-bande', String(EME.bande)); localStorage.setItem('eme-elmin', String(EME.elMin)); } catch (x) {}
  EME.vu = 0; emeTic();
}
async function emeTic() {
  if (!emeOuvert()) return;
  if (Date.now() - EME.vu < 20000) { emeDessine(); return; }
  let j = null; try { j = await (await fetch('api/eme?bande=' + EME.bande + '&elmin=' + EME.elMin + '&dx=' + enc(g('eme-dx').value.trim()))).json(); } catch (x) { return; }
  let ro = null; try { ro = await (await fetch('api/rotor/astre')).json(); } catch (x) {}
  EME.d = j; EME.ro = ro; EME.vu = Date.now(); emeRend(); emeLiaison();
}
const EME_PHASES = { nouvelle: '● Nouvelle Lune', premier: '◐ Premier quartier', pleine: '○ Pleine Lune', dernier: '◑ Dernier quartier', perigee: '↓ Périgée', apogee: '↑ Apogée' };
function emeHeure(t) { const d = new Date(t); return ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2); }
function emeJour(t) { const d = new Date(t); return ('0' + d.getDate()).slice(-2) + '/' + ('0' + (d.getMonth() + 1)).slice(-2); }
function emeNomPhase(i) { return i < 0.04 ? 'nouvelle' : i > 0.96 ? 'pleine' : i < 0.5 ? 'croissante / décroissante' : 'gibbeuse'; }
function emeRend() {
  const d = EME.d; if (!d) return;
  g('eme-bande').value = String(EME.bande); if (document.activeElement !== g('eme-elmin')) g('eme-elmin').value = EME.elMin;
  if (!d.present) { g('eme-tuiles').innerHTML = ''; txt('eme-etat', d.raison || ''); emeDessine(); return; }
  txt('eme-etat', d.moi.loc ? 'station ' + d.moi.loc : '');
  const m = d.maintenant, t = (k, v, s, cl) => '<div class="emep-t' + (cl ? ' ' + cl : '') + '"><small>' + k + '</small><b>' + v + '</b><span class="emep-s">' + (s || '&nbsp;') + '</span></div>';
  const lu = Math.round(m.illum * 100);
  g('eme-tuiles').innerHTML =
    t('Lune', m.az.toFixed(0) + '° / ' + m.el.toFixed(0) + '°', m.leve ? 'levée' : 'sous l’horizon', m.el >= EME.elMin ? 'ok' : '') +
    t('Distance', Math.round(m.dist).toLocaleString('fr-FR') + ' km', (m.dist / 384400).toFixed(3).replace('.', ',') + ' × la distance moyenne') +
    t('Dégradation', m.degrade.toFixed(2) + ' dB', 'contre le périgée', m.degrade < 0.7 ? 'ok' : '') +
    t('Doppler écho', (m.doppler > 0 ? '+' : '') + m.doppler + ' Hz', 'à ' + EME.bande + ' MHz') +
    t('Éclairée', lu + ' %', emeNomPhase(m.illum)) +
    t('Déclinaison', (m.dec > 0 ? '+' : '') + m.dec.toFixed(1) + '°', m.dec > 0 ? 'Lune haute (nord)' : 'Lune basse (nord)') +
    t('Soleil', m.sep.toFixed(0) + '°', m.sep < 10 ? 'trop proche : bruit solaire' : m.sep < 20 ? 'proche : bruit solaire possible' : 'de la Lune', m.sep < 10 ? 'rouge' : m.sep < 20 ? 'mal' : 'ok') +
    t('Sgr A*', m.sepSgr.toFixed(0) + '°', +EME.bande >= 1000 ? 'sans effet au-dessus de 1 GHz' : m.sepSgr < 10 ? 'trop proche : bruit galactique' : m.sepSgr < 20 ? 'proche : bruit galactique possible' : 'de la Lune', +EME.bande >= 1000 ? '' : m.sepSgr < 10 ? 'rouge' : m.sepSgr < 20 ? 'mal' : 'ok') +
    t('Largeur Doppler', m.largeur.toFixed(m.largeur < 10 ? 1 : 0).replace('.', ',') + ' Hz', 'libration ' + m.lib.toFixed(2).replace('.', ',') + ' ″/s') +
    t('Fenêtre', (function () { const f = (d.fenetres || [])[0]; if (!f) return '—'; return f.debut <= d.t ? 'ouverte' : emeHeure(f.debut); })(), (function () { const f = (d.fenetres || [])[0]; return f ? 'jusqu’à ' + emeHeure(f.fin) + ' · pic ' + f.elMax.toFixed(0) + '°' : 'aucune en 7 jours'; })());
  const ro = EME.ro && EME.ro.lune;
  const suivi = !!(EME.ro && EME.ro.suit && EME.ro.astre === 'lune');
  g('eme-rotor-b').textContent = suivi ? '■ Arrêter le suivi' : '🎯 Suivre la Lune'; g('eme-rotor-b').className = suivi ? 'rouge' : '';
  if (EME.ro) txt('eme-rotor', suivi ? 'le rotor suit la Lune' + (EME.ro.message ? ' · ' + EME.ro.message : '') : (EME.ro.message || '') + (ro ? ' · Lune az ' + ro.az + '° el ' + ro.el + '°' : ''));
  // The windows.
  const f = d.fenetres || [];
  g('eme-fen').innerHTML = f.length ? '<table><thead><tr><th>Jour</th><th>Début</th><th>Fin</th><th>Pic</th><th>Dégr.</th><th>☀</th></tr></thead><tbody>' + f.map(function (w) {
    const enc = w.debut <= d.t && w.fin >= d.t;
    return '<tr' + (enc ? ' class="en-cours"' : '') + '><td>' + emeJour(w.debut) + '</td><td>' + emeHeure(w.debut) + '</td><td>' + emeHeure(w.fin) + '</td><td>' + w.elMax.toFixed(0) + '°</td><td>' + w.degrade.toFixed(1) + '</td><td' + (w.sep < 10 ? ' class="mal"' : '') + '>' + w.sep.toFixed(0) + '°</td></tr>';
  }).join('') + '</tbody></table>' : '<div class="petit">Aucune fenêtre au-dessus de ' + EME.elMin + '° en 7 jours.</div>';
  g('eme-evt').innerHTML = (d.evenements || []).map(function (e) {
    return '<div class="emep-evt"><span>' + emeJour(e.t) + ' ' + emeHeure(e.t) + '</span><span style="flex:1;color:var(--texte)">' + (EME_PHASES[e.genre] || e.genre) + '</span>' + (e.dist ? '<span style="width:auto">' + Math.round(e.dist).toLocaleString() + ' km</span>' : '') + '</div>';
  }).join('');
  emeRendDx();
  txt('eme-plan', (d.plan && d.plan.centre) ? 'Rendez-vous EME numérique à ' + EME.bande + ' MHz : ' + d.plan.plage + ' (centre ' + d.plan.centre + ', usage courant ' + d.plan.sousMode + '). Écouter au centre, appeler si libre, s’écarter par pas de 1 kHz (K1JT).' : 'Pas de plage numérique convenue sur cette bande : s’organiser avant.');
  emeDessine();
}
// The axes: a time axis (hours or days) and a value axis; returns the mapping functions.
function emeAxes(x, w, h, t0, t1, v0, v1, pasT, fmtT, pasV, fmtV, m) {
  m = m || { g: 34, d: 6, h: 6, b: 16 };
  const X = function (t) { return m.g + (w - m.g - m.d) * (t - t0) / (t1 - t0); }, Y = function (v) { return m.h + (h - m.h - m.b) * (1 - (v - v0) / (v1 - v0)); };
  x.font = '10px system-ui'; x.lineWidth = 1; x.textBaseline = 'middle';
  x.strokeStyle = 'rgba(160,200,230,.12)'; x.fillStyle = 'rgba(154,167,180,.85)'; x.textAlign = 'right';
  for (let v = Math.ceil(v0 / pasV) * pasV; v <= v1 + 1e-9; v += pasV) { const y = Math.round(Y(v)) + .5; x.beginPath(); x.moveTo(m.g, y); x.lineTo(w - m.d, y); x.stroke(); x.fillText(fmtV(v), m.g - 4, y); }
  x.textAlign = 'center'; x.textBaseline = 'alphabetic';
  for (let t = Math.ceil(t0 / pasT) * pasT; t <= t1; t += pasT) { const px = Math.round(X(t)) + .5; x.beginPath(); x.moveTo(px, m.h); x.lineTo(px, h - m.b); x.stroke(); x.fillText(fmtT(t), px, h - 3); }
  return { X: X, Y: Y, m: m };
}
function emeLigne(x, A, pts, coul, ep, tirets) {
  x.strokeStyle = coul; x.lineWidth = ep || 1.5; x.setLineDash(tirets || []); x.beginPath();
  pts.forEach(function (p, i) { const px = A.X(p[0]), py = A.Y(p[1]); if (i) x.lineTo(px, py); else x.moveTo(px, py); }); x.stroke(); x.setLineDash([]);
}
function emeMaintenant(x, A, t, h) { const px = Math.round(A.X(t)) + .5; x.strokeStyle = '#FFB454'; x.lineWidth = 1; x.beginPath(); x.moveTo(px, A.m.h); x.lineTo(px, h - A.m.b); x.stroke(); }
// A time axis on local hours: a tick every six hours (48 h) or every five days (30 days).
const emeHeures = function (t) { const d = new Date(t); return d.getHours() === 0 ? emeJour(t) : ('0' + d.getHours()).slice(-2) + 'h'; };
function emeDessine() {
  const d = EME.d; if (!d || !d.present || !emeOuvert()) return;
  const now = Date.now();
  // 1. Elevation and azimuth, 48 h.
  let c = g('eme-el');
  if (c.clientWidth) {
    const r = toile(c), x = r[0], w = r[1], h = r[2], s = d.serie, t0 = s[0][0], t1 = s[s.length - 1][0];
    const A = emeAxes(x, w, h, t0, t1, -20, 90, 6 * 3600000, emeHeures, 20, function (v) { return v + '°'; });
    // The windows (above the minimum): green bands.
    x.fillStyle = 'rgba(91,214,138,.13)'; (d.fenetres || []).forEach(function (f) { const a = Math.max(A.X(f.debut), A.m.g), b = Math.min(A.X(f.fin), w - A.m.d); if (b > a) x.fillRect(a, A.m.h, b - a, h - A.m.h - A.m.b); });
    x.strokeStyle = 'rgba(91,214,138,.55)'; x.setLineDash([4, 3]); x.beginPath(); x.moveTo(A.m.g, A.Y(EME.elMin)); x.lineTo(w - A.m.d, A.Y(EME.elMin)); x.stroke(); x.setLineDash([]);
    emeLigne(x, A, s.map(function (p) { return [p[0], p[5]]; }), 'rgba(255,209,102,.55)', 1.2, [5, 3]);
    emeLigne(x, A, s.map(function (p) { return [p[0], p[1] / 360 * 110 - 20]; }), 'rgba(154,167,180,.55)', 1);
    emeLigne(x, A, s.map(function (p) { return [p[0], p[2]]; }), '#E8F0F7', 2);
    x.fillStyle = 'rgba(154,167,180,.85)'; x.textAlign = 'left'; x.fillText('azimut 0–360° en gris', A.m.g + 6, A.m.h + 10);
    emeMaintenant(x, A, now, h);
  }
  // 2. The sky: the track of the Moon (above the horizon), its position, the Sun's.
  c = g('eme-pol');
  if (c.clientWidth) {
    const r = toile(c), x = r[0], w = r[1], h = r[2], R = Math.min(w, h) / 2 - 16, cx = w / 2, cy = h / 2;
    x.strokeStyle = 'rgba(160,200,230,.18)'; x.fillStyle = 'rgba(154,167,180,.85)'; x.font = '10px system-ui'; x.textAlign = 'center'; x.lineWidth = 1;
    [0, 30, 60].forEach(function (el) { const rr = R * (90 - el) / 90; x.beginPath(); x.arc(cx, cy, rr, 0, 7); x.stroke(); if (el) x.fillText(el + '°', cx, cy - rr + 10); });
    for (let a = 0; a < 360; a += 45) { const rad = a * Math.PI / 180; x.beginPath(); x.moveTo(cx, cy); x.lineTo(cx + R * Math.sin(rad), cy - R * Math.cos(rad)); x.stroke(); }
    x.fillStyle = '#E8F0F7'; x.font = 'bold 11px system-ui'; [['N', 0], ['E', 90], ['S', 180], ['O', 270]].forEach(function (q) { const rad = q[1] * Math.PI / 180; x.fillText(q[0], cx + (R + 10) * Math.sin(rad), cy - (R + 10) * Math.cos(rad) + 4); });
    const P = function (az, el) { const rr = R * (90 - Math.max(el, -2)) / 90, rad = az * Math.PI / 180; return [cx + rr * Math.sin(rad), cy - rr * Math.cos(rad)]; };
    const pas = d.serie.filter(function (p) { return p[2] >= 0; });
    x.strokeStyle = 'rgba(232,240,247,.45)'; x.lineWidth = 1.5; x.beginPath(); let debut = true, prec = null;
    d.serie.forEach(function (p) { if (p[2] < 0) { debut = true; return; } const q = P(p[1], p[2]); if (debut || (prec && Math.abs(prec[1] - p[1]) > 90)) x.moveTo(q[0], q[1]); else x.lineTo(q[0], q[1]); debut = false; prec = p; }); x.stroke();
    const ahead = d.serie.filter(function (p) { return p[0] >= now && p[2] >= 0 && p[0] <= now + 12 * 3600000; });
    x.strokeStyle = '#5BD68A'; x.lineWidth = 3; x.beginPath(); ahead.forEach(function (p, i) { const q = P(p[1], p[2]); if (i) x.lineTo(q[0], q[1]); else x.moveTo(q[0], q[1]); }); x.stroke();
    const m = d.maintenant;
    if (m.soleilEl > -2) { const q = P(m.soleilAz, m.soleilEl); x.fillStyle = '#FFD166'; x.beginPath(); x.arc(q[0], q[1], 6, 0, 7); x.fill(); x.fillText('☀', q[0], q[1] - 9); }
    if (m.el > -2) { const q = P(m.az, m.el); x.fillStyle = '#E8F0F7'; x.strokeStyle = '#FFB454'; x.lineWidth = 2; x.beginPath(); x.arc(q[0], q[1], 7, 0, 7); x.fill(); x.stroke(); }
    x.fillStyle = 'rgba(154,167,180,.85)'; x.textAlign = 'left'; x.fillText('vert : les 12 prochaines heures', 6, h - 6);
  }
  // 3. Distance and path loss, 30 days.
  c = g('eme-dist');
  if (c.clientWidth) {
    const r = toile(c), x = r[0], w = r[1], h = r[2], s = d.mois, t0 = s[0][0], t1 = s[s.length - 1][0];
    const A = emeAxes(x, w, h, t0, t1, 350000, 410000, 5 * 86400000, emeJour, 10000, function (v) { return Math.round(v / 1000) + 'k'; });
    emeLigne(x, A, s.map(function (p) { return [p[0], p[1]]; }), '#E8F0F7', 2);
    (d.evenements || []).filter(function (e) { return e.genre === 'perigee' || e.genre === 'apogee'; }).forEach(function (e) {
      const px = A.X(e.t), py = A.Y(e.dist); x.fillStyle = e.genre === 'perigee' ? '#5BD68A' : '#FFB454'; x.beginPath(); x.arc(px, py, 4, 0, 7); x.fill();
      x.textAlign = 'center'; x.fillText((e.genre === 'perigee' ? 'P ' : 'A ') + emeJour(e.t), px, py + (e.genre === 'perigee' ? -8 : 13));
    });
    // The Moon's separation from the Sun (orange) and, below 1 GHz, from Sagittarius A* (violet), 0–180° on their own scale; a band along the bottom where it is under 10°.
    const S = function (v) { return A.m.h + (h - A.m.h - A.m.b) * (1 - v / 180); }, gal = +EME.bande < 1000;
    x.lineWidth = 1.2; x.setLineDash([4, 3]); x.strokeStyle = 'rgba(255,180,84,.85)'; x.beginPath(); s.forEach(function (p, i) { const px = A.X(p[0]), py = S(p[4]); if (i) x.lineTo(px, py); else x.moveTo(px, py); }); x.stroke();
    if (gal) { x.strokeStyle = 'rgba(199,146,255,.9)'; x.beginPath(); s.forEach(function (p, i) { const px = A.X(p[0]), py = S(p[5]); if (i) x.lineTo(px, py); else x.moveTo(px, py); }); x.stroke(); }
    x.setLineDash([]);
    for (let i = 0; i + 1 < s.length; i++) {
      const a = A.X(s[i][0]), b = A.X(s[i + 1][0]), yb = h - A.m.b;
      if (s[i][4] < 10) { x.fillStyle = 'rgba(255,180,84,.55)'; x.fillRect(a, yb - 5, Math.max(1, b - a), 5); }
      if (gal && s[i][5] < 10) { x.fillStyle = 'rgba(199,146,255,.6)'; x.fillRect(a, yb - 10, Math.max(1, b - a), 5); }
    }
    x.textAlign = 'right'; x.fillStyle = 'rgba(154,167,180,.85)'; x.fillText('dégradation : 0 dB au périgée, +2,4 dB à l’apogée', w - 8, A.m.h + 10);
    x.fillStyle = 'rgba(255,180,84,.95)'; x.fillText('orange : écart Lune–Soleil (0–180°, bande si < 10°)', w - 8, A.m.h + 23);
    if (gal) { x.fillStyle = 'rgba(199,146,255,.95)'; x.fillText('violet : écart Lune–Sgr A* (bande si < 10°)', w - 8, A.m.h + 36); }
    emeMaintenant(x, A, now, h);
  }
  // 4. Declination and the day's highest elevation, 30 days.
  c = g('eme-dec');
  if (c.clientWidth) {
    const r = toile(c), x = r[0], w = r[1], h = r[2], j = d.jours, t0 = j[0][0] === undefined ? j[0].t : j[0].t, t1 = j[j.length - 1].t + 86400000;
    const A = emeAxes(x, w, h, t0, t1, -30, 90, 5 * 86400000, emeJour, 30, function (v) { return v + '°'; });
    const bw = Math.max(2, (w - A.m.g - A.m.d) / j.length - 2);
    j.forEach(function (q) { const px = A.X(q.t), py = A.Y(Math.max(q.elMax, -30)), p0 = A.Y(-30); x.fillStyle = q.elMax >= EME.elMin ? 'rgba(91,214,138,.55)' : 'rgba(154,167,180,.3)'; x.fillRect(px + 1, py, bw, p0 - py); });
    emeLigne(x, A, j.map(function (q) { return [q.t + 43200000, q.dec]; }), '#6F8CFF', 2);
    x.textAlign = 'right'; x.fillStyle = 'rgba(154,167,180,.85)'; x.fillText('barres : élévation max du jour · bleu : déclinaison', w - 8, A.m.h + 10);
    emeMaintenant(x, A, now, h);
  }
  // 5. The echo's Doppler, 48 h.
  c = g('eme-dop');
  if (c.clientWidth) {
    const r = toile(c), x = r[0], w = r[1], h = r[2], s = d.serie, t0 = s[0][0], t1 = s[s.length - 1][0];
    const mx = Math.max.apply(null, s.map(function (p) { return Math.abs(p[3]); })), pas = mx > 4000 ? 2000 : mx > 1500 ? 1000 : mx > 600 ? 400 : mx > 250 ? 200 : 100, lim = Math.ceil(mx / pas) * pas || pas;
    const A = emeAxes(x, w, h, t0, t1, -lim, lim, 6 * 3600000, emeHeures, pas, function (v) { return v; });
    x.strokeStyle = 'rgba(232,240,247,.4)'; x.beginPath(); x.moveTo(A.m.g, A.Y(0)); x.lineTo(w - A.m.d, A.Y(0)); x.stroke();
    emeLigne(x, A, s.map(function (p) { return [p[0], p[3]]; }), '#3FE0C8', 2);
    x.textAlign = 'right'; x.fillStyle = 'rgba(154,167,180,.85)'; x.fillText('Hz, à ' + EME.bande + ' MHz (aller-retour)', w - 8, A.m.h + 10);
    emeMaintenant(x, A, now, h);
  }
}
// ---- the right column: tabs, the DX schedule, JT65 heard, JT65 sent (the server decides; the page asks and shows)
function emeOnglet(id) {
  document.querySelectorAll('.emep-ong button').forEach(function (b) { b.setAttribute('aria-selected', b.dataset.p === id ? 'true' : 'false'); g(b.dataset.p).hidden = b.dataset.p !== id; });
  try { localStorage.setItem('eme-onglet', id); } catch (x) {}
  EME.vu = 0; emeTic();
}
document.querySelectorAll('.emep-ong button').forEach(function (b) { b.onclick = function () { emeOnglet(b.dataset.p); }; });
try { const o = localStorage.getItem('eme-onglet'); if (o && g(o)) emeOnglet(o); } catch (x) {}
function emeOnglet0() { const b = document.querySelector('.emep-ong button[aria-selected=true]'); return b ? b.dataset.p : 'eme-p-fen'; }
function emeGeste(u) { return fetch(u, { method: 'POST', headers: { 'X-SatMe-Geste': 'clic' } }).then(function (r) { return r.json(); }).catch(function () { return null; }); }
// The DX schedule.
try { const d = localStorage.getItem('eme-dx'); if (d) g('eme-dx').value = d; } catch (x) {}
function emeDx() { const v = g('eme-dx').value.trim().toUpperCase(); try { localStorage.setItem('eme-dx', v); } catch (x) {} EME.vu = 0; emeTic(); }
function emeRendDx() {
  const d = EME.d; if (!d || !d.present) return;
  const x = d.dx;
  if (!x) { txt('eme-dx-etat', 'Un locator de 4 ou 6 caractères : la fenêtre commune, la Lune chez lui, le décalage de polarisation.'); g('eme-dx-fen').innerHTML = ''; return; }
  const vir = function (v, n) { return v.toFixed(n).replace('.', ','); };
  txt('eme-dx-etat', x.loc + ' : la Lune en az ' + x.az.toFixed(0) + '° el ' + x.el.toFixed(0) + '° · décalage de polarisation ' + x.decalage.toFixed(0) + '° (perte ' + x.perte.toFixed(1) + ' dB si les deux restent fixes) · libration : moi ' + vir(d.maintenant.lib, 2) + ' ″/s, lui ' + vir(x.libDx, 2) + ' ″/s, relative ' + vir(x.relLib, 2) + ' µrad/s · largeur Doppler à ' + EME.bande + ' MHz : moi ' + vir(d.maintenant.largeur, 1) + ' Hz, lui ' + vir(x.largeurDx, 1) + ' Hz, de lui à moi ' + vir(x.largeurPaire, 1) + ' Hz');
  g('eme-dx-fen').innerHTML = x.communes.length ? '<table><thead><tr><th>Jour</th><th>Début</th><th>Fin</th><th>Moi</th><th>Lui</th><th>Pol.</th></tr></thead><tbody>' + x.communes.map(function (w) {
    return '<tr' + (w.debut <= d.t && w.fin >= d.t ? ' class="en-cours"' : '') + '><td>' + emeJour(w.debut) + '</td><td>' + emeHeure(w.debut) + '</td><td>' + emeHeure(w.fin) + '</td><td>' + w.elMoi.toFixed(0) + '°</td><td>' + w.elDx.toFixed(0) + '°</td><td' + (w.perte > 3 ? ' class="mal"' : '') + '>' + w.decalage.toFixed(0) + '°</td></tr>';
  }).join('') + '</tbody></table>' : '<div class="petit">Pas de fenêtre commune au-dessus de ' + EME.elMin + '° en 7 jours.</div>';
  emeDessineSked(x);
}
// The common window's curves (the one open now, else the next): Dpol (blue), relative libration (red) and the pair's Doppler spread (green), each on its own scale.
function emeDessineSked(x) {
  const c = g('eme-dx-sked'); if (!c) return;
  const d = EME.d, w = x && x.communes ? (x.communes.find(function (q) { return q.debut <= d.t && q.fin >= d.t; }) || x.communes[0]) : null;
  if (!w || !w.courbe || w.courbe.length < 2) { c.style.display = 'none'; txt('eme-dx-sked-l', ''); return; }
  c.style.display = 'block'; if (!c.clientWidth) return;
  const r = toile(c), ctx = r[0], cw = r[1], ch = r[2], s = w.courbe, t0 = s[0][0], t1 = s[s.length - 1][0];
  const A = emeAxes(ctx, cw, ch, t0, t1, 0, 1, Math.max(3600000, Math.round((t1 - t0) / 6 / 3600000) * 3600000), emeHeure, 1, function () { return ''; });
  const serie = function (k, coul) {
    const v = s.map(function (p) { return p[k]; }), lo = Math.min.apply(null, v), hi = Math.max.apply(null, v), pas = hi - lo || 1;
    emeLigne(ctx, A, s.map(function (p) { return [p[0], (p[k] - lo) / pas]; }), coul, 2);
    return lo.toFixed(k === 3 ? 1 : k === 2 ? 2 : 0).replace('.', ',') + ' → ' + hi.toFixed(k === 3 ? 1 : k === 2 ? 2 : 0).replace('.', ',');
  };
  const a1 = serie(1, '#6F8CFF'), a2 = serie(2, '#FF6B6B'), a3 = serie(3, '#5BD68A');
  if (d.t >= t0 && d.t <= t1) emeMaintenant(ctx, A, d.t, ch);
  g('eme-dx-sked-l').innerHTML = emeJour(w.debut) + ' ' + emeHeure(w.debut) + ' – ' + emeHeure(w.fin) + ' · <span style="color:#6F8CFF">Dpol ' + a1 + ' °</span> · <span style="color:#FF6B6B">Rel LR ' + a2 + ' µrad/s</span> · <span style="color:#5BD68A">DX Width ' + a3 + ' Hz</span>';
}
// JT65 heard.
async function emeJtTic() {
  if (!emeOuvert() || emeOnglet0() !== 'eme-p-jt') return;
  let j = null; try { j = await (await fetch('api/eme/jt65')).json(); } catch (x) { return; }
  if (!j || j.absent) return;
  EME.jt = j;
  g('eme-jt-on').checked = !!j.actif; if (document.activeElement !== g('eme-jt-m')) g('eme-jt-m').value = String(j.sousMode);
  txt('eme-jt-etat', (j.actif ? 'à l’écoute · niveau ' + Math.round(j.niveau * 100) + ' %' : 'coupé') + (j.horloge != null ? ' · horloge du PC ' + (j.horloge > 0 ? '+' : '') + j.horloge + ' s d’après les stations' : '') + (j.dureeDecodeMs ? ' · décodage ' + (j.dureeDecodeMs / 1000).toFixed(1) + ' s' : '') + (j.erreur ? ' · ' + j.erreur : ''));
  const moi = (EME.tx && EME.tx.moi) || '';
  g('eme-jt-liste').innerHTML = j.entendus.map(function (e) {
    const mots = esc(e.texte).split(' ').map(function (w) { return /^[A-Z0-9]{1,3}[0-9][A-Z]{1,3}$/.test(w) && w !== moi ? '<b onclick="emeTxDx(\'' + w + '\')">' + w + '</b>' : w; }).join(' ');
    const marques = (e.deja ? ' <span title="déjà contacté en EME" style="color:var(--texte-3)">✓</span>' : '') + (e.nouveauPays ? ' <span title="nouveau pays : ' + esc(e.pays) + '" style="color:var(--warn)">★</span>' : '') + (e.nouveauCarre ? ' <span title="nouveau locator" style="color:var(--info)">◆</span>' : '') + (e.moyenne > 1 ? ' <span class="petit" title="lu en additionnant ' + e.moyenne + ' minutes">×' + e.moyenne + '</span>' : '');
    return '<div class="emep-jt' + (/^CQ /.test(e.texte) ? ' cq' : '') + (moi && e.texte.indexOf(moi) >= 0 ? ' moi' : '') + '"><span>' + emeHeure(e.t) + '</span><span class="db">' + e.snr + '</span><span class="tx">' + mots + marques + '</span><span class="petit">' + e.dt + 's ' + (e.df > 0 ? '+' : '') + e.df + '</span></div>';
  }).join('') || '<div class="petit">Rien d’entendu pour l’instant.</div>';
}
function emeJtRegle(q) { emeGeste('api/eme/jt65?' + q).then(function () { emeJtTic(); }); }
function emeTxDx(c) { g('eme-tx-dx').value = c; g('eme-dx').value = EME.d && EME.d.dx ? g('eme-dx').value : g('eme-dx').value; emeTxApercu(); }
// JT65 sent.
let emeMsg = 'cq';
document.querySelectorAll('#eme-tx-msg button').forEach(function (b) { b.onclick = function () { emeMsg = b.dataset.m; emeTxApercu(); }; });
function emeTxTexte() {
  const t = EME.tx; if (!t) return '';
  const dx = g('eme-tx-dx').value.trim().toUpperCase(), lib = g('eme-tx-libre').value.trim().toUpperCase();
  if (lib) return lib;
  if (emeMsg === 'cq') return 'CQ ' + t.moi + ' ' + t.carre;
  if (emeMsg === 'reponse') return dx + ' ' + t.moi + ' ' + t.carre;
  if (emeMsg === 'ooo') return dx + ' ' + t.moi + ' ' + t.carre + ' OOO';
  return emeMsg.toUpperCase() + ' (message court)';
}
function emeTxApercu() {
  document.querySelectorAll('#eme-tx-msg button').forEach(function (b) { b.classList.toggle('actif', !g('eme-tx-libre').value.trim() && b.dataset.m === emeMsg); });
  txt('eme-tx-apercu', 'Message : ' + emeTxTexte());
}
async function emeTxTic() {
  if (!emeOuvert()) return;
  let j = null; try { j = await (await fetch('api/eme/tx')).json(); } catch (x) { return; }
  if (!j) return; EME.tx = j; emeTxRend();
}
function emeTxRend() {
  const t = EME.tx; if (!t || t.absent) return;
  const e = t.etat, p = g('eme-tx-etat');
  p.className = 'emep-tx-etat ' + (e === 'emission' ? 'emission' : e === 'armee' || e === 'attente' ? 'armee' : '');
  p.textContent = e === 'emission' ? 'EN ÉMISSION' + (t.simulation ? ' · simulée' : '') : e === 'attente' ? 'EN ATTENTE DE LA PÉRIODE' : e === 'armee' ? 'PRÊTE' : 'INDICATIF MANQUANT';
  txt('eme-tx-voie', t.simulation ? 'simulation' : 'poste');
  txt('eme-tx-info', e === 'desarmee' ? 'Indicatif manquant (Réglages › Station) : rien ne part.' : 'Prêt pour ' + t.indicatif + (t.pourquoiPas ? ' · refus : ' + t.pourquoiPas : ''));
  if (document.activeElement !== g('eme-tx-niv')) g('eme-tx-niv').value = t.niveau; txt('eme-tx-nivv', t.niveau + ' dB');
  if (document.activeElement !== g('eme-tx-df')) g('eme-tx-df').value = t.df;
  if (document.activeElement !== g('eme-tx-m')) g('eme-tx-m').value = String(t.sousMode);
  g('eme-tx-sim').checked = !!t.simulation; g('eme-tx-don').checked = !!t.donnees;
  const pr = t.prochain;
  txt('eme-tx-prochain', pr ? '⏱ « ' + pr.texte + ' » dans ' + pr.dansS + ' s (' + (pr.paire ? '1re' : '2e') + ' période) · reste ' + t.restantes + ' envoi(s)' : (t.raison ? t.raison : ''));
  const ec = t.enCours, bar = g('eme-tx-barre'); bar.hidden = !ec;
  if (ec) g('eme-tx-bar').style.width = Math.min(100, 100 * ec.ecouleMs / ec.dureeMs) + '%';
  const so = t.son || {}; txt('eme-tx-son', ec && !ec.simule ? (so.creteDb != null ? '🔊 vers le poste : ' + (so.carte || '?') + ' · modulation ' + so.creteDb + ' dB' : '⚠ aucun son vers le poste') : '');
  g('eme-tx-hist').innerHTML = (t.historique || []).slice().reverse().map(function (h) { return '<div class="emep-evt"><span>' + emeHeure(h.t) + '</span><span style="flex:1;color:var(--texte)">' + esc(h.texte) + (h.simule ? ' <span class="petit">(sim.)</span>' : '') + '</span></div>'; }).join('');
  if (!g('eme-tx-apercu').textContent) emeTxApercu();
}
// STOP: the EME's own halt, then the whole station's (Échap does the same): nothing stays keyed or waiting.
async function emeTxStop() { await fetch('api/eme/tx?action=stop', { method: 'POST' }).catch(function () { return null; }); if (typeof arretEmissions === 'function') arretEmissions(); emeTxTic(); }
async function emeTxEnvoie() {
  const per = document.querySelector('input[name=eme-per]:checked'), fois = g('eme-tx-fois').value, lib = g('eme-tx-libre').value.trim();
  const t = emeTxTexte();
  if (!confirm('Émettre en JT65 :\n\n' + t + '\n\n' + (per && per.value === '1' ? '1re période (minutes paires)' : '2e période (minutes impaires)') + ', ' + fois + ' fois, toutes les deux minutes.\n' + (EME.tx && EME.tx.simulation ? '(simulation : rien ne part au poste)' : 'LE POSTE VA ÉMETTRE.'))) return;
  const j = await emeGeste('api/eme/tx?action=envoie&type=' + (lib ? 'libre' : emeMsg) + '&dx=' + enc(g('eme-tx-dx').value) + '&texte=' + enc(lib) + '&paire=' + (per ? per.value : '1') + '&fois=' + fois);
  txt('eme-tx-prochain', j && j.ok === false ? (j.erreur || '') : '');
  if (j && j.tx) { EME.tx = j.tx; emeTxRend(); }
}
async function emeTxRegle(q) { const j = await emeGeste('api/eme/tx?action=reglage&' + q); if (j && j.ok) { EME.tx = j; emeTxRend(); } }
async function emeTxSim(sim) {
  if (!sim && !(await msgDemande('Quitter la simulation : le poste émettra vraiment (PTT et son par le poste). Continuer ?'))) { g('eme-tx-sim').checked = true; return; }
  const j = await emeGeste('api/eme/tx?action=reglage&simulation=' + (sim ? 1 : 0)); if (j && j.ok === false) txt('eme-tx-prochain', j.erreur || ''); emeTxTic();
}
document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && EME.tx && (EME.tx.etat === 'emission' || EME.tx.etat === 'attente')) emeTxStop(); });
// Echo and Doppler.
async function emeEdTic() {
  if (!emeOuvert() || emeOnglet0() !== 'eme-p-ed') return;
  let dp = null, ec = null;
  try { dp = await (await fetch('api/eme/doppler')).json(); ec = await (await fetch('api/eme/echo')).json(); } catch (x) { return; }
  EME.dp = dp; EME.ec = ec; emeEdRend();
}
function emeEdRend() {
  const dp = EME.dp, ec = EME.ec;
  if (dp && !dp.absent) {
    if (document.activeElement !== g('eme-dp-mode')) g('eme-dp-mode').value = dp.mode;
    if (document.activeElement !== g('eme-dp-nom')) g('eme-dp-nom').value = (dp.nominalHz / 1e6).toFixed(6).replace(/0+$/, '').replace(/\.$/, '');
    g('eme-dp-marche').textContent = dp.actif ? 'Arrêter (retour à la fréquence nominale)' : 'Suivre la Lune sur le poste'; g('eme-dp-marche').className = dp.actif ? 'rouge' : 'primaire';
    txt('eme-dp-etat', dp.actif ? '● suivi actif' + (dp.etatPoste ? ' · ' + dp.etatPoste : '') : (dp.raison || ''));
    txt('eme-dp-cibles', 'Doppler de l’écho ' + (dp.dopplerMoi > 0 ? '+' : '') + dp.dopplerMoi + ' Hz' + (dp.dopplerDx != null ? ' · chez le DX ' + (dp.dopplerDx > 0 ? '+' : '') + dp.dopplerDx + ' Hz' : '') +
      (dp.actif && dp.rxHz ? ' · réception ' + (dp.rxHz / 1e6).toFixed(6) + ' MHz · émission ' + (dp.txHz / 1e6).toFixed(6) + ' MHz' : '') + (dp.appliquee ? ' · écrit : ' + (dp.appliquee.rx / 1e6).toFixed(6) + ' / ' + (dp.appliquee.tx / 1e6).toFixed(6) : ''));
  }
  if (ec && !ec.absent) {
    if (document.activeElement !== g('eme-ec-ton')) g('eme-ec-ton').value = ec.ton;
    const m = ec.moyenne;
    g('eme-ec-snr').textContent = m && m.ok ? m.snr.toFixed(1) + ' dB' : (ec.cyclesMoyenne ? 'pas d’écho' : '–');
    txt('eme-ec-det', m && m.ok ? 'décalage ' + (m.df > 0 ? '+' : '') + m.df.toFixed(1) + ' Hz · largeur ' + m.largeur.toFixed(1) + ' Hz · délai ' + m.delai.toFixed(2) + ' s · ' + ec.cyclesMoyenne + ' cycles' : (ec.cyclesMoyenne + ' cycle(s) · délai attendu ' + ec.delaiAttendu + ' s'));
    emeEcDessine(ec);
    g('eme-ec-cycles').innerHTML = '<table><thead><tr><th>Heure</th><th>S/N</th><th>Décal.</th><th>Larg.</th><th>Délai</th></tr></thead><tbody>' + (ec.cycles || []).map(function (c) {
      return '<tr' + (c.ok ? ' class="en-cours"' : '') + '><td>' + emeHeure(c.t) + ':' + ('0' + new Date(c.t).getSeconds()).slice(-2) + '</td><td>' + (c.ok ? c.snr.toFixed(1) : '–') + '</td><td>' + (c.ok ? c.df.toFixed(1) : '–') + '</td><td>' + (c.ok ? c.largeur.toFixed(1) : '–') + '</td><td>' + (c.ok ? c.delai.toFixed(2) : '–') + '</td></tr>'; }).join('') + '</tbody></table>';
  }
  const t = EME.tx;
  txt('eme-ec-etat', t && t.type === 'echo' && (t.etat === 'attente' || t.etat === 'emission') ? '⏱ écho en cours : ' + (t.prochain ? 'prochain ton dans ' + t.prochain.dansS + ' s · ' : '') + 'reste ' + t.restantes + ' cycle(s)' + (t.simulation ? ' · simulation' : '') : (t && t.etat === 'desarmee' ? 'Indicatif manquant (Réglages › Station).' : ''));
}
function emeEcDessine(ec) {
  let c = g('eme-ec-spec');
  if (c.clientWidth) {
    const r = toile(c), x = r[0], w = r[1], h = r[2], s = ec.spectre || [];
    x.fillStyle = 'rgba(14,23,32,.6)'; x.fillRect(0, 0, w, h);
    x.strokeStyle = 'rgba(160,200,230,.2)'; x.beginPath(); x.moveTo(w / 2 + .5, 0); x.lineTo(w / 2 + .5, h); x.stroke();
    if (s.length) {
      const mx = Math.max.apply(null, s.concat([4]));
      x.strokeStyle = '#3FE0C8'; x.lineWidth = 1.5; x.beginPath();
      s.forEach(function (v, i) { const px = i / (s.length - 1) * w, py = h - 6 - (h - 12) * Math.log(1 + v) / Math.log(1 + mx); if (i) x.lineTo(px, py); else x.moveTo(px, py); }); x.stroke();
    }
    x.fillStyle = 'rgba(154,167,180,.85)'; x.font = '10px system-ui'; x.fillText('spectre moyen autour du ton (±100 Hz)', 4, 10);
  }
  c = g('eme-ec-env');
  if (c.clientWidth) {
    const r = toile(c), x = r[0], w = r[1], h = r[2], e = ec.enveloppe || [];
    x.fillStyle = 'rgba(14,23,32,.6)'; x.fillRect(0, 0, w, h);
    if (e.length) {
      const mx = Math.max.apply(null, e) || 1;
      x.strokeStyle = '#FFB454'; x.lineWidth = 1.5; x.beginPath();
      e.forEach(function (v, i) { const px = i / (e.length - 1) * w, py = h - 4 - (h - 10) * v / mx; if (i) x.lineTo(px, py); else x.moveTo(px, py); }); x.stroke();
    }
    x.fillStyle = 'rgba(154,167,180,.85)'; x.font = '10px system-ui'; x.fillText('l’écho dans le temps : 0 à 6 s après le début du ton', 4, 10);
  }
}
function emeDpRegle(q) { emeGeste('api/eme/doppler?' + q + '&dx=' + enc(g('eme-dx').value.trim())).then(function (j) { if (j) { EME.dp = j; emeEdRend(); } }); }
async function emeDpMarche() {
  const on = !(EME.dp && EME.dp.actif);
  if (on && !(await msgDemande('Mettre le poste en split (hors mode satellite) et y écrire les fréquences qui suivent la Lune ?\n\nJamais pendant qu’il émet. L’arrêt remet la fréquence nominale.'))) return;
  const j = await emeGeste('api/eme/doppler?actif=' + (on ? 1 : 0) + '&dx=' + enc(g('eme-dx').value.trim()));
  if (j) { EME.dp = j; emeEdRend(); if (j.ok === false) txt('eme-dp-etat', j.erreur || ''); }
}
function emeEcRegle(q) { emeGeste('api/eme/echo?' + q).then(function () { emeEdTic(); }); }
async function emeEcEnvoie() {
  const n = g('eme-ec-fois').value;
  if (!confirm('Émettre le test d’écho : un ton de 2,3 s toutes les 6 s, ' + n + ' fois.\n' + (EME.tx && EME.tx.simulation ? '(simulation : rien ne part au poste)' : 'LE POSTE VA ÉMETTRE.'))) return;
  const j = await emeGeste('api/eme/tx?action=envoie&type=echo&fois=' + n + '&paire=1');
  if (j && j.ok === false) txt('eme-ec-etat', j.erreur || ''); else if (j && j.tx) { EME.tx = j.tx; }
  emeEdTic();
}
// The rotor on the Moon (the card's own route: a click points it and follows it).
async function emeRotor() {
  const suit = EME.ro && EME.ro.suit && EME.ro.astre === 'lune';
  const j = await emeGeste('api/rotor/astre?' + (suit ? 'arreter=1' : 'quoi=lune&suivre=1'));
  txt('eme-rotor', j && j.message ? j.message : (j && j.erreur) || '');
  EME.vu = 0; emeTic();
}
// An EME contact noted into the log.
async function emeQso() {
  const c = g('eme-q-c').value.trim() || g('eme-tx-dx').value.trim();
  if (!c) { txt('eme-q-etat', 'L’indicatif du correspondant ?'); return; }
  const j = await emeGeste('api/eme/qso?c=' + enc(c) + '&l=' + enc(g('eme-q-l').value || g('eme-dx').value) + '&rs=' + enc(g('eme-q-rs').value) + '&rr=' + enc(g('eme-q-rr').value) + '&n=' + enc('JT65 ' + EME.bande + ' MHz ' + g('eme-q-n').value));
  txt('eme-q-etat', j && j.ok ? c.toUpperCase() + ' noté au carnet (EME)' : msgRaison(j));
  if (j && j.ok) { g('eme-q-c').value = ''; g('eme-q-l').value = ''; g('eme-q-n').value = ''; }
}
// The link budget.
try { const l = JSON.parse(localStorage.getItem('eme-liaison') || '{}'); [['p', 'eme-l-p'], ['gt', 'eme-l-gt'], ['gr', 'eme-l-gr'], ['t', 'eme-l-t'], ['pe', 'eme-l-pe']].forEach(function (k) { if (l[k[0]] != null) g(k[1]).value = l[k[0]]; }); } catch (x) {}
async function emeLiaison() {
  const v = function (id) { return g(id).value.replace(',', '.'); };
  try { localStorage.setItem('eme-liaison', JSON.stringify({ p: v('eme-l-p'), gt: v('eme-l-gt'), gr: v('eme-l-gr'), t: v('eme-l-t'), pe: v('eme-l-pe') })); } catch (x) {}
  const dist = EME.d && EME.d.present ? EME.d.maintenant.dist : 384400;
  let j = null; try { j = await (await fetch('api/eme/liaison?bande=' + EME.bande + '&p=' + v('eme-l-p') + '&gt=' + v('eme-l-gt') + '&gr=' + v('eme-l-gr') + '&tsys=' + v('eme-l-t') + '&pertes=' + v('eme-l-pe') + '&dist=' + dist)).json(); } catch (x) { return; }
  if (!j) return;
  const mes = EME.ec && EME.ec.moyenne && EME.ec.moyenne.ok ? EME.ec.moyenne.snr : null;
  txt('eme-l-res', 'Écho attendu : ' + j.snrDb + ' dB dans 2500 Hz (écho ' + j.echoDbm + ' dBm, bruit ' + j.bruitDbm + ' dBm) · ' + (j.lisible ? 'JT65 lisible, marge ' + j.margeJt65Db + ' dB' : 'sous le seuil du JT65 (−25 dB) de ' + (-j.margeJt65Db).toFixed(1) + ' dB') +
    (mes != null ? ' · mesuré : ' + mes + ' dB (écart ' + (mes - j.snrDb).toFixed(1) + ' dB : pertes, pointage, polarisation, libration)' : ''));
}
// The alerts: a window that opens, a station that calls, a new country; a toast of the page and, if wished, a beep.
let emeAl = { on: false, son: false, fen: 0, vus: {} };
try { const a = JSON.parse(localStorage.getItem('eme-alertes') || '{}'); emeAl.on = !!a.on; emeAl.son = !!a.son; g('eme-alertes').checked = emeAl.on; g('eme-alertes-son').checked = emeAl.son; } catch (x) {}
function emeAlertesRegle() { emeAl.on = g('eme-alertes').checked; emeAl.son = g('eme-alertes-son').checked; try { localStorage.setItem('eme-alertes', JSON.stringify({ on: emeAl.on, son: emeAl.son })); } catch (x) {} }
function emeAlerte(texte) {
  if (!emeAl.on) return;
  try { annonce('🌙 EME : ' + texte, false); } catch (x) {}
  if (emeAl.son) { try { const AC = window.AudioContext || window.webkitAudioContext, c = EME.ctx || (EME.ctx = new AC()), o = c.createOscillator(), gn = c.createGain(); o.frequency.value = 880; gn.gain.value = 0.08; o.connect(gn); gn.connect(c.destination); o.start(); o.stop(c.currentTime + 0.25); } catch (x) {} }
}
function emeAlertesTic() {
  const d = EME.d;
  if (d && d.present && d.fenetres && d.fenetres.length) {
    const f = d.fenetres.find(function (w) { return w.debut <= d.t && w.fin >= d.t; });
    if (f && emeAl.fen !== f.debut) { if (emeAl.fen !== 0) emeAlerte('la Lune est au-dessus de ' + EME.elMin + '° jusqu’à ' + emeHeure(f.fin) + ' (pic ' + f.elMax.toFixed(0) + '°)'); emeAl.fen = f.debut; }
  }
  // The Sun or (below 1 GHz) Sagittarius A* getting within 10° of the Moon while it is up: a noisy hour, said once as it begins.
  if (d && d.present && d.maintenant) {
    const m = d.maintenant, etat = m.leve ? (m.sep < 10 ? 's' : '') + (+EME.bande < 1000 && m.sepSgr < 10 ? 'g' : '') : '';
    if (emeAl.bruit !== undefined && etat && etat !== emeAl.bruit) emeAlerte(etat.indexOf('s') >= 0 && emeAl.bruit.indexOf('s') < 0 ? 'le Soleil est à moins de 10° de la Lune : bruit solaire' : 'Sgr A* est à moins de 10° de la Lune : bruit galactique');
    emeAl.bruit = etat;
  }
  const j = EME.jt;
  if (j && j.entendus) j.entendus.forEach(function (e) {
    const k = e.t + e.texte; if (emeAl.vus[k]) return; emeAl.vus[k] = 1;
    if (emeAl.premier === undefined) return;
    const moi = (EME.tx && EME.tx.moi) || '';
    if (moi && e.texte.indexOf(moi) >= 0) emeAlerte('on t’appelle : ' + e.texte + ' (' + e.snr + ' dB)');
    else if (e.nouveauPays) emeAlerte('nouveau pays ' + e.pays + ' : ' + e.texte);
  });
  if (j && emeAl.premier === undefined) emeAl.premier = 1;
}
// ---- the planner: 14, 30 or 90 days, a mark per day and the best windows (api/eme/plan; a calculation, nothing moves)
const EMEPL = { j: 30, d: null, cle: '', jour: null, enCours: false };
try { const j = +localStorage.getItem('eme-pl-jours'); if ([14, 30, 90].indexOf(j) >= 0) EMEPL.j = j; } catch (x) {}
document.querySelectorAll('#eme-pl-j button').forEach(function (b) { b.onclick = function () { EMEPL.j = +b.dataset.j; EMEPL.jour = null; try { localStorage.setItem('eme-pl-jours', String(EMEPL.j)); } catch (x) {} emePlCharge(); }; });
function emePlOuvre() { g('eme-pl-dx').value = g('eme-dx').value.trim().toUpperCase(); EMEPL.jour = null; g('eme-pl').showModal(); emePlCharge(); }
function emePlDx() { const v = g('eme-pl-dx').value.trim().toUpperCase(); g('eme-dx').value = v; emeDx(); if (v) document.querySelector('input[name=eme-pl-q][value=dx]').checked = true; emePlCharge(); }
function emePlCouleur(s) { return 'hsl(' + Math.round(s * 1.25) + ' 55% 38%)'; }
async function emePlCharge() {
  document.querySelectorAll('#eme-pl-j button').forEach(function (b) { b.setAttribute('aria-selected', +b.dataset.j === EMEPL.j ? 'true' : 'false'); });
  const dx = g('eme-pl-dx').value.trim().toUpperCase(), commun = document.querySelector('input[name=eme-pl-q]:checked').value === 'dx';
  let li = {}; try { li = JSON.parse(localStorage.getItem('eme-liaison') || '{}') || {}; } catch (x) {}
  const q = 'api/eme/plan?jours=' + EMEPL.j + '&bande=' + EME.bande + '&elmin=' + EME.elMin + '&dx=' + (commun ? enc(dx) : '') +
    (li.p ? '&p=' + enc(li.p) + '&gt=' + enc(li.gt || '') + '&gr=' + enc(li.gr || '') + '&tsys=' + enc(li.t || '') + '&pertes=' + enc(li.pe || '') : '');
  if (commun && dx.length < 4) { txt('eme-pl-etat', 'Un locator de 4 ou 6 caractères pour le calcul en commun.'); return; }
  // The same question within ten minutes: the answer already here.
  const cle = q + '|' + Math.floor(Date.now() / 600000);
  if (cle === EMEPL.cle && EMEPL.d) { emePlRend(); return; }
  if (EMEPL.enCours) return;
  EMEPL.enCours = true; txt('eme-pl-etat', 'calcul…');
  let j = null; try { j = await (await fetch(q)).json(); } catch (x) {}
  EMEPL.enCours = false;
  if (!j || !j.ok) { txt('eme-pl-etat', 'calcul impossible'); return; }
  if (!j.present) { txt('eme-pl-etat', j.raison || ''); return; }
  EMEPL.d = j; EMEPL.cle = cle; emePlRend();
}
function emePlRend() {
  const d = EMEPL.d; if (!d) return;
  txt('eme-pl-etat', (d.dxInvalide ? 'locator DX illisible · ' : '') + (d.commun ? 'en commun avec ' + d.dx : 'pour moi seul') + ' · ' + d.bande + ' MHz · au-dessus de ' + d.elMin + '° · ' + d.jours + ' jours');
  // The heat map: a week a row, Monday first.
  const pj = d.parJour, debut = (new Date(pj[0].t).getDay() + 6) % 7, marque = { perigee: '↓', pleine: '○', nouvelle: '●' };
  let h = ['lu', 'ma', 'me', 'je', 've', 'sa', 'di'].map(function (n) { return '<span class="js">' + n + '</span>'; }).join('');
  for (let i = 0; i < debut; i++) h += '<span></span>';
  h += pj.map(function (q) {
    const m = q.ev.map(function (e) { return marque[e] || ''; }).join('');
    const titre = emeJour(q.t) + ' : ' + (q.nb ? 'note ' + q.score + '/100, ' + q.nb + ' fenêtre(s)' : 'aucune fenêtre') + (q.ev.length ? ' · ' + q.ev.map(function (e) { return (EME_PHASES[e] || e).replace(/^\S+ /, ''); }).join(', ') : '');
    return '<button type="button" class="' + (q.nb ? '' : 'vide') + '" style="' + (q.nb ? 'background:' + emePlCouleur(q.score) : '') + '" aria-pressed="' + (EMEPL.jour === q.t) + '" title="' + titre + '" onclick="emePlJour(' + q.t + ')">' +
      new Date(q.t).getDate() + (m ? ' ' + m : '') + '<small>' + (q.nb ? q.score : '–') + '</small></button>';
  }).join('');
  g('eme-pl-grille').innerHTML = h;
  // The ranked windows (a day's only when one is picked).
  const j0 = EMEPL.jour, j1 = j0 == null ? 0 : (pj.find(function (q) { return q.t > j0; }) || { t: j0 + 86400000 }).t;
  const l = d.fenetres.filter(function (w) { return j0 == null || (w.fin > j0 && w.debut < j1); });
  const gal = +d.bande < 1000, vir = function (v, n) { return v.toFixed(n).replace('.', ','); }, maint = Date.now();
  g('eme-pl-liste').innerHTML = l.length ? '<table><thead><tr><th>#</th><th>Jour</th><th>Début</th><th>Fin</th><th>Durée</th><th>' + (d.commun ? 'Moi / lui' : 'Pic') + '</th><th>Dégr.</th><th>☀</th>' + (gal ? '<th>Sgr A*</th>' : '') +
    '<th>Larg.</th>' + (d.commun ? '<th>Pol.</th>' : '') + (l[0].snr != null ? '<th title="Écho attendu de ta station (bilan de liaison de l’onglet Écho · Doppler), dans 2500 Hz">Écho</th>' : '') + '<th>Note</th><th></th></tr></thead><tbody>' + l.map(function (w, i) {
      const p = w.parts;
      const pourquoi = 'hauteur ' + Math.round(p.elevation * 100) + ' · dégradation ' + Math.round(p.degradation * 100) + ' · ciel ' + Math.round(p.ciel * 100) + ' · Doppler ' + Math.round(p.doppler * 100) + ' · durée ' + Math.round(p.duree * 100) + (p.polarisation != null ? ' · polarisation ' + Math.round(p.polarisation * 100) : '') + ' (sur 100)';
      const ics = 'api/eme/sked.ics?debut=' + w.debut + '&fin=' + w.fin + '&bande=' + d.bande + (d.commun ? '&dx=' + enc(d.dx) : '');
      return '<tr' + (w.debut <= maint && w.fin >= maint ? ' class="en-cours"' : '') + '><td>' + (i + 1) + '</td><td>' + emeJour(w.debut) + '</td><td>' + emeHeure(w.debut) + '</td><td>' + emeHeure(w.fin) + '</td><td>' + duree(w.fin - w.debut) + '</td><td>' +
        (d.commun ? w.elMoi.toFixed(0) + '° / ' + w.elDx.toFixed(0) + '°' : w.elMoi.toFixed(0) + '°') + '</td><td>' + vir(w.degrade, 1) + '</td><td' + (w.sep < 10 ? ' class="mal"' : '') + '>' + w.sep.toFixed(0) + '°</td>' +
        (gal ? '<td' + (w.sepSgr < 10 ? ' class="mal"' : '') + '>' + w.sepSgr.toFixed(0) + '°</td>' : '') + '<td>' + vir(w.largeur, w.largeur < 10 ? 1 : 0) + ' Hz</td>' +
        (d.commun ? '<td' + (w.perte > 3 ? ' class="mal"' : '') + ' title="Décalage de polarisation (perte si les deux restent fixes)">' + w.decalage.toFixed(0) + '° · ' + vir(w.perte, 1) + ' dB</td>' : '') +
        (w.snr != null ? '<td>' + vir(w.snr, 1) + ' dB</td>' : '') +
        '<td><span class="note" style="background:' + emePlCouleur(w.score) + '" title="' + pourquoi + '">' + w.score + '</span></td><td><a href="' + ics + '" download title="Ce sked dans un fichier d’agenda (.ics)">⤓ .ics</a></td></tr>';
    }).join('') + '</tbody></table>' : '<div class="petit">' + (d.commun ? 'Pas de fenêtre commune' : 'Pas de fenêtre') + ' au-dessus de ' + d.elMin + '°' + (j0 == null ? '' : ' ce jour-là') + '.</div>';
}
function emePlJour(t) { EMEPL.jour = EMEPL.jour === t ? null : t; emePlRend(); }
setInterval(emeAlertesTic, 3000);
setInterval(emeEdTic, 1500);
setInterval(emeJtTic, 3000); setInterval(emeTxTic, 1000);
setInterval(emeTic, 2000);
if (window.ResizeObserver) new ResizeObserver(function () { if (emeOuvert()) emeDessine(); }).observe(g('v-eme'));
"""
}
