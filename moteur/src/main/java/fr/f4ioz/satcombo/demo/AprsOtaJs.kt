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
 * The APRS tab's « APRS OTA » card ([fr.f4ioz.satcombo.domain.AprsOta], `/api/aprs/ota`): the guided game with aprsota.org's bot —
 * PING (is my path to the bot good, and is it radio?), CQ (who is on the air), CHASE one of them with the position report the bot awaits
 * within five minutes, the QSL that completes the contact and « Noter au carnet »; and the host's side (HOST, the beacon, STAY, TIME,
 * CHASERS, QSL, BLAST, DONE).
 *
 * It sends nothing by itself: every button is **one frame through the way the operator chose** (the KISS radio, or the IC-9700 through the
 * satellite's digipeater), after a confirmation, with that way's own guards (session armed, a click of this PC's page, 20 s between frames,
 * the frequency window). The bot's answers come back by the APRS tab's own reception.
 */
object AprsOtaJs {

    const val CSS = """
  #ota-carte .ota-pas { display:flex; gap:6px; flex-wrap:wrap; align-items:center; margin:6px 0; }
  #ota-carte .ota-pas > b { min-width:20px; height:20px; border-radius:10px; background:var(--s3); text-align:center; font-size:12px; line-height:20px; }
  #ota-carte .ota-pas.fait > b { background:var(--vert); color:#04120A; }
  #ota-carte .ota-pas.cours > b { background:var(--cyan); color:#04121A; }
  #ota-carte table { width:100%; border-collapse:collapse; font-size:var(--fs-s); }
  #ota-carte td, #ota-carte th { padding:1px 6px; text-align:left; }
  #ota-fil { max-height:150px; overflow:auto; font-family:ui-monospace,Consolas,monospace; font-size:12px; background:var(--s1); border-radius:var(--r1); padding:4px 6px; }
  #ota-fil .e { color:var(--ambre); } #ota-fil .r { color:var(--clair); } #ota-fil .res { color:var(--gris); font-family:system-ui,sans-serif; display:block; }
  #ota-carte .ota-attente { padding:5px 8px; border-left:3px solid var(--ambre); background:var(--s3); border-radius:var(--r2); margin:6px 0; }
  #ota-carte .ota-attente.ko { border-left-color:var(--rose); }
  #ota-carte .ota-attente.ok { border-left-color:var(--vert); }
  #ota-carte .ota-grand { font-size:20px; font-weight:800; letter-spacing:1px; }
"""

    const val HTML = """
  <details class="carte" id="ota-carte">
    <summary class="t" style="cursor:pointer;margin:0">APRS OTA — on the air, on the map, par APRS <span id="ota-pastille" class="pastille coupe">repos</span></summary>
    <div class="petit aide" style="margin-top:6px"><b>aprsota.org</b> : un hôte passe « en l'air » (<code>HOST</code> puis sa position dans les 5 minutes), un chasseur l'appelle (<code>CHASE indicatif</code> puis sa position), l'hôte confirme (<code>QSL</code>) : le contact est enregistré, scoré et mis sur la carte du site. Tout se joue en messages APRS adressés au bot <code>OTA</code>. <b>Une touche = une trame</b>, jamais rien d'automatique : mêmes garde-fous que l'émission APRS ci-dessus (session armée, clic sur cette page, une trame toutes les 20 s au plus). Un hôte doit émettre et recevoir <b>par la radio</b> (pas Internet). L'API du site (jeton) n'est pas utilisée.</div>
    <div class="ligne"><span class="petit">Par où</span>
      <select id="ota-voie" style="flex:1" onchange="otaRend()"><option value="kiss">la radio KISS (TH-D72, TM-D710, Mobilinkd…)</option><option value="satellite">le IC-9700 par le satellite (digipeater ARISS/ISS, 145,825)</option></select></div>
    <div class="petit" id="ota-voie-info"></div>
    <div class="ota-pas" id="ota-p1"><b>1</b><button onclick="otaCmd('ping')" title="PING : le bot répond PONG et dit par quel chemin votre message est arrivé (radio ou Internet)">PING</button><span class="petit" id="ota-ping">Testez d'abord la chaîne : le bot dit si votre message est passé par la radio.</span></div>
    <div class="ota-pas" id="ota-p2"><b>2</b><button onclick="otaCmd('cq')" title="CQ! : les hôtes en l'air, leur carré et le temps qui leur reste">CQ — qui est en l'air ?</button><span class="petit" id="ota-cq"></span></div>
    <div id="ota-hotes"></div>
    <div class="ota-pas" id="ota-p3"><b>3</b><span class="petit">Appeler un hôte :</span><input id="ota-hote" placeholder="indicatif (K7ABC-6)" style="max-width:150px;text-transform:uppercase"><input id="ota-texte" placeholder="message pour l'hôte (facultatif)" maxlength="40" style="flex:1;min-width:140px"><button class="rouge" onclick="otaCmd('chase')">CHASE</button></div>
    <div id="ota-attente"></div>
    <div class="ligne" id="ota-pos-l"><span class="petit">Ma position (la balise que le bot attend)</span><select id="ota-pos" style="flex:none"><option value="floue">floue (moins de 500 m)</option><option value="exacte">exacte</option></select><button class="rouge" onclick="otaPos()" title="Une trame de position, de la même station que votre message : le bot ne lit pas un locator tapé, il lui faut une vraie position">Envoyer ma position</button></div>
    <div class="ota-pas" id="ota-p4"><b>4</b><span class="petit" id="ota-qsl">La QSL de l'hôte complète le contact.</span></div>
    <div id="ota-qsos"></div>
    <label class="petit" style="display:block;margin-top:4px"><input type="checkbox" id="ota-auto" onchange="otaAuto(this.checked)"> Noter au carnet dès la QSL reçue (décoché d'origine : sinon un bouton « Noter au carnet »)</label>
    <details class="aa" id="ota-hote-d" style="margin-top:6px">
      <summary>Héberger une op (aller en l'air)</summary>
      <div class="petit aide">L'hôte doit émettre <b>et</b> recevoir par la radio ; la balise part de la même station (même SSID) que HOST, dans les 5 minutes ; une balise au moins toutes les 15 minutes tant que vous êtes en l'air pour que l'iGate local relaie les réponses du bot. L'op dure 60 minutes (STAY : 30 de plus, 2 heures au plus).</div>
      <div class="ligne"><input id="ota-desc" placeholder="description de l'op (≈ 55 caractères, facultatif)" maxlength="55" style="flex:1"><button class="rouge" onclick="otaCmd('host', 'desc')" title="HOST : puis envoyez votre position">HOST</button></div>
      <div class="ligne"><button onclick="otaCmd('stay')">STAY +30 min</button><button onclick="otaCmd('temps')">TIME</button><button onclick="otaCmd('chasers')">CHASERS</button><button onclick="otaCmd('info')">INFO</button>
        <input id="ota-blast" placeholder="message à toute l'op" maxlength="50" style="flex:1;min-width:120px"><button onclick="otaCmd('blast', 'blast')">BLAST</button><button class="rouge" onclick="otaCmd('done')" title="DONE : fin de votre op">DONE</button></div>
      <div id="ota-chasseurs"></div>
    </details>
    <div class="ligne" style="margin-top:6px"><span class="petit">Échange avec le bot</span><button class="discret" onclick="otaRepos()" title="Oublier l'étape en cours (les contacts restent)">remettre à zéro</button><span class="petit" id="ota-msg"></span></div>
    <div id="ota-fil"></div>
  </details>
"""

    const val CODE = """
// ------------------------------------------------------------------ APRS OTA (aprsota.org): the guided game with the bot, one frame a click
let OTA = null;
const OTA_PHASES = { REPOS: 'repos', PING_ATTENDU: 'PING…', PING_OK: 'chaîne testée', CQ_ATTENDU: 'CQ…', HOTES: 'hôtes', CHASE_ENVOYE: 'chasse…', POSITION_ATTENDUE: 'position attendue',
  BALISE_ENVOYEE: 'balise envoyée', EN_CHASSE: 'en chasse', QSL_RECUE: 'contact complet', CHASSE_ECHEC: 'chasse ratée', HOST_ENVOYE: 'HOST…', POSITION_HOTE_ATTENDUE: 'position attendue',
  BALISE_HOTE_ENVOYEE: 'balise envoyée', EN_L_AIR: 'en l’air', OP_FINIE: 'op finie', HOST_ECHEC: 'HOST raté' };
async function otaGeste(q) {
  try { return await (await fetch('api/aprs/ota?' + q, { method: 'POST', headers: { 'X-SatMe-Geste': 'clic' } })).json(); } catch (x) { return null; }
}
function otaChemin() { const c = g('kiss-chemin'); return c ? c.value : ''; }
function otaConfirme() { const c = g('kiss-confirme'); return c && c.checked ? '1' : '0'; }
async function otaCmd(cmd, champ) {
  const hote = v('ota-hote').trim().toUpperCase(), voie = v('ota-voie');
  const q = { cmd: cmd, voie: voie, chemin: otaChemin(), confirme: otaConfirme() };
  if (cmd === 'chase' || cmd === 'qsl') { q.hote = (cmd === 'qsl' && champ ? champ : hote) || ''; }
  if (cmd === 'chase') q.texte = v('ota-texte');
  if (cmd === 'host') q.texte = v('ota-desc');
  if (cmd === 'blast') q.texte = v('ota-blast');
  if (cmd === 'qsl') { q.texte = v('ota-texte') || 'thx for the contact 73'; }
  if ((cmd === 'chase' || cmd === 'qsl') && !q.hote) { txt('ota-msg', 'l’indicatif d’abord'); return; }
  const apercu = ({ ping: 'PING', cq: 'CQ!', chase: 'CHASE ' + q.hote + (q.texte ? ' ' + q.texte : ''), host: 'HOST' + (q.texte ? ' ' + q.texte : ''), qsl: 'QSL ' + q.hote + ' ' + (q.texte || ''), done: 'DONE',
    stay: 'STAY', temps: 'TIME!', chasers: 'CHASERS!', info: 'INFO!', blast: 'BLAST ' + q.texte })[cmd] || cmd;
  if (!confirm('Émettre maintenant UNE trame : « ' + apercu + ' » à OTA, ' + (voie === 'satellite' ? 'par le IC-9700 via le satellite' : 'par la radio KISS') + ' ?')) return;
  txt('ota-msg', 'envoi…');
  const j = await otaGeste('action=commande&' + Object.keys(q).map(k => k + '=' + enc(q[k])).join('&'));
  if (j && j.ota) OTA = j.ota;
  txt('ota-msg', j && j.ok ? 'envoyé : ' + apercu : (j && j.erreur ? j.erreur : 'échec'));
  otaRend();
}
async function otaPos() {
  const voie = v('ota-voie');
  if (!confirm('Émettre maintenant UNE trame de position (' + v('ota-pos') + ') ' + (voie === 'satellite' ? 'par le IC-9700 via le satellite' : 'par la radio KISS') + ' ?')) return;
  txt('ota-msg', 'envoi…');
  const j = await otaGeste('action=position&voie=' + voie + '&pos=' + v('ota-pos') + '&texte=' + enc('APRS OTA') + '&chemin=' + enc(otaChemin()) + '&confirme=' + otaConfirme());
  if (j && j.ota) OTA = j.ota;
  txt('ota-msg', j && j.ok ? 'position envoyée' : (j && j.erreur ? j.erreur : 'échec'));
  g('ota-pos').value = 'floue';
  otaRend();
}
async function otaNote(i) {
  const j = await otaGeste('action=noter&i=' + i + '&voie=' + v('ota-voie'));
  txt('ota-msg', j && j.ok ? 'contact noté au carnet' : (j && j.erreur ? j.erreur : 'échec'));
  if (j && j.ota) OTA = j.ota; otaRend();
}
async function otaAuto(on) { const j = await otaGeste('action=reglage&auto=' + (on ? 1 : 0)); if (j && j.ota) OTA = j.ota; }
async function otaRepos() { const j = await otaGeste('action=repos'); if (j && j.ota) OTA = j.ota; otaRend(); }
function otaChasse(s) { g('ota-hote').value = s; g('ota-carte').open = true; g('ota-hote').focus(); }
function otaMmss(s) { s = Math.max(0, Math.round(s)); return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0'); }
async function otaTic() {
  if (g('v-aprs').hidden) return;
  try { OTA = await (await fetch('api/aprs/ota')).json(); } catch (x) { return; }
  otaRend();
}
function otaRend() {
  const c = g('ota-carte'); if (!c) return;
  const O = OTA; if (!O || O.absent) { c.hidden = true; return; }
  c.hidden = false;
  const p = g('ota-pastille'); p.textContent = OTA_PHASES[O.phase] || O.phase; p.className = 'pastille ' + (/ECHEC/.test(O.phase) ? 'arret' : O.phase === 'REPOS' ? 'coupe' : 'marche');
  // The way: for the satellite, say whether the satellite followed is up.
  let info = '';
  if (v('ota-voie') === 'satellite') {
    const sat = typeof E !== 'undefined' && E && E.suivi ? E.suivi.nom : '';
    const haut = typeof E !== 'undefined' && E && E.position && E.position.el >= 0;
    info = sat ? (sat + ' : ' + (haut ? 'au-dessus de l’horizon, c’est le bon moment (choisir son émetteur APRS 145,825 MHz).' : 'sous l’horizon : attendez son passage.')) : 'Suivez d’abord un satellite avec un digipeater APRS (ISS) dans l’onglet Suivi.';
  } else info = 'Radio KISS : connectée et armée dans la carte « Radio APRS en KISS » ci-dessus.';
  txt('ota-voie-info', info);
  const mon = O.ping ? 'PONG : le bot vous entend ' + (O.ping.rf ? 'par la RADIO (RF) ✓' : 'par INTERNET (APRS-IS) : pas par la radio, vérifiez votre appli') : '';
  if (mon) txt('ota-ping', mon);
  g('ota-p1').className = 'ota-pas' + (O.ping ? ' fait' : O.phase === 'PING_ATTENDU' ? ' cours' : '');
  g('ota-p2').className = 'ota-pas' + ((O.hotes || []).length ? ' fait' : O.phase === 'CQ_ATTENDU' ? ' cours' : '');
  g('ota-p3').className = 'ota-pas' + (['EN_CHASSE', 'QSL_RECUE'].indexOf(O.phase) >= 0 ? ' fait' : ['CHASE_ENVOYE', 'POSITION_ATTENDUE', 'BALISE_ENVOYEE'].indexOf(O.phase) >= 0 ? ' cours' : '');
  g('ota-p4').className = 'ota-pas' + (O.phase === 'QSL_RECUE' ? ' fait' : O.phase === 'EN_CHASSE' ? ' cours' : '');
  txt('ota-cq', (O.hotes || []).length ? (O.hotes.length + ' hôte(s) en l’air') : (O.phase === 'HOTES' ? 'personne n’est en l’air' : ''));
  g('ota-hotes').innerHTML = (O.hotes || []).length ? '<table><thead><tr><th>Hôte</th><th>Carré</th><th>Distance</th><th>Reste</th><th></th></tr></thead><tbody>' +
    O.hotes.map(h => '<tr><td><b>' + esc(h.station) + '</b></td><td>' + esc(h.carre || '–') + '</td><td>' + (h.distanceKm != null ? h.distanceKm + ' km' : '–') + '</td><td>' +
      (h.restantMin != null ? h.restantMin + ' min' : '–') + '</td><td><button onclick="otaChasse(\'' + esc(h.station) + '\')">Appeler</button></td></tr>').join('') + '</tbody></table>' : '';
  // The wait: the position report within five minutes, the bot's refusal, the QSL to come.
  const rest = O.restantS;
  let at = '', cl = '';
  if (['POSITION_ATTENDUE', 'CHASE_ENVOYE', 'BALISE_ENVOYEE'].indexOf(O.phase) >= 0 && rest != null) {
    at = '<span class="ota-grand">' + otaMmss(rest) + '</span> pour envoyer <b>ma position</b> (de la même station) à ' + esc(O.cible || '') + ' — le bot ne lit pas un locator tapé.'; }
  else if (['POSITION_HOTE_ATTENDUE', 'HOST_ENVOYE', 'BALISE_HOTE_ENVOYEE'].indexOf(O.phase) >= 0 && rest != null) {
    at = '<span class="ota-grand">' + otaMmss(rest) + '</span> pour envoyer <b>ma position</b> par la <b>radio</b> : le bot vous met alors en l’air.'; }
  else if (O.phase === 'EN_CHASSE') at = 'Vous appelez ' + esc(O.hoteChasse ? O.hoteChasse.hote + ' (' + O.hoteChasse.lieu + ')' : '') + ' : attendez sa QSL. <a href="https://' + esc('aprsota.org/' + (O.hoteChasse ? O.hoteChasse.indicatif + '/ops/' + O.hoteChasse.op : '')) + '" target="_blank" rel="noopener noreferrer">page de l’op</a>';
  else if (O.phase === 'EN_L_AIR') { at = 'Vous êtes <b>en l’air</b>' + (O.finOpS != null ? ', encore ' + otaMmss(O.finOpS) + ' (STAY : +30 min).' : '.'); cl = 'ok'; }
  else if (/ECHEC/.test(O.phase)) { at = 'Ça n’a pas abouti : ' + esc(O.message || '') + '. Recommencez la commande.'; cl = 'ko'; }
  else if (O.phase === 'QSL_RECUE') { at = 'Contact complet.'; cl = 'ok'; }
  g('ota-attente').innerHTML = at ? '<div class="ota-attente ' + cl + '">' + at + '</div>' : '';
  g('ota-pos-l').hidden = ['POSITION_ATTENDUE', 'CHASE_ENVOYE', 'BALISE_ENVOYEE', 'POSITION_HOTE_ATTENDUE', 'HOST_ENVOYE', 'BALISE_HOTE_ENVOYEE', 'EN_L_AIR'].indexOf(O.phase) < 0;
  txt('ota-qsl', O.phase === 'QSL_RECUE' ? 'QSL reçue : le contact est complet.' : 'La QSL de l’hôte complète le contact.');
  g('ota-qsos').innerHTML = (O.qsos || []).length ? '<table><thead><tr><th>Contact</th><th>Station</th><th>Carré</th><th>Distance</th><th></th></tr></thead><tbody>' +
    O.qsos.map(q => '<tr><td>' + (q.role === 'HOTE' ? 'hôte' : 'chasseur') + ' · ' + hm(q.t, true) + '</td><td><b>' + esc(q.station) + '</b></td><td>' + esc(q.carre || '–') + '</td><td>' + (q.distanceKm != null ? q.distanceKm + ' km' : '–') + '</td><td>' +
      (q.note ? '<span class="petit">✓ noté</span>' : '<button onclick="otaNote(' + q.i + ')">Noter au carnet</button>') + '</td></tr>').join('') + '</tbody></table>' : '';
  g('ota-auto').checked = !!O.auto;
  g('ota-chasseurs').innerHTML = (O.chasseurs || []).length ? '<div class="petit">Chasseurs qui attendent votre QSL :</div><table><tbody>' + O.chasseurs.map(ch => '<tr><td><b>' + esc(ch.station) + '</b></td><td>' + esc(ch.carre || '–') + '</td><td>' +
    (ch.distanceKm != null ? ch.distanceKm + ' km' : '–') + '</td><td>' + esc(ch.message || '') + '</td><td>' + (ch.qsl ? '<span class="petit">QSL envoyée</span>' : '<button class="rouge" onclick="otaCmd(\'qsl\', \'' + esc(ch.station) + '\')">QSL</button>') + '</td></tr>').join('') + '</tbody></table>' : '';
  const f = g('ota-fil'), bas = f.scrollTop + f.clientHeight >= f.scrollHeight - 4;
  f.innerHTML = (O.fil || []).map(l => '<div class="' + (l.sens === 'ENVOYE' ? 'e' : 'r') + '">' + hm(l.t, true) + (l.sens === 'ENVOYE' ? ' → OTA ' : ' ← OTA ') + esc(l.texte) + (l.resume ? '<span class="res">' + esc(l.resume) + '</span>' : '') + '</div>').join('');
  if (bas) f.scrollTop = f.scrollHeight;
}
setInterval(otaTic, 2000);
"""
}
