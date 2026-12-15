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
 * The **« À l'écoute » tile**, written once and shown in the Suivi tab and in the Son tab: the one place where the
 * decoders (SSTV, APRS, FT8/FT4, CW, Phonie) are started and stopped, with one sentence saying who listens to what.
 *
 * One gesture, one place:
 * - the sound card is connected, disconnected and chosen in Réglages › Poste et rotor › Son du poste; the tile and the
 *   Son tab only show its state and lead there;
 * - a decoder is started or stopped by a click on its name in this tile;
 * - « couper à la fin du passage » is the Son tab's (Enregistrement).
 *
 * Receive only: nothing here transmits. Served by the phone (`SATME_TELEPHONE`), the page keeps the phone's own
 * controls in the Son tab (it has no « Son du poste ») and the tile only shows.
 *
 * Plain constants; the JS uses no template literal. The script is put in the page before the main one: it only
 * declares functions, called by the page's `rendSon`, and wires itself once the page is read.
 */
object SonEcoutePagePc {

    const val STYLE = """
  .ec-tuile .ste-decs button { cursor:pointer; }
  .ec-tuile .ste-decs button:disabled { cursor:default; opacity:.6; }
  .ec-qui { margin-top:6px; font-size:var(--fs-s); color:var(--texte-2); }
  .ec-qui.att { color:var(--ambre); }
  #s-vers-sp { margin-left:auto; }
"""

    private const val SOURCE = """
      <div class="ste-l"><span class="ste-src ec-src">—</span><span class="ste-vu" aria-hidden="true"><i class="ec-vu"></i></span>
        <button type="button" class="discret ec-sp" onclick="spOuvre()" title="Connecter, déconnecter, choisir la carte : Réglages › Poste et rotor › Son du poste" data-apt="ec_son_poste">Son du poste…</button></div>"""

    private const val CORPS = """
      <div class="ste-decs ec-decs" role="group" aria-label="Décodeurs : un clic lance ou arrête"></div>
      <div class="ec-qui" role="status"></div>
      <div class="petit ec-msg"></div>
    </div>
"""

    /** The Suivi tab's tile: the source and its level, the decoders, who listens to what. */
    const val TUILE_SUIVI = """
    <div class="carte ec-tuile" id="st-ecoute" data-tuile="ecoute" data-pli="ecoute" data-pli-nom="À l'écoute : son et décodeurs">
      <div class="t" data-apt="ap_ecoute">À l'écoute</div>""" + SOURCE + CORPS

    private const val TUILE_SON = """
    <div class="carte ec-tuile" id="so-ecoute" data-tuile="ecoute" data-pli="ecoute" data-pli-nom="À l'écoute : les décodeurs">
      <div class="t">À l'écoute : les décodeurs</div>""" + CORPS

