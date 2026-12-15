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
 * The Carnet tab's views over the contacts already in the page: the bar of
 * the station's places above the list, the filters (place, mode,
 * satellite, year, country, repeats), the countries worked (DXCC) and a
 * « fun » page of figures. All worked out in the page from `api/carnet`
 * and `api/lieux`; nothing is sent.
 */
object CarnetVuesJs {

    const val CSS = """
  .cvx-lieux { display:flex; flex-wrap:wrap; gap:5px; margin:8px 0 6px; align-items:center; }
  .cvx-lieux .cvx-t { font-size:var(--fs-xs); color:var(--texte-2); text-transform:uppercase; letter-spacing:.05em; margin-right:2px; }
  .cvx-lieux button { padding:3px 11px; border-radius:999px; font-size:var(--fs-s); border:1px solid var(--ligne-forte); background:var(--s1); color:var(--texte); display:inline-flex; gap:6px; align-items:baseline; }
  .cvx-lieux button b { font-family:var(--mono); }
  .cvx-lieux button i { font-style:normal; font-size:var(--fs-xs); color:var(--texte-2); }
  .cvx-lieux button.ici { border-color:#0E9F6E; box-shadow:0 0 0 1px rgba(14,159,110,.5) inset; }
  .cvx-lieux button.actif { background:linear-gradient(120deg, #0E9F6E, #2B5BD7); border-color:transparent; color:#fff; }
  .cvx-lieux button.actif i { color:rgba(255,255,255,.85); }
  .cvx-f { display:flex; flex-wrap:wrap; gap:5px; align-items:center; margin-bottom:6px; }
  .cvx-f select { flex:none; max-width:170px; }
  .cvx-f .cvx-puce { padding:3px 11px; border-radius:999px; font-size:var(--fs-s); }
  .cvx-f .cvx-puce[aria-pressed="true"] { background:var(--ambre); color:#10151b; border-color:var(--ambre); font-weight:700; }
  .cvx-f .cvx-n { font-size:var(--fs-s); color:var(--texte-2); margin-left:auto; }
  .cvx-fois { display:inline-block; margin-left:5px; padding:0 6px; border-radius:999px; font-size:10.5px; font-weight:700; background:var(--s2); border:1px solid var(--ligne-forte); color:var(--texte-2); vertical-align:1px; }
  .cvx-fois.dbl { background:var(--ambre); border-color:var(--ambre); color:#10151b; }
  .cvx-tete { border-radius:var(--r3, 12px); padding:9px 14px; color:#fff; margin:8px 0; }
  .cvx-tete b { font-size:18px; font-weight:900; text-shadow:0 2px 6px rgba(0,0,0,.3); display:block; }
  .cvx-tete span { font-size:var(--fs-s); opacity:.95; }
  .cvx-defile { max-height:calc(100vh - 250px); overflow:auto; }
  .cvx-dx { width:100%; border-collapse:collapse; font-variant-numeric:tabular-nums; }
  .cvx-dx th { position:sticky; top:0; background:var(--s2); text-align:right; padding:4px 8px; font-size:var(--fs-s); color:var(--texte-2); font-weight:600; white-space:nowrap; }
  .cvx-dx td { text-align:right; padding:4px 8px; border-top:1px solid var(--ligne); white-space:nowrap; }
  .cvx-dx th:first-child, .cvx-dx td:first-child { text-align:left; white-space:normal; }
  .cvx-dx tr.cvx-r { cursor:pointer; }
  .cvx-dx tr.cvx-r:hover td { background:var(--s2); }
  .cvx-dx .cvx-bar { display:inline-block; height:8px; border-radius:4px; background:var(--cyan); vertical-align:middle; margin-right:6px; min-width:2px; }
  .cvx-dx .cvx-ok { color:var(--ok, #5BD68A); font-weight:700; }
  .cvx-tuiles { display:grid; grid-template-columns:repeat(auto-fit, minmax(150px, 1fr)); gap:6px; margin-bottom:8px; }
  .cvx-tuile { border-radius:var(--r2, 8px); padding:7px 9px; background:var(--s1); border:1px solid var(--ligne); border-top:3px solid var(--c); min-width:0; }
  .cvx-tuile span { font-size:var(--fs-xs); color:var(--texte-2); text-transform:uppercase; letter-spacing:.04em; display:block; }
  .cvx-tuile b { display:block; font-size:19px; line-height:1.15; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .cvx-tuile i { font-style:normal; font-size:var(--fs-xs); color:var(--texte-2); display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .cvx-blocs { display:grid; grid-template-columns:repeat(auto-fit, minmax(280px, 1fr)); gap:8px; }
  .cvx-bloc { border:1px solid var(--ligne); border-radius:var(--r2, 8px); background:var(--s1); padding:8px 10px; min-width:0; }
  .cvx-bloc > b { display:block; margin-bottom:6px; }
  .cvx-h { display:grid; grid-template-columns:minmax(70px, 110px) minmax(0,1fr) auto; gap:2px 8px; align-items:center; font-size:var(--fs-s); }
  .cvx-h .cvx-hb { height:10px; border-radius:0 4px 4px 0; background:var(--c, var(--cyan)); min-width:2px; }
  .cvx-h span:nth-child(3n+1) { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .cvx-h span:nth-child(3n) { font-variant-numeric:tabular-nums; color:var(--texte-2); }
  .cvx-heures { display:flex; align-items:flex-end; gap:2px; height:90px; }
  .cvx-heures i { flex:1; background:var(--cyan); border-radius:3px 3px 0 0; min-height:1px; }
  .cvx-heures-x { display:flex; justify-content:space-between; font-size:10.5px; color:var(--texte-3, var(--texte-2)); margin-top:2px; }
"""

