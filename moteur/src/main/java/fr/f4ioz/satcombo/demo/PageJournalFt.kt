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
 * The journal page's FT8/FT4 panel ([PageJournal]): the pass shown's
 * messages received up to the replay's time, laid over the view where the
 * mouse or a finger put it, sized by its corner (its font following its
 * width), more or less visible — the same numbers as the station's videos
 * (`JournalFt.mise`, `PanneauFtPc`), so the file shows what the page did.
 * Kept with each pass (`/ft/choix`); read again from the recording on
 * SatMe-PC (`/ft/redecode`).
 */
object PageJournalFt {

    const val CSS = """
  /* The FT8/FT4 messages over the replay: dragged, sized by their corner, as visible as the slider says. */
  #cadreFt { position:absolute; z-index:3; display:none; cursor:move; touch-action:none; user-select:none; border-radius:.5em; overflow:hidden;
    font-family:ui-monospace,Consolas,monospace; color:#E8F0F7; }
  #cadreFt::before { content:''; position:absolute; inset:0; background:rgba(5,10,16,.82); border:1px solid rgba(63,224,200,.47); border-radius:inherit; opacity:var(--ftop, .85); }
  #cadreFt .ftT, #cadreFt .ftL { position:relative; opacity:var(--ftop, .85); pointer-events:none; }
  #cadreFt .ftT { font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif; font-weight:700; color:#3FE0C8; white-space:nowrap; font-size:.95em; }
  #cadreFt .ftL > div { display:flex; white-space:nowrap; overflow:hidden; }
  #cadreFt .ftL .h { color:#9AA7B4; white-space:pre; }
  #cadreFt .ftL .x { flex:1; min-width:0; overflow:hidden; text-overflow:ellipsis; }
  #cadreFt .ftL .dr { margin-left:.5em; font-family:Drapeaux,system-ui,sans-serif; color:#9AA7B4; }
  #cadreFt .ftL .c .x { color:#7CE38B; } #cadreFt .ftL .q .x { color:#FF4FA3; } #cadreFt .ftL .mi .x { color:#FF6B6B; font-weight:700; }
  #cadreFt:hover, #cadreFt.prise { outline:1px dashed rgba(255,255,255,.75); outline-offset:2px; }
  #cadreFt .poignee { position:absolute; right:0; bottom:0; width:14px; height:14px; background:var(--cyan); border:2px solid #0B1016; border-radius:3px; cursor:nwse-resize; display:none; }
  #cadreFt:hover .poignee, #cadreFt.prise .poignee { display:block; }
  #cadreFt .auto { position:absolute; right:3px; top:3px; font-size:10px; font-family:system-ui,sans-serif; padding:1px 6px; background:rgba(5,10,16,.85); display:none; }
  #cadreFt.manuel:hover .auto { display:block; }
  .ft-bloc .s-curseur input { width:140px; }
  /* The digital zones (SatMe-PC): violet on the timeline, listed in Options with their decodes. */
  .num-zone { cursor:pointer; border-radius:5px; padding:1px 4px; }
  .num-zone.choisie { background:rgba(157,107,255,.18); outline:1px solid rgba(157,107,255,.6); }
  .num-lignes { max-height:180px; overflow:auto; font-family:ui-monospace,Consolas,monospace; font-size:.88em; margin:4px 0; }
  .num-lignes .h { color:#9AA7B4; white-space:pre; }
  .dlg-lia { width:min(1100px, 96vw); max-height:86vh; padding:0; border:1px solid var(--bord); border-radius:10px; background:var(--fond, #0B1016); color:var(--clair, #E8F0F7); }
  .dlg-lia::backdrop { background:rgba(0,0,0,.55); }
  .dlg-lia .lia-tete { display:flex; align-items:center; gap:8px; padding:8px 12px; border-bottom:1px solid var(--bord); }
  .dlg-lia .lia-tete b { flex:1; }
  .dlg-lia .lia-corps { max-height:calc(86vh - 52px); overflow:auto; padding:6px 12px 12px; }
  .dlg-lia table { width:100%; border-collapse:collapse; font-size:12px; margin:4px 0 12px; }
  .dlg-lia th { text-align:left; cursor:pointer; color:var(--gris, #9AA7B4); font-weight:600; padding:3px 6px; border-bottom:1px solid var(--bord); white-space:nowrap; }
  .dlg-lia td { padding:2px 6px; border-bottom:1px solid rgba(128,128,128,.15); white-space:nowrap; }
  .dlg-lia tr.moi td { color:#FF6B6B; font-weight:700; }
  .dlg-lia .ok { color:#5BD68A; } .dlg-lia h4 { margin:8px 0 2px; font-size:13px; }
"""

