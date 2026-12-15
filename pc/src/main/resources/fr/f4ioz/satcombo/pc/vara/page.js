'use strict';
// SatMe — the VARA SAT page (/vara-sat): one screen for the modem (the conversation, the waterfall, the link's gauges, the stations heard).
// It reads api/vara and api/vara/spectre. What may make the modem transmit (a session opened or lengthened, a line of text) goes through
// « emets », from a click handler only (PageVaraSatTest): the session's guard then follows the modem's keying. Nothing here is sent by a key
// or by a timer; STOP always stops.
const $ = id => document.getElementById(id);
const E = { v: null, vu: '', recuMs: 0 };
const esc = s => String(s == null ? '' : s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
/** This tab's id for the transmissions' controller (one client drives an emission; anyone stops it). */
const TX = (() => { const n = () => Math.random().toString(36).slice(2, 12); try { let k = sessionStorage.getItem('satme-vara-client'); if (!k) { k = n(); sessionStorage.setItem('satme-vara-client', k); } return k; } catch (x) { return n(); } })();
const lis = u => fetch(u, { cache: 'no-store' }).then(r => r.json());
const ecris = (u, p, corps) => fetch(u + '?' + new URLSearchParams(Object.assign({}, p || {}, { client: TX })), Object.assign({ method: 'POST' }, corps ? { body: corps, headers: { 'Content-Type': 'application/octet-stream' } } : {}))
  .then(r => r.json()).catch(() => ({ ok: false, erreur: 'SatMe ne répond pas' }));
const dis = r => { $('erreur').textContent = r && r.ok === false ? r.erreur || '' : ''; sonde(); return r; };
/** What may make the modem transmit: the operator's click; the session's guard decides. */
const emets = (chemin, p, corps) => ecris('api/vara/' + chemin, p, corps).then(dis);
/** The session's opening gestures (a call, CQ, accepting calls, a Winlink gateway): on the air, the operator confirms first (as on the QO-100 card). */
function ouvre(chemin, p) {
  const em = (E.v && E.v.emission) || {}, dest = em.chaine ? em.chaine.destination : '';
  if (dest === 'air') { if (!confirm('Émettre vers QO-100 (sur l’air, pas sur charge fictive) ?\nLe modem pilotera lui-même son PTT pendant la session ; STOP coupe tout.')) return Promise.resolve(null); p.confirme = '1'; }
  return emets(chemin, p);
}

$('stop').onclick = () => ecris('api/vara/session/stop', {}).then(dis);
$('plus').onclick = () => emets('session/prolonge', { min: '10' });
$('b-conn').onclick = () => ouvre('session/ouvre', { mode: 'connecte', appel: $('appel').value });
$('b-cq').onclick = () => ouvre('session/ouvre', { mode: 'cq', appel: '' });
$('b-ecoute').onclick = () => ouvre('session/ouvre', { mode: 'ecoute', appel: '' });
// Winlink: one click calls the gateway; the exchange (receive, send, hang up) then runs by itself, inside that session only.
$('wl-connecte').onclick = () => ouvre('winlink/connecte', { passerelle: $('wl-pass').value });
$('envoie').onclick = () => emets('texte', { t: $('texte').value }).then(r => { if (r && r.ok) $('texte').value = ''; });
$('envoie-fichier').onclick = () => emets('fichier/envoie', { nom: E.pret.nom }, E.pret.octets).then(r => { if (r && r.ok) oublie(); });
// Stopping a file (ours, or one coming in) is never refused.
$('fichiers').onclick = ev => { const b = ev.target.closest('[data-stop]'); if (b) ecris('api/vara/fichier/stop', { id: b.dataset.stop }).then(dis); };
$('annule-fichier').onclick = () => oublie();
$('choix').onchange = () => prepare($('choix').files[0]);

// ------------------------------------------------------------------ a file or a picture, made ready here; it leaves on the button's click only
// A picture is made small enough for the link first (480 px at most, then a lower quality until it weighs under 30 kB); SatMe then
// writes it as a progressive JPEG, so that the other station sees it sharpen while it comes. The time shown follows the link's speed.
function oublie() { E.pret = null; $('prepa').hidden = true; $('choix').value = ''; }
function duree(octets) { const bps = E.v && E.v.modem && E.v.modem.bps; if (!bps) return 'durée inconnue (pas encore de débit mesuré)'; const s = Math.round(octets * 8 * 1.15 / bps); return 'environ ' + (s < 90 ? s + ' s' : Math.round(s / 60) + ' min') + ' à ' + bps + ' bit/s'; }
function pret(nom, octets, apercu) {
  const max = (E.v && E.v.envoiMax) || 46080;
  if (octets.length > max) { oublie(); $('erreur').textContent = 'Trop gros : ' + Math.ceil(octets.length / 1024) + ' ko (au plus ' + Math.floor(max / 1024) + ' ko par cette liaison).'; return; }
  E.pret = { nom, octets };
  $('prepa-img').hidden = !apercu; if (apercu) $('prepa-img').src = apercu;
  $('prepa-t').textContent = nom + ' · ' + (octets.length / 1024).toFixed(1) + ' ko · ' + duree(octets.length);
  $('prepa').hidden = false; $('erreur').textContent = '';
}
function prepare(f) {
  if (!f) return;
  if (!f.type.startsWith('image/')) return f.arrayBuffer().then(a => pret(f.name, new Uint8Array(a), null));
  const img = new Image(), url = URL.createObjectURL(f);
  img.onload = () => {
    const k = Math.min(1, 480 / Math.max(img.width, img.height)), c = document.createElement('canvas'); c.width = Math.round(img.width * k); c.height = Math.round(img.height * k);
    c.getContext('2d').drawImage(img, 0, 0, c.width, c.height); URL.revokeObjectURL(url);
    let q = 0.7, d = c.toDataURL('image/jpeg', q); while (d.length * 0.75 > 30000 && q > 0.2) { q -= 0.1; d = c.toDataURL('image/jpeg', q); }
    const bin = atob(d.split(',')[1]), o = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) o[i] = bin.charCodeAt(i);
    pret(f.name.replace(/\.[^.]*$/, '') + '.jpg', o, d);
  };
  img.onerror = () => { URL.revokeObjectURL(url); f.arrayBuffer().then(a => pret(f.name, new Uint8Array(a), null)); };
  img.src = url;
}

