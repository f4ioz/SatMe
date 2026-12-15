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
 * The APRS tab's transmit card: one place to compose what goes out by the ISS digipeater (or the ground) —
 * #APRSThursday's check-in, a message, the position, a status — with the frame as it will go and its length,
 * the next ISS pass, and the messages sent with what became of each (the addressee's « ack » heard back).
 *
 * It sends nothing by itself: it fills the form of the way that is there (the KISS radio's, the IC-9700's
 * « Trafic satellite ») and calls that way's own send — so every guard stays where it is (session armed, a click
 * on this PC's page, 20–30 s between frames, the rig on 145.825 MHz in FM, the PTT's guards). **One click, one frame.**
 */
object AprsEmissionJs {

    const val CSS = """
  .ae-jeudi { margin:4px 0; padding:5px 8px; border-radius:var(--r2); background:var(--s3); font-size:var(--fs-s); }
  .ae-jeudi.actif { border-left:3px solid var(--ambre); }
  .ae-types { display:flex; flex-wrap:wrap; gap:4px; margin:6px 0; }
  .ae-types button { padding:3px 9px; }
  .ae-types button.actif { background:var(--tx); color:#fff; border-color:var(--tx); }
  .ae-modeles label { display:block; padding:2px 0; font-size:var(--fs-s); cursor:pointer; }
  .ae-apercu { display:block; margin:6px 0; padding:4px 6px; background:var(--s1); border-radius:var(--r1); font-family:ui-monospace,Consolas,monospace; font-size:12px; word-break:break-all; }
  .ae-cpt { font-size:var(--fs-xs); color:var(--gris); }
  .ae-cpt.trop { color:var(--rose); font-weight:700; }
  .ae-histo table { width:100%; border-collapse:collapse; font-size:var(--fs-s); }
  .ae-histo td { padding:2px 4px; vertical-align:top; }
  .ae-histo .t { white-space:nowrap; color:var(--gris); }
  .ae-histo .texte { font-family:ui-monospace,Consolas,monospace; word-break:break-word; }
  .aa > summary { color:var(--ambre); font-weight:700; cursor:pointer; margin-top:6px; }
  .aa-dev { display:block; font-weight:700; margin:4px 0; }
  .ae-ok { color:var(--vert); } .ae-att { color:var(--ambre); } .ae-ko { color:var(--rose); }
  /* The contact assistant: my last frame's fate, then the stations of the pass, the ones to answer first. */
  .acq-tete { display:flex; flex-wrap:wrap; align-items:baseline; gap:2px 8px; margin:2px 0 6px; }
  .acq-tete b { white-space:nowrap; font-size:15px; font-weight:900; background:linear-gradient(90deg, #FFD166, #FF9E5E); -webkit-background-clip:text; background-clip:text; color:transparent; }
  .acq-canal { padding:0 9px; border-radius:999px; font-size:11px; line-height:18px; font-weight:800; white-space:nowrap; border:1px solid var(--ok); color:var(--ok); }
  .acq-canal.pris { border-color:var(--warn); color:#10151b; background:var(--warn); }
  .acq-preuve { display:block; margin:0 0 6px; line-height:1.35; }
  .acq-preuve span { color:var(--texte-3); }
  .acq-igates { display:block; margin-top:3px; color:var(--ok); font-weight:700; }
  .acq-envoi { border-radius:var(--r2, 8px); padding:6px 10px; margin-bottom:6px; font-size:var(--fs-s); border:1px solid var(--ligne); background:var(--s1); }
  .acq-envoi.ok { border-color:var(--ok); background:color-mix(in srgb, var(--ok) 12%, var(--s1)); }
  .acq-envoi.att { border-color:var(--warn); background:color-mix(in srgb, var(--warn) 10%, var(--s1)); }
  .acq-envoi b { display:block; font-size:14px; }
  .acq-envoi.ok b { color:var(--ok); } .acq-envoi.att b { color:var(--warn); }
  .acq-envoi code { display:block; font-size:11px; color:var(--texte-2); word-break:break-all; margin-top:2px; }
  .acq-liste { display:flex; flex-direction:column; gap:5px; margin-bottom:8px; }
  .acq-l { display:grid; grid-template-columns:minmax(0,1fr) auto; gap:2px 8px; align-items:center; padding:6px 10px; border-radius:var(--r2, 8px); background:var(--s1); border:1px solid var(--ligne); border-left:4px solid var(--c, var(--ligne-forte)); }
  .acq-l .acq-qui { display:flex; align-items:baseline; gap:6px; flex-wrap:wrap; min-width:0; }
  .acq-l .acq-qui b { font-size:15px; }
  .acq-l .acq-pas { padding:0 8px; border-radius:999px; font-size:11px; line-height:17px; font-weight:800; color:#10151b; background:var(--c, var(--texte-2)); white-space:nowrap; }
  .acq-l .acq-mots { grid-column:1; font-size:var(--fs-s); color:var(--texte-2); overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .acq-l .acq-mots i { font-style:normal; color:var(--texte); }
  .acq-l .acq-act { grid-row:1 / span 2; grid-column:2; display:flex; flex-direction:column; gap:4px; align-items:stretch; }
  .acq-l .acq-act button { padding:3px 10px; border-radius:999px; font-size:var(--fs-s); white-space:nowrap; }
  .acq-l .acq-act .acq-rep { border-color:var(--c, var(--ligne-forte)); color:var(--c, var(--texte)); font-weight:700; }
  .acq-l .acq-act .acq-noter { border:0; color:#10151b; font-weight:800; background:linear-gradient(120deg, #5BD68A, #3FE0C8); }
  .acq-l .acq-fait { font-size:var(--fs-s); color:var(--ok); font-weight:700; text-align:center; }
  .acq-M_APPELLE { --c:#FF7AB6; } .acq-APPELLE_CQ { --c:#5BD68A; } .acq-APPELEE { --c:#FFB454; } .acq-ENTENDUE { --c:#6F8CFF; } .acq-ECHANGE { --c:#3FE0C8; }
  .acq-vide { font-size:var(--fs-s); color:var(--texte-2); padding:6px 2px 8px; }
"""

