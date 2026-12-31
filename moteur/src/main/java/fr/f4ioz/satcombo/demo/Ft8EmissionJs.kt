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
 * SatMe-PC's FT8/FT4 transmit panel (the FT8/FT4 tab of the cockpit's
 * « Modes »), served with [PagePc] and inserted in it: the six messages
 * (Tx1–Tx6, editable), « Appeler CQ », enable and halt, the TX frequency
 * (its marker on the waterfall, Maj+clic to move it), the slot parity, the
 * automatic sequence, the attendance watchdog's countdown, where the signal
 * goes on the satellite, the finished contact to note; and a band on every
 * view while transmitting is armed, its « Arrêter » always there (Échap too).
 *
 * The server decides everything (`api/ft8/tx`); this only shows and asks.
 * Plain constants: no Kotlin template, no JS template literal, each well
 * under 64 KB.
 */
object Ft8EmissionJs {

    const val CSS = """
  .f8tx { margin:0; }
  .f8tx[hidden] { display:none; }
  .f8tx-tete { display:flex; flex-wrap:wrap; gap:4px 8px; align-items:center; margin:0; }
  .f8tx-tete b { font-size:14px; }
  .f8tx-boutons { display:flex; flex-wrap:wrap; gap:4px; padding:4px 0; background:var(--s2); }
  .f8tx-boutons button { padding:3px 7px; font-size:12px; white-space:nowrap; }
  /* On a computer the card scrolls in its column when short of room: its buttons (« Arrêter » first of all) stay in sight. */
  @media (min-width:1101px) and (min-height:600px) { .f8tx-boutons { position:sticky; top:-8px; z-index:2; } }
  .f8tx-statut { font-weight:700; color:var(--clair); }
  .f8tx-msgs { margin-top:4px; }
  .f8tx-ligne { display:flex; gap:4px; align-items:center; margin:1px 0; }
  .f8tx-ligne label { min-width:42px; font-weight:700; cursor:pointer; white-space:nowrap; font-size:var(--fs-s); }
  .f8tx-ligne label input { margin:0 2px 0 0; }
  .f8tx-ligne input[type=text] { flex:1; min-width:0; padding:2px 6px; font-family:ui-monospace,Consolas,monospace; font-size:13px; text-transform:uppercase; }
  .f8tx-ligne.suivant input[type=text] { border-color:var(--tx); box-shadow:0 0 0 2px color-mix(in srgb, var(--tx) 25%, transparent); }
  .f8tx-ligne.envoi input[type=text] { background:color-mix(in srgb, var(--tx) 18%, transparent); }
  .f8tx-type { font-size:var(--fs-xs); color:var(--gris); width:58px; flex:none; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .f8tx-type.non { color:var(--rose); }
  .f8tx .ligne { margin:4px 0 0; gap:3px 6px; }
  .f8tx .ligne select { flex:none; padding:2px 4px; }
  /* One single status line: what the transmit side is doing, then the clock, the place, the mode; the progress of a sending is its thin underline. */
  .f8tx-etat { position:relative; margin-top:4px; padding-bottom:4px; line-height:1.35; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .f8tx-etat .f8tx-barre { position:absolute; left:0; right:0; bottom:0; height:3px; margin:0; border-radius:0; }
  .f8tx-etat span:empty { display:none; }
  .f8tx-etat span:not(:empty) ~ span:not(:empty)::before { content:'· '; }
  .f8tx-plus { margin-top:4px; }
  .f8tx-plus > summary { cursor:pointer; font-size:var(--fs-s); color:var(--texte-2); }
  .f8tx-qso { margin-top:4px; padding:3px 8px; border-radius:var(--r1); background:var(--s3); font-size:var(--fs-s); display:-webkit-box; -webkit-line-clamp:2; -webkit-box-orient:vertical; overflow:hidden; }
  .f8tx-qso b { color:var(--clair); }
  .f8tx-barre { height:4px; border-radius:2px; background:var(--s3); overflow:hidden; margin-top:4px; }
  .f8tx-barre i { display:block; height:100%; background:var(--tx); width:0; }
  .f8tx-noter { margin-top:6px; padding:6px 8px; border:1px solid var(--vert); border-radius:var(--r2); }
  .f8tx-noter input { max-width:100px; }
  .f8tx-moi { margin-top:4px; padding:3px 6px; border:1px solid var(--rose); border-radius:var(--r2); }
  .f8tx-moi .l { display:flex; gap:6px; align-items:center; margin:1px 0; }
  .f8tx-moi .l b { color:var(--rose); }
  .f8tx-moi .l span.t { flex:1; min-width:0; font-family:ui-monospace,Consolas,monospace; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .f8tx.simple .f8tx-detail { display:none; }
  .f8tx-los.alerte { color:var(--rose); font-weight:700; }
  /* The two folded blocks of the Messages tab. */
  .f8tx-repli > summary { cursor:pointer; list-style:none; margin:0; }
  .f8tx-repli > summary::-webkit-details-marker { display:none; }
  .f8tx-repli > summary::after { content:'▸'; margin-left:auto; font-size:11px; color:var(--gris); }
  .f8tx-repli[open] > summary::after { content:'▾'; }
  .f8tx-repli[open] > summary { margin-bottom:3px; }
  .f8tx-noter { flex:none; }
  .f8tx-auto.ouvert { border-left:3px solid var(--tx); padding-left:6px; }
  .f8tx-cal-ok { color:var(--vert); } .f8tx-cal-amb { color:var(--ambre, #FFB454); } .f8tx-cal-rouge { color:var(--rose); } .f8tx-calage { margin:0 0 6px; }
  .f8tx-deverr { display:block; font-weight:700; margin:4px 0; }
  .f8tx-auto input[type=number] { max-width:52px; }
  .f8tx-pastille.auto { background:var(--tx); color:#fff; }
  /* Compact card (desktop): smaller type, tighter margins. */
  @media (min-width:1101px) and (min-height:600px) {
    .f8tx { font-size:11.5px; }
    .f8tx-boutons button { padding:2px 6px; font-size:11px; }
    .f8tx-ligne { margin:0; } .f8tx-ligne input[type=text] { font-size:12px; padding:1px 5px; }
    .f8tx .ligne { margin:2px 0 0; }
    .f8tx-qso { margin-top:2px; padding:2px 6px; font-size:11px; }
    .f8q { margin:3px 0; padding:3px 6px; } .f8q-tete b { font-size:16px; letter-spacing:0; }
    .f8q-frise { margin:3px 0 2px; } .f8q-frise li { font-size:10px; padding:1px 1px; }
    .f8q-pile { margin:3px 0; padding:3px 6px; } .f8q-pile table { font-size:11px; } .f8q-pile td { padding:1px 3px; }
    .f8tx-onglets { margin-top:3px; } .f8tx-onglets button { padding:2px 7px; font-size:11px; }
    .f8tx-etat { margin-top:2px; padding-bottom:3px; }
  }
  /* The decoded list: my lines, the partner's, and the conversations view. */
  .f8-table tr.f8-moi td { background:color-mix(in srgb, var(--danger) 12%, transparent); }
  .f8-table tr.f8-part td { background:color-mix(in srgb, var(--rx) 13%, transparent); }
  /* Our own message (terrestrial: no return to decode), as WSJT-X shows it: a coloured line, « TX » for SNR and DT. Not clickable. */
  .f8-table tr.f8-tx td { background:color-mix(in srgb, var(--tx) 16%, transparent); color:var(--texte); font-weight:600; }
  .f8-table tr.f8-tx td:first-child { box-shadow:inset 3px 0 0 var(--tx); }
  .f8-table tr.f8-tx .f8-tx-moi { color:var(--tx); font-weight:800; }
  .f8-cv { margin:0 0 4px; padding:2px 6px; border:1px solid var(--bord); border-radius:var(--r2); }
  .f8-cv.f8-moi { background:color-mix(in srgb, var(--danger) 12%, transparent); border-color:var(--danger); }
  .f8-cv-t { margin-bottom:1px; } .f8-cv-l { line-height:1.25; font-size:11px; }
  /* The command bar: always in sight at the foot of the FT4/FT8 tab (CQ, STOP, the switch, the state), never behind the page's scroll. */
  .f8cb { position:sticky; bottom:0; z-index:25; flex:none; display:flex; flex-wrap:wrap; gap:4px 8px; align-items:center; padding:4px 8px; margin:0 -4px;
    background:color-mix(in srgb, var(--s2) 93%, transparent); backdrop-filter:blur(4px); border-top:2px solid var(--tx); }
  .f8cb[hidden] { display:none; }
  .f8cb button { padding:4px 10px; font-size:13px; font-weight:700; white-space:nowrap; }
  .f8cb .f8cb-etat { font-size:12px; font-weight:700; }
  .f8cb .f8cb-msg { flex:1 1 160px; min-width:0; font-family:ui-monospace,Consolas,monospace; font-size:12px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .f8cb label { font-size:12px; font-weight:700; white-space:nowrap; }
  /* « AUTO EN PAUSE »: the box stays ticked while nothing goes by itself; said in large next to it, with the way back. */
  .f8-pause { display:inline-flex; flex-wrap:wrap; align-items:center; gap:4px 8px; padding:3px 8px; border-radius:var(--r2); border:2px solid var(--ambre, #FFB454);
    background:color-mix(in srgb, var(--ambre, #FFB454) 18%, transparent); color:var(--texte, inherit); }
  .f8-pause[hidden] { display:none; }
  .f8-pause b { font-size:15px; letter-spacing:.03em; color:var(--ambre, #FFB454); white-space:nowrap; }
  .f8-pause .petit { min-width:0; overflow:hidden; text-overflow:ellipsis; }
  .f8-pause button { font-weight:800; white-space:nowrap; }
  .f8tx-auto .f8-pause { display:flex; margin:4px 0; }
  .f8tx-auto .f8-pause b { font-size:18px; }
  .f8tx-bandeau { position:fixed; left:50%; bottom:14px; transform:translateX(-50%); z-index:60; display:flex; gap:10px; align-items:center;
    background:var(--tx); color:#fff; padding:8px 14px; border-radius:22px; box-shadow:0 4px 18px rgba(0,0,0,.45); font-weight:700; max-width:calc(100vw - 32px); }
  .f8tx-bandeau[hidden] { display:none; }
  .f8tx-bandeau .petit { color:#fff; opacity:.9; font-weight:500; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .f8tx-bandeau button { background:#fff; color:var(--tx); border:none; font-weight:800; white-space:nowrap; }
  .f8tx-bandeau #f8tx-b-t { white-space:nowrap; }
  @media (max-width: 600px) { .f8tx-bandeau { top:58px; bottom:auto; left:16px; right:16px; transform:none; padding:6px 10px; justify-content:space-between; }
    .f8tx-bandeau .petit { display:none; } }
  .f8tx-pastille.tx { background:var(--tx); color:#fff; }
  /* Tabs under the always-visible part (the buttons with « Arrêter », the state, the contact to note): Messages · Automatique · Réglages son. */
  .f8tx-onglets { display:flex; flex-wrap:nowrap; overflow:hidden; gap:2px; margin-top:6px; border-bottom:1px solid var(--bord); }
  .f8tx-onglets button { flex:none; padding:3px 9px; font-size:12px; background:transparent; border:1px solid transparent; border-bottom:none;
    border-radius:var(--r2) var(--r2) 0 0; color:var(--texte-2); cursor:pointer; margin-bottom:-1px; }
  .f8tx-onglets button[aria-selected="true"] { background:var(--s2); border-color:var(--bord); color:var(--clair); font-weight:700; }
  /* Unlocked: the tab itself is red, opened or not. */
  .f8tx-onglets button.actif-tx { background:var(--tx); border-color:var(--tx); color:#fff; font-weight:800; }
  .f8tx-onglets .ftv-bi { display:none; }
  .f8tx-pan[hidden] { display:none; }
  .f8tx-pan > summary { display:none; }
  .f8 .f8tx[hidden] { display:none; }
  .f8tx-pastille.arme { background:color-mix(in srgb, var(--warn) 22%, transparent); color:var(--ambre); }
  .f8-rep { margin-left:4px; }
  /* The contact under way (f8q-): who, where it stands in the sequence, what goes next and when; and the pile-up under it. */
  .f8q { margin:6px 0; padding:6px 8px; border:1px solid var(--bord); border-left:4px solid var(--cyan); border-radius:var(--r3); background:var(--creux); }
  .f8q[hidden], .f8q-pile[hidden] { display:none; }
  .f8q-qrz[hidden] { display:none; } .f8q-qrz { margin:2px 0; } .f8q-qrz summary { cursor:pointer; }
  .f8q-qrz-c { display:flex; gap:8px; align-items:flex-start; } .f8q-qrz-c img { height:100px; max-width:140px; object-fit:cover; border-radius:var(--r2); } .f8q-qrz-c img[hidden] { display:none; }
  .f8q-qrz-c div { min-width:0; overflow-wrap:anywhere; max-height:100px; overflow:auto; }
  .f8q-tete { display:flex; flex-wrap:wrap; gap:4px 10px; align-items:baseline; }
  .f8q-tete b { font-size:20px; letter-spacing:1px; }
  .f8q-tete .pastille.tx { background:var(--tx); color:#fff; font-weight:800; }
  .f8q-tete .pastille.sim { background:color-mix(in srgb, var(--ambre) 22%, transparent); color:var(--ambre); }
  .f8q-frise { display:flex; gap:3px; list-style:none; margin:6px 0 4px; padding:0; }
  .f8q-frise li { flex:1; text-align:center; font-size:11px; padding:3px 2px; border-radius:var(--r2); background:var(--s2); color:var(--gris); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .f8q-frise li.fait { color:var(--vert); background:color-mix(in srgb, var(--ok) 14%, transparent); }
  .f8q-frise li.ici { background:var(--cyan); color:#06202a; font-weight:800; box-shadow:0 0 0 2px color-mix(in srgb, var(--cyan) 40%, transparent); }
  .f8q-frise li.ici.tx { background:var(--tx); color:#fff; }
  .f8q-suite code { font-size:13px; background:var(--s2); padding:1px 6px; border-radius:var(--r2); }
  .f8q-btns { gap:6px; margin-top:6px; flex-wrap:wrap; }
  /* « Bilan du passage » (f8bil-): a dialog, its lists scrolling in their own frames. */
  .f8bil { width:min(760px, calc(100vw - 16px)); max-width:none; max-height:min(760px, calc(100vh - 16px)); padding:0; border:2px solid var(--bord); border-radius:var(--r3);
    background:var(--s1); color:var(--texte, inherit); overflow:hidden; }
  .f8bil[open] { display:flex; flex-direction:column; }
  .f8bil::backdrop { background:rgba(5,10,16,.6); }
  .f8bil-tete { display:flex; flex-wrap:wrap; gap:6px 10px; align-items:center; padding:8px 12px; border-bottom:1px solid var(--bord); background:var(--s2); }
  .f8bil-tete b { font-size:16px; } .f8bil-tete button { margin-left:auto; }
  .f8bil-corps { flex:1; min-height:0; overflow:auto; padding:8px 12px 12px; display:grid; grid-template-columns:minmax(0,1fr) minmax(0,1fr); gap:8px 14px; font-size:12px; }
  .f8bil-corps > .large { grid-column:1 / -1; }
  .f8bil-corps h4 { margin:4px 0; font-size:13px; }
  .f8bil-causes { margin:0; padding-left:18px; } .f8bil-causes li { margin:3px 0; font-weight:700; }
  .f8bil-causes li.ko { color:var(--ambre); } .f8bil-causes li.ok { color:var(--vert); }
  .f8bil-taux { position:relative; height:8px; border-radius:4px; background:var(--s3); overflow:hidden; margin:4px 0; } .f8bil-taux i { position:absolute; left:0; top:0; bottom:0; background:var(--vert); }
  .f8bil-liste { max-height:220px; overflow:auto; border:1px solid var(--bord); border-radius:var(--r2); }
  .f8bil-liste table { width:100%; border-collapse:collapse; } .f8bil-liste td, .f8bil-liste th { padding:2px 6px; text-align:left; border-top:1px solid var(--bord); white-space:nowrap; }
  .f8bil-liste th { color:var(--gris); font-weight:600; border-top:none; position:sticky; top:0; background:var(--s1); }
  @media (max-width:700px) { .f8bil-corps { grid-template-columns:1fr; } }
  /* « Reprendre le QSO »: a contact left before its end, at the top of the Contact tab. */
  .f8tx-reprise { display:flex; align-items:center; gap:6px; flex-wrap:wrap; margin:0 0 6px; padding:6px 8px; border:2px solid var(--ambre); border-radius:var(--r3); background:color-mix(in srgb, var(--ambre) 12%, transparent); }
  .f8tx-reprise[hidden] { display:none; }
  .f8tx-attente { border-color:var(--cyan); background:color-mix(in srgb, var(--cyan) 12%, transparent); }
  .f8tx-journal { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; color:var(--gris); }
  .f8tx-journal-l { max-height:4.6em; overflow:auto; border-top:1px solid var(--bord); margin-top:4px; padding-top:2px; }
  .f8tx-reprise button.primaire { font-weight:800; }
  .f8q-pile { margin:6px 0; padding:6px 8px; border:1px solid var(--bord); border-radius:var(--r3); }
  .f8q-pile table { width:100%; border-collapse:collapse; font-size:12px; }
  .f8q-pile th { text-align:left; color:var(--gris); font-weight:600; padding:1px 4px; }
  .f8q-pile td { padding:2px 4px; border-top:1px solid var(--bord); white-space:nowrap; }
  .f8q-pile tr.premier td { background:color-mix(in srgb, var(--cyan) 12%, transparent); }
  .f8q-pile tr.deja td { opacity:.55; }
  .f8q-pile tr.choisi td { background:color-mix(in srgb, var(--danger) 20%, transparent); }
  .f8q-pile .reste { font-weight:800; font-size:13px; border-radius:6px; text-align:center; } .f8q-pile .reste.rouge { background:color-mix(in srgb, var(--rose) 24%, transparent); } .f8q-pile .reste.ambre { background:color-mix(in srgb, var(--ambre) 24%, transparent); } .f8q-pile .reste.vert { background:color-mix(in srgb, var(--vert) 20%, transparent); }
  .f8q-pile .reste.rouge { color:var(--rose); font-weight:700; } .f8q-pile .reste.ambre { color:var(--ambre); font-weight:700; } .f8q-pile .reste.vert { color:var(--vert); }
  .f8q-tag { font-size:10px; padding:0 5px; border-radius:8px; border:1px solid currentColor; margin-left:3px; }
  .f8q-tag.nouveau { color:var(--vert); } .f8q-tag.carre { color:var(--cyan); } .f8q-tag.deja { color:var(--gris); }
  .f8q-crit { display:flex; flex-wrap:wrap; gap:2px 12px; margin:4px 0; }
  /* The sound sent (f8niv-): SatMe's level (RMS fill, peak mark), the rig's ALC and Po; zones from the theme's colours (light and dark). */
  .f8tx, .f8son { --niv-fond:var(--s3); --niv-faible:var(--gris); --niv-bon:var(--vert); --niv-fort:var(--ambre); --niv-trop:var(--rose); --niv-trait:var(--texte, currentColor); }
  .f8niv { display:inline-flex; gap:3px; align-items:center; vertical-align:middle; }
  .f8niv[hidden] { display:none; }
  .f8niv em { font-style:normal; font-size:10px; color:var(--gris); }
  .f8niv b { position:relative; display:inline-block; width:56px; height:7px; border-radius:2px; background:var(--niv-fond); overflow:hidden; }
  .f8niv b.court { width:26px; }
  .f8niv b i, .f8niv-grand .barre i { position:absolute; left:0; top:0; bottom:0; width:0; background:var(--niv-faible); }
  .f8niv b u, .f8niv-grand .barre u { position:absolute; top:0; bottom:0; width:2px; margin-left:-1px; background:var(--niv-trait); left:0; }
  .f8niv .z-bon, .f8niv-grand .z-bon { background:var(--niv-bon); } .f8niv .z-fort, .f8niv-grand .z-fort { background:var(--niv-fort); }
  .f8niv .z-trop, .f8niv-grand .z-trop { background:var(--niv-trop); } .f8niv .z-faible, .f8niv-grand .z-faible { background:var(--niv-faible); }
  .f8niv-grand { display:grid; grid-template-columns:auto 1fr auto; gap:4px 8px; align-items:center; font-size:12px; }
  .f8niv-grand .barre { position:relative; height:12px; border-radius:3px; background:var(--niv-fond); overflow:hidden; }
  .f8niv-grand .barre.zones::after { content:''; position:absolute; top:0; bottom:0; left:90%; width:1px; background:var(--niv-trop); opacity:.7; }
  .f8niv-grand .v { font-family:ui-monospace,Consolas,monospace; font-size:11px; white-space:nowrap; }
  .f8niv-grand .nl { color:var(--gris); font-style:italic; }
  #f8son-ouvre.alerte { color:var(--rose); font-weight:800; }
  /* « Réglage du son d'émission »: a big dialog, its two halves scrolling in their own frames; one column on a phone. */
  .f8son { width:min(1120px, calc(100vw - 16px)); max-width:none; max-height:min(860px, calc(100vh - 16px)); padding:0; border:2px solid var(--bord); border-radius:var(--r3);
    background:var(--s1); color:var(--texte, inherit); overflow:hidden; }
  .f8son[open] { display:flex; flex-direction:column; }
  .f8son::backdrop { background:rgba(5,10,16,.6); }
  .f8son-tete { display:flex; flex-wrap:wrap; gap:6px 10px; align-items:center; padding:8px 12px; border-bottom:1px solid var(--bord); background:var(--s2); }
  .f8son-tete b { font-size:16px; }
  .f8son-tete .f8son-stop { margin-left:auto; font-size:15px; font-weight:800; padding:6px 18px; background:var(--niv-trop); color:#fff; border:none; }
  .f8son-corps { flex:1; min-height:0; display:grid; grid-template-columns:minmax(0,1fr) minmax(0,1fr); gap:10px; padding:10px 12px; }
  .f8son-corps > section { min-height:0; overflow:auto; }
  .f8son-val { display:grid; grid-template-columns:auto 1fr; gap:2px 10px; margin:10px 0; font-size:12px; }
  .f8son-val dt { color:var(--gris); } .f8son-val dd { margin:0; }
  .f8son-btns { flex-wrap:wrap; gap:6px; margin:6px 0; }
  .f8son-liste { list-style:none; margin:6px 0; padding:0; font-size:12px; }
  .f8son-liste li { display:grid; grid-template-columns:22px minmax(0,1fr); gap:2px 6px; padding:3px 0; border-top:1px solid var(--bord); }
  .f8son-liste li .m { font-weight:800; text-align:center; }
  .f8son-liste li.ok .m { color:var(--niv-bon); } .f8son-liste li.ko .m { color:var(--niv-trop); } .f8son-liste li.non_lu .m, .f8son-liste li.sans_objet .m { color:var(--gris); }
  .f8son-liste li.ko { background:color-mix(in srgb, var(--niv-trop) 10%, transparent); }
  .f8son-liste li.premier { box-shadow:inset 3px 0 0 var(--niv-trop); }
  .f8son-liste button { margin-top:2px; font-size:11px; padding:2px 8px; }
  .f8son-journal { margin:4px 0 0; padding-left:18px; font-size:11px; max-height:180px; overflow:auto; }
  #f8son-resume { font-weight:700; padding:4px 6px; border-radius:var(--r2); }
  #f8son-resume.ko { color:var(--niv-trop); background:color-mix(in srgb, var(--niv-trop) 10%, transparent); } #f8son-resume.ok { color:var(--niv-bon); }
  @media (max-width:800px) { .f8son-corps { grid-template-columns:1fr; overflow:auto; } .f8son-corps > section { overflow:visible; } }
"""

