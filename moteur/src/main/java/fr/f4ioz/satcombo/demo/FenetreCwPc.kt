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
 * The **floating « QSO CW » window** of the CW tab, made like the FT4/FT8 QSO window (`#ftv-ov`, [FtVisuelJs]): centred at
 * 18vh, moved by its title bar within the screen, its place kept in localStorage, a double-click on the title bar puts it back.
 *
 * It shows the contact under way in one place: the other station's callsign, the reports (sent ↑, received ↓) and its measured
 * speed, the text decoded live, the message going out (letters gone in grey, letters waiting in bright), the memories 1 to 6
 * (Alt+1 … Alt+6), « même vitesse », « 🎯 se caler », the line of my own echo and a big STOP.
 *
 * Nothing new on the server and no second way to transmit: every button calls the CW tab's own function
 * ([OngletCwPc]: `cw2EnvoieMemoire`, `cw2MemeVitesse`, `cw2Cale`, `cw2Stop`), which sends with the gesture marker to the same
 * routes and guards ([fr.f4ioz.satcombo.pc.CwEmissionPc]). It reads only what the tab already read (`CW2`); its one timer
 * only hides it when the tab is left.
 *
 * Opens on the tab's button, and by itself when a contact begins (a new callsign in {CALL}); × closes it, nothing else stops.
 *
 * [PURES]: functions without DOM, run under node by the tests. Plain constants: no Kotlin template, no JS template literal.
 */
object FenetreCwPc {

    const val CSS = """
  /* The floating « QSO CW » window (FenetreCwPc), made like the FT4/FT8 QSO window. */
  .cwq { position:fixed; left:calc(50% - min(220px, 50vw - 10px)); top:18vh; z-index:60; width:min(440px, calc(100vw - 20px)); border-radius:14px; border:1px solid var(--ligne-forte, var(--bord)); background:var(--carte, var(--s2)); color:var(--texte);
    box-shadow:0 12px 36px rgba(0,0,0,.45); overflow:hidden; animation:ftv-entre .28s ease-out; }
  .cwq[hidden] { display:none; }
  .cwq.tx { border-color:var(--tx); box-shadow:0 12px 36px rgba(0,0,0,.45), 0 0 0 2px color-mix(in srgb, var(--tx) 45%, transparent); }
  .cwq-tete { cursor:move; touch-action:none; user-select:none; display:flex; align-items:center; gap:8px; padding:8px 10px; background:linear-gradient(90deg, color-mix(in srgb, var(--rx) 16%, transparent), transparent); }
  .cwq-id { display:flex; flex-direction:column; min-width:0; flex:1; }
  .cwq-id b { font-size:20px; letter-spacing:.5px; line-height:1.1; color:var(--rx); }
  .cwq-id span { font-size:12px; color:var(--texte-2); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; font-variant-numeric:tabular-nums; }
  .cwq-tete button { padding:0 8px; font-size:16px; line-height:24px; }
  .cwq-corps { padding:6px 12px 10px; display:flex; flex-direction:column; gap:7px; }
  .cwq-texte { font-family:var(--mono); font-size:14px; letter-spacing:.5px; line-height:1.35; max-height:96px; min-height:40px; overflow-y:auto; padding:4px 6px; border-radius:8px; background:var(--creux); word-break:break-word; }
  .cwq-texte .vide { color:var(--texte-3); }
  .cwq-tampon { font-family:var(--mono); font-size:14px; letter-spacing:1px; padding:2px 6px; border-radius:6px; background:var(--creux); min-height:1.4em; max-height:44px; overflow-y:auto; word-break:break-all; }
  .cwq-tampon .vide { color:var(--texte-3); font-family:inherit; letter-spacing:0; font-size:12px; }
  .cwq-mem { display:grid; grid-template-columns:repeat(3, minmax(0, 1fr)); gap:5px; }
  .cwq-mem button { display:flex; flex-direction:column; align-items:flex-start; padding:3px 7px; font-size:12px; min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .cwq-mem button small { font-size:10px; color:var(--texte-3); }
  .cwq-ligne { display:flex; align-items:center; gap:6px; flex-wrap:wrap; }
  .cwq-echo { display:flex; align-items:baseline; gap:6px; font-size:12px; }
  .cwq-echo b.ok { color:var(--ok); } .cwq-echo b.mal { color:var(--warn); }
  .cwq-stop { align-self:stretch; padding:9px 18px; font-size:17px; font-weight:800; background:var(--danger); color:#fff; border:2px solid var(--danger); border-radius:10px; }
  @media (max-width:700px) { .cwq { right:6px; left:6px; top:12vh; width:auto; } .cwq-mem { grid-template-columns:repeat(2, minmax(0, 1fr)); } }
"""

