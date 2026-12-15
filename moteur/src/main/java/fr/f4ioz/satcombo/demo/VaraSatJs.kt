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
 * QO-100 tab: the « VARA SAT » card (module « VARA SAT », off unless ticked; `api/vara`, [fr.f4ioz.satcombo.pc.vara.VaraSatPc]).
 * The modem's state, the stations heard, the chat in reading, and the installation assistant. Opened by a click on the
 * « VARA (Winlink) ? » label of the waterfall ([varaOuvre]). No Kotlin template in the script.
 */
object VaraSatJs {

    const val CARTE = """      <div class="carte" id="vara-carte">
        <div class="t">VARA SAT <span class="pastille coupe" id="vara-pastille">arrêté</span><span class="petit" id="vara-version" style="text-transform:none;letter-spacing:0"></span>
          <button class="discret petit" style="margin-left:auto;text-transform:none;letter-spacing:0" onclick="window.open('vara-sat', 'satme-vara-sat')" title="La page VARA SAT en plein écran : conversation, fichiers, Winlink, chute d’eau, STOP">⤢ Page VARA SAT</button>
          <button class="discret petit" style="text-transform:none;letter-spacing:0" onclick="g('vara-aide').hidden = !g('vara-aide').hidden">? Aide</button></div>
        <div class="petit aide" id="vara-aide" hidden>Le modem VARA SAT (EA5HVK, logiciel fermé) tourne sous Wine ; SatMe lui donne le son du récepteur QO-100 et lit ce qu’il annonce sur son port de commande. Un clic sur l’étiquette « VARA (Winlink) ? » de la cascade accorde le récepteur (USB, réception seule) et ouvre cette carte. VARA SAT n’est pas redistribuable : SatMe prend l’installateur que vous avez téléchargé. Le protocole de VarAC n’est pas publié : SatMe ne le pilote pas.</div>
        <div id="vara-install" class="petit"></div>
        <div class="ligne" id="vara-marche" style="margin-top:4px">
          <button class="primaire" id="vara-go" onclick="varaAction('api/vara/demarre')">▶ Démarrer le modem</button>
          <button class="arret" id="vara-stop" hidden onclick="varaAction('api/vara/arrete')">■ Arrêter</button>
          <select id="vara-source" style="flex:none" title="D’où vient le son donné au modem" onchange="varaAction('api/vara/source?v=' + this.value)">
            <option value="sdr">Son du récepteur SDR</option><option value="carte">Son du poste (carte son)</option></select>
        </div>
        <div class="avert" id="vara-msg"></div>
        <div class="paire" style="margin-top:6px">
          <span><span class="petit">Canal</span> <b class="val" id="vara-busy">—</b></span>
          <span><span class="petit">S/N</span> <b class="val" id="vara-sn">—</b></span>
          <span><span class="petit">Débit</span> <b class="val" id="vara-bps">—</b></span>
          <span><span class="petit">Liaison</span> <b class="val" id="vara-liaison">—</b></span></div>
        <div class="petit" id="vara-audio" style="margin-top:2px"></div>
        <div class="t" style="margin-top:8px">Entendus</div>
        <div id="vara-entendus" class="petit" style="max-height:96px;overflow:auto"></div>
        <div class="t" style="margin-top:8px">Chat (lecture)</div>
        <div id="vara-chat" class="petit" style="max-height:120px;overflow:auto;white-space:pre-wrap"></div>
        <div class="t" style="margin-top:8px">Émission</div>
        <div class="btx-bandeau" id="vara-emi-bandeau"></div>
        <div class="ligne" style="margin-top:4px">
          <input id="vara-appel" style="flex:1;min-width:100px;max-width:150px;text-transform:uppercase" placeholder="indicatif" aria-label="Indicatif de la station à appeler">
          <button id="vara-b-conn" onclick="varaSession('connecte')" title="Un appel à cette station (CONNECT) ; le modem pilote ensuite lui-même son PTT pour les acquittements, jusqu’à la fin de la liaison">Connecter à…</button>
          <button id="vara-b-cq" onclick="varaSession('cq')" title="Une trame CQ (CQFRAME)">CQ</button>
          <button id="vara-b-bal" onclick="varaSession('balise')" title="Une trame CQ, une seule, sans programmation : à vous de la renouveler">Balise</button>
          <button id="vara-b-ecoute" onclick="varaSession('ecoute')" title="Le modem répond tout seul aux appels (LISTEN ON) jusqu’à la fin de la session">Accepter les appels</button></div>
        <div class="ligne" style="margin-top:4px"><span class="petit" id="vara-sess-etat" style="flex:1"></span>
          <button id="vara-b-plus" onclick="varaProlonge()" hidden>+ 15 min</button></div>
        <button class="arret" id="vara-stop-tx" style="width:100%;margin-top:4px;font-weight:800;font-size:15px;padding:9px" onclick="varaAction('api/vara/session/stop?client=' + TX_CLIENT)" title="Coupe le PTT, ferme la session, dit au modem de s’arrêter">■ STOP émission</button>
        <div class="petit" id="vara-emi-note" style="margin-top:4px"></div>
      </div>
"""

