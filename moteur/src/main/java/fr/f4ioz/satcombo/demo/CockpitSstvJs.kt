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
 * The SSTV tab's right column: three sub-tabs, « TX », « Réglages », « Infos ». **One transmitting zone**: the « TX »
 * preview is the picture as the server draws it, and ÉMETTRE sends that very picture by the way chosen under it (the
 * Pluto or the bladeRF, or the rig: its sound and its PTT). A click on a received picture (« Dernières reçues ») puts it
 * in the picture — inset, background or a whole reply —, dragging one onto the preview too. What is selected in the
 * preview (a text, the inset, the logo, the background) has its tools on one line under it; its corner resizes it.
 * Pictures made ready wait in a tray; one click brings one back to the preview. The column folds to a thin bar.
 *
 * **Nothing leaves without the operator**: each picture goes on its own click and a confirmation (`confirm`), through
 * the controller of every transmission (`txPeutDemarrer`), with the page's gesture header; when it is out nothing else
 * starts. ARRÊT is always on screen, and Escape stops everything as before.
 */
object CockpitSstvJs {

    /** The bar at the top of the column: always there, also when folded. */
    const val BARRE = """  <div class="sx-tx" id="sx-tx" role="toolbar" aria-label="Émission SSTV">
    <span class="sx-tx-t">TX</span><span id="sx-tx-pastille" class="pastille" style="color:var(--gris)">arrêtée</span><span class="petit sx-tx-pc" id="sx-tx-pc"></span>
    <span class="petit sx-tx-sel" id="xc-sel-t"></span>
    <button class="emettre" id="sx-tx-go" onclick="xcEmettre()" title="Émettre l’image de l’aperçu (une confirmation est demandée ; rien ne part tout seul)">ÉMETTRE</button><button class="arret-tx" id="sx-tx-stop" onclick="xcArrete()" title="Arrêter tout de suite l’émission SSTV (Pluto, bladeRF ou poste)">ARRÊT</button>
    <button type="button" class="sx-replie-b" id="sx-replie" aria-expanded="true" aria-controls="sx-p-tx" onclick="xcReplie()" title="Replier la colonne d’émission : la réception prend toute la largeur (ÉMETTRE grisé, ARRÊT gardé)">⇥</button>
  </div>
"""

    /** « TX »: the picture, its tools, the way, the tray of pictures made ready. */
    const val HTML = """    <div class="xc" id="xc">
      <section class="xc-et xc-image" aria-label="L’image à émettre">
        <div class="ligne xc-dep"><span class="petit">Modèle</span><span class="xc-modeles" id="xc-modeles"></span>
          <button type="button" onclick="xcModeleGarde()" title="Garder cette image comme modèle (sans le correspondant)">★ Garder…</button><button type="button" id="xc-modele-x" onclick="xcModeleSuppr()" title="Supprimer ce modèle à vous" hidden>✕</button>
          <button type="button" id="xc-annule" onclick="xcAnnule()" style="margin-left:auto" title="Annuler la dernière modification" disabled>↶ Annuler</button></div>
        <div class="ligne xc-qso"><label>À <input id="xc-dx" maxlength="12" oninput="xcChamps()" placeholder="F4XYZ" title="L’indicatif du correspondant ({DX} dans les textes)"></label><label>RST <input id="xc-rst" maxlength="8" oninput="xcChamps()" placeholder="595"></label><label>Loc <input id="xc-loc" maxlength="8" oninput="xcChamps()" placeholder="JN18"></label><span class="petit xc-taille" id="xc-taille"></span></div>
        <div class="xc-cadre" id="xc-cadre" title="Cliquer un élément pour le modifier, le glisser pour le placer, son coin pour l’agrandir ; glisser le fond pour le recadrer, la molette pour zoomer">
          <div class="xc-img" id="xc-img"><img id="xc-apercu" alt="Aperçu de l’image à émettre, telle qu’elle partira" draggable="false"><div class="xc-calques" id="xc-calques"></div></div>
        </div>
        <div class="xc-sel" id="xc-sel" aria-label="L’élément choisi dans l’image"></div>
        <div class="ligne xc-src"><span class="petit xc-l">Fond</span><button type="button" onclick="xcFichier()" title="Une image de ce PC (ou la coller avec Ctrl+V, ou la déposer sur l’aperçu)">Photo…</button><button type="button" onclick="xcFond('mire')" title="La mire SatMe, l’indicatif et le locator dessus">Mire</button>
          <select id="xc-planche" onchange="if (this.value) xcFond('planche:' + this.value)" title="Une planche SSTV en fond"><option value="">Planche…</option></select><button type="button" onclick="xcFond('uni')" title="Un fond uni">Uni</button></div>
        <div class="ligne xc-src"><span class="petit xc-l">Ajouter</span><button type="button" onclick="xcTexteAjoute('')">Texte</button><select id="xc-champ" onchange="xcChamp(this)" title="Un champ remplacé à l’émission"><option value="">Champ…</option><option value="{DX}">indicatif du correspondant</option><option value="UR {RST}">UR + RST</option><option value="{MOI}">mon indicatif</option><option value="{MONLOC}">mon locator</option><option value="{LOC}">son locator</option><option value="{UTC}">heure UTC</option><option value="{DATE}">date</option></select><button type="button" onclick="xcLogo()" title="Un logo (une image de ce PC) en haut à droite">Logo…</button>
          <label class="petit"><input type="checkbox" id="xc-cadre-on" onchange="xcCadre()"> cadre</label><input type="color" id="xc-cadre-c" value="#ffd54a" oninput="xcCadre()" title="Couleur du cadre">
          <input id="xc-fichier" type="hidden"><input id="xc-logo-f" type="hidden"></div>
      </section>
      <section class="xc-et" aria-label="Mode et voie d’émission">
        <div class="ligne"><span class="petit xc-l">Mode</span><select id="xc-mode" onchange="xcMode(this.value)" title="Le mode SSTV : la taille de l’image et la durée"></select>
          <label class="petit" title="Votre indicatif envoyé en FSK juste après l’image (comme MMSSTV) : le décodeur d’en face l’affiche"><input type="checkbox" id="xc-fsk" onchange="xcFsk(this.checked)"> identifiant FSK</label>
          <button type="button" id="xc-ajoute" onclick="xcAjoute()" style="margin-left:auto" title="Garder cette image prête en bas, pour plus tard (rien n’est émis)">Mettre de côté ↓</button></div>
        <div class="ligne xc-voies" role="radiogroup" aria-label="Voie d’émission"><span class="petit xc-l">Par</span>
          <label class="petit"><input type="radio" name="xc-voie" value="poste" onchange="xcVoie(this.value)"> le poste</label>
          <label class="petit"><input type="radio" name="xc-voie" value="pluto" onchange="xcVoie(this.value)"> Pluto / bladeRF</label>
          <select id="xc-ctx" onchange="xcCtx()" title="Où va l’émission. « Vers un satellite » : les sous-bandes satellites (145,8–146, 435–438, 1260–1270 MHz ; QO-100 en BLU) ; jamais 145,800 MHz (ISS)"><option value="air">à l’antenne</option><option value="sat">vers un satellite</option><option value="charge">test sur charge (Pluto)</option><option value="int">essai en intérieur (Pluto)</option></select></div>
        <div class="ligne" id="xc-niveau-l" hidden><span class="petit xc-l">Son</span><input type="range" id="xc-niveau" min="-40" max="-3" step="1" onchange="xcNiveau(this.value)" oninput="txt('xc-niveau-v', this.value + ' dB')" title="Le niveau du son envoyé au poste"><span class="petit" id="xc-niveau-v"></span></div>
        <div class="ligne" id="xc-pluto" hidden><select id="xs-emetteur" onchange="xsRegle('emetteur', this.value)" title="L’émetteur"><option value="pluto">ADALM-PLUTO</option><option value="bladerf">bladeRF 2.0</option></select>
          <span id="xs-mhz-l"><input id="xs-mhz" style="width:92px" onchange="xsRegle('mhz', this.value)" title="Fréquence (MHz)"><span class="petit"> MHz</span></span>
          <select id="xs-modulation" onchange="xsRegle('modulation', this.value)" title="Modulation"><option value="nbfm">FM étroite</option><option value="usb">BLU haute (USB)</option><option value="lsb">BLU basse (LSB)</option></select>
          <label class="petit" title="Gain d’émission">gain <input id="xs-gain" type="number" step="1" min="-89" max="0" style="width:54px" onchange="xsRegle('gain', this.value)"> dB</label></div>
        <div class="petit xc-info" id="xc-voie-info"></div>
        <div class="e-charge" id="xs-charge-avert" hidden>⚠ TEST SUR CHARGE : la sortie TX doit aller sur une charge fictive 50 Ω ou un atténuateur, JAMAIS sur une antenne ni sur un amplificateur. Gain bridé à −40 dB.</div>
        <div id="xs-int-l" hidden>
          <div class="e-legal">⚠ ESSAI EN INTÉRIEUR : une vraie émission radio. Réservé à un radioamateur titulaire d’une licence, sous son indicatif (écrit sur l’image), dans une bande amateur (23 cm 1240–1300 MHz ou 13 cm 2300–2450 MHz, hors sous-bandes satellites), à −40 dB au plus, à l’intérieur, sur une petite antenne, 5 minutes au plus. Jamais d’amplificateur.</div>
          <div class="ligne"><span class="petit">Fréquence (MHz)</span><input id="xs-int-mhz" style="max-width:120px" onchange="xsRegle('intMhz', this.value)">
            <button type="button" onclick="xsRegle('intMhz', mhz3(XS ? XS.intDefautKhz : 1245000))" title="23 cm, hors des parties partagées">1245</button></div>
        </div>
        <div class="avert xc-refus" id="xc-refus"></div><div class="avert" id="xs-avert"></div>
        <div class="petit" id="xs-boucle"></div><div class="petit" id="xs-msg"></div>
        <div class="petit xc-msg" id="xc-msg" role="status"></div>
        <div class="xc-barre"><div id="xc-barre"></div></div>
      </section>
      <section class="xc-et" aria-labelledby="xc-t4"><h4 id="xc-t4">Images prêtes <span class="petit xc-aide">un clic la remet dans l’aperçu ; rien ne part tout seul</span><button type="button" class="xc-vide" id="xc-vide" onclick="xcVide()" title="Retirer les images déjà émises ou coupées" hidden>Retirer les émises</button></h4>
        <div class="xc-file" id="xc-file"></div>
      </section>
    </div>
"""

