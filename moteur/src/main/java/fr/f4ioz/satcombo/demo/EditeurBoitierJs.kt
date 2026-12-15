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
 * The key box's editor, one piece for SatMe-PC's page and TellusMe's: a drawing of the box (six keys with a screen, three
 * plain buttons, three knobs) where a click picks what to program — action, label, colours, icon or picture, a different
 * long press, a macro, pages — with the preview drawn by the server (the very drawing the box shows), a trial on the box,
 * the profile saved, exported, imported, restored. It needs only `fetch` and the routes of `/api/boitier/…`; its words
 * come from the server (the catalogue), so the host page translates nothing. Mount: `<div id="bne"></div>` then `bneInit()`.
 */
object EditeurBoitierJs {
    /** The editor's place, and a place of its own for what goes wrong (a click is never mute). */
    val HTML = """<div id="bne" class="bne"></div><div id="bne-err" class="bne-err" role="alert" aria-live="polite"></div>"""

    val CSS = """
  .bne { display:flex; flex-direction:column; gap:8px; font-size:13px; }
  .bne .bne-rangee { display:flex; flex-wrap:wrap; gap:8px; align-items:center; }
  .bne .bne-boitier { display:grid; grid-template-columns:repeat(3, 76px); gap:6px; padding:8px; border:1px solid #888; border-radius:10px; width:max-content; background:rgba(128,128,128,.12); }
  .bne .bne-t { width:76px; height:76px; padding:0; border:2px solid transparent; border-radius:6px; background:#000; cursor:pointer; overflow:hidden; display:flex; align-items:center; justify-content:center; font-size:11px; color:#ddd; text-align:center; }
  .bne .bne-t img { width:100%; height:100%; image-rendering:pixelated; display:block; }
  .bne .bne-t.sel, .bne .bne-m.sel { border-color:#3FC8E0; box-shadow:0 0 0 2px #3FC8E0 inset; }
  .bne .bne-b { height:34px; background:#333; }
  .bne .bne-m { width:44px; height:44px; border-radius:50%; border:2px solid #888; background:#222; color:#ddd; font-size:10px; padding:0; cursor:pointer; justify-self:center; }
  .bne .bne-pages button.sel { border-color:#3FC8E0; font-weight:bold; }
  .bne .bne-form { display:flex; flex-direction:column; gap:6px; max-width:560px; }
  .bne .bne-aide { opacity:.8; font-size:12px; }
  .bne .bne-icones { display:flex; flex-wrap:wrap; gap:4px; max-height:150px; overflow:auto; }
  .bne .bne-icones button { width:40px; height:40px; padding:0; border:2px solid transparent; background:#000; cursor:pointer; }
  .bne .bne-icones button.sel { border-color:#3FC8E0; }
  .bne .bne-icones img { width:100%; height:100%; image-rendering:pixelated; }
  .bne .bne-depot { border:2px dashed #888; border-radius:8px; padding:8px; text-align:center; opacity:.9; }
  .bne .bne-depot.sur { border-color:#3FC8E0; }
  .bne #bne-ap { width:192px; height:192px; image-rendering:pixelated; background:#000; border-radius:6px; }
  .bne .bne-msg { min-height:1.2em; }
  .bne-err { min-height:1.2em; font-size:13px; color:#E05A5A; margin-top:4px; }
"""