    /** The band shown on every view while FT8/FT4 transmitting is armed. */
    const val BARRE = """
<div class="f8cb" id="f8cb" hidden role="toolbar" aria-label="Commande d'émission FT4/FT8">
  <button class="primaire" onclick="f8txCq()" title="Appeler CQ : un appel, au prochain créneau">📣 CQ</button>
  <button class="arret" onclick="f8txArret()" title="Couper l'émission maintenant, PTT relâché (Échap)">■ STOP</button>
  <label title="Un clic sur une station et tout se déroule ; un appel reçu est répondu seul"><input type="checkbox" id="f8cb-dev" onchange="f8txAuto(this.checked)"> Dérouler automatiquement</label>
  <span class="f8-pause" id="f8cb-pause" role="status" hidden><b>⏸ AUTO EN PAUSE</b><span class="petit" id="f8cb-pause-r"></span><button onclick="f8txAutoReprend()" title="L'émission automatique repart : réponse aux appels, enchaînement du contact en cours (compteur de messages remis à zéro)">▶ Reprendre l'auto</button></span>
  <span class="pastille f8cb-etat" id="f8cb-etat">réception</span>
  <span class="f8cb-msg" id="f8cb-msg"></span>
</div>"""

    const val BANDEAU = """
<div id="f8tx-bandeau" class="f8tx-bandeau" hidden role="status" aria-live="polite">
  <span id="f8tx-b-t">FT8 · message en attente de son créneau</span><span class="petit" id="f8tx-b-d"></span>
  <button onclick="f8txArret()" title="Arrêter l'émission FT8/FT4 (Échap)">■ Arrêter l'émission</button>
</div>"""