    /** « Infos »: the return check of a transmission to QO-100, the pictures sent. */
    const val INFOS = """    <section class="xc-et xc" id="xc-retour" hidden aria-labelledby="xc-t5"><h4 id="xc-t5">Contrôle du retour QO-100</h4>
      <div class="xc-ret"><figure><img id="xc-ret-e" alt="Image émise"><figcaption class="petit">émise</figcaption></figure><figure><img id="xc-ret-r" alt="Image reçue de la descente"><figcaption class="petit">reçue</figcaption></figure><div class="petit" id="xc-ret-t"></div></div>
    </section>
    <section class="xc-et" aria-labelledby="xc-t6"><h4 id="xc-t6">Images émises</h4><div class="xc-histo petit" id="xc-histo">aucune</div></section>
"""

    /** What a click on a received picture does while « TX » is shown (in « Dernières reçues »). */
    const val CLIC = """<select id="xc-clic" onchange="xcClicGarde(this.value)" title="Ce que fait un clic sur une image reçue quand l’onglet TX est ouvert (on peut aussi la glisser sur l’aperçu)"><option value="vignette">clic : l’incruster</option><option value="fond">clic : en fond</option><option value="reponse">clic : lui répondre</option><option value="voir">clic : la voir</option></select>"""

    const val CSS = """
  /* ---------------------------------------------------------------- SSTV cockpit: the transmitting column (CockpitSstvJs) */
  @media (min-width:1101px) {
    .sx { --sx-cote:calc(42% - 4px); }
    .sx.sx-replie { --sx-cote:48px; }
  }
  .sx-cote > .sx-tx { flex:none; display:flex; align-items:center; gap:6px; height:38px; box-sizing:border-box; padding:0 8px; border:1px solid var(--bord); border-radius:var(--r3); background:var(--carte); white-space:nowrap; overflow:hidden; }
  .sx-tx-t { font-weight:800; font-size:12px; color:var(--gris); letter-spacing:.06em; }
  .sx-tx-pc { min-width:34px; font-variant-numeric:tabular-nums; }
  .sx-tx-sel { flex:1; min-width:0; overflow:hidden; text-overflow:ellipsis; }
  .sx-replie-b { flex:none; padding:2px 8px !important; }
  .sx.sx-replie .sx-cote > .st { display:none; }
  .sx.sx-replie .sx-cote > .sx-tx { flex-direction:column; height:auto; flex:1 1 auto; padding:8px 4px; gap:10px; justify-content:flex-start; }
  .sx.sx-replie .sx-tx > .sx-tx-t, .sx.sx-replie .sx-tx > .sx-tx-sel, .sx.sx-replie .sx-tx > .sx-tx-pc { display:none; }
  .sx.sx-replie .sx-tx > .pastille { writing-mode:vertical-rl; }
  .sx.sx-replie .sx-tx button.emettre, .sx.sx-replie .sx-tx button.arret-tx { writing-mode:vertical-rl; padding:10px 4px !important; }
  .sx.sx-replie .sx-tx button.emettre { opacity:.45; filter:grayscale(1); pointer-events:none; }
  #sx-p-tx, #sx-p-info, #sx-p-reg { display:flex; flex-direction:column; gap:6px; }
  #sx-p-tx[hidden], #sx-p-info[hidden], #sx-p-reg[hidden] { display:none; }
  #sx-p-info > *, #sx-p-reg > * { flex:none; margin:0 !important; }
  .xc { display:flex; flex-direction:column; gap:6px; }
  /* « TX » fills the column: the preview takes the height the rest leaves. */
  #xc { flex:1 0 auto; }
  #xc > .xc-image { flex:1 0 auto; }
  /* Compact controls: everything fits the column at 1400×900. */
  #v-sstv .xc input:not([type=checkbox]):not([type=radio]):not([type=range]), #v-sstv .xc select, #v-sstv .xc button, #v-sstv #xc-clic { font-size:12px; padding:2px 6px; height:24px; box-sizing:border-box; }
  #v-sstv .xc input[type=color] { width:26px; height:22px; padding:0; border:1px solid var(--bord); border-radius:4px; background:none; flex:none; }
  #v-sstv .xc .ligne { margin-top:0; gap:4px; }
  #v-sstv .xc label.petit { display:inline-flex; align-items:center; gap:3px; }
  .xc-et { border:1px solid var(--bord); border-radius:var(--r3); background:var(--carte); padding:5px 8px 6px; display:flex; flex-direction:column; gap:4px; }
  .xc-et h4 { display:flex; align-items:center; gap:7px; margin:0; font-size:13px; white-space:nowrap; overflow:hidden; }
  .xc-et h4 .xc-aide { font-weight:400; overflow:hidden; text-overflow:ellipsis; min-width:0; }
  .xc-l { flex:none; min-width:44px; }
  .xc-dep { flex-wrap:wrap; }
  .xc-modeles { display:inline-flex; flex-wrap:wrap; gap:4px; }
  .xc-modeles button { max-width:120px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  #v-sstv .xc-modeles button.actif { border-color:var(--cyan); color:var(--cyan); }
  .xc-src { flex-wrap:wrap; }
  .xc-src select { max-width:130px; }
  .xc-taille { margin-left:auto; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .xc-cadre { position:relative; flex:1 0 190px; min-height:0; background:var(--creux); border-radius:var(--r2); overflow:hidden; display:grid; place-items:center; contain:size; }
  .xc-cadre.xc-depot { outline:2px dashed var(--cyan); outline-offset:-3px; }
  .xc-img { position:relative; touch-action:none; cursor:grab; }
  .xc-img img { position:absolute; inset:0; width:100%; height:100%; image-rendering:pixelated; user-select:none; }
  .xc-img img:not([src]) { visibility:hidden; }
  .xc-calques { position:absolute; inset:0; }
  .xc-h { position:absolute; box-sizing:border-box; border:1px dashed rgba(255,255,255,.7); outline:1px dashed rgba(0,0,0,.55); cursor:move; }
  .xc-h:hover, .xc-h.xc-act { border-color:var(--cyan); outline-color:var(--cyan); background:color-mix(in srgb, var(--cyan) 12%, transparent); }
  .xc-coin { position:absolute; right:-1px; bottom:-1px; width:13px; height:13px; box-sizing:border-box; border:2px solid #06131A; background:var(--cyan); border-radius:3px 0 0 0; cursor:nwse-resize; display:none; }
  .xc-h:hover > .xc-coin, .xc-h.xc-act > .xc-coin { display:block; }
  /* The tools of what is selected: one line, always there, so nothing moves. */
  .xc-sel { flex:none; display:flex; align-items:center; gap:5px; min-height:30px; box-sizing:border-box; padding:2px 6px; border-radius:var(--r2); background:color-mix(in srgb, var(--cyan) 9%, var(--creux)); white-space:nowrap; overflow:hidden; font-size:12px; }
  .xc-sel b { flex:none; max-width:45%; overflow:hidden; text-overflow:ellipsis; }
  .xc-sel input[type=text] { flex:1; min-width:60px; }
  .xc-sel input[type=range] { width:96px; min-width:50px; padding:0; }
  .xc-sel button { flex:none; }
  .xc-qso label { display:inline-flex; gap:3px; align-items:center; font-size:12px; color:var(--gris); }
  .xc-qso input { width:52px; } .xc-qso input#xc-dx { width:74px; }
  .xc-voies { flex-wrap:wrap; }
  .xc-info { line-height:1.35; }
  .xc-msg { min-height:15px; line-height:15px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; color:var(--cyan); }
  .xc-file { display:flex; gap:6px; overflow-x:auto; overflow-y:hidden; min-height:86px; align-items:stretch; scrollbar-width:thin; }
  .xc-el { flex:none; width:84px; display:flex; flex-direction:column; gap:2px; padding:4px; border:1px solid var(--bord); border-radius:var(--r2); background:var(--creux); cursor:pointer; font-size:11px; }
  .xc-el img { width:100%; aspect-ratio:5 / 4; object-fit:contain; background:#000; border-radius:3px; }
  .xc-el.xc-choisi { border-color:var(--cyan); box-shadow:0 0 0 1px var(--cyan) inset; }
  .xc-el.envoyee, .xc-el.coupee { opacity:.6; }
  .xc-el.encours { border-color:var(--rose, #C62828); }
  .xc-el-l { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; font-variant-numeric:tabular-nums; }
  .xc-el-b { display:flex; gap:3px; justify-content:flex-end; position:absolute; top:6px; right:6px; }
  #v-sstv .xc-el-b button { padding:0 5px; font-size:11px; height:20px; opacity:.85; }
  .xc-el { position:relative; }
  #v-sstv .xc-vide { margin-left:auto; padding:1px 7px; font-size:11px; height:20px; }
  .xc-barre { height:6px; background:var(--creux); border-radius:3px; margin-top:5px; overflow:hidden; }
  .xc-barre > div { height:100%; width:0; background:#C62828; }
  .xc-refus { min-height:0; color:var(--rose); }
  .xc-ret { display:grid; grid-template-columns:1fr 1fr; gap:6px; align-items:start; }
  .xc-ret figure { margin:0; } .xc-ret img { width:100%; aspect-ratio:5 / 4; object-fit:contain; background:#000; border-radius:3px; image-rendering:pixelated; }
  .xc-ret > .petit { grid-column:1 / -1; }
  .xc-histo { max-height:110px; overflow-y:auto; line-height:1.55; }
  .xc-histo a { color:inherit; }
  .xc-plus > summary { cursor:pointer; font-weight:600; font-size:13px; }
  .xc-plus[open] > summary { margin-bottom:6px; }
  .xc-plus .sx-etat, .xc-plus .es { margin:6px 0 0 !important; }
  .sx-vgw { flex:none; position:relative; }
  /* « TX » shown: a click on a received picture uses it; the magnifier shows it. */
  #xc-clic, .sx-loupe { display:none; }
  .sx:not(.sx-replie):has(#sx-p-tx:not([hidden])) #xc-clic { display:block; }
  .sx:not(.sx-replie):has(#sx-p-tx:not([hidden])) .sx-loupe { display:block; }
  .sx:not(.sx-replie):has(#sx-p-tx:not([hidden])) .sx-vg { cursor:copy; }
  @media (hover:hover) { .sx-vgw:not(:hover):not(:focus-within) > .sx-loupe { opacity:0; } }
  .sx-vg.xc-pris { border-color:var(--cyan); box-shadow:0 0 0 2px var(--cyan) inset; }
  .sx-loupe { position:absolute; top:2px; left:2px; padding:0 4px !important; font-size:11px; line-height:18px; border-radius:var(--r1); background:color-mix(in srgb, var(--carte) 85%, transparent); }
  .sx-rep { position:absolute; top:2px; right:2px; padding:0 5px !important; font-size:12px; line-height:18px; border-radius:var(--r1); background:color-mix(in srgb, var(--carte) 85%, transparent); }
  /* « Réglages » and « Infos »: folded groups, their cards without a frame of their own. */
  .sx-grp > .carte, .sx-grp > div > .carte { border:0; padding:0; margin:8px 0 0 !important; background:none; box-shadow:none; }
  .sx-grp:not(:has(> .carte:not([hidden]), > div > .carte:not([hidden]))) { display:none; }
  @media (max-width:1100px) { .xc-cadre { flex:none; height:min(64vw, 340px); } }
"""

