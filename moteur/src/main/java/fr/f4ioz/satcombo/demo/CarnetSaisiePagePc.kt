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
 * The Carnet tab's entry column: the tools shown on demand (CW decoder, CW
 * sending, voice to text, QSL, places, import) so that the entry, the export and the upload hold
 * on one screen; the space bar going from one field to the next; a pasted
 * line shared out between the fields; the Cabrillo export's dialog.
 *
 * The style and the dialog sit at the end of the Carnet view; the script is
 * joined to the Carnet views' code, in the page's own script.
 * Nothing here transmits.
 */
object CarnetSaisiePagePc {

    const val STYLE = """
  .csa-outils { display:flex; flex-wrap:wrap; gap:5px; align-items:center; margin:0 0 10px; }
  .csa-outils button { padding:3px 9px; border-radius:999px; font-size:var(--fs-s); display:inline-flex; gap:6px; align-items:center; }
  .csa-outils button[aria-pressed="true"] { background:var(--cyan); color:var(--sur-vif); border-color:var(--cyan); }
  .csa-outils button i { width:8px; height:8px; border-radius:50%; background:var(--vert); flex:none; }
  .csa-outils button i[hidden] { display:none; }
  .csa-outils[hidden], .csa-outils button[hidden], .csa-o[hidden] { display:none; }
  .csa-touches { margin-left:auto; text-align:right; }
  #v-qo100 .csa-touches { display:none; }
  #v-carnet .csa-exports { flex-wrap:wrap; }
  #cr-profil svg { display:block; }
  #csa-cab { background:var(--carte); color:var(--clair); border:1px solid var(--bord); border-radius:12px; width:min(520px,94vw); }
"""

    const val DIALOGUE = """
<dialog id="csa-cab" aria-labelledby="csa-cab-t">
  <div class="t" id="csa-cab-t">Exporter en Cabrillo</div>
  <div class="petit aide">Le fichier qu'attend le robot d'un concours : une ligne par contact, avec la bande émise (la montée du satellite), le mode, la date et l'heure UTC, les reports et l'échange. L'échange est celui noté dans le contact (n° de série, « Concours / Portable »), sinon le locator à 4 caractères. Relisez l'en-tête du fichier (catégories) avant de l'envoyer.</div>
  <div class="ligne"><span class="petit" style="flex:none">Concours</span><input id="csa-cab-nom" maxlength="40" autocomplete="off" placeholder="le nom donné par le règlement (ARRL-VHF-JUN…)" style="flex:1;text-transform:uppercase" oninput="csaCabLien()"></div>
  <div class="petit" id="csa-cab-quoi" style="margin-top:6px"></div>
  <div class="ligne"><a class="bouton" id="csa-cab-lien" href="#" download>⤓ Télécharger le fichier</a><button type="button" class="discret" style="margin-left:auto" onclick="document.getElementById('csa-cab').close()">Fermer</button></div>
</dialog>
"""