    const val HTML = """
  <div class="carte" id="ae-carte">
    <div class="acq-tete"><b>Contact par satellite</b><span class="acq-canal" id="acq-canal" hidden></span><span class="petit" id="acq-n"></span></div>
    <div class="acq-envoi" id="acq-envoi" hidden></div>
    <label class="petit acq-preuve" id="acq-preuve-l" hidden title="Une connexion en lecture seule à APRS-IS, ouverte pendant les passages et après un envoi, demande les trames de mon indicatif : celle qui revient avec le nom d’un iGate a été entendue par cette station au sol. Cela indique mon indicatif au serveur APRS-IS ; rien n’y est envoyé d’autre."><input type="checkbox" id="acq-preuve" onchange="acqPreuve(this.checked)"> Preuve d’écoute : chercher sur Internet (APRS-IS) qui a entendu mes trames <span id="acq-preuve-e"></span></label>
    <div class="acq-liste" id="acq-liste"></div>
    <div class="paire"><b>✉ Émettre en APRS</b><span class="pw-aff"></span><span class="pastille coupe" id="ae-voie-p">aucune voie</span></div>
    <div class="ae-jeudi" id="ae-jeudi"></div>
    <div class="petit" id="ae-iss"></div>
    <div class="ae-types" role="group" aria-label="Quoi envoyer">
      <button id="ae-t-jeudi" onclick="aeType('jeudi')" title="Le check-in de #APRSThursday (tous les jeudis, en UTC)">📅 APRS Thursday</button>
      <button id="ae-t-message" onclick="aeType('message')" title="Un message à une station">✉ Message</button>
      <button id="ae-t-position" onclick="aeType('position')" title="Ta position, floue ou exacte, pour cette trame seulement">📍 Position</button>
      <button id="ae-t-statut" onclick="aeType('statut')" title="Une ligne de statut">💬 Statut</button>
    </div>
    <div class="ae-modeles" id="ae-modeles" hidden></div>
    <div class="ligne" id="ae-dest-l" hidden><span class="petit">À</span><input id="ae-dest" placeholder="indicatif" maxlength="9" style="max-width:120px;text-transform:uppercase" oninput="aeApercu()"></div>
    <div class="ligne"><input id="ae-texte" style="flex:1" placeholder="Texte" oninput="aeApercu()" aria-label="Texte"><span class="ae-cpt" id="ae-cpt"></span></div>
    <div class="ligne" id="ae-pos-l" hidden><span class="petit">Position</span>
      <select id="ae-pos" onchange="aeApercu()"><option value="aucune" selected>aucune</option><option value="floue">floue (moins de 500 m)</option><option value="exacte">exacte</option></select>
      <span class="petit">remise à « aucune » après chaque envoi</span></div>
    <div class="ligne"><span class="petit">Par</span>
      <select id="ae-voie" onchange="aeApercu()" aria-label="Voie d'émission"><option value="auto">au choix : la radio qui est là</option><option value="kiss">la radio KISS (TH-D72…)</option><option value="leo">l'IC-9700 (Trafic satellite)</option></select>
      <label class="petit" id="ae-num-l" title="Un numéro : le destinataire répond « ack » et l'accusé s'affiche dans l'historique ci-dessous"><input type="checkbox" id="ae-num" checked onchange="aeApercu()"> numéroté (accusé)</label></div>
    <code class="ae-apercu" id="ae-apercu"></code>
    <div class="ligne"><button class="rouge" id="ae-emet" onclick="aeEmet()">Émettre cette trame</button><span class="petit" id="ae-etat"></span></div>
    <div class="petit aide">Un clic, une trame : rien ne part seul. Le chemin est celui du satellite suivi (ARISS pour l'ISS ; la table est dans l'onglet Radio) ; une trame toutes les 20 à 30 s au plus (le digipeater est partagé par tout un continent). Le jeudi, <b>APRSPH</b> inscrit ton check-in au journal du net sans le rediffuser au groupe : c'est le bon choix par satellite ; <b>ANSRVR</b> le copie à tous les inscrits, sur la radio de chacun.</div>
    <details class="aa" id="aa-carte">
      <summary id="aa-titre">APRS automatique (arrêté)</summary>
      <div class="petit aide">Coché (depuis la page de ce PC seulement), SatMe envoie sans clic, <b>seulement pendant que l'ISS est en l'air</b> (plus de 10° d'élévation), par la voie qui est là (radio KISS ou IC-9700) et avec ses gardes : une trame par minute au plus, jamais vers quelqu'un qui n'a pas écrit le premier. STOP ou la limite le décochent.</div>
      <label class="aa-dev"><input type="checkbox" id="aa-dev" onchange="aaPost('marche=' + (this.checked ? 1 : 0))"> Émission automatique</label>
      <div id="aa-opts" hidden>
        <div class="ligne"><label class="petit" title="Un message numéroté qui t'est adressé reçoit son « ack », une fois, comme APRS le demande"><input type="checkbox" id="aa-ack" onchange="aaPost('ack=' + (this.checked ? 1 : 0))"> Accuser réception des messages numérotés qui me sont adressés</label></div>
        <div class="ligne"><label class="petit" title="Le jeudi (UTC), un seul check-in pendant un passage, vers APRSPH : inscrit au journal du net, pas rediffusé au groupe"><input type="checkbox" id="aa-jeudi" onchange="aaPost('jeudi=' + (this.checked ? 1 : 0))"> Check-in #APRSThursday (une fois le jeudi, vers APRSPH)</label>
          <input id="aa-jt" placeholder="mot du check-in" maxlength="50" style="flex:1;min-width:120px" onchange="aaPost('jt=' + enc(this.value))"></div>
        <div class="ligne"><label class="petit" title="Une ligne de statut pendant le passage, deux fois au plus par passage"><input type="checkbox" id="aa-statut" onchange="aaPost('statut=' + (this.checked ? 1 : 0))"> Statut pendant les passages, toutes les</label>
          <input type="number" id="aa-min" min="5" max="60" style="max-width:52px" onchange="aaPost('min=' + this.value)"><span class="petit">min</span>
          <input id="aa-st" placeholder="QRV via ISS - SatMe" maxlength="60" style="flex:1;min-width:120px" onchange="aaPost('st=' + enc(this.value))"></div>
        <div class="ligne"><span class="petit">Limite</span><input type="number" id="aa-max" min="1" max="50" style="max-width:52px" onchange="aaPost('max=' + this.value)"><span class="petit">trames</span></div>
      </div>
      <div class="petit" id="aa-etat"></div>
    </details>
    <div class="t" style="margin-top:8px">Mes envois</div>
    <div class="ae-histo" id="ae-histo"></div>
  </div>
"""