    const val HTML = """
<div class="cwq" id="cwq" hidden role="dialog" aria-labelledby="cwq-ind" aria-live="polite">
  <div class="cwq-tete" id="cwq-tete" data-aptt="cw_q_t_tete" title="Déplacer la fenêtre ; double-clic : la remettre au centre">
    <div class="cwq-id"><b id="cwq-ind">—</b><span id="cwq-sous"></span></div>
    <button type="button" class="discret" onclick="cwqFerme()" data-aptt="cw_q_t_ferme" title="Fermer la fenêtre (rien n’est arrêté)" aria-label="Fermer">×</button>
  </div>
  <div class="cwq-corps">
    <div class="cwq-texte" id="cwq-texte" aria-label="Texte décodé"></div>
    <div class="cwq-tampon" id="cwq-tampon" data-aptt="cw_q_t_tampon" title="Le message qui part : en gris les lettres déjà parties, en clair celles qui restent"><span class="btx-t-parti" id="cwq-parti"></span><span class="btx-t-reste" id="cwq-reste"></span></div>
    <div class="cwq-mem" id="cwq-mem" role="group" aria-label="Mémoires CW (Alt+1 à Alt+6)"></div>
    <div class="cwq-ligne">
      <button type="button" id="cwq-meme-v" hidden onclick="cw2MemeVitesse()" data-aptt="cw_t_meme_v" title="Reprend la vitesse mesurée de la station choisie pour ma vitesse d’émission (un réglage, rien n’est émis)"></button>
      <button type="button" id="cwq-cale" onclick="cwqCale()" data-apt="cw_q_cale" data-aptt="cw_q_t_cale" title="Cale ma montée pour que mon écho tombe sur la note suivie (une fréquence seulement, rien n’est émis)">🎯 se caler</button>
    </div>
    <div class="cwq-echo" id="cwq-echo-l"><span class="petit" data-apt="cw_echo">Écho de soi</span><b id="cwq-echo">–</b><span class="petit" id="cwq-echo-p" style="margin-left:auto"></span></div>
    <button type="button" class="cwq-stop" id="cwq-stop" onclick="cw2Stop()" data-apt="cw_stop" data-aptt="cw_t_stop" title="Coupe la manipulation et relâche le PTT (Échap)">■ STOP</button>
  </div>
</div>
"""

    /** The pure functions (no DOM): the place kept within the screen, the message split into gone and waiting, the opening rule. */
    const val PURES = """
// ------------------------------------------------------------------ the floating « QSO CW » window (FenetreCwPc): pure functions
// The window's top-left corner kept within a W×H screen for its own size w×h.
function cwqBorne(p, w, h, W, H) {
  return { x: Math.max(0, Math.min(W - w, Number(p.x) || 0)), y: Math.max(0, Math.min(H - h, Number(p.y) || 0)) };
}
// What localStorage kept: a place, or null (nothing kept, broken, absurd: the centred default).
function cwqLit(s) {
  try { const p = JSON.parse(s || 'null'); return p && typeof p.x === 'number' && typeof p.y === 'number' && isFinite(p.x) && isFinite(p.y) ? { x: p.x, y: p.y } : null; } catch (x) { return null; }
}
// The message under way: the letters gone ('fait', a beginning of the text) and those still waiting.
function cwqTampon(texte, fait) {
  texte = String(texte || ''); fait = String(fait || '');
  if (!texte) return { partis: '', restants: '' };
  if (texte.indexOf(fait) === 0) return { partis: fait, restants: texte.slice(fait.length) };
  return { partis: fait, restants: '' };
}
// The window's opening: a new callsign in {CALL} is a contact that begins (it opens); the very first look (a page reloaded)
// opens nothing; the same callsign keeps the operator's choice (closed stays closed).
function cwqEtat(E, lui) {
  lui = String(lui || '').trim().toUpperCase();
  if (E.cle === null) return { cle: lui, ferme: E.ferme };
  if (lui && lui !== E.cle) return { cle: lui, ferme: false };
  return { cle: lui, ferme: E.ferme };
}
"""