    const val SCRIPT = """
// ------------------------------------------------------------------ Carnet: entry column (tools on demand, space to the next field, Cabrillo)
// The tools of the entry column: shown when asked, remembered; a tool the station does not have hides its button.
const CSA_OUTILS = { cw: 'cw-carte', cwtx: 'cwc-carte', ph: 'ph-carte', qsl: 'c-qsl', lieux: 'lx-carte', import: 'csa-import' };
function csaOuverts() { try { return JSON.parse(localStorage.getItem('carnet-outils') || '{}') || {}; } catch (x) { return {}; } }
function csaOutil(k) {
  const o = csaOuverts(); o[k] = !o[k];
  try { localStorage.setItem('carnet-outils', JSON.stringify(o)); } catch (x) {}
  csaOutilsRend();
}
function csaOutilsRend() {
  const o = csaOuverts(), barre = document.getElementById('csa-outils'); if (!barre) return;
  let vus = 0;
  Object.keys(CSA_OUTILS).forEach(k => {
    const b = barre.querySelector('button[data-o="' + k + '"]'), boite = document.querySelector('.csa-o[data-o="' + k + '"]'), carte = document.getElementById(CSA_OUTILS[k]);
    if (!b || !boite) return;
    const absent = !carte || carte.hidden;
    if (b.hidden !== absent) b.hidden = absent;
    if (!absent) vus++;
    const ouvert = !!o[k];
    if (boite.hidden === ouvert) boite.hidden = !ouvert;
    if (ouvert && carte && carte.tagName === 'DETAILS' && !carte.dataset.csa) { carte.dataset.csa = '1'; carte.open = true; }
    if (b.getAttribute('aria-pressed') !== String(ouvert)) b.setAttribute('aria-pressed', String(ouvert));
    // The green dot: the decoder runs although its window is folded.
    const coche = document.getElementById(k === 'cw' ? 'cw-on' : k === 'ph' ? 'ph-on' : ''), p = b.querySelector('i');
    if (p) { const marche = !!(coche && coche.checked); if (p.hidden === marche) p.hidden = !marche; }
  });
  if (barre.hidden !== !vus) barre.hidden = !vus;
}
// Space: the next field (callsign, locator, report sent, report received, note), its content selected.
// A line pasted in the callsign (« F4XYZ JN18 57 55 portable ») is shared out between the fields.
function csaRepartit(texte) {
  const mots = String(texte).trim().split(/\s+/).filter(Boolean), r = { c: '', l: '', rs: '', rr: '', n: [] };
  mots.forEach((m, i) => {
    const M = m.toUpperCase();
    if (i === 0) r.c = M;
    else if (!r.l && /^[A-R]{2}[0-9]{2}([A-X]{2})?$/.test(M)) r.l = M;
    else if (!r.rs && /^[+-]?[0-9]{1,3}$/.test(m)) r.rs = m;
    else if (!r.rr && /^[+-]?[0-9]{1,3}$/.test(m)) r.rr = m;
    else r.n.push(m);
  });
  return r;
}
(function () {
  const e = id => document.getElementById(id), ordre = ['c-call', 'c-loc', 'c-rs', 'c-rr', 'c-note'];
  ordre.slice(0, 4).forEach((id, i) => {
    const c = e(id); if (!c) return;
    c.addEventListener('keydown', ev => {
      if (ev.key !== ' ' || ev.ctrlKey || ev.altKey || ev.metaKey) return;
      ev.preventDefault();
      const s = e(ordre[i + 1]); if (s) { s.focus(); s.select(); }
    });
  });
  const call = e('c-call');
  if (call) call.addEventListener('paste', ev => {
    const t = (ev.clipboardData || window.clipboardData).getData('text');
    if (!/\S\s+\S/.test(t)) return;
    ev.preventDefault();
    const r = csaRepartit(t);
    call.value = r.c; call.dispatchEvent(new Event('input'));
    if (r.l) { e('c-loc').value = r.l; e('c-loc').dispatchEvent(new Event('input')); }
    if (r.rs) e('c-rs').value = r.rs;
    if (r.rr) e('c-rr').value = r.rr;
    if (r.n.length) e('c-note').value = r.n.join(' ');
  });
  // A card of the column shown or hidden by the station (module, decoder switched on): the bar follows.
  const col = e('csa-col');
  if (col && window.MutationObserver) new MutationObserver(csaOutilsRend).observe(col, { subtree: true, childList: true, attributes: true, attributeFilter: ['hidden'] });
  ['cw-on', 'ph-on'].forEach(id => { const c = e(id); if (c) c.addEventListener('change', () => setTimeout(csaOutilsRend, 0)); });
  csaOutilsRend();
})();
// The Cabrillo export: the ticked contacts when there are some, else the whole log.
function csaCabTs() { return typeof coches !== 'undefined' && coches.size ? [...coches].join(',') : ''; }
function csaCabLien() {
  const ts = csaCabTs();
  document.getElementById('csa-cab-lien').href = 'api/carnet/cabrillo?concours=' + encodeURIComponent(document.getElementById('csa-cab-nom').value.trim()) + (ts ? '&t=' + ts : '');
}
async function csaCabrillo() {
  const d = document.getElementById('csa-cab'), q = document.getElementById('csa-cab-quoi'), ts = csaCabTs();
  csaCabLien(); q.textContent = '';
  if (!d.open) d.showModal();
  let j = null;
  try { j = await (await fetch('api/carnet/cabrillo?bilan=1' + (ts ? '&t=' + ts : ''))).json(); } catch (x) {}
  if (!j) { q.textContent = 'Pas de réponse de SatMe-PC.'; return; }
  q.textContent = (ts ? j.contacts + ' contact' + (j.contacts > 1 ? 's' : '') + ' coché' + (j.contacts > 1 ? 's' : '')
      : 'Tout le carnet : ' + j.contacts + ' contact' + (j.contacts > 1 ? 's' : '') + '. Pour un seul concours, cochez ses contacts dans la liste (filtre, puis la case du haut)') +
    (j.sansEchange ? ' · ' + j.sansEchange + ' sans locator reçu : leur ligne sortira sans échange, à compléter' : '') + '.';
}
"""

    /** Style and dialog, in one piece: the single line the page takes. The script goes with [CarnetVuesJs.CODE]. */
    const val BLOC = "<style>$STYLE</style>$DIALOGUE"
}