    const val JS = """
// ------------------------------------------------------------------ QO-100: the VARA SAT card (VaraSatJs)
let VARAS = null, varaVu = 0;
let varaErr = '', varaErrMs = 0;
async function varaAction(u) {
  try { const r = await fetch(u, { method: 'POST' }); const j = await r.json(); if (j.ok === false && j.erreur) { varaErr = j.erreur; varaErrMs = Date.now(); txt('vara-msg', j.erreur); } else varaErr = ''; } catch (x) {}
  varaVu = 0; varaTic();
}
// The emission buttons' gestures: each is called from an onclick and nowhere else (a test reads it).
function varaSession(mode) {
  const em = VARAS && VARAS.emission, dest = em && em.chaine ? em.chaine.destination : '';
  let confirme = '';
  if (dest === 'air') {
    if (!confirm('Émettre vers QO-100 (sur l’air, pas sur charge fictive) ?\nLe modem pilotera lui-même son PTT pendant la session ; STOP ou Échap coupent tout.')) return;
    confirme = '&confirme=1';
  }
  varaAction('api/vara/session/ouvre?mode=' + mode + '&appel=' + enc(g('vara-appel').value) + confirme + '&client=' + TX_CLIENT);
}
function varaProlonge() { varaAction('api/vara/session/prolonge?client=' + TX_CLIENT); }
const varaMs = s => Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0');
function varaEmission(v, marche) {
  const em = v.emission, ok = em && em.disponible, s = ok ? em.session : null, ch = ok ? em.chaine : null;
  const b = g('vara-emi-bandeau');
  b.classList.toggle('air', !!(ok && em.emet && ch && ch.destination === 'air'));
  b.textContent = ok && em.emet ? 'ÉMISSION · ' + (ch.destination === 'air' ? 'sur l’air' : ch.destination === 'simulation' ? 'simulation' : 'charge fictive') + (ch.gainDb !== null ? ' · gain ' + Math.round(ch.gainDb) + ' dB' : '') + (s ? ' · session ' + varaMs(s.restantS) : '') : '';
  for (const id of ['vara-b-conn', 'vara-b-cq', 'vara-b-bal', 'vara-b-ecoute']) g(id).disabled = !(ok && marche) || !!(s && s.ouverte) || !!em.refus;
  g('vara-b-plus').hidden = !(s && s.ouverte);
  txt('vara-sess-etat', !ok ? '' : s.ouverte ? 'Session : ' + s.quoi + ' · reste ' + varaMs(s.restantS) + (s.accepte ? ' · appels acceptés' : '') : (s.raison ? 'Dernière session fermée : ' + s.raison : 'Aucune session : le modem n’émet pas.'));
  txt('vara-emi-note', !ok ? 'Émission indisponible ici.' : !marche ? 'Démarrer le modem d’abord.' : s.ouverte ? '' : em.refus ? 'Pas prête : ' + em.refus :
    'Destination : ' + (ch.destination === 'air' ? 'l’air (QO-100)' : ch.destination === 'simulation' ? 'simulation (rien n’est émis)' : 'charge fictive (gain bridé)') + '. Une session s’ouvre par un clic ; le modem commande alors son PTT, au plus ' + s.dureeMin + ' min.');
}
/** A click on the « VARA (Winlink) ? » label: the card, in view. */
function varaOuvre() {
  const c = g('vara-carte'); if (!c || c.classList.contains('mod-off')) return;
  varaVu = 0; varaTic();
  c.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  c.classList.add('vara-signal'); setTimeout(() => c.classList.remove('vara-signal'), 1800);
}
const varaHeure = ms => { const d = new Date(ms); return [d.getHours(), d.getMinutes(), d.getSeconds()].map(n => String(n).padStart(2, '0')).join(':'); };
function varaInstall(i) {
  const e = i.etape, tache = i.tache;
  const pas = { paquets: '1/4 · Wine et ses outils manquent (' + (i.manque || []).join(', ') + '). Lancez cette commande dans un terminal, puis revenez :',
    prefixe: '2/4 · Préparer le dossier Wine de SatMe (quelques minutes, composants Windows téléchargés).',
    installateur: '3/4 · Choisir l’archive « VARA SAT … setup.zip » téléchargée sur ' + (i.page || '') + ' (non redistribuable).',
    modem: '4/4 · Installer VARA SAT depuis ' + esc(i.archive || '') + '.', pret: '✓ VARA SAT est installé' + (i.programme ? ' (' + esc(i.programme) + ')' : '') + '.' };
  let h = '<div>' + (tache ? '⏳ ' + esc(tache) + ' en cours… ' : '') + (pas[e] || '') + '</div>';
  if (e === 'paquets') h += '<div><code id="vara-cmd" style="user-select:all">' + esc(i.commande) + '</code></div>';
  if (e === 'prefixe') h += '<button onclick="varaAction(\'api/vara/etape\')"' + (tache ? ' disabled' : '') + '>Préparer le dossier Wine</button>';
  if (e === 'installateur') h += '<div class="ligne"><input id="vara-zip" style="flex:1;min-width:140px" placeholder="/home/…/VARA SAT v4.4.5  setup.zip" aria-label="Chemin de l’archive"><button onclick="varaAction(\'api/vara/archive?chemin=\' + enc(g(\'vara-zip\').value))">Choisir</button></div>';
  if (e === 'modem') h += '<button onclick="varaAction(\'api/vara/etape\')"' + (tache ? ' disabled' : '') + '>Installer VARA SAT</button>';
  if (i.erreur) h += '<div class="avert">' + esc(i.erreur) + '</div>';
  const j = (i.journal || []).slice(-3);
  if (j.length && e !== 'pret') h += '<div class="petit">' + j.map(esc).join('<br>') + '</div>';
  if (g('vara-install').dataset.h !== h) { g('vara-install').innerHTML = h; g('vara-install').dataset.h = h; }
}
async function varaTic() {
  const c = g('vara-carte');
  if (!c || c.classList.contains('mod-off') || g('v-qo100').hidden || Date.now() - varaVu < 1800) return;
  varaVu = Date.now();
  try { VARAS = await (await fetch('api/vara')).json(); } catch (x) { return; }
  const v = VARAS; if (!v || v.absent) return;
  const m = v.modem, marche = !!(m && m.ouvert);
  etatMarche('vara', marche, 'vara-pastille');
  g('vara-go').hidden = marche || v.demarrage; g('vara-stop').hidden = !(marche || v.demarrage);
  txt('vara-pastille', marche ? 'modem en marche' : v.demarrage ? 'démarrage…' : 'arrêté');
  txt('vara-version', m && m.version ? ' ' + m.version : '');
  if (document.activeElement !== g('vara-source')) g('vara-source').value = v.source;
  varaInstall(v.installation);
  g('vara-install').hidden = v.simule || v.installation.etape === 'pret';
  txt('vara-msg', Date.now() - varaErrMs < 8000 && varaErr ? varaErr : v.message && !marche ? v.message : '');
  varaEmission(v, marche);
  txt('vara-busy', marche ? (m.occupe ? 'BUSY' : 'libre') : '—');
  txt('vara-sn', marche && m.sn !== null ? m.sn + ' dB' : '—');
  txt('vara-bps', marche && m.bps !== null ? m.bps + ' bit/s' : '—');
  txt('vara-liaison', marche ? (m.liaison ? m.liaison.source + ' ↔ ' + m.liaison.destination : m.enAttente ? 'appel…' : '—') : '—');
  txt('vara-audio', marche ? 'Son du récepteur → modem : ' + (v.audio.ouvert ? v.audio.blocs + ' blocs' : 'pas encore de son') + (v.audio.erreur ? ' · ' + v.audio.erreur : '') + (m.carteSonPerdue ? ' · le modem dit « MISSING SOUNDCARD »' : '') : '');
  g('vara-entendus').innerHTML = (v.entendus || []).map(e => '<div>' + varaHeure(e.ms) + ' · <b>' + esc(e.genre) + '</b> ' + esc(e.station) + ' ' + esc(e.texte) + '</div>').join('') || '<span class="aide-texte">Rien entendu pour l’instant.</span>';
  const ch = g('vara-chat'), bas = ch.scrollTop + ch.clientHeight >= ch.scrollHeight - 8;
  ch.innerHTML = (v.chat || []).map(l => esc(varaHeure(l.ms) + (l.de ? ' ' + l.de : '') + ' : ' + l.texte)).join('<br>') || '<span class="aide-texte">Le texte reçu pendant une liaison apparaît ici.</span>';
  if (bas) ch.scrollTop = ch.scrollHeight;
}
setInterval(varaTic, 2000);
"""
}
