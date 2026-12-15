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
 * The « Décoder » tab of the Facile interface ([FacilePagePc]): what the decoders of SatMe-PC hear, in big
 * buttons and plain words, receive only.
 *
 * - **SSTV** first: the picture as it builds (line by line, its mode named), the decoder's state, the day's gallery
 *   (a click: the big picture, a download), listening on and off.
 * - **FT8 / FT4**: the recent decodes (UTC time, callsign, square, distance and bearing, strength, message), « CQ only »,
 *   what is new for the log, « note it in the log » (it only fills the log's form: no answer, no call, nothing sent).
 * - **Telemetry**: the SSDV picture being built (packets received of the total), the voice messages (played on a click
 *   only), the values decoded, the latest frames.
 * - **Others**: APRS (heard stations and messages), CW text, METEOR — only those SatMe-PC really has.
 * - A strip at the top says whether the rig, the sound and the decoder are up, one line says what the mode is, and the
 *   satellite followed suggests its mode (the SSTV tab is chosen when the pass of a satellite sending SSTV begins).
 *
 * One state with the complete interface: the page's `S` (api/son, by the stream) for the SSTV and the sound; the other
 * decoders are read (GET) every three seconds, only the tab shown. Pictures come from the same addresses as the
 * complete interface, with their cache. Never an address that transmits, tunes the rig or answers a station.
 * No `$` in the script (a Kotlin template).
 */
object FacileDecodeurPc {

    /** The decoders' modes, in the selector's order: id, French name. « Autres » opens APRS, CW and METEOR. */
    val MODES = listOf("sstv" to "SSTV", "ft8" to "FT8 / FT4", "tlm" to "Télémesure", "autres" to "Autres")
    val AUTRES = listOf("aprs" to "APRS", "cw" to "CW", "meteor" to "METEOR")

    /** What this tab reads (GET) or asks for the reception only (the decoders' listening on and off). */
    val ADRESSES = setOf("api/son", "api/telemesure", "api/telemesure/images", "api/telemesure/direct", "api/telemesure/genesis/voix", "api/sstv/encours", "api/sstv/reglage",
        "api/ft8", "api/aprs", "api/aprs/messages", "api/cw", "api/meteor", "api/meteor/apercu", "api/son/options")

    val HTML: String get() = """
    <section class="fc-vue" id="fc-v-decoder" hidden>
      <div class="fd">
        <div class="fd-haut">
          <div class="fd-etats" id="fd-etats"></div>
          <div class="fd-sug" id="fd-sug" hidden></div>
        </div>
        <div class="fd-modes">
          <span class="fc-seg" id="fd-modes" role="group" aria-label="Mode">${MODES.joinToString("") { (id, nom) -> "<button type=\"button\" class=\"fc-btn\" data-fd=\"$id\"><span data-apt=\"fd_m_$id\">$nom</span></button>" }}</span>
          <span class="fc-seg" id="fd-autres" role="group" aria-label="Autres décodeurs" hidden>${AUTRES.joinToString("") { (id, nom) -> "<button type=\"button\" class=\"fc-btn\" data-fa=\"$id\"><span data-apt=\"fd_m_$id\">$nom</span></button>" }}</span>
          <span class="fc-petit fd-expl" id="fd-expl"></span>
        </div>
        <div class="ca-slot" id="fd-chute" data-ca-mode="sstv"></div>
        <div class="fd-corps">
          <div class="fd-pane" id="fd-p-sstv" hidden>
            <div class="fd-gauche">
              <div class="fc-carte fd-image">
                <div class="fd-etat-sstv"><b id="fd-s-etat"></b><span class="fc-petit" id="fd-s-mode"></span></div>
                <div class="fd-img-boite"><img id="fd-s-img" alt="" hidden><div class="fd-vide" id="fd-s-vide"></div></div>
                <div class="fd-barre" id="fd-s-barre" hidden><i id="fd-s-bar"></i></div>
                <div class="fc-ligne fd-btns"><button type="button" class="fc-btn fc-primaire" id="fd-s-ecoute"></button><a class="fc-btn" id="fd-s-dl" href="#" download hidden data-apt="fd_enregistrer">Enregistrer l'image</a><button type="button" class="fc-btn" id="fd-s-fiche" data-apt="fd_fiche">Ouvrir la fiche complète</button></div>
                <div class="fc-msg" id="fd-s-msg" aria-live="polite"></div>
              </div>
            </div>
            <div class="fc-carte fd-galerie"><div class="fc-t"><span id="fd-g-t">Les images d'aujourd'hui</span> <span id="fd-g-n"></span></div><div class="fd-vigns" id="fd-g"></div></div>
          </div>
          <div class="fd-pane" id="fd-p-ft8" hidden>
            <div class="fc-ligne fd-outils"><button type="button" class="fc-btn fc-primaire" id="fd-f-ecoute"></button>
              <span class="fc-seg" id="fd-f-mode" role="group" aria-label="FT8 ou FT4"><button type="button" class="fc-btn" data-fm="FT8">FT8</button><button type="button" class="fc-btn" data-fm="FT4">FT4</button></span>
              <button type="button" class="fc-btn" id="fd-f-cq" aria-pressed="false" data-apt="fd_cq">CQ seulement</button>
              <span class="fc-petit fd-f-info" id="fd-f-info"></span></div>
            <div class="fc-petit fd-aide-f" id="fd-f-etat"></div>
            <div class="fc-liste fd-f-liste" id="fd-f-liste"></div>
          </div>
          <div class="fd-pane" id="fd-p-tlm" hidden>
            <div class="fd-tlm">
              <div class="fc-carte fd-ssdv"><div class="fc-t" data-apt="fd_ssdv_t">Image SSDV</div><div class="fd-live" id="fd-t-live" style="margin-bottom:6px"></div><div id="fd-t-img"></div></div>
              <div class="fd-tlm-d">
                <div class="fc-carte"><div class="fc-t" data-apt="fd_voix_t">Message vocal du satellite</div><div id="fd-t-voix"></div></div>
                <div class="fc-carte"><div class="fc-t" data-apt="fd_val_t">Valeurs reçues</div><div id="fd-t-val"></div></div>
                <div class="fc-carte fd-trames"><div class="fc-t" data-apt="fd_trames_t">Dernières trames</div><div id="fd-t-trames"></div></div>
              </div>
            </div>
          </div>
          <div class="fd-pane" id="fd-p-aprs" hidden>
            <div class="fc-ligne fd-outils"><button type="button" class="fc-btn fc-primaire" id="fd-a-ecoute"></button><span class="fc-petit" id="fd-a-info"></span></div>
            <div class="fd-aprs"><div class="fc-carte"><div class="fc-t" data-apt="fd_aprs_msg">Messages reçus</div><div class="fd-scroll" id="fd-a-msg"></div></div>
              <div class="fc-carte"><div class="fc-t" data-apt="fd_aprs_st">Stations entendues</div><div class="fd-scroll" id="fd-a-st"></div></div></div>
          </div>
          <div class="fd-pane" id="fd-p-cw" hidden>
            <div class="fc-ligne fd-outils"><button type="button" class="fc-btn fc-primaire" id="fd-c-ecoute"></button><span class="fc-petit" id="fd-c-info"></span></div>
            <div class="fc-petit" id="fd-c-moteur"></div>
            <div class="fc-carte fd-cw"><div class="fd-cw-texte" id="fd-c-texte"></div></div>
${FacileCwEmissionPc.HTML}
          </div>
          <div class="fd-pane" id="fd-p-meteor" hidden>
            <div class="fc-carte fd-meteor"><div class="fd-etat-sstv"><b id="fd-m-etat"></b></div><div class="fd-img-boite"><img id="fd-m-img" alt="" hidden><div class="fd-vide" id="fd-m-vide"></div></div>
              <div class="fc-ligne fd-btns"><button type="button" class="fc-btn" id="fd-m-fiche" data-apt="fd_fiche">Ouvrir la fiche complète</button></div></div>
          </div>
        </div>
      </div>
      <div class="fd-lightbox" id="fd-box" hidden role="dialog" aria-label="Image">
        <div class="fd-box-c"><img id="fd-box-img" alt=""><div class="fd-box-t" id="fd-box-t"></div>
          <div class="fc-ligne"><button type="button" class="fc-btn" id="fd-box-pre">◀</button><a class="fc-btn fc-primaire" id="fd-box-dl" href="#" download data-apt="fd_enregistrer">Enregistrer l'image</a><button type="button" class="fc-btn" id="fd-box-sui">▶</button><button type="button" class="fc-btn" id="fd-box-x" data-apt="fd_fermer">Fermer</button></div></div>
      </div>
    </section>
"""

    const val CSS = """
  /* ---------------------------------------------------------------- Facile › Décoder (FacileDecodeurPc) */
  #facile .fd { flex:1; min-height:0; display:flex; flex-direction:column; gap:10px; }
  #facile .fd-haut { display:flex; flex-direction:column; gap:6px; flex:none; }
  #facile .fd-etats { display:flex; gap:8px; flex-wrap:wrap; }
  #facile .fd-pastille { display:inline-flex; align-items:center; gap:8px; padding:6px 14px; border-radius:999px; background:var(--s2); border:1px solid var(--ligne-forte); font-size:15px; font-weight:700; }
  #facile .fd-pastille i { width:12px; height:12px; border-radius:50%; background:var(--texte-3); flex:none; }
  #facile .fd-pastille.ok i { background:var(--ok); } #facile .fd-pastille.att i { background:var(--warn); } #facile .fd-pastille.non i { background:var(--danger); }
  #facile .fd-vu { width:60px; height:8px; border-radius:4px; background:var(--creux); overflow:hidden; } #facile .fd-vu b { display:block; height:100%; width:0; background:var(--ok); }
  #facile .fd-sug { padding:8px 12px; border-radius:var(--fc-r); border:2px solid var(--info); background:color-mix(in srgb, var(--info) 10%, var(--s2)); font-size:16px; display:flex; gap:12px; align-items:center; flex-wrap:wrap; }
  #facile .fd-sug .fc-btn { min-height:var(--fc-cible); }
  #facile .fd-modes { display:flex; gap:10px; align-items:center; flex-wrap:wrap; flex:none; }
  #facile .fd-expl { flex:1; min-width:220px; font-size:15px; }
  #facile .fd-corps { flex:1; min-height:0; position:relative; }
  #facile .fd-pane { position:absolute; inset:0; display:flex; flex-direction:column; gap:10px; min-height:0; }
  #facile .fd-pane[hidden] { display:none; }
  #facile #fd-p-sstv { flex-direction:row; }
  #facile .fd-gauche { flex:1.3; min-width:0; min-height:0; display:flex; }
  #facile .fd-image { flex:1; min-height:0; display:flex; flex-direction:column; gap:8px; }
  #facile .fd-etat-sstv { display:flex; align-items:baseline; gap:12px; flex-wrap:wrap; }
  #facile .fd-etat-sstv b { font-size:24px; }
  #facile .fd-img-boite { flex:1; min-height:0; display:grid; place-items:center; background:#000; border-radius:var(--r2); border:1px solid var(--ligne); overflow:hidden; }
  #facile .fd-img-boite img { width:100%; height:100%; object-fit:contain; display:block; }
  #facile .fd-vide { color:var(--texte-2); font-size:18px; padding:20px; text-align:center; }
  #facile .fd-barre { height:16px; border-radius:8px; background:var(--creux); overflow:hidden; border:1px solid var(--ligne); } #facile .fd-barre i { display:block; height:100%; width:0; background:var(--mark); transition:width .3s; }
  #facile .fd-galerie { flex:1; min-width:0; min-height:0; display:flex; flex-direction:column; }
  #facile .fd-vigns { flex:1; min-height:0; overflow-y:auto; display:grid; grid-template-columns:repeat(auto-fill, minmax(150px, 1fr)); gap:8px; align-content:start; }
  #facile .fd-vign { display:flex; flex-direction:column; padding:4px; gap:2px; min-height:var(--fc-cible); border:2px solid var(--ligne); border-radius:var(--r2); background:var(--s1); color:var(--texte); cursor:pointer; font-family:inherit; font-size:13px; text-align:left; }
  #facile .fd-vign:hover { border-color:var(--rx); } #facile .fd-vign img { width:100%; aspect-ratio:5/4; object-fit:cover; border-radius:6px; background:#000; }
  #facile .fd-outils { flex:none; }
  #facile .fd-f-info { flex:1; min-width:200px; }
  #facile .fd-aide-f { flex:none; }
  #facile .fd-f-liste { display:flex; flex-direction:column; gap:6px; }
  #facile .fd-f { display:grid; grid-template-columns:78px minmax(110px, 170px) 1fr auto; align-items:center; gap:10px; padding:6px 10px; border:1px solid var(--ligne); border-radius:var(--fc-r); background:var(--s2); min-height:64px; }
  #facile .fd-f.cq { border-left:5px solid var(--ok); } #facile .fd-f.neuf { border-left:5px solid var(--warn); }
  #facile .fd-f .h { font-family:var(--mono); color:var(--texte-2); font-size:15px; }
  #facile .fd-f b { font-size:20px; font-family:var(--mono); } #facile .fd-f .m { font-family:var(--mono); font-size:16px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  #facile .fd-f .s { font-size:13px; color:var(--texte-2); display:block; }
  #facile .fd-tag { font-size:11px; font-weight:800; padding:1px 7px; border-radius:99px; margin-left:6px; vertical-align:2px; border:1px solid currentColor; }
  #facile .fd-tag.cq { color:var(--ok); } #facile .fd-tag.neuf { color:var(--warn); }
  #facile .fd-tlm { flex:1; min-height:0; display:grid; grid-template-columns:1.1fr 1fr; gap:12px; }
  #facile .fd-ssdv, #facile .fd-tlm-d > .fc-carte { min-height:0; overflow-y:auto; }
  #facile .fd-tlm-d { display:flex; flex-direction:column; gap:10px; min-height:0; }
  #facile .fd-trames { flex:1; }
  #facile .fd-ssdv img { width:100%; max-height:36vh; object-fit:contain; background:#000; border-radius:var(--r2); display:block; }
  #facile .fd-val { display:grid; grid-template-columns:1fr 1fr; gap:4px 14px; font-size:17px; } #facile .fd-val span { color:var(--texte-2); } #facile .fd-val b { text-align:right; }
  #facile .fd-miniatures { display:flex; gap:6px; flex-wrap:wrap; margin-top:8px; } #facile .fd-miniatures button { padding:2px; min-height:var(--fc-cible); min-width:var(--fc-cible); border:2px solid var(--ligne); border-radius:var(--r2); background:var(--s1); cursor:pointer; }
  #facile .fd-miniatures img { height:48px; display:block; border-radius:4px; }
  #facile .fd-aprs { flex:1; min-height:0; display:grid; grid-template-columns:1fr 1fr; gap:12px; }
  #facile .fd-aprs .fc-carte { display:flex; flex-direction:column; min-height:0; }
  #facile .fd-scroll { flex:1; min-height:0; overflow-y:auto; font-size:16px; }
  #facile .fd-scroll > div { padding:6px 2px; border-bottom:1px solid var(--ligne); } #facile .fd-scroll b { font-family:var(--mono); } #facile .fd-scroll .moi { color:var(--rx); }
  #facile .fd-cw { flex:1; min-height:0; } #facile .fd-cw-texte { font:700 30px/1.5 var(--mono); color:var(--warn); overflow-y:auto; height:100%; word-break:break-word; }
  #facile .fd-meteor { flex:1; min-height:0; display:flex; flex-direction:column; gap:8px; }
  #facile .fd-lightbox { position:absolute; inset:0; z-index:60; background:var(--voile); display:grid; place-items:center; padding:16px; }
  #facile .fd-lightbox[hidden] { display:none; }
  #facile .fd-box-c { background:var(--s1); border:1px solid var(--ligne-forte); border-radius:var(--fc-r); padding:12px; display:flex; flex-direction:column; gap:10px; max-width:96%; max-height:96%; }
  #facile .fd-box-c img { max-width:100%; max-height:62vh; object-fit:contain; background:#000; border-radius:var(--r2); align-self:center; }
  @media (max-width: 800px) {
    #facile #fd-p-sstv { flex-direction:column; position:static; } #facile .fd-corps { overflow:visible; } #facile .fd-pane { position:static; }
    #facile .fd-gauche, #facile .fd-image { flex:none; } #facile .fd-img-boite { min-height:200px; }
    #facile .fd-tlm, #facile .fd-aprs { display:flex; flex-direction:column; }
    #facile .fd-f { grid-template-columns:70px 1fr; } #facile .fd-f .m { grid-column:1 / -1; white-space:normal; } #facile .fd-f .fc-btn { grid-column:1 / -1; }
    #facile .fd { flex:none; } #facile .fd-vigns { overflow:visible; } #facile .fd-f-liste { overflow:visible; }
  }
"""

    const val JS = """
// ------------------------------------------------------------------ Facile › Décoder (FacileDecodeurPc): what the decoders hear, receive only
// SSTV and the sound come from the page's S (the stream); the others are read every three seconds, the tab shown only.
var FDEC = { mode: 'sstv', autre: 'aprs', dispo: { sstv: true, ft8: false, tlm: false, aprs: false, cw: false, meteor: false }, H: null, T: null, G: null, A: null, AM: null, W: null, M: null,
  sonde: false, cq: false, sigG: '', sigF: '', box: -1, imgs: [], sstvAvant: '', fini: 0, choisi: '', suggere: '', passe: '', tlmSel: '', sondeMs: 0, probeMs: 0, sigT: '', sigA: '', msgs: {} };
const FD_MODES = ['sstv', 'ft8', 'tlm', 'autres'];
const fdUtc = t => new Date(t).toISOString().slice(11, 19);
async function fdGet(u) { try { const r = await fetch(u); return r.ok ? await r.json() : null; } catch (x) { return null; } }
/** Which decoders SatMe-PC really has (asked at the opening, then every half minute). */
async function fdSonde() {
  FDEC.probeMs = Date.now();
  const [h, t, w, m, a] = await Promise.all([fdGet('api/ft8'), fdGet('api/telemesure'), fdGet('api/cw'), fdGet('api/meteor'), fdGet('api/aprs/messages')]);
  if (h) { FDEC.H = h; FDEC.dispo.ft8 = h.present !== false; }
  if (t) { FDEC.dispo.tlm = !t.absent; if (!t.absent) FDEC.T = t; }
  if (w) { FDEC.W = w; FDEC.dispo.cw = w.present !== false; }
  if (m) { FDEC.M = m; FDEC.dispo.meteor = !m.absent && !!(m.actif || m.lignes > 0 || m.sdrActif); }
  if (a) { FDEC.AM = a; }
  FDEC.dispo.aprs = !!(S && S.present && S.aprs !== undefined);
  FDEC.dispo.sstv = !!(S && S.present); FDEC.sonde = true;
  fdRend();
}
function fdecOuvre() { fcModesCharge(); fdSonde(); fdSondeMode(true); fdRend(); }
/** The shown mode's own reading, moderate: every three seconds. */
async function fdSondeMode(force) {
  const m = FDEC.mode === 'autres' ? FDEC.autre : FDEC.mode;
  if (!force && Date.now() - FDEC.sondeMs < 2900) return; FDEC.sondeMs = Date.now();
  if (m === 'ft8') { const h = await fdGet('api/ft8'); if (h) FDEC.H = h; }
  if (m === 'tlm') { const [t, gl, dr] = await Promise.all([fdGet('api/telemesure'), fdGet('api/telemesure/images'), fdGet('api/telemesure/direct')]); if (t) FDEC.T = t; if (gl) FDEC.G = gl; if (dr) FDEC.D = dr; }
  if (m === 'aprs') { const [a, am] = await Promise.all([fdGet('api/aprs'), fdGet('api/aprs/messages')]); if (a) FDEC.A = a; if (am) FDEC.AM = am; }
  if (m === 'cw') { const w = await fdGet('api/cw'); if (w) FDEC.W = w; }
  if (m === 'meteor') { const x = await fdGet('api/meteor'); if (x) FDEC.M = x; }
  fdRend();
}
function fdModeActuel() { return FDEC.mode === 'autres' ? FDEC.autre : FDEC.mode; }
const FD_EXPL = { sstv: ['fd_e_sstv', 'La SSTV : des images envoyées par radio, ligne par ligne.'], ft8: ['fd_e_ft8', 'FT8 et FT4 : de courts messages numériques, décodés toutes les 15 (ou 7,5) secondes.'],
  tlm: ['fd_e_tlm', 'La télémesure : ce que le satellite dit de lui-même (batterie, température), parfois une image ou un message vocal.'], aprs: ['fd_e_aprs', 'L’APRS : de petits messages et positions envoyés par des radioamateurs.'],
  cw: ['fd_e_cw', 'La CW : du texte en morse, lu par SatMe-PC.'], meteor: ['fd_e_meteor', 'METEOR : les images de la Terre prises par des satellites météo russes.'] };
/** The mode a satellite followed suggests, from its transmitters: SSTV, telemetry, APRS or CW. */
function fdSuggestion() {
  const s = E && E.suivi; if (!s) return null;
  const b = (FC.modes && FC.modes[String(s.catnum)]) || [], ems = E.emetteurs || [];
  const txt = ems.map(t => (t.desc || '') + ' ' + (t.mode || '')).join(' ').toUpperCase();
  if (b.includes('SSTV')) return ['sstv', 'fd_sug_sstv', 'sstv'];
  if (/APRS|AFSK/.test(txt) && S && S.aprs !== undefined) return ['aprs', 'fd_sug_aprs', 'aprs'];
  if (/SSDV|GENESIS|CODEC|HADES|BPSK|GMSK|FSK/.test(txt) && FDEC.dispo.tlm) return ['tlm', 'fd_sug_tlm', 'tlm'];
  if (ems.some(t => /^CW/.test((t.mode || '').toUpperCase()) && !t.lineaire) && FDEC.dispo.cw) return ['cw', 'fd_sug_cw', 'cw'];
  return null;
}
function fdMode(m, manuel) {
  if (m === 'aprs' || m === 'cw' || m === 'meteor') { FDEC.mode = 'autres'; FDEC.autre = m; } else FDEC.mode = m;
  if (manuel) FDEC.choisi = fdPasseCle();
  fdSauve(); FDEC.sondeMs = 0; FDEC.sigF = ''; FDEC.sigG = ''; fdSondeMode(true); fdRend();
}
function fdSauve() { fcSauve('satme.facile.decodeur', FDEC.mode + ',' + FDEC.autre); }
const fdPasseCle = () => E && E.suivi && E.passage ? E.suivi.catnum + ':' + E.passage.aos : '';
function fdRend() {
  if (!fcOn() || FC.onglet !== 'decoder' || !S) return;
  const dispo = FDEC.dispo; if (FDEC.sonde && !dispo[FDEC.mode] && FDEC.mode !== 'autres') FDEC.mode = 'sstv';
  const autres = FDEC.dispo.aprs || FDEC.dispo.cw || FDEC.dispo.meteor;
  document.querySelectorAll('#fd-modes [data-fd]').forEach(b => { const id = b.dataset.fd; b.hidden = FDEC.sonde && (id === 'autres' ? !autres : !dispo[id]); b.setAttribute('aria-pressed', id === FDEC.mode); });
  g('fd-autres').hidden = FDEC.mode !== 'autres';
  document.querySelectorAll('#fd-autres [data-fa]').forEach(b => { b.hidden = !dispo[b.dataset.fa]; b.setAttribute('aria-pressed', b.dataset.fa === FDEC.autre); });
  if (FDEC.sonde && FDEC.mode === 'autres' && !dispo[FDEC.autre]) { const k = ['aprs', 'cw', 'meteor'].find(x => dispo[x]); if (k) FDEC.autre = k; else FDEC.mode = 'sstv'; }
  const m = fdModeActuel(), e = FD_EXPL[m];
  txt('fd-expl', e ? fcT(e[0], e[1]) : '');
  ['sstv', 'ft8', 'tlm', 'aprs', 'cw', 'meteor'].forEach(x => { g('fd-p-' + x).hidden = x !== m; });
  { const ca = g('fd-chute'); if (ca) { ca.hidden = m === 'meteor'; if (ca.__ca) ca.__ca.mode(m); } }
  fdEtats(); fdSuggere();
  if (m === 'sstv') fdSstv(); if (m === 'ft8') fdFt8(); if (m === 'tlm') fdTlm(); if (m === 'aprs') fdAprs(); if (m === 'cw') fdCw(); if (m === 'meteor') fdMeteor();
}
/** The strip: the rig, the sound, the decoder of the mode shown — in three words each. */
function fdEtats() {
  const c = E && E.cat, m = fdModeActuel();
  const poste = c && c.connecte ? ['ok', fcT('fd_poste_ok', 'Poste : connecté')] : ['att', fcT('fd_poste_non', 'Poste : pas connecté (facultatif pour écouter)')];
  const son = !S.actif ? ['non', fcT('fd_son_non', 'Son : arrêté')] : S.niveau < 0.003 ? ['att', fcT('fd_son_faible', 'Son : très faible')] : ['ok', fcT('fd_son_ok', 'Son : bon')];
  let dec = ['att', fcT('fd_dec_non', 'Décodeur : à l’arrêt')];
  const ecoute = (S.ecoutent || []);
  if (m === 'sstv') dec = S.sstv && S.actif ? ['ok', fcT('fd_dec_ok', 'Décodeur : à l’écoute')] : dec;
  if (m === 'ft8') dec = FDEC.H && FDEC.H.enMarche ? ['ok', fcT('fd_dec_ok', 'Décodeur : à l’écoute')] : dec;
  if (m === 'aprs') dec = S.aprs && S.actif ? ['ok', fcT('fd_dec_ok', 'Décodeur : à l’écoute')] : dec;
  if (m === 'cw') dec = FDEC.W && FDEC.W.on ? ['ok', fcT('fd_dec_ok', 'Décodeur : à l’écoute')] : dec;
  if (m === 'tlm') dec = FDEC.T && ((FDEC.T.paquets && FDEC.T.paquets.etat && FDEC.T.paquets.etat.actif) || (FDEC.T.genesis && FDEC.T.genesis.option)) ? ['ok', fcT('fd_dec_ok', 'Décodeur : à l’écoute')] : ['att', fcT('fd_dec_tlm_att', 'Décodeur : règle dans l’interface complète')];
  if (m === 'meteor') dec = FDEC.M && FDEC.M.actif ? ['ok', fcT('fd_dec_ok', 'Décodeur : à l’écoute')] : dec;
  const h = [poste, son, dec].map((x, i) => '<span class="fd-pastille ' + x[0] + '"><i></i>' + esc(x[1]) + (i === 1 && S.actif ? '<span class="fd-vu"><b style="width:' + Math.round(Math.min(1, S.niveau) * 100) + '%"></b></span>' : '') + '</span>').join('');
  if (g('fd-etats').dataset.vu !== h) { g('fd-etats').dataset.vu = h; g('fd-etats').innerHTML = h; }
}
/** The suggestion for the satellite followed; the SSTV tab is taken by itself when the pass of a satellite sending SSTV begins. */
function fdSuggere() {
  const box = g('fd-sug'), sg = fdSuggestion(), cle = fdPasseCle(), n = Date.now(), pa = E && E.passage;
  const enCours = pa && n >= pa.aos && n <= pa.los;
  if (sg && sg[0] === 'sstv' && enCours && FDEC.passe !== cle && FDEC.choisi !== cle) { FDEC.passe = cle; fdMode('sstv', false); return; }
  if (!sg || sg[0] === fdModeActuel() || !FDEC.dispo[sg[2]] && sg[2] !== 'sstv') { box.hidden = true; return; }
  box.hidden = false;
  const h = '<span>💡 ' + esc(fcT(sg[1], 'Suggestion')) + ' : <b>' + esc(E.suivi.nom) + '</b></span><button type="button" class="fc-btn" data-sug="' + sg[0] + '">' + esc(fcT('fd_passer', 'Passer sur')) + ' ' + esc(fcT('fd_m_' + sg[2], sg[2].toUpperCase())) + '</button>';
  if (box.dataset.vu !== h) { box.dataset.vu = h; box.innerHTML = h; }
}

// ---- SSTV
function fdSstv() {
  const s = S, n = Date.now(), imgs = (s.images || []);
  if (FDEC.sstvAvant && !s.sstvMode) FDEC.fini = n;
  FDEC.sstvAvant = s.sstvMode || '';
  const recente = imgs[0] && n - imgs[0].t < 90000;
  let etat, mode = '';
  if (!s.actif) etat = fcT('fd_s_son_arret', 'Son arrêté : rien à écouter'); else if (!s.sstv) etat = fcT('fd_s_coupe', 'Décodeur SSTV coupé');
  else if (s.sstvMode) { etat = fcT('fd_s_trouve', 'Signal trouvé : l’image arrive'); mode = s.sstvMode + ' · ' + s.sstvLignes + '/' + s.sstvHauteur + ' ' + fcT('fd_lignes', 'lignes'); }
  else if (n - FDEC.fini < 60000 || recente) { etat = fcT('fd_s_fini', 'Image terminée'); mode = imgs[0] ? imgs[0].mode : ''; }
  else etat = fcT('fd_s_ecoute', 'À l’écoute…');
  txt('fd-s-etat', etat); txt('fd-s-mode', mode);
  const img = g('fd-s-img'), vide = g('fd-s-vide'), barre = g('fd-s-barre');
  let src = '', nom = '';
  if (s.sstvMode) src = 'api/sstv/encours.png?v=' + s.sstvVersion; else if (imgs[0]) { nom = imgs[0].nom; src = 'sstv/' + enc(nom); } else if (s.sstvDerniere) { nom = s.sstvDerniere; src = 'sstv/' + enc(nom); }
  if (src && img.getAttribute('src') !== src) img.src = src;
  img.hidden = !src; vide.hidden = !!src; txt('fd-s-vide', fcT('fd_s_vide', 'Pas encore d’image. Dès qu’un signal SSTV arrive, elle se dessine ici.'));
  barre.hidden = !s.sstvMode; if (s.sstvMode) g('fd-s-bar').style.width = Math.round(100 * s.sstvLignes / Math.max(1, s.sstvHauteur)) + '%';
  const dl = g('fd-s-dl'); dl.hidden = !(nom && !s.sstvMode); if (nom) { dl.href = 'sstv/' + enc(nom); dl.setAttribute('download', nom); }
  const b = g('fd-s-ecoute'); b.className = 'fc-btn fc-gros ' + (s.sstv && s.actif ? 'fc-arret' : 'fc-primaire');
  txt('fd-s-ecoute', s.sstv && s.actif ? fcT('fd_arreter_ecoute', 'Arrêter l’écoute') : fcT('fd_ecouter', 'Écouter'));
  // The day's gallery
  const minuit = new Date(); minuit.setHours(0, 0, 0, 0);
  const auj = imgs.filter(i => i.t >= minuit.getTime()), j = auj.length ? auj : imgs.slice(0, 12); FDEC.imgs = j;
  txt('fd-g-t', auj.length || !j.length ? fcT('fd_galerie', 'Les images d’aujourd’hui') : fcT('fd_galerie_der', 'Les dernières images'));
  const sig = j.map(i => i.nom).join('|') + utc();
  txt('fd-g-n', j.length ? '(' + j.length + ')' : '');
  if (sig !== FDEC.sigG) {
    FDEC.sigG = sig;
    g('fd-g').innerHTML = j.map((i, k) => '<button type="button" class="fd-vign" data-k="' + k + '"><img loading="lazy" alt="" src="sstv/' + escA(enc(i.nom)) + '"><span>' + hm(i.t) + ' · ' + esc(i.mode) + (i.sat ? ' · ' + esc(i.sat) : '') + '</span></button>').join('') ||
      '<div class="fd-vide">' + esc(fcT('fd_g_vide', 'Aucune image aujourd’hui pour le moment.')) + '</div>';
  }
}
function fdBoite(k) {
  const l = FDEC.imgs; if (!l.length) return;
  k = (k + l.length) % l.length; FDEC.box = k; const i = l[k];
  g('fd-box').hidden = false; g('fd-box-img').src = 'sstv/' + enc(i.nom);
  txt('fd-box-t', jourHeure(i.t) + ' · ' + i.mode + (i.sat ? ' · ' + i.sat : '') + ' (' + (k + 1) + '/' + l.length + ')');
  g('fd-box-dl').href = 'sstv/' + enc(i.nom); g('fd-box-dl').setAttribute('download', i.nom);
}

// ---- FT8 / FT4
function fdFt8() {
  const H = FDEC.H; if (!H || H.present === false) return;
  const b = g('fd-f-ecoute'); b.className = 'fc-btn fc-gros ' + (H.enMarche ? 'fc-arret' : 'fc-primaire');
  txt('fd-f-ecoute', H.enMarche ? fcT('fd_arreter_ecoute', 'Arrêter l’écoute') : fcT('fd_ecouter', 'Écouter'));
  document.querySelectorAll('#fd-f-mode [data-fm]').forEach(x => x.setAttribute('aria-pressed', x.dataset.fm === H.mode));
  g('fd-f-cq').setAttribute('aria-pressed', FDEC.cq);
  const c = E && E.cat, f = c && c.connecte && c.dl ? fcMhz(c.dl) + ' MHz' + (c.mode ? ' ' + c.mode : '') : '';
  txt('fd-f-info', (f ? fcT('fd_poste_regle', 'Poste réglé sur') + ' ' + f + ' · ' : fcT('fd_poste_libre', 'Accord du poste : interface complète') + ' · ') + fcT('fd_audio', 'son') + ' ' + H.basse + '–' + H.haute + ' Hz');
  const hor = H.horloge ? fcT('fd_horloge', 'Horloge du PC') + ' ' + (H.horloge.decalage >= 0 ? '+' : '') + H.horloge.decalage + ' s' : '';
  txt('fd-f-etat', [H.diag ? H.diag.titre + (H.diag.detail ? ' : ' + H.diag.detail : '') : '', hor, H.tranches ? H.tranches + ' ' + fcT('fd_creneaux', 'créneaux écoutés') : ''].filter(x => x).join(' · '));
  const l = (H.entendus || []).filter(e => !FDEC.cq || e.cq).slice(0, 60);
  const sig = [FDEC.cq, l.length, l.length ? l[0].t + l[0].texte : '', H.mode].join('|');
  if (sig === FDEC.sigF) return; FDEC.sigF = sig; FDEC.ft8 = l;
  g('fd-f-liste').innerHTML = l.map((e, i) => '<div class="fd-f' + (e.cq ? ' cq' : '') + (e.nouveauPays || e.nouveauCarre ? ' neuf' : '') + '"><span class="h">' + fdUtc(e.t) + '</span>' +
    '<span><b>' + (e.drapeau ? esc(e.drapeau) + ' ' : '') + esc(e.de || '?') + '</b>' + (e.cq ? '<i class="fd-tag cq">CQ</i>' : '') + (e.nouveauPays ? '<i class="fd-tag neuf">' + esc(fcT('fd_nouveau_pays', 'nouveau pays')) + '</i>' : e.nouveauCarre ? '<i class="fd-tag neuf">' + esc(fcT('fd_nouveau_carre', 'nouveau carré')) + '</i>' : '') +
    '<span class="s">' + [e.loc, e.km != null ? e.km.toLocaleString('fr-FR') + ' km · ' + fcT('fc_cap', 'cap') + ' ' + e.az + '° ' + fcRose(e.az) : '', e.db + ' dB'].filter(x => x !== '' && x != null).map(esc).join(' · ') + '</span></span>' +
    '<span class="m" title="' + escA(e.texte) + '">' + esc(e.texte) + '</span>' +
    (e.de ? '<button type="button" class="fc-btn" data-note="' + i + '">' + esc(fcT('fd_noter', 'Noter au carnet')) + '</button>' : '<span></span>') + '</div>').join('') ||
    '<div class="fd-vide">' + esc(H.enMarche ? fcT('fd_f_attente', 'En attente du prochain créneau…') : fcT('fd_f_arret', 'L’écoute est à l’arrêt : touche « Écouter ».')) + '</div>';
}
/** « Noter au carnet »: only fills the log's form (callsign, square, a note); nothing is sent, nobody answered. */
function fdNote(i) {
  const e = (FDEC.ft8 || [])[i]; if (!e) return;
  fcVue('carnet');
  const c = g('fc-c-call'); c.value = (e.de || '').toUpperCase(); g('fc-c-loc').value = e.loc || ''; g('fc-c-loc').dataset.tape = e.loc ? '1' : '';
  g('fc-c-note').value = (e.mode || 'FT8') + ' ' + e.db + ' dB ' + fdUtc(e.t) + ' UTC';
  fcQuiRend(); fcCherche(); fcMsg('fc-c-msg', fcT('fd_note_fait', 'Prérempli depuis le décodeur : vérifie, puis enregistre.'));
}

// ---- Telemetry
function fdTlm() {
  const T = FDEC.T, G = FDEC.G; if (!T) return;
  const imgs = ((G && G.images) || []).filter(i => i.src).sort((a, b) => (b.enCours ? 1 : 0) - (a.enCours ? 1 : 0) || (b.t || 0) - (a.t || 0));
  const sel = imgs.find(i => i.cle === FDEC.tlmSel) || imgs[0];
  // One plain line: is the satellite heard now (the Direct panel's reading, simple version).
  const D = FDEC.D, dx = D && D.rx;
  const lv = !dx ? '' : dx.etat === 'reception' ? '<b style="color:var(--vert)">● ' + esc(td('e.reception')) + '</b> · ' + esc(td('trames')) + ' : ' + ((D.compteurs && D.compteurs.trames) || 0) :
    dx.etat === 'coupe' ? esc(td('e.coupe')) : dx.derniereMs ? esc(td('e.silence', tdSec((Date.now() + (D.t - Date.now()) - dx.derniereMs) / 1000))) : esc(dx.enVue ? td('e.ecoute') : td('e.attente'));
  if (g('fd-t-live').dataset.vu !== lv) { g('fd-t-live').dataset.vu = lv; g('fd-t-live').innerHTML = lv; }
  let h = '';
  if (sel) h = '<img alt="" src="' + escA(sel.src) + '"><div class="fd-etat-sstv" style="margin-top:6px"><b>' + esc(sel.titre || '') + '</b><span class="fc-petit">' + (sel.satellite ? esc(sel.satellite) + ' · ' : '') + esc(sel.enCours ? fcT('fd_ssdv_cours', 'en cours') : fcT('fd_ssdv_fin', 'terminée')) + '</span></div>' +
    '<div class="fd-barre" style="margin-top:6px"><i style="width:' + (sel.pourcent || 0) + '%"></i></div><div class="fc-petit">' + (sel.recus != null ? sel.recus + ' / ' + (sel.total || '?') + ' ' + esc(fcT('fd_paquets', 'paquets reçus')) : '') + '</div>' +
    (imgs.length > 1 ? '<div class="fd-miniatures">' + imgs.slice(0, 8).map(i => '<button type="button" data-ts="' + escA(i.cle) + '" aria-label="' + escA(i.titre || '') + '"><img alt="" src="' + escA(i.src) + '"></button>').join('') + '</div>' : '');
  else h = '<div class="fd-vide">' + esc(fcT('fd_ssdv_vide', 'Pas d’image SSDV pour le moment. Quand un satellite en envoie, elle se construit ici paquet après paquet.')) + '</div>';
  if (g('fd-t-img').dataset.vu !== h) { g('fd-t-img').dataset.vu = h; g('fd-t-img').innerHTML = h; }
  // The voice messages: played on a click only (preload none)
  const gn = T.genesis || {}, vx = (gn.messagesVoix || []).slice(0, 4);
  const vh = vx.map(m => '<div class="fd-vm"><div class="fc-petit">' + hm(m.debut, true) + ' · ' + esc(m.sat || '') + ' · ' + String(m.duree).replace('.', ',') + ' s</div><audio controls preload="none" style="width:100%" src="api/telemesure/genesis/voix?nom=' + enc(m.nom) + '"></audio></div>').join('') ||
    '<div class="fc-petit">' + esc(fcT('fd_voix_vide', 'Pas de message vocal reçu.')) + '</div>';
  if (g('fd-t-voix').dataset.vu !== vh) { g('fd-t-voix').dataset.vu = vh; g('fd-t-voix').innerHTML = vh; }
  // The values and the frames: every decoder's latest
  const fr = [].concat((T.leo && T.leo.trames) || [], (T.essai && T.essai.trames) || [], (T.paquets && T.paquets.trames) || []).sort((a, b) => (b.t || 0) - (a.t || 0));
  const avecM = fr.find(x => x.mesures && x.mesures.length);
  const noms = { 'Tension batterie': fcT('fd_v_bat', 'Batterie'), 'Temp. batterie': fcT('fd_v_temp', 'Température batterie'), 'Numéro de séquence': fcT('fd_v_seq', 'Numéro de trame') };
  const vv = avecM ? '<div class="fd-val">' + avecM.mesures.slice(0, 10).map(m => '<span>' + esc(noms[m.n] || m.n) + '</span><b>' + esc(m.v) + '</b>').join('') + '</div>' + (avecM.message ? '<div class="fc-petit">« ' + esc(avecM.message) + ' »</div>' : '') :
    '<div class="fc-petit">' + esc(fcT('fd_val_vide', 'Aucune valeur décodée pour le moment.')) + '</div>';
  if (g('fd-t-val').dataset.vu !== vv) { g('fd-t-val').dataset.vu = vv; g('fd-t-val').innerHTML = vv; }
  const th = fr.slice(0, 6).map(x => '<div class="fc-petit"><b>' + hm(x.t, true) + '</b> · ' + esc(x.genre || x.sat || (x.ax25 ? x.ax25.de : '') || x.format || '') + (x.ax25 && x.ax25.texte ? ' · ' + esc(x.ax25.texte.slice(0, 60)) : x.message ? ' · ' + esc(x.message.slice(0, 60)) : '') + '</div>').join('') ||
    '<div class="fc-petit">' + esc(fcT('fd_trames_vide', 'Aucune trame reçue.')) + '</div>';
  if (g('fd-t-trames').dataset.vu !== th) { g('fd-t-trames').dataset.vu = th; g('fd-t-trames').innerHTML = th; }
}

// ---- APRS, CW, METEOR
function fdAprs() {
  const b = g('fd-a-ecoute'), on = S.aprs && S.actif; b.className = 'fc-btn fc-gros ' + (on ? 'fc-arret' : 'fc-primaire');
  txt('fd-a-ecoute', on ? fcT('fd_arreter_ecoute', 'Arrêter l’écoute') : fcT('fd_ecouter', 'Écouter'));
  const A = FDEC.A, AM = FDEC.AM;
  txt('fd-a-info', A ? A.nbStations + ' ' + fcT('fd_stations', 'stations') + ' · ' + (A.viaIss || 0) + ' ' + fcT('fd_via_iss', 'via l’ISS') + (A.loin ? ' · ' + fcT('fd_plus_loin', 'la plus loin') + ' ' + Math.round(A.loin).toLocaleString('fr-FR') + ' km' : '') : '');
  const mh = ((AM && AM.messages) || []).slice(0, 25).map(m => '<div class="' + (m.genre === 'moi' ? 'moi' : '') + '"><b>' + esc(m.de) + '</b> → ' + esc(m.a) + ' <span class="fc-petit">' + hm(m.t) + '</span><br>' + esc(m.texte) + '</div>').join('') || '<div class="fc-petit">' + esc(fcT('fd_aprs_pas_msg', 'Aucun message reçu.')) + '</div>';
  if (g('fd-a-msg').dataset.vu !== mh) { g('fd-a-msg').dataset.vu = mh; g('fd-a-msg').innerHTML = mh; }
  const sh = ((A && A.paquets) || []).slice(0, 40).map(p => '<div><b>' + esc(p.src) + '</b> <span class="fc-petit">' + hm(p.t) + (p.km != null ? ' · ' + p.km + ' km' : '') + (p.iss ? ' · ISS' : '') + '</span><br>' + esc(p.txt || p.type) + '</div>').join('') || '<div class="fc-petit">' + esc(fcT('fd_aprs_pas_st', 'Aucune station entendue.')) + '</div>';
  if (g('fd-a-st').dataset.vu !== sh) { g('fd-a-st').dataset.vu = sh; g('fd-a-st').innerHTML = sh; }
}
function fdCw() {
  const W = FDEC.W; if (!W) return;
  const b = g('fd-c-ecoute'); b.className = 'fc-btn fc-gros ' + (W.on ? 'fc-arret' : 'fc-primaire');
  txt('fd-c-ecoute', W.on ? fcT('fd_arreter_ecoute', 'Arrêter l’écoute') : fcT('fd_ecouter', 'Écouter'));
  txt('fd-c-info', W.on ? (W.wpm ? Math.round(W.wpm) + ' ' + fcT('fd_mpm', 'mots/min') : '') + (W.ton ? ' · ' + Math.round(W.ton) + ' Hz' : '') : '');
  const mo = W.moteur || {};
  txt('fd-c-moteur', W.on && mo.utilise ? fcT('fd_cw_m_' + mo.utilise, { gpu: 'Lecture par l’IA, sur la carte graphique.', cpu: 'Lecture par l’IA, sur le processeur.', classique: 'Lecture par le décodeur classique.', aucune: 'Lecture d’une seule note.' }[mo.utilise]) : '');
  const t = String(W.texte || '').slice(-600) || fcT('fd_cw_vide', 'Rien décodé pour le moment.');
  if (g('fd-c-texte').textContent !== t) { g('fd-c-texte').textContent = t; g('fd-c-texte').scrollTop = 1e6; }
}
function fdMeteor() {
  const M = FDEC.M; if (!M) return;
  txt('fd-m-etat', M.actif ? fcT('fd_m_recoit', 'Réception METEOR en cours') + (M.lignes ? ' · ' + M.lignes + ' ' + fcT('fd_lignes', 'lignes') : '') : fcT('fd_m_arret', 'METEOR à l’arrêt'));
  const img = g('fd-m-img'), voir = M.lignes > 0;
  if (voir) { const s = 'api/meteor/apercu.png?v=' + M.lignes; if (img.getAttribute('src') !== s) img.src = s; }
  img.hidden = !voir; g('fd-m-vide').hidden = voir; txt('fd-m-vide', fcT('fd_m_vide', 'Pas encore d’image.'));
}

function fdLie() {
  g('fd-modes').onclick = ev => { const b = ev.target.closest('[data-fd]'); if (b) fdMode(b.dataset.fd === 'autres' ? FDEC.autre : b.dataset.fd, true); };
  g('fd-autres').onclick = ev => { const b = ev.target.closest('[data-fa]'); if (b) fdMode(b.dataset.fa, true); };
  g('fd-sug').onclick = ev => { const b = ev.target.closest('[data-sug]'); if (b) fdMode(b.dataset.sug, true); };
  g('fd-s-ecoute').onclick = async () => { const on = S.sstv && S.actif; await post('api/sstv/reglage?actif=' + (on ? 0 : 1)); try { S = await (await fetch('api/son')).json(); } catch (x) {} fdRend(); };
  g('fd-s-fiche').onclick = async () => { await apRegle('interface', 'complete'); vue('sstv'); };
  g('fd-m-fiche').onclick = async () => { await apRegle('interface', 'complete'); vue('meteor'); };
  g('fd-g').onclick = ev => { const b = ev.target.closest('[data-k]'); if (b) fdBoite(+b.dataset.k); };
  g('fd-box-x').onclick = () => { g('fd-box').hidden = true; };
  g('fd-box').onclick = ev => { if (ev.target === g('fd-box')) g('fd-box').hidden = true; };
  g('fd-box-pre').onclick = () => fdBoite(FDEC.box - 1); g('fd-box-sui').onclick = () => fdBoite(FDEC.box + 1);
  g('fd-f-ecoute').onclick = async () => { const on = FDEC.H && FDEC.H.enMarche; const j = await post('api/ft8?on=' + (on ? 0 : 1) + '&mode=' + enc((FDEC.H && FDEC.H.mode) || 'FT8')); FDEC.sondeMs = 0; fdSondeMode(true); };
  g('fd-f-mode').onclick = async ev => { const b = ev.target.closest('[data-fm]'); if (!b) return; await post('api/ft8?mode=' + b.dataset.fm); FDEC.sigF = ''; FDEC.sondeMs = 0; fdSondeMode(true); };
  g('fd-f-cq').onclick = () => { FDEC.cq = !FDEC.cq; FDEC.sigF = ''; fdRend(); };
  g('fd-f-liste').onclick = ev => { const b = ev.target.closest('[data-note]'); if (b) fdNote(+b.dataset.note); };
  g('fd-t-img').onclick = ev => { const b = ev.target.closest('[data-ts]'); if (b) { FDEC.tlmSel = b.dataset.ts; g('fd-t-img').dataset.vu = ''; fdRend(); } };
  g('fd-a-ecoute').onclick = async () => { const on = S.aprs && S.actif; await post('api/son/options?aprs=' + (on ? 0 : 1)); try { S = await (await fetch('api/son')).json(); } catch (x) {} fdRend(); };
  g('fd-c-ecoute').onclick = async () => { const on = FDEC.W && FDEC.W.on; await post('api/cw?on=' + (on ? 0 : 1) + '&skimmer=1'); FDEC.sondeMs = 0; fdSondeMode(true); };
}
(function () {
  if (window.SATME_TELEPHONE || !g('fd-modes')) return;
  const m = (fcLis('satme.facile.decodeur') || '').split(','); if (FD_MODES.includes(m[0])) FDEC.mode = m[0]; if (['aprs', 'cw', 'meteor'].includes(m[1])) FDEC.autre = m[1];
  fdLie();
  setInterval(() => { if (fcOn() && FC.onglet === 'decoder') { fdSondeMode(false); if (Date.now() - FDEC.probeMs > 30000) fdSonde(); } }, 1000);
  window.addEventListener('keydown', ev => { if (ev.key === 'Escape' && !g('fd-box').hidden) { g('fd-box').hidden = true; ev.stopPropagation(); } }, true);
})();
"""
}