// ------------------------------------------------------------------ Winlink mail: the account, the gateway, the folders (all kept on this PC)
function onglet(o) { E.onglet = o; $('p-session').hidden = o !== 'session'; $('p-winlink').hidden = o !== 'winlink'; $('o-session').className = 'onglet' + (o === 'session' ? ' actif' : ''); $('o-winlink').className = 'onglet' + (o === 'winlink' ? ' actif' : ''); }
$('o-session').onclick = () => onglet('session');
$('o-winlink').onclick = () => onglet('winlink');
// The password: sent once in the request's body, the field emptied at once; never kept by the page.
$('wl-mdp-ok').onclick = () => { const m = $('wl-mdp').value; $('wl-mdp').value = ''; ecris('api/vara/winlink/compte', {}, new URLSearchParams({ mdp: m }).toString()).then(dis); };
$('wl-mdp-oublie').onclick = () => ecris('api/vara/winlink/oublie', {}).then(dis);
$('wl-pass-ok').onclick = () => ecris('api/vara/winlink/passerelle', { indicatif: $('wl-pass').value, khz: $('wl-khz').value }).then(dis);
// Tuning the QO-100 receiver on the gateway (reception only).
$('wl-accorde').onclick = () => { const k = parseFloat($('wl-khz').value.replace(',', '.')); if (k > 0) ecris('api/qo100/accorde', { hz: String(Math.round(k * 1000)), classe: 'vara' }).then(dis); };
E.dossier = 'in';
for (const b of document.querySelectorAll('.wl-dossiers button')) b.onclick = () => { E.dossier = b.dataset.d; for (const x of document.querySelectorAll('.wl-dossiers button')) x.className = x === b ? 'actif' : ''; $('wl-liste').dataset.c = ''; rend(); };
$('wl-ecrire').onclick = () => { $('wl-ecrit').hidden = !$('wl-ecrit').hidden; $('wl-lu').hidden = true; };
$('wl-pj').onchange = () => { const f = $('wl-pj').files[0]; E.pj = null; $('wl-pj-t').firstChild.textContent = '📎 Pièce jointe… '; if (!f) return;
  if (f.size > 46080) { $('erreur').textContent = 'Pièce jointe trop grosse : 45 ko au plus.'; $('wl-pj').value = ''; return; }
  f.arrayBuffer().then(a => { const o = new Uint8Array(a); let b = ''; for (let i = 0; i < o.length; i += 8192) b += String.fromCharCode.apply(null, o.subarray(i, i + 8192)); E.pj = { nom: f.name, b64: btoa(b) }; $('wl-pj-t').firstChild.textContent = '📎 ' + f.name + ' (' + (o.length / 1024).toFixed(1) + ' ko) '; }); };