    const val SCRIPT = """
// ------------------------------------------------------------------ the « À l'écoute » tile (Suivi and Son): the one place that starts the decoders
// [key in api/son's « ecoutent », label, its tab (the phone's click)]
const EC_DEC = [['SSTV', 'SSTV', 'sstv'], ['APRS', 'APRS', 'aprs'], ['FT8', 'FT8/FT4', 'ft8'], ['CW', 'CW', ''], ['Phonie', 'Phonie', '']];
function ecCle(d) { return d === 'FT4' ? 'FT8' : d; }
function ecListe(l) { return l.length < 2 ? l.join('') : l.slice(0, -1).join(', ') + APT('ec_et', ' et ') + l[l.length - 1]; }
/** Who listens to what, in one sentence: [text, someone waits for the sound]; [court] where the source is named just above. */
function ecQui(s, court) {
  const ec = s.ecoutent || [];
  if (!ec.length) return [APT('ec_aucun', 'Aucun décodeur lancé : un clic sur son nom le lance.'), false];
  const src = s.actif ? spNomSource(s.appareil || s.carte) : '';
  const d = s.sstvDetail;
  // The SSTV decoder can take the receiver's sound itself, whatever the card does.
  const sstvSdr = !!(d && d.sourceActive && d.sourceActive.indexOf('clé SDR') === 0 && src !== 'Récepteur SDR');
  const par = {}, ordre = [];
  ec.forEach(n => {
    const q = n === 'Phonie' ? APT('ec_src_phonie', 'la source réglée dans sa carte') : n === 'SSTV' && sstvSdr ? APT('ec_src_sdr', 'le récepteur SDR') : src;
    if (!par[q]) { par[q] = []; ordre.push(q); }
    par[q].push(n);
  });
  const t = ordre.map(q => ecListe(par[q]) + (q ? (par[q].length > 1 ? APT('ec_ecoutent', ' écoutent ') : APT('ec_ecoute', ' écoute ')) + (court && q === src ? APT('ec_cette', 'cette source') : q)
    : par[q].length > 1 ? APT('ec_attendent', ' attendent le son : il est déconnecté (Son du poste)') : APT('ec_attend', ' attend le son : il est déconnecté (Son du poste)'))).join(' · ');
  return [t + '.', !!par['']];
}
function ecRend() {
  const s = S, tel = !!window.SATME_TELEPHONE;
  document.querySelectorAll('.ec-tuile').forEach(c => {
    if (c.offsetParent === null) return;
    const q = k => c.querySelector(k), src = q('.ec-src');
    if (!s || !s.present) { if (src) src.textContent = APT('ap_ecoute_absent', 'Pas de son ici'); return; }
    const ec = (s.ecoutent || []).map(ecCle);
    if (src) {
      src.textContent = s.actif ? spNomSource(s.appareil || s.carte) : APT('ec_deconnecte', 'Son déconnecté');
      const v = q('.ec-vu');
      v.style.width = (s.actif ? Math.round(Math.min(1, s.niveau || 0) * 100) : 0) + '%';
      v.style.background = s.niveau > 0.9 ? 'var(--danger)' : s.niveau < 0.003 ? 'var(--warn)' : 'var(--ok)';
      src.style.color = s.actif ? '' : 'var(--rose)';
      q('.ec-sp').hidden = tel;
    }
    const ph = g('ph-carte');
    const h = EC_DEC.filter(x => x[0] !== 'Phonie' || (ph && !ph.hidden)).map(x => {
      const on = ec.includes(x[0]);
      const titre = tel ? (on ? APT('ap_ecoute_on', 'À l’écoute') : APT('ap_ecoute_off', 'Pas à l’écoute')) + (x[2] ? ' — ' + APT('ap_ecoute_ouvrir', 'clic : son onglet') : '')
        : x[1] + (on ? APT('ec_clic_arret', ' est à l’écoute — clic : l’arrêter') : APT('ec_clic_lance', ' est arrêté — clic : le lancer'));
      return '<button type="button" data-d="' + x[0] + '" data-o="' + x[2] + '" aria-pressed="' + on + '" class="' + (on ? 'on' : '') + '" title="' + escA(titre) + '">' + esc(x[1]) + '</button>';
    }).join('');
    const b = q('.ec-decs'); if (b.innerHTML !== h) b.innerHTML = h;
    const qui = tel ? ['', false] : ecQui(s, !!src), e = q('.ec-qui');
    if (e.textContent !== qui[0]) e.textContent = qui[0];
    e.classList.toggle('att', qui[1]);
    const m = s.conseil ? s.conseil.texte : s.enregistrement ? '● ' + APT('ap_ecoute_enr', 'Enregistrement du son en cours') : '';
    if (q('.ec-msg').textContent !== m) q('.ec-msg').textContent = m;
  });
  // The Son tab's card: its state in a pill, and the way to the one place that connects it.
  const p = g('s-pastille');
  if (p && s && s.present && !tel) {
    p.textContent = s.actif ? APT('ec_on', 'connectée') : APT('ec_off', 'déconnectée');
    p.classList.toggle('marche', !!s.actif); p.classList.toggle('coupe', !s.actif);
    const v = g('s-vers-sp');
    v.textContent = s.actif ? APT('ec_regler', 'Régler dans Son du poste…') : APT('ec_connecter', 'Connecter dans Son du poste…');
    v.classList.toggle('primaire', !s.actif);
  }
}
/** A decoder started or stopped: the same requests as everywhere before, asked from here only. */
async function ecBascule(d, on) {
  let j = null;
  if (d === 'SSTV' || d === 'APRS') j = await post('api/son/options?' + d.toLowerCase() + '=' + (on ? 1 : 0));
  else if (d === 'CW') j = await post('api/cw?on=' + (on ? 1 : 0));
  else if (d === 'FT8') j = await post('api/ft8?on=' + (on ? 1 : 0));
  else if (d === 'Phonie') j = await phRegle('on=' + (on ? 1 : 0));
  const nom = (EC_DEC.find(x => x[0] === d) || [d, d])[1];
  if (j && j.ok === false) annonce(nom + ' : ' + (j.erreur || 'pas de réponse de SatMe-PC'));
  else annonce(nom + (on ? APT('ec_lance', ' : décodeur lancé') : APT('ec_arrete', ' : décodeur arrêté')));
  await hsRafraichit();
  if (typeof ticCw === 'function') ticCw();
}
document.addEventListener('click', ev => {
  const b = ev.target.closest && ev.target.closest('.ec-tuile .ec-decs button[data-d]'); if (!b) return;
  if (window.SATME_TELEPHONE) { if (b.dataset.o) vue(b.dataset.o); return; }
  b.disabled = true;
  ecBascule(b.dataset.d, b.getAttribute('aria-pressed') !== 'true');
});
document.addEventListener('DOMContentLoaded', () => {
  // The phone has no « Son du poste »: its Son tab keeps its own start, stop and decoder boxes.
  if (!window.SATME_TELEPHONE) return;
  ['s-tel', 's-tel-dec'].forEach(i => { const e = g(i); if (e) e.hidden = false; });
  ['so-ecoute', 's-vers-sp', 's-pastille', 's-ou'].forEach(i => { const e = g(i); if (e) e.hidden = true; });
  // The SSTV tab's way to the decoders: on the phone they are the Son tab's own boxes, not the tile.
  const v = g('sstv-vers-ecoute'); if (v) { v.removeAttribute('data-apt'); v.textContent = 'Lancer ou arrêter : onglet Son'; v.title = ''; }
});
"""

    /** In the Son tab, the lot's single insertion: the tile, with its style and script. */
    const val BLOC_SON = TUILE_SON + "<style>" + STYLE + "</style>\n<script id=\"son-ecoute\">" + SCRIPT + "</script>\n"
}