    /** Above the contacts' filter line. */
    const val BARRE = """
      <div class="cvx-lieux" id="cvx-lieux" aria-label="Les lieux de la station"></div>
      <div class="cvx-f" id="cvx-f">
        <select id="cvx-mode" aria-label="Mode" onchange="cvxChange()"></select>
        <select id="cvx-sat" aria-label="Satellite" onchange="cvxChange()"></select>
        <select id="cvx-an" aria-label="Année" onchange="cvxChange()"></select>
        <select id="cvx-pays" aria-label="Pays" onchange="cvxChange()"></select>
        <button type="button" class="cvx-puce" id="cvx-dbl" aria-pressed="false" onclick="cvxBascule('dbl')" title="Seulement les contacts refaits : même station, même satellite, même mode, le même jour">Doublons</button>
        <button type="button" class="cvx-puce" id="cvx-nconf" aria-pressed="false" onclick="cvxBascule('nconf')" title="Seulement les contacts sans aucune confirmation (LoTW, eQSL, papier)">Non confirmés</button>
        <button type="button" class="discret petit" id="cvx-raz" onclick="cvxRaz()" hidden>tout afficher</button>
        <span class="cvx-n" id="cvx-n"></span>
      </div>
"""

    /** Beside « Contacts » and « Records ». */
    const val BOUTONS = """<button id="cv-dxcc" onclick="vueCarnet('dxcc')" title="Les pays contactés (entités DXCC) : contacts, stations, première et dernière fois, confirmations">🌍 Pays</button><button id="cv-fun" onclick="vueCarnet('fun')" title="Le carnet en chiffres : tes habitudes, tes records, tes stations préférées">🎉 Fun</button>"""

    const val PANNEAUX = """
      <div id="cr-dxcc" hidden></div>
      <div id="cr-fun" hidden></div>
"""