$('wl-depose').onclick = () => ecris('api/vara/winlink/depose', {}, JSON.stringify({ a: $('wl-a').value, sujet: $('wl-sujet').value, texte: $('wl-texte').value, piece: E.pj })).then(dis).then(r => {
  if (r && r.ok) { for (const id of ['wl-a', 'wl-sujet', 'wl-texte', 'wl-pj']) $(id).value = ''; E.pj = null; $('wl-pj-t').firstChild.textContent = '📎 Pièce jointe… '; $('wl-ecrit').hidden = true; } });
$('wl-liste').onclick = ev => { const b = ev.target.closest('[data-mid]'); if (b) litLettre(b.dataset.d, b.dataset.mid); };
$('wl-ferme').onclick = () => { $('wl-lu').hidden = true; };
$('wl-efface').onclick = () => ecris('api/vara/winlink/efface', { mid: E.lu }).then(dis).then(() => { $('wl-lu').hidden = true; });
function litLettre(d, mid) {
  lis('api/vara/winlink/message' + '?d=' + d + '&mid=' + encodeURIComponent(mid)).then(m => {
    if (!m || !m.ok) return; E.lu = mid; $('wl-ecrit').hidden = true; $('wl-lu').hidden = false; $('wl-efface').hidden = d !== 'out';
    $('wl-lu-e').innerHTML = '<b>' + esc(m.sujet) + '</b><br><small>De ' + esc(m.de) + ' à ' + esc((m.a || []).join(', ')) + ' · ' + esc(m.date) + '</small>';
    $('wl-lu-t').textContent = m.texte; $('wl-lu').scrollIntoView({ block: 'nearest' });
    $('wl-lu-p').innerHTML = (m.pieces || []).map(p => '<a download="' + esc(p.nom) + '" href="' + 'api/vara/winlink/piece' + '?d=' + d + '&mid=' + encodeURIComponent(mid) + '&n=' + p.n + '">📎 ' + esc(p.nom) + ' (' + (p.taille / 1024).toFixed(1) + ' ko)</a>').join('');
  });
}
function winlink(v, pret) {
  const w = v.winlink || {}, d = (w.dossiers || {})[E.dossier] || [];
  $('wl-ind').textContent = v.indicatif ? '· ' + v.indicatif : '';
  $('wl-mdp-etat').innerHTML = w.mdpEnregistre ? '<span class="ok-t">✓ Mot de passe enregistré.</span>' : '<span class="mal-t">Aucun mot de passe enregistré : le taper ci-dessous.</span>';
  if (document.activeElement !== $('wl-pass') && document.activeElement !== $('wl-khz') && !E.passVu) { $('wl-pass').value = w.passerelle || ''; $('wl-khz').value = w.khz || ''; E.passVu = true; }
  $('wl-connecte').disabled = !pret || !w.mdpEnregistre || !!w.enCours;
  const n = ((w.dossiers || {}).out || []).length;
  $('wl-etat').textContent = w.enCours ? 'Échange B2F en cours…' : w.session ? 'Session ouverte, appel de la passerelle…' : w.resultat ? 'Dernier échange : ' + w.resultat : !w.mdpEnregistre ? 'Enregistrer le mot de passe d’abord.' : (n ? n + ' message(s) à envoyer. ' : '') + 'Un clic relève et envoie, puis raccroche ; rien n’est relevé tout seul.';
  const j = (w.journal || []).join('\n'); if ($('wl-journal').textContent !== j) { $('wl-journal').textContent = j; $('wl-journal').scrollTop = $('wl-journal').scrollHeight; }
  const c = E.dossier + JSON.stringify(d.map(m => m.mid)); if ($('wl-liste').dataset.c === c) return; $('wl-liste').dataset.c = c;
  $('wl-liste').innerHTML = d.map(m => '<button type="button" class="lettre ' + E.dossier + '" data-d="' + E.dossier + '" data-mid="' + esc(m.mid) + '"><b class="mono">' + esc(E.dossier === 'in' ? m.de : (m.a || []).join(', ')) + '</b><small>' + esc(m.date) + (m.pieces ? ' · 📎' : '') + '</small><em>' + esc(m.sujet) + '</em></button>').join('')
    || '<div class="vide">' + (E.dossier === 'in' ? 'Rien reçu pour l’instant.' : E.dossier === 'out' ? 'Boîte d’envoi vide : « Écrire ».' : 'Rien envoyé pour l’instant.') + '</div>';
}

