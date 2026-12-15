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
 * The FT8/FT4 tab made visual (SatMe-PC): pictograms for what a decoded line is (CQ, a call to me, a report, RR73/73),
 * the signal in bars, the strip of the sequence (which period I speak in, the slot's countdown, « j'émets / j'écoute »,
 * the frequencies, the big CQ / Appeler / Arrêter buttons), the map that frames itself on the stations of the last minutes,
 * and the floating « QSO en cours » window with its strip of steps.
 *
 * Nothing here sends anything by itself: every button is one that already exists (CQ, Arrêter, répondre au meilleur appelant),
 * pressed by the operator. The steps come from the sequencer's own state (`api/ft8/tx`: étape, prochain, rapports, initiative…).
 *
 * [PURES] holds the pure functions (no DOM), run under node by the tests. Plain constants: no JS template literal.
 */
object FtVisuelJs {

    const val CSS = """
  /* FT8/FT4 visual: strip of the sequence, pictograms, the QSO window. */
  .ftv-ico { width:1.25em; height:1.25em; vertical-align:-.25em; flex:none; fill:none; stroke:currentColor; stroke-width:1.8; stroke-linecap:round; stroke-linejoin:round; }
  .ftv-type { display:inline-block; margin-right:3px; }
  .ftv-t-cq { color:var(--ok); } .ftv-t-moi { color:var(--danger); } .ftv-t-rapport { color:var(--warn); } .ftv-t-rr73, .ftv-t-fin { color:var(--rx); } .ftv-t-appel { color:var(--info); } .ftv-t-autre { color:var(--texte-2); }
  .ftv-sig { display:inline-flex; align-items:flex-end; gap:1.5px; height:12px; margin-right:4px; vertical-align:middle; }
  .ftv-sig i { display:block; width:3px; border-radius:1px; background:var(--s3); }
  .ftv-sig i:nth-child(1) { height:3px; } .ftv-sig i:nth-child(2) { height:6px; } .ftv-sig i:nth-child(3) { height:9px; } .ftv-sig i:nth-child(4) { height:12px; }
  .ftv-sig.n1 i:nth-child(-n+1), .ftv-sig.n2 i:nth-child(-n+2), .ftv-sig.n3 i:nth-child(-n+3), .ftv-sig.n4 i:nth-child(-n+4) { background:var(--c, var(--ok)); }
  .ftv-sig.n1 { --c:var(--danger); } .ftv-sig.n2 { --c:var(--warn); } .ftv-sig.n3, .ftv-sig.n4 { --c:var(--ok); }
  .f8-table tr.f8-moi td:first-child { box-shadow:inset 3px 0 0 var(--danger); }
  .f8-table tr.f8-moi td { background:color-mix(in srgb, var(--danger) 9%, transparent); }
  .ftv-seq { display:flex; flex-wrap:wrap; align-items:center; gap:6px 10px; margin:0; }
  .ftv-per { display:inline-flex; gap:3px; align-items:stretch; }
  .ftv-per span { position:relative; overflow:hidden; display:inline-flex; align-items:center; gap:4px; padding:2px 8px; border-radius:var(--r3); border:1px solid var(--ligne-forte, var(--bord)); background:var(--s3); font-size:11px; font-weight:700; color:var(--texte-2); }
  .ftv-per span.ici { border-color:var(--rx); color:var(--texte); }
  .ftv-per span.mien { border-color:var(--tx); color:var(--tx); }
  .ftv-per span i { position:absolute; left:0; bottom:0; height:3px; width:0; background:var(--rx); }
  .ftv-per span.mien i { background:var(--tx); }
  .ftv-etat { display:inline-flex; align-items:center; gap:5px; padding:2px 10px; border-radius:20px; font-weight:700; font-size:12px; background:var(--s3); color:var(--texte-2); }
  .ftv-etat.rx { color:var(--rx); } .ftv-etat.arme { color:var(--warn); } .ftv-etat.tx { color:#fff; background:var(--tx); animation:ftv-pouls 1s ease-in-out infinite alternate; }
  .ftv-freq { font-size:11px; color:var(--texte-2); font-variant-numeric:tabular-nums; }
  .ftv-freq b { color:var(--texte); } .ftv-freq .rx b { color:var(--rx); } .ftv-freq .tx b { color:var(--tx); }
  .ftv-btns { display:flex; gap:6px; margin-left:auto; }
  .f8 .ftv-btns button { display:inline-flex; align-items:center; gap:6px; padding:6px 14px; font-size:13px; font-weight:700; }
  .ftv-btns button .ftv-ico { width:1.5em; height:1.5em; }
  .ftv-btns button.arret { border-width:2px; }
  @keyframes ftv-pouls { from { box-shadow:0 0 0 0 color-mix(in srgb, var(--tx) 50%, transparent); } to { box-shadow:0 0 0 6px color-mix(in srgb, var(--tx) 0%, transparent); } }
  #8-recadre { display:inline-flex; align-items:center; padding:3px 9px; }
  #8-recadre.manuel { border-color:var(--warn); color:var(--warn); font-weight:700; animation:ftv-pouls 1.4s ease-in-out infinite alternate; }
  #8-recadre.auto { opacity:.7; }
  /* The window of the contact under way. */
  .ftv-ov { position:fixed; left:calc(50% - min(220px, 50vw - 10px)); top:18vh; z-index:60; width:min(440px, calc(100vw - 20px)); border-radius:14px; border:1px solid var(--ligne-forte, var(--bord)); background:var(--carte, var(--s2)); color:var(--texte);
    box-shadow:0 12px 36px rgba(0,0,0,.45); overflow:hidden; animation:ftv-entre .28s ease-out; }
  .ftv-ov[hidden] { display:none; }
  .ftv-ov.tx { border-color:var(--tx); box-shadow:0 12px 36px rgba(0,0,0,.45), 0 0 0 2px color-mix(in srgb, var(--tx) 45%, transparent); }
  @keyframes ftv-entre { from { opacity:0; transform:translateY(18px) scale(.97); } to { opacity:1; transform:none; } }
  .ftv-ov-tete { cursor:move; touch-action:none; display:flex; align-items:center; gap:8px; padding:8px 10px; background:linear-gradient(90deg, color-mix(in srgb, var(--rx) 16%, transparent), transparent); }
  .ftv-drap { font-size:30px; line-height:1; font-family:Drapeaux,system-ui,sans-serif; }
  .ftv-id { display:flex; flex-direction:column; min-width:0; flex:1; }
  .ftv-id b { font-size:20px; letter-spacing:.5px; line-height:1.1; }
  .ftv-id span { font-size:11px; color:var(--texte-2); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .ftv-ov-tete button { padding:0 8px; font-size:16px; line-height:24px; }
  .ftv-pts { display:none; gap:4px; align-items:center; }
  .ftv-pts i { width:9px; height:9px; border-radius:50%; background:var(--s3); border:1px solid var(--ligne-forte, var(--bord)); }
  .ftv-pts i.fait { background:var(--ok); border-color:var(--ok); } .ftv-pts i.cours { background:var(--warn); border-color:var(--warn); }
  .ftv-ov.petit .ftv-pts { display:inline-flex; } .ftv-ov.petit .ftv-corps { display:none; } .ftv-ov.petit { width:auto; max-width:calc(100vw - 20px); }
  .ftv-ov.petit .ftv-id b { font-size:15px; }
  .ftv-corps { padding:6px 12px 10px; display:flex; flex-direction:column; gap:8px; }
  .ftv-chips { display:flex; flex-wrap:wrap; gap:5px; }
  .ftv-chip { display:inline-flex; align-items:center; gap:4px; padding:2px 9px; border-radius:20px; font-size:12px; font-weight:600; background:var(--s3); }
  .ftv-chip.nv { color:var(--warn); } .ftv-chip.dj { color:var(--texte-2); } .ftv-chip.gv { color:var(--ok); } .ftv-chip.bl { color:var(--rx); }
  .ftv-frise { list-style:none; margin:0; padding:0; display:flex; align-items:flex-start; }
  .ftv-et { flex:1 1 0; min-width:0; display:flex; flex-direction:column; align-items:center; gap:3px; text-align:center; position:relative; font-size:10.5px; line-height:1.15; color:var(--texte-2); }
  .ftv-et::before { content:''; position:absolute; top:17px; right:50%; width:100%; height:3px; background:var(--s3); z-index:0; }
  .ftv-et:first-child::before { display:none; }
  .ftv-et.fait::before { background:var(--ok); } .ftv-et.cours::before { background:linear-gradient(90deg, var(--ok), var(--warn)); }
  .ftv-pas { position:relative; z-index:1; width:36px; height:36px; border-radius:50%; display:grid; place-items:center; background:var(--s3); border:2px solid var(--ligne-forte, var(--bord)); color:var(--texte-2); }
  .ftv-pas .ftv-ico { width:20px; height:20px; }
  .ftv-et.fait .ftv-pas { background:color-mix(in srgb, var(--ok) 22%, var(--s2)); border-color:var(--ok); color:var(--ok); }
  .ftv-et.cours .ftv-pas { background:color-mix(in srgb, var(--warn) 22%, var(--s2)); border-color:var(--warn); color:var(--warn); animation:ftv-cours 1.1s ease-in-out infinite alternate; }
  .ftv-et.cours.tx .ftv-pas { border-color:var(--tx); color:var(--tx); background:color-mix(in srgb, var(--tx) 22%, var(--s2)); }
  .ftv-et.ignore .ftv-pas { border-style:dashed; }
  @keyframes ftv-cours { from { box-shadow:0 0 0 0 color-mix(in srgb, var(--warn) 55%, transparent); } to { box-shadow:0 0 0 7px color-mix(in srgb, var(--warn) 0%, transparent); } }
  .ftv-coche { position:absolute; right:-4px; top:-4px; width:15px; height:15px; border-radius:50%; background:var(--ok); color:#06131A; display:grid; place-items:center; font-size:10px; font-weight:900; }
  .ftv-et b { font-size:11px; color:var(--texte); font-weight:700; }
  .ftv-et.avenir b { color:var(--texte-2); font-weight:600; }
  .ftv-cote { font-size:9.5px; font-weight:700; letter-spacing:.3px; padding:0 5px; border-radius:6px; border:1px solid currentColor; min-height:12px; }
  .ftv-cote.moi { color:var(--tx); } .ftv-cote.lui { color:var(--rx); }
  .ftv-cote:empty { border-color:transparent; }
  .ftv-et.avenir .ftv-cote { opacity:.45; }
  .ftv-det { font-size:10px; color:var(--texte-2); min-height:12px; font-variant-numeric:tabular-nums; }
  .ftv-pied { display:flex; align-items:center; gap:10px; flex-wrap:wrap; }
  .ftv-pied .ftv-stat { font-size:12px; color:var(--texte-2); display:inline-flex; align-items:center; gap:4px; }
  .ftv-pied .ftv-stat b { color:var(--texte); }
  .ftv-stop { margin-left:auto; display:inline-flex; align-items:center; gap:6px; padding:7px 18px; font-size:14px; font-weight:800; border-width:2px; }
  .ftv-stop-pt { display:none; padding:2px 8px; }
  .ftv-ov.petit .ftv-stop-pt { display:inline-flex; }
  .ftv-prochain { font-size:12px; color:var(--texte-2); }
  /* « Reprendre le QSO »: a contact left before its end, in sight at the top of the window (also alone, the window then shows only it). */
  .ftv-reprise { display:flex; align-items:center; gap:6px; flex-wrap:wrap; padding:6px 10px; border-top:1px solid var(--warn); background:color-mix(in srgb, var(--warn) 14%, transparent); font-size:12px; }
  .ftv-reprise[hidden] { display:none; }
  .ftv-reprise button.primaire { font-weight:800; }
  .ftv-ov.seule .ftv-corps, .ftv-ov.seule .ftv-pts, .ftv-ov.seule .ftv-stop-pt, .ftv-ov.seule #ftv-reduit { display:none; }
  .ftv-prochain code { color:var(--texte); background:var(--s3); padding:1px 6px; border-radius:4px; }
  /* The theme: the tab's own colours read the page's variables; the canvases read them too (ftvCol) and redraw on a theme change. */
  .f8-cascade { background:var(--creux); border:1px solid var(--ligne); box-sizing:border-box; }
  .f8-spectre { background:var(--creux); border:1px solid var(--ligne); box-sizing:border-box; border-radius:var(--r2); }
  .f8-radar { background:radial-gradient(circle closest-side, color-mix(in srgb, var(--rx) 9%, var(--creux)) 0%, var(--creux) 100%); border:1px solid var(--ligne); box-sizing:border-box; }
  .f8-survol { border-color:var(--ok); background:color-mix(in srgb, var(--ok) 16%, transparent); color:var(--ok); }
  .f8-survol.occupe { border-color:var(--warn); background:color-mix(in srgb, var(--warn) 18%, transparent); color:var(--warn); }
  .f8-passage { text-decoration-color:var(--ok); }
  .m8-bulle.droite { background:color-mix(in srgb, var(--rx) 16%, var(--s2)); }
  /* « ✓ déjà ce passage »: worked or called on this pass, plain and filled; « ✓ déjà »: worked another day, plain and grey. */
  .f8-tag.passage { background:color-mix(in srgb, var(--ok) 20%, transparent); font-weight:800; }
  .f8q-tag.passage { color:var(--ok); background:color-mix(in srgb, var(--ok) 20%, transparent); font-weight:800; }
  /* The question before a second call on the same pass. */
  .ftv-dbl { position:fixed; inset:0; z-index:300; display:flex; align-items:center; justify-content:center; padding:16px; background:var(--voile); backdrop-filter:blur(3px); animation:ftv-fondu .18s ease-out; }
  .ftv-dbl[hidden] { display:none; }
  @keyframes ftv-fondu { from { opacity:0; } to { opacity:1; } }
  .ftv-dbl-c { width:min(480px, 100%); border-radius:16px; border:1px solid var(--ligne-forte); border-top:5px solid var(--warn); background:var(--s2); color:var(--texte); box-shadow:var(--ombre-pop); padding:18px 20px 16px; display:flex; flex-direction:column; gap:12px; animation:ftv-entre .22s ease-out; }
  .ftv-dbl-t { display:flex; align-items:center; gap:12px; }
  .ftv-dbl-ico { flex:none; width:54px; height:54px; border-radius:50%; display:grid; place-items:center; background:color-mix(in srgb, var(--warn) 18%, var(--s2)); color:var(--warn); border:2px solid var(--warn); }
  .ftv-dbl-ico .ftv-ico { width:30px; height:30px; }
  .ftv-dbl-t b { font-size:22px; letter-spacing:.5px; line-height:1.1; }
  .ftv-dbl-t span { display:block; font-size:12px; color:var(--texte-2); margin-top:2px; }
  .ftv-dbl-m { font-size:15px; line-height:1.45; margin:0; }
  .ftv-dbl-m b { color:var(--warn); }
  .ftv-dbl-b { display:flex; gap:10px; justify-content:flex-end; flex-wrap:wrap; }
  .ftv-dbl-b button { display:inline-flex; align-items:center; gap:7px; padding:9px 18px; font-size:14px; font-weight:700; }
  .ftv-dbl-b .ftv-ico { width:1.4em; height:1.4em; }
  @media (max-width:700px) { .ftv-dbl-b button { flex:1; justify-content:center; } }
  /* The centre (the transmit card): blocks with a pictogram and a title, big action buttons, the six messages as the pills of the sequence. */
  .ftv-bi { display:inline-flex; align-items:center; flex:none; line-height:0; }
  .ftv-bi .ftv-ico { width:1.35em; height:1.35em; }
  .ftv-bi.gros .ftv-ico { width:24px; height:24px; color:var(--rx); }
  .ftv-bloc { margin:6px 0 0; padding:6px 8px 7px; border:1px solid var(--ligne); border-radius:var(--r3); background:var(--s1); }
  .ftv-bloc .ligne { margin:4px 0 0; }
  .ftv-bt { display:flex; align-items:center; gap:7px; font-size:11px; font-weight:800; letter-spacing:.6px; text-transform:uppercase; color:var(--texte-2); margin:0 0 3px; }
  .ftv-bt .ftv-bi .ftv-ico { width:20px; height:20px; color:var(--rx); }
  .ftv-b-action { border-color:var(--ligne-forte); background:var(--s2); padding:6px; }
  .ftv-b-action .f8tx-boutons { padding:0; gap:6px; background:transparent; }
  .f8tx .ftv-gb, .ftv-gb { display:inline-flex; align-items:center; gap:7px; font-weight:700; }
  .f8tx .f8tx-boutons { display:grid; grid-template-columns:1fr 1.15fr 1fr; gap:6px; }
  .f8tx .f8tx-boutons .ftv-gb { flex-direction:column; justify-content:center; gap:3px; padding:6px 4px; font-size:12px; line-height:1.15; min-height:58px; text-align:center; white-space:normal; }
  .f8tx .f8tx-boutons .ftv-gb .ftv-ico { width:28px; height:28px; }
  .f8tx .ftv-gb.pt { padding:2px 8px; font-size:12px; }
  .f8tx .ftv-gb.pt .ftv-ico { width:18px; height:18px; }
  .f8tx-etat .ftv-bi .ftv-ico { width:15px; height:15px; vertical-align:-3px; margin-right:3px; color:var(--texte-2); }
  .f8tx-etat .ftv-bi + span:empty { display:none; }
  .f8tx-onglets button { display:inline-flex; align-items:center; gap:5px; }
  .f8tx-onglets button .ftv-ico { width:17px; height:17px; }
  .f8tx-tete { gap:6px 8px; }
  .ftv-pastilles { display:grid; grid-template-columns:repeat(6, minmax(0, 1fr)); gap:4px; position:relative; }
  .ftv-pas-tx { position:relative; display:flex; flex-direction:column; align-items:center; gap:1px; padding:4px 2px 3px; border-radius:12px; border:2px solid var(--ligne); background:var(--s2); color:var(--texte-2); cursor:pointer; text-align:center; min-width:0; transition:transform .12s, box-shadow .12s; }
  .ftv-pas-tx:hover { border-color:var(--ligne-forte); transform:translateY(-1px); }
  .ftv-pas-tx input { position:absolute; opacity:0; pointer-events:none; }
  .ftv-pas-tx:focus-within { outline:2px solid var(--info); outline-offset:1px; }
  .ftv-pas-tx .ftv-ico { width:26px; height:26px; }
  .ftv-pas-tx b { font-size:11px; color:var(--texte); line-height:1.1; }
  .ftv-pas-tx small { font-size:9.5px; line-height:1.1; max-width:100%; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .ftv-pas-tx.fait { border-color:var(--ok); color:var(--ok); background:color-mix(in srgb, var(--ok) 12%, var(--s2)); }
  .ftv-pas-tx.suivant { border-color:var(--tx); color:var(--tx); background:color-mix(in srgb, var(--tx) 14%, var(--s2)); box-shadow:0 0 0 3px color-mix(in srgb, var(--tx) 28%, transparent); transform:translateY(-2px); }
  .ftv-pas-tx.suivant b { color:var(--tx); }
  .ftv-pas-tx.envoi { background:var(--tx); color:#fff; animation:ftv-pouls 1s ease-in-out infinite alternate; } .ftv-pas-tx.envoi b { color:#fff; }
  .ftv-pas-tx.non { border-style:dashed; border-color:var(--danger); color:var(--danger); }
  .ftv-pas-tx.vide { opacity:.55; }
  .ftv-pas-tx + .ftv-pas-tx::before { content:''; position:absolute; left:-6px; top:50%; width:6px; height:2px; background:var(--ligne-forte); }
  .ftv-cur { margin:5px 0 2px; padding:4px 8px; border-radius:var(--r2); background:var(--creux); border-left:4px solid var(--tx); font-size:12px; color:var(--texte-2); min-height:1.6em; display:flex; flex-wrap:wrap; align-items:center; gap:2px 8px; }
  .ftv-cur code { font-size:15px; font-weight:800; color:var(--texte); letter-spacing:.3px; background:transparent; padding:0; word-break:break-all; }
  .ftv-edite { margin-top:4px; } .ftv-edite > summary { cursor:pointer; }
  .ftv-edite .f8tx-ligne label { min-width:30px; }
  .f8-tete .ftv-bi .ftv-ico { width:18px; height:18px; color:var(--rx); }
  @media (max-width:700px) { .f8-tete .ftv-bi { display:none; } }
  @media (max-width:700px) { .ftv-pastilles { grid-template-columns:repeat(3, minmax(0, 1fr)); gap:6px; } .ftv-pas-tx + .ftv-pas-tx::before { display:none; } .f8tx .f8tx-boutons .ftv-gb { flex:1 1 100%; } }
  @media (max-width:700px) { .ftv-ov { right:6px; left:6px; top:12vh; width:auto; } .ftv-seq { gap:4px 6px; } .ftv-btns { margin-left:0; width:100%; } .f8 .ftv-btns button { flex:1; justify-content:center; } .ftv-et { font-size:9.5px; } .ftv-pas { width:30px; height:30px; } .ftv-et::before { top:14px; } }
"""

