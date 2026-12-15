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
 * « Publication web » of the telemetry on SatMe-PC's page (the server's side is PublicationTelemetrie): put by the script
 * itself where it goes, so that the pages' HTML is left as it is —
 * - in Réglages › Services en ligne › Site web, under « Quoi envoyer » (whose table already has the « Télémétrie » line,
 *   Sur clic by default): what a document holds (curves, pictures, sounds, an excerpt of the signal) and the automatic
 *   pace (one document every N s at most);
 * - in the Télémesure tab, at the end of its sub-tabs' row: « 🌐 Publier maintenant », shown only while the site is
 *   ready and the kind not « Jamais ».
 * No `$` in the texts: they are Kotlin constants.
 */
object TelemetrieSiteJs {

    const val JS = """
// ------------------------------------------------------------------ « Publication web » of the telemetry (PublicationTelemetrie)
let TLMPUB = null;
const TLMPUB_PERIODES = [30, 60, 120, 300, 600, 900];
async function tlmPubCharge() {
  try { TLMPUB = await (await fetch('api/site/telemetrie')).json(); } catch (x) { TLMPUB = null; }
  const on = !!(TLMPUB && TLMPUB.ok && TLMPUB.module);
  // The settings, under « Quoi envoyer ».
  let r = document.getElementById('site-tlm');
  const suite = document.getElementById('site-suite'), modes = document.getElementById('site-modes');
  if (!r && suite && modes) {
    r = document.createElement('div'); r.id = 'site-tlm'; r.style.marginTop = '8px';
    const table = modes.closest('table');
    if (table && table.parentNode === suite) table.insertAdjacentElement('afterend', r); else suite.appendChild(r);
  }
  if (r) {
    r.hidden = !on;
    if (on) {
      const c = (k, t, titre) => '<label title="' + esc(titre) + '"><input type="checkbox"' + (TLMPUB[k] ? ' checked' : '') + ' onchange="tlmPubRegle(\'' + k + '\', this.checked ? 1 : 0)"> ' + t + '</label>';
      const html = '<div class="petit"><b>Télémétrie</b> — chaque document : le satellite, son passage, les compteurs et :</div>' +
        '<div class="ligne petit">' + c('courbes', 'courbes', 'Chaque valeur décodée (tension, courant, températures…) avec son unité et ses heures, sur 24 h') +
        c('images', 'images SSDV', 'Les images SSDV complètes ou partielles, en miniatures (320 px)') +
        c('sons', 'messages vocaux', 'Les messages vocaux (Codec2 rejoués) en Ogg/Opus') +
        c('extraits', 'extrait du signal', 'Quelques secondes de l’enregistrement du passage (Ogg/Opus) ; décoché d’origine') + '</div>' +
        '<div class="ligne petit">En « Automatique », au plus un envoi toutes les <select onchange="tlmPubRegle(\'periode\', this.value)" style="flex:none">' +
        TLMPUB_PERIODES.filter(x => x >= TLMPUB.periodeMin && x <= TLMPUB.periodeMax).map(x => '<option value="' + x + '"' + (x === TLMPUB.periode ? ' selected' : '') + '>' + (x < 60 ? x + ' s' : (x / 60) + ' min') + '</option>').join('') +
        '</select>, et seulement quand quelque chose de nouveau est décodé. « Sur clic » : le bouton « Publier maintenant » de l’onglet Télémesure.</div>' +
        '<div class="petit aide">Rien sur la station elle-même : ni indicatif, ni position, ni adresse — seulement ce que le satellite a envoyé et quand.' +
        (TLMPUB.message ? ' Dernier : ' + esc(TLMPUB.message) + (TLMPUB.messageMs ? ' (' + hm(TLMPUB.messageMs) + ')' : '') : '') + '</div>';
      if (r.dataset.vu !== html && !(document.activeElement && r.contains(document.activeElement) && document.activeElement.tagName === 'SELECT')) { r.dataset.vu = html; r.innerHTML = html; }
    }
  }
  // « Publier maintenant », at the end of the Télémesure tab's sub-tabs (a link-button: the sub-tabs' buttons are theirs).
  const nav = document.querySelector('#v-tlm .st-nav');
  let b = document.getElementById('tlm-pub-b');
  if (!b && nav) {
    b = document.createElement('a'); b.id = 'tlm-pub-b'; b.href = '#'; b.setAttribute('role', 'button');
    b.style.cssText = 'margin-left:auto;align-self:center;padding:4px 10px;border:1px solid var(--bord);border-radius:var(--r1);font-size:12px;font-weight:600;text-decoration:none;color:var(--cyan);white-space:nowrap';
    b.textContent = '🌐 Publier maintenant';
    b.onclick = ev => { ev.preventDefault(); tlmPubPublie(); };
    b.onkeydown = ev => { if (ev.key === ' ') { ev.preventDefault(); tlmPubPublie(); } };
    nav.appendChild(b);
  }
  if (b) {
    b.hidden = !(on && TLMPUB.pret && TLMPUB.mode !== 'jamais');
    b.style.display = b.hidden ? 'none' : '';
    b.title = !TLMPUB || !TLMPUB.satellite ? 'Envoyer la télémétrie décodée vers le site web (rien de décodé depuis 24 h pour le moment)' :
      'Envoyer vers le site web la télémétrie de ' + TLMPUB.satellite + ' (passage en cours ou dernier)' + (TLMPUB.publie ? ' — déjà publiée à ' + hm(TLMPUB.publie.t) : '') +
      (TLMPUB.mode === 'auto' ? ' · Automatique : au plus toutes les ' + TLMPUB.periode + ' s' : '');
  }
}
async function tlmPubRegle(k, v) {
  try { await fetch('api/site/telemetrie/reglages', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: k + '=' + encodeURIComponent(v) }); } catch (x) {}
  tlmPubCharge();
}
async function tlmPubPublie() {
  let j = null;
  try { j = await (await fetch('api/site/telemetrie/publie', { method: 'POST' })).json(); } catch (x) {}
  const dit = j ? (j.ok ? '🌐 Télémétrie : ' + j.message : '✗ ' + msgRaison(j)) : '✗ ' + msgRaison(null);
  if (typeof toast === 'function') toast(dit); else if (!(j && j.ok)) msgAvertit(dit);
  setTimeout(tlmPubCharge, 1500);
}
tlmPubCharge();
setInterval(() => { const a = document.getElementById('v-reglages'), t = document.getElementById('v-tlm'); if ((a && !a.hidden) || (t && !t.hidden)) tlmPubCharge(); }, 5000);
"""
}