    private const val CODE_VUES = """
// ------------------------------------------------------------------ Carnet: places bar, filters, countries, fun (all from C, in the page)
let CVX = { lieu: '', dbl: false, nconf: false }, cvxFoisN = {}, cvxDbl = new Set(), cvxLieuxTous = false;
const cvxBase = c => { const p = String(c || '').toUpperCase().split('/'); return p.reduce((a, b) => b.length > a.length ? b : a, ''); };
const cvxCarre = e => String(e.ml || '').slice(0, 4).toUpperCase();
const cvxJour = t => new Date(t).toISOString().slice(0, 10);
const cvxConf = e => !!(e.qsl && (e.qsl.lotw === 'ok' || e.qsl.eqsl === 'ok' || e.qsl.papier === 'ok'));
const cvxN = x => Number(x).toLocaleString('fr-FR');
function cvxCleDbl(e) { return cvxBase(e.c) + '|' + (e.sat || '') + '|' + (e.md || '') + '|' + cvxJour(e.t); }
// Called when the contacts have been read: the counts the list and the views need.
function cvxPrepare() {
  cvxFoisN = {}; const dbl = {};
  C.forEach(e => { const b = cvxBase(e.c); cvxFoisN[b] = (cvxFoisN[b] || 0) + 1; const k = cvxCleDbl(e); dbl[k] = (dbl[k] || 0) + 1; });
  cvxDbl = new Set(Object.keys(dbl).filter(k => dbl[k] > 1));
  const compte = f => { const m = {}; C.forEach(e => { const k = f(e); if (k) m[k] = (m[k] || 0) + 1; }); return Object.entries(m).sort((a, b) => b[1] - a[1]); };
  const sel = (id, titre, l, tri) => { const s = g(id); if (!s) return; const v0 = s.value; if (tri) l.sort((a, b) => a[0] < b[0] ? 1 : -1);
    s.innerHTML = '<option value="">' + titre + '</option>' + l.map(x => '<option value="' + escA(x[0]) + '">' + esc(x[0]) + ' (' + x[1] + ')</option>').join(''); s.value = v0; if (s.value !== v0) s.value = ''; };
  sel('cvx-mode', 'Tous modes', compte(e => e.md)); sel('cvx-sat', 'Tous satellites', compte(e => e.sat || 'sans satellite'));
  sel('cvx-an', 'Toutes années', compte(e => String(new Date(e.t).getUTCFullYear())), true); sel('cvx-pays', 'Tous pays', compte(e => e.py));
  cvxLieux();
  if (typeof vueC !== 'undefined') { if (vueC === 'dxcc') cvxDxcc(); if (vueC === 'fun') cvxFun(); }
}
// The places bar: one chip per square the station worked from, named by the places declared (api/lieux).
function cvxLieux() {
  const B = g('cvx-lieux'); if (!B) return;
  const m = {}; C.forEach(e => { const k = cvxCarre(e); if (k.length === 4) m[k] = (m[k] || 0) + 1; });
  const l = Object.entries(m).sort((a, b) => b[1] - a[1]);
  const noms = {}; ((typeof LX !== 'undefined' && LX && LX.lieux) || []).forEach(x => String(x.carres).split(',').forEach(c => { const k = c.trim().slice(0, 4).toUpperCase(); (noms[k] || (noms[k] = [])).push(x.nom); }));
  const ici = typeof LX !== 'undefined' && LX && LX.locator ? LX.locator.slice(0, 4).toUpperCase() : (typeof E !== 'undefined' && E && E.locator ? E.locator.slice(0, 4).toUpperCase() : '');
  if (l.length < 2 && !ici) { B.innerHTML = ''; return; }
  const max = cvxLieuxTous ? l.length : 10;
  B.innerHTML = '<span class="cvx-t">📍 Lieux</span><button type="button" class="' + (CVX.lieu ? '' : 'actif') + '" onclick="cvxLieu(\'\')">Tous <i>' + cvxN(C.length) + '</i></button>' +
    l.slice(0, max).map(x => '<button type="button" class="' + (CVX.lieu === x[0] ? 'actif' : '') + (x[0] === ici ? ' ici' : '') + '" onclick="cvxLieu(\'' + x[0] + '\')" title="' + escA((noms[x[0]] || ['lieu non déclaré']).join(' · ') + (x[0] === ici ? ' — la station y est en ce moment' : '')) + '"><b>' + x[0] + '</b>' +
      (noms[x[0]] ? esc(String(noms[x[0]][0]).replace(new RegExp('^' + x[0] + '\\s*', 'i'), '').slice(0, 18)) : '') + (x[0] === ici ? ' 📍' : '') + '<i>' + cvxN(x[1]) + '</i></button>').join('') +
    (l.length > max ? '<button type="button" class="discret" onclick="cvxLieuxTous = true; cvxLieux()">＋ ' + (l.length - max) + ' autres</button>' : '');
}
function cvxLieu(k) { CVX.lieu = k; cvxLieux(); dessineCarnet(); }
function cvxBascule(k) { CVX[k] = !CVX[k]; g('cvx-' + k).setAttribute('aria-pressed', String(CVX[k])); dessineCarnet(); }
function cvxChange() { dessineCarnet(); }
function cvxRaz() { CVX = { lieu: '', dbl: false, nconf: false }; ['mode', 'sat', 'an', 'pays'].forEach(k => { g('cvx-' + k).value = ''; }); ['dbl', 'nconf'].forEach(k => g('cvx-' + k).setAttribute('aria-pressed', 'false')); g('c-filtre').value = ''; cvxLieux(); dessineCarnet(); }
// Does a contact pass the filters? (Called by the list for each contact.)
function cvxPasse(e) {
  if (CVX.lieu && cvxCarre(e) !== CVX.lieu) return false;
  const m = v('cvx-mode'), s = v('cvx-sat'), a = v('cvx-an'), p = v('cvx-pays');
  if (m && e.md !== m) return false;
  if (s && (e.sat || 'sans satellite') !== s) return false;
  if (a && String(new Date(e.t).getUTCFullYear()) !== a) return false;
  if (p && e.py !== p) return false;
  if (CVX.dbl && !cvxDbl.has(cvxCleDbl(e))) return false;
  if (CVX.nconf && cvxConf(e)) return false;
  return true;
}
// After the list is drawn: how many are shown, and whether a filter is on.
function cvxBilan(n) {
  const actif = CVX.lieu || CVX.dbl || CVX.nconf || v('cvx-mode') || v('cvx-sat') || v('cvx-an') || v('cvx-pays') || v('c-filtre');
  g('cvx-raz').hidden = !actif; txt('cvx-n', actif ? cvxN(n) + ' sur ' + cvxN(C.length) : cvxN(C.length) + ' contacts');
}
// Beside the callsign: how many times the station was worked; amber when this very contact is a repeat of the day.
function cvxFois(e) {
  const n = cvxFoisN[cvxBase(e.c)] || 0; if (n < 2) return '';
  const d = cvxDbl.has(cvxCleDbl(e));
  return '<span class="cvx-fois' + (d ? ' dbl' : '') + '" title="' + (d ? 'Doublon : même station, même satellite, même mode, le même jour — ' : '') + n + ' contacts avec cette station">×' + n + '</span>';
}
// ---- The countries worked.
function cvxDxcc() {
  const P = g('cr-dxcc'); if (!P) return;
  const m = {};
  C.forEach(e => { const k = e.py || ''; const o = m[k] || (m[k] = { py: k, dr: e.dr || '', n: 0, st: new Set(), de: e.t, a: e.t, conf: 0 }); o.n++; o.st.add(cvxBase(e.c)); o.de = Math.min(o.de, e.t); o.a = Math.max(o.a, e.t); if (cvxConf(e)) o.conf++; });
  const l = Object.values(m).filter(o => o.py).sort((a, b) => b.n - a.n), sans = m[''] ? m[''].n : 0, max = l.length ? l[0].n : 1;
  const conf = l.filter(o => o.conf).length;
  P.innerHTML = '<div class="cvx-tete" style="background:linear-gradient(120deg, #0E7C86 0%, #2B5BD7 55%, #7A4BD9 100%)"><b>🌍 ' + l.length + ' pays contactés</b><span>' + conf + ' confirmé' + (conf > 1 ? 's' : '') +
    ' (LoTW, eQSL ou papier) · ' + cvxN(C.length) + ' contacts' + (sans ? ' · ' + cvxN(sans) + ' sans pays reconnu (indicatifs maritimes, spéciaux…)' : '') + ' · un clic sur un pays montre ses contacts</span></div>' +
    '<div class="cvx-defile"><table class="cvx-dx"><thead><tr><th>Pays</th><th>Contacts</th><th>Stations</th><th>Première fois</th><th>Dernière fois</th><th>Confirmés</th></tr></thead><tbody>' +
    l.map(o => '<tr class="cvx-r" onclick="cvxVoirPays(\'' + escA(o.py).replace(/\\/g, '').replace(/'/g, '’') + '\')"><td>' + (o.dr ? '<span class="c-dr">' + esc(o.dr) + '</span> ' : '') + esc(o.py) + '</td><td><span class="cvx-bar" style="width:' + Math.max(2, Math.round(70 * o.n / max)) + 'px"></span>' + cvxN(o.n) +
      '</td><td>' + o.st.size + '</td><td>' + cvxJour(o.de) + '</td><td>' + cvxJour(o.a) + '</td><td>' + (o.conf ? '<span class="cvx-ok">✓ ' + o.conf + '</span>' : '—') + '</td></tr>').join('') + '</tbody></table></div>';
}
function cvxVoirPays(py) { const s = g('cvx-pays'); const o = [...s.options].find(x => x.value.replace(/'/g, '’') === py); if (o) s.value = o.value; vueCarnet('contacts'); dessineCarnet(); }
// ---- The « fun » page.
function cvxFun() {
  const P = g('cr-fun'); if (!P) return;
  if (!C.length) { P.innerHTML = '<div class="petit" style="padding:10px">Le carnet est vide : cette page se remplit avec tes contacts.</div>'; return; }
  const cpt = f => { const m = {}; C.forEach(e => { const k = f(e); if (k !== '' && k != null) m[k] = (m[k] || 0) + 1; }); return m; };
  const top = (m, n) => Object.entries(m).sort((a, b) => b[1] - a[1]).slice(0, n);
  const jours = cpt(e => cvxJour(e.t)), jl = Object.keys(jours).sort(), rec = top(jours, 1)[0];
  // The longest run of days in a row with a contact.
  let serie = 0, cur = 0, prec = 0, finSerie = '';
  jl.forEach(j => { const t = Date.parse(j); cur = prec && t - prec === 86400000 ? cur + 1 : 1; if (cur > serie) { serie = cur; finSerie = j; } prec = t; });
  const heures = cpt(e => new Date(e.t).getUTCHours()), hTop = top(heures, 1)[0], hMax = Math.max.apply(null, Object.values(heures));
  const st = top(cpt(e => cvxBase(e.c)), 10), sats = top(cpt(e => e.sat), 8), modes = top(cpt(e => e.md), 8), ans = Object.entries(cpt(e => new Date(e.t).getUTCFullYear())).sort((a, b) => a[0] - b[0]);
  const premier = C.reduce((a, b) => b.t < a.t ? b : a), loin = C.filter(e => e.km).reduce((a, b) => !a || b.km > a.km ? b : a, null);
  const tuile = (c, t, val, sous) => '<div class="cvx-tuile" style="--c:' + c + '"><span>' + t + '</span><b>' + val + '</b><i>' + sous + '</i></div>';
  const barres = (t, l, c) => { const mx = l.length ? Math.max.apply(null, l.map(x => x[1])) : 1; return '<div class="cvx-bloc"><b>' + t + '</b><div class="cvx-h" style="--c:' + c + '">' + l.map(x => '<span title="' + escA(String(x[0])) + '">' + esc(String(x[0])) + '</span><span><div class="cvx-hb" style="width:' + Math.max(1, Math.round(100 * x[1] / mx)) + '%"></div></span><span>' + cvxN(x[1]) + '</span>').join('') + '</div></div>'; };
  P.innerHTML = '<div class="cvx-tete" style="background:linear-gradient(120deg, #FF8A3D 0%, #F0508C 55%, #8B5CF6 100%)"><b>🎉 Le carnet en chiffres</b><span>' + cvxN(C.length) + ' contacts avec ' + cvxN(Object.keys(cvxFoisN).length) + ' stations, depuis le ' + cvxJour(premier.t) + ' (' + esc(premier.c) + ')</span></div>' +
    '<div class="cvx-defile"><div class="cvx-tuiles">' +
    tuile('#FF7AB6', 'Jour record', rec[1] + ' contacts', rec[0]) +
    tuile('#FFB454', 'Plus longue série', serie + ' jour' + (serie > 1 ? 's' : '') + ' d’affilée', 'jusqu’au ' + finSerie) +
    tuile('#3FE0C8', 'Heure favorite', hTop[0] + ' h UTC', cvxN(hTop[1]) + ' contacts à cette heure') +
    tuile('#6F8CFF', 'Station fétiche', esc(st[0][0]), st[0][1] + ' contacts') +
    tuile('#5BD68A', 'Jours de trafic', cvxN(jl.length), 'en moyenne ' + (C.length / jl.length).toFixed(1).replace('.', ',') + ' contacts par jour actif') +
    (loin ? tuile('#C79BFF', 'Plus loin', cvxN(Math.round(loin.km)) + ' km', esc(loin.c)) : '') + '</div>' +
    '<div class="cvx-blocs">' + barres('Stations les plus contactées', st, '#6F8CFF') + barres('Satellites', sats.map(x => [x[0] || 'sans satellite', x[1]]), '#3FE0C8') + barres('Modes', modes, '#FFB454') + barres('Années', ans, '#FF7AB6') +
    '<div class="cvx-bloc"><b>Contacts par heure (UTC)</b><div class="cvx-heures" role="img" aria-label="Contacts par heure UTC">' + Array.from({ length: 24 }, (x, h) => '<i style="height:' + Math.round(100 * (heures[h] || 0) / hMax) + '%" title="' + h + ' h UTC : ' + cvxN(heures[h] || 0) + ' contacts"></i>').join('') +
    '</div><div class="cvx-heures-x"><span>0 h</span><span>6 h</span><span>12 h</span><span>18 h</span><span>23 h</span></div></div></div></div>';
}
"""

    /** The views' code, then the entry column's ([CarnetSaisiePagePc]): one piece for the page's script. */
    const val CODE = CODE_VUES + CarnetSaisiePagePc.SCRIPT
}
