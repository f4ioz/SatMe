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
 * « Publication web » on SatMe-PC's page (the server's side is SitePc, and
 * DirectSitePc for the live parts), an optional module off by default
 * (Réglages › Modules): while it is off the card « Envoyer vers un site web »
 * and every 🌐 button stay hidden. Switched on, the card is an assistant:
 * 1. where to send — a web address (HTTPS, `{type}` or one address; an
 * optional token, sent once in a POST's body, never shown again) or a folder
 * on this PC; 2. « Tester » (only a test that passes makes it ready); 3. what
 * to send, each kind Sur clic (the default) / Automatique / Jamais; then the
 * queue and its last answers, and the live parts. The gallery, the log, the
 * planche page and the journal put the buttons beside their items
 * (`sitePublie(type, ref)`) only once it is ready. The API is documented in
 * docs/publication-web(.fr).md. No `$` in the texts: they are Kotlin constants.
 */
object SiteWebJs {

    /** The documentation: the setup, the API, the receivers' examples. */
    const val DOC = "https://github.com/f4ioz/SatMe/blob/main/docs/publication-web.fr.md"

    /** The card, in « Services en ligne » (hidden while the module is off). */
    const val CARTE = """
    <div class="carte" id="site-carte" hidden>
      <div class="t">Envoyer vers un site web</div>
      <div class="petit aide">SatMe-PC envoie, par HTTPS, ce que vous choisissez — images SSTV, planches, rapports, contacts, vidéos du journal, et en option des données en direct — à une adresse de votre site. Votre site les reçoit comme il veut : voir <a href="""" + DOC + """" target="_blank" rel="noopener">la documentation de l'API</a> (avec des exemples prêts à l'emploi en PHP et en Python). Sans serveur, SatMe-PC peut aussi écrire dans un dossier (site statique, Nextcloud, Syncthing…). C'est toujours SatMe-PC qui envoie : rien n'est ouvert sur la station. Rien ne part tant que le test n'a pas réussi, ni tout seul tant que vous ne choisissez pas « Automatique ».</div>
      <div class="petit" id="site-pret" style="margin-top:6px"></div>
      <div class="petit" style="margin-top:8px"><b>1. Où envoyer</b></div>
      <div class="ligne"><label><input type="radio" name="site-cible" value="web" onchange="siteCible(this.value)"> Adresse web (HTTPS)</label><label><input type="radio" name="site-cible" value="dossier" onchange="siteCible(this.value)"> Dossier sur ce PC</label></div>
      <div id="site-web">
      <div class="petit" style="margin-top:6px">L'adresse qui reçoit. Avec <code>{type}</code>, remplacé par le genre de chaque envoi (<code>…/{type}</code> → <code>…/sstv-image</code>) ; sans, tout part à cette même adresse (le genre est dans l'en-tête <code>X-SatMe-Type</code>).</div>
      <div class="ligne"><input id="site-url" placeholder="https://example.org/satme/recevoir.php" spellcheck="false" autocomplete="off"></div>
      <div class="petit aide-texte" style="margin-top:6px">Jeton (facultatif mais conseillé) : une clé secrète que votre site vérifie, envoyée en <code>Authorization: Bearer …</code>. Elle reste sur ce PC et n'est jamais réaffichée.</div>
      <div class="ligne"><input id="site-jeton" type="password" placeholder="Jeton (facultatif)" autocomplete="off"><button id="site-sans-jeton" onclick="msgSiOui('Ne plus envoyer de jeton ?', () => sitePost('reglages', 'sansJeton=1'))" hidden>Sans jeton</button></div>
      </div>
      <div id="site-dos" hidden>
      <div class="petit aide-texte" style="margin-top:6px">Un dossier où SatMe-PC écrit chaque élément (<code>type/année/id.ext</code> et sa fiche <code>.json</code>), un <code>index.json</code> et un flux <code>flux.xml</code> : pour un site statique ou un outil de synchronisation que vous avez déjà. SatMe-PC ne fait pas de FTP lui-même.</div>
      <div class="ligne"><input id="site-dossier" placeholder="/home/moi/Nextcloud/satme" spellcheck="false" autocomplete="off"></div>
      </div>
      <div class="petit" style="margin-top:6px"><b>2. Tester</b> — une requête <code>ping</code> à l'adresse (rien n'est publié), ou un essai d'écriture dans le dossier. Prêt seulement après un essai réussi.</div>
      <div class="ligne"><button class="primaire" onclick="siteEssai()">Tester</button><button id="site-oublie" onclick="msgSiOui('Oublier l’adresse, le dossier et le jeton ?', () => sitePost('reglages', 'efface=1'))" hidden>Oublier ces réglages</button></div>
      <div class="petit" id="site-etat"></div>
      <div id="site-suite" hidden>
      <div class="petit" style="margin-top:10px"><b>3. Quoi envoyer</b> — « Sur clic » : seulement avec le bouton 🌐 de chaque élément ; « Automatique » : dès qu'il arrive ; « Jamais ». Tout commence à « Sur clic ».</div>
      <table style="margin-top:6px"><thead><tr><th>Quoi</th><th>Publication</th></tr></thead><tbody id="site-modes"></tbody></table>
      <div class="ligne" style="margin-top:6px"><span class="petit">Images SSTV : la version envoyée</span><select id="site-version-sstv" style="flex:none" onchange="sitePost('reglages', 'version_sstv=' + enc(this.value))">
        <option value="recue">l’image reçue</option><option value="couleurs">couleurs corrigées</option><option value="ia">IA (et couleurs)</option></select></div>
      <div class="petit aide">D’origine, l’image telle que reçue. « Couleurs corrigées » : sa version aux couleurs corrigées (SSTV › Réglages › Couleurs et IA), seulement quand une correction a vraiment changé quelque chose. « IA (et couleurs) » : sa version débruitée par l’IA (avec ses couleurs quand elles sont corrigées), seulement si elle a été faite — cochée dans la visionneuse ou par « Débruitage IA automatique ». Une image dont la version choisie n’existe pas part telle que reçue ; quand sa version IA est prête ensuite, elle repart et remplace la précédente sur votre site. Votre site reçoit <code>retouche</code> (<code>couleurs</code> ou <code>ia</code>) pour l’indiquer à côté de l’image.</div>
      <div class="petit" id="site-file" style="margin-top:8px"></div>
      <div class="ligne" id="site-file-b" hidden><button onclick="sitePost('maintenant')" title="Réessayer tout de suite ce qui attend">Réessayer maintenant</button><button onclick="msgSiOui('Oublier tout ce qui attend d’être publié ?', () => sitePost('vide'))">Vider la file</button></div>
      <div class="petit" id="site-histo" style="margin-top:6px"></div>
      <div class="t" style="margin-top:12px">En direct (facultatif)</div>
      <div class="petit aide">Envoyé en direct, chaque partie seulement si elle est cochée (rien par défaut) : le site ne se connecte jamais à la station, c'est SatMe-PC qui envoie, avec le même jeton. Seulement ce qui s'affiche : noms, heures, mesures, spectre, image — jamais une adresse, un code d'appairage, un mot de passe ou une clé. Ce que le site ne prend pas est perdu (pas de file). Vers un dossier : <code>direct/direct.json</code>, <code>direct/station.json</code> et les images seulement, pas le spectre ; les satellites favoris dans <code>favoris.json</code>, les diplômes dans <code>diplomes.json</code> et <code>diplomes/</code>.</div>
      <table style="margin-top:6px"><thead><tr><th>Quoi</th><th>Envoyer</th><th>Cadence</th><th>État</th></tr></thead><tbody id="site-direct"></tbody></table>
      <div class="t" style="margin-top:12px">Direct rapide (facultatif, pour une connexion à haut débit)</div>
      <div class="petit aide">Rien par défaut. Le spectre en continu et la vidéo DATV partent par votre connexion vers votre site, qui les redistribue à ses visiteurs : seulement le signal reçu (spectre, image et son DATV, texte de la parole entendue), jamais un réglage ni une adresse de la station. Le site doit aussi les accepter (sur le site SatMe : Admin › Paramètres › En direct). Voir la documentation pour le proxy (WebSocket <code>/ws/direct/</code>, taille des envois).</div>
      <div id="site-rapide"></div>
      <div id="site-video"></div>
      <div class="ligne"><button onclick="sitePost('direct', 'efface=1')" title="Demande au site (type direct-efface) d'oublier tout de suite ce qu'il montre en direct">Effacer le direct</button></div>
      </div>
    </div>"""

    const val JS = """
// ------------------------------------------------------------------ « Publication web » (SitePc): what is sent to the owner's site, or a folder
let SITE = null;
const SITE_MODES = [['clic', 'Sur clic'], ['auto', 'Automatique'], ['jamais', 'Jamais']];
async function siteCharge() {
  try { SITE = await (await fetch('api/site')).json(); } catch (x) { SITE = null; }
  // The module off (or no site on this server): no card, no button anywhere.
  const on = !!(SITE && SITE.ok && SITE.module);
  const c = g('site-carte'); if (c) c.hidden = !on;
  if (!on) { document.querySelectorAll('.site-b').forEach(b => { b.hidden = true; }); return; }
  const dos = (SITE_CIBLE || SITE.cible) === 'dossier';
  document.querySelectorAll('input[name="site-cible"]').forEach(r => { r.checked = r.value === (dos ? 'dossier' : 'web'); });
  g('site-web').hidden = dos; g('site-dos').hidden = !dos;
  if (document.activeElement !== g('site-url')) g('site-url').value = SITE.url || '';
  if (document.activeElement !== g('site-dossier')) g('site-dossier').value = SITE.dossier || '';
  g('site-jeton').placeholder = SITE.jeton ? 'jeton enregistré (en coller un autre pour le changer)' : 'Jeton (facultatif)';
  g('site-sans-jeton').hidden = !SITE.jeton;
  g('site-suite').hidden = !SITE.configure;
  g('site-oublie').hidden = !(SITE.url || SITE.jeton || SITE.dossier);
  const ou = SITE.cible === 'dossier' ? SITE.dossier : SITE.url;
  g('site-pret').innerHTML = SITE.configure ? '<span class="vert">✓ Prêt : ' + esc(ou) + (SITE.cible === 'web' && !SITE.jeton ? ' (sans jeton)' : '') + '</span>' :
    ou ? '<span class="ambre">Pas encore prêt : testez (étape 2).</span>' : 'À régler : suivez les étapes 1 et 2.';
  const m = Object.keys(SITE.modes).map(k => '<tr><td>' + esc(SITE.libelles[k]) + '</td><td><select onchange="siteMode(\'' + k + '\', this.value)">' +
    SITE_MODES.map(o => '<option value="' + o[0] + '"' + (SITE.modes[k] === o[0] ? ' selected' : '') + '>' + o[1] + '</option>').join('') + '</select></td></tr>').join('');
  if (g('site-modes').dataset.vu !== m) { g('site-modes').dataset.vu = m; g('site-modes').innerHTML = m; }
  if (g('site-version-sstv') && document.activeElement !== g('site-version-sstv')) g('site-version-sstv').value = SITE.versionSstv || 'recue';
  const f = SITE.file || [];
  g('site-file').innerHTML = f.length ? f.length + ' en attente d’envoi' + (f[0].erreur ? ' — dernier essai : <span class="ambre">' + esc(f[0].erreur) + '</span>, prochain à ' + hm(f[0].prochain) : '') : (SITE.configure ? 'Rien en attente · ' + SITE.publies + ' envoyé(s) depuis ce PC' : '');
  g('site-file-b').hidden = !f.length;
  g('site-histo').innerHTML = (SITE.historique || []).slice(0, 5).map(h => hm(h.t) + ' · ' + esc(h.texte)).join('<br>');
  if (SITE.demo) txt('site-etat', 'Démonstration : publication seulement vers un site de cette machine (http://127.0.0.1:…).');
  const d = SITE.direct && SITE.direct.canaux || [];
  const aides = { phonie: 'Ce que « Phonie → texte » écrit de la voix reçue, en sous-titres sur la page du direct de votre site : le texte seulement (jamais le son), les indicatifs, carrés et reports trouvés, et à quel point chaque indicatif est sûr. Un passage de voix toutes les 2 s au plus ; rien pendant une émission de SatMe-PC, rien si « Phonie → texte » est coupé, rien vers un dossier. Le site doit l’accepter aussi (son option « Sous-titres de la phonie »)', diplomes: 'Les diplômes suivis dans Agenda › Diplômes (nom, émetteur, votre progression, où ils en sont, dates, lien du règlement — jamais les contacts comptés ni vos coordonnées) : dès qu’ils changent, sinon une fois par jour. L’image d’un diplôme reçu part seulement sur « Envoyer le diplôme reçu » (Agenda › Diplômes)', pilote: 'Prochain passage d’une campagne, réception en cours, prochaine image, dernière image reçue ; pendant un passage, l’image qui arrive toutes les 5 s', spectre: 'Le transpondeur étroit vu par le SDR (quand il est sur QO-100)', datv: 'Une image réduite et les mesures, tant que le récepteur DATV est verrouillé', favoris: 'La liste des satellites marqués ★ (nom et numéro NORAD), pour que votre site puisse les mettre en avant : dès qu’elle change, sinon une fois par heure', montage: 'La description du montage de la station (onglet Montage) : chaque appareil (genre, modèle, nom, bandes, options, références de fréquence), les chemins du signal de l’antenne aux récepteurs et de l’émetteur à l’antenne, le profil de montée QO-100 s’il correspond au plan, les oscillateurs des convertisseurs. Le plan qui dessine QO-100 de préférence. Seulement des noms et des caractéristiques : jamais une adresse, un numéro de série ni un réglage. Dès qu’elle change, sinon une fois par heure', balises: 'Les balises QO-100 surveillées (onglet DATV › Balises QO-100) : pour la balise DATV et les balises bande étroite, l’état (ok, absente, flux abîmé à la source, signal faible), la cause (à la source ou chez vous), la phrase qui le dit et depuis quand, la MER de la balise quand elle est reçue : dès qu’un état change, sinon toutes les 5 min. Rien quand la surveillance est décochée.', station: 'Le satellite suivi (position, prochain passage, fréquences), la position réelle des antennes (rotor) ou le pointage de la parabole fixe pour QO-100, le SDR, le récepteur DATV et le poste en service (modèle, fréquences, mode), « en émission » oui ou non : dès que ça change (au plus à la cadence choisie), sinon toutes les 30 s. Jamais une adresse, un port ou un chemin.', ft8: 'Chaque créneau FT8 (15 s) ou FT4 (7,5 s) une fois décodé, tant que l’écoute FT8/FT4 est en marche : son heure, le satellite du passage en cours (ou la bande), et pour chaque message reçu sa fréquence audio, son décalage, son report, son texte, l’indicatif et le locator qu’il donne, CQ ou pour vous (60 au plus, les plus forts), avec une petite bande de la cascade pour dessiner le spectrogramme. Seulement des messages entendus sur l’air. Les passages entiers se publient à part (« Passages FT8/FT4 », bouton 🌐 de l’onglet FT8).', large: 'La bande large de QO-100 comme la barre de l’onglet DATV la montre : le spectre public de la station sol réduit (512 points, un octet chacun), les signaux trouvés et leur nom, et votre réception par-dessus (fréquence, débit symbole, verrouillage, MER) — environ 2 à 4 Ko à chaque envoi. Seulement tant que le récepteur DATV est en marche et que « Spectre de la bande large » est coché dans l’onglet DATV (la connexion à la station sol reste alors ouverte : une seule, celle de SatMe-PC ; les visiteurs de votre site ne s’y connectent jamais).' };
  const dl = d.map(c => '<tr><td title="' + esc(aides[c.nom] || '') + '">' + esc(c.libelle) + '</td><td><input type="checkbox"' + (c.on ? ' checked' : '') + ' onchange="sitePost(\'direct\', \'on_' + c.nom + '=\' + (this.checked ? 1 : 0))"></td><td>' +
    (c.cadence ? esc(c.cadence) : c.min === c.max ? c.min + ' s' : '<select onchange="sitePost(\'direct\', \'periode_' + c.nom + '=\' + this.value)">' + [1, 2, 3, 5, 10, 15, 30].filter(x => x >= c.min && x <= c.max).map(x => '<option value="' + x + '"' + (x === c.periode ? ' selected' : '') + '>' + x + ' s</option>').join('') + '</select>') +
    '</td><td>' + (!c.on ? '<span class="petit">—</span>' : c.nonPris ? '<span class="petit">non pris en charge par le site</span>' : c.erreur ? '<span class="ambre">' + esc(c.erreur) + '</span>' : c.etatPhonie === 'phonie' ? '<span class="petit">« Phonie → texte » est coupé</span>' : c.etatPhonie === 'emission' ? '<span class="petit">en pause pendant l’émission</span>' : c.ok ? '<span class="vert">envoyé ' + hm(c.ok) + '</span>' : '<span class="petit">en attente de données</span>') + '</td></tr>').join('');
  if (g('site-direct') && g('site-direct').dataset.vu !== dl && !(document.activeElement && document.activeElement.closest && document.activeElement.closest('#site-direct'))) { g('site-direct').dataset.vu = dl; g('site-direct').innerHTML = dl; }
  const rv = siteRapide(SITE.direct && SITE.direct.rapide), vv = siteVideo(SITE.direct && SITE.direct.video);
  [['site-rapide', rv], ['site-video', vv]].forEach(x => { const e = g(x[0]); if (e && e.dataset.vu !== x[1] && !(document.activeElement && e.contains(document.activeElement) && document.activeElement.tagName === 'SELECT')) { e.dataset.vu = x[1]; e.innerHTML = x[1]; } });
  document.querySelectorAll('.site-b').forEach(b => { const k = b.dataset.site; b.hidden = !SITE.configure || (k && SITE.modes[k] === 'jamais'); });
}
/** « Spectre rapide »: on/off, lines a second, bins, its state. */
function siteRapide(r) {
  if (!r) return '';
  const opt = (l, v, f) => l.map(x => '<option value="' + x + '"' + (x === v ? ' selected' : '') + '>' + f(x) + '</option>').join('');
  const etat = !r.on ? '<span class="petit">—</span>' : r.erreur && r.mode !== 'http' ? '<span class="ambre">' + esc(r.erreur) + '</span>' :
    r.mode === 'ws' ? '<span class="vert">connecté · ' + r.lignesS + ' ligne(s)/s</span>' : r.mode === 'http' ? '<span class="ambre">par HTTP (WebSocket absent) · ' + r.lignesS + ' ligne(s)/s</span>' : '<span class="petit">en attente (le SDR doit être sur QO-100)</span>';
  return '<div class="ligne" style="margin-top:6px"><label title="Le spectre QO-100 envoyé en continu par une connexion ouverte vers votre site (WebSocket sur son adresse, même jeton) ; le site le redistribue à ses visiteurs"><input type="checkbox"' + (r.on ? ' checked' : '') +
    ' onchange="sitePost(\'direct\', \'rapide=\' + (this.checked ? 1 : 0))"> <b>Spectre rapide</b></label>' +
    '<select onchange="sitePost(\'direct\', \'rapide_cadence=\' + this.value)">' + opt(r.cadences, r.cadence, x => x + (x > 1 ? ' lignes/s' : ' ligne/s')) + '</select>' +
    '<select onchange="sitePost(\'direct\', \'rapide_points=\' + this.value)">' + opt(r.pointsPossibles, r.points, x => x + ' points') + '</select> ' + etat + '</div>' +
    '<div class="petit">Envoi estimé : ~' + r.debitKbps + ' kb/s en continu. Remplace l’envoi « Spectre QO-100 » une fois par seconde tant qu’il est coché.</div>';
}
/** « Vidéo DATV en direct »: renditions, segments, preset, subtitles, translated sound; the CPU and upload it takes. */
function siteVideo(v) {
  if (!v) return '';
  const coche = (k, on, t, titre) => '<label' + (titre ? ' title="' + esc(titre) + '"' : '') + '><input type="checkbox"' + (on ? ' checked' : '') + ' onchange="sitePost(\'direct\', \'' + k + '=\' + (this.checked ? 1 : 0))"> ' + t + '</label>';
  const opt = (l, val) => l.map(x => '<option value="' + x[0] + '"' + (x[0] === val ? ' selected' : '') + '>' + x[1] + '</option>').join('');
  const rendus = v.possibles.map(p => '<label><input type="checkbox" class="site-rendu" value="' + p.nom + '"' + (v.rendus.indexOf(p.nom) >= 0 ? ' checked' : '') + ' onchange="siteRendus()"> ' + esc(p.libelle) + '</label>').join(' ');
  const etat = !v.on ? '' : v.erreur ? '<span class="ambre">' + esc(v.erreur) + '</span>' : v.etat === 'en cours' ? '<span class="vert">en direct · ' + v.segments + ' segment(s) envoyé(s) · ' + v.debitMesureKbps + ' kb/s</span>' : '<span class="petit">' + esc(v.etat) + '</span>';
  const cpu = v.reencodages === 0 ? 'Copie seule : presque pas de calcul.' : v.reencodages + ' réencodage(s) H.264 en continu (préréglage ' + esc(v.preset) + ') : un cœur de processeur ou plus chacun ; « ultrafast » en demande moins (image un peu moins nette).';
  return '<div class="ligne" style="margin-top:8px">' + coche('video', v.on, '<b>Vidéo DATV en direct</b>', 'L’image et le son DATV reçus envoyés en HLS (segments courts) à votre site, seulement tant que le récepteur est verrouillé') + (v.demo ? ' <span class="petit">(démonstration : mire de test)</span>' : '') + '</div>' +
    '<div class="ligne petit">Qualités envoyées : ' + rendus + '</div>' +
    '<div class="ligne petit">Segments <select onchange="sitePost(\'direct\', \'video_segment=\' + this.value)">' + opt([['1', '1 s (moins de retard)'], ['2', '2 s']], String(v.segment)) + '</select>' +
    ' Réencodage <select onchange="sitePost(\'direct\', \'video_preset=\' + this.value)">' + opt([['veryfast', 'veryfast (équilibré)'], ['superfast', 'superfast'], ['ultrafast', 'ultrafast (moins de calcul)']], v.preset) + '</select></div>' +
    '<div class="ligne petit">' + coche('video_st', v.soustitres, 'Sous-titres', 'Le texte de la parole reçue (DATV › Sous-titres) et sa traduction, envoyés avec la vidéo — ou avec « Image DATV » seule') +
    (v.soustitres && !v.traduction ? ' <span class="petit">(traduction : à activer dans DATV › Sous-titres)</span>' : '') +
    ' Audio traduit <select onchange="sitePost(\'direct\', \'video_audio=\' + this.value)">' + opt([['non', 'non'], ['mix', 'voix traduite sur le son reçu baissé'], ['seule', 'voix traduite seule']], v.audio) + '</select>' +
    (v.audio !== 'non' && !v.parole && !v.demo ? ' <span class="petit">(seulement quand « Traduction parlée » parle la DATV)</span>' : '') + '</div>' +
    '<div class="petit ' + (v.on ? 'ambre' : '') + '">Envoi estimé : ~' + v.debitEstimeKbps + ' kb/s vers votre site, tant que la DATV est verrouillée — à comparer au débit montant de votre connexion. ' + cpu + '</div>' +
    (etat ? '<div class="petit">' + etat + (v.repliques ? ' · ' + v.repliques + ' réplique(s) sous-titrée(s)' : '') + '</div>' : '');
}
function siteRendus() {
  const l = Array.prototype.filter.call(document.querySelectorAll('.site-rendu'), c => c.checked).map(c => c.value);
  if (l.length) sitePost('direct', 'video_rendus=' + enc(l.join(',')));
}
async function sitePost(route, corps) {
  let j = null;
  try { j = await (await fetch('api/site/' + route, { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body: corps || '' })).json(); } catch (x) {}
  await siteCharge();
  return j;
}
/** The target chosen on the page (web or folder), before it is tested. */
let SITE_CIBLE = null;
function siteCible(c) { SITE_CIBLE = c; g('site-web').hidden = c === 'dossier'; g('site-dos').hidden = c !== 'dossier'; }
/** Step 2: the target typed (address and token, or folder) sent with the test; ready only if it passes. */
async function siteEssai() {
  const dos = (SITE_CIBLE || (SITE && SITE.cible)) === 'dossier';
  if (dos ? !v('site-dossier') : !v('site-url')) { txt('site-etat', dos ? 'Étape 1 : le dossier.' : 'Étape 1 : l’adresse de votre site.'); return; }
  txt('site-etat', 'Essai…');
  const b = 'cible=' + (dos ? 'dossier' : 'web') + (dos ? '&dossier=' + enc(v('site-dossier')) : '&url=' + enc(v('site-url')) + (v('site-jeton') ? '&jeton=' + enc(v('site-jeton')) : ''));
  g('site-jeton').value = '';
  const j = await sitePost('essai', b);
  SITE_CIBLE = null;
  g('site-etat').innerHTML = j ? (j.ok ? '<span class="vert">✓ ' + esc(j.message) + ' — prêt. Choisissez maintenant quoi envoyer (étape 3).</span>' : '<span class="rose">✗ ' + esc(j.message || j.erreur) + '</span>') : 'pas de réponse';
}
async function siteMode(k, m) { await sitePost('reglages', 'mode_' + enc(k) + '=' + enc(m)); }
/** 🌐 « Envoyer vers le site » beside an item: [type] the site's kind, [ref] SatMe's name for it. */
async function sitePublie(type, ref, bouton) {
  const j = await sitePost('publie', 'type=' + enc(type) + '&ref=' + enc(String(ref)));
  const dit = j ? (j.ok ? '🌐 ' + j.message : '✗ ' + msgRaison(j)) : '✗ ' + msgRaison(null);
  if (bouton) { bouton.title = dit; bouton.textContent = j && j.ok ? '🌐 ✓' : '🌐 ✗'; }
  if (typeof toast === 'function') toast(dit); else if (!(j && j.ok)) msgAvertit(dit);
}
/** The button for a list's line (none while the module is off or the site not ready, or this kind never published). */
function siteBouton(type, ref) {
  if (!SITE || !SITE.module || !SITE.configure || SITE.modes[type] === 'jamais') return '';
  return '<button class="site-b" data-site="' + type + '" title="Envoyer vers le site web" onclick="event.stopPropagation(); sitePublie(\'' + type + '\', ' + JSON.stringify(String(ref)).replace(/"/g, '&quot;') + ', this)">🌐</button> ';
}
siteCharge();
setInterval(() => { if (!g('v-reglages').hidden) siteCharge(); }, 5000);
"""
}