    const val JS = """
// ------------------------------------------------------------------ SSTV cockpit: compose, queue, send (CockpitSstvJs)
let XC = null, xcC = null, xcApT = 0, xcApCle = '', xcDrag = null, xcFileVu = '', xcHistoVu = '', xcSuivi = false, xcModVu = '', xcMod = '', xcEmetVu = false;
// What is selected in the preview: 'fond', 't0'…, 'vignette', 'logo'; the picture of the tray the preview comes from.
let xcEl = 'fond', xcElVu = '', xcDe = null, xcPile = [], xcDern = '', xcDernT = 0;
function xcClone(o) { return JSON.parse(JSON.stringify(o)); }
function xcMi(nom) { return ((XC && XC.modes) || []).find(m => m.nom === nom) || { nom: nom, w: 320, h: 256, s: 36 }; }
// Every change goes through here: the draft kept on this browser, the one before it for « Annuler » (a burst of typing is one step).
function xcGarde() {
  const s = JSON.stringify(xcC), t = Date.now();
  if (xcDern && s !== xcDern) { if (t - xcDernT > 700) { xcPile.push(xcDern); if (xcPile.length > 40) xcPile.shift(); } xcDernT = t; }
  xcDern = s;
  g('xc-annule').disabled = !xcPile.length;
  try { localStorage.setItem('satme-sstv-compo', s); } catch (x) {}
}
function xcAnnule() {
  const s = xcPile.pop(); if (!s) return;
  xcC = JSON.parse(s); xcDern = s; xcDernT = 0;
  try { localStorage.setItem('satme-sstv-compo', s); } catch (x) {}
  g('xc-annule').disabled = !xcPile.length;
  xcOutils(); xcApercu(true); xcCharge();
}
function xcBrouillon() { try { const s = localStorage.getItem('satme-sstv-compo'); return s ? JSON.parse(s) : null; } catch (x) { return null; } }
async function xcCharge() {
  let j = null;
  try { j = await (await fetch('api/sstv/cockpit' + (xcC ? '?mode=' + enc(xcC.mode) + '&fsk=' + (xcC.fsk ? 1 : 0) : ''))).json(); } catch (x) {}
  if (!j || !j.ok) return;
  XC = j;
  if (!xcC) { xcC = xcBrouillon() || xcClone(XC.modeles['CQ']); xcDern = JSON.stringify(xcC); xcOutils(); xcApercu(true); xcCharge(); return; }
  xcRend();
  if (XC.emet && !xcSuivi) { xcSuivi = true; setTimeout(() => { xcSuivi = false; xcCharge(); }, 1000); }
  if (!XC.emet && !(XS && XS.emet)) xsVie(false);
}
// The preview: the server's drawing of this composition, the very picture a transmission sends.
function xcApercu(tout) {
  if (!xcC || !XC) return;
  const u = 'api/sstv/cockpit/apercu.png?c=' + enc(JSON.stringify(xcC));
  if (u === xcApCle && !tout) return;
  clearTimeout(xcApT);
  xcApT = setTimeout(() => { xcApCle = u; g('xc-apercu').src = u; }, tout ? 0 : 160);
  xcTaille(); xcCalques();
}
function xcTaille() {
  const m = xcMi(xcC.mode), c = g('xc-cadre'), i = g('xc-img'); if (!c || !i) return;
  const W = c.clientWidth || 300, H = c.clientHeight || 240, k = Math.min(W / m.w, H / m.h);
  const w = Math.floor(m.w * k), h = Math.floor(m.h * k);
  if (i.style.width !== w + 'px') i.style.width = w + 'px';
  if (i.style.height !== h + 'px') i.style.height = h + 'px';
}
if (window.ResizeObserver) new ResizeObserver(() => { if (xcC) { xcTaille(); xcCalques(); } }).observe(g('xc-cadre'));
// A text as it will read (the placeholders filled with what the page knows): its width for the handle only.
function xcRemplit(t) {
  const d = new Date(), p = n => String(n).padStart(2, '0');
  return String(t).replace(/\{MOI\}/g, XC ? XC.indicatif : '').replace(/\{DX\}/g, (xcC.dx || '').toUpperCase()).replace(/\{RST\}/g, xcC.rst || '')
    .replace(/\{LOC\}/g, (xcC.loc || '').toUpperCase()).replace(/\{MONLOC\}/g, XC ? XC.locator : '')
    .replace(/\{UTC\}/g, p(d.getUTCHours()) + ':' + p(d.getUTCMinutes()) + ' UTC').replace(/\{DATE\}/g, p(d.getUTCDate()) + '/' + p(d.getUTCMonth() + 1) + '/' + d.getUTCFullYear());
}
let xcMesure = null;
function xcLargeur(t, hPx) {
  xcMesure = xcMesure || document.createElement('canvas').getContext('2d');
  xcMesure.font = 'bold ' + Math.max(6, Math.round(hPx)) + 'px sans-serif';
  return xcMesure.measureText(xcRemplit(t)).width;
}
function xcObjet(k) { return !xcC ? null : k === 'fond' ? xcC.fond : k === 'vignette' || k === 'logo' ? (xcC[k] && xcC[k].src ? xcC[k] : null) : (xcC.textes || [])[+k.slice(1)] || null; }
function xcEstTexte(k) { return /^t\d+$/.test(k); }
function xcCalques() {
  const i = g('xc-img'), L = g('xc-calques'); if (!i || !L || !xcC) return;
  const W = i.clientWidth || 1, H = i.clientHeight || 1, m = xcMi(xcC.mode);
  const poignee = (k, titre, x, y, l, h) => '<div class="xc-h' + (k === xcEl ? ' xc-act' : '') + '" data-k="' + k + '" title="' + escA(titre) + ' : cliquer pour modifier, glisser pour placer, le coin pour agrandir" style="left:' + (x * 100) + '%;top:' + (y * 100) + '%;width:' + (l * 100) + '%;height:' + (h * 100) + '%"><i class="xc-coin"></i></div>';
  let h = '';
  for (const k of ['vignette', 'logo']) {
    const v = xcObjet(k); if (v) h += poignee(k, k === 'logo' ? 'Logo' : 'Image reçue', v.x, v.y, v.l, Math.min(1 - v.y, v.l * W * 0.8 / H));
  }
  (xcC.textes || []).forEach((t, k) => { h += poignee('t' + k, t.t, t.x, t.y, Math.max(0.08, Math.min(1 - t.x, xcLargeur(t.t, t.h * m.h) / m.w)), t.h * 1.15); });
  if (L.innerHTML !== h) L.innerHTML = h;
}
// Selecting: the element outlined, its tools on the line under the preview.
function xcPrendEl(k) { xcEl = xcObjet(k) ? k : 'fond'; xcCalques(); xcSelRend(); }
function xcNomFond(s) {
  s = String(s || ''); const v = s.slice(s.indexOf(':') + 1);
  return s === 'uni' ? 'uni' : s === 'mire' ? 'mire' : s.startsWith('recue:') ? 'image reçue' : s.startsWith('collee:') ? 'photo collée' : s.startsWith('planche:') ? 'planche' : v.split('/').pop();
}
// The selected element's tools: drawn again when the selection changes, else only their values (typing never loses its place).
function xcSelRend() {
  const o = xcObjet(xcEl); if (!o) { if (xcEl !== 'fond') { xcEl = 'fond'; xcSelRend(); } return; }
  const T = xcEstTexte(xcEl), cle = xcEl + '|' + (xcEl === 'fond' ? o.src : '');
  if (cle !== xcElVu) {
    xcElVu = cle;
    const ote = '<button type="button" onclick="xcOte()" title="Retirer de l’image (touche Suppr)">✕ Retirer</button>';
    const taille = (min, max) => '<label class="petit">taille <input type="range" id="xc-s-l" min="' + min + '" max="' + max + '" step="1" oninput="xcTailleEl(this.value / 100)" onchange="xcGarde()"></label>';
    g('xc-sel').innerHTML = T ? '<b>Texte</b><input type="text" id="xc-s-t" maxlength="60" oninput="xcTexte(this.value)" aria-label="Le texte">' + taille(3, 50) + '<input type="color" id="xc-s-c" oninput="xcCouleur(this.value)" title="Couleur du texte">' + ote
      : xcEl === 'vignette' ? '<b>Image reçue</b>' + taille(5, 100) + '<label class="petit"><input type="checkbox" id="xc-s-b" onchange="xcBord(this.checked)"> bord</label><button type="button" onclick="xcVersFond()" title="La mettre en fond">En fond</button>' + ote
      : xcEl === 'logo' ? '<b>Logo</b>' + taille(5, 100) + ote
      : '<b title="' + escA(o.src) + '">Fond : ' + esc(xcNomFond(o.src)) + '</b>' + (o.src === 'uni' ? '<input type="color" id="xc-uni" oninput="xcUni(this.value)" title="Couleur du fond">'
        : '<label class="petit">zoom <input type="range" id="xc-zoom" min="100" max="800" step="5" oninput="xcZoom(this.value / 100)" onchange="xcGarde()"></label><button type="button" onclick="xcRecentre()" title="Le fond entier, centré">Recentrer</button>') +
        (String(o.src).startsWith('recue:') ? '<button type="button" onclick="xcVersVignette()" title="La mettre en incrustation, sur la mire">Incruster</button>' : '');
  }
  if (T) { xsVal('xc-s-t', o.t); xsVal('xc-s-c', String(o.c || '#FFFFFF').toLowerCase()); }
  if (g('xc-s-l')) xsVal('xc-s-l', Math.round((T ? o.h : o.l) * 100));
  if (g('xc-s-b')) g('xc-s-b').checked = o.bord !== false;
  if (g('xc-zoom')) xsVal('xc-zoom', Math.round((o.zoom || 1) * 100));
  if (g('xc-uni')) xsVal('xc-uni', String(o.c || '#14283C').toLowerCase());
}
const xcBorne = (v, a, b) => Math.max(a, Math.min(b, v));
function xcTailleEl(v) { const o = xcObjet(xcEl); if (!o || xcEl === 'fond') return; if (xcEstTexte(xcEl)) o.h = xcBorne(v, 0.03, 0.5); else o.l = xcBorne(v, 0.05, 1); xcApercu(); xcSelRend(); }
function xcTexte(v) { const o = xcObjet(xcEl); if (!o || !xcEstTexte(xcEl)) return; o.t = v; xcGarde(); xcApercu(); }
function xcCouleur(c) { const o = xcObjet(xcEl); if (!o || !xcEstTexte(xcEl)) return; o.c = c.toUpperCase(); xcGarde(); xcApercu(); }
function xcBord(on) { if (!xcC.vignette) return; xcC.vignette.bord = on; xcGarde(); xcApercu(); }
function xcOte() {
  if (xcEstTexte(xcEl)) xcC.textes.splice(+xcEl.slice(1), 1); else if (xcEl === 'vignette' || xcEl === 'logo') xcC[xcEl] = null; else return;
  xcEl = 'fond'; xcGarde(); xcOutils(); xcApercu();
}
function xcVersFond() { const v = xcObjet('vignette'); if (!v) return; const s = v.src; xcC.vignette = null; xcFond(s); }
function xcVersVignette() { const s = xcC.fond.src; xcC.fond = { src: 'mire', zoom: 1, cx: 0.5, cy: 0.5, c: xcC.fond.c || '#14283C' }; xcIncruste(s); }
// Dragging: a handle moves its text or picture, its corner resizes it; the background (anywhere else) moves under the frame; the wheel sizes what is under it.
g('xc-img').addEventListener('pointerdown', e => {
  if (!xcC || e.button !== 0) return;
  const hd = e.target.closest('.xc-h'), i = g('xc-img'), k = hd ? hd.dataset.k : 'fond', coin = !!e.target.closest('.xc-coin');
  const o = xcObjet(k); if (!o) return;
  if (document.activeElement && document.activeElement !== document.body) document.activeElement.blur();
  xcPrendEl(k);
  xcDrag = { k: k, coin: coin, bouge: false, x0: e.clientX, y0: e.clientY, ox: k === 'fond' ? o.cx : o.x, oy: k === 'fond' ? o.cy : o.y, t: xcEstTexte(k) ? o.h : o.l, l: hd ? hd.offsetWidth / (i.clientWidth || 1) : 1, W: i.clientWidth, H: i.clientHeight };
  i.setPointerCapture(e.pointerId); e.preventDefault();
});
g('xc-img').addEventListener('pointermove', e => {
  const d = xcDrag; if (!d) return;
  const px = e.clientX - d.x0, py = e.clientY - d.y0;
  if (!d.bouge && Math.abs(px) + Math.abs(py) < 4) return;
  d.bouge = true;
  const fx = px / d.W, fy = py / d.H, o = xcObjet(d.k); if (!o) return;
  if (d.coin) { xcTailleEl(d.t * Math.max(0.1, (d.l + fx) / d.l)); return; }
  if (d.k === 'fond') { const z = o.zoom || 1; o.cx = xcBorne(d.ox - fx / z, 0, 1); o.cy = xcBorne(d.oy - fy / z, 0, 1); }
  else { o.x = xcBorne(d.ox + fx, 0, 0.98); o.y = xcBorne(d.oy + fy, 0, 0.98); }
  xcApercu();
});
function xcLache() {
  const d = xcDrag; if (!d) return; xcDrag = null;
  if (d.bouge) { xcGarde(); xcApercu(); }
  else if (xcEstTexte(d.k) && g('xc-s-t')) { g('xc-s-t').focus(); g('xc-s-t').select(); }
}
g('xc-img').addEventListener('pointerup', xcLache); g('xc-img').addEventListener('pointercancel', xcLache);
let xcRoueT = 0;
g('xc-img').addEventListener('wheel', e => {
  if (!xcC) return;
  const hd = e.target.closest('.xc-h'), k = hd ? hd.dataset.k : 'fond', o = xcObjet(k), f = e.deltaY < 0 ? 1.1 : 1 / 1.1;
  if (!o || (k === 'fond' && o.src === 'uni')) return;
  e.preventDefault(); if (k !== xcEl) xcPrendEl(k);
  if (k === 'fond') xcZoom((o.zoom || 1) * f); else xcTailleEl((xcEstTexte(k) ? o.h : o.l) * f);
  clearTimeout(xcRoueT); xcRoueT = setTimeout(xcGarde, 250);
}, { passive: false });
function xcVisible() { return !g('v-sstv').hidden && !g('sx-p-tx').hidden && g('sx-replie').getAttribute('aria-expanded') !== 'false'; }
document.addEventListener('keydown', e => {
  if ((e.key !== 'Delete' && e.key !== 'Backspace') || xcEl === 'fond' || !xcVisible()) return;
  const a = document.activeElement; if ((a && a !== document.body) || document.querySelector('dialog[open]')) return;
  e.preventDefault(); xcOte();
});
// The background, and the received pictures.
function xcFond(src) { xcC.fond = Object.assign({ zoom: 1, cx: 0.5, cy: 0.5, c: '#14283C' }, xcC.fond || {}, { src: src, zoom: 1, cx: 0.5, cy: 0.5 }); g('xc-planche').value = ''; xcGarde(); xcPrendEl('fond'); xcApercu(); }
function xcUni(c) { xcC.fond = Object.assign({}, xcC.fond || {}, { src: 'uni', c: c }); xcGarde(); xcApercu(); }
function xcIncruste(src, x, y) {
  const l = (xcC.vignette && xcC.vignette.l) || 0.4, garde = xcC.vignette && x == null;
  xcC.vignette = Object.assign({ x: 0.56, y: 0.5, l: l, bord: true }, xcC.vignette || {}, { src: src });
  if (!garde && x != null) { xcC.vignette.x = xcBorne(x - l / 2, 0, 1 - l); xcC.vignette.y = xcBorne(y - l / 2, 0, 0.9); }
  xcGarde(); xcPrendEl('vignette'); xcApercu();
}
// A received picture used: inset (at the point it was dropped), as the background, or answered. Nothing is sent.
function xcPrend(nom, ou, x, y) {
  if (!nom || !xcC) return;
  if (ou === 'reponse') { xcRepondre(nom); return; }
  const i = (S && S.images || []).find(z => z.nom === nom), qui = luQui(i);
  xcC.repondA = nom;
  if (!xcC.dx && qui) { xcC.dx = String(qui).toUpperCase(); xsVal('xc-dx', xcC.dx); }
  if (ou === 'fond') xcFond('recue:' + nom); else xcIncruste('recue:' + nom, x, y);
  txt('xc-msg', (ou === 'fond' ? 'image reçue mise en fond' : 'image reçue incrustée : la glisser pour la placer, son coin pour l’agrandir') + (qui && xcC.dx !== String(qui).toUpperCase() ? ' — attention, elle est de ' + qui + ', le champ « À » dit ' + xcC.dx : ''));
  xcStrip();
}
function xcClic() { return g('xc-clic').value; }
function xcClicGarde(v) { try { localStorage.setItem('satme-sstv-clic', v); } catch (x) {} }
try { const v = localStorage.getItem('satme-sstv-clic'); if (v && ['vignette', 'fond', 'reponse', 'voir'].includes(v)) g('xc-clic').value = v; } catch (x) {}
// A click in « Dernières reçues »: into the picture while « TX » is shown, else the viewer. True when it was used here.
function xcClicRecue(nom) { if (!xcVisible() || !xcC || xcClic() === 'voir') return false; xcPrend(nom, xcClic()); return true; }
// The received pictures in the preview, outlined in the strip.
function xcStrip() {
  const pris = [xcC && xcC.fond && xcC.fond.src, xcC && xcC.vignette && xcC.vignette.src];
  document.querySelectorAll('#sx-vign-l .sx-vg').forEach(b => b.classList.toggle('xc-pris', pris.includes('recue:' + b.dataset.nom)));
}
g('sx-vign-l').addEventListener('dragstart', e => { const b = e.target.closest('.sx-vg'); if (b && e.dataTransfer) { e.dataTransfer.setData('text/x-satme-recue', b.dataset.nom); e.dataTransfer.effectAllowed = 'copy'; } });
// The viewer's buttons: the picture seen goes to « TX ».
function xcOuvreTx() {
  if (g('v-sstv').hidden) vue('sstv');
  if (g('sx-replie').getAttribute('aria-expanded') === 'false') xcReplie(false);
  const b = document.querySelector('#v-sstv .st-nav button[data-p="sx-p-tx"]'); if (b && !b.classList.contains('actif')) b.click();
}
async function xcDepuisVue(ou) {
  const nom = viNom; if (!nom) return;
  g('visionneuse').close(); xcOuvreTx();
  if (!xcC) await xcCharge();
  if (!xcC) await xcCharge();
  xcPrend(nom, ou);
}
function xcFichier() { fdOuvre('image', 'xc-fichier', c => { if (c) xcFond('fichier:' + c); }); }
function xcLogo() { fdOuvre('image', 'xc-logo-f', c => { if (!c) return; xcC.logo = { src: 'fichier:' + c, x: 0.76, y: 0.12, l: 0.2, bord: false }; xcGarde(); xcPrendEl('logo'); xcApercu(); }); }
async function xcColle(f) {
  if (!f || !/^image\//.test(f.type || '')) return false;
  txt('xc-msg', 'image reçue, envoi à SatMe-PC…');
  let j = null;
  try { j = await (await fetch('api/sstv/cockpit/colle', { method: 'POST', body: f })).json(); } catch (x) {}
  if (j && j.ok) { xcFond(j.src); txt('xc-msg', 'photo en fond : la glisser pour la recadrer'); } else txt('xc-msg', 'Refusé : ' + ((j && j.erreur) || 'pas de réponse de SatMe-PC'));
  return true;
}
document.addEventListener('paste', e => {
  if (g('v-sstv').hidden || g('sx-p-tx').hidden || !e.clipboardData) return;
  const a = document.activeElement; if (a && (a.tagName === 'INPUT' || a.tagName === 'TEXTAREA') && a.type !== 'range') return;
  for (const it of e.clipboardData.items || []) if (it.kind === 'file' && /^image\//.test(it.type)) { e.preventDefault(); xcColle(it.getAsFile()); return; }
});
['dragenter', 'dragover'].forEach(n => g('xc-cadre').addEventListener(n, e => { e.preventDefault(); g('xc-cadre').classList.add('xc-depot'); }));
['dragleave', 'drop'].forEach(n => g('xc-cadre').addEventListener(n, () => g('xc-cadre').classList.remove('xc-depot')));
g('xc-cadre').addEventListener('drop', e => {
  e.preventDefault();
  const nom = e.dataTransfer && e.dataTransfer.getData('text/x-satme-recue');
  if (nom) { const r = g('xc-img').getBoundingClientRect(); xcPrend(nom, 'vignette', xcBorne((e.clientX - r.left) / r.width, 0, 1), xcBorne((e.clientY - r.top) / r.height, 0, 1)); return; }
  const f = e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files[0]; if (f) xcColle(f);
});
// « ↩ Répondre »: the reply template filled from the picture (its FSK id or what is written in it, its report, its thumbnail), the column shown.
async function xcRepondre(nom) {
  const i = (S && S.images || []).find(x => x.nom === nom);
  let j = null;
  try { j = await (await fetch('api/sstv/cockpit/repondre?nom=' + enc(nom) + (i && i.note != null ? '&note=' + i.note : ''))).json(); } catch (x) {}
  if (!j || !j.ok) { msgAvertit((j && j.erreur) || 'image introuvable'); return; }
  if (!xcC) await xcCharge();
  xcC = j.c; xcMod = 'Réponse'; xcDe = null; xcEl = 'fond'; xcGarde();
  xcOuvreTx();
  xcOutils(); xcApercu(true); xcCharge(); xcStrip();
  txt('xc-msg', xcC.dx ? 'réponse à ' + xcC.dx + ' (lu sur son image) : vérifier, puis ÉMETTRE' : 'indicatif non lu sur cette image : l’écrire dans « À »');
  g('xc-dx').focus();
}
// The tools, drawn from the composition.
function xcOutils() {
  if (!xcC || !XC) return;
  const noms = XC.ordre || Object.keys(XC.modeles), ms = noms.map(n => '<button type="button" data-n="' + escA(n) + '" title="' + (XC.propres.includes(n) ? 'Votre modèle' : 'Modèle') + ' « ' + escA(n) + ' » : le correspondant et l’image reçue sont gardés">' + esc(n) + '</button>').join('');
  if (xcModVu !== ms) { xcModVu = ms; g('xc-modeles').innerHTML = ms; }
  g('xc-modeles').querySelectorAll('button').forEach(b => b.classList.toggle('actif', b.dataset.n === xcMod));
  g('xc-modele-x').hidden = !XC.propres.includes(xcMod);
  xsVal('xc-dx', xcC.dx || ''); xsVal('xc-rst', xcC.rst || ''); xsVal('xc-loc', xcC.loc || '');
  g('xc-cadre-on').checked = !!xcC.cadre; if (xcC.cadre) xsVal('xc-cadre-c', xcC.cadre.c.toLowerCase());
  g('xc-fsk').checked = !!xcC.fsk;
  const mo = XC.modes.map(m => '<option value="' + escA(m.nom) + '">' + esc(m.nom) + ' · ' + m.w + '×' + m.h + ' · ' + duree(m.s * 1000) + '</option>').join('');
  if (g('xc-mode').dataset.vu !== mo) { g('xc-mode').dataset.vu = mo; g('xc-mode').innerHTML = mo; }
  xsVal('xc-mode', xcC.mode);
  xcPrendEl(xcEl); xcStrip();
}
function xcTexteAjoute(s) {
  xcC.textes = xcC.textes || [];
  if (xcC.textes.length >= 8) { txt('xc-msg', '8 textes au plus'); return; }
  xcC.textes.push({ t: s || 'Texte', x: 0.05, y: Math.min(0.85, 0.14 + xcC.textes.length * 0.11), h: 0.1, c: '#FFFFFF', contour: true });
  xcGarde(); xcPrendEl('t' + (xcC.textes.length - 1)); xcApercu();
  if (!s) { g('xc-s-t').focus(); g('xc-s-t').select(); }
}
function xcChamp(s) { if (s.value) xcTexteAjoute(s.value); s.value = ''; }
function xcChamps() { xcC.dx = g('xc-dx').value.trim().toUpperCase(); xcC.rst = g('xc-rst').value.trim(); xcC.loc = g('xc-loc').value.trim().toUpperCase(); xcGarde(); xcApercu(); xcRend(); }
function xcZoom(v) { if (!xcC.fond) return; xcC.fond.zoom = xcBorne(v, 1, 8); xcApercu(); xcSelRend(); }
function xcRecentre() { if (!xcC.fond) return; xcC.fond.zoom = 1; xcC.fond.cx = 0.5; xcC.fond.cy = 0.5; xcGarde(); xcApercu(); xcSelRend(); }
function xcCadre() { xcC.cadre = g('xc-cadre-on').checked ? { c: g('xc-cadre-c').value.toUpperCase(), e: (xcC.cadre && xcC.cadre.e) || 4 } : null; xcGarde(); xcApercu(); }
function xcMode(nom) { xcC.mode = nom; xcGarde(); xcApercu(true); xcCharge(); }
function xcFsk(on) { xcC.fsk = on; xcGarde(); xcApercu(); xcCharge(); }
// Templates: given ones and the operator's, kept by SatMe-PC; one click loads one, the correspondent and the received picture kept.
g('xc-modeles').addEventListener('click', e => { const b = e.target.closest('button'); if (b) xcModeleCharge(b.dataset.n); });
function xcModeleCharge(n) {
  const m = XC && XC.modeles[n]; if (!m) return;
  const garde = { dx: xcC.dx, rst: xcC.rst, loc: xcC.loc, repondA: xcC.repondA, mode: xcC.mode };
  xcC = Object.assign(xcClone(m), garde);
  if (m.vignette && garde.repondA) xcC.vignette = Object.assign({}, m.vignette, { src: 'recue:' + garde.repondA });
  else if (xcC.vignette && !xcC.vignette.src) xcC.vignette = null;
  xcMod = n; xcEl = 'fond'; xcGarde(); xcOutils(); xcApercu(true);
  if (m.vignette && !garde.repondA) txt('xc-msg', 'cliquer une image reçue, en bas, pour l’incruster');
}
async function xcModeleGarde() {
  const n = await msgSaisie('Nom du modèle (gardé par SatMe-PC ; le correspondant et la vignette ne sont pas gardés) :', XC.propres.includes(xcMod) ? xcMod : 'Mon modèle');
  if (!n) return;
  let j = null;
  try { j = await (await fetch('api/sstv/cockpit/modele?nom=' + enc(n) + '&c=' + enc(JSON.stringify(xcC)), { method: 'POST' })).json(); } catch (x) {}
  txt('xc-msg', j && j.ok ? 'modèle « ' + n + ' » gardé' : 'Refusé : ' + ((j && j.erreur) || 'pas de réponse'));
  if (j && j.ok) xcMod = n;
  await xcCharge(); xcOutils();
}
async function xcModeleSuppr() {
  const n = xcMod; if (!n || !XC.propres.includes(n) || !(await msgDemande('Supprimer le modèle « ' + n + ' » ?'))) return;
  try { await fetch('api/sstv/cockpit/modele?supprime=1&nom=' + enc(n), { method: 'POST' }); } catch (x) {}
  xcMod = ''; await xcCharge(); xcOutils();
}
// The way: where the transmission goes is chosen here only; the Pluto's settings are kept by SatMe-PC, the rig's level too.
function xcCtxCle() { return g('xc-ctx').value || 'air'; }
function xcCtx() { xsRend(); xcRend(); }
async function xcVoie(v) { try { await fetch('api/sstv/cockpit/reglage?voie=' + v, { method: 'POST' }); } catch (x) {} await xcCharge(); xsRend(); }
async function xcNiveau(v) { try { await fetch('api/sstv/cockpit/reglage?niveau=' + v, { method: 'POST' }); } catch (x) {} xcCharge(); }
// The tray: pictures made ready, those just sent; a click brings one back to the preview.
async function xcMetFile(c) {
  let j = null;
  try { j = await (await fetch('api/sstv/cockpit/file/ajoute?c=' + enc(JSON.stringify(c)), { method: 'POST' })).json(); } catch (x) {}
  if (j && j.ok) return j.id;
  txt('xc-msg', 'Refusé : ' + ((j && j.erreur) || 'pas de réponse de SatMe-PC')); return null;
}
async function xcAjoute() {
  if (!xcC) return;
  const c = xcClone(xcC), id = await xcMetFile(c);
  if (id) { xcDe = { id: id, c: JSON.stringify(c) }; txt('xc-msg', 'image mise de côté'); }
  xcCharge();
}
async function xcRetire(id) { try { await fetch('api/sstv/cockpit/file/retire?id=' + enc(id), { method: 'POST' }); } catch (x) {} if (xcDe && xcDe.id === id) xcDe = null; xcCharge(); }
async function xcVide() { try { await fetch('api/sstv/cockpit/file/vide', { method: 'POST' }); } catch (x) {} xcCharge(); }
function xcReprend(id) {
  const e = XC && XC.file.find(x => x.id === id); if (!e) return;
  xcC = xcClone(e.c); xcDe = { id: id, c: JSON.stringify(xcC) }; xcMod = ''; xcEl = 'fond'; xcGarde(); xcOutils(); xcApercu(true); xcFileVu = ''; xcCharge();
}
// The picture of the preview still as it is in the tray, ready: the one sent then.
function xcPrete() { return xcDe && xcC && JSON.stringify(xcC) === xcDe.c && XC ? XC.file.find(x => x.id === xcDe.id && x.etat === 'prete') || null : null; }
function xcRefus() {
  const e = XC && XC.compo; if (!e || !xcC || e.mode !== xcC.mode || e.fsk !== !!xcC.fsk) return '';
  const c = xcCtxCle();
  if (XC.voie === 'poste') return c === 'charge' || c === 'int' ? 'test sur charge et essai en intérieur : par l’ADALM-PLUTO ou le bladeRF seulement' : e['refus_poste_' + (c === 'sat' ? 'sat' : 'air')];
  return e['refus_pluto_' + c];
}
// One click, one confirmation, one picture — the preview's: the controller asked first, the page's gesture marked; nothing follows it.
async function xcEmettre() {
  if (!XC || !xcC) return;
  // Never a picture that is not on screen.
  if (!xcVisible()) { xcOuvreTx(); txt('xc-msg', 'voici l’image prête : la vérifier, puis ÉMETTRE'); return; }
  if (!XC.compo || XC.compo.mode !== xcC.mode || XC.compo.fsk !== !!xcC.fsk) await xcCharge();
  const r = xcRefus(); if (r) { msgAvertit('Refusé : ' + r); return; }
  const c = xcCtxCle(), voie = XC.voie, image = xcClone(xcC), s = XC.compo ? XC.compo.s : xcMi(image.mode).s;
  const m = image.mode + ', ' + s + ' s' + (image.fsk ? ' + identifiant FSK' : '') + (image.dx ? ', pour ' + image.dx : '');
  let q;
  if (voie === 'poste') {
    const p = XC.poste || {};
    q = 'ÉMETTRE en SSTV PAR LE POSTE' + (c === 'sat' ? ' VERS UN SATELLITE' : '') + (p.mhz ? ' sur ' + String(p.mhz.toFixed(4)).replace('.', ',') + ' MHz' : '') + ' : ' + m + ', son à ' + p.niveau + ' dB.' +
      (p.simule ? '\n\n(Démonstration : rien n’est émis, l’envoi est simulé.)' : '\n\nLe PTT du poste sera tenu ' + s + ' s. Fréquence libre vérifiée ? Indicatif ' + XC.indicatif + ' sur l’image.');
  } else {
    const j = XS || {}, nom = j.emetteur === 'bladerf' ? 'bladeRF' : 'ADALM-PLUTO';
    const mod = g('xs-modulation').selectedOptions[0] ? g('xs-modulation').selectedOptions[0].textContent + (j.modulation === 'nbfm' ? ' ±' + (j.dev / 1000).toString().replace('.', ',') + ' kHz' : '') : (j.modulation || '');
    const mc = m + (j.cw ? ' + indicatif en CW' : '');
    q = c === 'int' ? 'ESSAI EN INTÉRIEUR SSTV avec le ' + nom + ' à ' + mhz3(j.intKhz) + ' MHz en ' + mod + ' : ' + mc + ', gain ' + Math.min(j.gain, j.gainInterieur) + ' dB au plus.\n\nIndicatif ' + XC.indicatif + ' sur l’image. Radioamateur titulaire d’une licence, petite antenne à l’intérieur, aucun amplificateur ?'
      : c === 'charge' ? 'TEST SUR CHARGE SSTV à ' + mhz3(j.khz) + ' MHz : ' + mc + ', gain ' + Math.min(j.gain, j.gainCharge) + ' dB au plus.\n\nLa sortie TX du ' + nom + ' est-elle bien sur une charge fictive ou un atténuateur, et rien d’autre ?'
      : 'ÉMETTRE en SSTV' + (c === 'sat' ? ' VERS UN SATELLITE' : '') + ' avec le ' + nom + ' à ' + mhz3(j.khz) + ' MHz en ' + mod + ' : ' + mc + ', gain ' + j.gain + ' dB.\n\nFréquence libre vérifiée ? Indicatif ' + XC.indicatif + ' sur l’image.' + (j.qo100 && c === 'sat' ? '\n\nQO-100 : jamais plus fort que la balise.' : '');
  }
  const deja = xcPrete();
  if (!confirm(q)) return;
  if (!(await txPeutDemarrer())) return;
  txt('xc-msg', 'démarrage de l’émission…');
  const id = deja ? deja.id : await xcMetFile(image); if (!id) return;
  let j = null;
  try { j = await (await fetch('api/sstv/cockpit/demarre?confirme=1&id=' + enc(id) + '&voie=' + voie + '&ctx=' + c + '&client=' + TX_CLIENT, { method: 'POST', headers: { 'X-SatMe-Geste': 'clic' } })).json(); } catch (x) {}
  txt('xc-msg', j && j.ok === false ? 'Refusé : ' + j.erreur : (j ? 'émission en cours' : 'pas de réponse de SatMe-PC'));
  if (j && j.ok !== false) { xcDe = { id: id, c: JSON.stringify(image) }; xsVie(true); }
  else if (j && !deja) await xcRetire(id);
  xcCharge(); xsCharge();
}
async function xcArrete() {
  await Promise.all(['api/sstv/cockpit/arrete?client=' + TX_CLIENT, 'api/sstv/emission/arrete'].map(u => fetch(u, { method: 'POST' }).catch(() => null)));
  xsVie(false); xcCharge(); xsCharge();
}
window.addEventListener('pagehide', () => { if (XC && XC.emet) navigator.sendBeacon('api/sstv/cockpit/arrete'); });
// The column folded to a thin bar (kept on this browser): the receptions take the whole width.
function xcReplie(force) {
  const s = document.querySelector('#v-sstv .sx'), b = g('sx-replie');
  const replie = typeof force === 'boolean' ? force : !s.classList.contains('sx-replie');
  s.classList.toggle('sx-replie', replie);
  b.setAttribute('aria-expanded', replie ? 'false' : 'true'); b.textContent = replie ? '⇤' : '⇥';
  b.title = replie ? 'Déplier la colonne d’émission' : 'Replier la colonne d’émission : la réception prend toute la largeur (ÉMETTRE grisé, ARRÊT gardé)';
  try { localStorage.setItem('satme-sstv-replie', replie ? '1' : '0'); } catch (x) {}
  if (typeof sxNetTous === 'function') setTimeout(sxNetTous, 50);
}
try { if (localStorage.getItem('satme-sstv-replie') === '1') xcReplie(true); } catch (x) {}
// Read only, while the tab is on screen: the tray's states, the rig's frequency, the history, the return check.
setInterval(() => { if (!g('v-sstv').hidden && !document.hidden) { xcCharge(); xsCharge(); } }, 3000);
// Everything that comes from the server, drawn again only when it changed.
function xcRend() {
  const j = XC; if (!j) return;
  document.querySelectorAll('input[name="xc-voie"]').forEach(r => { r.checked = r.value === j.voie; r.disabled = j.emet; });
  const c = xcCtxCle(), xs = XS || {}, p = j.poste || {}, enTx = j.emet || !!xs.emet;
  g('xc-ctx').disabled = enTx;
  [].forEach.call(g('xc-ctx').options, o => { o.disabled = j.voie === 'poste' && (o.value === 'charge' || o.value === 'int'); });
  g('xc-niveau-l').hidden = j.voie !== 'poste';
  g('xc-pluto').hidden = j.voie === 'poste' || !xs.ok;
  if (p.niveau != null) { xsVal('xc-niveau', p.niveau); txt('xc-niveau-v', p.niveau + ' dB'); }
  txt('xc-voie-info', j.voie === 'poste'
    ? (p.mhz ? 'Poste sur ' + String(p.mhz.toFixed(4)).replace('.', ',') + ' MHz' : 'Fréquence du poste inconnue (CAT)') + ' ; son et PTT tenus par SatMe.' + (p.simule ? ' Démonstration : envoi simulé.' : '')
    : xs.ok ? 'occupe ' + xs.occupe + (xs.descenteKhz ? ' · descente ' + mhz3(xs.descenteKhz) + ' MHz' : '') + ' · ' + (c === 'int' || c === 'charge' ? '−40 dB au plus ici' : 'gain ' + xs.gainMax + ' dB au plus') : 'ADALM-PLUTO / bladeRF indisponible.');
  // The tray: a card each, the one in the preview outlined.
  const la = xcPrete(), cle = JSON.stringify(j.file.map(e => [e.id, e.etat, e.note])) + '|' + (la ? la.id : '') + '|' + j.emet;
  if (cle !== xcFileVu) {
    xcFileVu = cle;
    g('xc-file').innerHTML = j.file.slice().reverse().map(e => '<div class="xc-el ' + e.etat + (la && e.id === la.id ? ' xc-choisi' : '') + '" role="button" tabindex="0" data-id="' + escA(e.id) + '" onclick="xcReprend(this.dataset.id)" onkeydown="if (event.key === \'Enter\') xcReprend(this.dataset.id)" title="Remettre dans l’aperçu : ' + escA(e.c.mode + ' · ' + e.s + ' s' + (e.note ? ' · ' + e.note : '')) + '">' +
      '<img alt="" src="api/sstv/cockpit/apercu.png?c=' + escA(enc(JSON.stringify(e.c))) + '">' +
      '<div class="xc-el-l">' + esc(e.c.dx || e.c.mode) + ' · ' + ({ prete: 'prête', encours: 'ÉMISSION', envoyee: 'émise', coupee: 'coupée' }[e.etat] || e.etat) + '</div>' +
      '<div class="xc-el-b">' + (e.etat !== 'encours' ? '<button type="button" onclick="event.stopPropagation(); xcRetire(\'' + escA(e.id) + '\')" title="Retirer">✕</button>' : '') + '</div></div>').join('') ||
      '<span class="petit">aucune : « Mettre de côté » garde l’image de l’aperçu pour plus tard</span>';
    g('xc-vide').hidden = !j.file.some(e => e.etat === 'envoyee' || e.etat === 'coupee');
  }
  const ref = xcRefus(), mi = xcMi(xcC ? xcC.mode : 'Robot 36');
  txt('xc-refus', ref && !enTx ? '⛔ ' + ref : '');
  const ec = j.enCours && j.file.find(x => x.id === j.enCours.id);
  txt('xc-sel-t', ec ? ec.c.mode + (ec.c.dx ? ' → ' + ec.c.dx : '') + ' · ' + (j.enCours.voie === 'poste' ? 'poste' : 'Pluto') : xcC ? xcC.mode + (xcC.dx ? ' → ' + xcC.dx : '') + ' · ' + (j.voie === 'poste' ? 'poste' : xs.emetteur === 'bladerf' ? 'bladeRF' : 'Pluto') + ' · ' + duree(mi.s * 1000) : '');
  // The bar: the cockpit's transmission or the Pluto card's own.
  const emet = enTx, pr = j.enCours ? j.enCours.progres : xs.emet ? xs.progres : 0;
  const pa = g('sx-tx-pastille');
  pa.textContent = emet ? 'EN ÉMISSION' : 'arrêtée'; pa.className = 'pastille' + (emet ? ' coupe' : ''); pa.style.color = emet ? '' : 'var(--gris)';
  txt('sx-tx-pc', emet ? Math.round((pr || 0) * 100) + ' %' : '');
  g('sx-tx-go').disabled = emet || !xcC || !!ref; g('sx-tx-go').hidden = emet;
  g('xc-barre').style.width = Math.round((j.emet ? pr : 0) * 100) + '%';
  if (xcEmetVu && !j.emet && j.message) txt('xc-msg', j.message);
  xcEmetVu = j.emet;
  // The return check: sent against received on QO-100.
  const rt = j.retour;
  g('xc-retour').hidden = !rt;
  if (rt) {
    const ue = 'api/sstv/cockpit/envoyee.png?nom=' + enc(rt.envoyee); if (g('xc-ret-e').getAttribute('src') !== ue) g('xc-ret-e').src = ue;
    if (rt.recue) { const ur = 'sstv/' + enc(rt.recue); if (g('xc-ret-r').getAttribute('src') !== ur) g('xc-ret-r').src = ur; }
    else g('xc-ret-r').removeAttribute('src');
    txt('xc-ret-t', rt.recue ? 'Ressemblance ' + rt.note + '/100 · décalage ' + rt.dx + ' px de côté, ' + rt.dy + ' px en hauteur · couleur ' +
      (rt.couleur < 12 ? 'fidèle' : 'décalée (R ' + (rt.dr > 0 ? '+' : '') + rt.dr + ', V ' + (rt.dg > 0 ? '+' : '') + rt.dg + ', B ' + (rt.db > 0 ? '+' : '') + rt.db + ')')
      : rt.attente ? 'En attente de l’image décodée de la descente (réception QO-100 en marche ?)…' : 'Aucune image reçue de la descente pendant cette émission.');
  }
  // The history: file, time, mode, way, correspondent; « Noter dans LogMe » when the log is a LogMe.
  const hk = JSON.stringify(j.historique) + lmCle() + utc();
  if (hk !== xcHistoVu) {
    xcHistoVu = hk;
    g('xc-histo').innerHTML = j.historique.map(h => '<div>' + esc(hm(h.t)) + ' · <a href="api/sstv/cockpit/envoyee.png?nom=' + escA(enc(h.fichier)) + '" target="_blank" rel="noopener">' + esc(h.mode) + '</a> · ' +
      (h.voie === 'poste' ? 'poste' : 'Pluto') + (h.dest ? ' · ' + esc(h.dest) + lmLien(h.dest, { MODE: 'SSTV', SUBMODE: null, APP_LOGME_SOURCE: 'satme-sstv' }) : '') +
      (h.entier ? '' : ' · <span style="color:var(--warn)">coupée' + (h.raison ? ' (' + esc(h.raison) + ')' : '') + '</span>') + '</div>').join('') || 'aucune';
  }
  // The sheets offered as backgrounds.
  const pl = '<option value="">Planche…</option>' + ((xs && xs.planches) || []).map(p => '<option value="' + escA(p.id) + '">' + esc(p.nom) + '</option>').join('');
  if (g('xc-planche').dataset.vu !== pl) { g('xc-planche').dataset.vu = pl; g('xc-planche').innerHTML = pl; }
  if (!xcC) return;
  xsVal('xc-mode', xcC.mode);
  txt('xc-taille', mi.w + '×' + mi.h + ' · ' + mi.nom + ' · ' + duree(mi.s * 1000));
}
"""
}
