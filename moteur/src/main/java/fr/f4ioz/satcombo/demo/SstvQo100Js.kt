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
 *
 * « QO-100 en parallèle »: a small card (SSTV tab, live column; the cockpit's SSTV decoder) for the second decoder kept
 * on QO-100 while the main one follows a pass: its state, the picture arriving, the last one, a switch to cut it.
 */
object SstvQo100Js {

    /** The second decoder's card; [k] tells the SSTV tab's (`sstv`) from the cockpit's (`qo`). */
    fun carteParallele(k: String) = if (k == "sstv") CARTE_SSTV else """      <div class="sq2" id="sq2-$k" hidden>
        <a class="sq2-vignette" id="sq2-lien-$k" target="_blank" rel="noopener" title="L’image QO-100 en grand"><img id="sq2-img-$k" alt=""></a>
        <div class="sq2-corps">
          <div class="sq2-tete"><b>QO-100 en parallèle</b><span class="pastille" id="sq2-pas-$k"></span>
            <label class="petit sq2-inter" title="Un second décodeur SSTV garde QO-100 pendant qu’un passage occupe le décodeur principal (Réglages › SSTV). Réception seule."><input type="checkbox" id="sq2-on-$k" onchange="sq2Bascule(this.checked)"> en marche</label></div>
          <div class="sq2-barre"><div id="sq2-barre-$k"></div></div>
          <div class="petit sq2-etat" id="sq2-etat-$k"></div>
          <div class="ligne sq2-vue" id="sq2-vue-$k" hidden><span class="petit" id="sq2-vue-t-$k" style="flex:1;min-width:0"></span>
            <button class="primaire" onclick="sq2Aller()" title="Accorder la réception QO-100 sur cette image : cadran proposé, réception seule, rien n’est émis">Aller écouter</button></div>
        </div>
      </div>
"""

    /**
     * The SSTV tab's card: a stream's card as the others (PagePc's places: the first of the three while it listens,
     * a line in the decoder's state otherwise), its own SSTV waterfall (`sx-ch-q`) on top.
     */
    private const val CARTE_SSTV = """      <div class="sq2 sx-carte" id="sq2-sstv" hidden>
        <div class="sq2-corps">
          <div class="sq2-tete"><span class="sx-num">∥</span><b>QO-100 en parallèle</b><span class="pastille" id="sq2-pas-sstv"></span>
            <label class="petit sq2-inter" title="Un second décodeur SSTV garde QO-100 pendant qu’un passage occupe le décodeur principal (Réglages › SSTV). Réception seule."><input type="checkbox" id="sq2-on-sstv" onchange="sq2Bascule(this.checked)"> en marche</label></div>
          <div class="sx-ch" id="sx-ch-q"></div>
          <a class="sq2-vignette" id="sq2-lien-sstv" target="_blank" rel="noopener" title="L’image QO-100 en grand"><img id="sq2-img-sstv" alt=""></a>
          <div class="sq2-barre sx-barre"><div id="sq2-barre-sstv"></div><span id="sq2-barre-t-sstv"></span></div>
          <div class="sx-pas" id="sx-pas-q2"></div>
          <div class="petit sq2-etat" id="sq2-etat-sstv"></div>
          <div class="ligne sq2-vue" id="sq2-vue-sstv" hidden><span class="petit" id="sq2-vue-t-sstv" style="flex:1;min-width:0"></span>
            <button class="primaire" onclick="sq2Aller()" title="Accorder la réception QO-100 sur cette image : cadran proposé, réception seule, rien n’est émis">Aller écouter</button></div>
        </div>
      </div>
"""

    const val CSS = """
  .sq2 { display:flex; gap:8px; align-items:center; margin-top:6px; padding:6px 8px; border-radius:var(--r2); background:var(--s2); border-left:3px solid var(--bord); }
  .sq2[hidden] { display:none; }
  .sq2.marche { border-left-color:var(--ok); }
  .sq2-vignette { flex:none; width:64px; height:52px; border-radius:var(--r1); background:var(--creux); overflow:hidden; display:block; }
  .sq2-vignette img { display:block; width:100%; height:100%; object-fit:contain; }
  .sq2-vignette img:not([src]) { visibility:hidden; }
  .sq2-corps { flex:1; min-width:0; }
  .sq2-tete { display:flex; gap:6px; align-items:center; flex-wrap:wrap; }
  .sq2-inter { margin-left:auto; white-space:nowrap; }
  .sq2-barre { height:5px; background:var(--creux); border-radius:3px; margin-top:4px; overflow:hidden; }
  .sq2-barre > div { height:100%; width:0; background:var(--vert); }
  .sq2-etat { margin-top:2px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .sq2-vue { margin:4px 0 0; gap:6px; }
  .sq2-vue[hidden] { display:none; }
  .sq2-vue > span { color:var(--vert); }
"""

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
  sq2Rend();
  if (typeof csvRend === 'function') csvRend();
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
// « QO-100 en parallèle »: the second decoder's card (both tabs).
let sq2V = {};
function sq2Heure(ms) { return ms > 0 ? new Date(ms).toISOString().slice(11, 16) + ' UTC' : ''; }
function sq2Rend() {
  const q = SQ1, p = q && q.parallele;
  for (const k of ['sstv', 'qo']) {
    const c = g('sq2-' + k); if (!c) continue;
    // Shown where QO-100 can be received at all.
    c.hidden = !p || q.reglage !== 'pret';
    if (c.hidden) continue;
    const ecoute = p.actif && p.ecoute, enCours = ecoute && !!p.mode;
    c.classList.toggle('marche', ecoute);
    // A picture under way (the SSTV tab's card says it in its bar and pills).
    c.classList.toggle('sx-encours', enCours);
    // Its last picture stays large a while (5 min) on the SSTV tab's card.
    c.classList.toggle('sx-garde', !enCours && ecoute && !!p.derniere && p.derniereMs > 0 && Date.now() - p.derniereMs < 300000);
    const ou = sq1Mhz(q.cadranActuel || q.cadran) + ' MHz';
    const reste = k === 'sstv' && typeof sxReste === 'function' ? sxReste('parallele', enCours ? p.lignes : null, enCours ? p.hauteur : 0) : null;
    const pas = g('sq2-pas-' + k);
    const [cl, t] = !p.actif ? ['coupe', 'coupé'] : !p.sstv ? ['coupe', 'SSTV coupée'] : enCours ? ['marche', 'image en cours'] : ecoute ? ['marche', 'à l’écoute']
      : p.principal ? ['', 'QO-100 sur le principal'] : ['', 'en attente'];
    pas.className = 'pastille' + (cl ? ' ' + cl : ''); txt('sq2-pas-' + k, t);
    const on = g('sq2-on-' + k); if (document.activeElement !== on) on.checked = !!p.actif;
    g('sq2-barre-' + k).style.width = (enCours && p.hauteur ? Math.round(100 * p.lignes / p.hauteur) : 0) + '%';
    const der = p.derniere ? 'dernière : ' + sq2Heure(p.derniereMs) + ' · ' + p.derniere.replace(/^SatMe_SSTV_/, '').replace(/\.png$/, '') : 'aucune image encore';
    // The SSTV tab's card says its mode and frequency in its pills, the share and the time left in its bar.
    const pil = k === 'sstv' && typeof sxPas === 'function';
    txt('sq2-etat-' + k, !p.actif ? 'QO-100 n’est plus gardé pendant les passages.' : enCours ? (pil ? '' : p.mode + ' · ') + p.lignes + '/' + p.hauteur + ' lignes · ' + (pil ? '' : ou + ' · ') + der
      : ecoute ? (pil ? '' : 'en écoute : ' + ou + ' · ') + der + (p.enregistrement ? ' · son gardé' : '') : p.principal ? 'le décodeur principal écoute QO-100 lui-même' : !q.recoit ? 'QO-100 n’est pas reçu' : der);
    { const et = g('sq2-etat-' + k); if (et.title !== et.textContent) et.title = et.textContent; }
    if (pil) {
      sxPasRend('sx-pas-q2', enCours ? p.mode : '', ecoute ? sq1Mhz(q.cadranActuel || q.cadran) : '', null, enCours);
      txt('sq2-barre-t-sstv', enCours && p.hauteur ? Math.round(100 * p.lignes / p.hauteur) + ' %' + (reste != null ? ' · ' + csgDuree(reste) + ' restantes' : '') : '');
    }
    // « Tout le transpondeur »: a picture seen elsewhere on QO-100, proposed.
    const lv = q.large && q.large.vue;
    g('sq2-vue-' + k).hidden = !lv;
    if (lv) txt('sq2-vue-t-' + k, 'SSTV vue sur ' + lv.mhz + ' MHz (' + lv.zone + ') —');
    const v = enCours ? 'e' + p.version : p.derniere ? 'd' + p.derniere : '';
    if (sq2V[k] !== v) {
      sq2V[k] = v;
      const img = g('sq2-img-' + k);
      if (!v) img.removeAttribute('src'); else img.src = enCours ? 'api/sstv/qo100/encours.png?v=' + p.version : 'sstv/' + enc(p.derniere);
      const a = g('sq2-lien-' + k);
      if (p.derniere) a.href = 'sstv/' + enc(p.derniere); else a.removeAttribute('href');
    }
  }
}
async function sq2Aller() {
  try { await fetch('api/sstv/large/aller', { method: 'POST' }); } catch (x) {}
  sq1Tic(true);
}
async function sq2Bascule(on) {
  try { await fetch('api/sstv/qo100/parallele?on=' + (on ? 1 : 0), { method: 'POST' }); } catch (x) {}
  sq1Tic(true);
}
setInterval(sq1Tic, 2000);
document.addEventListener('DOMContentLoaded', function () { sq1Tic(true); });
"""
}