    const val HTML_SEQ = """
      <div class="carte ftv-seq" id="ftv-seq" role="group" aria-label="La séquence en cours">
        <span class="ftv-per" id="ftv-per" title="Les deux périodes : 1re (tranches paires) et 2e (impaires). Celle où je parle porte le micro ; la barre montre le temps écoulé dans la tranche en cours."></span>
        <span class="ftv-etat" id="ftv-etat">J’écoute</span>
        <span class="ftv-freq" id="ftv-freq"></span>
        <span class="ftv-btns">
          <button type="button" class="primaire" id="ftv-cq" onclick="f8txCq()" title="Un appel général (CQ) au prochain créneau : un clic, un message."></button>
          <button type="button" id="ftv-appel" onclick="ftvAppelle()" title="Répondre à la station qui appelle (la meilleure, selon les critères), ou à l’indicatif tapé dans l’émission complète. Double-clic sur une ligne de la liste pour en choisir une."></button>
          <button type="button" class="arret" id="ftv-stop" onclick="f8txArret()" title="Couper l’émission maintenant, PTT relâché (Échap)"></button>
        </span>
      </div>
"""

    const val HTML_OVERLAY = """
<div class="ftv-dbl" id="ftv-dbl" hidden role="alertdialog" aria-modal="true" aria-labelledby="ftv-dbl-ind" aria-describedby="ftv-dbl-msg">
  <div class="ftv-dbl-c">
    <div class="ftv-dbl-t"><span class="ftv-dbl-ico" id="ftv-dbl-ico"></span><div><b id="ftv-dbl-ind"></b><span id="ftv-dbl-sous"></span></div></div>
    <p class="ftv-dbl-m" id="ftv-dbl-msg"></p>
    <div class="ftv-dbl-b">
      <button type="button" class="primaire" id="ftv-dbl-non" onclick="ftvDblFerme()"></button>
      <button type="button" id="ftv-dbl-oui" onclick="ftvDblAppelle()"></button>
    </div>
  </div>
</div>
<div class="ftv-ov" id="ftv-ov" hidden role="dialog" aria-label="QSO en cours" aria-live="polite">
  <div class="ftv-ov-tete">
    <span class="ftv-drap" id="ftv-drap"></span>
    <div class="ftv-id"><b id="ftv-ind"></b><span id="ftv-sous"></span></div>
    <span class="ftv-pts" id="ftv-pts"></span>
    <button type="button" class="arret ftv-stop-pt" onclick="f8txArret()" title="Arrêter l’émission (Échap)" aria-label="Arrêter">■</button>
    <button type="button" class="discret" id="ftv-reduit" onclick="ftvReduit()" title="Ranger en petit (sans fermer)" aria-label="Ranger en petit">–</button>
    <button type="button" class="discret" onclick="ftvFerme()" title="Fermer la fenêtre (le QSO continue)" aria-label="Fermer">×</button>
  </div>
  <div class="ftv-reprise" id="ftv-reprise" hidden role="alert"><span id="ftv-reprise-t"></span>
    <button type="button" class="primaire" id="ftv-reprise-b" onclick="f8txReprend()"></button>
    <button type="button" class="discret" onclick="f8txRepriseFerme()" title="Ne plus proposer de reprendre ce contact" aria-label="Ne plus proposer">×</button></div>
  <div class="ftv-corps">
    <div class="ftv-chips" id="ftv-chips"></div>
    <details class="f8q-qrz" id="f8q-qrz" open hidden><summary class="petit">Fiche QRZ</summary>
      <div class="f8q-qrz-c"><img id="f8q-qrz-img" alt="" hidden><div class="petit" id="f8q-qrz-t"></div></div></details>
    <ol class="ftv-frise" id="ftv-frise" aria-label="Les étapes du contact"></ol>
    <div class="ftv-prochain" id="ftv-prochain"></div>
    <div class="ftv-pied">
      <span class="ftv-stat" id="ftv-rep"></span>
      <span class="ftv-stat" id="ftv-temps"></span>
      <button type="button" class="arret ftv-stop" id="ftv-stop-g" onclick="f8txArret()" title="Arrêter l’émission FT8/FT4 maintenant (Échap)"></button>
    </div>
  </div>
</div>
"""