    val CODE = """
const BNE = { cat: null, ctx: null, prof: null, page: 0, sel: { k: 't', i: 0 }, modifie: false, init: false, n: 0 };
const bneE = s => String(s == null ? '' : s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const bneT = k => (BNE.cat && BNE.cat.textes['bn3_ed_' + k]) || k;
const bneQ = s => document.querySelector('#bne ' + s);
function bneMsg(m, mauvais) {
  const e = bneQ('.bne-msg'); if (e) { e.textContent = m || ''; e.style.color = mauvais ? '#E05A5A' : ''; }
  if (mauvais || !e) bneErr(m);
}
/** What went wrong, in a place that always exists (outside the editor, which may not be built). */
function bneErr(m) { const e = document.getElementById('bne-err'); if (e) { e.textContent = m || ''; e.style.display = m ? '' : 'none'; } }
/** The refusals in words the operator can act on (a page opened by another address than this PC's own, a session lost…). */
const BNE_ERR = {
  fr: { local_refus: 'Programmation du boîtier refusée : ouvrez cette page depuis ce PC, par http://localhost:{0}/ (l\'adresse d\'un autre appareil du réseau n\'est pas acceptée).', indispo: 'Éditeur indisponible' },
  en: { local_refus: 'Box programming refused: open this page from this PC, at http://localhost:{0}/ (the address of another device on the network is not accepted).', indispo: 'Editor unavailable' } };
// These words do not come from the catalogue: it is the very thing that may have been refused.
const bneTe = k => BNE_ERR[((document.documentElement.lang || navigator.language || 'fr') + '').slice(0, 2) === 'en' ? 'en' : 'fr'][k];
function bneRefus(j) {
  if (j && j.local === false) return bneTe('local_refus').replace('{0}', location.port || '80');
  return bneTe('indispo') + ' : ' + ((j && j.erreur) || '?');
}
async function bneJ(url, opt) {
  try {
    const r = await fetch(url, opt);
    let j = null; try { j = await r.json(); } catch (x) {}
    if (!r.ok && (!j || j.ok !== false)) return { ok: false, erreur: (j && j.erreur) || ('HTTP ' + r.status) };
    return j || { ok: false, erreur: 'HTTP ' + r.status };
  } catch (x) { return { ok: false, erreur: String(x) }; }
}

async function bneInit() {
  if (BNE.init) return; BNE.init = true;
  bneErr(''); const zone = document.getElementById('bne');
  if (!zone) { BNE.init = false; bneErr('éditeur : emplacement introuvable dans la page'); return; }
  zone.textContent = '…';
  try {
    const cat = await bneJ('api/boitier/catalogue');
    if (!cat.ok) { BNE.init = false; zone.textContent = ''; bneErr(bneRefus(cat)); return; }
    BNE.cat = cat; BNE.ctx = cat.contextes[0];
    await bneCharge();
    zone.scrollIntoView && zone.scrollIntoView({ block: 'nearest' });
  } catch (x) { BNE.init = false; zone.textContent = ''; bneErr('éditeur : ' + (x && x.message ? x.message : x)); }
}
async function bneCharge() {
  const j = await bneJ('api/boitier/profil?ctx=' + BNE.ctx);
  if (!j.ok) { BNE.init = false; document.getElementById('bne').textContent = ''; bneErr(bneRefus(j)); return; }
  BNE.prof = j.profil; BNE.page = 0; BNE.sel = { k: 't', i: 0 }; BNE.modifie = false;
  BNE.icones = (await bneJ('api/boitier/icones')).icones || [];
  bneRend();
}
const bneDef = (k, i) => k === 't' ? BNE.prof.pages[BNE.page].touches[i] : null;
const bneAct = id => (BNE.cat.actions[BNE.ctx].find(a => a.id === id) || { nom: id, aide: '' });
function bneUrlApercu(def) { return 'api/boitier/apercu.png?ctx=' + BNE.ctx + '&n=' + (++BNE.n) + '&def=' + encodeURIComponent(JSON.stringify(def)); }
function bneChange() { BNE.modifie = true; bneRend(); }

function bneRend() {
  const r = document.getElementById('bne'); const p = BNE.prof, pg = p.pages[BNE.page];
  const ctxs = BNE.cat.contextes.map(c => '<option value="' + c + '"' + (c === BNE.ctx ? ' selected' : '') + '>' + bneE(bneT(c.replace('-', '_'))) + '</option>').join('');
  const pages = p.pages.map((x, i) => '<button class="' + (i === BNE.page ? 'sel' : '') + '" data-p="' + i + '">' + bneE(bneT('page')) + ' ' + (i + 1) + '</button>').join('') +
    (p.pages.length < BNE.cat.limites.pages ? '<button data-ajoute="1">' + bneE(bneT('ajoute_page')) + '</button>' : '') + (p.pages.length > 1 ? '<button data-retire="1">' + bneE(bneT('retire_page')) + '</button>' : '');
  let grille = '';
  for (let i = 0; i < 9; i++) {
    const sel = BNE.sel.k === 't' && BNE.sel.i === i ? ' sel' : '';
    grille += i < 6 ? '<button class="bne-t' + sel + '" data-t="' + i + '" title="' + bneE(bneT('touche')) + ' ' + (i + 1) + '"><img alt="" src="' + bneUrlApercu(pg.touches[i]) + '"></button>'
      : '<button class="bne-t bne-b' + sel + '" data-t="' + i + '" title="' + bneE(bneT('bouton')) + ' ' + (i - 5) + '">' + bneE(bneAct(pg.touches[i].court.id).nom.slice(0, 18)) + '</button>';
  }
  const mol = p.molettes.map((m, i) => '<button class="bne-m' + (BNE.sel.k === 'm' && BNE.sel.i === i ? ' sel' : '') + '" data-m="' + i + '" title="' + bneE(bneT('molette')) + ' ' + (i + 1) + ' : ' + bneE(bneAct(m.id).nom) + '">' + (i + 1) + '</button>').join('');
  r.innerHTML = '<div class="bne-rangee"><b>' + bneE(bneT('titre')) + '</b><label>' + bneE(bneT('profil')) + ' <select id="bne-ctx">' + ctxs + '</select></label>' +
    (BNE.modifie ? '<span style="color:#FFB454">' + bneE(bneT('modifie')) + '</span>' : '') + '</div>' +
    '<div class="bne-rangee bne-pages">' + pages + '</div>' +
    '<div class="bne-rangee" style="align-items:flex-start"><div><div class="bne-boitier">' + grille + '</div><div class="bne-rangee" style="justify-content:space-around;margin-top:6px">' + mol + '</div></div>' +
    '<div class="bne-form" id="bne-form"></div></div>' +
    '<div class="bne-rangee"><button id="bne-env">' + bneE(bneT('envoyer')) + '</button><button id="bne-enr">' + bneE(bneT('enregistrer')) + '</button>' +
    '<button id="bne-def">' + bneE(bneT('defaut_profil')) + '</button><a id="bne-exp" href="api/boitier/profil/export?ctx=' + BNE.ctx + '" download>' + bneE(bneT('exporter')) + '</a>' +
    '<button id="bne-imp">' + bneE(bneT('importer_profil')) + '</button><input type="file" id="bne-imp-f" accept=".json,application/json" hidden></div>' +
    '<div class="bne-msg" role="status"></div><div class="bne-aide">' + bneE(bneT('aide')) + '</div>';
  bneForme();
  bneLie();
}

function bneSelAct(id, lib, macroOk) {
  const l = BNE.cat.actions[BNE.ctx].filter(a => lib === 'mol' ? (a.id !== 'macro' && a.id !== 'page+' && a.id !== 'page-') : true);
  return '<select data-act="' + lib + '">' + l.map(a => '<option value="' + bneE(a.id) + '"' + (a.id === id ? ' selected' : '') + '>' + bneE(a.nom) + '</option>').join('') + '</select>';
}
function bneMacro(a, quoi) {
  if (a.id !== 'macro') return '';
  const lim = BNE.cat.limites;
  return '<div class="bne-aide">' + bneE(bneT('macro')) + '</div>' + a.pas.map((s, j) => '<div class="bne-rangee"><select data-pas="' + quoi + ':' + j + ':action">' +
    BNE.cat.actions[BNE.ctx].filter(x => x.macro).map(x => '<option value="' + bneE(x.id) + '"' + (x.id === s.action ? ' selected' : '') + '>' + bneE(x.nom) + '</option>').join('') + '</select>' +
    '<label>' + bneE(bneT('delai')) + ' <input type="number" min="0" max="' + lim.delai + '" step="100" value="' + s.delai + '" data-pas="' + quoi + ':' + j + ':delai" style="width:80px"></label>' +
    '<button data-pasrm="' + quoi + ':' + j + '">✕</button></div>').join('') +
    (a.pas.length < lim.pas ? '<button data-pasadd="' + quoi + '">' + bneE(bneT('ajoute_pas')) + '</button>' : '');
}
function bneForme() {
  const f = bneQ('#bne-form');
  const s = BNE.sel;
  if (s.k === 'm') {
    const a = BNE.prof.molettes[s.i];
    f.innerHTML = '<b>' + bneE(bneT('molette')) + ' ' + (s.i + 1) + '</b><label>' + bneE(bneT('court')) + ' ' + bneSelAct(a.id, 'mol', false) + '</label><div class="bne-aide">' + bneE(bneAct(a.id).aide) + '</div>' + '';
    return;
  }
  const d = bneDef('t', s.i);
  const lim = BNE.cat.limites;
  const jetons = BNE.cat.jetons.map(j => '<button data-jeton="' + j + '">{' + j + '}</button>').join('');
  const integres = BNE.cat.icones.map(n => 'builtin:' + n), perso = BNE.icones.map(x => x.id);
  const vignette = id => '<button data-ic="' + bneE(id) + '" class="' + (d.icone === id ? 'sel' : '') + '" title="' + bneE(id.replace('builtin:', '')) + '"><img alt="" src="' +
    (id.startsWith('user:') ? 'api/boitier/icone?id=' + id.slice(5) : bneUrlApercu({ court: { id: 'rien' }, long: { id: 'rien' }, libelle: '', icone: id, fond: '', texte: '', taille: '' })) + '"></button>';
  f.innerHTML = '<b>' + bneE(bneT(s.i < 6 ? 'touche' : 'bouton')) + ' ' + (s.i < 6 ? s.i + 1 : s.i - 5) + '</b>' +
    '<label>' + bneE(bneT('court')) + ' ' + bneSelAct(d.court.id, 'court', true) + '</label><div class="bne-aide">' + bneE(bneAct(d.court.id).aide) + '</div>' + bneMacro(d.court, 'court') +
    '<label>' + bneE(bneT('long')) + ' ' + bneSelAct(d.long.id, 'long', true) + '</label>' + (d.long.id !== 'rien' ? '<div class="bne-aide">' + bneE(bneAct(d.long.id).aide) + '</div>' : '') + bneMacro(d.long, 'long') +
    (s.i < 6 ? '<label>' + bneE(bneT('libelle')) + ' <input id="bne-lib" maxlength="' + lim.libelle + '" value="' + bneE(d.libelle) + '"></label>' +
    '<div class="bne-rangee"><span class="bne-aide">' + bneE(bneT('jetons')) + '</span>' + jetons + '</div>' +
    '<div class="bne-rangee"><label>' + bneE(bneT('taille')) + ' <select id="bne-taille">' + ['', 'p', 'm', 'g'].map(t => '<option value="' + t + '"' + (d.taille === t ? ' selected' : '') + '>' + bneE(t ? bneT(t) : bneT('defaut')) + '</option>').join('') + '</select></label>' +
    '<label>' + bneE(bneT('fond')) + ' <input type="color" id="bne-fond" value="' + (d.fond || '#101620') + '"></label><label><input type="checkbox" id="bne-fond-d"' + (d.fond ? '' : ' checked') + '>' + bneE(bneT('defaut')) + '</label>' +
    '<label>' + bneE(bneT('texte')) + ' <input type="color" id="bne-texte" value="' + (d.texte || '#f0f4f8') + '"></label><label><input type="checkbox" id="bne-texte-d"' + (d.texte ? '' : ' checked') + '>' + bneE(bneT('defaut')) + '</label></div>' +
    '<div>' + bneE(bneT('icone')) + '</div><div class="bne-icones"><button data-ic="" class="' + (d.icone ? '' : 'sel') + '" title="' + bneE(bneT('aucune')) + '">∅</button>' + integres.map(vignette).join('') + perso.map(vignette).join('') + '</div>' +
    (d.icone.startsWith('user:') ? '<button data-icsup="' + d.icone + '">' + bneE(bneT('supprime')) + '</button>' : '') +
    '<div class="bne-depot" id="bne-depot">' + bneE(bneT('glisser')) + '<br><button id="bne-ic-f">' + bneE(bneT('importer')) + '</button><input type="file" id="bne-ic-i" accept="image/png,image/jpeg" hidden>' +
    '<div class="bne-rangee" style="justify-content:center"><label>' + bneE(bneT('ajuste')) + ' <select id="bne-ajuste"><option value="cover">' + bneE(bneT('cover')) + '</option><option value="contain">' + bneE(bneT('contain')) + '</option></select></label>' +
    '<label>' + bneE(bneT('rotation')) + ' <select id="bne-rot"><option>0</option><option>90</option><option>180</option><option>270</option></select></label><label><input type="checkbox" id="bne-miroir">' + bneE(bneT('miroir')) + '</label></div></div>' +
    '<div class="bne-aide">' + bneE(bneT('apercu')) + '</div><img id="bne-ap" alt="" src="' + bneUrlApercu(d) + '">' : '');
}

function bneLie() {
  const R = document.getElementById('bne'), p = BNE.prof;
  R.querySelector('#bne-ctx').onchange = async e => { if (!BNE.modifie || (await msgDemande(bneT('modifie') + ' ?'))) { BNE.ctx = e.target.value; bneCharge(); } else e.target.value = BNE.ctx; };
  for (const b of R.querySelectorAll('[data-p]')) b.onclick = () => { BNE.page = +b.dataset.p; bneRend(); };
  const aj = R.querySelector('[data-ajoute]'); if (aj) aj.onclick = () => { p.pages.push({ nom: '', touches: Array.from({ length: 9 }, () => ({ court: { id: 'rien' }, long: { id: 'rien' }, libelle: '', icone: '', fond: '', texte: '', taille: '' })) }); BNE.page = p.pages.length - 1; bneChange(); };
  const rt = R.querySelector('[data-retire]'); if (rt) rt.onclick = () => { p.pages.splice(BNE.page, 1); BNE.page = Math.max(0, BNE.page - 1); bneChange(); };
  for (const b of R.querySelectorAll('[data-t]')) b.onclick = () => { BNE.sel = { k: 't', i: +b.dataset.t }; bneRend(); };
  for (const b of R.querySelectorAll('[data-m]')) b.onclick = () => { BNE.sel = { k: 'm', i: +b.dataset.m }; bneRend(); };
  const nouvelle = id => id === 'macro' ? { id: 'macro', pas: [{ action: BNE.cat.actions[BNE.ctx].find(a => a.macro && a.id !== 'rien').id, delai: 500 }] } : { id };
  const sel = BNE.sel, d = sel.k === 't' ? bneDef('t', sel.i) : null;
  for (const e of R.querySelectorAll('[data-act]')) e.onchange = () => {
    if (e.dataset.act === 'mol') p.molettes[sel.i] = id2(e.value); else d[e.dataset.act] = nouvelle(e.value);
    bneChange();
  };
  function id2(v) { return v === 'macro' ? { id: 'rien' } : { id: v }; }
  for (const e of R.querySelectorAll('[data-pas]')) e.onchange = () => { const [q, j, c] = e.dataset.pas.split(':'); d[q].pas[+j][c] = c === 'delai' ? Math.max(0, Math.min(BNE.cat.limites.delai, +e.value || 0)) : e.value; bneChange(); };
  for (const e of R.querySelectorAll('[data-pasrm]')) e.onclick = () => { const [q, j] = e.dataset.pasrm.split(':'); d[q].pas.splice(+j, 1); if (!d[q].pas.length) d[q] = { id: 'rien' }; bneChange(); };
  for (const e of R.querySelectorAll('[data-pasadd]')) e.onclick = () => { d[e.dataset.pasadd].pas.push({ action: BNE.cat.actions[BNE.ctx].find(a => a.macro && a.id !== 'rien').id, delai: 500 }); bneChange(); };
  R.querySelector('#bne-env').onclick = async () => {
    if (!d || sel.i >= 6) { bneMsg(bneT('pasdeboitier')); return; }
    const j = await bneJ('api/boitier/essai?ctx=' + BNE.ctx + '&i=' + sel.i, { method: 'POST', body: JSON.stringify(d) });
    bneMsg(j.ok ? bneT('envoye') : (j.erreur || bneT('pasdeboitier')), !j.ok);
  };
  const lib = R.querySelector('#bne-lib');
  if (lib) {
    lib.oninput = () => { d.libelle = lib.value; BNE.modifie = true; bneApercu(); };
    for (const b of R.querySelectorAll('[data-jeton]')) b.onclick = () => { if ((lib.value + '{' + b.dataset.jeton + '}').length <= BNE.cat.limites.libelle + 8) { d.libelle = (lib.value + '{' + b.dataset.jeton + '}').slice(0, BNE.cat.limites.libelle); bneChange(); } };
    R.querySelector('#bne-taille').onchange = e => { d.taille = e.target.value; bneChange(); };
    R.querySelector('#bne-fond').oninput = e => { d.fond = e.target.value; R.querySelector('#bne-fond-d').checked = false; BNE.modifie = true; bneApercu(); };
    R.querySelector('#bne-texte').oninput = e => { d.texte = e.target.value; R.querySelector('#bne-texte-d').checked = false; BNE.modifie = true; bneApercu(); };
    R.querySelector('#bne-fond-d').onchange = e => { if (e.target.checked) { d.fond = ''; bneChange(); } };
    R.querySelector('#bne-texte-d').onchange = e => { if (e.target.checked) { d.texte = ''; bneChange(); } };
    for (const b of R.querySelectorAll('[data-ic]')) b.onclick = () => { d.icone = b.dataset.ic; bneChange(); };
    const sup = R.querySelector('[data-icsup]');
    if (sup) sup.onclick = async () => { const j = await bneJ('api/boitier/icone/supprime?id=' + sup.dataset.icsup.slice(5), { method: 'POST' }); for (const pg of p.pages) for (const t of pg.touches) if (t.icone === sup.dataset.icsup) t.icone = ''; BNE.icones = (await bneJ('api/boitier/icones')).icones || []; bneChange(); };
    const depot = R.querySelector('#bne-depot'), fi = R.querySelector('#bne-ic-i');
    R.querySelector('#bne-ic-f').onclick = () => fi.click();
    fi.onchange = () => { if (fi.files[0]) bneImporte(fi.files[0], d); };
    depot.ondragover = e => { e.preventDefault(); depot.classList.add('sur'); };
    depot.ondragleave = () => depot.classList.remove('sur');
    depot.ondrop = e => { e.preventDefault(); depot.classList.remove('sur'); if (e.dataTransfer.files[0]) bneImporte(e.dataTransfer.files[0], d); };
  }
  R.querySelector('#bne-enr').onclick = async () => {
    const j = await bneJ('api/boitier/profil?ctx=' + BNE.ctx, { method: 'POST', body: JSON.stringify(p) });
    if (j.ok) { BNE.prof = j.profil; BNE.modifie = false; bneRend(); bneMsg(bneT('enregistre')); } else bneMsg(j.erreur, true);
  };
  R.querySelector('#bne-def').onclick = async () => {
    if (!(await msgDemande(bneT('confirme')))) return;
    const j = await bneJ('api/boitier/profil/defaut?ctx=' + BNE.ctx, { method: 'POST' });
    if (j.ok) { BNE.prof = j.profil; BNE.page = 0; BNE.modifie = false; bneRend(); } else bneMsg(j.erreur, true);
  };
  const imp = R.querySelector('#bne-imp-f');
  R.querySelector('#bne-imp').onclick = () => imp.click();
  imp.onchange = async () => {
    if (!imp.files[0]) return;
    const j = await bneJ('api/boitier/profil/import?ctx=' + BNE.ctx, { method: 'POST', body: await imp.files[0].text() });
    if (j.ok) { BNE.prof = j.profil; BNE.page = 0; BNE.modifie = false; bneRend(); bneMsg(bneT('enregistre')); } else bneMsg(j.erreur, true);
  };
}
let bneMinuterie = null;
function bneApercu() {
  clearTimeout(bneMinuterie);
  bneMinuterie = setTimeout(() => {
    const d = bneDef('t', BNE.sel.i), a = bneQ('#bne-ap'); if (!d) return;
    if (a) a.src = bneUrlApercu(d);
    const t = bneQ('[data-t="' + BNE.sel.i + '"] img'); if (t) t.src = bneUrlApercu(d);
  }, 150);
}
async function bneImporte(fichier, d) {
  const q = 'ajuste=' + bneQ('#bne-ajuste').value + '&rot=' + bneQ('#bne-rot').value + '&miroir=' + (bneQ('#bne-miroir').checked ? 1 : 0);
  const j = await bneJ('api/boitier/icone?' + q, { method: 'POST', body: fichier });
  if (!j.ok) { bneMsg(j.erreur, true); return; }
  BNE.icones = (await bneJ('api/boitier/icones')).icones || [];
  d.icone = j.id; bneChange();
}
"""
}
