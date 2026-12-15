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
 * SSTV off QO-100 on the page: the « SSTV QO-100 » button (SSTV tab, under
 * « Source »; the cockpit's SSTV decoder) that starts the QO-100 reception,
 * tunes the pictures' dial and puts the SSTV decoder on the receiver's sound,
 * and the receiving chain said in one line (which receiver, the LNB's
 * oscillator, where it is tuned, the calibration) — or, when no receiver is
 * set for QO-100, why and a link to the setting.
 *
 * Everything comes from `api/sstv/qo100`; the gesture is `api/sstv/qo100/ecoute`.
 * Receive only: nothing here transmits. No Kotlin template in the script.
 */
object SstvQo100Js {

    /** SSTV tab, « Réception », under the source. */
    const val LIGNE_SSTV = """      <div class="ligne" id="sq1-sstv" style="flex-wrap:wrap"><button id="sq1-b-sstv" onclick="sq1Ecoute()">📡 SSTV QO-100</button>
        <span class="petit" id="sq1-etat-sstv" style="flex:1;min-width:200px"></span></div>
      <div class="petit" id="sq1-chaine-sstv"></div>
"""

    /** The cockpit's reception card: the chain, always in view. */
    const val LIGNE_COCKPIT = """        <div class="petit" id="sq1-chaine-qo"></div>
"""

    /** The cockpit's SSTV decoder: the gesture and the pictures' dial. */
    const val LIGNE_DOCK = """          <div class="ligne" style="margin:0 0 6px;flex-wrap:wrap"><button class="primaire" id="sq1-b-qo" onclick="sq1Ecoute()">📡 SSTV QO-100</button>
            <span class="petit" id="sq1-etat-qo" style="flex:1;min-width:160px"></span>
            <button id="sq1-garde" hidden onclick="sq1Garde(false)" title="Le cadran accordé maintenant devient celui du bouton « SSTV QO-100 »">Garder ce cadran</button>
            <button id="sq1-defaut" hidden onclick="sq1Garde(true)" title="Revenir au cadran proposé par SatMe">Cadran par défaut</button></div>
"""

    const val JS = """
// ------------------------------------------------------------------ SSTV off QO-100: the gesture, the receiving chain (SstvQo100Js)
let SQ1 = null, sq1Msg = '', sq1Occupe = false;
function sq1Mhz(hz) { return (hz / 1e6).toLocaleString('fr-FR', { minimumFractionDigits: 3, maximumFractionDigits: 3 }); }
async function sq1Tic(force) {
  if (!force && (document.hidden || !(ouverte('sstv') || ouverte('qo100')))) return;
  try { SQ1 = await (await fetch('api/sstv/qo100')).json(); } catch (x) { return; }
  sq1Rend();
}
function sq1Html(id, h) { const e = g(id); if (e && e.dataset.vu !== h) { e.dataset.vu = h; e.innerHTML = h; } }
/** The chain in one line, or why QO-100 cannot be received and where to set it. */
function sq1Chaine() {
  const q = SQ1;
  if (q.reglage !== 'pret') return '<span class="avert">⚠ ' + esc(q.conseil) + '</span> <a href="#" onclick="sq1Regler(event)">' +
    (q.reglage === 'sans_recepteur' ? 'Régler le récepteur (onglet SDR) ›' : 'Régler le convertisseur du LNB (Réglages) ›') + '</a>';
  return '<span title="Le récepteur de la chaîne de réception QO-100, l’oscillateur de son LNB, la fréquence où il est accordé pour la SSTV et l’écart mesuré sur la balise">Chaîne RX QO-100 : <b>' +
    esc(q.chaine) + '</b></span>' + (q.direct ? ' <span class="aide-texte">(pas de LNB : essai sans matériel)</span>' : '');
}
function sq1Etat() {
  const q = SQ1;
  if (sq1Msg) return sq1Msg;
  if (q.reglage !== 'pret') return '';
  if (!q.recoit) return 'Un clic : réception QO-100, ' + sq1Mhz(q.cadran) + ' MHz en USB, décodeur SSTV sur le récepteur. Réception seule.';
  if (!q.sstv) return 'QO-100 est reçu, le décodeur SSTV est coupé.';
  if (!q.sourceSdr) return 'QO-100 est reçu, mais la SSTV écoute ' + (q.source === 'carte' ? 'la carte son (réglage « Source »)' : 'la carte son du poste') + '.';
  return 'SSTV à l’écoute de QO-100 sur ' + sq1Mhz(q.cadranActuel) + ' MHz ' + (q.mode || 'USB') + (q.raison ? ' — ' + q.raison : '') + '.';
}
function sq1Rend() {
  const q = SQ1; if (!q) return;
  const pret = q.reglage === 'pret', enPlace = pret && q.recoit && q.sstv && q.sourceSdr && q.surCadran;
  const titre = 'Démarre la réception QO-100, accorde le récepteur sur ' + sq1Mhz(q.cadran) + ' MHz en USB (' + q.largeur + ' Hz), calage du LNB compris, et met le décodeur SSTV sur le son du récepteur. Réception seule : rien n’est émis.';
  for (const k of ['sstv', 'qo']) {
    const b = g('sq1-b-' + k);
    b.disabled = sq1Occupe || !pret;
    txt('sq1-b-' + k, sq1Occupe ? '… démarrage' : enPlace ? '✓ SSTV QO-100' : '📡 SSTV QO-100');
    if (b.title !== titre) b.title = titre;
    txt('sq1-etat-' + k, sq1Etat());
    sq1Html('sq1-chaine-' + k, sq1Chaine());
  }
  g('sq1-garde').hidden = !(q.recoit && q.cadranActuel !== (q.cadranGarde || q.cadranDefaut));
  g('sq1-defaut').hidden = !q.cadranGarde;
}
async function sq1Ecoute() {
  if (sq1Occupe) return;
  sq1Occupe = true; sq1Msg = ''; sq1Rend();
  let j = null;
  try { j = await (await fetch('api/sstv/qo100/ecoute', { method: 'POST' })).json(); } catch (x) {}
  sq1Occupe = false;
  sq1Msg = !j ? 'SatMe ne répond pas.' : j.ok === false ? 'Pas fait : ' + (j.erreur || 'raison inconnue') : 'Fait : ' + (j.fait || []).join(' ; ') + '.';
  setTimeout(function () { sq1Msg = ''; if (SQ1) sq1Rend(); }, 12000);
  await sq1Tic(true);
  // The cockpit shows its SSTV decoder; both tabs read the state again.
  if (j && j.ok !== false && typeof tqDockRend === 'function') { tqDecAuto = 'sstv'; tqDockRend(); }
  if (typeof chargeQo100 === 'function') chargeQo100();
  if (typeof tqTic === 'function') tqTic();
  if (typeof ticSon === 'function') ticSon();
}
async function sq1Garde(defaut) {
  try { await fetch('api/sstv/qo100/garde' + (defaut ? '?defaut=1' : ''), { method: 'POST' }); } catch (x) {}
  sq1Tic(true);
}
/** Where the missing setting is: the SDR tab's receiver, or the converters' table in Réglages. */
function sq1Regler(ev) {
  ev.preventDefault();
  if (SQ1 && SQ1.reglage === 'sans_recepteur') { vue('sdr'); return; }
  const c = g('cv-carte'), s = c && c.closest('.reg-sec');
  vue('reglages'); if (s && s.dataset.cat) montreReglages(s.dataset.cat);
  if (c) c.scrollIntoView({ block: 'center' });
}
setInterval(sq1Tic, 2000);
document.addEventListener('DOMContentLoaded', function () { sq1Tic(true); });
"""
}