    /** The pure functions (no DOM): what a line is, signal bars, the steps of the contact, the map's framing. */
    const val PURES = """
// ------------------------------------------------------------------ FT8/FT4 visual: pure functions
// What a decoded line says: 'cq' (a general call), 'rapport' (a report, R-report), 'rr73' (RR73 / RRR), 'fin' (73), 'appel' (a call with a square), 'autre'.
function ftvType(e) {
  const t = String((e && e.texte) || '').toUpperCase().trim(), m = t.split(/\s+/), d = m[m.length - 1] || '';
  if (/^CQ(\s|${'$'})/.test(t) || (e && e.cq)) return 'cq';
  if (d === 'RR73' || d === 'RRR') return 'rr73';
  if (d === '73') return 'fin';
  if (/^R?[+-][0-9]{2}${'$'}/.test(d)) return 'rapport';
  if (m.length >= 3 && /^[A-R]{2}[0-9]{2}${'$'}/.test(d)) return 'appel';
  return 'autre';
}
// Our own messages, as lines of the decoded list, when no satellite brings them back (terrestrial, « Direct »): WSJT-X shows them the same,
// coloured, « TX » for the SNR and the DT, at our audio frequency. [envois]: api/ft8/tx's envoisRecents ({ tranche, texte, partenaire, hz, mode }).
// Only for the list shown: never added to the lines heard (no pile, no map, no statistics, no « déjà contacté »). A line decoded in the same
// slot with the same text (our return, after all) is kept and ours is not added twice.
function ftvLignesTx(envois, entendus, sansRetour, mode) {
  if (!sansRetour || !envois || !envois.length) return [];
  const norm = function (s) { return String(s || '').toUpperCase().replace(/\s+/g, ' ').trim(); };
  const vus = {};
  (entendus || []).forEach(function (e) { if (e) vus[e.t + '|' + norm(e.texte)] = true; });
  return envois.filter(function (x) { return x && x.texte && (!mode || !x.mode || x.mode === mode) && !vus[x.tranche + '|' + norm(x.texte)]; })
    .map(function (x) { return { t: x.tranche, texte: x.texte, hz: x.hz || 0, tx: true, a: x.partenaire || '' }; });
}
// The report in 0 to 4 bars (FT8 reports run about -24 to +10 dB).
function ftvBarres(db) { if (db == null || isNaN(db)) return 0; return db >= -5 ? 4 : db >= -12 ? 3 : db >= -18 ? 2 : 1; }
var FTV_ETAPES = ['Appel', 'Report', 'R+report', 'RR73 / RRR', '73'];
var FTV_IDS = ['appel', 'rapport', 'rrapport', 'rr73', 'fin73'];
var FTV_RANG = { CQ: 0, APPEL: 0, RAPPORT: 1, R_RAPPORT: 2, RR73: 3, FIN73: 4, FINI: 5 };
// The steps of the contact from the sequencer's state (api/ft8/tx): { actif, attenteCq, cle, indicatif, moiAppelle, courant, faits, termine, etapes: [{ id, titre, court, icone, cote, etat, detail }] }.
// etat: 'fait' | 'cours' | 'avenir' | 'ignore' (the log step of a contact not noted). cote: 'moi' | 'lui' | '' (who sent that message).
function ftvEtapes(X) {
  if (!X || !X.etape || X.etape === 'REPOS') return { actif: false };
  const lui = String(X.partenaire || '');
  if (!lui && X.etape !== 'CQ') return { actif: false };
  const moiAppelle = X.initiative === 'moi';
  const rang = FTV_RANG[X.etape] == null ? 0 : FTV_RANG[X.etape];
  const fini = X.etape === 'FINI', aNoter = !!X.aNoter;
  const note = String(X.dernierNote || '');
  const notee = fini && !aNoter && lui !== '' && note.indexOf(lui) >= 0 && /not[ée] au carnet/.test(note);
  const rs = X.rapportEnvoye || '', rr = X.rapportRecu || '';
  // Message i (0 to 4) is mine when I called and i is even, or when he called and i is odd.
  const cote = function (i) { return ((i % 2 === 0) === moiAppelle) ? 'moi' : 'lui'; };
  const detail = [X.sonCarre || '', cote(1) === 'moi' ? rs : rr, (cote(2) === 'moi' ? rs : rr) ? 'R' + (cote(2) === 'moi' ? rs : rr) : '', '', ''];
  const etapes = [];
  for (let i = 0; i < 5; i++) {
    const c = cote(i);
    const etat = fini ? 'fait' : i < rang ? 'fait' : i === rang ? 'cours' : 'avenir';
    etapes.push({ id: FTV_IDS[i], titre: FTV_ETAPES[i] + (c === 'moi' ? ' envoyé' : ' reçu'), court: FTV_ETAPES[i], icone: FTV_IDS[i], cote: c, etat: etat, detail: detail[i] });
  }
  etapes.push({ id: 'carnet', titre: 'Inscrit au carnet', court: 'Carnet', icone: 'carnet', cote: '', etat: !fini ? 'avenir' : aNoter ? 'cours' : notee ? 'fait' : 'ignore', detail: '' });
  const faits = etapes.filter(function (e) { return e.etat === 'fait'; }).length;
  const courant = etapes.findIndex(function (e) { return e.etat === 'cours'; });
  return { actif: true, attenteCq: !lui, cle: lui + '|' + (X.qsoDebutMs || 0), indicatif: lui, moiAppelle: moiAppelle, courant: courant, faits: faits, etapes: etapes,
    termine: fini && !aNoter, notee: notee, essais: X.essais || 0, debutMs: X.qsoDebutMs || 0 };
}
// Mercator, as the page's map has it (x from 0 to 1 over the longitudes, y over the latitudes).
function ftvWx(lon) { return (lon + 180) / 360; }
function ftvWy(lat) { const l = Math.max(-85, Math.min(85, lat)) * Math.PI / 180; return (1 - Math.log(Math.tan(l) + 1 / Math.cos(l)) / Math.PI) / 2; }
// The view that holds [[lat, lon], …] in a canvas of w by h pixels, with a margin (px): { cx, cy, z } (z: the page's zoom, 256 * 2^z px for the world).
// The longitudes are brought round the reference one (the station's), so a box across the antimeridian stays small. A single point (or a tiny box) gets zSolo.
function ftvCadre(pts, w, h, o) {
  o = o || {};
  const marge = o.marge == null ? 40 : o.marge, zmin = o.zmin == null ? 1.5 : o.zmin, zmax = o.zmax == null ? 9 : o.zmax, zSolo = o.zSolo == null ? 5 : o.zSolo;
  if (!pts || !pts.length) return null;
  const l0 = o.lonRef != null ? o.lonRef : pts[0][1];
  const xs = pts.map(function (p) { return ftvWx(p[1] + 360 * Math.round((l0 - p[1]) / 360)); }), ys = pts.map(function (p) { return ftvWy(p[0]); });
  const x0 = Math.min.apply(null, xs), x1 = Math.max.apply(null, xs), y0 = Math.min.apply(null, ys), y1 = Math.max.apply(null, ys);
  const dx = x1 - x0, dy = y1 - y0, cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
  const libreW = Math.max(60, w - 2 * marge), libreH = Math.max(60, h - 2 * marge);
  let z;
  if (dx < 1e-4 && dy < 1e-4) z = zSolo;
  else z = Math.log(Math.min(libreW / 256 / Math.max(dx, 1e-4), libreH / 256 / Math.max(dy, 1e-4))) / Math.LN2;
  return { cx: cx, cy: cy, z: Math.max(zmin, Math.min(zmax, z)) };
}
// Whether the view [cur] must follow [cible]: at once when what must be seen no longer fits (zoom out), only for a clear gain when zooming in, only
// for a clear shift of the centre: so a new slot's station does not make the map jump.
function ftvDoitRecadrer(cur, cible, w, h) {
  if (!cible) return false;
  if (!cur) return true;
  const k = 256 * Math.pow(2, cur.z);
  if (cible.z < cur.z - 0.05) return true;
  if (cible.z > cur.z + 0.7) return true;
  const dec = Math.max(Math.abs(cible.cx - cur.cx) * k / Math.max(1, w), Math.abs(cible.cy - cur.cy) * k / Math.max(1, h));
  return dec > 0.2;
}
// One soft step of the view towards the target (f: share of the way).
function ftvPas(cur, cible, f) {
  const d = { cx: cur.cx + (cible.cx - cur.cx) * f, cy: cur.cy + (cible.cy - cur.cy) * f, z: cur.z + (cible.z - cur.z) * f };
  d.fini = Math.abs(cible.z - d.z) < 0.01 && Math.abs(cible.cx - d.cx) * 256 * Math.pow(2, d.z) < 0.5 && Math.abs(cible.cy - d.cy) * 256 * Math.pow(2, d.z) < 0.5;
  if (d.fini) { d.cx = cible.cx; d.cy = cible.cy; d.z = cible.z; }
  return d;
}
// The recent stations (last [minutes]) with a place: [[lat, lon], …], from the decoded lines.
function ftvPointsRecents(entendus, now, minutes) {
  const vus = {}, r = [];
  (entendus || []).forEach(function (e) { if (e.de && e.lat != null && now - e.t < minutes * 60000 && !vus[e.de]) { vus[e.de] = 1; r.push([e.lat, e.lon]); } });
  return r;
}
// ---- « already worked on this pass » (the server says which stations, from the log and from my calls since the AOS, or the last 30 minutes off a pass)
// The bare callsign, as the engine has it: no <>, no /P /M /MM, no portable prefix (the longest part of the callsign).
function ftvBase(c) {
  const parts = String(c || '').toUpperCase().replace(/^</, '').replace(/>$/, '').trim().split('/');
  return parts.reduce(function (a, b) { return b.length > a.length ? b : a; }, '');
}
// The entry of [liste] ({ c, t, rapport, via: 'carnet' | 'appel' }) for [indicatif] (the latest one), or null. [depuis]: the pass's start (UTC ms), older entries do not count.
function ftvDejaPassage(indicatif, liste, depuis) {
  const b = ftvBase(indicatif); if (!b || !liste) return null;
  let r = null;
  liste.forEach(function (e) { if (ftvBase(e.c) === b && (depuis == null || e.t >= depuis) && (!r || e.t > r.t)) r = e; });
  return r;
}
// The callsign a call request is about: « repond=…&de=F4XYZ… », « appelle=F4XYZ&loc=… »; '' for anything else (suivant, tune, a message to send).
function ftvCibleAppel(q) {
  const p = new URLSearchParams(String(q || ''));
  if (p.has('repond')) return p.get('de') || '';
  if (p.has('appelle')) return p.get('appelle') || '';
  return '';
}
// The words of the question. [e]: the entry, [hm]: its time as text, [fenetre]: off a pass (the last 30 minutes) rather than the pass;
// 'heure': the direct mode (no satellite), where the window is the last hour; 'jour': terrestrial, the same UTC day on the same band.
function ftvTexteDoublon(indicatif, e, hm, fenetre) {
  const ou = fenetre === 'jour' ? 'aujourd’hui sur cette bande' : fenetre === 'heure' ? 'dans la dernière heure' : fenetre ? 'dans les 30 dernières minutes' : 'sur ce passage';
  const rap = e && e.rapport ? String(e.rapport).replace(/^-/, '−') : '';
  if (e && e.via === 'appel') return indicatif + ' déjà appelé ' + ou + ' (' + hm + ') — Appeler quand même ?';
  return indicatif + ' déjà contacté ' + ou + ' (' + hm + (rap ? ', report ' + rap : '') + ') — Appeler quand même ?';
}
// The waterfall's colour table from its stops: 256 [r, g, b] (weak lines stay visible, strong ones do not burn).
function ftvTable(p) {
  const t = [];
  for (let i = 0; i < 256; i++) { const k = i / 255 * (p.length - 1), a = Math.min(p.length - 2, Math.floor(k)), f = k - a;
    t.push(p[a].map(function (v, j) { return Math.round(v + (p[a + 1][j] - v) * f); })); }
  return t;
}
// Dark theme: from the night's blue to white; light theme: from the paper's grey-blue to a dark brown (the quiet floor is the page's own tone).
var FTV_STOPS_SOMBRE = [[5, 7, 13], [20, 24, 70], [80, 30, 120], [170, 50, 110], [235, 110, 50], [250, 200, 60], [255, 255, 230]];
var FTV_STOPS_CLAIR = [[236, 241, 246], [186, 202, 238], [120, 124, 214], [160, 56, 156], [214, 64, 50], [226, 132, 20], [74, 34, 8]];
// The contrast ratio of two [r, g, b] (WCAG): 1 to 21.
function ftvContraste(a, b) {
  const l = function (c) { const f = function (v) { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); }; return 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2]); };
  const x = l(a), y = l(b); return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}
// « Reprendre le QSO »: the contact a station began with me and that was left before its end. Its latest line to me is a contact's message
// (report, R-report, RR73 / RRR) of the last 15 min; no RR73 / RRR / 73 sent to it since and no 73 from it; and the engine moved on (CQ,
// another station, stopped) or sends nothing for it any more (2 cycles without an answer from me). [ferme]: the keys the operator closed.
// Returns { de, cle, ligne, type } (the newest such contact) or null. Only shows: the operator's click sends, as a double-click on the line.
function ftvReprise(entendus, X, maintenant, ferme) {
  if (!X || !entendus || !entendus.length) return null;
  const base = function (c) { return String(c || '').toUpperCase().split('/').reduce(function (a, b) { return b.length > a.length ? b : a; }, ''); };
  const duree = X.dureeMs || 15000, envois = X.envoisRecents || [], moi = base(X.moi), part = base(X.partenaire);
  const clos = function (t) { return /(^|\s)(RR73|RRR|73)$/.test(String(t || '').toUpperCase().trim()); };
  const actif = !!(X.arme || X.emet || (X.auto && X.auto.marche && !X.auto.pause));
  const l = entendus.filter(function (e) { return e && e.moi && e.de; }).slice().sort(function (a, b) { return b.t - a.t; });
  const vus = {};
  for (let i = 0; i < l.length; i++) {
    const e = l[i], b = base(e.de);
    if (!b || b === moi || vus[b]) continue;
    vus[b] = true;
    const type = ftvType(e);
    if (type !== 'rapport' && type !== 'rr73') continue;
    if (maintenant - e.t > 15 * 60000) continue;
    const miens = envois.filter(function (s) { return base(s.partenaire) === b && s.tranche >= e.t; });
    if (miens.some(function (s) { return clos(s.texte); })) continue;
    if (b === part) {
      if (X.etape === 'FINI') continue;
      if (actif) continue;
      const dernier = miens.reduce(function (m, s) { return Math.max(m, s.tranche); }, e.t);
      if (maintenant - dernier < 4 * duree) continue;
    }
    const cle = b + '|' + e.t;
    if (ferme && ferme[cle]) continue;
    return { de: e.de, cle: cle, ligne: e, type: type };
  }
  return null;
}
// Great-circle distance in km.
function ftvKm(a, b) {
  const R = 6371, rad = Math.PI / 180, dl = (b[0] - a[0]) * rad, dn = (b[1] - a[1]) * rad;
  const s = Math.sin(dl / 2) * Math.sin(dl / 2) + Math.cos(a[0] * rad) * Math.cos(b[0] * rad) * Math.sin(dn / 2) * Math.sin(dn / 2);
  return Math.round(2 * R * Math.asin(Math.min(1, Math.sqrt(s))));
}
"""

