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
 * The page's own messages, in place of the browser's `confirm`, `alert` and `prompt`: a question (`msgDemande`), a warning (`msgAvertit`),
 * a line to type (`msgSaisie`), the reason of a refusal (`msgRaison`) and the stack of passing announcements (`msgAnnonce`).
 *
 * Every question is a modal `<dialog>`: Enter answers yes, Escape or closing it answers no, the focus goes back where it was. A question
 * that cannot be shown answers **no**: nothing is ever done because a dialog failed. Self-contained (its colours fall back on the older
 * pages' variables), so the Journal, the Planche and the remote control page take it too.
 */
object MessagesJs {

    const val STYLE = """
  .msg-dlg { width:min(480px,94vw); max-height:86vh; padding:16px 18px 14px; border-radius:var(--r3, 12px); background:var(--s2, var(--carte, #131C24));
    color:var(--texte, var(--clair, #E6EDF3)); border:1px solid var(--ligne-forte, var(--bord, #22303B)); box-shadow:var(--ombre-pop, 0 10px 40px rgba(0,0,0,.5)); overflow:auto; }
  .msg-dlg::backdrop { background:rgba(4,8,12,.62); }
  .msg-texte { margin:0 0 14px; white-space:pre-wrap; overflow-wrap:anywhere; line-height:1.5; font-size:14px; }
  .msg-champ { display:block; width:100%; box-sizing:border-box; margin:0 0 14px; }
  .msg-boutons { display:flex; justify-content:flex-end; gap:8px; }
  .msg-boutons button { min-width:92px; }
  #msg-pile { position:fixed; right:14px; bottom:34px; z-index:210; display:flex; flex-direction:column; align-items:flex-end; gap:6px; max-width:min(420px,calc(100vw - 28px));
    pointer-events:none; }
  .msg-annonce { pointer-events:auto; padding:8px 14px; border-radius:var(--r2, 10px); background:var(--s2, var(--carte, #1C2833)); color:var(--texte, var(--clair, #E6EDF3));
    border:1px solid var(--ligne-forte, var(--bord, #22303B)); box-shadow:var(--ombre-pop, 0 6px 24px rgba(0,0,0,.4)); font-weight:600; overflow-wrap:anywhere; cursor:default; }
  .msg-annonce.tx { border-color:var(--tx, #FF6B4A); color:#FFD9CF; }
  [data-theme="clair"] .msg-annonce.tx, [data-theme="sable"] .msg-annonce.tx { color:var(--tx, #B3261E); }
  @media (max-width:760px) { #msg-pile { left:10px; right:10px; bottom:66px; align-items:stretch; max-width:none; } }
  /* The rig's short notice (msgPoste): over the page, under the header, never catching a click (a STOP under it stays pressable). */
  #msg-poste { position:fixed; top:56px; left:calc(50% + var(--rail, 0px) / 2); transform:translateX(-50%); z-index:215; pointer-events:none;
    max-width:min(640px,calc(100vw - 28px)); padding:9px 16px 10px; border-radius:var(--r3, 12px); background:color-mix(in srgb, var(--s2, #131C24) 94%, transparent);
    color:var(--texte, var(--clair, #E6EDF3)); border:1px solid var(--ok, #5BD68A); box-shadow:var(--ombre-pop, 0 10px 32px rgba(0,0,0,.45));
    transition:opacity .25s; display:flex; gap:10px; align-items:flex-start; }
  #msg-poste[hidden] { display:none; }
  #msg-poste.fond { opacity:0; }
  #msg-poste .mp-ico { font-size:18px; line-height:1.2; }
  #msg-poste b { display:block; font-size:14px; color:var(--ok, #5BD68A); }
  #msg-poste .mp-t { font-size:13px; line-height:1.45; overflow-wrap:anywhere; }
  #msg-poste.alerte { border-color:var(--warn, #F2B84B); } #msg-poste.alerte b { color:var(--ambre, var(--warn, #F2B84B)); }
  @media (max-width:760px) { #msg-poste { left:10px; right:10px; transform:none; max-width:none; top:52px; } }
"""

    const val SCRIPT = """
// The page's own questions, warnings and announcements (MessagesJs.kt).
const MSG_EN = (document.documentElement.lang || 'fr').slice(0, 2) === 'en';
/** A modal dialog; resolves with what it was closed with ('' for Escape, a closed box or a dialog that could not be shown). */
function msgBoite(texte, boutons, champ) {
  return new Promise(fin => {
    let d = null, rendu = false;
    const avant = document.activeElement;
    const rend = r => { if (rendu) return; rendu = true; try { if (d) d.remove(); } catch (x) {} try { if (avant && avant.focus && document.contains(avant)) avant.focus(); } catch (x) {} fin(r); };
    try {
      d = document.createElement('dialog'); d.className = 'msg-dlg'; d.setAttribute('role', 'alertdialog');
      const p = document.createElement('p'); p.className = 'msg-texte'; p.textContent = String(texte == null ? '' : texte); d.appendChild(p);
      let saisie = null;
      if (champ != null) { saisie = document.createElement('input'); saisie.type = 'text'; saisie.className = 'msg-champ'; saisie.value = String(champ); saisie.setAttribute('aria-label', p.textContent); d.appendChild(saisie); }
      const b = document.createElement('div'); b.className = 'msg-boutons'; d.appendChild(b);
      const ouvert = Date.now();
      let defaut = null;
      boutons.forEach(x => {
        const e = document.createElement('button'); e.type = 'button'; e.textContent = x.t; if (x.defaut) { e.className = 'primaire'; defaut = e; } else e.className = 'discret';
        // A key held down (Enter that opened the question) never answers it.
        e.onclick = () => { if (x.v && Date.now() - ouvert < 300) return; d.close(x.v ? (saisie ? 'v:' + saisie.value : x.v) : ''); };
        b.appendChild(e);
      });
      d.addEventListener('keydown', ev => {
        if (ev.key !== 'Enter') return;
        if (ev.repeat || Date.now() - ouvert < 300) { ev.preventDefault(); return; }
        if (saisie && ev.target === saisie) { ev.preventDefault(); d.close('v:' + saisie.value); }
      });
      d.addEventListener('close', () => rend(d.returnValue || ''));
      document.body.appendChild(d);
      d.showModal();
      if (saisie) { saisie.focus(); saisie.select(); } else if (defaut) defaut.focus();
    } catch (x) { rend(''); }
  });
}
/** A question: true only for a clear yes. Escape, a closed box or a dialog that fails: false. */
function msgDemande(texte, oui, non) {
  return msgBoite(texte, [{ t: non || (MSG_EN ? 'Cancel' : 'Annuler'), v: '' }, { t: oui || 'OK', v: 'oui', defaut: true }]).then(r => r === 'oui', () => false);
}
/** The same from a button's attribute: the deed only after a yes. */
function msgSiOui(texte, fait) { return msgDemande(texte).then(o => { if (o) return fait(); }); }
const MSG_OUVERTS = {};
/** A warning to read and close; the same text is not stacked twice. */
function msgAvertit(texte) {
  const t = String(texte == null ? '' : texte);
  if (MSG_OUVERTS[t]) return MSG_OUVERTS[t];
  const p = msgBoite(t, [{ t: 'OK', v: 'ok', defaut: true }]).then(() => { delete MSG_OUVERTS[t]; }, () => { delete MSG_OUVERTS[t]; });
  MSG_OUVERTS[t] = p;
  return p;
}
/** A line to type: the text, or null when given up (as the browser's prompt). */
function msgSaisie(texte, defaut) {
  return msgBoite(texte, [{ t: MSG_EN ? 'Cancel' : 'Annuler', v: '' }, { t: 'OK', v: 'ok', defaut: true }], defaut == null ? '' : defaut)
    .then(r => r.slice(0, 2) === 'v:' ? r.slice(2) : null, () => null);
}
/** Why SatMe-PC said no: its own words, or that it did not answer. */
function msgRaison(j) {
  if (j == null) return MSG_EN ? 'no answer from SatMe-PC' : 'pas de réponse de SatMe-PC';
  if (typeof j === 'string') return j;
  return j.erreur || j.error || (MSG_EN ? 'refused by SatMe-PC (no reason given)' : 'refusé par SatMe-PC (sans raison donnée)');
}
/**
 * What SatMe-PC just did to the rig (a module started or stopped: frequency and modes), over the page for [ms] then gone by
 * itself; a warning ([alerte]: nothing written) in amber. Never takes the focus nor a click; a newer one replaces it. 0 ms: not shown.
 */
function msgPoste(titre, texte, ms, alerte) {
  try {
    if (!(ms > 0)) return null;
    let d = document.getElementById('msg-poste');
    if (!d) {
      d = document.createElement('div'); d.id = 'msg-poste'; d.setAttribute('role', 'status'); d.setAttribute('aria-live', 'polite');
      d.innerHTML = '<span class="mp-ico" aria-hidden="true"></span><span><b></b><span class="mp-t"></span></span>'; document.body.appendChild(d);
    }
    clearTimeout(d.msgFin); clearTimeout(d.msgFond);
    d.classList.toggle('alerte', !!alerte); d.classList.remove('fond');
    d.querySelector('.mp-ico').textContent = alerte ? '⚠' : '📻';
    d.querySelector('b').textContent = String(titre == null ? '' : titre);
    d.querySelector('.mp-t').textContent = String(texte == null ? '' : texte);
    d.hidden = false;
    d.msgFond = setTimeout(() => d.classList.add('fond'), Math.max(0, ms - 250));
    d.msgFin = setTimeout(() => { d.hidden = true; d.classList.remove('fond'); }, ms);
    return d;
  } catch (x) { return null; }
}
/** A passing announcement, stacked above the status bar: never one over another. */
function msgAnnonce(texte, ms, tx) {
  try {
    let pile = document.getElementById('msg-pile');
    if (!pile) { pile = document.createElement('div'); pile.id = 'msg-pile'; pile.setAttribute('role', 'status'); pile.setAttribute('aria-live', 'polite'); document.body.appendChild(pile); }
    // The sound assistant's offer sits in the same corner: the announcements go above it, never over its buttons.
    const offre = document.getElementById('ason-offre');
    pile.style.bottom = offre && !offre.hidden && offre.getClientRects().length ? Math.round(innerHeight - offre.getBoundingClientRect().top + 6) + 'px' : '';
    const t = String(texte == null ? '' : texte);
    // The same words again: the one shown stays longer, no second copy.
    for (const e of pile.children) if (e.textContent === t && !!tx === e.classList.contains('tx')) { clearTimeout(e.msgFin); e.msgFin = setTimeout(() => e.remove(), ms || 3200); return e; }
    const d = document.createElement('div'); d.className = 'msg-annonce' + (tx ? ' tx' : ''); d.textContent = t; d.title = MSG_EN ? 'Click to close' : 'Cliquer pour fermer';
    d.onclick = () => d.remove();
    pile.appendChild(d);
    while (pile.children.length > 4) pile.firstChild.remove();
    d.msgFin = setTimeout(() => d.remove(), ms || 3200);
    return d;
  } catch (x) { return null; }
}
"""
}