    const val CODE = """
// ------------------------------------------------------------------ APRS transmit card (api/aprs/emission)
var AE = null, aeDt = 0, aeTypeV = '', aeModele = 'aprsph', aeVu = '';
const aeHeure = t => new Date(t).toISOString().slice(11, 19);
function aeDuree(ms) { const m = Math.max(0, Math.round(ms / 60000)), j = Math.floor(m / 1440), h = Math.floor(m % 1440 / 60); return (j ? j + ' j ' : '') + (h ? h + ' h ' : '') + (m % 60) + ' min'; }
// The ways to send that are there now: the KISS radio connected, the IC-9700's digipeater transmitter chosen.
function aeVoies() { return { kiss: !!(KS && KS.connecte), leo: !!(typeof LEO !== 'undefined' && LEO && LEO.aprs) }; }
function aeVoie() { const c = v('ae-voie'), d = aeVoies(); return c === 'kiss' ? (d.kiss ? 'kiss' : '') : c === 'leo' ? (d.leo ? 'leo' : '') : (d.kiss ? 'kiss' : d.leo ? 'leo' : ''); }
function aeType(t) {
  aeTypeV = t;
  ['jeudi', 'message', 'position', 'statut'].forEach(k => g('ae-t-' + k).classList.toggle('actif', k === t));
  g('ae-modeles').hidden = t !== 'jeudi'; g('ae-dest-l').hidden = t !== 'message'; g('ae-pos-l').hidden = t !== 'position';
  g('ae-num-l').hidden = !(t === 'jeudi' || t === 'message');
  if (t === 'jeudi' && !v('ae-texte') && AE) g('ae-texte').value = AE.defaut;
  g('ae-texte').placeholder = t === 'jeudi' ? 'Ton mot pour le net (lieu, « via ISS »…)' : t === 'message' ? 'Texte du message (67 caractères)' : t === 'position' ? 'Commentaire (facultatif)' : 'Statut (62 caractères)';
  aeModeles(); aeApercu();
}
function aeModeles() {
  if (!AE) return;
  const lib = { aprsph: ['APRSPH', 'journal du net, pas de rediffusion au groupe (recommandé par satellite)'], ansrvr: ['ANSRVR', 'copié à tous les inscrits des 12 dernières heures'],
    garder: ['K HOTG', 'rester inscrit sans prévenir le groupe'], quitter: ['U HOTG', 'se désinscrire quand on ne suit plus le net'] };
  g('ae-modeles').innerHTML = AE.modeles.map(m => '<label><input type="radio" name="ae-m" value="' + m.cle + '"' + (m.cle === aeModele ? ' checked' : '') + ' onchange="aeModele=this.value;aeApercu()"> <b>' + esc(m.dest) + '</b> · <code>' + esc(m.prefixe.trim()) + (m.libre ? ' …' : '') + '</code> <span class="petit">' + esc((lib[m.cle] || ['', ''])[1]) + '</span></label>').join('');
}
// What will go: the addressee, the text, the frame as written.
function aeCompose() {
  const t = aeTypeV, moi = AE ? AE.moi : '', num = g('ae-num').checked && !g('ae-num-l').hidden;
  let dest = '', texte = v('ae-texte'), max = 67, brut = '', ok = true, raison = '';
  if (t === 'jeudi') {
    const m = AE && AE.modeles.find(x => x.cle === aeModele); if (!m) return null;
    dest = m.dest; max = m.libreMax; texte = m.prefixe + (m.libre ? texte.trim() : '').trimEnd();
    if (m.libre && !v('ae-texte')) { ok = false; raison = 'un mot pour le net'; }
    brut = ':' + dest.padEnd(9) + ':' + texte + (num ? '{nn' : '');
  } else if (t === 'message') {
    dest = v('ae-dest').toUpperCase(); max = 67;
    if (!dest) { ok = false; raison = 'à qui ?'; } else if (!texte) { ok = false; raison = 'le message est vide'; }
    brut = ':' + dest.padEnd(9) + ':' + texte + (num ? '{nn' : '');
  } else if (t === 'statut') { max = 62; if (!texte) { ok = false; raison = 'le statut est vide'; } brut = '>' + texte; }
  else if (t === 'position') { const p = v('ae-pos'); max = 43; if (p === 'aucune') { ok = false; raison = 'choisir la position à joindre'; } brut = '=position ' + p + ' ' + texte; }
  else return null;
  return { t, dest, texte, brut, max, ok, raison, num, longueur: t === 'jeudi' ? texte.length : texte.length };
}
function aeApercu() {
  const c = aeCompose(), voie = aeVoie();
  if (!c) { txt('ae-apercu', ''); txt('ae-cpt', ''); return; }
  const lim = c.t === 'jeudi' ? 67 : c.max;
  txt('ae-apercu', (AE ? AE.moi : '') + '>APZSME,' + (typeof chsChemin === 'function' ? chsChemin() : 'ARISS') + ':' + c.brut);
  const n = c.longueur; txt('ae-cpt', n + '/' + lim); g('ae-cpt').classList.toggle('trop', n > lim);
  const vs = aeVoies(), p = g('ae-voie-p');
  p.className = 'pastille ' + (voie ? 'ok' : 'coupe');
  p.textContent = voie === 'kiss' ? 'radio KISS' : voie === 'leo' ? 'IC-9700' : (vs.kiss || vs.leo ? 'voie choisie absente' : 'aucune voie');
  g('ae-emet').disabled = !c.ok || !voie || n > lim;
  g('ae-emet').title = !voie ? 'Aucune voie d’émission : connecter la radio KISS (carte ci-dessous), ou choisir l’émetteur APRS du satellite dans Trafic satellite' : c.ok ? '' : 'À compléter : ' + c.raison;
}
async function aeEmet() {
  const c = aeCompose(), voie = aeVoie(); if (!c || !c.ok || !voie) return;
  txt('ae-etat', 'envoi…');
  let j = null;
  if (voie === 'kiss') {
    g('kiss-type').value = c.t === 'jeudi' ? 'message' : c.t; kType();
    g('kiss-dest').value = c.dest; g('kiss-texte').value = c.t === 'jeudi' ? c.texte : v('ae-texte');
    g('kiss-numero').checked = c.num; g('kiss-chemin').value = (typeof CHS !== 'undefined' && CHS && CHS.cle && g('kiss-chemin').querySelector('option[value="' + CHS.cle + '"]')) ? CHS.cle : 'ARISS'; g('kiss-pos').value = c.t === 'position' ? v('ae-pos') : 'aucune';
    txt('kiss-envoi', '');
    await kEmet();
    const r = (g('kiss-envoi').textContent || '').trim(); j = { ok: r !== '' && !/^(refus|échec|choisir|erreur)/i.test(r), texte: r };
    txt('ae-etat', r || 'annulé');
  } else {
    if (!confirm('Émettre maintenant UNE trame APRS (' + (c.t === 'jeudi' ? c.dest + ' : ' + c.texte : c.t) + ') par l’IC-9700 et le digipeater du satellite ?')) { txt('ae-etat', ''); return; }
    g('leo-aprs-dest').value = c.dest; g('leo-aprs-msg').value = c.t === 'jeudi' ? c.texte : v('ae-texte'); g('leo-aprs-st').value = v('ae-texte'); g('leo-aprs-pos').value = v('ae-pos');
    j = await leoAprs(c.t === 'jeudi' ? 'message' : c.t, c.num);
    txt('ae-etat', j && j.ok !== false ? 'trame émise' : (j && j.erreur ? 'refusé : ' + j.erreur : (g('leo-info').textContent || 'échec')));
  }
  g('ae-pos').value = 'aucune';
  if (j && j.ok !== false && c.t !== 'jeudi') g('ae-texte').value = '';
  setTimeout(aeTic, 1500);
}
function aeRenvoyer(i) { const e = AE && AE.envois[i]; if (!e) return; aeType('message'); g('ae-dest').value = e.a; g('ae-texte').value = e.texte; aeApercu(); }
function aeRendu() {
  if (!AE) return;
  const t = Date.now() - aeDt, J = AE.jeudi, jd = g('ae-jeudi');
  jd.className = 'ae-jeudi' + (J.actif ? ' actif' : '');
  jd.innerHTML = J.actif ? '📅 <b>C’est #APRSThursday</b> jusqu’à 23:59 UTC — encore ' + aeDuree(J.finMs - t) + '. Un check-in suffit ; par satellite, <b>APRSPH</b> évite de charger la radio de tout le monde. <button onclick="aeModele=\'aprsph\';aeType(\'jeudi\')">Préparer mon check-in</button>'
    : '📅 Prochain #APRSThursday : jeudi 00:00 UTC, dans ' + aeDuree(J.debutSuivantMs - t) + '.';
  const I = AE.iss;
  txt('ae-iss', !I ? 'ISS : aucun passage calculé.' : I.enCours ? '🛰 ISS en vue : fin du passage (LOS) dans ' + aeDuree(I.losMs - t) + ', élévation max ' + Math.round(I.elMax) + '°.'
    : '🛰 Prochain passage ISS : dans ' + aeDuree(I.aosMs - t) + ' (' + aeHeure(I.aosMs) + ' UTC), élévation max ' + Math.round(I.elMax) + '°.');
  const cle = JSON.stringify(AE.envois);
  if (cle !== aeVu) {
    aeVu = cle;
    const ico = { acquitte: ['✓', 'ae-ok', 'accusé reçu'], attente: ['⏳', 'ae-att', 'en attente de l’accusé'], refuse: ['✗', 'ae-ko', 'refusé par le destinataire'], sans_accuse: ['?', 'ae-ko', 'pas d’accusé après 15 min : entendu ou non, on ne sait pas'], sans_numero: ['—', '', 'sans numéro : pas d’accusé possible'] };
    g('ae-histo').innerHTML = AE.envois.length ? '<table>' + AE.envois.slice(0, 12).map((e, i) => { const k = ico[e.etat] || ['', '', ''];
      return '<tr><td class="t">' + aeHeure(e.t) + '</td><td class="' + k[1] + '" title="' + esc(k[2]) + '">' + k[0] + '</td><td><b>' + esc(e.a) + '</b></td><td class="texte">' + esc(e.texte) + (e.id ? ' <span class="petit">#' + esc(e.id) + '</span>' : '') +
        (e.accuseMs ? ' <span class="petit">· accusé ' + aeHeure(e.accuseMs) + '</span>' : '') + '</td><td>' + (e.etat === 'sans_accuse' || e.etat === 'refuse' ? '<button class="discret" onclick="aeRenvoyer(' + i + ')" title="Remettre ce message dans le formulaire (rien ne part avant ton clic)">↺</button>' : '') + '</td></tr>'; }).join('') + '</table>'
      : '<div class="petit">Rien envoyé depuis le démarrage de la session.</div>';
  }
  aeApercu();
}
async function aeTic() {
  if (g('v-aprs').hidden) return;
  try { AE = await (await fetch('api/aprs/emission')).json(); aeDt = Date.now() - AE.maintenant; } catch (x) { return; }
  if (!aeTypeV) { aeType(AE.jeudi.actif ? 'jeudi' : 'message'); if (AE.jeudi.actif) aeModele = 'aprsph'; aeModeles(); }
  aeRendu();
}
// The contact assistant (api/aprs/assistant): it prepares the answer, the operator sends it with the card below.
var ACQ = null, acqVu = '';
const ACQ_PAS = { M_APPELLE: 't’appelle', APPELLE_CQ: 'appelle CQ', APPELEE: 'appelée', ENTENDUE: 'entendue', ECHANGE: 'échange fait' };
function acqEcrit(call, texte) {
  const b = g('aq-b-emet'); if (b && b.getAttribute('aria-selected') !== 'true') b.click();
  aeType('message'); g('ae-dest').value = String(call || '').toUpperCase(); if (texte != null) g('ae-texte').value = texte;
  aeApercu(); const t = g('ae-texte'); t.focus(); t.select(); t.scrollIntoView({ block: 'nearest' });
}
async function acqPreuve(on) {
  if (on && !(await msgDemande('Activer la preuve d’écoute ? SatMe se connectera à APRS-IS (lecture seule) pendant les passages et après un envoi, en indiquant ton indicatif, pour savoir quels iGates ont entendu tes trames.'))) { g('acq-preuve').checked = false; return; }
  await post('api/aprs/preuve?actif=' + (on ? 1 : 0)); acqTic();
}
function acqRepond(i) { const l = ACQ && ACQ.lignes[i]; if (l) acqEcrit(l.call, l.reponse); }
async function acqNote(i) {
  const l = ACQ && ACQ.lignes[i]; if (!l) return;
  if (l.etape !== 'ECHANGE' && !(await msgDemande('L’échange avec ' + l.call + ' n’est pas confirmé dans les deux sens. Le noter au carnet quand même ?'))) return;
  const j = await post('api/aprs/assistant?noter=' + enc(l.call) + (l.etape !== 'ECHANGE' ? '&force=1' : ''));
  if (j && j.ok !== false) { acqVu = ''; acqTic(); if (typeof annonce === 'function') annonce(l.call + ' noté au carnet'); }
}
function acqRend() {
  if (!ACQ || !ACQ.present) return;
  const e = ACQ.envoi, el = g('acq-envoi'), age = e ? Math.max(0, Math.round((ACQ.maintenant - e.t) / 1000)) : 0;
  el.hidden = !e;
  if (e) {
    const quand = age < 90 ? 'il y a ' + age + ' s' : 'il y a ' + Math.round(age / 60) + ' min';
    el.className = 'acq-envoi' + (e.repete ? ' ok' : age < 90 ? ' att' : '');
    el.innerHTML = '<b>' + (e.repete ? '✓ Ta trame est revenue du satellite' : age < 90 ? '… Trame partie, pas encore entendue en retour' : 'Dernière trame : pas entendue en retour') + '</b>' +
      (ACQ.igates && ACQ.igates.length ? '<span class="petit acq-igates">🌍 Entendue au sol par ' + ACQ.igates.map(x => '<a href="https://aprs.fi/#!call=a%2F' + encodeURIComponent(x.igate) + '" target="_blank" rel="noopener">' + esc(x.igate) + '</a>').join(', ') + (ACQ.igates[0].sat ? ' (après ' + esc(ACQ.igates[0].sat) + ')' : '') + '</span>' : '') +
      '<span class="petit">' + quand + (e.repete ? ' · le satellite l’a bien reçue et répétée' : age < 90 ? '' : ' · le satellite ne l’a peut-être pas reçue : la renvoyer') + '</span><code>' + esc(e.texte) + '</code>';
  }
  const pv = ACQ.preuve;
  g('acq-preuve-l').hidden = !pv;
  if (pv) { g('acq-preuve').checked = !!pv.actif; txt('acq-preuve-e', pv.actif ? '· ' + (pv.connecte ? 'connecté' : pv.etat || 'en veille') : ''); }
  const c = ACQ.canal, cc = g('acq-canal');
  cc.hidden = !(c && c.ecoute);
  if (c && c.ecoute) { cc.className = 'acq-canal' + (c.occupe ? ' pris' : ''); cc.textContent = c.occupe ? 'canal occupé : attends' : 'canal libre';
    cc.title = c.occupe ? 'Un paquet passe en ce moment : le digipeater du satellite émet et n’écoute pas. Une trame envoyée maintenant serait perdue.' : 'Aucun paquet sur le canal depuis quelques secondes : c’est le moment d’émettre.'; }
  const L = ACQ.lignes, urgent = L.filter(l => l.etape === 'M_APPELLE').length;
  txt('acq-n', L.length ? L.length + ' station' + (L.length > 1 ? 's' : '') + ' sur le passage' + (urgent ? ' · ' + urgent + ' t’appelle' + (urgent > 1 ? 'nt' : '') : '') : '');
  const cle = JSON.stringify(L.map(l => [l.call, l.etape, l.dernier, l.monDernier, l.repete, l.note, l.carre]));
  if (cle === acqVu) return;
  acqVu = cle;
  g('acq-liste').innerHTML = L.length ? L.map((l, i) => '<div class="acq-l acq-' + l.etape + '"><div class="acq-qui"><b>' + esc(l.call) + '</b><span class="acq-pas">' + ACQ_PAS[l.etape] + '</span>' +
      (l.carre ? '<span class="petit">' + esc(l.carre) + '</span>' : '') + '<span class="petit">' + hm(l.t, true) + '</span></div>' +
    '<div class="acq-mots" title="' + escA(l.dernier + (l.monDernier ? ' — moi : ' + l.monDernier : '')) + '">' + (l.dernier ? '<i>' + esc(l.dernier) + '</i>' : 'pas de texte') +
      (l.monDernier ? ' · moi : ' + esc(l.monDernier) + (l.repete ? ' ✓' : '') : '') + '</div>' +
    '<div class="acq-act"><button type="button" class="acq-rep" onclick="acqRepond(' + i + ')" title="Préparer ce message dans la carte ci-dessous : « ' + escA(l.reponse) + ' ». Rien ne part sans ton clic sur Émettre">' +
      (l.etape === 'APPELEE' ? 'Rappeler' : l.etape === 'ECHANGE' ? '73' : l.etape === 'ENTENDUE' ? 'Appeler' : 'Répondre') + '</button>' +
      (l.note ? '<span class="acq-fait">✓ au carnet</span>' : l.etape === 'ECHANGE' ? '<button type="button" class="acq-noter" onclick="acqNote(' + i + ')">Noter au carnet</button>'
        : l.etape === 'M_APPELLE' || l.etape === 'APPELEE' ? '<button type="button" class="discret" onclick="acqNote(' + i + ')" title="Noter ce contact au carnet sans attendre la confirmation">Noter…</button>' : '') + '</div></div>').join('')
    : '<div class="acq-vide">Personne sur le passage pour l’instant. Les stations entendues par le satellite viennent ici, celles qui t’appellent en tête, avec la réponse toute prête.</div>';
}
async function acqTic() {
  if (g('v-aprs').hidden) return;
  try { ACQ = await (await fetch('api/aprs/assistant')).json(); } catch (x) { return; }
  acqRend();
}
setInterval(acqTic, 2000);
// The automatic APRS: its box, what it may do, what it did.
var AA = null;
async function aaPost(q) { let j = null; try { j = await (await fetch('api/aprs/auto?' + q, { method: 'POST' })).json(); } catch (x) { return; } if (j && j.ok === false && j.erreur) txt('aa-etat', j.erreur); else { AA = j; aaRend(); } }
async function aaTic() { if (g('v-aprs').hidden && !(AA && AA.marche)) return; try { AA = await (await fetch('api/aprs/auto')).json(); } catch (x) { return; } aaRend(); }
function aaRend() {
  if (!AA || AA.absent) { g('aa-carte').hidden = true; return; }
  const d = !!AA.marche, nv = (id, x) => { const e = g(id); if (e && document.activeElement !== e) e.value = String(x); };
  g('aa-dev').checked = d; g('aa-opts').hidden = !d; g('aa-carte').classList.toggle('ouvert', d);
  txt('aa-titre', d ? '🔴 APRS automatique : EN MARCHE' : 'APRS automatique (arrêté)');
  g('aa-ack').checked = !!AA.ack; g('aa-jeudi').checked = !!AA.jeudi; g('aa-statut').checked = !!AA.statut;
  nv('aa-jt', AA.jeudiTexte); nv('aa-st', AA.statutTexte); nv('aa-min', AA.statutMin); nv('aa-max', AA.max);
  txt('aa-etat', d ? AA.compte + '/' + AA.max + ' trames automatiques · ' + (AA.issHaute ? 'ISS en l’air : actif' : 'en attente d’un passage ISS (plus de 10°)') +
      (AA.refus ? ' · la voie refuse : ' + AA.refus : '') + (AA.envoyes.length ? ' · ' + AA.envoyes.join(' ; ') : '')
    : (AA.raison ? 'APRS automatique coupé : ' + AA.raison : ''));
}
document.addEventListener('keydown', e => { if (e.key === 'Escape' && AA && AA.marche) aaPost('arret=1'); });
setInterval(aaTic, 3000); setTimeout(aaTic, 2600);
setInterval(aeTic, 5000); setInterval(() => { if (AE && !g('v-aprs').hidden) aeRendu(); }, 1000);
setTimeout(aeTic, 2500);
"""
}