    /** The pictograms and the window's drawing (DOM). */
    const val JS = """
// ------------------------------------------------------------------ FT8/FT4 visual: pictograms, strip, map framing, QSO window
var FTV_SVG = {
  cq: '<path d="M3 10v4h3l7 4V6L6 10H3z"/><path d="M16 9a4 4 0 010 6"/><path d="M18.5 6.5a8 8 0 010 11"/>',
  appel: '<path d="M5 4h4l2 5-2.5 1.5a11 11 0 005 5L15 13l5 2v4a2 2 0 01-2 2A16 16 0 013 6a2 2 0 012-2z"/>',
  moi: '<path d="M12 3l2.6 5.6 6.1.7-4.5 4.2 1.2 6L12 16.5 6.6 19.5l1.2-6L3.3 9.3l6.1-.7z"/>',
  rapport: '<path d="M5 20v-4M10 20v-8M15 20V8M20 20V4"/>',
  rrapport: '<path d="M3 20v-3M7 20v-6M11 20v-9"/><path d="M15 5h3.5a2 2 0 010 4H15zM15 9l4 5"/>',
  rr73: '<circle cx="12" cy="12" r="9"/><path d="M7.5 12.5l3 3 6-6.5"/>',
  fin: '<path d="M5 12.5l4.5 4.5L19 7"/>',
  fin73: '<path d="M4 14c2-4 4-6 8-6s5 3 8 2M4 14l4 4M20 10l-3-4"/>',
  carnet: '<path d="M5 4a2 2 0 012-2h12v17H7a2 2 0 00-2 2z"/><path d="M5 21h14M9 7h6M9 11h6"/>',
  mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0014 0M12 18v3"/>',
  ear: '<path d="M7 9a5 5 0 0110 0c0 3-3 4-3 7a2.5 2.5 0 01-5 0"/><path d="M10 9a2 2 0 014 0"/>',
  stop: '<rect x="6" y="6" width="12" height="12" rx="2" fill="currentColor"/>',
  cadre: '<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>',
  doublon: '<circle cx="9" cy="8" r="3"/><path d="M3 20v-1a5 5 0 015-5h2"/><circle cx="17" cy="9" r="2.5"/><path d="M13 20v-1a4 4 0 014-4 4 4 0 014 4v1z"/>',
  annule: '<path d="M6 6l12 12M18 6L6 18"/>',
  autre: '<circle cx="12" cy="12" r="2"/>'
};
function ftvIco(n) { return '<svg class="ftv-ico" viewBox="0 0 24 24" aria-hidden="true">' + (FTV_SVG[n] || '') + '</svg>'; }
var FTV_TYPES = { cq: 'Appel général (CQ)', moi: 'On m’appelle', rapport: 'Report de signal', rr73: 'RR73 / RRR : confirmation', fin: '73 : fin du contact', appel: 'Appel avec locator', autre: 'Autre message' };
// The pictogram of a decoded line (a call to me wins).
function ftvPicto(e) {
  const t = e.moi ? 'moi' : ftvType(e);
  return '<span class="ftv-type ftv-t-' + t + '" title="' + escA(FTV_TYPES[t]) + '" aria-label="' + escA(FTV_TYPES[t]) + '">' + ftvIco(t) + '</span>';
}
function ftvSignal(db) { const n = ftvBarres(db); return '<span class="ftv-sig n' + n + '" title="Signal ' + db + ' dB" aria-hidden="true"><i></i><i></i><i></i><i></i></span>'; }
// ---- the strip of the sequence
function ftvAppelle() {
  const X = F8TX; if (!X) return;
  if (X.pile && (X.pile.appelants || []).length) { f8qSuivant(); return; }
  if (v('f8tx-dx')) { f8txDx(); return; }
  annonce('Pour appeler une station : double-clic sur sa ligne dans la liste, ou « Qui appeler maintenant ».');
}
function ftvSeqRend(X) {
  const s = f8Slot(), now = Date.now(), dans = now % s, pairNow = Math.floor(now / s) % 2 === 0;
  const parle = X.etape !== 'REPOS' ? !!X.pair : !!X.pairCq;
  g('ftv-per').innerHTML = [true, false].map(function (p) {
    const cl = (p === pairNow ? ' ici' : '') + (p === parle ? ' mien' : '');
    return '<span class="' + cl.trim() + '">' + (p === parle ? ftvIco('mic') : '') + (p ? '1re' : '2e') + '<i style="width:' + (p === pairNow ? Math.round(dans / s * 100) : 0) + '%"></i></span>';
  }).join('');
  const e = g('ftv-etat'), emet = !!X.emet, arme = !!X.arme;
  e.className = 'ftv-etat ' + (emet ? 'tx' : arme ? 'arme' : 'rx');
  e.innerHTML = emet ? ftvIco('mic') + (X.simule ? 'J’émets (simulé)' : 'J’émets') : arme ? ftvIco('mic') + 'Prêt : part au prochain créneau' : ftvIco('ear') + 'J’écoute';
  const ou = X.ou || {}, mhz = function (h) { return (h / 1e6).toLocaleString('fr-FR', { minimumFractionDigits: 3, maximumFractionDigits: 3 }); };
  g('ftv-freq').innerHTML = '<span class="rx">RX <b>' + (H && H.basse != null ? Math.round(H.basse) + '–' + Math.round(H.haute) + ' Hz' : '') + '</b>' + (ou.descenteHz ? ' · ' + mhz(ou.descenteHz) + ' MHz' : '') + '</span> · <span class="tx">TX <b>' + X.hz + ' Hz</b>' +
    (ou.monteeHz ? ' · ' + mhz(ou.monteeHz) + ' MHz' : '') + '</span> · ' + (X.mode || '') + ' ' + (s / 1000) + ' s';
  g('ftv-cq').innerHTML = ftvIco('cq') + 'CQ';
  g('ftv-appel').innerHTML = ftvIco('appel') + 'Appeler';
  g('ftv-stop').innerHTML = ftvIco('stop') + 'Arrêter';
  g('ftv-appel').disabled = !(X.pile && (X.pile.appelants || []).length) && !v('f8tx-dx');
  g('ftv-stop').disabled = !X.arme && !X.emet && !(X.auto && X.auto.marche);
}
setInterval(function () { if (F8TX && !g('v-ft8').hidden && F8TX.arme !== undefined) ftvSeqRend(F8TX); }, 500);
// ---- the QSO window
var FTV_E = { cle: '', ferme: false, reduit: false, fermeA: 0, decal: 0 };
try { FTV_E.reduit = localStorage.getItem('satme-ftv-reduit') === '1'; } catch (x) { /* nothing */ }
function ftvReduit() { FTV_E.reduit = !FTV_E.reduit; try { localStorage.setItem('satme-ftv-reduit', FTV_E.reduit ? '1' : '0'); } catch (x) { /* nothing */ } ftvOverlay(F8TX); }
// The window can be moved by its title bar; the position is kept, clamped to the screen with the window's own size.
var FTV_POS = null;
try { FTV_POS = JSON.parse(localStorage.getItem('satme-ftv-pos') || 'null'); } catch (x) { FTV_POS = null; }
function ftvBorne(p) {
  const ov = g('ftv-ov'), w = ov.offsetWidth || 440, h = ov.offsetHeight || 120;
  return { x: Math.max(0, Math.min(innerWidth - w, p.x)), y: Math.max(0, Math.min(innerHeight - h, p.y)) };
}
// Puts the window where it was left (clamped), or leaves the centred default of the CSS.
function ftvPose() {
  const ov = g('ftv-ov'); if (!ov) return;
  if (!FTV_POS || typeof FTV_POS.x !== 'number' || typeof FTV_POS.y !== 'number') { ov.style.left = ov.style.top = ov.style.right = ov.style.bottom = ''; return; }
  const p = ftvBorne(FTV_POS); ov.style.left = p.x + 'px'; ov.style.top = p.y + 'px'; ov.style.right = 'auto'; ov.style.bottom = 'auto';
}
function ftvGarde() { try { if (FTV_POS) localStorage.setItem('satme-ftv-pos', JSON.stringify(FTV_POS)); else localStorage.removeItem('satme-ftv-pos'); } catch (x) { /* nothing */ } }
(function () {
  const ov = g('ftv-ov'), t = ov && ov.querySelector('.ftv-ov-tete'); if (!t) return; let d = null;
  t.addEventListener('pointerdown', function (ev) { if (ev.target.closest('button')) return; const r = ov.getBoundingClientRect(); d = { x: ev.clientX - r.left, y: ev.clientY - r.top }; t.setPointerCapture(ev.pointerId); ev.preventDefault(); });
  t.addEventListener('pointermove', function (ev) { if (!d) return; FTV_POS = ftvBorne({ x: ev.clientX - d.x, y: ev.clientY - d.y }); ftvPose(); });
  const fin = function () { if (d) { d = null; ftvGarde(); } };
  t.addEventListener('pointerup', fin); t.addEventListener('pointercancel', fin);
  // Double-click on the title bar: back to the centred default.
  t.addEventListener('dblclick', function (ev) { if (ev.target.closest('button')) return; FTV_POS = null; ftvPose(); ftvGarde(); });
  window.addEventListener('resize', function () { if (!ov.hidden) ftvPose(); });
})();
function ftvFerme() { if (g('ftv-ov').classList.contains('seule') && typeof f8txRepriseFerme === 'function') { f8txRepriseFerme(); return; } FTV_E.ferme = true; g('ftv-ov').hidden = true; }
function ftvDuree(ms) { const s = Math.max(0, Math.round(ms / 1000)); return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0'); }
function ftvOverlay(X) {
  const ov = g('ftv-ov'); if (!ov) return;
  const R = ftvEtapes(X);
  // The partner's QRZ record (f8qQrz: once per partner), in this window that follows the contact.
  if (typeof f8qQrz === 'function') f8qQrz(R.actif && !R.attenteCq ? R.indicatif : '');
  // A contact left before its end (f8txReprise, from the Contact tab's reading): its button at the top; alone in the window when nothing else is under way.
  const RP = typeof f8txReprise !== 'undefined' ? f8txReprise : null, rb = g('ftv-reprise');
  if (rb) { rb.hidden = !RP; if (RP) { txt('ftv-reprise-t', 'QSO interrompu avec ' + RP.de + ' : « ' + RP.ligne.texte + ' »'); txt('ftv-reprise-b', '↻ Reprendre avec ' + RP.de); } }
  if (!R.actif || R.attenteCq) {
    if (!R.actif) FTV_E.cle = '';
    ov.classList.toggle('seule', !!RP);
    if (RP) { ov.hidden = false; ftvPose(); ov.classList.remove('petit'); ov.classList.remove('tx'); txt('ftv-ind', 'QSO interrompu'); txt('ftv-sous', RP.de + ' attend la suite'); g('ftv-drap').textContent = ''; return; }
    ov.hidden = true; return;
  }
  ov.classList.remove('seule');
  if (R.cle !== FTV_E.cle) {
    // A new contact: the window opens (unless it is already over when first seen: a page reloaded after it ended).
    FTV_E = { cle: R.cle, ferme: R.termine, reduit: FTV_E.reduit, fermeA: 0, decal: 0 };
  }
  if (X.maintenantMs) FTV_E.decal = X.maintenantMs - Date.now();
  if (R.termine && !FTV_E.fermeA) FTV_E.fermeA = Date.now() + 9000;
  if (!R.termine) FTV_E.fermeA = 0;
  if (FTV_E.fermeA && Date.now() > FTV_E.fermeA) FTV_E.ferme = true;
  ov.hidden = FTV_E.ferme;
  if (FTV_E.ferme) return;
  ftvPose();
  ov.classList.toggle('petit', FTV_E.reduit);
  ov.classList.toggle('tx', !!X.emet);
  const ia = X.partenaireInfo || {};
  txt('ftv-ind', R.indicatif);
  g('ftv-drap').textContent = ia.iso ? f8Drapeau(ia.iso) : '';
  txt('ftv-sous', [ia.pays, X.sonCarre, ia.km != null ? ia.km.toLocaleString('fr-FR') + ' km' : ''].filter(function (x) { return x; }).join(' · '));
  const chip = function (cl, ic, t) { return '<span class="ftv-chip ' + cl + '">' + (ic ? ftvIco(ic) : '') + esc(t) + '</span>'; };
  const ch = [];
  ch.push(chip('bl', 'cadre', X.sonCarre || 'locator ?'));
  if (ia.km != null) ch.push(chip('bl', '', ia.km.toLocaleString('fr-FR') + ' km'));
  if (X.rapportEnvoye) ch.push(chip('gv', 'rapport', 'envoyé ' + X.rapportEnvoye));
  if (X.rapportRecu) ch.push(chip('gv', 'rapport', 'reçu ' + X.rapportRecu));
  if (ia.nouveauPays) ch.push(chip('nv', '', '★ nouveau pays'));
  if (ia.nouveauCarre) ch.push(chip('nv', '', '★ nouveau locator'));
  if (ia.deja) ch.push(chip('dj', 'rr73', 'déjà contacté'));
  g('ftv-chips').innerHTML = ch.join('');
  g('ftv-frise').innerHTML = R.etapes.map(function (e) {
    const cote = '<span class="ftv-cote ' + e.cote + '">' + (e.cote === 'moi' ? 'MOI →' : e.cote === 'lui' ? '← LUI' : '') + '</span>';
    return '<li class="ftv-et ' + e.etat + (e.etat === 'cours' && X.emet && e.cote === 'moi' ? ' tx' : '') + '" title="' + escA(e.titre) + '"><span class="ftv-pas">' + ftvIco(e.icone) + (e.etat === 'fait' ? '<span class="ftv-coche">✓</span>' : '') + '</span>' +
      '<b>' + esc(e.court) + '</b>' + cote + '<span class="ftv-det">' + esc(e.detail || (e.etat === 'cours' ? 'en cours…' : e.etat === 'ignore' ? 'non noté' : '')) + '</span></li>';
  }).join('');
  g('ftv-pts').innerHTML = R.etapes.map(function (e) { return '<i class="' + (e.etat === 'fait' ? 'fait' : e.etat === 'cours' ? 'cours' : '') + '"></i>'; }).join('');
  const m = X.enCours ? X.enCours.texte : X.arme && X.armeTexte ? X.armeTexte : ((X.messages || [])[X.prochain - 1] || {}).texte || '';
  g('ftv-prochain').innerHTML = R.termine ? (R.notee ? 'Contact inscrit au carnet. Cette fenêtre se ferme toute seule.' : 'Contact terminé.') : m ? (X.emet ? 'J’émets : ' : 'Prochain message : ') + '<code>' + esc(m) + '</code>' : '';
  g('ftv-rep').innerHTML = ftvIco('rr73') + '<b>' + (R.essais || 0) + '</b> répétition' + (R.essais > 1 ? 's' : '') + (X.auto && X.auto.reessais && X.auto.marche ? ' sur ' + X.auto.reessais : '');
  const now = Date.now() + FTV_E.decal;
  g('ftv-temps').innerHTML = '⏱ <b>' + (R.debutMs ? ftvDuree(now - R.debutMs) : '–') + '</b>';
  const st = g('ftv-stop-g'); if (st && !st.dataset.ok) { st.innerHTML = ftvIco('stop') + 'Arrêter'; st.dataset.ok = '1'; }
  txt('ftv-reduit', FTV_E.reduit ? '▢' : '–');
}
setInterval(function () { if (F8TX && !g('v-ft8').hidden) ftvOverlay(F8TX); }, 1000);
// ---- the map frames itself on my square and the stations of the last minutes, softly; a hand movement stops it until « Recadrer »
var FTV_CIBLE = null, FTV_ANIM = 0;
function ftvCadreCarte(c, moi, now) {
  const pts = ftvPointsRecents(H.entendus, now, 3);
  if (!pts.length) ftvPointsRecents(H.entendus, now, 15).forEach(function (p) { pts.push(p); });
  if (moi) pts.push([moi.lat, moi.lon]);
  const p = F8TX && F8TX.partenaire ? H.entendus.find(function (e) { return e.de === F8TX.partenaire && e.lat != null; }) : null;
  if (p) pts.push([p.lat, p.lon]);
  if (E && E.suivi && E.position && !pts.length) pts.push([E.position.lat, E.position.lon]);
  const cible = ftvCadre(pts, c.clientWidth, c.clientHeight, { marge: 46, lonRef: moi ? moi.lon : null, zmin: 1.5, zmax: 9, zSolo: 5 });
  if (!cible) return;
  if (!FTV_CIBLE) { FTV_CIBLE = cible; F8V.cx = cible.cx; F8V.cy = cible.cy; F8V.z = cible.z; }
  else if (ftvDoitRecadrer(FTV_CIBLE, cible, c.clientWidth, c.clientHeight)) FTV_CIBLE = cible;
  const d = ftvPas({ cx: F8V.cx, cy: F8V.cy, z: F8V.z }, FTV_CIBLE, 0.22);
  F8V.cx = d.cx; F8V.cy = d.cy; F8V.z = d.z;
  if (!d.fini && !FTV_ANIM) FTV_ANIM = requestAnimationFrame(function () { FTV_ANIM = 0; if (!F8M && f8Carte) dessineCarte8(); });
}
function ftvRecadre() { F8M = false; FTV_CIBLE = null; dessineCarte8(); }
function ftvRecadreBouton() {
  const b = g('8-recadre'); if (!b) return;
  const cl = F8M ? 'manuel' : 'auto';
  if (b.dataset.e === cl) return;
  b.dataset.e = cl; b.className = cl; b.setAttribute('aria-label', F8M ? 'Recadrer la carte' : 'Cadrage automatique');
  b.title = F8M ? 'Tu as bougé la carte : le cadrage automatique est arrêté. Clic : recadrer sur ton locator et les stations des dernières minutes.' : 'La carte se cadre toute seule sur ton locator et les stations des dernières minutes (doucement). Bouge-la ou zoome : elle te laisse la main.';
  b.innerHTML = ftvIco('cadre');
}
// The contact's station on the map: a ring, a line to me and the distance.
function ftvCarteQso(m, x, moi, vus) {
  const X = F8TX, p = X && X.partenaire && X.etape !== 'REPOS' ? vus.get(X.partenaire) : null;
  if (!p || !moi) return;
  const PX = m.px(p.lon + 360 * Math.round((moi.lon - p.lon) / 360)), PY = m.py(p.lat), MX = m.px(moi.lon), MY = m.py(moi.lat);
  const km = ftvKm([moi.lat, moi.lon], [p.lat, p.lon]), t = (performance.now() / 900) % 1, halo = ftvCol('s1', .95), clair = ftvClair();
  x.save(); x.setLineDash([7, 5]); x.lineDashOffset = -t * 12; x.strokeStyle = ftvCol(X.emet ? 'tx' : 'rx'); x.lineWidth = 2.5; x.beginPath(); x.moveTo(MX, MY); x.lineTo(PX, PY); x.stroke(); x.restore();
  x.strokeStyle = ftvCol('warn'); x.lineWidth = 3; x.beginPath(); x.arc(PX, PY, 10 + t * 6, 0, 7); x.stroke(); x.lineWidth = 1;
  x.font = '800 13px system-ui'; x.textAlign = 'left'; x.textBaseline = 'middle'; x.lineWidth = 4; x.strokeStyle = halo; x.strokeText(X.partenaire, PX + 14, PY - 12); x.fillStyle = ftvCol('warn'); x.fillText(X.partenaire, PX + 14, PY - 12); x.lineWidth = 1;
  const tx = (MX + PX) / 2, ty = (MY + PY) / 2, s = km.toLocaleString('fr-FR') + ' km';
  x.font = '700 12px system-ui'; x.textAlign = 'center'; x.textBaseline = 'middle';
  const w = x.measureText(s).width + 12; x.fillStyle = ftvCol('s2', .92); x.fillRect(tx - w / 2, ty - 10, w, 20); x.strokeStyle = ftvCol('rx'); x.strokeRect(tx - w / 2 + .5, ty - 9.5, w - 1, 19);
  x.fillStyle = ftvCol('texte'); x.fillText(s, tx, ty); x.textAlign = 'left';
}
// On the waterfall: the contact's frequency (where it is heard), next to the TX band; the labels sit on a pill of the theme's surface so they read on any colour.
function ftvMarquesCascade(x, X, h) {
  const t = F8TX; if (!t || !t.hz || !t.partenaire || t.etape === 'REPOS') return;
  const e = H.entendus.find(function (l) { return l.de === t.partenaire; }); if (!e) return;
  const r0 = X(e.hz);
  x.save(); x.strokeStyle = ftvCol('rx'); x.lineWidth = 2; x.setLineDash([]); x.beginPath(); x.moveTo(r0, 0); x.lineTo(r0, h); x.stroke();
  const s = 'RX ' + t.partenaire + ' ' + e.hz + ' Hz'; x.font = 'bold 11px system-ui'; const w = x.measureText(s).width + 10, px = Math.min(Math.max(2, r0 + 4), x.canvas.clientWidth - w - 2);
  x.fillStyle = ftvCol('s2', .9); x.fillRect(px, 62, w, 16); x.strokeStyle = ftvCol('rx'); x.lineWidth = 1; x.strokeRect(px + .5, 62.5, w - 1, 15); x.fillStyle = ftvCol('rx'); x.fillText(s, px + 5, 74);
  x.restore();
}
setInterval(ftvRecadreBouton, 500);
// ---- the centre: pictograms on the buttons and titles, the six messages as the pills of the sequence
var FTV_SVG2 = {
  radio: '<path d="M12 11v10M8 21h8"/><circle cx="12" cy="8" r="2"/><path d="M7.5 3.5a6.4 6.4 0 000 9M16.5 3.5a6.4 6.4 0 010 9"/>',
  envoi: '<path d="M21 3L10 14"/><path d="M21 3l-7 18-4-7-7-4z"/>',
  station: '<circle cx="12" cy="8" r="4"/><path d="M4 21a8 8 0 0116 0"/>',
  msgs: '<path d="M4 5h16v11H9l-5 4z"/><path d="M8 9h8M8 12h5"/>',
  freq: '<path d="M2 12c2-8 4-8 6 0s4 8 6 0 4-8 6 0"/>',
  horloge: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  auto: '<path d="M13 2L5 14h6l-1 8 8-12h-6z"/>',
  contact: '<circle cx="7" cy="12" r="3.5"/><circle cx="17" cy="12" r="3.5"/><path d="M10.5 12h3"/>',
  son: '<path d="M4 9v6h4l5 4V5L8 9z"/><path d="M16.5 9a4 4 0 010 6"/>',
  libre: '<path d="M12 4v13M7 12l5 5 5-5M5 21h14"/>',
  ondes: '<path d="M3 12h2l2-5 3 10 3-8 2 3h6"/>',
  cq6: '<path d="M3 10v4h3l7 4V6L6 10H3z"/><path d="M16 9a4 4 0 010 6"/><path d="M18.5 6.5a8 8 0 010 11"/>'
};
for (const k in FTV_SVG2) FTV_SVG[k] = FTV_SVG2[k];
// The elements marked data-ico get their pictogram (the page's static markup).
function ftvIcones(racine) { (racine || document).querySelectorAll('[data-ico]').forEach(function (e) { if (!e.dataset.fait) { e.innerHTML = ftvIco(e.dataset.ico); e.dataset.fait = '1'; } }); }
ftvIcones();
// The six messages in the order of a contact: CQ (Tx6) then Tx1 to Tx5. Pill states: sent/passed (green), the one proposed (framed, red), the one going out (filled red).
var FTV_ORDRE = [[6, 'cq', 'CQ'], [1, 'appel', 'Appel'], [2, 'rapport', 'Report'], [3, 'rrapport', 'R+report'], [4, 'rr73', 'RR73'], [5, 'fin73', '73']];
var ftvPastVu = '';
function ftvPastillesTx(X) {
  const el = g('ftv-pastilles'); if (!el || !X || !X.messages) return;
  const msgs = {}; X.messages.forEach(function (m) { msgs[m.n] = m; });
  const rang = function (n) { for (let i = 0; i < FTV_ORDRE.length; i++) if (FTV_ORDRE[i][0] === n) return i; return 0; };
  const enContact = X.etape && X.etape !== 'REPOS' && !!X.partenaire, rp = rang(X.prochain);
  const cle = JSON.stringify([X.messages.map(function (m) { return m.texte + m.type; }), X.prochain, X.enCours && X.enCours.tx, enContact]);
  if (cle !== ftvPastVu) {
    ftvPastVu = cle;
    el.innerHTML = FTV_ORDRE.map(function (o, i) {
      const m = msgs[o[0]] || { n: o[0], texte: '', type: '' }, cl = ['ftv-pas-tx'];
      if (m.n === X.prochain) cl.push('suivant'); else if (enContact && i < rp && !(o[0] === 6 && X.partenaire)) cl.push('fait');
      if (X.enCours && X.enCours.tx === m.n) cl.push('envoi');
      if (m.type === 'impossible') cl.push('non'); if (!m.texte) cl.push('vide');
      return '<label class="' + cl.join(' ') + '" title="Tx' + m.n + ' · ' + o[2] + (m.texte ? ' : ' + escA(m.texte) : ' : à préparer') + '. Clic : choisir celui-ci (il ne part qu’au clic sur « Envoyer le message choisi »).">' +
        '<input type="radio" name="f8tx-n" ' + (m.n === X.prochain ? 'checked ' : '') + 'onchange="f8txChoisit(' + m.n + ')" aria-label="Tx' + m.n + ' ' + o[2] + '">' + ftvIco(o[1]) + '<b>Tx' + m.n + '</b><small>' + o[2] + '</small></label>';
    }).join('');
    const c = msgs[X.prochain], oc = FTV_ORDRE[rp];
    g('ftv-cur').innerHTML = !c ? '<span class="petit">Rien de proposé : « Appeler CQ », ou répondre à une station.</span>' : '<span>' + (X.enCours && X.enCours.tx === c.n ? 'En cours d’envoi' : 'Proposé') + ' · Tx' + c.n + ' ' + oc[2] + '</span>' + (c.texte ? '<code>' + esc(c.texte) + '</code>' : '<span class="petit">à préparer : choisir une station</span>');
  }
}
// ---- the theme: the canvases read the page's variables (--texte, --rx, …) and redraw when the theme changes
var FTV_TH = { cle: null, v: {}, cv: null };
function ftvCleTheme() { const h = document.documentElement; return (h.dataset.theme || '') + '|' + h.className; }
// A CSS variable as [r, g, b] (normalised through a canvas, so hex, rgb() or a name all come out the same).
function ftvLit(nom) {
  const k = ftvCleTheme();
  if (FTV_TH.cle !== k) FTV_TH = { cle: k, v: {}, cv: null };
  let r = FTV_TH.v[nom];
  if (r) return r;
  const brut = getComputedStyle(document.documentElement).getPropertyValue('--' + nom).trim() || '#888888';
  const cv = FTV_TH.cv || (FTV_TH.cv = document.createElement('canvas').getContext('2d'));
  cv.fillStyle = '#888888'; cv.fillStyle = brut;
  const f = String(cv.fillStyle);
  if (f.charAt(0) === '#' && f.length >= 7) r = [parseInt(f.substr(1, 2), 16), parseInt(f.substr(3, 2), 16), parseInt(f.substr(5, 2), 16)];
  else { const m = f.match(/[0-9.]+/g) || [136, 136, 136]; r = [Math.round(+m[0]), Math.round(+m[1]), Math.round(+m[2])]; }
  return (FTV_TH.v[nom] = r);
}
// The colour of the variable [nom] for a canvas: « rgb(…) », or « rgba(…, a) » with an opacity.
function ftvCol(nom, a) { const c = ftvLit(nom); return a == null ? 'rgb(' + c.join(',') + ')' : 'rgba(' + c.join(',') + ',' + a + ')'; }
// « r,g,b » for a string built by hand (rgba(' + ftvRgb('ok') + ',.4)).
function ftvRgb(nom) { return ftvLit(nom).join(','); }
// A colour from f8Marques & co: 'var(--ok)' gives the theme's, anything else is left as it is.
function ftvCss(c, a) { const m = /^var\(--([a-z0-9-]+)\)$/.exec(String(c)); return m ? ftvCol(m[1], a) : c; }
function ftvClair() { const c = ftvLit('s1'); return (0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2]) / 255 > 0.5; }
// The waterfall's colour table for the theme (built once per theme).
var FTV_PAL = { cle: null, t: null };
function ftvPaletteCascade() {
  const k = ftvCleTheme() + (ftvClair() ? 'c' : 's');
  if (FTV_PAL.cle !== k) FTV_PAL = { cle: k, t: ftvTable(ftvClair() ? FTV_STOPS_CLAIR : FTV_STOPS_SOMBRE) };
  return FTV_PAL.t;
}
// A change of theme (the setting, the rail's button, « auto » following the system): the canvases are painted again at once.
function ftvTheme() {
  FTV_TH = { cle: null, v: {}, cv: null }; FTV_PAL = { cle: null, t: null };
  try { if (typeof ft8Vu !== 'undefined') ft8Vu = ''; if (typeof H !== 'undefined' && H && !g('v-ft8').hidden) { dessineCascade(); dessineRadar(); if (f8Carte) dessineCarte8(); dessineAnneau(); } } catch (x) { console.error(x); }
}
try { new MutationObserver(ftvTheme).observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme', 'class'] }); } catch (x) { /* nothing */ }
// ---- the second call on the same pass: a question first, the call only from « Appeler quand même »
var FTV_DBL = null;
function ftvListePassage() { return (typeof H !== 'undefined' && H && H.dejaPassage) || []; }
// Whether [indicatif] was already worked or called on this pass (the entry), from what the server sent with the decodes.
function ftvDeja(indicatif) { return ftvDejaPassage(indicatif, ftvListePassage(), H && H.passageDepuis); }
// Called by f8txDemarre for every call to a station: true when the question is shown instead (nothing is sent).
function ftvGardeDoublon(q) {
  let c = ftvCibleAppel(q);
  if (!c && /(^|&)suivant=1(&|$)/.test(String(q))) {
    // « Passer au suivant »: the engine takes the best of those calling; the first of the list is the one to check.
    const part = F8TX && F8TX.partenaire ? ftvBase(F8TX.partenaire) : '';
    const l = (typeof f8qPile !== 'undefined' ? f8qPile : []).find(function (a) { return ftvBase(a.indicatif) !== part; });
    c = l ? l.indicatif : '';
  }
  if (!c) return false;
  const e = ftvDeja(c); if (!e) return false;
  ftvDblOuvre(c, e, q); return true;
}
function ftvDblOuvre(indicatif, e, q) {
  const ov = g('ftv-dbl'); if (!ov) return;
  indicatif = String(indicatif).toUpperCase();
  FTV_DBL = { q: q, c: indicatif };
  const fen = H && (H.passageType === 'heure' || H.passageType === 'jour') ? H.passageType : H && H.passageType === 'fenetre', d = new Date(e.t), hmTxt = String(d.getUTCHours()).padStart(2, '0') + ':' + String(d.getUTCMinutes()).padStart(2, '0') + ' UTC';
  g('ftv-dbl-ico').innerHTML = ftvIco('doublon');
  txt('ftv-dbl-ind', indicatif);
  txt('ftv-dbl-sous', fen === 'jour' ? 'Terrestre : le même jour UTC, sur la même bande' : fen === 'heure' ? 'Mode direct (sans satellite) : la dernière heure' : fen ? 'Hors passage : les 30 dernières minutes' : 'Même passage satellite');
  g('ftv-dbl-msg').textContent = ftvTexteDoublon(indicatif, e, hmTxt, fen);
  g('ftv-dbl-non').innerHTML = ftvIco('annule') + 'Annuler';
  g('ftv-dbl-oui').innerHTML = ftvIco('appel') + 'Appeler quand même';
  ov.hidden = false; g('ftv-dbl-non').focus();
}
function ftvDblFerme() { FTV_DBL = null; const ov = g('ftv-dbl'); if (ov) ov.hidden = true; }
// Only this button calls, and it is the operator's click: the same request as the ordinary one, the question skipped.
function ftvDblAppelle() { const d = FTV_DBL; ftvDblFerme(); if (d) f8txDemarre(d.q, true); }
document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && FTV_DBL) { e.stopPropagation(); ftvDblFerme(); } }, true);
"""
}
