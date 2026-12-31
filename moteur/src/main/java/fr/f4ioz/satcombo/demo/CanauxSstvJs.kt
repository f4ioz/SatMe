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
 * « Canaux SSTV simultanés » on the page: a row of small cards (SSTV tab under « QO-100 en parallèle »; the
 * cockpit's SSTV decoder), one per SSTV channel open on QO-100 — its frequency, mode, progress, the picture
 * arriving in miniature, the live mark — with « Écouter ce canal » (the main decoder put on it, receive only) and a
 * button closing it; the last notes (opened, closed, behind real time) under them. Hidden while none is open and
 * nothing was noted. One row: nothing scrolls at 1400×900.
 *
 * Everything comes from `api/sstv/qo100` (`canaux`), read by [SstvQo100Js]'s timer; the gestures are
 * `api/sstv/canaux/ecoute` and `api/sstv/canaux/ferme`. No Kotlin template in the script.
 */
object CanauxSstvJs {

    /** The row of cards; [k] tells the SSTV tab's (`sstv`) from the cockpit's (`qo`). */
    fun rangee(k: String) = """      <div class="csv" id="csv-$k" hidden>
        <div class="csv-cartes" id="csv-cartes-$k"></div>
        <div class="petit csv-note" id="csv-note-$k"></div>
      </div>
"""

    /**
     * The SSTV tab's channels: each channel open, a card like the main decoder's in one of the tab's four places
     * (PagePc's `sxRange`), its own SSTV waterfall on top, its picture arriving as large as the place allows (whole
     * pixels when it can, else sharp), a bar with the share done and the time left, its pills (mode, frequency, live
     * mark), how far back it started and « Écouter ce canal ». A picture ended stays until the next; a channel closing
     * fades out and leaves its place « libre ». This box only holds, hidden, a card that has no place (a moment).
     */
    const val GRAND = """  <section class="csg" id="csg" hidden aria-label="Canaux SSTV en réception"></section>
"""

    const val CSS = """
  .csv { margin-top:6px; }
  .csv[hidden] { display:none; }
  .csv-cartes { display:flex; gap:6px; flex-wrap:wrap; }
  .csv-cartes[hidden] { display:none; }
  .csv-carte { flex:1 1 180px; max-width:260px; min-width:0; display:flex; gap:6px; align-items:center; padding:4px 6px; border-radius:var(--r2); background:var(--s2); border-left:3px solid #FFB454; }
  .csv-vig { flex:none; width:48px; height:38px; border-radius:var(--r1); background:var(--creux); overflow:hidden; display:block; }
  .csv-vig img { display:block; width:100%; height:100%; object-fit:contain; }
  .csv-vig img:not([src]) { visibility:hidden; }
  .csv-corps { flex:1; min-width:0; }
  .csv-tete { display:flex; gap:4px; align-items:center; white-space:nowrap; overflow:hidden; }
  .csv-tete b { overflow:hidden; text-overflow:ellipsis; }
  .csv-tete button { margin-left:auto; padding:0 6px; min-height:0; line-height:18px; font-size:12px; }
  .csv-barre { height:4px; background:var(--creux); border-radius:2px; margin-top:3px; overflow:hidden; }
  .csv-barre > div { height:100%; width:0; background:var(--vert); }
  .csv-etat { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .csv-note { margin-top:2px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  /* The SSTV tab's channels (GRAND): their cards go into the tab's places (PagePc, « .sx-place »); this box stays hidden. */
  .csg { margin:0; min-width:0; }
  .csg[hidden] { display:none; }
  .csg-c { min-width:0; box-sizing:border-box; padding:6px 8px 8px; border-radius:var(--r2); background:var(--s1, var(--s2)); border:1px solid var(--bord); transition:opacity 1.5s ease; }
  .csg-c.part { opacity:0; }
  @media (prefers-reduced-motion:reduce) { .csg-c { transition:none; } }
  .csg-t { display:flex; gap:6px; align-items:center; white-space:nowrap; min-width:0; }
  .csg-t b { overflow:hidden; text-overflow:ellipsis; }
  .csg-t .petit { overflow:hidden; text-overflow:ellipsis; }
  .csg-t button { margin-left:auto; padding:0 8px; min-height:0; line-height:22px; font-size:12px; flex:none; }
  .csg-p { display:flex; gap:6px; align-items:flex-start; margin-top:3px; }
  .csg-p .csg-e { flex:1; min-width:0; margin-top:0; }
  .csg-p button { flex:none; padding:0 8px; min-height:0; line-height:22px; font-size:12px; }
  .csg-img { display:block; margin-top:4px; background:#0E1720; border-radius:var(--r1); overflow:hidden; }
  .csg-img img { display:block; image-rendering:pixelated; }
  .csg-img img:not([src]) { visibility:hidden; }
  .csg-barre { position:relative; height:16px; margin-top:4px; background:var(--creux); border-radius:3px; overflow:hidden; }
  .csg-barre > div { height:100%; width:0; background:var(--vert); transition:width .8s linear; }
  .csg-barre > span { position:absolute; inset:0; display:flex; align-items:center; justify-content:center; font-size:11.5px; font-variant-numeric:tabular-nums; color:var(--clair); text-shadow:0 0 3px var(--creux); }
  .csg-e { margin-top:3px; font-size:12.5px; line-height:1.35; font-variant-numeric:tabular-nums; overflow-wrap:anywhere; }
  .csg-e b { color:var(--cyan); font-weight:600; }
"""

    const val JS = """
// ------------------------------------------------------------------ « Canaux SSTV simultanés » (CanauxSstvJs)
let csvV = {};
function csvRend() {
  const q = typeof SQ1 !== 'undefined' ? SQ1 : null, c = q && q.canaux;
  if (c && g('so-canal-iq') && document.activeElement !== g('so-canal-iq')) g('so-canal-iq').checked = !!c.diagIq;
  csgRend(c);
  for (const k of ['sstv', 'qo']) {
    const r = g('csv-' + k); if (!r) continue;
    const l = c ? c.canaux : [], n = c && c.notes && c.notes[0];
    r.hidden = !c || (!l.length && !n);
    if (r.hidden) continue;
    const cle = l.map(function (x) { return x.id; }).join(',');
    const boite = g('csv-cartes-' + k);
    // The SSTV tab shows them large (csgRend): its row keeps the last note only.
    if (k === 'sstv' && g('csg')) { boite.hidden = true; txt('csv-note-' + k, n ? 'Canaux SSTV (' + l.length + '/' + c.limite + ') — ' + new Date(n.t).toISOString().slice(11, 16) + ' UTC : ' + n.texte : ''); continue; }
    if (boite.dataset.cle !== cle) {
      boite.dataset.cle = cle;
      boite.innerHTML = l.map(function (x) {
        return '<div class="csv-carte" id="csv-' + k + '-' + x.id + '"><a class="csv-vig" target="_blank" rel="noopener" id="csv-a-' + k + '-' + x.id + '"><img alt="" id="csv-i-' + k + '-' + x.id + '"></a>' +
          '<div class="csv-corps"><div class="csv-tete"><b id="csv-t-' + k + '-' + x.id + '"></b>' +
          '<button onclick="csvEcoute(' + x.id + ')" title="Mettre le décodeur SSTV principal sur ce canal (cadran QO-100 proposé, réception seule) ; le canal se ferme alors">Écouter ce canal</button>' +
          '<button onclick="csvFerme(' + x.id + ')" title="Fermer ce canal (l’image en cours est gardée si elle a assez de lignes)">✕</button></div>' +
          '<div class="csv-barre"><div id="csv-b-' + k + '-' + x.id + '"></div></div><div class="petit csv-etat" id="csv-e-' + k + '-' + x.id + '"></div></div></div>';
      }).join('');
    }
    for (const x of l) {
      const id = k + '-' + x.id;
      txt('csv-t-' + id, 'Canal ' + x.id + ' · ' + x.mhz);
      const enCours = !!x.mode;
      g('csv-b-' + id).style.width = (enCours && x.hauteur ? Math.round(100 * x.lignes / x.hauteur) : 0) + '%';
      const note = x.note != null ? ' · note ' + x.note : '';
      const retard = x.retardS > 2 ? ' · rattrape ' + Math.round(x.retardS) + ' s' : '';
      txt('csv-e-' + id, (enCours ? x.mode + ' · ' + x.lignes + '/' + x.hauteur : x.gardees ? x.gardees + ' image(s) · à l’écoute' : 'cadence ' + x.modeVu + ' · à l’écoute') + note + retard +
        (x.cpu != null ? ' · ' + x.cpu + ' % CPU' : ''));
      const v = enCours ? 'e' + x.version : x.derniere ? 'd' + x.derniere : '';
      if (csvV[id] !== v) {
        csvV[id] = v;
        const img = g('csv-i-' + id);
        if (!v) img.removeAttribute('src'); else img.src = enCours ? 'api/sstv/canal/encours.png?id=' + x.id + '&v=' + x.version : 'sstv/' + enc(x.derniere);
        const a = g('csv-a-' + id);
        if (x.derniere) a.href = 'sstv/' + enc(x.derniere); else a.removeAttribute('href');
      }
    }
    txt('csv-note-' + k, n ? 'Canaux SSTV (' + l.length + '/' + c.limite + ') — ' + new Date(n.t).toISOString().slice(11, 16) + ' UTC : ' + n.texte : '');
  }
}
function csgDuree(s) { s = Math.max(0, Math.round(s)); return s >= 60 ? Math.floor(s / 60) + ' min ' + String(s % 60).padStart(2, '0') : s + ' s'; }
function csgRend(c) {
  const box = g('csg'); if (!box) return;
  const l = c ? c.canaux : [];
  const ids = new Set(l.map(function (x) { return String(x.id); }));
  // A channel closed: its card fades out (wherever the layout put it: large, or among the compact ones).
  for (const el of Array.from(document.querySelectorAll('.csg-c'))) {
    if (ids.has(el.dataset.id) || el.classList.contains('part')) continue;
    el.classList.add('part');
    setTimeout(function () { if (typeof sxChDemonte === 'function') sxChDemonte(el.dataset.id); el.remove(); if (typeof sxRange === 'function') sxRange(); }, 1600);
  }
  for (const x of l) {
    let el = g('csg-' + x.id);
    if (el && el.classList.contains('part')) { el.remove(); el = null; }
    if (!el) {
      el = document.createElement('div'); el.className = 'csg-c sx-carte'; el.id = 'csg-' + x.id; el.dataset.id = String(x.id);
      el.innerHTML = '<div class="csg-t"><span class="sx-num">' + x.id + '</span><b></b><span class="petit"></span>' +
        '<button onclick="csvFerme(' + x.id + ')" title="Fermer ce canal (l’image en cours est gardée si elle a assez de lignes)">✕</button></div>' +
        '<div class="sx-ch"></div><a class="csg-img" target="_blank" rel="noopener"><img alt=""></a><div class="csg-barre"><div></div><span></span></div><div class="sx-pas"></div>' +
        '<div class="csg-p"><div class="csg-e"></div><button onclick="csvEcoute(' + x.id + ')" title="Mettre le décodeur SSTV principal sur ce canal (cadran QO-100 proposé, réception seule) ; le canal se ferme alors">Écouter ce canal</button></div>';
      box.appendChild(el);
      // Its place (sxRange) first, then its waterfall (sized in its place).
      if (typeof sxRange === 'function') sxRange();
      if (typeof sxChMonte === 'function') sxChMonte(String(x.id), el.querySelector('.sx-ch'));
    }
    el.querySelector('.csg-t b').textContent = 'Canal ' + x.id;
    el.querySelector('.csg-t .petit').textContent = x.zone;
    const enCours = !!x.mode, pc = enCours && x.hauteur ? Math.round(100 * x.lignes / x.hauteur) : (x.derniere ? 100 : 0);
    el.querySelector('.csg-barre > div').style.width = pc + '%';
    el.querySelector('.csg-barre > span').textContent = enCours ? pc + ' %' + (x.resteS != null ? ' · ' + csgDuree(x.resteS) + ' restantes' : '')
      : x.derniere ? 'image gardée' + (x.derniereNote != null ? ' · note ' + x.derniereNote : '') : 'à l’écoute';
    // Mode, frequency and live mark in the pills (as every reception's card); the rest in words.
    const pas = el.querySelector('.sx-pas'), ph = typeof sxPas === 'function' ? sxPas(enCours ? x.mode : x.modeVu, x.mhz, x.note, enCours) : '';
    if (pas.dataset.vu !== ph) { pas.dataset.vu = ph; pas.innerHTML = ph; }
    const e = el.querySelector('.csg-e');
    e.innerHTML = (enCours ? 'ligne ' + x.lignes + '/' + x.hauteur : 'cadence vue <b>' + esc(x.modeVu) + '</b>') +
      (x.reprisS > 1 ? ' · repris ' + x.reprisS + ' s en arrière' : '') +
      (x.retardS > 2 ? ' · rattrape ' + Math.round(x.retardS) + ' s' : '') + (x.gardees ? ' · ' + x.gardees + ' image(s)' : '') + (x.cpu != null ? ' · ' + x.cpu + ' % CPU' : '');
    // One line in the card: its whole text in its title.
    if (e.title !== e.textContent) e.title = e.textContent;
    const img = el.querySelector('img'), a = el.querySelector('a');
    el.dataset.encours = enCours ? '1' : '';
    // Its last picture kept stays on the card (large) until the next.
    el.dataset.garde = !enCours && x.derniere ? '1' : '';
    // The picture ended: shown with its mark until the next one.
    const v = enCours ? 'e' + x.version : x.derniere ? 'd' + x.derniere : '';
    if (el.dataset.v !== v) {
      el.dataset.v = v;
      if (!v) img.removeAttribute('src'); else if (!enCours) img.src = 'sstv/' + enc(x.derniere);
      if (x.derniere && !enCours) a.href = 'sstv/' + enc(x.derniere); else a.removeAttribute('href');
    }
  }
  // Each in its place (PagePc's sxRange): never moved while it lasts.
  if (typeof sxRange === 'function') sxRange();
}
// The pictures arriving, about once a second each, while the SSTV tab is shown (the next only once the last came).
setInterval(function () {
  const box = g('csg'), v = g('v-sstv');
  if (!box || !v || v.hidden || document.hidden) return;
  for (const el of v.querySelectorAll('.csg-c[data-encours="1"]:not(.part)')) {
    const img = el.querySelector('img');
    if (img.dataset.charge === '1') continue;
    img.dataset.charge = '1';
    img.onload = img.onerror = function () { img.dataset.charge = ''; };
    img.src = 'api/sstv/canal/encours.png?id=' + el.dataset.id + '&t=' + Date.now();
  }
}, 1000);
async function csvDiag(on) {
  try { await fetch('api/sstv/canaux/diag?on=' + (on ? 1 : 0), { method: 'POST' }); } catch (x) {}
}
async function csvEcoute(id) {
  let j = null;
  try { j = await (await fetch('api/sstv/canaux/ecoute?id=' + id, { method: 'POST' })).json(); } catch (x) {}
  if (j && j.ok === false && typeof toast === 'function') toast('Canal SSTV : pas fait, ' + (j.erreur || 'raison inconnue'));
  else if (j && j.differe && typeof toast === 'function') toast('Canal SSTV : il finit son image ; le décodeur principal le prendra à sa fin');
  if (typeof sq1Tic === 'function') sq1Tic(true);
}
async function csvFerme(id) {
  try { await fetch('api/sstv/canaux/ferme?id=' + id, { method: 'POST' }); } catch (x) {}
  if (typeof sq1Tic === 'function') sq1Tic(true);
}
"""

    /** Réglages › SSTV: how many channels at once, how much of the transponder is kept. */
    const val REGLAGES = """      <div class="ligne" style="margin-top:8px;flex-wrap:wrap"><span class="petit" title="Quand la recherche sur tout le transpondeur (onglet SSTV › « Chercher le signal » › tout le transpondeur) confirme une image SSTV à plus de 2 kHz du décodeur principal, SatMe ouvre un canal SSTV dessus, avec son propre décodeur, sans toucher au récepteur. Le canal se ferme une minute après la fin de l’image si rien ne suit. Trois au plus (l’onglet SSTV a quatre places, la première au décodeur principal) ; deux au plus pendant un passage où « QO-100 en parallèle » écoute. Réception seule.">Canaux SSTV simultanés (QO-100) :</span>
        <select id="so-canaux" style="flex:none" onchange="soReglage('canaux', this.value)"><option value="0">0 (aucun)</option><option value="1">1</option><option value="2">2</option><option value="3">3</option></select></div>
      <div class="ligne" style="margin-top:2px;flex-wrap:wrap"><span class="petit" title="Le flux du transpondeur entier (500 kHz, 529 200 échantillons IQ 16 bits par seconde) est gardé en mémoire : un canal SSTV qui s’ouvre repart en arrière pour décoder l’en-tête VIS et le début de l’image passés avant la détection, puis rattrape le direct.">Garder les dernières secondes du transpondeur :</span>
        <select id="so-tampon" style="flex:none" onchange="soReglage('tampon', this.value)"><option value="0">non</option><option value="10">10 s</option><option value="30">30 s</option><option value="60">60 s</option><option value="120">2 min</option><option value="180">3 min</option><option value="240">4 min</option></select>
        <span class="petit" id="so-tampon-mo"></span></div>
      <div class="ligne" style="margin-top:2px;flex-wrap:wrap"><label class="petit" title="Diagnostic : à la fermeture de chaque canal SSTV, sa bande de base IQ (11 025 échantillons par seconde autour de son cadran, depuis son départ dans la mémoire du transpondeur) est écrite dans le dossier sstv-canal-iq des données de SatMe (le dernier canal seulement, environ 5 Mo par minute)."><input type="checkbox" id="so-canal-iq" onchange="csvDiag(this.checked)"> Garder l’IQ du dernier canal SSTV (diagnostic)</label></div>
"""

    /** The settings' part of Réglages › SSTV rendered from its JSON ([r] its `reglages`). */
    const val JS_REGLAGES = """
function csvReglages(r) {
  if (r.canaux == null || !g('so-canaux')) return;
  if (document.activeElement !== g('so-canaux')) g('so-canaux').value = String(r.canaux);
  if (document.activeElement !== g('so-tampon')) g('so-tampon').value = String(r.tampon);
  const mo = Math.round(r.tamponMoParS * (r.tampon || 0));
  txt('so-tampon-mo', (r.tampon ? '≈ ' + mo + ' Mo de mémoire (' + String(r.tamponMoParS).replace('.', ',') + ' Mo/s)' : 'les canaux partent du direct') + (r.tamponConseil ? ' — ' + r.tamponConseil : ''));
}
"""
}