// ------------------------------------------------------------------ what is shown
const heure = ms => { const d = new Date(ms); return [d.getHours(), d.getMinutes(), d.getSeconds()].map(n => String(n).padStart(2, '0')).join(':'); };
const mmss = s => Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0');
function rend() {
  const v = E.v; if (!v) return;
  if (v.absent) { $('modem-t').textContent = 'VARA SAT absent de ce SatMe'; return; }
  const m = v.modem || {}, marche = !!m.ouvert, em = v.emission || {}, s = em.session || {}, lie = m.liaison, moi = v.indicatif || '?';
  $('modem').className = 'pilule ' + (marche ? (m.carteSonPerdue ? 'mal' : 'ok') : m.erreur ? 'mal' : '');
  $('modem-t').textContent = marche ? (v.simule ? 'modem simulé' : (m.version || 'modem en marche')) : v.demarrage ? 'démarrage…' : 'modem arrêté — le démarrer dans l’onglet QO-100';
  $('lie').className = 'pilule ' + (lie ? 'ok' : m.enAttente ? 'mal' : '');
  $('lie-t').textContent = lie ? moi + ' ↔ ' + (v.autre || '?') : m.enAttente ? 'appel en cours…' : 'pas de liaison';
  $('avec').textContent = lie ? 'avec ' + (v.autre || '?') : '';
  const emet = !!em.emet; $('bandeau').className = emet ? 'vu' : '';
  // Gauges.
  $('j-sn').textContent = marche && m.sn != null ? m.sn + ' dB' : '—'; $('j-sn-b').style.width = marche && m.sn != null ? Math.max(0, Math.min(100, (m.sn + 15) * 3)) + '%' : '0';
  $('j-bps').textContent = marche && m.bps != null ? m.bps + ' bit/s' + (m.niveau != null ? ' · niv. ' + m.niveau : '') : '—';
  $('j-bps-b').style.width = marche && m.bps != null ? Math.max(3, Math.min(100, Math.log10(Math.max(10, m.bps)) / 3.7 * 100)) + '%' : '0';
  $('j-lie').textContent = !marche ? '—' : lie ? 'établie' : m.enAttente ? 'appel…' : 'aucune'; $('j-lie').style.color = lie ? 'var(--rx)' : '';
  $('j-tx').textContent = !marche ? '—' : (emet ? 'ÉMISSION' : m.occupe ? 'occupé' : 'libre'); $('j-tx').style.color = emet ? 'var(--tx)' : m.occupe ? 'var(--or)' : '';
  // The session: its countdown, +10 min, the gestures that open one.
  const ouverte = !!s.ouverte; E.restant = ouverte ? s.restantS : null; E.recuMs = Date.now();
  $('session-z').className = ouverte ? 'ouverte' : ''; $('plus').disabled = !ouverte; compte();
  const pret = !!em.disponible && marche && !ouverte && !em.refus;
  winlink(v, pret);
  for (const id of ['b-conn', 'b-cq', 'b-ecoute']) $(id).disabled = !pret;
  $('note-s').textContent = !em.disponible ? 'Émission indisponible ici : ' + (em.pourquoi || '') : !marche ? 'Démarrer le modem d’abord (onglet QO-100, carte VARA SAT).' : ouverte ? 'Une session est ouverte : STOP la ferme.' : em.refus ? 'Pas prête : ' + em.refus :
    'Destination : ' + (em.chaine && em.chaine.destination === 'air' ? 'l’air (QO-100)' : em.chaine && em.chaine.destination === 'simulation' ? 'simulation (rien n’est émis)' : 'charge fictive') + '. Une session dure ' + (s.dureeMin || 15) + ' min, ' + (s.maxMin || 60) + ' min au plus.';
  $('etat-s').textContent = ouverte ? 'Session : ' + s.quoi + (s.accepte ? ' · appels acceptés' : '') : s.raison ? 'Dernière session fermée : ' + s.raison : 'Aucune session : le modem n’émet pas.';
  // Writing: only in a session the operator opened, the link made; else why not.
  const t = v.texte || {};
  $('envoie').disabled = !t.possible; $('texte').disabled = !t.possible; $('pourquoi').textContent = t.possible ? '' : 'Envoi impossible : ' + (t.pourquoi || '');
  $('trombone').className = t.possible ? '' : 'off'; $('envoie-fichier').disabled = !t.possible;
  if (E.pret) $('prepa-t').textContent = E.pret.nom + ' · ' + (E.pret.octets.length / 1024).toFixed(1) + ' ko · ' + duree(E.pret.octets.length);
  fichiers(v.fichiers || []);
  // Heard.
  const h = (v.entendus || []).slice(0, 60).map(x => '<div class="' + esc(x.genre) + '"><b class="mono">' + esc(x.station || x.genre) + '</b><span class="mono">' + heure(x.ms) + '</span><small>' + esc(x.genre + ' · ' + x.texte) + '</small></div>').join('');
  if ($('entendus').dataset.h !== h) { $('entendus').innerHTML = h || '<div class="vide">Rien entendu pour l’instant.</div>'; $('entendus').dataset.h = h; }
  bulles(v.dialogue || [], moi);
}
function bulles(d, moi) {
  const cle = d.length + ':' + ((d[d.length - 1] || {}).ms || 0); if (E.vu === cle) return; E.vu = cle;
  const z = $('dialogue'), bas = z.scrollTop + z.clientHeight >= z.scrollHeight - 12; z.textContent = '';
  if (!d.length) { z.innerHTML = '<div class="vide">Les messages de la liaison apparaissent ici : les vôtres à droite, ceux de la station reliée à gauche.</div>'; return; }
  for (const p of d.slice(-150)) {
    const b = document.createElement('div'); b.className = 'bulle ' + p.sens;
    const s = document.createElement('small');
    if (p.sens !== 'etat') { const n = document.createElement('b'); n.className = 'mono'; n.textContent = p.sens === 'tx' ? (p.de || moi) : (p.de || '?'); s.appendChild(n); }
    s.appendChild(document.createTextNode(heure(p.ms))); b.appendChild(s); b.appendChild(document.createTextNode(p.texte)); z.appendChild(b);
  }
  if (bas || d[d.length - 1].sens === 'tx') z.scrollTop = z.scrollHeight;
}
/** The files of the link: a picture shows while it comes (what is there of it), a file received and checked can be saved. */
const ETATS = { cours: 'en cours', ok: 'reçu, vérifié', bad: 'abîmé', arret: 'arrêté' };
function fichiers(fs) {
  const cf = fs.map(f => f.id + f.sens + f.fait + f.etat).join('|'); if ($('fichiers').dataset.c === cf) return; $('fichiers').dataset.c = cf;
  $('fichiers').innerHTML = fs.slice().reverse().map(f => {
    const src = 'api/vara/fichier' + '?id=' + encodeURIComponent(f.id) + '&n=' + f.fait, fini = f.sens === 'tx' && f.etat === 'cours' && f.fait >= f.taille;
    const etat = fini ? 'envoyé, en attente du contrôle' : f.sens === 'tx' && f.etat === 'ok' ? 'bien reçu par ' + f.pair : ETATS[f.etat] || f.etat;
    return '<div class="fichier ' + f.sens + '">' + (f.image && f.fait > 600 ? '<img alt="" src="' + src + '">' : '<span class="ico">' + (f.image ? '🖼' : '📄') + '</span>') +
      '<span class="nom">' + (f.sens === 'tx' ? '→ ' : '← ') + esc(f.nom) + ' <small>' + esc(f.pair) + '</small></span>' +
      (f.etat === 'cours' && f.fait < f.taille ? '<button type="button" data-stop="' + esc(f.id) + '">Arrêter</button>' : f.sens === 'rx' && f.etat === 'ok' ? '<a download="' + esc(f.nom) + '" href="' + src + '&telecharge=1">Télécharger</a>' : '<span></span>') +
      '<small>' + (f.fait / 1024).toFixed(1) + ' / ' + (f.taille / 1024).toFixed(1) + ' ko · ' + esc(etat) + (f.range ? ' · gardé dans recus/' + esc(f.range) : '') + '</small>' +
      '<div class="barre"><i style="width:' + Math.round(f.fait / f.taille * 100) + '%;background:' + (f.etat === 'bad' || f.etat === 'arret' ? 'var(--or)' : f.sens === 'tx' ? 'var(--tx)' : 'var(--rx)') + '"></i></div></div>';
  }).join('');
}
/** The session's countdown, between two readings (display only). */
function compte() {
  if (E.restant == null) { $('compte').textContent = '—'; return; }
  $('compte').textContent = mmss(Math.max(0, E.restant - Math.floor((Date.now() - E.recuMs) / 1000)));
}

