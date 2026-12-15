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
 * The Carnet's CW card: the contact being logged (callsign, report) and the CW memories side by side, so a QSO is
 * keyed and noted in one place. It sends nothing by itself: it fills the CW tab's fields ({LUI}, {RST}) and asks
 * the CW keyer's own send, memory by memory — simulation stays the default, one click is one message, STOP is always here.
 */
object CarnetCwJs {

    const val CSS = """
  #cwc-carte .cwc-mem { display:grid; grid-template-columns:repeat(4, minmax(0,1fr)); gap:4px; margin:6px 0; }
  #cwc-carte .cwc-mem button { padding:4px 4px; font-size:12px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  #cwc-carte .cwc-mem button b { color:var(--gris); margin-right:3px; font-size:10px; }
  #cwc-carte .cwc-etat { font-size:11px; font-weight:700; padding:1px 7px; border-radius:9px; background:var(--s3); }
  #cwc-carte .cwc-etat.armee { background:var(--ambre); color:#000; } #cwc-carte .cwc-etat.emission { background:var(--rose); color:#fff; }
  #cwc-carte .cwc-envoye { font-family:ui-monospace,Consolas,monospace; font-size:13px; letter-spacing:1px; min-height:17px; word-break:break-word; }
"""

    const val HTML = """
    <div id="cwc-slot"><div class="carte" id="cwc-carte" hidden>
      <div class="ligne" style="margin:0"><b>✉ Émettre en CW</b><span class="pw-aff"></span><span class="cwc-etat" id="cwc-etat">indicatif manquant</span><span class="petit" id="cwc-voie"></span>
        <button class="rouge" style="margin-left:auto;padding:3px 9px" onclick="cwcStop()" title="Coupe la manipulation et relâche le PTT (Échap)">STOP</button></div>
      <div class="petit" id="cwc-arm" style="margin-top:3px"></div>
      <div class="cwc-mem" id="cwc-mem"></div>
      <div class="cwc-envoye" id="cwc-envoye"></div>
      <div class="petit" id="cwc-relu"></div>
      <div class="ligne" id="cwc-fin" hidden><span class="petit" id="cwc-fin-t" style="flex:1"></span><button class="primaire" onclick="cwcFinNote()">Noter au carnet</button><button onclick="cwcFinNon()" aria-label="Ne pas noter" title="Ne pas noter">✕</button></div>
      <div class="ligne"><label class="petit" title="Quand le message en cours est fini, le contact (indicatif, locator, reports, note « CW … WPM ») est noté au carnet"><input type="checkbox" id="cwc-noter"> noter le contact à la fin du prochain envoi</label>
        <button class="primaire" style="margin-left:auto" onclick="cwcNote()">Noter ce contact en CW</button></div>
      <div class="petit aide" id="cwc-aide">L'indicatif saisi plus haut devient <b>{LUI}</b> et le report ↑ devient <b>{RST}</b>. Régler les mémoires et la vitesse : onglet <b>CW</b>. En simulation, rien ne part au poste.</div>
      <div class="petit" id="cwc-msg" style="color:var(--ambre)"></div>
    </div></div>
"""