    const val JS = PURES + """
// ------------------------------------------------------------------ the floating « QSO CW » window (FenetreCwPc)
var CWQ = { cle: null, ferme: true };
var CWQ_POS = null;
try { CWQ_POS = cwqLit(localStorage.getItem('satme-cwq-pos')); } catch (x) { CWQ_POS = null; }
function cwqPose() {
  const ov = g('cwq'); if (!ov) return;
  if (!CWQ_POS) { ov.style.left = ov.style.top = ov.style.right = ov.style.bottom = ''; return; }
  const p = cwqBorne(CWQ_POS, ov.offsetWidth || 440, ov.offsetHeight || 200, innerWidth, innerHeight);
  ov.style.left = p.x + 'px'; ov.style.top = p.y + 'px'; ov.style.right = 'auto'; ov.style.bottom = 'auto';
}
function cwqGarde() { try { if (CWQ_POS) localStorage.setItem('satme-cwq-pos', JSON.stringify(CWQ_POS)); else localStorage.removeItem('satme-cwq-pos'); } catch (x) { /* nothing */ } }
(function () {
  const ov = g('cwq'), t = g('cwq-tete'); if (!ov || !t) return; let d = null;
  t.addEventListener('pointerdown', function (ev) { if (ev.target.closest('button')) return; const r = ov.getBoundingClientRect(); d = { x: ev.clientX - r.left, y: ev.clientY - r.top }; t.setPointerCapture(ev.pointerId); ev.preventDefault(); });
  t.addEventListener('pointermove', function (ev) { if (!d) return; CWQ_POS = cwqBorne({ x: ev.clientX - d.x, y: ev.clientY - d.y }, ov.offsetWidth || 440, ov.offsetHeight || 200, innerWidth, innerHeight); cwqPose(); });
  const fin = function () { if (d) { d = null; cwqGarde(); } };
  t.addEventListener('pointerup', fin); t.addEventListener('pointercancel', fin);
  // Double-click on the title bar: back to the centred default.
  t.addEventListener('dblclick', function (ev) { if (ev.target.closest('button')) return; CWQ_POS = null; cwqPose(); cwqGarde(); });
  window.addEventListener('resize', function () { if (!ov.hidden) cwqPose(); });
})();
/** The tab's button: the window opens (for the contact under way, or empty). */
function cwqOuvre() { CWQ.ferme = false; if (CWQ.cle === null) CWQ.cle = ''; cwqRend(); }
/** ×: the window only; the message, the listening, the contact go on. */
function cwqFerme() { CWQ.ferme = true; g('cwq').hidden = true; }
/** « 🎯 se caler »: the tab's own calage on the note followed; with no note, the tab's « au clic » mode on the waterfall. */
function cwqCale() { const ch = cw2Choisie(cw2Traces()); if (ch) cw2Cale(ch.hz); else cw2CaleMode(); }
function cwqRend() {
  const ov = g('cwq'), t = CW2.tx; if (!ov) return;
  if (t && !t.absent) CWQ = cwqEtat(CWQ, t.lui);
  const montre = !CWQ.ferme && cw2Ouvert() && !!t && !t.absent;
  if (ov.hidden === montre) { ov.hidden = !montre; if (montre) cwqPose(); }
  if (!montre) return;
  const ch = cw2Choisie(cw2Traces()), msg = t.message;
  ov.classList.toggle('tx', t.etat === 'emission');
  txt('cwq-ind', t.lui || cw2T('q_sans', 'QSO CW'));
  const rr = g('cw2-rr') ? g('cw2-rr').value : '';
  txt('cwq-sous', ['↑ ' + (t.rst || '–'), '↓ ' + (rr || '–'), ch && ch.wpm ? ch.wpm + ' WPM' : '', ch ? ch.hz + ' Hz' : ''].filter(function (x) { return x; }).join(' · '));
  // The text decoded live: the same reading as the tab's « Sa station ».
  const T = g('cwq-texte'), bas = T.scrollTop + T.clientHeight >= T.scrollHeight - 8, h = cw2TexteLui().h;
  if (T.dataset.h !== h) { T.dataset.h = h; T.innerHTML = h; if (bas) T.scrollTop = T.scrollHeight; }
  // The message going out: letters gone, letters waiting.
  const tp = msg ? cwqTampon(msg.texte, msg.fait) : { partis: '', restants: '' };
  txt('cwq-parti', tp.partis.slice(-60)); txt('cwq-reste', tp.restants);
  const b = g('cwq-tampon'), vide = b.querySelector('.vide');
  if (!msg && !vide) b.insertAdjacentHTML('beforeend', '<span class="vide">' + esc(cw2T('q_rien_part', 'rien ne part')) + '</span>');
  if (msg && vide) vide.remove();
  // The memories 1 to 6, each the tab's own button (Alt+1 … Alt+6).
  const mem = g('cwq-mem'), cle = (t.memoires || []).slice(0, 6).map(function (m) { return m.nom + '|' + m.texte; }).join('~');
  if (mem.dataset.cle !== cle) {
    mem.dataset.cle = cle;
    mem.innerHTML = (t.memoires || []).slice(0, 6).map(function (m, i) { return '<button type="button" data-n="' + (i + 1) + '" title="' + esc(m.texte) + ' (Alt+' + (i + 1) + ')"><small>Alt+' + (i + 1) + '</small>' + esc(m.nom) + '</button>'; }).join('');
    for (const x of mem.querySelectorAll('button')) x.onclick = function () { cw2EnvoieMemoire(+x.dataset.n); };
  }
  for (const x of mem.querySelectorAll('button')) x.disabled = t.etat === 'desarmee';
  // « même vitesse »: the tab's measured speed of the station chosen.
  const mv = g('cwq-meme-v'); mv.hidden = !CW2.wpmLui;
  if (CW2.wpmLui) mv.textContent = cw2T('meme_v', 'même vitesse') + ' (' + CW2.wpmLui + ' WPM)';
  // My own echo: the tab's line.
  const e = CW2.echo, eb = g('cwq-echo');
  g('cwq-echo-l').hidden = !e || e.absent;
  if (e && !e.absent) {
    eb.textContent = (e.texte || '–') + (e.provisoire ? ' …' : '');
    eb.className = e.recu ? (e.faible ? 'mal' : 'ok') : (e.db != null ? 'mal' : '');
    const p = e.passage;
    txt('cwq-echo-p', p ? p.echos + '/' + p.emissions + ' ' + cw2T('echo_passage', 'écho(s) ce passage') : '');
  }
}
// Alt+1 … Alt+6 while the window is shown: a click on its memory button (not from the QO-100 panel, which has its own).
document.addEventListener('keydown', function (ev) {
  if (!ev.altKey || ev.ctrlKey || ev.metaKey || !/^Digit[1-6]${'$'}/.test(ev.code)) return;
  const ov = g('cwq'); if (!ov || ov.hidden || (ev.target && ev.target.closest && ev.target.closest('#btx'))) return;
  const b = g('cwq-mem').querySelector('button[data-n="' + ev.code.slice(5) + '"]');
  if (b && !b.disabled) { ev.preventDefault(); b.click(); }
});
// A word of the decoded text clicked in the window: the tab's own way to {CALL}.
document.addEventListener('click', function (ev) {
  const w = ev.target && ev.target.closest ? ev.target.closest('#cwq-texte .skc-w, #cwq-texte .cwp-appel') : null;
  if (!w) return;
  const ch = cw2Choisie(cw2Traces());
  cw2Appel(w.textContent, ch ? ch.snr : undefined);
});
// Reading only: the window hides when the CW tab is left (its data come from the tab's own polling).
setInterval(function () { const ov = g('cwq'); if (ov && !ov.hidden && !cw2Ouvert()) ov.hidden = true; }, 1000);
"""
}