    const val JS = """
// ------------------------------------------------------------ the FT8/FT4 messages over the replay
// The pass shown's messages received up to the replay's time (a slot's once it is over), in a panel placed with
// the mouse or a finger (shares of the view as the SSTV picture: left, top, width, height), its font following its
// width as in the files (JournalFt.mise), more or less visible; kept with the pass (each pass of a session), and
// sent with the files so the video shows the same.
const FT_DEFAUT = { x: .02, y: .30, l: .42, h: .42 };
let ftCle = '', ftMsg = '';
function ftMise(l, h) {
  const p = Math.max(5, l / 34 * 1.65), ligne = p * 1.32, marge = p * .45, titre = p * 1.45;
  return { p: p, ligne: ligne, marge: marge, titre: titre, n: Math.max(0, Math.floor((h - 2 * marge - titre) / ligne)) };
}
function ftLisCadre(s) { const v = String(s || '').split(',').map(x => x.trim() === '' ? NaN : +x); return v.length === 4 && v.every(isFinite) ? { x: v[0], y: v[1], l: v[2], h: v[3] } : null; }
function ftTexteCadre(c) { return c ? [c.x, c.y, c.l, c.h].map(v => v.toFixed(4)).join(',') : 'auto'; }
function ftAff() { return (P && P.ftAff) || { aff: true, cadre: '', op: 85, haut: false }; }
function ftPlace(c, w, h) {
  const l = Math.max(.15, Math.min(1, c.l)) * w, hh = Math.max(.08, Math.min(1, c.h)) * h;
  return { x: Math.max(0, Math.min(w - l, c.x * w)), y: Math.max(0, Math.min(h - hh, c.y * h)), l: l, h: hh };
}
function ftBorne(r, v) { const c = ftPlace({ x: r.x / v.w, y: r.y / v.h, l: r.l / v.w, h: r.h / v.h }, v.w, v.h); return { x: c.x / v.w, y: c.y / v.h, l: c.l / v.w, h: c.h / v.h }; }
function ftDuree(m) { return String(m).toUpperCase() === 'FT4' ? 7500 : 15000; }
function ftHeure(tt) { const d = new Date(tt); return p2(d.getUTCHours()) + ':' + p2(d.getUTCMinutes()) + ':' + p2(d.getUTCSeconds()); }
/** Those shown at [tt]: their slot over, the [n] newest, the newest at the top or the bottom. */
function ftVisibles(l, tt, n, haut) {
  if (n <= 0) return [];
  const vus = l.filter(d => d.t + ftDuree(d.m) <= tt).sort((a, b) => a.t - b.t || b.db - a.db).slice(-n);
  return haut ? vus.sort((a, b) => b.t - a.t || b.db - a.db) : vus;
}
function majFt() {
  const e = g('ecran'); if (!e) return;
  let o = g('cadreFt');
  const a = ftAff(), v = P && P.ft && P.ft.length && a.aff ? vueSstv() : null;
  if (!v) { if (o) o.style.display = 'none'; return; }
  if (!o) {
    o = el('div', { id: 'cadreFt', title: T.ft_cadre_aide }, [el('div', { class: 'ftT' }), el('div', { class: 'ftL' }),
      el('button', { class: 'auto discret', text: T.ft_defaut }), el('div', { class: 'poignee' })]);
    e.appendChild(o); installeFt(o);
  }
  const r = ftPlace(ftLisCadre(a.cadre) || FT_DEFAUT, v.w, v.h), m = ftMise(r.l, r.h);
  Object.assign(o.style, { display: 'block', left: (v.x + r.x) + 'px', top: (v.y + r.y) + 'px', width: r.l + 'px', height: r.h + 'px',
    fontSize: m.p + 'px', padding: m.marge + 'px' });
  o.style.setProperty('--ftop', String(Math.max(0, Math.min(100, a.op)) / 100));
  o.classList.toggle('manuel', !!a.cadre);
  const vus = ftVisibles(P.ft, t, m.n, a.haut), nb = P.ft.filter(d => d.t + ftDuree(d.m) <= t).length;
  const cle = P.id + '|' + nb + '|' + m.n + '|' + a.haut + '|' + m.p.toFixed(2);
  if (cle === ftCle) return; ftCle = cle;
  const [ti, li] = o.children;
  ti.style.height = ti.style.lineHeight = m.titre + 'px';
  ti.textContent = [...new Set(P.ft.map(d => String(d.m).toUpperCase()))].sort().join(' · ') + ' · ' + nb + ' · UTC';
  li.innerHTML = '';
  vus.forEach(d => li.appendChild(el('div', { class: d.mi ? 'mi' : d.q ? 'q' : d.c ? 'c' : '', style: 'height:' + m.ligne + 'px;line-height:' + m.ligne + 'px',
    title: [d.py, d.hz + ' Hz', 'dt ' + d.dt].filter(x => x).join(' · ') }, [
    el('span', { class: 'h', text: ftHeure(d.t) + ' ' + String(d.db).padStart(3, ' ') + ' ' }), el('span', { class: 'x', text: d.x }),
    el('span', { class: 'dr', text: d.dr || d.iso || '' })])));
}
/** The panel's choices changed: on every pass of the editor here, kept with them on the station. */
function ftChange(q, envoi) {
  if (!S) return;
  S.ps.forEach(x => { x.ftAff = Object.assign({}, x.ftAff || ftAff(), q); });
  ftCle = ''; majFt();
  if (envoi === false) return;
  const a = ftAff(), b = v => v ? '1' : '0';
  envoie('/ft/choix', { ids: S.ids.join(','), id: P.id, ft: b(a.aff), ftCadre: a.cadre || 'auto', ftOpacite: a.op, ftOrdre: a.haut ? 'haut' : 'bas' }).catch(() => {});
}
/** What the files are told of it (the session's other passes shown the same). */
function paramsFt() { const a = ftAff(); return { ft: a.aff ? '1' : '0', ftCadre: a.cadre || 'auto', ftOpacite: a.op, ftOrdre: a.haut ? 'haut' : 'bas' }; }
function installeFt(o) {
  let pres = null, minuteur = 0;
  const ici = v => ftPlace(ftLisCadre(ftAff().cadre) || FT_DEFAUT, v.w, v.h);
  o.addEventListener('pointerdown', ev => {
    if (ev.target.classList.contains('auto')) return;
    ev.preventDefault(); ev.stopPropagation(); const v = vueSstv(); if (!v) return;
    o.setPointerCapture(ev.pointerId); o.classList.add('prise');
    pres = { x: ev.clientX, y: ev.clientY, r: ici(v), v: v, taille: ev.target.classList.contains('poignee') };
  });
  o.addEventListener('pointermove', ev => {
    if (!pres) return; const dx = ev.clientX - pres.x, dy = ev.clientY - pres.y, r = pres.r, v = pres.v;
    // The corner: width and height each their own way, from the top left; elsewhere the whole panel moves.
    const n = pres.taille ? { x: r.x, y: r.y, l: Math.max(20, r.l + dx), h: Math.max(20, r.h + dy) } : { x: r.x + dx, y: r.y + dy, l: r.l, h: r.h };
    ftChange({ cadre: ftTexteCadre(ftBorne(n, v)) }, false);
  });
  const lache = () => { if (!pres) return; pres = null; o.classList.remove('prise'); ftChange({}); };
  o.addEventListener('pointerup', lache); o.addEventListener('pointercancel', lache);
  o.addEventListener('wheel', ev => {
    ev.preventDefault(); const v = vueSstv(); if (!v) return;
    const r = ici(v), k = ev.deltaY > 0 ? 1 / 1.1 : 1.1, l = r.l * k, h = r.h * k;
    ftChange({ cadre: ftTexteCadre(ftBorne({ x: r.x + (r.l - l) / 2, y: r.y + (r.h - h) / 2, l: l, h: h }, v)) }, false);
    clearTimeout(minuteur); minuteur = setTimeout(() => ftChange({}), 300);
  }, { passive: false });
  o.querySelector('.auto').addEventListener('click', ev => { ev.stopPropagation(); ftChange({ cadre: '' }); });
}
/** The Options tab's block: shown, how visible, which way; reading the recording again (SatMe-PC). */
function blocFt(p) {
  if (!S || !P) return;
  const avec = S.ps.some(q => q.ft && q.ft.length), relire = !!(window.SATME_PC && P.sons.length);
  if (!avec && !relire) return;
  const b = el('div', { class: 'ft-bloc' });
  b.appendChild(titreBloc(T.ft_titre));
  if (avec) {
    const a = ftAff();
    const k = el('input', { type: 'checkbox', id: 'ftAffiche' }); k.checked = !!a.aff;
    k.addEventListener('change', () => ftChange({ aff: k.checked }));
    b.appendChild(el('label', { class: 'rangee' }, [k, el('span', { text: T.ft_afficher + ' (' + tf('ft_n', P.ft.length) + ')' })]));
    const val = el('b', { text: a.op + ' %' });
    const r = el('input', { type: 'range', min: 0, max: 100, step: 5, value: a.op, id: 'ftVisibilite' });
    r.addEventListener('input', () => { val.textContent = r.value + ' %'; ftChange({ op: +r.value }, false); });
    r.addEventListener('change', () => ftChange({ op: +r.value }));
    const o = el('select', { onchange: ev => ftChange({ haut: ev.target.value === 'haut' }) },
      [['bas', T.ft_bas], ['haut', T.ft_haut]].map(c => el('option', { value: c[0], text: c[1] })));
    o.value = a.haut ? 'haut' : 'bas';
    b.appendChild(el('div', { class: 'commandes' }, [el('label', { class: 's-curseur' }, [el('span', { text: T.ft_visibilite }), r, val]),
      el('label', { class: 's-curseur' }, [el('span', { text: T.ft_ordre }), o])]));
    b.appendChild(el('div', { class: 'aide', text: T.ft_aide }));
  } else b.appendChild(el('div', { class: 'aide', text: T.ft_aucun }));
  if (avec) ftSite(b);
  if (relire) {
    // Both by default: after the fact, which one was on the air is rarely known (RS-44, 27 October 2026: FT4 read as FT8).
    const m = el('select', {}, [['FT4+FT8', T.ft_deux], ['FT8', 'FT8'], ['FT4', 'FT4']].map(x => el('option', { value: x[0], text: x[1] })));
    const z = el('span', { class: 'aide', text: ftMsg });
    const bt = el('button', { class: 'discret', text: T.ft_redecoder, title: T.ft_redecode_aide, onclick: () => ftRedecode(m.value, z, bt) });
    b.appendChild(el('div', { class: 'rangee' }, [m, bt, z]));
  }
  p.appendChild(b);
}
/**
 * SatMe-PC only: « Envoyer vers le site » for this pass's FT4 / FT8 messages (the kind `ft8-passage` of « Publication web »,
 * the same as the 🌐 of the FT8 tab's list), when the module is on, the site set and the kind not « Jamais ».
 */
async function ftSite(b) {
  if (!window.SATME_PC || !P) return;
  const id = P.id;
  let S2 = null; try { S2 = await (await fetch(base + '/api/site')).json(); } catch (x) {}
  if (!S2 || !S2.ok || !S2.module || !S2.configure || (S2.modes || {})['ft8-passage'] === 'jamais' || !P || P.id !== id) return;
  const dit = el('span', { class: 'aide' });
  const bt = el('button', { text: '🌐 Envoyer ce passage FT4/FT8 vers le site' });
  bt.onclick = async () => {
    bt.disabled = true; dit.textContent = '…';
    let j = null;
    try { j = await (await fetch(base + '/api/site/publie', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: 'type=ft8-passage&ref=' + encodeURIComponent(id) })).json(); } catch (x) {}
    dit.textContent = j ? (j.ok ? '🌐 ' + j.message : '✗ ' + (j.erreur || T.echec)) : '✗ ' + T.echec;
    bt.disabled = false;
  };
  b.appendChild(el('div', { class: 'rangee', style: 'margin-top:6px' }, [bt, dit]));
}
async function ftRedecode(mode, z, bt) {
  if (!P) return; const id = P.id;
  bt.disabled = true; z.textContent = tf('ft_en_cours', 0);
  let j = null; try { j = await lire('/ft/redecode', { id: id, mode: mode }); } catch (e) {}
  if (!j || !j.ok) { z.textContent = T.echec; bt.disabled = false; return; }
  while (true) {
    await new Promise(r => setTimeout(r, 800));
    let e = null; try { e = await lire('/travail', { n: j.travail }); } catch (x) { z.textContent = T.echec; bt.disabled = false; return; }
    if (!e.fini) { z.textContent = tf('ft_en_cours', Math.round(e.progres * 100)); continue; }
    ftMsg = e.trouves >= 0 ? tf('ft_trouves', e.trouves) : T.echec;
    if (S && P && P.id === id) rechargeEditeur(); else { z.textContent = ftMsg; bt.disabled = false; }
    return;
  }
}

// ------------------------------------------------------------ the digital zones (SatMe-PC)
// Where the recordings hold FT4, FT8 or other narrow bursts (ZonesNumeriques on the station): violet on the timeline,
// labelled; a click in one chooses it (its strip opens it in Options); there, read now by both decoders, the messages
// listed with their times and kept with the pass; « Rechercher le numérique » scans the recordings again and reads every
// zone; the pass's messages then go to the web site as the FT8 tab's 🌐 (« Publication web », by hand).
// The voices found with them (« PHONIE ») are a green strip under the violet ones, not a zone to read.
const NUM_COUL = '#9D6BFF', VOIX_COUL = '#7CE38B', GEN_COUL = '#7FD0FF';
/** A GENESIS satellite's bursts (its frames, read by its own decoder): blue, not violet, nothing for FT4/FT8 to read. */
function numGenesis(z) { return /^GENESIS/.test(z.m || ''); }
function numCoul(z) { return numGenesis(z) ? GEN_COUL : NUM_COUL; }
let numZones = [], numVoix = [], numSel = null, numLignes = null, numMsg = '', numId = '';
/** The station's zones split: the digital ones (to read) and the voices (drawn only). */
function numRange(a) { numZones = a.filter(z => z.m !== 'PHONIE'); numVoix = a.filter(z => z.m === 'PHONIE'); }
function numPasse(id) {
  if (id !== numId) { numId = id; numZones = []; numVoix = []; numSel = null; numLignes = null; numMsg = ''; }
  if (!window.SATME_PC) return;
  lire('/numerique', { id: id }).then(a => {
    if (!P || P.id !== id || !Array.isArray(a)) return;
    numRange(a); if (numSel) numSel = numZones.find(z => z.de === numSel.de) || null;
    dessineFrise(); if (onglet === 'options') panneau();
  }).catch(() => {});
}
function numDessine(x, w, h) {
  numVoix.forEach(z => {
    const a = tx(z.de, w), b = tx(z.a, w); if (b < 0 || a > w) return;
    const l = Math.max(3, b - a);
    x.fillStyle = VOIX_COUL; x.fillRect(a, 45, l, 10);
    if (l > 30) {
      x.save(); x.beginPath(); x.rect(a, 44, l, 12); x.clip();
      x.fillStyle = '#0B1016'; x.font = 'bold 9px system-ui'; x.textAlign = 'left';
      x.fillText(T.cu_phonie, a + 3, 53.5); x.restore();
    }
  });
  numZones.forEach(z => {
    const a = tx(z.de, w), b = tx(z.a, w); if (b < 0 || a > w) return;
    const l = Math.max(3, b - a), choisie = !!(numSel && numSel.de === z.de);
    const gen = numGenesis(z);
    x.fillStyle = gen ? (choisie ? 'rgba(127,208,255,.20)' : 'rgba(127,208,255,.08)') : (choisie ? 'rgba(157,107,255,.22)' : 'rgba(157,107,255,.10)'); x.fillRect(a, 4, l, h - 20);
    x.fillStyle = numCoul(z); x.fillRect(a, 45, l, 10);
    if (choisie) { x.strokeStyle = numCoul(z); x.lineWidth = 1.5; x.strokeRect(a + .75, 4.75, l - 1.5, h - 21.5); }
    if (l > 24) {
      x.save(); x.beginPath(); x.rect(a, 44, l, 12); x.clip();
      x.fillStyle = '#0B1016'; x.font = 'bold 9px system-ui'; x.textAlign = 'left';
      x.fillText(z.l + (l > 80 ? ' · ' + tf('num_salves', z.n) : ''), a + 3, 53.5); x.restore();
    }
  });
}
function numA(tt) { return numZones.find(z => tt >= z.de && tt <= z.a) || null; }
/** A click on the timeline at [tt], [y] px down: in a zone, it is chosen; on its strip, Options opens on it (true: no seek). */
function numClic(tt, y) {
  const z = numA(tt); if (!z) return false;
  if (!numSel || numSel.de !== z.de) { numSel = z; numLignes = null; }
  dessineFrise();
  if (y >= 42 && y <= 58) { onglet = 'options'; panneau(); const b = g('numBloc'); if (b) b.scrollIntoView({ block: 'nearest' }); return true; }
  if (onglet === 'options') panneau();
  return false;
}
/** A station's background work followed (« /travail »), [z] saying how far; [fin] with its last word. */
async function numSuit(n, z, fin) {
  while (true) {
    await new Promise(r => setTimeout(r, 800));
    let e = null; try { e = await lire('/travail', { n: n }); } catch (x) { fin(null); return; }
    if (!e.fini) { if (z) z.textContent = tf('ft_en_cours', Math.round(e.progres * 100)); continue; }
    fin(e); return;
  }
}
async function numCherche(z, bt) {
  if (!P) return; const id = P.id;
  bt.disabled = true; z.textContent = tf('ft_en_cours', 0);
  let j = null; try { j = await lire('/numerique/cherche', { id: id }); } catch (e) {}
  if (!j || !j.ok) { z.textContent = T.echec; bt.disabled = false; return; }
  numSuit(j.travail, z, e => {
    if (!e || e.trouves < 0) { numMsg = T.echec; z.textContent = numMsg; bt.disabled = false; return; }
    if (P && P.id === id) numRange(e.resultat || []);
    numSel = null; numLignes = null;
    numMsg = tf('num_trouves', numZones.length, e.trouves);
    if (e.trouves > 0 && S && P && P.id === id) rechargeEditeur(); else { dessineFrise(); panneau(); }
  });
}
async function numDecode(x, bt) {
  if (!P) return; const id = P.id;
  numSel = x; bt.disabled = true; bt.textContent = tf('ft_en_cours', 0);
  let j = null; try { j = await lire('/numerique/decode', { id: id, de: x.de, a: x.a }); } catch (e) {}
  if (!j || !j.ok) { bt.textContent = T.echec; bt.disabled = false; return; }
  numSuit(j.travail, bt, e => {
    numLignes = e && Array.isArray(e.resultat) ? e.resultat : [];
    numMsg = e && e.trouves >= 0 ? tf('ft_trouves', e.trouves) : T.echec;
    if (e && e.trouves > 0 && S && P && P.id === id) rechargeEditeur(); else { dessineFrise(); panneau(); }
  });
}
async function numPublie(s) {
  if (!P) return;
  let j = null; try { j = await envoie('/numerique/publie', { id: P.id }); } catch (e) {}
  s.textContent = j ? (j.ok ? '🌐 ' + j.message : '✗ ' + (j.erreur || T.echec)) : '✗ ' + T.echec;
}
/** The Options tab's block of the digital zones (SatMe-PC, a pass with its sound). */
function blocNum(p) {
  if (!window.SATME_PC || !S || !P || !P.sons.length) return;
  const b = el('div', { class: 'ft-bloc', id: 'numBloc' });
  b.appendChild(titreBloc(T.num_titre));
  b.appendChild(el('div', { class: 'aide', text: T.num_aide }));
  const z = el('span', { class: 'aide', text: numMsg });
  const bt = el('button', { class: 'discret', text: T.num_chercher, title: T.num_chercher_aide });
  bt.addEventListener('click', () => numCherche(z, bt));
  b.appendChild(el('div', { class: 'rangee' }, [bt, z]));
  if (!numZones.length) b.appendChild(el('div', { class: 'aide', text: T.num_aucune }));
  numZones.forEach(x => {
    const d = el('button', { class: 'discret', text: T.num_decoder });
    d.addEventListener('click', ev => { ev.stopPropagation(); numDecode(x, d); });
    const r = el('div', { class: 'rangee num-zone' + (numSel && numSel.de === x.de ? ' choisie' : '') }, [
      el('b', { style: 'color:' + numCoul(x), text: x.l }),
      el('span', { class: 'aide', text: ftHeure(x.de) + ' – ' + ftHeure(x.a) + ' UTC · ' + tf('num_salves', x.n) + ' · ' + x.bas + '–' + x.haut + ' Hz' })].concat(numGenesis(x) ? [] : [d]));
    r.addEventListener('click', () => { if (!numSel || numSel.de !== x.de) numLignes = null; numSel = x; cherche(x.de); dessineFrise(); panneau(); });
    b.appendChild(r);
  });
  if (numLignes) {
    const l = el('div', { class: 'num-lignes' });
    if (!numLignes.length) l.appendChild(el('div', { class: 'aide', text: T.num_rien }));
    numLignes.forEach(d => l.appendChild(el('div', { title: 'dt ' + d.dt + ' s' }, [
      el('span', { class: 'h', text: ftHeure(d.t) + ' ' + d.m + ' ' + String(d.db).padStart(3, ' ') + ' ' + String(d.hz).padStart(4, ' ') + ' ' }),
      el('span', { text: d.x })])));
    b.appendChild(l);
  }
  if (P.siteFt && P.ft && P.ft.length) {
    const s = el('span', { class: 'aide' });
    const pb = el('button', { class: 'discret', text: '🌐 ' + T.num_publier, title: T.num_publier_aide });
    pb.addEventListener('click', () => numPublie(s));
    b.appendChild(el('div', { class: 'rangee' }, [pb, s]));
  }
  p.appendChild(b);
}

// ------------------------------------------------------------ the pass's contacts and CQs: a table (sortable), a CSV, a copy
let liaTri = { c: [0, 1], q: [0, 1] };
function liaOuvre() {
  if (!P || !P.lia) return;
  let d = g('dlgLia');
  if (!d) { d = el('dialog', { id: 'dlgLia', class: 'dlg-lia' }); document.body.appendChild(d); d.addEventListener('click', ev => { if (ev.target === d) d.close(); }); }
  liaRend(d);
  if (d.showModal) d.showModal(); else d.setAttribute('open', '');
}
/** The rows of a list sorted by a column (a number or text), the direction kept. */
function liaTrie(l, cle, tri) { const [k, sens] = liaTri[cle]; return l.slice().sort((a, b) => { const x = tri[k](a), y = tri[k](b); return (x < y ? -1 : x > y ? 1 : 0) * sens; }); }
/** A square, « ~ » in front when it was not read in this pass's messages (another pass of the day, the log). */
function liaLoc(l, o) { return l ? (o && o !== 'passage' ? '~' : '') + l : ''; }
function liaOrigTitre(o) { return o === 'jour' ? T.lia_orig_jour : o === 'carnet' ? T.lia_orig_carnet : o === 'passage' ? T.lia_orig_passage : ''; }
/** A station with its square: the square in italics with « ~ » and its origin in the tooltip when it came from elsewhere than this pass. */
function liaStation(nom, l, o) {
  const td = el('td', {}, [document.createTextNode(nom)]);
  if (l) { const s = el('span', { class: 'aide', title: liaOrigTitre(o), text: ' · ' + liaLoc(l, o) }); if (o && o !== 'passage') s.style.fontStyle = 'italic'; td.appendChild(s); }
  return td;
}
function liaTexte() {
  const C = P.lia.c, Q = P.lia.q, l = [[T.lia_debut, T.lia_fin, T.lia_duree, T.lia_a, 'Loc A', T.lia_b, 'Loc B', T.lia_km, T.lia_cotes, T.lia_mode, T.lia_etapes, T.lia_complet].join('\t')];
  C.forEach(c => l.push([ftHeure(c[0]), ftHeure(c[1]), Math.round((c[1] - c[0]) / 1000), c[2], liaLoc(c[4], c[15]), c[3], liaLoc(c[5], c[16]), c[6] == null ? '' : c[6], c[14] || '', c[7], c[8].join(' > '), c[9] ? 'x' : ''].join('\t')));
  l.push('', ['CQ', T.lia_debut, T.lia_fin, T.lia_appels, T.lia_station, 'Loc', T.lia_repondus].join('\t'));
  Q.forEach((c, i) => l.push([i + 1, ftHeure(c[0]), ftHeure(c[1]), c[4], c[2], liaLoc(c[3], c[8]), c[5].join(' ')].join('\t')));
  return l.join('\n');
}
function liaRend(d) {
  const C = P.lia.c, Q = P.lia.q;
  const tab = (cle, tetes, lignes, trs, rend, moi) => {
    const t = el('table'), tr = el('tr');
    tetes.forEach((h, i) => tr.appendChild(el('th', { text: h + (liaTri[cle][0] === i ? (liaTri[cle][1] > 0 ? ' ▲' : ' ▼') : ''), onclick: () => { liaTri[cle] = [i, liaTri[cle][0] === i ? -liaTri[cle][1] : 1]; liaRend(d); } })));
    t.appendChild(el('thead', {}, [tr]));
    const b = el('tbody'); liaTrie(lignes, cle, trs).forEach(r => { const x = el('tr', moi(r) ? { class: 'moi' } : {}); rend(r).forEach(v => x.appendChild(v instanceof Node ? v : el('td', { text: String(v) }))); b.appendChild(x); });
    t.appendChild(b); return t;
  };
  const corps = el('div', { class: 'lia-corps' });
  if (!C.length && !Q.length) corps.appendChild(el('p', { class: 'aide', text: T.lia_vide }));
  if (C.length) {
    corps.appendChild(el('h4', { text: T.lia_contacts + ' (' + C.length + ')' }));
    corps.appendChild(tab('c', [T.lia_debut, T.lia_fin, T.lia_duree, T.lia_a, T.lia_b, T.lia_km, T.lia_cotes, T.lia_mode, T.lia_etapes, T.lia_complet], C,
      [c => c[0], c => c[1], c => c[1] - c[0], c => c[2], c => c[3], c => c[6] == null ? -1 : c[6], c => c[14] || '', c => c[7], c => c[8].join(' '), c => c[9] ? 1 : 0],
      c => [ftHeure(c[0]), ftHeure(c[1]), Math.round((c[1] - c[0]) / 1000) + ' s', liaStation(c[2], c[4], c[15]), liaStation(c[3], c[5], c[16]), c[6] == null ? '' : c[6], c[14] || '', c[7], c[8].join(' › '),
        el('td', { class: c[9] ? 'ok' : '', text: c[9] ? '✓' : '·' })], c => c[10]));
  }
  if (Q.length) {
    corps.appendChild(el('h4', { text: 'CQ (' + Q.length + ')' }));
    corps.appendChild(tab('q', [T.lia_debut, T.lia_fin, T.lia_appels, T.lia_station, T.lia_repondus], Q,
      [c => c[0], c => c[1], c => c[4], c => c[2], c => c[5].join(' ')],
      c => [ftHeure(c[0]), ftHeure(c[1]), c[4], liaStation(c[2], c[3], c[8]), c[5].length ? c[5].join(' ') : '—'], c => c[6]));
  }
  d.innerHTML = '';
  d.appendChild(el('div', { class: 'lia-tete' }, [el('b', { text: T.lia_titre + ' — ' + (P.sat || '') }),
    el('a', { class: 'bouton', href: url('/contacts-ft', { id: P.id }), text: T.lia_csv, download: '' }),
    el('button', { type: 'button', class: 'bouton', text: T.lia_images, title: T.tabimg, onclick: () => { d.close(); onglet = 'fabriquer'; panneau(); fabrique('tableau'); } }),
    el('button', { type: 'button', class: 'bouton', text: T.lia_copier, onclick: () => { try { navigator.clipboard.writeText(liaTexte()); } catch (x) { /* nothing */ } } }),
    el('button', { type: 'button', class: 'bouton', text: T.lia_fermer, onclick: () => d.close() })]));
  corps.appendChild(el('p', { class: 'aide', text: T.lia_aide }));
  d.appendChild(corps);
}
"""
}