    const val CODE = """
// The Carnet's CW card: the memories of the CW keyer, the callsign and the report of the contact being noted.
var CWC = null, cwcSuivi = 0, cwcAttend = false, cwcFinVu = 0;
async function cwcTic() {
  if (g('v-carnet').hidden) return;
  let j = null; try { j = await (await fetch('api/cw/tx')).json(); } catch (x) { return; }
  CWC = j; cwcRend();
}
function cwcRend() {
  const t = CWC, c = g('cwc-carte');
  if (!t || t.absent) { c.hidden = true; return; }
  c.hidden = false;
  const e = t.etat, p = g('cwc-etat');
  p.className = 'cwc-etat ' + (e === 'emission' ? 'emission' : e === 'armee' ? 'armee' : '');
  p.textContent = e === 'emission' ? 'EN ÉMISSION' + (t.voieSimulee ? ' · simulé' : '') : e === 'armee' ? 'prête' : 'indicatif manquant';
  txt('cwc-voie', t.voieSimulee ? 'simulation' : 'poste');
  txt('cwc-arm', e === 'desarmee' ? 'Indicatif manquant : à renseigner dans Réglages › Station.' : 'Prête pour ' + t.indicatif + ' · ' + t.wpm + ' WPM');
  const m = g('cwc-mem'), cle = t.memoires.map(x => x.nom + '|' + x.texte).join('~') + e;
  if (m.dataset.cle !== cle) {
    m.dataset.cle = cle;
    m.innerHTML = t.memoires.map((x, i) => '<button type="button" data-n="' + (i + 1) + '" title="' + esc(x.texte) + '"' + (e === 'desarmee' ? ' disabled' : '') + '><b>' + (i + 1) + '</b>' + esc(x.nom) + '</button>').join('');
    for (const b of m.querySelectorAll('button')) b.onclick = () => cwcEnvoie(+b.dataset.n);
  }
  const msg = t.message;
  txt('cwc-envoye', msg ? (msg.fait || '') + '▮' : '');
  const h = (t.historique || []).slice(-1)[0];
  txt('cwc-relu', h ? 'Dernier : ' + h.texte + (h.identique ? '  ✓ relu identique' : '  ≠ relu : ' + (h.relu || '?')) : '');
  // After a closing memory (TU, 73, SK): the contact offered to the log, noted only by its button.
  const f = t.finQso;
  g('cwc-fin').hidden = !(f && f.t !== cwcFinVu && Date.now() - f.t < 600000);
  if (!g('cwc-fin').hidden) txt('cwc-fin-t', 'QSO terminé avec ' + f.lui + ' (' + f.rst + ')' + (f.simule ? ' · simulé' : '') + ' — le noter au carnet ?');
  // The contact noted when the message that was running ends.
  if (msg) cwcAttend = cwcAttend || g('cwc-noter').checked;
  else if (cwcAttend) { cwcAttend = false; g('cwc-noter').checked = false; cwcNote(); }
}
async function cwcEnvoie(n) {
  const lui = v('c-call').replace(/[^A-Za-z0-9\/]/g, '').toUpperCase();
  const need = CWC && CWC.memoires[n - 1] && CWC.memoires[n - 1].texte.indexOf('{LUI}') >= 0;
  if (need && !lui) { txt('cwc-msg', 'L’indicatif du correspondant d’abord (en haut du carnet).'); return; }
  // A CW report is 599, not the 59 of the voice form (only while still the default).
  if (g('c-rs').value === '59') g('c-rs').value = '599';
  if (g('c-rr').value === '59') g('c-rr').value = '599';
  await cw2Geste('api/cw/tx/reglage?lui=' + enc(lui) + '&rst=' + enc(v('c-rs')));
  const j = await cw2Geste('api/cw/tx/envoie?m=' + n);
  txt('cwc-msg', j && j.ok === false ? (j.erreur || '') : '');
  if (j && j.ok && g('cwc-noter').checked) cwcAttend = true;
  if (j && j.tx) CWC = j.tx;
  cwcRend();
}
function cwcFinNote() {
  const f = CWC && CWC.finQso; if (!f) return;
  cwcFinVu = f.t; g('cwc-fin').hidden = true;
  if (!v('c-call')) g('c-call').value = f.lui;
  return cwcNote();
}
function cwcFinNon() { const f = CWC && CWC.finQso; if (f) cwcFinVu = f.t; g('cwc-fin').hidden = true; }
async function cwcStop() { cwcAttend = false; await fetch('api/cw/tx/stop', { method: 'POST' }).catch(() => null); cwcTic(); }
function cwcNote() {
  const w = CWC && CWC.wpm ? CWC.wpm : 0, n = g('c-note').value.trim();
  if (!/^CW\b/i.test(n)) g('c-note').value = ('CW ' + (w ? w + ' WPM ' : '') + n).trim();
  return enregistreContact();
}
document.addEventListener('keydown', e => { if (e.key === 'Escape' && CWC && CWC.etat === 'emission') cwcStop(); });
setInterval(cwcTic, 1500); setTimeout(cwcTic, 1800);
"""
}
