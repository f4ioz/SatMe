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
 * « Direct (sans satellite) » on the page ([fr.f4ioz.satcombo.station.ModeDirect], `api/direct`): the button that takes
 * and leaves it (the « Suivi » and « Poste » tabs, the CW tab's header), and one band recalled at the top of the CW,
 * FT8/FT4 and APRS tabs while it is on — the rig's frequency and mode (the dial's own reading), the module's usual
 * frequencies as shortcuts of the dial (one click each, the dial's own route and refusals), the way to the dial, the pass
 * that comes (said, never acted upon) and the way out.
 *
 * Out of the direct mode nothing of it shows but the buttons, and nothing is asked of the server (the state comes with
 * the page's own `api/etat`). Nothing here transmits; the APRS frame of the ground goes through « Trafic satellite »'s
 * own route and guards, one click for one frame.
 *
 * Plain constants: no Kotlin template in here (no dollar sign), and the JS uses no template literals.
 */
object ModeDirectJs {

    const val STYLE = """
  /* ---------------------------------------------------------------- « Direct (sans satellite) » (ModeDirectJs) */
  .drc-b { display:flex; align-items:center; gap:4px 10px; flex-wrap:wrap; margin:0 0 6px; padding:5px 12px; border-radius:var(--r2); font-size:var(--fs-s);
    border:1px solid color-mix(in srgb, var(--warn) 55%, transparent); border-left:4px solid var(--warn); background:color-mix(in srgb, var(--warn) 9%, transparent); }
  .drc-b[hidden] { display:none; }
  .drc-t { font-weight:800; letter-spacing:.4px; color:var(--warn); white-space:nowrap; }
  .drc-f { font-family:var(--mono); font-weight:700; font-variant-numeric:tabular-nums; white-space:nowrap; padding:1px 8px; border-radius:var(--r2); background:var(--s3); }
  .drc-b button { min-height:28px; padding:2px 10px; border-radius:20px; font-size:var(--fs-s); white-space:nowrap; }
  .drc-b button b { font-family:var(--mono); font-weight:600; color:var(--texte-2); margin-left:5px; }
  .drc-b .drc-sortie { margin-left:auto; }
  .drc-b input { min-height:28px; font-size:var(--fs-s); }
  .drc-n { color:var(--texte-2); min-width:0; }
  .drc-l { flex-basis:100%; display:flex; align-items:center; gap:4px 8px; flex-wrap:wrap; min-width:0; }
  .drc-l:empty { display:none; }
  .drc-l.urgent { color:var(--rose); font-weight:700; }
  .drc-l.alerte { color:var(--warn); font-weight:600; }
  .drc-l.fait { color:var(--ok); }
  .drc-bouton[aria-pressed=true] { background:color-mix(in srgb, var(--warn) 22%, transparent); border-color:var(--warn); color:var(--texte); font-weight:700; }
  /* What belongs to a satellite in the CW tab (my own echo, the uplink aligned or held in CW, the pass's report) is put away in direct mode. */
  .drc-direct #cw2-al, .drc-direct #cw2-echo-l, .drc-direct #cw2-bil-ouvre, .drc-direct #cw2-cale-m, .drc-direct #cw2-cale-annule,
  .drc-direct #cw2-cale-msg, .drc-direct .cwp-cale, .drc-direct #cw2-mt-b, .drc-direct #cw2-mt-v { display:none !important; }
  @media (max-width:760px) {
    .drc-b button, .drc-b input { min-height:44px; }
    .drc-b .drc-sortie { margin-left:0; }
  }
"""

    /** The band recalled at the top of a module's tab ([module]: cw, ft, aprs): empty and hidden out of the direct mode. */
    fun bandeau(module: String): String = "<div class=\"drc-b\" data-drc=\"" + module + "\" role=\"status\" hidden></div>"

    /** The button that takes or leaves the direct mode (its text and state are the script's). */
    const val BOUTON = "<button type=\"button\" class=\"drc-bouton\" aria-pressed=\"false\" onclick=\"drcBascule()\" " +
        "title=\"Travailler en terrestre avec le poste (CW, FT4/FT8, APRS) : SatMe-PC ne pilote plus le poste pour un satellite et ne le reprend pas tout seul au prochain passage\">Direct (sans satellite)</button>"

    const val SCRIPT = """
// ---- ModeDirectJs.SCRIPT ----
/** E: the server's last word (api/direct); on: the state as the page's own etat said it; msg: what a gesture answered, by module. */
const DRC = { E: null, on: false, msg: {}, msgMs: 0, note: null, prop: null, minuteur: 0, vu: {} };
function drcEsc(t) { return String(t == null ? '' : t).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
function drcMhz(hz) { const v = Math.round(hz / 10); const m = Math.floor(v / 1e5), r = String(v % 1e5).padStart(5, '0'); return m + ',' + r.slice(0, 3) + ' ' + r.slice(3); }
async function drcAppel(u, methode, geste) {
  try {
    const o = { method: methode || 'GET' };
    if (geste) o.headers = { 'X-SatMe-Geste': 'clic' };
    const r = await fetch(u, o); return r.ok ? await r.json() : null;
  } catch (x) { return null; }
}
async function drcCharge() {
  const j = await drcAppel('api/direct');
  if (j) { DRC.E = j; DRC.on = !!j.direct; }
  drcRend();
}
/** Called with the page's own etat: the state costs nothing out of the direct mode; in it, the band is refreshed every two seconds. */
function drcEtat(on) {
  on = !!on;
  if (on !== DRC.on || (on && !DRC.E)) { DRC.on = on; drcCharge(); }
  if (on && !DRC.minuteur) DRC.minuteur = setInterval(function () { if (DRC.on && !document.hidden) drcCharge(); }, 2000);
  if (!on && DRC.minuteur) { clearInterval(DRC.minuteur); DRC.minuteur = 0; }
}
function drcDit(module, texte, fait) { DRC.msg = { module: module, texte: texte || '', fait: !!fait }; DRC.msgMs = Date.now(); drcRend(); }
/** One click takes the direct mode, one click leaves it (the hand goes back to the pilot). */
async function drcBascule() {
  const j = await drcAppel('api/direct?on=' + (DRC.on ? 0 : 1), 'POST');
  if (!j) return;
  DRC.E = j; DRC.on = !!j.direct; DRC.note = null;
  if (j.ok === false && j.erreur) { if (typeof annonce === 'function') annonce('Mode direct : ' + j.erreur, true); }
  else if (typeof annonce === 'function') annonce(DRC.on ? 'Mode direct : SatMe-PC ne pilote plus le poste pour un satellite' : 'Mode direct quitté : la main est rendue au pilote', false);
  drcRend();
  if (typeof cdCharge === 'function' && typeof CD !== 'undefined') try { cdCharge(); } catch (x) {}
}
/** A shortcut: the dial's own route, its refusals shown as they are. Nothing is set unless this is clicked. */
async function drcVa(module, hz, mode) {
  const j = await drcAppel('api/poste/cadran?a=regle&hz=' + hz + (mode ? '&mode=' + encodeURIComponent(mode) : ''), 'POST');
  if (!j) { drcDit(module, 'pas de réponse du serveur', false); return; }
  // The band asked is held by the other receiver (IC-9700): the dial's own ways out are offered here, one click each, nothing done before.
  DRC.prop = j.ok === false && j.refus === 'manoeuvre' && j.propositions && j.propositions.length ? { module: module, pour: j.pour, hz: hz, mode: mode || '', liste: j.propositions } : null;
  if (j.ok === false) drcDit(module, j.erreur || 'réglage refusé', false);
  else drcDit(module, (j.fait ? j.fait + ' ' : '') + 'Poste réglé sur ' + drcMhz(hz) + ' MHz' + (mode ? ' en ' + mode : '') + '.', true);
  DRC.note = null;
  drcCharge();
}
/** One of the dial's ways out (MAIN and SUB exchanged, or the other receiver moved), then the tuning that was asked. */
async function drcManoeuvre(i) {
  const p = DRC.prop; if (!p || !p.liste[i]) return;
  const j = await drcAppel('api/poste/cadran?a=manoeuvre&m=' + p.liste[i].m + '&pour=' + encodeURIComponent(p.pour || '') + '&hz=' + p.hz + (p.mode ? '&mode=' + encodeURIComponent(p.mode) : ''), 'POST');
  DRC.prop = null;
  if (!j) drcDit(p.module, 'pas de réponse du serveur', false);
  else if (j.ok === false) drcDit(p.module, j.erreur || 'manœuvre refusée', false);
  else drcDit(p.module, (j.fait ? j.fait + ' ' : '') + 'Poste réglé sur ' + drcMhz(p.hz) + ' MHz' + (p.mode ? ' en ' + p.mode : '') + '.', true);
  drcCharge();
}
function drcCadran() { if (typeof vue === 'function') vue('poste'); }
/** A skimmer's note clicked in direct mode: the decoder locks on it (the tab's own click), and the dial that would bring it to the pitch is offered. */
async function drcNote(hz) {
  const j = await drcAppel('api/direct?note=' + hz, 'POST');
  DRC.note = j && j.note && j.note.vers ? j.note : null;
  drcRend();
}
async function drcChemin() {
  const el = document.getElementById('drc-chemin'); if (!el) return;
  const j = await drcAppel('api/direct?chemin=' + encodeURIComponent(el.value), 'POST');
  if (j) DRC.E = j;
  drcDit('aprs', j && j.ok === false ? j.erreur : 'chemin gardé : ' + ((j && j.cheminAprs) || 'aucun relais (portée directe)'), !(j && j.ok === false));
}
/** One APRS frame on the ground: one click, through « Trafic satellite »'s own route and guards (this PC's page only). */
async function drcAprs(type, pos) {
  const d = document.getElementById('drc-aprs-dest'), m = document.getElementById('drc-aprs-msg');
  let q = 'joue=1&aprsDirect=' + type + '&pos=' + (pos || 'aucune');
  if (type === 'message') q += '&dest=' + encodeURIComponent(d ? d.value.trim() : '') + '&texte=' + encodeURIComponent(m ? m.value : '');
  if (typeof txPeutDemarrer === 'function' && !(await txPeutDemarrer())) return;
  const j = await drcAppel('api/trafic-sat?' + q + '&client=' + (typeof TX_CLIENT !== 'undefined' ? TX_CLIENT : ''), 'POST', true);
  if (j && j.ok === false) drcDit('aprs', 'Refusé : ' + (j.erreur || 'émission refusée'), false);
  else if (j) { drcDit('aprs', type === 'message' ? 'message envoyé (une trame)' : 'balise envoyée (une trame)', true); if (m && type === 'message') m.value = ''; }
  else drcDit('aprs', 'pas de réponse du serveur', false);
}
function drcCorps(module, E) {
  const lu = E.hz ? drcMhz(E.hz) + ' MHz' + (E.mode ? ' · ' + E.mode : '') : (E.connecte ? 'fréquence non lue' : 'poste non connecté');
  let h = '<b class="drc-t">MODE DIRECT</b><span class="drc-n">sans satellite</span><span class="drc-f" title="La fréquence et le mode du poste, lus par le cadran">' + drcEsc(lu) + '</span>';
  const r = (E.raccourcis && E.raccourcis[module]) || [];
  for (let i = 0; i < r.length; i++)
    h += '<button type="button" data-drc-hz="' + r[i].hz + '" data-drc-mode="' + drcEsc(r[i].mode || '') + '" title="' + drcEsc((r[i].quoi || r[i].nom) + ' : règle le poste (un clic du cadran)') + '">' + drcEsc(r[i].nom) + '<b>' + drcMhz(r[i].hz).slice(0, -3) + '</b></button>';
  h += '<button type="button" data-drc-cadran="1" title="Ouvre le cadran manuel du poste (onglet Poste) : fréquence, mode, bandes, mémoires">Cadran…</button>';
  // The pass that comes: its time while it is far (on the band's own line), the question on a line of its own when near; SatMe-PC never takes the rig back by itself.
  if (E.avis && !E.avis.urgent) h += '<span class="drc-n">' + drcEsc(E.avis.texte) + '</span>';
  h += '<button type="button" class="drc-sortie" data-drc-quitte="1" title="Rend la main au pilote : SatMe-PC règle de nouveau le poste pour le satellite suivi">Quitter le mode direct</button>';
  if (E.avis && E.avis.urgent) h += '<span class="drc-l urgent">🛰 ' + drcEsc(E.avis.texte) + '</span>';
  if (E.alerte) h += '<span class="drc-l alerte">⚠ ' + drcEsc(E.alerte) + '</span>';
  else if (E.dit) h += '<span class="drc-l">' + drcEsc(E.dit) + '</span>';
  if (module === 'cw') {
    h += '<span class="drc-l">' + drcEsc(E.motFiltre || '') + (E.son === 'sdr' ? ' Le son vient de la clé SDR : sa largeur d’écoute fait de même.' : '') + ' Un clic sur une note cale le décodeur dessus.</span>';
    if (DRC.note) h += '<span class="drc-l">Note à ' + Math.round(DRC.note.hz) + ' Hz : <button type="button" data-drc-hz="' + DRC.note.vers + '" data-drc-mode="">Régler le poste sur ' + drcMhz(DRC.note.vers) + ' MHz</button><span class="drc-n">(elle s’entendra à ' + DRC.note.ton + ' Hz)</span></span>';
  } else if (module === 'ft') {
    h += '<span class="drc-l">Terrestre : sur la fréquence du poste, contact noté sans satellite. Une station déjà contactée ou appelée dans l’heure est signalée avant de la rappeler.</span>';
  } else if (module === 'aprs') {
    h += '<span class="drc-l"><label for="drc-chemin">Chemin</label><input id="drc-chemin" style="width:150px" maxlength="24" value="' + drcEsc(E.cheminAprs || '') + '" placeholder="aucun relais" title="Les relais demandés, deux au plus (WIDE1-1,WIDE2-1) ; vide : portée directe">' +
      '<button type="button" data-drc-chemin="1">Garder</button>' +
      '<button type="button" data-drc-aprs="position" data-drc-pos="floue" title="Une trame de position floue (moins de 500 m), un clic = une trame">Balise (position floue)</button>' +
      '<button type="button" data-drc-aprs="position" data-drc-pos="exacte" title="Une trame de position exacte, un clic = une trame">Balise (position exacte)</button>' +
      '<input id="drc-aprs-dest" style="width:90px" maxlength="9" placeholder="à (indicatif)"><input id="drc-aprs-msg" style="flex:1;min-width:110px" maxlength="67" placeholder="message">' +
      '<button type="button" data-drc-aprs="message">Message</button></span>' +
      (E.aprsEcoute ? '' : '<span class="drc-l"><button type="button" data-drc-ecoute="1" title="Démarre le décodeur APRS (AFSK 1200 bauds) : un seul module à la fois sur le poste, qui passe en FM">Écouter l’APRS</button><span class="drc-n">le décodeur APRS est à l’arrêt</span></span>') +
      (E.posteAprs ? '<span class="drc-l ' + (E.posteAprs.fait ? 'fait' : 'alerte') + '">' + drcEsc(E.posteAprs.texte) + '</span>' : '') +
      '<span class="drc-l' + (E.refusAprs ? ' alerte' : '') + '">' + drcEsc(E.refusAprs ? 'Émission APRS : ' + E.refusAprs : 'Un clic, une trame, depuis cette page : aucune balise automatique. L’APRS par satellite (ARISS) attend la sortie du mode direct.') + '</span>';
  }
  if (DRC.msg && DRC.msg.module === module && DRC.msg.texte && Date.now() - DRC.msgMs < 15000)
    h += '<span class="drc-l ' + (DRC.msg.fait ? 'fait' : 'alerte') + '">' + drcEsc(DRC.msg.texte) + '</span>';
  if (DRC.prop && DRC.prop.module === module)
    h += '<span class="drc-l">' + DRC.prop.liste.map(function (x, i) { return '<button type="button" data-drc-prop="' + i + '">' + drcEsc(x.texte) + '</button>'; }).join('') + '</span>';
  return h;
}
function drcRend() {
  const E = DRC.E, on = DRC.on && E && E.direct;
  document.querySelectorAll('.drc-bouton').forEach(function (b) {
    // The page served by the phone has no rig of SatMe-PC's to work on the ground: no button there.
    if (typeof window !== 'undefined' && window.SATME_TELEPHONE) { b.hidden = true; return; }
    b.setAttribute('aria-pressed', on ? 'true' : 'false');
    b.textContent = on ? 'Quitter le mode direct' : 'Direct (sans satellite)';
  });
  const cw = document.getElementById('v-cw'); if (cw) cw.classList.toggle('drc-direct', !!on);
  document.querySelectorAll('.drc-b[data-drc]').forEach(function (b) {
    const module = b.dataset.drc;
    if (!on) { if (!b.hidden) { b.hidden = true; b.innerHTML = ''; DRC.vu[module] = ''; } return; }
    // A field being typed in is left alone: the band is drawn again once it loses the focus.
    if (b.contains(document.activeElement) && document.activeElement.tagName === 'INPUT') return;
    const h = drcCorps(module, E);
    if (DRC.vu[module] !== h) { DRC.vu[module] = h; b.innerHTML = h; }
    b.hidden = false;
  });
}
drcRend();
document.addEventListener('click', function (ev) {
  const t = ev.target && ev.target.closest ? ev.target : null; if (!t) return;
  const b = t.closest('.drc-b button');
  if (b) {
    const module = b.closest('.drc-b').dataset.drc;
    if (b.dataset.drcHz) drcVa(module, +b.dataset.drcHz, b.dataset.drcMode || '');
    else if (b.dataset.drcProp) drcManoeuvre(+b.dataset.drcProp);
    else if (b.dataset.drcCadran) drcCadran();
    else if (b.dataset.drcQuitte) drcBascule();
    else if (b.dataset.drcChemin) drcChemin();
    else if (b.dataset.drcAprs) drcAprs(b.dataset.drcAprs, b.dataset.drcPos);
    else if (b.dataset.drcEcoute) drcAppel('api/son/options?aprs=1', 'POST').then(function (j) { if (j && j.ok === false && j.erreur) drcDit('aprs', j.erreur, false); drcCharge(); });
    return;
  }
  // A note of the skimmer's list (the CW tab locks its decoder on it by itself).
  const l = t.closest('#cw2-liste .cwp-l');
  if (l && DRC.on && l.dataset.hz) drcNote(+l.dataset.hz);
});
"""
}