    val HTML = """
<div class="carte f8tx" id="f8tx" hidden>
  <div class="paire f8tx-tete"><span class="ftv-bi gros" data-ico="radio"></span><b>Émission FT8/FT4</b><span class="pw-aff"></span><span class="pastille f8tx-pastille" id="f8tx-pastille">réception seule</span>
    <button class="discret" id="f8son-ouvre" onclick="f8sonOuvre()" title="Réglage du son d'émission : le niveau envoyé, l'ALC et la puissance du poste, et « Pourquoi pas de modulation ? »" style="margin-left:auto">🎚 Son</button>
    <button class="discret" id="f8bil-ouvre" onclick="f8bilOuvre()" title="Bilan du passage : stations entendues, QSO faits ou laissés en route, mes émissions revenues en écho et la cause probable (lecture seule)">📋 Bilan du passage</button>
    <button class="discret" id="f8tx-simple" onclick="f8txBasculeSimple()" title="Simple : l'état, « on m'appelle », les boutons. Complet : les six messages, la fréquence et les réglages."></button></div>
  <section class="ftv-bloc ftv-b-action" aria-label="Émettre">
  <div class="f8tx-boutons">
    <button class="primaire ftv-gb" id="f8tx-cq" onclick="f8txCq()" title="Un appel général, dans le prochain créneau choisi (pair ou impair). Un clic, un message : il n'est renvoyé que si l'émission automatique et « Répéter mon CQ » sont cochées."><span class="ftv-bi" data-ico="cq"></span><span>Appeler CQ</span></button>
    <button class="ftv-gb" id="f8tx-actif" onclick="f8txActive()" title="Envoyer une seule fois le message choisi (Tx1–Tx6), au prochain créneau. Ensuite l'émission se désarme : un clic, un message."><span class="ftv-bi" data-ico="envoi"></span><span id="f8tx-actif-t">Envoyer le message choisi</span></button>
    <button class="arret ftv-gb" id="f8tx-stop" onclick="f8txArret()" title="Couper l'émission maintenant, PTT relâché (Échap marche partout)"><span class="ftv-bi" data-ico="stop"></span><span>Arrêter l'émission</span></button>
  </div>
  </section>
  ${PuissancePosteJs.reglage("pft")}
  <div class="petit f8tx-etat" role="status"><span class="f8tx-statut" id="f8tx-statut"></span> <span class="f8niv" id="f8niv" hidden title="Le son envoyé par SatMe (crête et moyenne), l'ALC et la puissance Po lues sur le poste"><em>son</em><b><i id="f8niv-s"></i><u id="f8niv-sc"></u></b><em>ALC</em><b class="court"><i id="f8niv-a"></i></b><em>Po</em><b class="court"><i id="f8niv-p"></i></b></span> <span class="ftv-bi" data-ico="horloge"></span><span id="f8tx-horloge"></span> <span id="f8tx-ou"></span> <span id="f8tx-mode"></span> <span id="f8tx-echo"></span> <span id="f8tx-los" class="f8tx-los"></span> <span id="f8tx-son"></span><div class="f8tx-barre" id="f8tx-barre" hidden><i id="f8tx-progres"></i></div></div>
  <div class="f8tx-noter" id="f8tx-noter" hidden>
    <div><b>QSO terminé</b> <span class="petit" id="f8tx-n-titre"></span></div>
    <div class="ligne" style="flex-wrap:wrap">
      <input id="f8tx-nc" placeholder="INDICATIF" style="text-transform:uppercase" aria-label="Indicatif">
      <input id="f8tx-nl" placeholder="Locator" style="text-transform:uppercase" aria-label="Locator">
      <span class="petit">envoyé</span><input id="f8tx-nrs" style="max-width:60px" aria-label="Rapport envoyé">
      <span class="petit">reçu</span><input id="f8tx-nrr" style="max-width:60px" aria-label="Rapport reçu">
      <input id="f8tx-nn" placeholder="Note" style="max-width:200px" aria-label="Note">
      <button class="primaire" onclick="f8txNote()">✓ Noter le QSO</button>
      <button onclick="f8txPost('oublie=1')">Ignorer</button>
      <span class="petit" id="f8tx-n-etat"></span>
    </div>
  </div>
  <div class="f8tx-reprise f8tx-attente" id="f8tx-attente" hidden role="status"><span class="petit" id="f8tx-attente-t" style="flex:1;min-width:0"></span>
    <button onclick="f8txPost('attente=0')" title="Ne plus attendre cette station : rien ne sera envoyé">Annuler</button></div>
  <div class="petit f8tx-journal" id="f8tx-journal" hidden></div>
  <div class="f8tx-onglets" role="tablist" aria-label="Émission FT8/FT4">
    <button type="button" role="tab" id="f8tx-o-contact" aria-selected="false" aria-controls="f8tx-p-contact" onclick="f8txOnglet('contact')" title="Le contact en cours, l'étape où il en est, et la file de ceux qui m'appellent. S'ouvre tout seul quand un contact commence ou qu'on m'appelle."><span class="ftv-bi" data-ico="contact"></span><span id="f8tx-o-contact-t">Contact</span></button>
    <button type="button" role="tab" id="f8tx-o-msg" class="f8tx-detail" aria-selected="true" aria-controls="f8tx-p-msg" onclick="f8txOnglet('msg')" title="Les six messages, la fréquence d'émission, le créneau"><span class="ftv-bi" data-ico="msgs"></span>Messages</button>
    <button type="button" role="tab" id="f8tx-o-auto" aria-selected="false" aria-controls="f8tx-auto" onclick="f8txOnglet('auto')" title="L'émission automatique : la case « Émission automatique » et ses options. L'onglet devient rouge dès qu'elle est en marche."><span class="ftv-bi" data-ico="auto"></span><span id="f8tx-o-auto-t">Auto</span></button>
    <button type="button" role="tab" id="f8tx-o-son" class="f8tx-detail" aria-selected="false" aria-controls="f8tx-reglages" onclick="f8txOnglet('son')" title="Le niveau audio envoyé au poste, le mode données, la saisie du contact"><span class="ftv-bi" data-ico="son"></span>Son</button>
  </div>
  <div class="f8tx-corps">
  <div class="f8tx-pan" id="f8tx-p-contact" role="tabpanel" aria-labelledby="f8tx-o-contact" hidden>
  <div class="f8tx-reprise" id="f8tx-reprise" hidden role="alert"><span class="petit" id="f8tx-reprise-t"></span>
    <button class="primaire" id="f8tx-reprise-b" onclick="f8txReprend()" title="Répondre à sa dernière ligne vers moi : exactement comme un double-clic sur elle (un message, au prochain créneau)"></button>
    <button class="discret" onclick="f8txRepriseFerme()" title="Ne plus proposer de reprendre ce contact" aria-label="Ne plus proposer">×</button></div>
  <div class="f8tx-qso" id="f8tx-qso">Double-clic sur une ligne décodée (ou ↩) pour répondre.</div>
  <div class="f8q" id="f8q-carte" hidden role="status" aria-live="polite">
    <div class="f8q-tete"><b id="f8q-ind"></b><span id="f8q-drap"></span><span class="petit" id="f8q-info"></span><span class="pastille" id="f8q-tx"></span></div>
    <ol class="f8q-frise" id="f8q-frise" aria-label="Où en est le contact"><li data-e="0">CQ</li><li data-e="1">Appel</li><li data-e="2">Report</li><li data-e="3">R-report</li><li data-e="4">RR73 / 73</li><li data-e="5">Noté</li></ol>
    <div class="f8q-suite"><span class="petit">Prochain message :</span> <code id="f8q-msg"></code> <span class="petit" id="f8q-dans"></span><div class="f8tx-barre" id="f8q-barre-b"><i id="f8q-barre"></i></div></div>
    <div class="petit" id="f8q-etat"></div>
    <div class="petit" id="f8q-calage" title="Où part mon signal, d'après mon propre message entendu en retour (Réglages son pour régler)"></div>
    <div class="petit" id="f8q-notes" title="Les contacts écrits au carnet depuis moins de 12 h : ces stations ne figurent plus dans les listes de stations à appeler"></div>
    <div class="ligne f8q-btns"><button class="arret" onclick="f8qAbandon()" title="Laisser tomber ce contact : plus rien n'est armé ni envoyé, la station est oubliée">Abandonner</button><button onclick="f8qSuivant()" title="Laisser tomber ce contact et répondre au meilleur de ceux qui appellent encore (un seul message, comme un clic)">Passer au suivant</button><button onclick="f8qRepete()" title="Renvoyer le message proposé au prochain créneau (une seule fois)">Répéter</button><button onclick="f8q73()" title="Choisir le 73 (Tx5) et l'envoyer au prochain créneau">73</button></div>
  </div>
  <div class="f8q-pile" id="f8q-pile" hidden>
    <div class="paire"><b>Qui m'appelle</b><span class="petit" id="f8q-pile-n"></span></div>
    <div class="f8q-crit" id="f8q-crit"></div>
    <div id="f8q-lignes"></div>
    <div id="f8q-fins"></div>
  </div>
  <div class="f8tx-moi" id="f8tx-moi" hidden></div>
  </div>
  <div class="f8tx-pan" id="f8tx-p-msg" role="tabpanel" aria-labelledby="f8tx-o-msg">
  <details class="ftv-bloc f8tx-detail f8tx-repli" id="f8tx-d-station" aria-label="Choisir la station">
  <summary class="ftv-bt"><span class="ftv-bi" data-ico="station"></span>Station à appeler</summary>
  <div class="ligne"><span class="petit" title="Une station entendue ailleurs (sked, cluster, voix) : elle devient le partenaire et Tx1 est préparé, envoyé une fois au prochain créneau (créneau pair ou impair du CQ ci-dessous)">Appeler</span>
    <input id="f8tx-dx" placeholder="indicatif" style="max-width:110px;text-transform:uppercase" aria-label="Indicatif à appeler">
    <input id="f8tx-dxl" placeholder="locator" style="max-width:70px;text-transform:uppercase" aria-label="Locator de la station">
    <button class="ftv-gb pt" onclick="f8txDx()" title="Préparer Tx1 pour cette station et l'envoyer une fois"><span class="ftv-bi" data-ico="appel"></span><span>Appeler</span></button></div>
  </details>
  <section class="ftv-bloc f8tx-detail" aria-label="Messages Tx1 à Tx6">
  <div class="ftv-bt"><span class="ftv-bi" data-ico="msgs"></span>Messages<span class="petit" style="margin-left:auto;font-weight:500;text-transform:none;letter-spacing:0" title="Clic sur une pastille : la choisir. Rien ne part sans « Envoyer le message choisi ».">clic : choisir</span></div>
  <div class="ftv-pastilles" id="ftv-pastilles" role="radiogroup" aria-label="Message à envoyer : la séquence d'un contact"></div>
  <div class="ftv-cur" id="ftv-cur" aria-live="polite"></div>
  <details class="ftv-edite"><summary class="petit" title="Les textes des six messages, modifiables à la main">Modifier les textes</summary>
  <div class="f8tx-msgs" id="f8tx-msgs" role="group" aria-label="Messages" title="Le message proposé est encadré. Rien ne part sans ton clic tant que l'émission automatique n'est pas cochée."></div></details>
  </section>
  <details class="ftv-bloc f8tx-detail f8tx-repli" id="f8tx-d-freq" aria-label="Fréquence et créneau">
  <summary class="ftv-bt"><span class="ftv-bi" data-ico="freq"></span>Fréquence et créneau</summary>
  <div class="ligne"><span class="petit">Fréq. TX</span>
    <input id="f8tx-hz" inputmode="numeric" style="max-width:64px;flex:none" onchange="f8txPost('hz=' + enc(this.value))" aria-label="Fréquence audio d'émission (Hz)"><span class="petit">Hz</span>
    <button class="ftv-gb pt" onclick="f8txLibre()" title="Mettre la fréquence d'émission sur la place libre vue dans la cascade"><span class="ftv-bi" data-ico="libre"></span><span>place libre</span></button>
    <label class="petit" title="SatMe ne déplace jamais la fréquence d'émission, même vers une place libre au début d'un QSO"><input type="checkbox" id="f8tx-tient" onchange="f8txPost('tient=' + (this.checked ? 1 : 0))"> Garder</label>
    <label class="petit" title="Pendant un QSO, émettre sur la fréquence où le correspondant a été entendu (calée pour retomber sur sa trace). Décoché : tu restes sur ta fréquence, il décode toute la bande."><input type="checkbox" id="f8tx-suit" onchange="f8txPost('suit=' + (this.checked ? 1 : 0))"> Aller sur sa fréquence</label></div>
  <div class="ligne"><label class="petit" title="Tx4 envoie RRR (la station doit encore dire 73) au lieu de RR73"><input type="checkbox" id="f8tx-rrr" onchange="f8txPost('rrr=' + (this.checked ? 1 : 0))"> RRR</label>
    <span class="petit" title="Le créneau de « Appeler CQ ». En réponse à une station, SatMe émet dans le créneau opposé au sien.">CQ</span>
    <select id="f8tx-pair" onchange="f8txPost('pair=' + this.value)" aria-label="CQ en créneau" title="CQ en créneau ; réponse : créneau opposé à la station"><option value="1">pair (1er)</option><option value="0">impair (2e)</option></select>
  </div>
  </details>
  </div>
  <div class="f8tx-plus f8tx-auto f8tx-pan" id="f8tx-auto" role="tabpanel" aria-labelledby="f8tx-o-auto" hidden>
    <label class="f8tx-deverr" title="Coché (d'origine) : un clic sur une station et tout se déroule seul (report, R-report, RR73, 73, noté) ; quelqu'un m'appelle et la réponse part au créneau suivant. Mêmes gardes (plafond de puissance, horloge, page ouverte). STOP met le déroulement en pause (affiché en grand) jusqu'à « Reprendre l'auto » ou ton prochain clic sur une station."><input type="checkbox" id="f8tx-dev" onchange="f8txAuto(this.checked)"> Dérouler automatiquement</label>
    <div class="f8-pause" id="f8tx-pause" role="status" hidden><b>⏸ AUTO EN PAUSE</b><span class="petit" id="f8tx-pause-r"></span><button onclick="f8txAutoReprend()" title="L'émission automatique repart : réponse aux appels, enchaînement du contact en cours (compteur de messages remis à zéro)">▶ Reprendre l'auto</button></div>
    <label class="petit" style="display:block" title="Coché : « Arrêter l'émission » coupe tout de suite le message et abandonne le contact en cours (cette station est laissée quelques minutes), mais l'automatique reste en marche et répond aux appels suivants. Échap et le voyant TX de l'en-tête arrêtent toujours tout et mettent l'auto en pause ; la limite de messages et les gardes aussi."><input type="checkbox" id="f8tx-reste" onchange="f8txPost('reste=' + (this.checked ? 1 : 0))"> Rester en auto après « Arrêter l'émission » <span class="aide-texte">(Échap : pause)</span></label>
    <details id="f8tx-auto-opts"><summary class="petit">Options avancées</summary>
      <div class="ligne"><label class="petit" title="Une station répond à mon CQ, ou m'appelle alors que rien n'est en cours : la réponse part toute seule (la meilleure de la file d'abord)"><input type="checkbox" id="f8tx-ar" onchange="f8txPost('ar=' + (this.checked ? 1 : 0))"> Répondre aux appels et au premier qui répond à mon CQ</label></div>
      <div class="ligne"><label class="petit" title="À chaque réponse de la station, le message suivant du QSO part tout seul ; sans réponse, le même est renvoyé"><input type="checkbox" id="f8tx-ae" onchange="f8txPost('ae=' + (this.checked ? 1 : 0))"> Enchaîner les messages du QSO</label>
        <span class="petit">· renvoyer</span><input type="number" id="f8tx-re" min="0" max="6" onchange="f8txPost('re=' + this.value)" aria-label="Renvois sans réponse"><span class="petit">fois sans réponse</span></div>
      <div class="ligne"><label class="petit" title="Appel dirigé : « POTA », « SOTA », « DX », « EU »… (1 à 4 lettres). Vide : un CQ ordinaire. Mon CQ devient « CQ POTA indicatif locator ».">mot du CQ <input type="text" id="f8tx-cqmot" maxlength="4" size="5" placeholder="—" style="text-transform:uppercase" onchange="f8txPost('cqmot=' + encodeURIComponent(this.value.trim().toUpperCase()))"></label></div>
      <div class="ligne"><label class="petit" title="Le CQ est renvoyé tout seul tant que personne ne répond, au plus ce nombre de fois"><input type="checkbox" id="f8tx-cqr" onchange="f8txPost('cqr=' + (this.checked ? 1 : 0))"> Répéter mon CQ</label>
        <span class="petit">jusqu'à</span><input type="number" id="f8tx-cqmax" min="1" max="30" onchange="f8txPost('cqmax=' + this.value)" aria-label="Nombre de CQ"><span class="petit">fois</span></div>
      <div class="ligne"><span class="petit" title="Décochées d'origine. Quand rien n'est en cours (aucun contact, aucun appel en attente, aucun guet), SatMe répond tout seul au CQ d'une station dont le pays (DXCC) ou le locator de 4 caractères n'est pas au carnet : une station à la fois, jamais une station en plein contact, jamais deux fois la même sur un passage. Mêmes limites que le reste (messages automatiques, renvois, gardes avant émission, STOP).">Appeler tout seul un CQ :</span>
        <label class="petit" title="Le pays (entité DXCC) de la station n'a aucun contact au carnet de SatMe"><input type="checkbox" id="f8tx-acp" onchange="f8txPost('acp=' + (this.checked ? 1 : 0))"> nouveau pays</label>
        <label class="petit" title="Le locator de 4 caractères annoncé dans son CQ n'a aucun contact au carnet de SatMe"><input type="checkbox" id="f8tx-acc" onchange="f8txPost('acc=' + (this.checked ? 1 : 0))"> nouveau locator</label></div>
      <div class="ligne"><label class="petit" title="FT4 : le créneau est lu une première fois à 6,2 s, dès que les stations à l'heure ont fini, et ses messages s'affichent environ 1,5 s plus tôt ; il est relu en entier à la fin comme avant. Réception seule. Sauté pendant mes propres émissions."><input type="checkbox" id="f8tx-ant" onchange="f8txPost('anticipe=' + (this.checked ? 1 : 0))"> Décodage anticipé (FT4)</label></div>
      <div class="ligne"><span class="petit" title="SatMe répond une fois, tout seul, dès que cette station appelle CQ ou m'appelle ; ou une station quelconque de ce locator">Guet</span>
        <input id="f8tx-guet" placeholder="indicatif ou locator (FN, JN18)" style="max-width:190px;text-transform:uppercase" aria-label="Station ou locator à guetter">
        <button onclick="f8txGuet()">Guetter</button><button onclick="f8txPost('guet=')">Annuler</button><span class="petit" id="f8tx-guet-etat"></span></div>
      <div class="ligne"><span class="petit">Limite</span><input type="number" id="f8tx-amax" min="1" max="100" onchange="f8txPost('amax=' + this.value)" aria-label="Messages automatiques au plus"><span class="petit">messages automatiques par contact démarré d'un clic</span></div>
    </details>
    <div class="ligne"><button id="f8tx-tune" onclick="f8txTune()" title="Un ton pur à la fréquence d'émission, PTT tenu : régler la puissance, retrouver son signal dans la descente. Court, avec les gardes de puissance.">📶 Tune</button>
      <input type="number" id="f8tx-tunes" min="1" max="10" onchange="f8txPost('tunes=' + this.value)" aria-label="Durée du Tune (s)"><span class="petit">s</span></div>
    <div class="petit" id="f8tx-auto-etat"></div>
    <div class="petit f8tx-journal-l" id="f8tx-journal-l" hidden title="Ce qui est parti sans clic à l'instant même : appels automatiques, appels qui attendaient la fin d'un contact"></div>
  </div>
  <div class="f8tx-plus f8tx-detail f8tx-pan" id="f8tx-reglages" role="tabpanel" aria-labelledby="f8tx-o-son" hidden>
    <div class="ligne"><span class="petit">Niveau audio</span>
      <input type="range" id="f8tx-niv" min="-30" max="0" step="1" style="flex:1;max-width:160px" onchange="f8txPost('niveau=' + this.value)" aria-label="Niveau audio envoyé au poste (dB)"><span class="petit" id="f8tx-niv-v"></span></div>
    <div class="petit" id="f8tx-menus-av" role="alert" hidden style="color:var(--ambre)"></div>
    <div class="f8niv-grand" id="f8niv-t" aria-label="Son envoyé, ALC et Po"></div>
    <div class="ligne"><button id="f8son-entree-ft8" onclick="f8sonOuvre()" title="Le grand réglage : niveau, chaîne du son pas à pas, test en émission sur ton clic">🎚 Réglage du son d'émission…</button>
      <button onclick="f8sonVerifie()" title="Lit la chaîne du son (carte, volume, menus du poste) sans rien émettre ni changer">🔎 Vérifier la chaîne son</button></div>
    <div class="petit" id="f8tx-son-resume"></div>
    <div class="f8tx-calage" id="f8tx-calage">
      <div class="petit" id="f8tx-cal-dit"></div>
      <div class="ligne"><label class="petit" title="Quand mon propre message revient dans la descente (satellite linéaire, relais) et est décodé, SatMe compare son DT à celui des autres stations : s'il part en retard (la chaîne audio, la mise en émission du poste), il le fera partir plus tôt de ce retard, tout de suite : dès la première mesure au-delà de 120 ms d'écart (médiane des 2 ou 3 dernières). Ni l'horloge du PC ni les garde-fous ne changent."><input type="checkbox" id="f8tx-cal-auto" onchange="f8txPost('calageAuto=' + (this.checked ? 1 : 0))"> Caler mon émission d'après mon propre signal reçu</label></div>
      <div class="ligne"><span class="petit">Calage</span><input id="f8tx-cal-ms" type="number" step="10" style="max-width:80px" aria-label="Calage de l'émission en millisecondes (négatif : part plus tôt)"><span class="petit">ms</span>
        <button onclick="f8txPost('calage=' + enc(v('f8tx-cal-ms')))">Régler</button><button id="f8tx-cal-mesure" onclick="f8txPost('calage=mesure')" hidden>Appliquer</button><button onclick="f8txPost('calage=0')" title="Remet le départ à l'instant nominal">Remettre à 0</button></div>
      <div class="ligne"><label class="petit" title="Sur un satellite : quand mon propre message revient décodé dans la descente, SatMe compare sa colonne (Hz) à celle d'où il est parti et décale le ton émis (jamais la fréquence que tu as choisie) pour que le retour tombe dans la colonne de la station répondue (pour un CQ : la fréquence choisie), la même colonne TX/RX. Corrigé dès la première mesure au-delà de 20 Hz d'écart, ±1500 Hz au plus ; remis à 0 quand le satellite ou le sens du transpondeur change."><input type="checkbox" id="f8tx-calf-auto" onchange="f8txPost('calageFreqAuto=' + (this.checked ? 1 : 0))"> Caler la fréquence d'émission (même colonne TX/RX)</label>
        <span class="petit" id="f8tx-calf-v"></span><button onclick="f8txPost('calageFreq=0')" title="Remet le décalage de fréquence à 0">0 Hz</button></div>
      <div class="petit" id="f8tx-calf-dit"></div>
      <div class="petit" id="f8tx-centre"></div>
    </div>
    <div class="ligne"><label class="petit" title="Pendant qu’un message attend son créneau ou part, SatMe met le poste en USB-D / LSB-D (les deux bandes en mode satellite) : le son vient alors de DATA MOD (USB). Le mode d'avant est remis à l'arrêt. Jamais pendant le PTT."><input type="checkbox" id="f8tx-donnees" onchange="f8txPost('donnees=' + (this.checked ? 1 : 0))"> Mode données (USB-D)</label></div>
    <div class="petit" id="f8tx-donnees-aide"></div>
    <div class="ligne"><label class="petit" title="Quand un QSO est terminé (RR73, RRR ou 73), il est noté au carnet tout de suite, une fois : indicatif, locator, reports, mode FT8 ou FT4, le satellite suivi. Décoché : la carte « QSO terminé » attend ton clic."><input type="checkbox" id="f8tx-noter-auto" onchange="f8txPost('noterAuto=' + (this.checked ? 1 : 0))"> Noter les QSO au carnet tout seuls, à la fin</label></div>
    <div class="petit" id="f8tx-noter-etat"></div>
  </div>
  </div>
</div>
<dialog class="f8bil" id="f8bil-dlg" aria-labelledby="f8bil-titre">
  <div class="f8bil-tete"><b id="f8bil-titre">Bilan du passage</b><span class="petit" id="f8bil-sous"></span>
    <button class="discret" onclick="g('f8bil-dlg').close()" aria-label="Fermer" title="Fermer">✕</button></div>
  <div class="f8bil-corps" id="f8bil-corps"></div>
</dialog>
<dialog class="f8son" id="f8son-dlg" aria-labelledby="f8son-titre">
  <div class="f8son-tete"><b id="f8son-titre">Réglage du son d'émission</b><span class="pastille" id="f8son-etat">réception</span>
    <button class="f8son-stop" id="f8son-stop" onclick="f8txArret()" title="Couper l'émission maintenant, PTT relâché (Échap)">■ STOP</button>
    <button class="discret" onclick="f8sonFerme()" aria-label="Fermer" title="Fermer (le test en cours continue ; STOP pour l'arrêter)">✕</button></div>
  <div class="f8son-corps">
    <section aria-label="Niveaux">
      <div class="f8niv-grand" id="f8niv-d"></div>
      <dl class="f8son-val" id="f8son-val"></dl>
      <div class="ligne f8son-btns">
        <button onclick="f8sonVerifie()" title="Lit la chaîne du son sans rien émettre ni changer">🔎 Vérifier la chaîne son</button>
        <button class="primaire" id="f8son-test" onclick="f8sonTeste()" title="Sur ton clic seulement : de courtes émissions (Tune), 10 s au plus chacune et 30 s en tout, mêmes garde-fous que le Tune ; SatMe corrige ce qu'il peut, une chose à la fois">📶 Tester en émission</button>
        <button id="f8son-remet" onclick="f8sonCorrige('remet', 'Remettre la carte, le volume, USB MOD Level et le niveau comme avant le test ?')" title="Remet tout ce que le test a changé">↩ Remettre comme avant</button></div>
    <div class="ligne" id="f8tx-regle" hidden><button id="f8tx-regle-b" onclick="f8txRegleNiveau()" title="Sur ton clic, SatMe passe la voie d'émission en mode données, fait un Tune (mêmes garde-fous : puissance maximale, minuterie, Arrêter / Échap) pendant lequel SatMe lit l'ALC et la puissance du poste et règle son propre niveau audio : il monte jusqu'à ce que l'ALC bouge, recule un peu et garde cette valeur (8 s au plus), puis remet le poste comme avant. SatMe ne touche à aucun menu du poste, sauf, si tu le choisis dans la question qui s'affiche, USB MOD Level (mis à 50 %). Le suivi pas à pas est aussi dans Réglages › Poste › Son du poste.">🎚 Régler le niveau seulement</button>
      <span class="petit" id="f8tx-regle-etat"></span></div>
      <p class="petit">Sans « Tester en émission », rien n'est émis ni changé : la vérification lit seulement. Le test émet de courtes salves sur ton clic, STOP ou Échap l'arrêtent tout de suite.</p>
    </section>
    <section aria-label="Chaîne du son">
      <div id="f8son-resume" role="status" aria-live="polite"></div>
      <ul class="f8son-liste" id="f8son-liste"></ul>
      <div class="petit"><b>Journal du test</b></div>
      <ol class="f8son-journal" id="f8son-journal"></ol>
    </section>
  </div>
</dialog>"""