// ------------------------------------------------------------------ the waterfall: the sound given to the modem, 0 to 3 kHz
const PAL = (() => { const p = []; for (let i = 0; i < 256; i++) { const x = i / 255; p.push([Math.round(255 * Math.min(1, Math.max(0, 2.2 * x - 1))), Math.round(255 * Math.min(1, Math.max(0, 1.6 * x - 0.15))), Math.round(255 * Math.min(1, 0.25 + 1.3 * Math.sin(Math.PI * Math.min(1, x * 1.15))))]); } return p; })();
function taille(c) { const r = c.getBoundingClientRect(); if (c.width !== Math.round(r.width) || c.height !== Math.round(r.height)) { c.width = Math.round(r.width); c.height = Math.round(r.height); } return [c.width, c.height]; }
function chute(s) {
  const b = s && s.bins; $('chute-n').textContent = !b || !b.length ? 'pas de son vers le modem' : s.simule ? 'simulation' : '';
  if (!b || !b.length) return;
  const c = $('chute'), [L] = taille(c), g = c.getContext('2d');
  g.drawImage(c, 0, 1);
  const img = g.createImageData(L, 1); let mn = Infinity, mx = -Infinity; for (const x of b) { if (x < mn) mn = x; if (x > mx) mx = x; }
  const bas = mn, haut = Math.max(mn + 25, mx);
  for (let x = 0; x < L; x++) { const q = PAL[Math.max(0, Math.min(255, Math.round((b[Math.floor(x / L * b.length)] - bas) / (haut - bas) * 255)))]; img.data[4 * x] = q[0]; img.data[4 * x + 1] = q[1]; img.data[4 * x + 2] = q[2]; img.data[4 * x + 3] = 255; }
  g.putImageData(img, 0, 0);
}

// ------------------------------------------------------------------ reading (nothing is sent by these timers)
function sonde() { return lis('api/vara').then(v => { E.v = v; rend(); }).catch(() => {}); }
sonde();
setInterval(() => { if (!document.hidden) sonde(); }, 1000);
setInterval(() => { if (!document.hidden) lis('api/vara/spectre').then(chute).catch(() => {}); }, 300);
setInterval(compte, 1000);
