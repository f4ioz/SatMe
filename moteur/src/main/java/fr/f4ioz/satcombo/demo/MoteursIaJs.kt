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
 * The « Installer » block of an optional AI engine (SatMe-PC's `/api/moteurs-ia`), shared by the main page (Réglages ›
 * SSTV), the Journal (music) and the sheet (illustration): its state (installed, by hand, not installed, its version),
 * the sizes, the licences with their « J'accepte » box, the button, the progress with its steps and last lines, Cancel,
 * Uninstall. Its words come from the server (the station's language). `miaBloc(conteneur, id, racine, apres)`: [racine]
 * the station's root as the page sees it ('' or '/…/'), [apres] called once the engine is installed or removed.
 */
object MoteursIaJs {
    const val JS = """
const MIA_ACC = {};
function miaEl(tag, attrs, kids) {
  const e = document.createElement(tag);
  for (const k in (attrs || {})) { if (k === 'text') e.textContent = attrs[k]; else if (k.indexOf('on') === 0) e.addEventListener(k.slice(2), attrs[k]); else e.setAttribute(k, attrs[k]); }
  (kids || []).forEach(c => { if (c) e.appendChild(c); });
  return e;
}
async function miaLit(racine, id) { const r = await fetch(racine + 'api/moteurs-ia/' + encodeURIComponent(id)); return r.json(); }
async function miaPoste(racine, id, action, q) {
  const r = await fetch(racine + 'api/moteurs-ia/' + encodeURIComponent(id) + '/' + action + (q ? '?' + q : ''), { method: 'POST' });
  return r.json();
}
function miaBloc(cont, id, racine, apres) {
  if (!cont) return;
  cont.miaId = id;
  clearTimeout(cont.miaMinuteur);
  miaLit(racine, id).then(m => miaRendu(cont, id, racine, apres, m)).catch(() => { cont.textContent = ''; });
}
function miaRendu(cont, id, racine, apres, m) {
  if (!m || m.ok === false || cont.miaId !== id) { cont.textContent = ''; return; }
  const T = m.textes || {};
  const avant = cont.miaInstalle;
  cont.miaInstalle = !!m.installe;
  cont.textContent = '';
  cont.classList.add('mia-bloc');
  const etats = { installe: T.installe, manuel: T.manuel, absent: T.absent, partiel: T.partiel, etranger: T.etranger };
  let st = etats[m.statut] || m.statut;
  if (m.enCours) st = m.pause ? (T.pause + ' : ' + m.pause) : T.en_cours;
  const tete = miaEl('div', { class: 'mia-tete' }, [miaEl('b', { text: m.nom }), miaEl('span', { text: ' · ' + st + (m.installe && m.detail ? ' · ' + m.detail : (!m.installe && m.detail ? ' · ' + m.detail : '')) })]);
  cont.appendChild(tete);
  if (m.simule) cont.appendChild(miaEl('div', { class: 'mia-simule', text: T.simule }));
  if (m.installe && !m.enCours) {
    cont.appendChild(miaEl('div', { class: 'mia-petit', text: (m.statut === 'manuel' ? '' : m.version + ' · ') + T.dossier + ' ' + m.dossier }));
    if (m.desinstallable) {
      const b = miaEl('button', { type: 'button', class: 'discret', text: T.desinstaller });
      b.onclick = async () => { if (!(await msgDemande(T.desinstaller_q))) return; const j = await miaPoste(racine, id, 'desinstalle'); if (!j.ok) msgAvertit(j.erreur); miaBloc(cont, id, racine, apres); if (apres) apres(); };
      cont.appendChild(miaEl('div', { class: 'mia-commandes' }, [b]));
    }
    if (!avant && cont.miaVu && apres) apres();
    cont.miaVu = true;
    return;
  }
  cont.miaVu = true;
  // Sizes, card, licences.
  cont.appendChild(miaEl('div', { class: 'mia-petit', text: T.telecharge + ' : ' + m.telecharge + ' · ' + T.disque + ' : ' + m.disque + (m.vramMin ? ' · ' + T.carte + ' ≥ ' + m.vramMin : '') }));
  if (m.licences && m.licences.length) {
    const l = miaEl('ul', { class: 'mia-licences' });
    m.licences.forEach(x => l.appendChild(miaEl('li', {}, [x.url ? miaEl('a', { href: x.url, target: '_blank', rel: 'noopener noreferrer', text: x.nom }) : miaEl('span', { text: x.nom }),
      miaEl('span', { text: ' — ' + x.licence + (x.note ? ' (' + x.note + ')' : '') })])));
    cont.appendChild(miaEl('div', { class: 'mia-petit' }, [miaEl('b', { text: T.licences }), l]));
  }
  if (m.refus) { cont.appendChild(miaEl('div', { class: 'mia-erreur', text: T.refus + ' : ' + m.refus })); }
  if (m.enCours) {
    const pct = Math.round((m.progres || 0) * 100);
    const barre = miaEl('div', { class: 'mia-barre' }, [miaEl('div', { style: 'width:' + pct + '%' })]);
    cont.appendChild(barre);
    cont.appendChild(miaEl('div', { class: 'mia-petit', text: (m.etapes ? m.etapeN + '/' + m.etapes + ' · ' : '') + m.etape + ' · ' + pct + ' %' }));
    const b = miaEl('button', { type: 'button', class: 'discret', text: T.annuler });
    b.onclick = async () => { await miaPoste(racine, id, 'annule'); miaBloc(cont, id, racine, apres); };
    cont.appendChild(miaEl('div', { class: 'mia-commandes' }, [b]));
  } else if (!m.refus) {
    const ext = !!m.externe;
    const c = miaEl('input', { type: 'checkbox' });
    c.checked = ext || !!MIA_ACC[id];
    c.onchange = () => { MIA_ACC[id] = c.checked; bi.disabled = !c.checked; };
    const bi = miaEl('button', { type: 'button', class: 'primaire', text: m.statut === 'partiel' ? T.reprendre : T.installer });
    bi.disabled = !c.checked;
    const msg = miaEl('div', { class: 'mia-erreur' });
    bi.onclick = async () => {
      bi.disabled = true;
      let j = null;
      try { j = await miaPoste(racine, id, 'installe', 'accepte=' + (c.checked ? 1 : 0)); } catch (e) {}
      if (j && !j.ok) { msg.textContent = j.erreur; bi.disabled = false; return; }
      miaBloc(cont, id, racine, apres);
    };
    if (!ext) cont.appendChild(miaEl('label', { class: 'mia-petit' }, [c, miaEl('span', { text: ' ' + T.accepte })]));
    cont.appendChild(miaEl('div', { class: 'mia-commandes' }, [bi]));
    cont.appendChild(msg);
    if (m.erreur) cont.appendChild(miaEl('div', { class: 'mia-erreur', text: T.echec + ' : ' + m.erreur }));
  }
  if (m.commande && !m.enCours) cont.appendChild(miaEl('div', { class: 'mia-petit' }, [miaEl('span', { text: T.commande + ' ' }), miaEl('code', { text: m.commande })]));
  if (m.lignes && m.lignes.length && (m.enCours || m.erreur)) {
    const d = miaEl('details', { class: 'mia-lignes' }, [miaEl('summary', { text: '…' }), miaEl('pre', { text: m.lignes.join('\n') })]);
    if (cont.miaDetails) d.open = true;
    d.addEventListener('toggle', () => { cont.miaDetails = d.open; });
    cont.appendChild(d);
  }
  if (m.enCours) cont.miaMinuteur = setTimeout(() => { if (document.body.contains(cont)) miaBloc(cont, id, racine, apres); }, 1500);
}
"""

    /** Its look (small, in the page's colours). */
    const val CSS = """
.mia-bloc { margin: 6px 0; padding: 8px; border: 1px solid rgba(127,127,127,.35); border-radius: 6px; font-size: 13px; }
.mia-bloc .mia-petit { font-size: 12px; opacity: .85; margin-top: 4px; }
.mia-bloc .mia-erreur { color: #e8913a; font-size: 12px; margin-top: 4px; }
.mia-bloc .mia-simule { color: #e8913a; font-weight: bold; font-size: 12px; }
.mia-bloc .mia-licences { margin: 2px 0 0 16px; padding: 0; }
.mia-bloc a { color: #5ab8f0; }
.mia-bloc .mia-commandes { margin-top: 6px; display: flex; gap: 6px; }
.mia-bloc .mia-barre { height: 6px; background: rgba(127,127,127,.3); border-radius: 3px; overflow: hidden; margin-top: 6px; }
.mia-bloc .mia-barre div { height: 100%; background: #3ab0e8; }
.mia-bloc .mia-lignes pre { max-height: 140px; overflow: auto; font-size: 11px; white-space: pre-wrap; margin: 2px 0; }
"""
}