    const val CODE = """
// ------------------------------------------------------------------ FT8/FT4 transmit (api/ft8/tx)
{ const m = document.getElementById('f8cb-modele'), f = document.querySelector('#v-ft8 .f8'); if (m && f && !document.getElementById('f8cb')) f.appendChild(m.content.firstElementChild.cloneNode(true)); }
var F8TX = null, f8txVu = '', f8txNoteVu = '', f8txLignes = [], f8txEnvoisVus = -1;
async function f8txPost(q) {
  let j = null;
  try { const r = await fetch('api/ft8/tx?' + q + '&client=' + TX_CLIENT, { method: 'POST' }); j = await r.json(); } catch (x) { return null; }
  if (j && j.ok === false && j.erreur) { txt('f8tx-statut', j.erreur); g('f8tx-statut').style.color = 'var(--rose)'; }
  if (j && j.ok !== false) { F8TX = j; f8txRend(); }
  else if (j && j.arme !== undefined) { F8TX = j; f8txRend(); txt('f8tx-statut', j.erreur || ''); g('f8tx-statut').style.color = 'var(--rose)'; }
  return j;
}
async function f8txTic() {
  const vu = !g('v-ft8').hidden || g('f8son-dlg').open;
  if (!vu && !(F8TX && (F8TX.arme || F8TX.attente || (F8TX.auto && F8TX.auto.marche)))) return;
  try { const r = await fetch('api/ft8/tx?vie=1&client=' + TX_CLIENT); F8TX = await r.json(); } catch (x) { return; }
  f8txRend();
  // A message of ours just sent: the decoded list shows it at once when no satellite brings it back (ftvLignesTx).
  if (F8TX && F8TX.sansRetour && F8TX.envois !== f8txEnvoisVus && typeof H !== 'undefined' && H && H.entendus) { f8txEnvoisVus = F8TX.envois; listeFt8(); }
}
setInterval(f8txTic, 1000);
// A start: the controller's rules first (another client holding, a remote page's confirmation).
async function f8txDemarre(q, sansQuestion) {
  // A second call to a station already worked or called on this pass: a question first (ftvGardeDoublon); only « Appeler quand même » comes back here with sansQuestion.
  if (!sansQuestion && typeof ftvGardeDoublon === 'function' && ftvGardeDoublon(q)) return;
  if (typeof txPeutDemarrer === 'function' && !(await txPeutDemarrer())) return;
  await f8txPost(q);
}
function f8txCq() { f8txDemarre('cq=1'); }
function f8txActive() { if (F8TX && F8TX.arme) f8txPost('actif=0'); else f8txDemarre('actif=1'); }
// The card's own stop: with « Rester en auto », the automation goes on (Échap and the header's TX light always pause it).
async function f8txArret() {
  const j = await f8txPost('arret=1&bouton=1'), A = (j && j.auto) || {};
  annonce('■ Émission FT8/FT4 arrêtée' + (A.reste && A.marche && !A.pause ? ' · l’auto reste en marche (Échap : tout arrêter)' : ''), true);
}
function f8txChoisit(n) { f8txPost('tx=' + n); }
// Call a station typed by hand; answer a line of the « on m'appelle » list; the simple or full card.
function f8txDx() { const c = v('f8tx-dx'); if (c) f8txDemarre('appelle=' + enc(c) + '&loc=' + enc(v('f8tx-dxl'))); }
let f8txMoi = [];
// « Tu parles ? »: the rig is held in data mode (FM-D…) for FT4 while the operator keys by hand, or the pass is over (asked by the server, shown on any tab).
let phonieIgnoreJusqua = 0;
function phonieAlerte(f) {
  let e = g('phonie-pop');
  const a = f && !f.phonie ? f.alertePhonie : '';
  if (!a || Date.now() < phonieIgnoreJusqua) { if (e) e.hidden = true; return; }
  if (!e) {
    // A big card in the middle of the page over a dimmed backdrop: it cannot be missed while the operator reaches for the microphone.
    e = document.createElement('div'); e.id = 'phonie-pop'; e.setAttribute('role', 'alertdialog'); e.setAttribute('aria-modal', 'true');
    e.style.cssText = 'position:fixed;inset:0;z-index:260;display:flex;align-items:center;justify-content:center;background:rgba(5,10,16,.72);padding:16px';
    document.body.appendChild(e);
  }
  const mode = f.modePoste || 'mode données';
  const bouton = 'font-size:20px;padding:16px 26px;border-radius:12px;cursor:pointer;font-weight:600';
  e.innerHTML = '<div style="width:min(640px,94vw);padding:34px 36px;border-radius:18px;background:#1C2833;border:3px solid var(--tx);color:#FFE6DE;box-shadow:0 20px 70px rgba(0,0,0,.7);text-align:center">'
    + '<div style="font-size:64px;line-height:1">🎙</div>'
    + '<div style="font-size:30px;font-weight:700;margin:12px 0 10px">' + (a === 'ptt' ? 'Tu parles ? Le poste est en ' + esc(mode) : 'Fin du passage : le poste reste en ' + esc(mode)) + '</div>'
    + '<div style="font-size:19px;line-height:1.45;margin-bottom:26px">' + (a === 'ptt'
      ? 'En mode données (FT4), ta voix ne passe pas par le micro. Passe en phonie : le mode données est relâché et FT4 est mis en pause.'
      : 'Le mode données (FT4) est encore tenu. Relâche-le si tu ne continues pas FT4.') + '</div>'
    + '<div style="display:flex;gap:16px;justify-content:center;flex-wrap:wrap">'
    + '<button onclick="phonieChoix(1)" style="' + bouton + '">🎙 ' + (a === 'ptt' ? 'Passer en phonie' : 'Relâcher le mode données') + '</button>'
    + '<button onclick="phonieChoix(0)" style="' + bouton + ';opacity:.85">' + (a === 'ptt' ? 'Rester en FT4' : 'Garder') + '</button></div></div>';
  e.hidden = false;
}
async function phonieChoix(oui) {
  phonieIgnoreJusqua = oui ? 0 : Date.now() + 600000;
  const e = g('phonie-pop'); if (e) e.hidden = true;
  if (oui) { await f8txPost('phonie=1'); annonce('🎙 Phonie : mode données relâché, FT4 en pause', false); }
}
// Every two seconds on any tab (a plain read: it does not count as the page « being there » for an armed session).
async function phonieTic() {
  if (document.hidden) return;
  let f = null; try { f = await (await fetch('api/ft8/tx')).json(); } catch (x) { return; }
  try { phonieAlerte(f); } catch (x) { /* nothing */ }
}
setInterval(phonieTic, 2000);
function f8txRepondMoi(i) { if (f8txMoi[i]) f8txRepond(f8txMoi[i]); }
function f8txSimple(on) { g('f8tx').classList.toggle('simple', on); txt('f8tx-simple', on ? 'Complet ▾' : 'Simple ▴'); try { localStorage.setItem('satme-f8tx-simple', on ? '1' : '0'); } catch (x) {}
  if (typeof F8TX_PANNEAUX !== 'undefined') f8txOngletMemorise(); }
function f8txBasculeSimple() { f8txSimple(!g('f8tx').classList.contains('simple')); }
// The tabs: only one panel shown; the last one used is kept by the browser; the simple card shows the automatic one only.
var F8TX_PANNEAUX = { contact: 'f8tx-p-contact', msg: 'f8tx-p-msg', auto: 'f8tx-auto', son: 'f8tx-reglages' };
var f8txOngletT = 0, f8txPartVu = '', f8txPileVu = 0;
function f8txOnglet(n, memorise) {
  if (!F8TX_PANNEAUX[n]) n = 'msg';
  if (g('f8tx').classList.contains('simple')) { if (n !== 'contact') n = 'auto'; }
  else if (memorise !== false) { f8txOngletT = Date.now(); try { localStorage.setItem('satme-f8tx-onglet', n); } catch (x) { /* nothing */ } }
  Object.keys(F8TX_PANNEAUX).forEach(k => { g(F8TX_PANNEAUX[k]).hidden = k !== n; g('f8tx-o-' + k).setAttribute('aria-selected', k === n ? 'true' : 'false'); });
}
// A contact starts (a partner appears) or someone calls (the pile-up fills): the Contact tab opens, unless the operator chose a tab in the last 20 s.
function f8txContactAuto(X) {
  const part = X.partenaire || '', nb = ((X.pile || {}).appelants || []).length;
  const nouveau = (part && part !== f8txPartVu) || (nb > 0 && f8txPileVu === 0);
  f8txPartVu = part; f8txPileVu = nb;
  txt('f8tx-o-contact-t', nb ? 'Contact · ' + nb : 'Contact');
  if (nouveau && Date.now() - f8txOngletT > 20000) f8txOnglet('contact', false);
}
// The two folded blocks of the Messages tab: open or shut, remembered.
function f8txReplis() {
  document.querySelectorAll('.f8tx-repli').forEach(d => {
    try { d.open = localStorage.getItem('satme-f8tx-d-' + d.id) === '1'; } catch (x) { /* nothing */ }
    d.addEventListener('toggle', () => { try { localStorage.setItem('satme-f8tx-d-' + d.id, d.open ? '1' : '0'); } catch (x) { /* nothing */ } });
  });
}
f8txReplis();
function f8txOngletMemorise() { let n = 'msg'; try { n = localStorage.getItem('satme-f8tx-onglet') || 'msg'; } catch (x) { /* nothing */ } f8txOnglet(n, false); }
try { f8txSimple(localStorage.getItem('satme-f8tx-simple') === '1'); } catch (x) { f8txSimple(false); }
f8txOngletMemorise();
// The « Émission automatique » box (this PC's page only), the watch for a station, Tune.
function f8txAuto(on) { f8txPost('auto=' + (on ? 1 : 0)); }
// « Reprendre l'auto »: the pause over, the box as it is (ticked): the same as ticking it again, from this PC's page only.
function f8txAutoReprend() { f8txPost('auto=1').then(j => { if (j && j.ok !== false) annonce('▶ Émission automatique reprise', false); }); }
/** The « AUTO EN PAUSE » line for the page's state X ('' when not paused): why, and since when. */
function f8txPauseTexte(X) {
  const A = (X && X.auto) || {};
  if (!A.marche || !A.pause) return '';
  const r = A.pauseRaison || A.raison || 'arrêt demandé';
  const h = A.pauseMs ? new Date(A.pauseMs).toISOString().substring(11, 19) + ' UTC' : '';
  return r + (h ? ' · depuis ' + h : '') + ' — rien ne part tout seul';
}
function f8txGuet() { f8txPost('guet=' + enc(v('f8tx-guet'))); }
function f8txTune() { f8txDemarre('tune=1'); }
function f8txRegleNiveau() { f8txUsbModChoix().then(function (ch) { if (ch !== null) { if (typeof ASON !== 'undefined') ASON.suit = Date.now() + 20000; f8txDemarre('regleNiveau=1' + ch); } }); }
// Before the setting, IC-9700 on USB with USB MOD Level outside 45..55 %: a question. Only the click on « Mettre à 50 % puis régler » makes SatMe write that one menu.
// Resolves '' (go on, nothing written), '&usbMod50=1' (write 50 % then set), or null (cancelled).
function f8txUsbModChoix() {
  const M = ((typeof ASON !== 'undefined' && ASON.am) || F8TX || {}).menusPoste || (F8TX || {}).menusPoste || null;
  if (!M || !M.lus || !M.usbModEcrivable || M.sortieSonReseau || (M.dataMod !== 3 && M.dataMod !== 4) || M.usbModLevel === null || M.usbModLevel === undefined) return Promise.resolve('');
  const p = Math.round(M.usbModLevel * 100 / 255);
  if (p >= 45 && p <= 55) return Promise.resolve('');
  return new Promise(function (fin) {
    const d = document.createElement('dialog'); d.id = 'f8tx-usbmod'; d.className = 'ftv-dlg';
    d.style.cssText = 'max-width:min(460px,94vw);padding:14px 16px';
    d.innerHTML = '<p style="margin:0 0 12px">USB MOD Level du poste est à ' + p + ' %. Le mettre à 50 % avant le réglage ? <span class="petit">(conseillé : plus de marge)</span></p>' +
      '<div class="ligne" style="gap:8px;flex-wrap:wrap"><button type="button" data-r="50">Mettre à 50 % puis régler</button><button type="button" data-r="garde">Garder ' + p + ' % et régler</button><button type="button" data-r="non">Annuler</button></div>';
    let r = null;
    d.addEventListener('click', function (e) { const b = e.target.closest ? e.target.closest('button[data-r]') : null; if (!b) return; r = b.dataset.r; d.close(); });
    d.addEventListener('close', function () { d.remove(); fin(r === '50' ? '&usbMod50=1' : r === 'garde' ? '' : null); });
    document.body.appendChild(d); d.showModal();
  });
}
function f8txEdite(n, t) { f8txPost('msg' + n + '=' + enc(t.trim())); }
function f8txLibre() { if (typeof f8Libre === 'number' && f8Libre) f8txPost('hz=' + f8Libre); }
// « Bilan du passage » (api/ft8/bilan, read only): on the button, or by itself once after the LOS of a pass with transmissions.
var f8bilLos = 0, f8bilVu = 0;
async function f8bilOuvre(t, seulSiEmis) {
  let j = null;
  try { j = await (await fetch('api/ft8/bilan' + (t ? '?t=' + t : ''))).json(); } catch (x) { j = null; }
  if (seulSiEmis && !(j && j.ok !== false && j.emissions > 0)) return;
  const d = g('f8bil-dlg'); if (!d) return;
  if (d.parentNode !== document.body) document.body.appendChild(d);
  f8bilRend(j);
  if (!d.open) d.showModal();
}
function f8bilRend(j) {
  const c = g('f8bil-corps');
  if (!j || j.ok === false) { txt('f8bil-sous', ''); c.innerHTML = '<p class="large">' + esc((j && j.erreur) || 'pas de réponse du serveur') + '</p>'; return; }
  const hh = t => new Date(t).toISOString().slice(11, 16);
  txt('f8bil-sous', (j.sat || 'satellite ?') + ' · ' + j.mode + ' · ' + hh(j.debutMs) + '–' + hh(j.finMs) + ' UTC');
  const pc = j.emissions ? Math.round(j.echos * 100 / j.emissions) : 0;
  const qso = q => '<tr><td><b>' + esc(q.c) + '</b></td><td>' + esc(q.etapeTexte) + '</td><td>' + (q.perdu ? '⚠ perdu après son report' : '') + '</td></tr>';
  const S = j.stations || [], F = j.faits || [], I = j.inacheves || [];
  c.innerHTML = '<div class="large"><h4>Cause probable</h4><ul class="f8bil-causes">' + (j.causes || []).map(x => '<li class="' + (/^Rien d/.test(x) ? 'ok' : 'ko') + '">' + esc(x) + '</li>').join('') + '</ul></div>' +
    '<div class="large"><h4>Mes émissions</h4>' + j.emissions + ' émission' + (j.emissions > 1 ? 's' : '') + ' · <b>' + j.echos + '</b> revenue' + (j.echos > 1 ? 's' : '') + ' en écho (' + pc + ' %)' +
      (j.echosDecales ? ' · ' + j.echosDecales + ' écho' + (j.echosDecales > 1 ? 's' : '') + ' à plus de 100 Hz de la cible' : '') + '<div class="f8bil-taux"><i style="width:' + pc + '%"></i></div></div>' +
    '<div><h4>QSO faits (' + F.length + ')</h4><div class="f8bil-liste">' + (F.length ? '<table>' + F.map(qso).join('') + '</table>' : '<p class="petit">aucun</p>') + '</div>' +
      '<h4>QSO laissés en route (' + I.length + ')</h4><div class="f8bil-liste">' + (I.length ? '<table><tr><th>Station</th><th>Étape atteinte</th><th></th></tr>' + I.map(qso).join('') + '</table>' : '<p class="petit">aucun</p>') + '</div></div>' +
    '<div><h4>Stations entendues (' + S.length + ')</h4><div class="f8bil-liste">' + (S.length ? '<table><tr><th>Indicatif</th><th>meilleur SNR</th><th>messages</th><th>locator</th></tr>' +
      S.map(s => '<tr><td><b>' + esc(s.c) + '</b></td><td>' + (s.snr > 0 ? '+' : '') + s.snr + ' dB</td><td>' + s.n + '</td><td>' + esc(s.loc) + '</td></tr>').join('') + '</table>' : '<p class="petit">aucune</p>') + '</div></div>';
}
function f8bilLosTic(X) {
  const now = X.maintenantMs || Date.now();
  if (X.losMs && X.losMs > now) f8bilLos = X.losMs;
  if (f8bilLos && now > f8bilLos + 5000 && now < f8bilLos + 600000 && f8bilVu !== f8bilLos) { f8bilVu = f8bilLos; f8bilOuvre(f8bilLos, true); }
}
// « Reprendre le QSO » (ftvReprise): the contact left before its end; its click is the double-click on its last line to me, nothing else.
// Nothing goes by itself: only f8txReprend (the operator's click) sends. Closed (×): not offered again for that line; a new satellite empties the lines.
var f8txReprise = null, f8txRepriseFermes = {}, f8txRepriseSat = null, f8txRepriseVu = '';
function f8txRepriseRend(X) {
  const sat = (X.ou && X.ou.satellite) || '';
  if (f8txRepriseSat !== null && sat !== f8txRepriseSat) f8txRepriseFermes = {};
  const change = f8txRepriseSat !== null && sat !== f8txRepriseSat;
  f8txRepriseSat = sat;
  f8txReprise = change ? null : ftvReprise((typeof H !== 'undefined' && H && H.entendus) || [], X, X.maintenantMs || Date.now(), f8txRepriseFermes);
  const r = f8txReprise, b = g('f8tx-reprise'); if (!b) return;
  b.hidden = !r;
  if (r) { txt('f8tx-reprise-t', 'QSO interrompu : ' + r.de + ' m’a envoyé « ' + r.ligne.texte + ' »'); txt('f8tx-reprise-b', '↻ Reprendre avec ' + r.de); }
  // A new one: the Contact tab opens (unless the operator chose a tab in the last 20 s), its title marked.
  const k = r ? r.cle : '';
  if (k && k !== f8txRepriseVu && Date.now() - f8txOngletT > 20000) f8txOnglet('contact', false);
  f8txRepriseVu = k;
}
function f8txReprend() { const r = f8txReprise; if (r && r.ligne) f8txRepond(r.ligne); }
function f8txRepriseFerme() { const r = f8txReprise; if (r) f8txRepriseFermes[r.cle] = true; f8txReprise = null; const b = g('f8tx-reprise'); if (b) b.hidden = true; if (typeof ftvOverlay === 'function' && F8TX) ftvOverlay(F8TX); }
// The call that waits for the end of its station's contact (cancellable), and the journal of what left without a click at that instant.
var f8txJournalVu = 0;
function f8txAttenteRend(X) {
  const a = X.attente, b = g('f8tx-attente'); if (!b) return;
  b.hidden = !a;
  if (a) { const n = Math.max(0, Math.round((a.expireMs - X.maintenantMs) / 1000));
    txt('f8tx-attente-t', '⏳ Appel en attente : ' + a.indicatif + ' est en contact avec ' + a.avec + '. Départ à la fin de leur contact (abandon dans ' + n + ' s).');
    b.title = 'Rien n’est émis tant que ' + a.indicatif + ' échange avec ' + a.avec + '. L’appel part au créneau qui suit son RR73 ou son 73. Un second double-clic sur sa ligne l’appelle tout de suite.'; }
  const J = X.journal || [], j = g('f8tx-journal'), l = g('f8tx-journal-l'), hh = t => new Date(t).toISOString().substring(11, 19);
  const der = J.length ? J[J.length - 1] : null;
  j.hidden = !der || X.maintenantMs - der.t > 120000;
  if (der) { j.textContent = hh(der.t) + ' · ' + der.texte; j.title = J.map(x => hh(x.t) + ' · ' + x.texte).join('\n'); }
  l.hidden = !J.length;
  l.innerHTML = J.slice().reverse().map(x => '<div>' + hh(x.t) + ' · ' + esc(x.texte) + '</div>').join('');
  if (der && der.t > f8txJournalVu) { if (f8txJournalVu && typeof annonce === 'function') annonce(der.texte); f8txJournalVu = der.t; }
}
// The station [de] is in a contact with another one (the server's reading of the lines heard): that station, or ''.
function f8txOccupe(de) {
  const O = F8TX && F8TX.occupes; if (!O || !de) return '';
  const c = String(de).toUpperCase().replace(/^</, '').replace(/>$/, '');
  return O[c] || O[c.split('/')[0]] || (typeof ftvBase === 'function' ? O[ftvBase(c)] : '') || '';
}
// Answer a decoded line: the server makes the partner, the slot and the messages.
function f8txRepond(e) {
  if (!e || !e.de) return;
  f8txDemarre('repond=' + enc(e.texte) + '&de=' + enc(e.de) + '&a=' + enc(e.a || '') + '&loc=' + enc(e.loc || '') + '&db=' + e.db + '&hz=' + e.hz + '&t=' + e.t);
}
async function f8txNote() {
  const j = await f8txPost('noter=1&c=' + enc(v('f8tx-nc')) + '&l=' + enc(v('f8tx-nl')) + '&rs=' + enc(v('f8tx-nrs')) + '&rr=' + enc(v('f8tx-nrr')) + '&n=' + enc(v('f8tx-nn')));
  if (j && j.ok !== false) { annonce('QSO noté au carnet'); f8txNoteVu = ''; }
  else txt('f8tx-n-etat', (j && j.erreur) || 'non noté');
}
const f8txMhz = hz => (hz / 1e6).toLocaleString('fr-FR', { minimumFractionDigits: 4, maximumFractionDigits: 4 });
// Where our transmission starts: read from our own signal heard again, corrected step by step (or by hand).
function f8txCalageRend(X) {
  const c = X.calageTx; if (!c || !g('f8tx-cal-dit')) return;
  const s1 = v => (v > 0 ? '+' : v < 0 ? '−' : '') + Math.abs(v).toFixed(2).replace('.', ',') + ' s';
  const ms = c.ms > 0 ? '+' + c.ms : c.ms < 0 ? '−' + Math.abs(c.ms) : '0';
  let dit, cl;
  if (!c.mesure) { dit = 'Pas encore mesuré : le calage se fera dès que mon signal sera décodé en retour (passage, relais). Calage appliqué : ' + ms + ' ms.'; cl = ''; }
  else {
    const tard = c.ecartMs;
    dit = 'Mon signal : DT ' + s1(c.dtMoi) + ' · les stations : ' + s1(c.reference) + (Math.abs(tard) < 60 ? ' → je pars à l’heure' : tard > 0 ? ' → je pars ' + (tard / 1000).toFixed(2).replace('.', ',') + ' s trop tard' : ' → je pars ' + (-tard / 1000).toFixed(2).replace('.', ',') + ' s trop tôt') +
      ' · calage appliqué ' + ms + ' ms' + ' · ' + c.n + ' mesure' + (c.n > 1 ? 's' : '');
    cl = Math.abs(tard) < 120 ? 'ok' : Math.abs(tard) < 250 ? 'amb' : 'rouge';
  }
  const d = g('f8tx-cal-dit'); d.textContent = dit; d.className = 'petit f8tx-cal-' + (cl || 'neutre');
  g('f8tx-cal-auto').checked = !!c.auto;
  if (document.activeElement !== g('f8tx-cal-ms')) g('f8tx-cal-ms').value = c.ms;
  const b = g('f8tx-cal-mesure'); b.hidden = !(c.mesure && c.coherent && c.cibleMs != null && Math.abs(c.cibleMs - c.ms) >= 20);
  if (!b.hidden) b.textContent = 'Appliquer ' + (c.cibleMs > 0 ? '+' : c.cibleMs < 0 ? '−' : '') + Math.abs(c.cibleMs) + ' ms';
  const q = g('f8q-calage'); if (q) { q.textContent = c.mesure ? dit : ''; q.className = 'petit f8tx-cal-' + (cl || 'neutre'); }
}
function f8txCalageFreqRend(X) {
  const c = X.calageFreq; if (!c || !g('f8tx-calf-auto')) return;
  g('f8tx-calf-auto').checked = !!c.auto;
  const sg = v => (v > 0 ? '+' : v < 0 ? '−' : '±') + Math.abs(v);
  txt('f8tx-calf-v', c.satellite ? 'décalage ' + sg(c.actif) + ' Hz' + (c.montee !== c.actif ? ' (montée ' + sg(c.montee) + ' Hz)' : '') : 'hors satellite : sans effet');
  const hzs = v => (v > 0 ? '+' : v < 0 ? '−' : '±') + Math.abs(v) + ' Hz';
  // Live: the column aimed at, where my last return fell, the gap in Hz — and in ms for the time (the line above).
  const tm = X.calageTx && X.calageTx.mesure ? ' · temps : ' + (X.calageTx.ecartMs > 0 ? '+' : X.calageTx.ecartMs < 0 ? '−' : '±') + Math.abs(X.calageTx.ecartMs) + ' ms' : '';
  txt('f8tx-calf-dit', !c.satellite ? '' : !c.mesure ? 'Cible : colonne ' + c.colonneHz + ' Hz · ton émis ' + c.tonHz + ' Hz · pas encore mesuré : dès que mon signal sera décodé en retour.' :
    'Cible : colonne ' + c.colonneHz + ' Hz · mon retour ' + c.retourHz + ' Hz · écart ' + hzs(c.erreurHz) + tm + ' · ton émis ' + c.tonHz + ' Hz');
  // Warnings: an offset that big is the VFO off, a column under the lowest tone cannot be reached.
  const av = []; if (c.satellite && c.anormal) av.push('calage anormal (' + sg(c.hz) + ' Hz) : le poste est sans doute décalé, recaler le VFO puis « Remettre à 0 »');
  if (c.satellite && c.inatteignableHz) av.push('colonne ' + c.colonneHz + ' Hz inatteignable (' + hzs(c.inatteignableHz) + ' sous/sur la bande audio) : recaler le VFO');
  const w = g('f8tx-calf-dit'); if (w && av.length) w.textContent += ' ⚠ ' + av.join(' ⚠ ');
}
// Where the traffic sits in the audio band (median and quartiles of the stations heard) against the window's middle: display only.
function f8txCentreRend(X) {
  const e = g('f8tx-centre'); if (!e) return;
  const c = X.centreActivite;
  if (!c) { e.textContent = 'Centre de l\u2019activit\u00e9 : pas assez de stations (6 minimum sur les 6 derni\u00e8res minutes).'; e.style.color = ''; return; }
  const col = { vert: '#2e9e4f', orange: '#e08a00', rouge: '#d23a3a' }[c.couleur];
  const sg = v => (v > 0 ? '+' : v < 0 ? '\u2212' : '\u00b1') + Math.abs(v);
  const pc = h => Math.max(0, Math.min(100, h / 30)) + '%';
  let m = ''; if (c.couleur === 'rouge') m = ' \u2014 les stations sont d\u00e9cal\u00e9es de ' + Math.abs(c.ecartHz) + ' Hz : poste/VFO probablement mal cal\u00e9 (d\u00e9plac\u00e9 \u00e0 la main ?)';
  const dire = c.couleur === 'vert' ? '' : ' Le trafic est ' + Math.abs(c.ecartHz) + ' Hz trop ' + (c.ecartHz < 0 ? 'bas : monter' : 'haut : baisser') + ' le poste d\u2019environ ' + Math.abs(c.ecartHz) + ' Hz (descente en USB ; \u00e0 ajuster \u00e0 la main, SatMe ne touche pas au poste).';
  e.innerHTML = '<span style="color:' + col + '">Centre de l\u2019activit\u00e9 : ' + c.medianeHz + ' Hz \u2014 centre de la fen\u00eatre : ' + c.centreFenetreHz + ' Hz \u2192 ' + sg(c.ecartHz) + ' Hz (' + c.n + ' stations)' + m + '</span>' +
    '<div style="position:relative;height:8px;background:rgba(128,128,128,.25);border-radius:4px;margin:3px 0" title="Echelle audio 0\u20133000 Hz : intervalle interquartile et m\u00e9diane des stations, trait = centre de la fen\u00eatre">' +
    '<div style="position:absolute;top:0;bottom:0;left:' + pc(c.q1) + ';width:calc(' + pc(c.q3) + ' - ' + pc(c.q1) + ');background:' + col + ';opacity:.45;border-radius:4px"></div>' +
    '<div style="position:absolute;top:-2px;bottom:-2px;left:' + pc(c.medianeHz) + ';width:3px;background:' + col + '"></div>' +
    '<div style="position:absolute;top:-2px;bottom:-2px;left:' + pc(c.centreFenetreHz) + ';width:1px;background:currentColor"></div></div>' + dire;
}
function f8txRend() {
  const X = F8TX;
  // A server without FT8 transmit (the phone's): no card at all.
  if (!X || X.ok === false && X.arme === undefined) { if (X && X.absent !== undefined || X && X.arme === undefined) g('f8tx').hidden = true; return; }
  g('f8tx').hidden = false;
  const arme = !!X.arme, emet = !!X.emet;
  const A = X.auto || {}, auto = !!A.marche;
  // The band on every view, and the header's pill.
  // The automation left on while the FT8/FT4 listening is stopped can send nothing (X.refus): no band then — it comes back with the listening
  // (the owner, 25/11/2026: « il reste le petit bandeau FT4 auto même si FT4-FT8 sont désactivés »).
  g('f8tx-bandeau').hidden = !(arme || emet || (auto && A.actif && !X.refus));
  txt('f8tx-b-t', X.mode + (auto ? ' · AUTO' : '') + (emet ? (X.simule ? ' · émission simulée' : ' · ÉMISSION') : arme ? ' · un message en attente de son créneau' : ' · automatisme en attente'));
  txt('f8tx-b-d', X.enCours ? X.enCours.texte : X.arme && X.armeTexte ? X.armeTexte : (X.messages[X.prochain - 1] || {}).texte || '');
  if (g('v-ft8').hidden) return;
  f8qRend(X);
  f8txContactAuto(X);
  f8txRepriseRend(X);
  f8bilLosTic(X);
  if (f8txReprise) txt('f8tx-o-contact-t', g('f8tx-o-contact-t').textContent + ' · ↻');
  // The sound that goes to the rig: the card and the level, seen as it is sent (no level = no modulation).
  const so = X.son || {};
  // A diagnosis that found a broken link (by itself after an over without power, or asked): said on the status line until it is 15 min old.
  const SD = (X.sonTx || {}).diag || {}, sdKo = !!(SD.premier && SD.t && (X.maintenantMs || Date.now()) - SD.t < 900000);
  txt('f8tx-son', emet && !X.simule ? (so.creteDb != null ? '🔊 vers le poste : ' + (so.carte || '?') + ' · modulation ' + so.creteDb + ' dB' : '⚠ aucun son vers le poste (' + (so.carte || 'carte ?') + ')' + (so.erreur ? ' : ' + so.erreur : ''))
    : sdKo ? '⚠ pas de modulation ? ' + SD.resume + ' (🎚 Son)' : '');
  g('f8son-ouvre').classList.toggle('alerte', sdKo); g('f8son-ouvre').title = sdKo ? 'Pourquoi pas de modulation ? ' + SD.resume : 'Réglage du son d’émission : le niveau envoyé, l’ALC et la puissance du poste, et « Pourquoi pas de modulation ? »';
  txt('f8tx-son-resume', SD.resume ? (SD.premier ? '⚠ ' : '✓ ') + SD.resume : '');
  f8sonRend(X);
  const p = g('f8tx-pastille');
  p.className = 'pastille f8tx-pastille' + (emet ? ' tx' : arme ? ' arme' : auto ? ' auto' : '');
  p.textContent = emet ? (X.simule ? 'TX simulée (démo)' : 'TX') + (auto ? ' · AUTO' : '') : arme ? 'message en attente' + (auto ? ' · AUTO' : '') : auto ? 'AUTO · en attente' : 'réception seule';
  txt('f8tx-actif-t', arme ? 'Annuler l’envoi' : 'Envoyer le message choisi');
  g('f8tx-stop').disabled = !arme && !emet && !auto;
  // The automatic part: the lock, then what it may do.
  f8txCalageRend(X); f8txCalageFreqRend(X); f8txCentreRend(X);
  g('f8tx-dev').checked = auto;
  { const cb = g('f8cb'); if (cb) {
    cb.hidden = false;
    g('f8cb-dev').checked = auto;
    const e = g('f8cb-etat'); e.className = 'pastille f8cb-etat' + (emet ? ' tx' : arme ? ' arme' : '');
    e.textContent = emet ? (X.simule ? 'TX simulée' : 'TX') : arme ? 'message en attente' : auto ? (A.pause ? 'AUTO EN PAUSE' : X.etape !== 'REPOS' && X.partenaire ? 'QSO ' + X.partenaire : 'en attente') : 'un clic = un message';
    txt('f8cb-msg', X.enCours ? X.enCours.texte : X.arme && X.armeTexte ? X.armeTexte : X.partenaire ? 'prochain : ' + ((X.messages[X.prochain - 1] || {}).texte || '—') : '');
  } }
  g('f8tx-auto').classList.toggle('ouvert', auto);
  { const pz = f8txPauseTexte(X); ['f8cb', 'f8tx'].forEach(k => { const e = g(k + '-pause'); if (e) { e.hidden = !pz; txt(k + '-pause-r', pz); } }); }
  { const et = document.querySelector('.f8tx-etat'); if (et) et.title = et.textContent; }
  { const oa = g('f8tx-o-auto'); oa.classList.toggle('actif-tx', auto && !A.pause); txt('f8tx-o-auto-t', auto ? (A.pause ? 'Auto · pause' : 'AUTO · EN MARCHE') : 'Auto'); }
  const nv = (id, x) => { const e = g(id); if (e && document.activeElement !== e) e.value = String(x); };
  g('f8tx-acp').checked = !!A.cqPays; g('f8tx-acc').checked = !!A.cqCarre; g('f8tx-ant').checked = !!X.anticipe;
  f8txAttenteRend(X);
  g('f8tx-reste').checked = !!A.reste; g('f8tx-ar').checked = !!A.reponse; g('f8tx-ae').checked = !!A.enchaine; g('f8tx-cqr').checked = !!A.cqRepete; if (document.activeElement !== g('f8tx-cqmot')) g('f8tx-cqmot').value = A.cqMot || '';
  nv('f8tx-re', A.reessais); nv('f8tx-cqmax', A.cqMax); nv('f8tx-tunes', A.tuneS); nv('f8tx-amax', A.max);
  txt('f8tx-guet-etat', A.guet ? 'guet : ' + A.guet + (A.guetLocator ? ' (locator)' : '') + ' — répond une fois' : '');
  txt('f8tx-auto-etat', auto && A.pause ? '' : auto ? A.compte + '/' + A.max + ' messages automatiques' + (A.cqRestant ? ' · ' + A.cqRestant + ' CQ à renvoyer' : '') : (A.raison ? 'Automatisme coupé : ' + A.raison : ''));
  g('f8tx-tune').disabled = arme || emet;
  const st = g('f8tx-statut');
  if (X.erreur && !arme) { st.style.color = 'var(--rose)'; txt('f8tx-statut', X.erreur); }
  else if (!arme && X.refus) { st.style.color = 'var(--ambre)'; txt('f8tx-statut', 'Émission impossible pour l’instant : ' + X.refus); }
  else {
    st.style.color = '';
    const n = X.prochaineMs ? Math.max(0, Math.ceil((X.prochaineMs - Date.now()) / 1000)) : null;
    txt('f8tx-statut', emet ? 'Envoi : ' + X.enCours.texte + ' sur ' + X.enCours.hz + ' Hz' + (X.simule ? ' (démonstration : rien n’est émis)' : '')
      : arme ? (n != null ? 'Ce message part dans ' + n + ' s (créneau ' + (X.pair ? 'pair' : 'impair') + '), une seule fois' : 'en attente de son créneau') + (X.simule ? ' · démonstration : émission simulée' : '')
      : (X.raison ? X.raison : 'Réception seule : rien n’est émis.'));
  }
  g('f8tx-barre').hidden = !emet;
  if (X.enCours) g('f8tx-progres').style.width = Math.round(X.enCours.progres * 100) + '%';
  // The contact.
  const q = g('f8tx-qso');
  const lui = X.partenaire ? '<b>' + esc(X.partenaire) + '</b>' + (X.sonCarre ? ' ' + esc(X.sonCarre) : '') : '';
  q.innerHTML = (X.etape === 'REPOS' && !lui) ? 'Double-clic sur une ligne décodée (ou ↩) pour répondre.'
    : esc(X.etapeTexte) + (lui ? ' · ' + lui : '') + (X.rapportEnvoye ? ' · envoyé ' + esc(X.rapportEnvoye) : '') + (X.rapportRecu ? ' · reçu ' + esc(X.rapportRecu) : '') +
      (X.dernier ? '<br><span class="petit">' + esc(X.dernier) + '</span>' : '');
  // The six messages: rebuilt when they change, an input being typed in kept.
  const cle = JSON.stringify([X.messages.map(m => m.texte + m.type), X.prochain, X.enCours && X.enCours.tx]);
  if (cle !== f8txVu) {
    f8txVu = cle;
    const actif = document.activeElement && document.activeElement.id && document.activeElement.id.indexOf('f8tx-m') === 0 ? document.activeElement.id : '';
    g('f8tx-msgs').innerHTML = X.messages.map(m => '<div class="f8tx-ligne' + (m.n === X.prochain ? ' suivant' : '') + (X.enCours && X.enCours.tx === m.n ? ' envoi' : '') + '">' +
      '<label title="Tx' + m.n + '">Tx' + m.n + '</label>' +
      '<input type="text" id="f8tx-m' + m.n + '" value="' + escA(m.texte) + '" placeholder="' + escA(m.genere || (m.n === 6 ? 'CQ …' : 'choisir une station')) + '" onchange="f8txEdite(' + m.n + ', this.value)" spellcheck="false" autocomplete="off">' +
      '<span class="f8tx-type' + (m.type === 'impossible' ? ' non' : '') + '">' + esc(m.type === 'impossible' ? 'non codable' : m.type) + '</span></div>').join('');
    if (actif && g(actif)) g(actif).focus();
  }
  ftvPastillesTx(X);
  const val = (id, x) => { const e = g(id); if (e && document.activeElement !== e) e.value = String(x); };
  val('f8tx-hz', X.hz); val('f8tx-pair', X.pairCq ? '1' : '0'); val('f8tx-niv', X.niveau);
  g('f8tx-tient').checked = !!X.tient; if (g('f8tx-suit')) g('f8tx-suit').checked = !!X.suit; g('f8tx-rrr').checked = !!X.rrr;
  // The rig's data mode: switched by SatMe on an IC-9700 when ticked; otherwise the rig's menus decide.
  g('f8tx-donnees').checked = !!X.donnees;
  g('f8tx-noter-auto').checked = X.noterAuto !== false; txt('f8tx-noter-etat', X.dernierNote || '');
  { const m = g('f8tx-mode'); if (m) m.innerHTML = X.modePoste ? esc('poste : ' + X.modePoste + (X.donneesActif ? ' ✓' : '')) + (X.phonie
      ? ' <button onclick="f8txPost(\'phonie=0\')" title="Remet le mode données et l’écoute FT4">↩ Reprendre FT4</button>'
      : X.donneesActif ? ' <button onclick="phonieChoix(1)" title="Pour parler : relâche le mode données (FT4 en pause)">🎙 Phonie</button>' : '') : ''; }
  txt('f8tx-donnees-aide', !X.donneesPossible
      ? 'Ce poste : mode données non commuté par SatMe (IC-9700 seulement) ; régler DATA OFF MOD = USB (ou MIC,USB) pour que la BLU prenne le son USB.'
    : X.donnees
      ? 'USB-D pendant l’envoi d’un message, mode d’avant remis ensuite ; sur le poste : DATA MOD = USB (LAN par le réseau).'
      : 'Mode données coupé : SatMe ne touche pas au mode ; régler DATA OFF MOD = USB (ou MIC,USB) sur l’IC-9700.');
  txt('f8tx-niv-v', X.niveau + ' dB');
  // The rig's menus read (IC-9700, read only): a warning when they cannot carry SatMe's sound; the level setting.
  { const M = X.menusPoste || {}, R = X.reglageNiveau || {};
    const av = g('f8tx-menus-av'); av.hidden = !M.avertissement; av.textContent = M.avertissement ? '⚠ ' + M.avertissement : '';
    g('f8tx-regle').hidden = !R.possible;
    g('f8tx-regle-b').disabled = arme || emet || !!R.actif || !!R.remise;
    txt('f8tx-regle-etat', R.actif ? 'réglage en cours : ' + ((R.etapes || []).slice(-1)[0] || '') + (R.phase === 'emission' ? ' ' + Math.round(R.niveauDb) + ' dB' : '') : (R.message || '')); g('f8tx-regle-etat').style.color = R.actif || R.ok !== false ? '' : 'var(--ambre)';
    if (/ne module pas/.test(R.message || '') && typeof asonLien === 'function') g('f8tx-regle-etat').insertAdjacentHTML('beforeend', ' ' + asonLien(2)); }
  // The stations calling me, the last minutes: answered with one click (sent once, at the next slot).
  // Only those still waiting: the engine's own pile (callers not yet dealt with) when it is on, and never a station whose last
  // message is a closing one (RR73, 73): the contact is done, it must not stay in the list.
  const pileOn = X.pile && !X.pile.ignore;
  const baseDe = c => String(c || '').toUpperCase().split('/').reduce((a, b) => b.length > a.length ? b : a, '');
  const encore = pileOn ? new Set((X.pile.appelants || []).map(a => baseDe(a.indicatif))) : null;
  const clos = e => /(^|\s)(RR73|73)$/.test(String(e.texte || '').trim());
  const lm = (typeof H !== 'undefined' && H && H.entendus) ? H.entendus.filter(e => e.moi && e.de && Date.now() - e.t < 300000 && !clos(e) && (!encore || encore.has(baseDe(e.de)))) : [];
  const vus = new Set(); f8txMoi = lm.filter(e => !vus.has(e.de) && vus.add(e.de)).slice(0, 4);
  const pm = g('f8tx-moi'); pm.hidden = !f8txMoi.length;
  pm.innerHTML = f8txMoi.length ? '<div class="petit"><b>📨 On m’appelle</b></div>' + f8txMoi.map((e, i) => '<div class="l"><b>' + esc(e.de) + '</b><span class="petit">' + (e.db > 0 ? '+' : '') + e.db + ' dB · ' + e.hz + ' Hz</span><span class="t">' + esc(e.texte) +
    '</span><button onclick="f8txRepondMoi(' + i + ')" title="Répondre à cette station : un message, au prochain créneau">↩ Répondre</button></div>').join('') : '';
  // Our message heard back on the downlink (a satellite): the uplink works, and where it landed.
  const ec = X.echo, sat = X.ou && X.ou.satellite;
  txt('f8tx-echo', ec ? '✓ écho reçu : ' + (ec.db > 0 ? '+' : '') + ec.db + ' dB, ' + (ec.ecartHz > 0 ? '+' : '') + ec.ecartHz + ' Hz' :
    (sat && X.dernierEnvoi ? 'pas d’écho décodé pour le dernier message' : ''));
  // The pass: how long the satellite stays, in our slots.
  const lo = g('f8tx-los');
  if (X.losMs && X.dureeMs) {
    const rest = Math.max(0, X.losMs - Date.now()), n = Math.floor(rest / (2 * X.dureeMs));
    txt('f8tx-los', 'LOS dans ' + Math.floor(rest / 60000) + ' min ' + Math.floor(rest / 1000) % 60 + ' s · ' + n + ' créneau' + (n > 1 ? 'x' : '') + ' d’émission');
    lo.classList.toggle('alerte', n < 2);
  } else { txt('f8tx-los', ''); lo.classList.remove('alerte'); }
  const h = X.horloge;
  txt('f8tx-horloge', h == null ? 'Horloge : pas encore lue (il faut quelques décodages)' : 'Horloge : ' + (h > 0 ? '+' : '') + String(h).replace('.', ',') + ' s ' +
    (Math.abs(h) <= X.horlogeMax ? '✓' : '✗ au-delà de ±' + String(X.horlogeMax).replace('.', ',') + ' s : émission refusée'));
  const o = X.ou || {};
  txt('f8tx-ou', o.satellite ? o.satellite + (o.monteeHz ? ' · montée ' + f8txMhz(o.monteeHz) + ' MHz' + (o.inverse ? ' (inversé, LSB)' : '') : '') +
    (o.descenteHz ? ' · revient à ' + f8txMhz(o.descenteHz) + ' MHz' : '') : 'Terrestre : sur la fréquence du poste, à ' + X.hz + ' Hz au-dessus de son cadran (USB)');
  // The contact to note, once.
  const n = X.aNoter, nk = n ? n.indicatif + n.t : '';
  g('f8tx-noter').hidden = !n;
  if (n && nk !== f8txNoteVu) {
    f8txNoteVu = nk;
    g('f8tx-nc').value = n.indicatif; g('f8tx-nl').value = n.carre; g('f8tx-nrs').value = n.rs; g('f8tx-nrr').value = n.rr; g('f8tx-nn').value = X.mode;
    txt('f8tx-n-titre', 'avec ' + n.indicatif + ' en ' + X.mode + (n.satellite ? ' par ' + n.satellite + ' (mode de propagation SAT)' : ' (terrestre)') + ' : vérifier puis noter');
    txt('f8tx-n-etat', '');
  }
  if (typeof dessineCascade === 'function' && f8Lignes.length) dessineCascade();
}
// The contact under way and the pile-up (f8q-): shown from what the server says; the buttons only ask (the same rules as a click).
let f8qPile = [];
function f8qFlag(iso) { return iso ? '<span class="fi-sat" title="' + escA(iso) + '">' + esc(iso.length === 2 ? iso : '') + '</span>' : ''; }
// The partner's QRZ record (once per partner, not at each refresh): the server keeps it, the photo comes through it. Values with textContent only.
let f8qQrzPour = '', f8qQrzSeq = 0;
function f8qQrz(ind) {
  const d = g('f8q-qrz'); if (!d) return;
  const base = (ind || '').toUpperCase().replace(/[^A-Z0-9\/]/g, '');
  if (base === f8qQrzPour) return;
  f8qQrzPour = base;
  const seq = ++f8qQrzSeq, t = g('f8q-qrz-t'), img = g('f8q-qrz-img');
  img.hidden = true; img.removeAttribute('src'); t.textContent = '';
  d.hidden = !base; if (!base) return;
  fetch('/api/qrz/fiche?indicatif=' + encodeURIComponent(base)).then(r => r.json()).then(F => {
    if (seq !== f8qQrzSeq) return;
    if (!F.ok) { t.textContent = F.sansCompte ? 'Fiche QRZ : identifiants QRZ à saisir dans les réglages' : 'Fiche QRZ : ' + (F.raison || 'indisponible'); if (F.sansCompte) d.open = false; return; }
    const l = [[F.prenom, F.nom].filter(x => x).join(' '), [F.qth, F.etat].filter(x => x).join(', '), F.pays, F.carre ? 'locator ' + F.carre : '',
      (F.zoneCq ? 'CQ ' + F.zoneCq : '') + (F.zoneItu ? ' ITU ' + F.zoneItu : ''),
      [F.lotw ? 'LoTW' : '', F.eqsl ? 'eQSL' : '', F.qslPapier ? 'QSL papier' : '', F.qslManager ? 'QSL via ' + F.qslManager : ''].filter(x => x).join(' · ')].filter(x => x.trim());
    t.textContent = '';
    l.forEach(x => { const s = document.createElement('div'); s.textContent = x; t.appendChild(s); });
    const a = document.createElement('a'); a.href = 'https://www.qrz.com/db/' + encodeURIComponent(F.indicatif); a.target = '_blank'; a.rel = 'noopener noreferrer'; a.textContent = 'Ouvrir sur qrz.com'; t.appendChild(a);
    if (F.photo) { img.onerror = () => { img.hidden = true; }; img.onload = () => { img.hidden = false; }; img.src = '/api/qrz/photo?indicatif=' + encodeURIComponent(F.indicatif); }
  }).catch(() => { if (seq === f8qQrzSeq) t.textContent = ''; });
}
function f8qRend(X) {
  const carte = g('f8q-carte'); if (!carte) return;
  const enCours = X.etape && X.etape !== 'REPOS' && (X.partenaire || X.etape === 'CQ');
  carte.hidden = !enCours;
  const maintenant = Date.now();
  if (enCours) {
    const idx = { CQ: 0, APPEL: 1, RAPPORT: 2, R_RAPPORT: 3, RR73: 4, FIN73: 4, FINI: 5 }[X.etape];
    const ia = X.partenaireInfo || {};
    txt('f8q-ind', X.partenaire || 'CQ ' + (X.moi || ''));
    g('f8q-drap').innerHTML = ia.iso ? ' ' + esc(ia.iso) : '';
    txt('f8q-info', ['étape ' + Math.min(idx + 1, 5) + '/5', X.sonCarre, ia.pays, ia.km != null ? ia.km + ' km' : '', ia.nouveauPays ? '★ nouveau pays' : '', ia.nouveauCarre ? 'nouveau carré' : '', ia.deja ? 'déjà contacté' : '',
      X.rapportEnvoye ? 'envoyé ' + X.rapportEnvoye : '', X.rapportRecu ? 'reçu ' + X.rapportRecu : ''].filter(x => x).join(' · '));
    const tx = g('f8q-tx');
    tx.className = 'pastille ' + (X.emet && !X.simule ? 'tx' : X.simule ? 'sim' : '');
    tx.textContent = X.emet ? (X.simule ? 'émission simulée : rien ne part' : 'ÉMISSION') : X.arme ? (X.simule ? 'simulation · en attente de son créneau' : 'message prêt · en attente de son créneau') : X.simule ? 'simulation' : 'réception';
    [...g('f8q-frise').children].forEach((li, k) => {
      li.classList.toggle('fait', k < idx || (k === 5 && X.etape === 'FINI' && !X.aNoter));
      li.classList.toggle('ici', k === idx && !(k === 5 && !X.aNoter && X.etape === 'FINI'));
      li.classList.toggle('tx', k === idx && !!X.emet && !X.simule);
    });
    // The message shown is the one that goes: the armed one is fixed at the click, whatever is heard since.
    const m = X.enCours ? X.enCours.texte : X.arme && X.armeTexte ? X.armeTexte : ((X.messages || [])[X.prochain - 1] || {}).texte || '';
    txt('f8q-msg', m || (X.etape === 'FINI' ? '(contact terminé)' : '—'));
    const n = X.prochaineMs ? Math.max(0, (X.prochaineMs - maintenant) / 1000) : null;
    txt('f8q-dans', X.emet ? 'part en ce moment' : X.arme ? (n != null ? 'part dans ' + Math.ceil(n) + ' s (créneau ' + (X.pair ? 'pair' : 'impair') + ')' : 'en attente de son créneau') : m ? 'rien ne part tant que tu ne cliques pas (ou que l’émission automatique est cochée)' : '');
    g('f8q-barre-b').hidden = !(X.arme && n != null);
    if (n != null) g('f8q-barre').style.width = Math.round(100 * Math.max(0, Math.min(1, 1 - n * 1000 / (X.dureeMs || 15000)))) + '%';
    const A = X.auto || {};
    let etat = '';
    if (X.dernierRetourMs) { const ago = Math.round((maintenant - X.dernierRetourMs) / 1000); etat = 'la station a répondu il y a ' + (ago < 60 ? ago + ' s' : Math.round(ago / 60) + ' min') + ' (' + Math.round(ago * 1000 / (X.dureeMs || 15000)) + ' créneau(x))'; }
    else if (X.etape !== 'CQ') etat = 'pas encore de réponse de la station';
    else etat = 'personne n’a encore répondu au CQ';
    if (X.essais) etat += ' · ' + X.essais + ' répétition(s) du message' + (A.reessais ? ' sur ' + A.reessais + ' permises' : '');
    if (A.marche && A.reessais && X.essais >= A.reessais && X.etape !== 'CQ') etat += ' · ⚠ la station ne répond plus : l’automatique n’insistera pas';
    const raison = (!X.arme && X.refus) ? 'émission impossible : ' + X.refus : (A.raison ? 'automatisme coupé : ' + A.raison : (X.raison || X.dernier || ''));
    txt('f8q-etat', etat + (raison ? ' — ' + raison : ''));
  }
  // Written to the log lately (by the automatic note, by hand, or in the log itself): out of the lists of callers, said here.
  { const N = X.notes || [], hh = t => { const d = new Date(t); return String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0'); };
    g('f8q-notes').textContent = N.length ? 'Noté : ' + N.map(n => n.ind + ' ' + hh(n.t)).join(' · ') : ''; }
  // The pile-up: who is calling, best first.
  const P = X.pile || {}, L = P.appelants || [];
  f8qPile = L;
  const pile = g('f8q-pile'); pile.hidden = !(L.length || (P.fins || []).length || enCours);
  txt('f8q-pile-n', L.length ? L.length + ' station(s) : la première est la meilleure selon les critères cochés' : 'personne n’appelle pour l’instant');
  const crit = g('f8q-crit');
  if (crit && !crit.contains(document.activeElement)) {
    crit.innerHTML = (P.tous || []).map(c => '<label class="petit"><input type="checkbox" ' + ((P.criteres || []).includes(c.id) ? 'checked ' : '') + 'onchange="f8qCrit()" data-c="' + c.id + '"> ' + esc(c.libelle) + '</label>').join('') +
      '<label class="petit" title="Les stations déjà au carnet ne sont plus proposées (sinon elles passent en dernier)"><input type="checkbox" id="f8q-ign" ' + (P.ignore ? 'checked ' : '') + 'onchange="f8txPost(\'pileIgnore=\' + (this.checked ? 1 : 0))"> ignorer les déjà contactés</label>' 
  }
  g('f8q-lignes').innerHTML = L.length ? '<table><tr><th>#</th><th>Station</th><th>Locator</th><th>Pays</th><th>km</th><th>dB</th><th>reste (LOS)</th><th>depuis</th><th></th></tr>' + L.map((l, i) => {
    const r = l.restantS, cl = r == null ? '' : r < 60 ? 'rouge' : r < 300 ? 'ambre' : 'vert';
    const rs = r == null ? '—' : Math.floor(r / 60) + ':' + String(r % 60).padStart(2, '0');
    return '<tr class="' + (i === 0 ? 'premier ' : '') + (l.deja ? 'deja ' : '') + (l.choisi ? 'choisi' : '') + '"><td>' + l.rang + '</td><td><b>' + esc(l.indicatif) + '</b>' +
      (l.nouveauPays ? '<span class="f8q-tag nouveau" title="Pays jamais contacté">pays</span>' : '') + (l.nouveauCarre ? '<span class="f8q-tag carre" title="Carré jamais contacté">carré</span>' : '') + (f8txOccupe(l.indicatif) ? '<span class="f8q-tag deja" title="En plein contact avec une autre station : Répondre met l’appel en attente de la fin de ce contact">en contact avec ' + esc(f8txOccupe(l.indicatif)) + '</span>' : '') + (ftvDeja(l.indicatif) ? '<span class="f8q-tag passage" title="Déjà contacté ou appelé sur ce passage : un clic sur Répondre demande confirmation">✓ déjà ce passage</span>' : l.deja ? '<span class="f8q-tag deja">✓ déjà</span>' : '') +
      '</td><td>' + esc(l.locator) + '</td><td>' + esc(l.pays) + '</td><td>' + (l.km != null ? l.km : '') + '</td><td>' + l.snr + '</td><td class="reste ' + cl + '">' + rs + '</td><td>' + Math.round(l.depuisMs / 1000) + ' s</td>' +
      '<td><button onclick="f8qRepondAppelant(' + i + ')" title="Répondre à cette station : un message, au prochain créneau (comme un double-clic)">Répondre</button></td></tr>';
  }).join('') + '</table>' : '';
  const F = P.fins || [];
  g('f8q-fins').innerHTML = F.length ? '<div class="petit" title="Des stations qui viennent de finir un contact : elles seront libres au créneau suivant">Tail-ending : ' + F.map(f => '<button onclick="f8txDemarre(\'appelle=\' + enc(\'' + f.indicatif.replace(/[^A-Z0-9\/]/g, '') + '\') + \'&loc=\' + enc(\'' + (f.locator || '').replace(/[^A-Z0-9]/g, '') + '\'))" title="Appeler ' + escA(f.indicatif) + ' (il vient de finir un contact) : un message, au prochain créneau">' + esc(f.indicatif) + '</button>').join(' ') + '</div>' : '';
}
function f8qCrit() { f8txPost('pile=' + [...document.querySelectorAll('#f8q-crit input[data-c]:checked')].map(e => e.dataset.c).join(',')); }
function f8qRepondAppelant(i) {
  const l = f8qPile[i], X = F8TX; if (!l || !X) return;
  f8txDemarre('repond=' + enc(l.texte) + '&de=' + enc(l.indicatif) + '&a=' + enc(X.moi || '') + '&loc=' + enc(l.locator || '') + '&db=' + l.snr + '&hz=' + l.hz + '&t=' + l.tranche);
}
function f8qAbandon() { f8txPost('abandon=1'); }
function f8qSuivant() { f8txDemarre('suivant=1'); }
function f8qRepete() { if (F8TX && !F8TX.arme) f8txDemarre('actif=1'); }
function f8q73() { f8txPost('tx=5').then(() => f8txDemarre('actif=1')); }
// The TX frequency on the waterfall: the band it will take, red while sending.
function f8txMarque(x, X, h) {
  const t = F8TX; if (!t || !t.hz) return;
  const x0 = X(t.hz), x1 = X(t.hz + (t.largeur || 50));
  x.fillStyle = ftvCol('tx', t.emet ? .35 : .16); x.fillRect(x0, 0, Math.max(2, x1 - x0), h);
  x.strokeStyle = ftvCol('tx'); x.setLineDash([]); x.beginPath(); x.moveTo(x0, 0); x.lineTo(x0, h); x.stroke();
  x.font = 'bold 11px Drapeaux,system-ui';
  { const s = 'TX ' + t.hz + ' Hz'; x.fillStyle = ftvCol('s2', .88); x.fillRect(x0 + 1, 29, x.measureText(s).width + 6, 15); x.fillStyle = ftvCol('tx'); x.fillText(s, x0 + 3, 40); }
  // Our own last message heard again: the RX mark, in the same column as TX once the frequency is aligned.
  if (t.echo && t.echo.hz) {
    const r0 = X(t.echo.hz); x.strokeStyle = ftvCol('rx'); x.setLineDash([4, 3]); x.beginPath(); x.moveTo(r0, 0); x.lineTo(r0, h); x.stroke(); x.setLineDash([]);
    const s = 'RX ' + t.echo.hz + ' Hz'; x.fillStyle = ftvCol('s2', .88); x.fillRect(r0 + 1, 43, x.measureText(s).width + 6, 15); x.fillStyle = ftvCol('rx'); x.fillText(s, r0 + 3, 54);
  }
}
// The decoded lines: a double-click answers.
g('8-liste').addEventListener('dblclick', ev => {
  const tr = ev.target.closest('tr[data-i]'); if (!tr || !f8txLignes) return;
  f8txRepond(f8txLignes[+tr.dataset.i]);
});
// Alt+1 … Alt+6 choose Tx1 … Tx6 (only choose: nothing is sent), on the FT8/FT4 view.
document.addEventListener('keydown', e => {
  if (!e.altKey || e.ctrlKey || e.metaKey || !/^[1-6]$/.test(e.key) || g('v-ft8').hidden) return;
  const el = document.activeElement; if (el && /^(INPUT|TEXTAREA|SELECT)$/.test(el.tagName) && el.type !== 'radio' && el.type !== 'checkbox') return;
  e.preventDefault(); f8txChoisit(+e.key);
});
// Échap = STOP only while something is on the air or about to be (armed, sending, a level setting, a test): the box merely ticked is not
// a reason, and an Échap that closes a window (a dialog open, a popup that took the key) is not a stop. On 14/12 an Échap anywhere
// paused the automation silently (no message), the box still ticked.
function f8txEchapArrete(e, X) {
  if (!e || e.key !== 'Escape' || e.defaultPrevented || !X) return false;
  // The level setting and the test run inside the sound windows: Échap there still stops them.
  const reglage = !!((X.reglageNiveau && X.reglageNiveau.actif) || (X.sonTx && X.sonTx.testSon && X.sonTx.testSon.actif));
  if (document.querySelector('dialog[open]')) return reglage;
  return !!(X.arme || X.emet || reglage);
}
document.addEventListener('keydown', e => { if (f8txEchapArrete(e, F8TX)) f8txArret(); });
// ------------------------------------------------------------------ the sound sent (f8niv-) and « Réglage du son d'émission » (f8son-)
var F8NIV = null, f8nivVol = false;
// SatMe's level: −60..0 dBFS across the bar; the rig's meters: their own 0..255 scale.
function f8nivPc(k, x) { return k === 's' ? Math.max(0, Math.min(100, (x + 60) * 100 / 60)) : Math.max(0, Math.min(100, x * 100 / 255)); }
function f8nivZone(k, x, N) {
  if (x == null) return 'faible';
  if (k === 's') return x < -40 ? 'faible' : x <= -6 ? 'bon' : x <= -1 ? 'fort' : 'trop';
  // ALC: moving from 12, the rig's ALC zone ends at 120 (IC-9700). Po: nothing while SatMe sends is the fault looked for.
  if (k === 'a') return x < 12 ? 'faible' : x <= 120 ? 'bon' : 'trop';
  return x <= 2 ? (N && N.creteDb != null && N.creteDb > -50 ? 'trop' : 'faible') : 'bon';
}
function f8nivBarre(i, u, k, x, crete, N) {
  if (!i) return;
  i.style.width = x == null ? '0%' : f8nivPc(k, x) + '%';
  i.className = 'z-' + f8nivZone(k, k === 's' ? crete : x, N);
  if (u) { u.hidden = crete == null; if (crete != null) u.style.left = f8nivPc('s', crete) + '%'; }
}
function f8nivTexte(N) {
  if (!N) return '';
  const lu = N.metresLisibles;
  return 'son ' + (N.creteDb == null ? '—' : 'crête ' + N.creteDb + ' dBFS, moyenne ' + N.rmsDb + ' dBFS') +
    ' · ALC ' + (N.alc == null ? (lu ? '…' : 'non lu') : N.alc + '/255') + ' · Po ' + (N.po == null ? (lu ? '…' : 'non lu') : N.po + '/255');
}
function f8nivGrand(id, N) {
  const e = g(id); if (!e) return;
  const lu = N && N.metresLisibles;
  const ligne = (nom, k, x, crete, v, titre) => '<span title="' + escA(titre) + '">' + nom + '</span><span class="barre' + (k === 's' ? ' zones' : '') + '"><i class="z-' + f8nivZone(k, k === 's' ? crete : x, N) +
    '" style="width:' + (x == null ? 0 : f8nivPc(k, x)) + '%"></i>' + (k === 's' && crete != null ? '<u style="left:' + f8nivPc('s', crete) + '%"></u>' : '') + '</span><span class="v' + (v === 'non lu' ? ' nl' : '') + '">' + v + '</span>';
  const n = N || {};
  const h = ligne('Son de SatMe', 's', n.rmsDb, n.creteDb, n.creteDb == null ? (N ? '—' : 'au repos') : n.creteDb + ' / ' + n.rmsDb + ' dBFS', 'Le son que SatMe envoie à la carte : barre = moyenne (RMS), trait = crête. Vert : bon ; orange : fort ; rouge : écrête.') +
    ligne('ALC du poste', 'a', n.alc, null, n.alc == null ? (lu ? '—' : 'non lu') : n.alc + '/255', 'L’ALC de l’IC-9700 : elle doit juste bouger (vert) ; rouge : trop de son.') +
    ligne('Puissance Po', 'p', n.po, null, n.po == null ? (lu ? '—' : 'non lu') : n.po + '/255', 'La puissance de sortie lue sur le poste. Rouge : rien ne sort alors que SatMe envoie du son.');
  if (e.innerHTML !== h) e.innerHTML = h;
}
function f8nivRend(N) {
  const c = g('f8niv');
  if (c) {
    const on = !!(N && (N.emet || N.reglage || N.test));
    c.hidden = !on;
    if (on) {
      f8nivBarre(g('f8niv-s'), g('f8niv-sc'), 's', N.rmsDb, N.creteDb, N);
      f8nivBarre(g('f8niv-a'), null, 'a', N.alc, null, N);
      f8nivBarre(g('f8niv-p'), null, 'p', N.po, null, N);
      c.title = f8nivTexte(N);
    }
  }
  f8nivGrand('f8niv-t', N); if (g('f8son-dlg').open) f8nivGrand('f8niv-d', N);
}
// Ten times a second while something sounds (a message, Tune, the setting, the test); nothing asked otherwise.
async function f8nivTic() {
  if (f8nivVol || document.hidden) return;
  const X = F8TX, R = X && X.reglageNiveau, T = X && X.sonTx && X.sonTx.testSon;
  const actif = !!(X && (X.emet || (R && R.actif) || (T && T.actif)));
  if (!actif && !F8NIV) return;
  f8nivVol = true;
  try { F8NIV = await (await fetch('api/ft8/tx?niv=1')).json(); } catch (x) { F8NIV = null; }
  f8nivVol = false;
  if (F8NIV && !(F8NIV.emet || F8NIV.reglage || F8NIV.test) && !actif) F8NIV = null;
  f8nivRend(F8NIV);
}
setInterval(f8nivTic, 100);
function f8sonOuvre() { const d = g('f8son-dlg'); if (d.parentNode !== document.body) document.body.appendChild(d); if (!d.open) d.showModal(); f8nivGrand('f8niv-d', F8NIV); f8sonRend(F8TX); f8sonVerifie(); }
function f8sonFerme() { g('f8son-dlg').close(); }
// Escape in the dialog stops a transmission (the page's rule) but never just closes the dialog over a test.
g('f8son-dlg').addEventListener('cancel', e => { const T = F8TX && F8TX.sonTx && F8TX.sonTx.testSon; if (T && T.actif) e.preventDefault(); });
function f8sonVerifie() { f8txPost('verifieSon=1'); }
function f8sonTeste() {
  if (!confirm('Tester en émission : SatMe va émettre de courtes salves (Tune, 10 s au plus chacune, 30 s en tout), avec les garde-fous du Tune (puissance maximale, minuterie, STOP, Échap).\n\nS’il n’y a pas de puissance, SatMe corrige une chose à la fois et réessaie : la carte de sortie, le volume de la carte, USB MOD Level (50 %), puis le niveau. « Remettre comme avant » défait tout.\n\nÉmettre maintenant ?')) return;
  f8txDemarre('testeSon=1', true);
}
async function f8sonCorrige(a, question) { if (question && !(await msgDemande(question))) return; f8txPost('corrigeSon=' + a); }
var F8SON_DATAMOD = ['MIC', 'ACC', 'MIC,ACC', 'USB', 'MIC,USB', 'LAN'];
var F8SON_ACTIONS = {
  carte: ['Prendre la carte du poste', 'Envoyer le son à la carte du poste retrouvée par son nom ? (rien n’est émis)'],
  mixer: ['Volume à 80 %, actif', 'Mettre le volume de la carte à 80 % et le rendre actif ? (rien n’est émis)'],
  usbmod: ['Régler le niveau (émet)', '']
};
function f8sonRend(X) {
  const d = g('f8son-dlg'); if (!d || !d.open || !X) return;
  const S = X.sonTx || {}, D = S.diag || {}, T = S.testSon || {}, M = X.menusPoste || {}, R = X.reglageNiveau || {};
  const emet = !!X.emet || !!R.actif || !!T.actif;
  const et = g('f8son-etat'); et.className = 'pastille' + (emet ? ' tx' : '');
  et.textContent = T.actif ? 'TEST EN ÉMISSION · ' + Math.round((T.emisMs || 0) / 1000) + ' s / ' + Math.round((T.capMs || 30000) / 1000) + ' s' : R.actif ? 'réglage du niveau (émission)' : X.emet ? (X.simule ? 'TX simulée' : 'ÉMISSION') : 'réception : rien n’est émis';
  g('f8son-stop').disabled = !emet && !X.arme;
  g('f8son-test').disabled = emet || !!X.arme || !!R.remise;
  g('f8son-remet').disabled = !!T.actif || !(T.changements && T.changements.length) && T.phase !== 'fini';
  // The values that make the chain, as read.
  const c = D.carte, m = D.mixer, du = S.dernier;
  const val = [
    ['Niveau de SatMe', X.niveau + ' dBFS (crête)'],
    ['Carte de sortie', c ? (c.nom || 'aucune') + (c.index != null ? ' · carte ALSA ' + c.index : '') : (X.son && X.son.carte) || 'non lue'],
    ['Volume ALSA', m ? m.controle + ' ' + (m.pourcent != null ? m.pourcent + ' %' : '?') + (m.db != null ? ' (' + m.db + ' dB)' : '') + (m.actif === false ? ' · MUET' : '') : 'non lu'],
    ['USB MOD Level', M.usbModLevel != null ? Math.round(M.usbModLevel * 100 / 255) + ' %' : 'non lu'],
    ['DATA MOD', M.dataMod != null ? (F8SON_DATAMOD[M.dataMod] || M.dataMod) : 'non lu'],
    ['Mode du poste', (X.modePoste || 'non lu') + (X.donnees ? ' · « Mode données » coché' : ' · « Mode données » décoché')],
    ['Dernière émission', du ? 'crête ' + (du.creteDb == null ? '—' : du.creteDb + ' dBFS') + ' · Po ' + (du.po == null ? 'non lue' : du.po) + ' · ALC ' + (du.alc == null ? 'non lue' : du.alc) + ' · PTT ' + (du.ptt == null ? 'non lu' : du.ptt ? 'vu' : 'pas vu') : 'aucune depuis le lancement']
  ];
  const vh = val.map(v => '<dt>' + esc(v[0]) + '</dt><dd>' + esc(v[1]) + '</dd>').join('');
  if (g('f8son-val').innerHTML !== vh) g('f8son-val').innerHTML = vh;
  const r = g('f8son-resume');
  r.className = D.premier ? 'ko' : D.resume ? 'ok' : '';
  r.textContent = D.enCours ? 'lecture de la chaîne du son…' : T.message && T.phase === 'fini' ? (T.ok ? '✓ ' : '✗ ') + T.message : D.resume ? (D.premier ? '✗ ' : '✓ ') + D.resume : 'pas encore vérifié';
  const MARQ = { ok: '✓', ko: '✗', non_lu: '?', sans_objet: '–' };
  const lh = (D.maillons || []).map(x => '<li class="' + x.etat + (x.id === D.premier ? ' premier' : '') + '"><span class="m" aria-label="' + escA(x.etat === 'non_lu' ? 'non lu' : x.etat) + '">' + (MARQ[x.etat] || '?') + '</span><span><b>' + esc(x.nom) + '</b> : ' + esc(x.detail) +
    (x.etat === 'ko' && x.action && F8SON_ACTIONS[x.action] ? '<br><button data-a="' + escA(x.action) + '"' + (emet ? ' disabled' : '') + '>' + esc(F8SON_ACTIONS[x.action][0]) + '</button>' : '') + '</span></li>').join('');
  if (g('f8son-liste').innerHTML !== lh) g('f8son-liste').innerHTML = lh;
  const jh = (T.journal || []).map(x => '<li>' + esc(x) + '</li>').join('');
  const j = g('f8son-journal'); if (j.innerHTML !== jh) { j.innerHTML = jh; j.scrollTop = j.scrollHeight; }
}
g('f8son-liste').addEventListener('click', e => {
  const b = e.target.closest ? e.target.closest('button[data-a]') : null; if (!b) return;
  const a = b.dataset.a;
  if (a === 'usbmod') { f8txRegleNiveau(); return; }
  f8sonCorrige(a, (F8SON_ACTIONS[a] || [])[1]);
});
"""
}
