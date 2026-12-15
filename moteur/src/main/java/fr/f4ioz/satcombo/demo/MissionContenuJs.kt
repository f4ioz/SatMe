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
 * The beginner's mission « Premier contact par l’ISS »: what the trio says, step after step, the gestures asked of
 * the player, the closing questions with their corrections, and how far one has got ([PUR]: no DOM, run under node
 * by the tests). [MissionJs] plays it over the page.
 *
 * **Every technical fact said here is listed with its source** in `docs/mission-premier-contact-sources.fr.md`:
 * change a figure, a frequency or a callsign here only with that file. A fact not checked does not go in.
 *
 * Texts are `{ fr: … }` objects (an `en` beside it is read in English, French being the fallback). A line: `q` who
 * speaks, `h` its mood, `t` its words (`**bold**`), `d` a joke (left out without the characters), `g` Doppler's
 * sliding words ('monte' / 'descend'), `seul` 'demo' or 'reel' (said only in the demonstration, or only outside it),
 * `cible` the page's element shown (a CSS selector), `vue` / `pan` / `carnet` the tab, the APRS sub-tab and the log's view it needs, `accent` what the
 * step's drawing stresses, `geste` what the player is asked to do himself (demonstration only; never a transmission).
 * No `$` in the script (a Kotlin template).
 */
object MissionContenuJs {

    const val PUR = """
// ------------------------------------------------------------------ the mission « Premier contact par l’ISS »: its content and its progress (no DOM; also run under node by MissionJsTest)
const MN_V = 1, MN_CLE = 'satme.mission.premier-contact';
const MN_NOMS = { gamma: 'Gamma', kepler: 'Kepler', doppler: 'Doppler' };
const MN_MOTS = { fr: {
  titre: 'Premier contact par l’ISS', mission: 'Mission', suivant: 'Suivant', precedent: 'Retour', etape: 'Étape {0} sur {1}', quitter: 'Quitter la mission (tu reprendras ici)',
  sobre: 'sans les personnages', sobreAide: 'Le texte reste, sans les dessins ni les blagues',
  demoBandeau: 'Démonstration : rien n’émet', reelBandeau: 'Explications seulement — pour t’entraîner : satme --demo',
  geste: 'À toi de jouer', gesteFait: 'Bien joué !', gestePasse: 'Passer ce geste', absent: 'Cet élément n’est pas à l’écran en ce moment : la mission continue quand même.',
  rappel: 'Rappel', question: 'Question {0} sur {1}', juste: 'Bonne réponse !', faux: 'Pas tout à fait.', bonne: 'La bonne réponse : ', questionSuivante: 'Question suivante', voirBadge: 'Voir mon badge',
  badge: 'Badge « Premier contact par l’ISS »', badgeSous: 'Mission accomplie', etoiles: '{0} étoile{s} sur {1}', bilanQuestions: '{0} bonne{s} réponse{s} sur {1}', bilanGestes: '{0} geste{s} réussi{s} sur {1}',
  badgeEtApres: 'Avant un vrai passage : regarde la page d’état d’ARISS (ariss.org) pour savoir quel poste et quelle fréquence sont en service, puis l’onglet Suivi pour l’heure du passage.',
  recommencer: 'Tout recommencer', fermer: 'Fermer', commencer: 'Commencer la mission', reprendre: 'Reprendre à l’étape {0}', revoir: 'Revoir la mission',
  confirmer: 'Tout recommencer ? Ta progression et ton badge seront effacés.',
  carteTitre: 'Mission d’initiation : premier contact par l’ISS', carteAide: 'Sept étapes courtes avec Gamma, Kepler et Doppler : le passage, l’effet Doppler, le relais APRS de l’ISS, écouter, répondre, noter au carnet, puis trois questions corrigées. Les personnages expliquent et montrent ; ils ne cliquent jamais sur une commande d’émission. Les gestes se jouent en démonstration (satme --demo).',
  etatNeuf: 'Pas encore commencée.', etatEnCours: 'En cours : étape {0} sur {1}.', etatFini: 'Badge obtenu : {0} étoile{s} sur {1}.',
  exemple: 'Exemple (stations inventées)', illustration: 'Illustration : ordre de grandeur', recu: 'Reçu', toi: 'Toi', loin: 'Station lointaine', schema: 'Schéma', elMax: 'élévation max',
  reprise: 'Reprise là où tu t’étais arrêté.', lancer: 'Mission d’initiation : premier contact par l’ISS', fait: 'fait',
} };

const MN = {
  id: 'premier-contact',
  etapes: [
    { id: 'passage', titre: { fr: 'Le passage' }, couleur: '#F2B544', tableau: 'passage', vue: 'station', lignes: [
      { q: 'kepler', h: 'content', t: { fr: 'Bienvenue ! Mission du jour : ton **premier contact par l’ISS**. On y va pas à pas.' } },
      { q: 'gamma', h: 'clin', seul: 'demo', t: { fr: 'Et sans risque : on est en **démonstration**. Rien n’émet. Nous, on explique et on montre : les commandes, c’est toujours toi.' } },
      { q: 'gamma', h: 'clin', seul: 'reel', t: { fr: 'Ici, on explique et on montre seulement : on ne touche à aucune commande. Pour t’entraîner sans risque, lance SatMe en démonstration : **satme --demo**.' } },
      { q: 'kepler', h: 'neutre', t: { fr: 'L’ISS tourne autour de la Terre à **400 km** d’altitude environ. Un tour complet : à peu près **90 minutes**.' } },
      { q: 'doppler', h: 'surpris', g: 'monte', d: 1, t: { fr: 'Elle fonce ! Environ 28 000 km/h !' } },
      { q: 'kepler', h: 'reflechit', t: { fr: 'À cette vitesse (environ 28 000 km/h), elle ne reste au-dessus de ton horizon que quelques minutes : c’est un **passage**. Une dizaine de minutes au mieux.' } },
      { q: 'kepler', h: 'neutre', accent: 'aos', t: { fr: 'Trois mots à retenir. **AOS** (Acquisition Of Signal) : l’ISS se lève sur ton horizon, son signal arrive.' } },
      { q: 'kepler', h: 'content', accent: 'max', t: { fr: '**Élévation maximale** : le point le plus haut du passage dans ton ciel. Plus elle est haute, plus l’ISS est proche de toi.' } },
      { q: 'kepler', h: 'neutre', accent: 'los', t: { fr: '**LOS** (Loss Of Signal) : elle se couche sur l’horizon, le signal s’éteint. Fin du passage.' } },
      { q: 'gamma', h: 'content', cible: '#infos-passage', t: { fr: 'Dans l’onglet **Suivi**, SatMe calcule ces trois repères pour le satellite suivi : heure de l’AOS, élévation maximale, heure du LOS.' } },
      { q: 'kepler', h: 'oups', d: 1, t: { fr: 'Moi, je l’avais calculé à la main. Sur un bout de papier. Que j’ai rangé… quelque part.' } },
    ] },
    { id: 'doppler', titre: { fr: 'La fréquence glisse' }, couleur: '#FF7A59', tableau: 'doppler', vue: 'station', lignes: [
      { q: 'doppler', h: 'content', g: 'monte', t: { fr: 'Une ambulance qui passe : sa sirène est plus **aiguë** quand elle arrive…' } },
      { q: 'doppler', h: 'clin', g: 'descend', t: { fr: '…et plus **grave** quand elle s’éloigne. C’est l’**effet Doppler**.' } },
      { q: 'kepler', h: 'neutre', accent: 'arrive', t: { fr: 'Avec les ondes radio, c’est pareil. L’ISS s’approche : tu la reçois un peu **plus haut** en fréquence.' } },
      { q: 'doppler', h: 'neutre', accent: 'part', t: { fr: 'Elle s’éloigne : un peu **plus bas**. Et au moment où elle est au plus près de toi : pile la fréquence d’origine.' } },
      { q: 'gamma', h: 'reflechit', t: { fr: 'Combien ? Le décalage vaut la fréquence, multipliée par la vitesse d’approche, divisée par la vitesse de la lumière.' } },
      { q: 'gamma', h: 'content', t: { fr: 'Sur **145,825 MHz**, cela fait environ **3,5 kHz** au plus : en plus au début du passage, en moins à la fin.' } },
      { q: 'doppler', h: 'surpris', t: { fr: 'Et vers 437 MHz, une fréquence trois fois plus haute : trois fois plus de glissement. Environ **10 kHz** !' } },
      { q: 'kepler', h: 'content', cible: '#v-station [data-tuile="frequences"]', t: { fr: 'SatMe calcule ce glissement en continu : regarde la fréquence de réception (RX) de la tuile **Fréquences (Doppler)**. Si ton poste est branché, SatMe le recale pour toi.' } },
      { q: 'doppler', h: 'rit', g: 'descend', d: 1, t: { fr: 'Je m’éloiiigne… ma voix desceeend…' } },
    ] },
    { id: 'relais', titre: { fr: 'Le relais de l’ISS' }, couleur: '#4FC3FF', tableau: 'relais', lignes: [
      { q: 'gamma', h: 'content', t: { fr: 'À bord de l’ISS, il y a des postes radioamateurs. Le programme s’appelle **ARISS** : Amateur Radio on the International Space Station.' } },
      { q: 'gamma', h: 'neutre', accent: 'monte', t: { fr: 'Un de ces postes peut servir de **digipeater** : un relais numérique. Il reçoit un paquet de données et le réémet aussitôt, sur la même fréquence.' } },
      { q: 'kepler', h: 'content', accent: 'descend', t: { fr: 'De là-haut, il est entendu très loin : ton paquet peut atteindre des stations à plus de 1 000 km de chez toi.' } },
      { q: 'gamma', h: 'neutre', t: { fr: 'Ces paquets, c’est de l’**APRS** : une position, un court message, un statut. En FM, à 1 200 bits par seconde.' } },
      { q: 'gamma', h: 'content', t: { fr: 'La fréquence habituelle : **145,825 MHz**, pour monter comme pour redescendre.' } },
      { q: 'kepler', h: 'reflechit', t: { fr: 'Attention : ARISS utilise aussi **437,825 MHz**, et les postes changent parfois de mode. Avant un vrai passage, lis la page d’état d’ARISS : elle dit ce qui est en service.' } },
      { q: 'gamma', h: 'neutre', accent: 'monte', t: { fr: 'Pour passer par le relais, ta trame porte le chemin **ARISS** : c’est le nom auquel le relais répond.' } },
      { q: 'gamma', h: 'content', accent: 'descend', t: { fr: 'Quand il répète une trame, il la signe : **RS0ISS** suivi d’une étoile. RS0ISS est l’indicatif du poste du module russe de l’ISS.' } },
      { q: 'doppler', h: 'clin', d: 1, t: { fr: 'RS-zéro-ISS. Un zéro, pas la lettre O. Je dis ça, je passe.' } },
    ] },
    { id: 'ecouter', titre: { fr: 'Écouter' }, couleur: '#5BD68A', tableau: 'ecoute', vue: 'aprs', pan: 'aq-p-st', lignes: [
      { q: 'kepler', h: 'content', cible: '#aq-boite', t: { fr: 'Assez parlé : on écoute ! Voici l’onglet **APRS**. Chaque rond sur la carte est une station entendue.' } },
      { q: 'gamma', h: 'clin', seul: 'demo', t: { fr: 'En démonstration, tout est inventé : les stations, leurs indicatifs, leurs trames. Parfait pour s’entraîner.' } },
      { q: 'kepler', h: 'neutre', cible: '#aq-boite .aq-legende', t: { fr: 'La légende donne le chemin de chaque station : en direct, par un digipeater au sol, par **satellite**, ou par Internet.' } },
      { q: 'gamma', h: 'content', seul: 'demo', geste: 'viasat', cible: '#aq-viasat', t: { fr: 'À toi : clique sur **Via satellite**. Il ne restera que les stations reçues par le relais d’un satellite.' } },
      { q: 'gamma', h: 'content', seul: 'reel', cible: '#aq-viasat', t: { fr: 'Le bouton **Via satellite** ne garde que les stations reçues par le relais d’un satellite.' } },
      { q: 'kepler', h: 'content', seul: 'demo', cible: '#aq-liste', t: { fr: 'Regarde les distances dans la liste : des centaines de kilomètres. Sans le relais, ces stations seraient hors de portée.' } },
      { q: 'kepler', h: 'content', seul: 'reel', cible: '#aq-liste', t: { fr: 'La liste donne la distance de chaque station. Par le relais d’un satellite, on entend bien plus loin qu’en direct : des centaines de kilomètres.' } },
      { q: 'doppler', h: 'surpris', accent: 'arrive', t: { fr: 'Pendant un vrai passage, les trames arrivent une à une, en direct : la carte et la liste se remplissent sous tes yeux.' } },
      { q: 'gamma', h: 'neutre', cible: '.aq-onglets button[data-p="aq-p-trames"]', t: { fr: 'Le panneau **Trames** montre le texte brut. Cherche **RS0ISS*** dans le chemin : c’est la signature du relais de l’ISS.' } },
    ] },
    { id: 'repondre', titre: { fr: 'Répondre' }, couleur: '#C79BFF', tableau: 'retour', vue: 'aprs', pan: 'aq-p-emet', lignes: [
      { q: 'gamma', h: 'content', cible: '#ae-carte', t: { fr: 'On a entendu : maintenant, on prépare une réponse. Voici **Contact par satellite**.' } },
      { q: 'kepler', h: 'neutre', cible: '#acq-liste', t: { fr: 'Pendant un passage, les stations entendues par le satellite s’affichent ici, celles qui t’appellent en tête, avec une réponse toute prête.' } },
      { q: 'gamma', h: 'content', seul: 'demo', geste: 'message', cible: '#ae-texte', t: { fr: 'À toi : écris un message. Dans **À**, un indicatif de la démonstration, par exemple QG7ISS. Puis un texte court : « Bonjour via ISS ».' } },
      { q: 'gamma', h: 'content', seul: 'reel', cible: '#ae-texte', t: { fr: 'Un message se prépare ici : l’indicatif du destinataire dans **À**, puis un texte court.' } },
      { q: 'gamma', h: 'neutre', cible: '#ae-apercu', t: { fr: 'L’aperçu montre la trame telle qu’elle partirait : ton indicatif, le chemin **ARISS**, puis ton message.' } },
      { q: 'doppler', h: 'surpris', d: 1, cible: '#ae-emet', t: { fr: 'Et ce bouton rouge, là ?!' } },
      { q: 'gamma', h: 'neutre', seul: 'demo', cible: '#ae-emet', t: { fr: '**Émettre** : c’est toujours toi qui décides, jamais nous. Un clic, une trame. En démonstration, aucun émetteur réel n’est ouvert : rien ne part dans les airs.' } },
      { q: 'gamma', h: 'neutre', seul: 'reel', cible: '#ae-emet', t: { fr: '**Émettre** : c’est toujours toi qui décides, jamais nous. Un clic, une trame. Nous ne cliquons pas à ta place.' } },
      { q: 'kepler', h: 'content', accent: 'monte', t: { fr: 'Si ta trame monte jusqu’à l’ISS, le relais la répète aussitôt. Et toi aussi, tu l’entends redescendre !' } },
      { q: 'gamma', h: 'content', accent: 'descend', cible: '#ae-carte .acq-tete', t: { fr: 'C’est cela, **voir sa trame revenir du satellite** : la preuve que l’ISS t’a reçu. SatMe l’écrit alors ici : « Ta trame est revenue du satellite ».' } },
      { q: 'kepler', h: 'reflechit', t: { fr: 'Pas revenue ? Le relais ne l’a peut-être pas reçue : il est partagé par beaucoup de stations à la fois. On attend un peu et on réessaie.' } },
      { q: 'doppler', h: 'clin', d: 1, t: { fr: 'Et des messages courts ! Plus c’est court, mieux ça passe. Comme moi.' } },
    ] },
    { id: 'carnet', titre: { fr: 'Le carnet' }, couleur: '#FFB454', tableau: 'carnet', vue: 'aprs', pan: 'aq-p-emet', lignes: [
      { q: 'kepler', h: 'content', t: { fr: 'Un contact, ça se note ! Le **carnet de trafic** est la mémoire de ta station.' } },
      { q: 'gamma', h: 'neutre', cible: '#acq-liste', t: { fr: 'Dans SatMe, l’échange est fait quand les messages sont passés dans les deux sens. L’assistant propose alors **Noter au carnet**, sur la ligne de la station.' } },
      { q: 'gamma', h: 'content', accent: 'ecrit', t: { fr: 'Un clic de ta part, et la ligne s’écrit toute seule : date et heure, indicatif, locator s’il est connu, satellite, mode APRS.' } },
      { q: 'kepler', h: 'neutre', vue: 'carnet', carnet: 'contacts', cible: '#cr-contacts', t: { fr: 'Et voici l’onglet **Carnet**, vue **Contacts** : une ligne par contact, avec sa date, l’indicatif, le locator, le satellite et le mode.' } },
      { q: 'kepler', h: 'reflechit', vue: 'carnet', carnet: 'contacts', cible: '#cr-contacts thead', t: { fr: 'L’heure se note en **UTC**, le temps universel : la même heure pour toutes les stations, où qu’elles soient sur Terre.' } },
      { q: 'doppler', h: 'rit', g: 'monte', d: 1, vue: 'carnet', t: { fr: 'Un contact par l’espace dans le carnet ! J’en ai la voix qui monte !' } },
      { q: 'gamma', h: 'content', vue: 'carnet', t: { fr: 'Dernière étape : un récapitulatif. Trois questions, chacune après un rappel, et on t’explique chaque réponse.' } },
    ] },
    { id: 'recap', titre: { fr: 'Le récapitulatif' }, couleur: '#3FE0C8', tableau: '', lignes: [
      { q: 'kepler', h: 'content', t: { fr: 'Tu as tout vu : le passage, le Doppler, le relais, l’écoute, la réponse, le carnet. Trois questions pour finir !' } },
      { q: 'gamma', h: 'clin', d: 1, t: { fr: 'Pas de piège : la réponse est toujours dans le rappel. Et on corrige tout.' } },
    ] },
  ],
  gestes: ['viasat', 'message'],
  questions: [
    { id: 'aos', q: 'kepler',
      rappel: { fr: 'Un passage commence à l’**AOS** : l’ISS se lève sur ton horizon. Il passe par l’**élévation maximale**, le point le plus haut. Il finit au **LOS** : elle se couche.' },
      question: { fr: 'L’ISS vient de se lever sur ton horizon. Comment s’appelle ce moment ?' },
      choix: [{ fr: 'Le LOS' }, { fr: 'L’AOS' }, { fr: 'L’élévation maximale' }], bon: 1,
      explication: { fr: 'L’AOS (Acquisition Of Signal) : le début du passage, le signal devient recevable.' },
      pourquoi: [{ fr: 'Le LOS (Loss Of Signal), c’est la fin du passage : l’ISS se couche.' }, { fr: '' }, { fr: 'L’élévation maximale, c’est le point le plus haut, en cours de passage.' }] },
    { id: 'doppler', q: 'doppler',
      rappel: { fr: 'Quand l’ISS **s’approche**, tu la reçois **plus haut** en fréquence ; quand elle **s’éloigne**, **plus bas**. Sur 145,825 MHz, l’écart atteint environ 3,5 kHz.' },
      question: { fr: 'Début de passage : l’ISS vient vers toi. Où la reçois-tu ?' },
      choix: [{ fr: 'Un peu au-dessus de 145,825 MHz' }, { fr: 'Pile sur 145,825 MHz' }, { fr: 'Un peu en dessous de 145,825 MHz' }], bon: 0,
      explication: { fr: 'Elle s’approche : la fréquence reçue monte, jusqu’à environ 3,5 kHz au-dessus de 145,825 MHz.' },
      pourquoi: [{ fr: '' }, { fr: 'Pile sur la fréquence : seulement à l’instant où l’ISS est au plus près de toi.' }, { fr: 'En dessous : c’est en fin de passage, quand l’ISS s’éloigne.' }] },
    { id: 'retour', q: 'gamma',
      rappel: { fr: 'Le relais de l’ISS répète les trames qui portent le chemin **ARISS**, et il les signe **RS0ISS*** (RS0ISS suivi d’une étoile). Une trame répétée redescend vers toutes les stations, la tienne aussi.' },
      question: { fr: 'Tu as envoyé une trame. Comment sais-tu que l’ISS l’a bien répétée ?' },
      choix: [{ fr: 'Mon poste affiche plus de puissance' }, { fr: 'L’ISS répond par un message vocal' }, { fr: 'Je reçois ma propre trame en retour, avec RS0ISS* dans le chemin' }], bon: 2,
      explication: { fr: 'Ta trame revient du satellite, signée RS0ISS* : c’est la preuve que le relais l’a reçue et répétée. SatMe l’écrit : « Ta trame est revenue du satellite ».' },
      pourquoi: [{ fr: 'La puissance affichée par ton poste ne dit rien de ce que l’ISS a reçu.' }, { fr: 'Le relais est automatique : il répète des paquets de données, il ne parle pas.' }, { fr: '' }] },
  ],
};

/** A text in language [l] (French when it has none). */
function mnT(x, l) { return x == null ? '' : typeof x === 'string' ? x : (x[l] || x.fr || ''); }
/** A word of the mission's own interface, {0}… replaced; {s} is the plural's « s » of the first number. */
function mnMot(k, l, ...a) { const m = (MN_MOTS[l] || MN_MOTS.fr)[k] || MN_MOTS.fr[k] || k; return a.reduce((s, x, i) => s.split('{' + i + '}').join(x), m).split('{s}').join(a[0] > 1 ? 's' : ''); }
/** A progress from nothing: first step, first line, nothing done. */
function mnNeuf() { return { v: MN_V, etape: 0, ligne: 0, max: 0, gestes: [], reponses: {}, badge: 0 }; }
/** The progress kept ([brut]: its JSON), made sound: anything unreadable, of another version or out of range starts again. */
function mnLit(brut) {
  let p = null;
  try { p = typeof brut === 'string' ? JSON.parse(brut) : brut; } catch (x) { p = null; }
  if (!p || typeof p !== 'object' || p.v !== MN_V) return mnNeuf();
  const n = MN.etapes.length, ent = (x, a, b) => Number.isInteger(x) && x >= a && x <= b;
  if (!ent(p.etape, 0, n - 1) || !ent(p.ligne, 0, 999) || !ent(p.max, 0, n - 1)) return mnNeuf();
  const r = mnNeuf();
  r.etape = p.etape; r.ligne = p.ligne; r.max = Math.max(p.max, p.etape);
  if (Array.isArray(p.gestes)) r.gestes = MN.gestes.filter(id => p.gestes.indexOf(id) >= 0);
  if (p.reponses && typeof p.reponses === 'object') MN.questions.forEach(q => { if (ent(p.reponses[q.id], 0, q.choix.length - 1)) r.reponses[q.id] = p.reponses[q.id]; });
  // A badge only with every question answered.
  r.badge = typeof p.badge === 'number' && p.badge > 0 && MN.questions.every(q => q.id in r.reponses) ? p.badge : 0;
  return r;
}
function mnEcrit(p) { return JSON.stringify(p); }
/** The lines of step [i] for this player: [o].demo (the demonstration) and [o].sobre (without the characters: no jokes). */
function mnLignes(i, o) {
  const e = MN.etapes[i]; if (!e) return [];
  return e.lignes.filter(l => !(l.seul === 'demo' && !(o && o.demo)) && !(l.seul === 'reel' && o && o.demo) && !(l.d && o && o.sobre));
}
/** The last step is the recap: its lines, then the questions, one at a time. */
function mnRecap(i) { return i === MN.etapes.length - 1; }
/** How many « moments » step [i] holds (its lines, and the questions for the recap). */
function mnLongueur(i, o) { return mnLignes(i, o).length + (mnRecap(i) ? MN.questions.length : 0); }
/** Where the player is: a line, or a question (with the answer given, if any); [fini] once the badge is won. */
function mnMoment(p, o) {
  const L = mnLignes(p.etape, o), n = mnLongueur(p.etape, o), k = Math.max(0, Math.min(p.ligne, n - 1));
  const m = { etape: p.etape, k: k, n: n, premier: p.etape === 0 && k === 0, fini: !!p.badge };
  if (k < L.length) { m.sorte = 'ligne'; m.ligne = L[k]; }
  else { const q = MN.questions[k - L.length]; m.sorte = 'question'; m.question = q; m.numero = k - L.length + 1; m.choix = q.id in p.reponses ? p.reponses[q.id] : null; }
  m.dernier = mnRecap(p.etape) && k === n - 1;
  return m;
}
/**
 * One moment further: the next line, the next step at the end of one, the next question once this one is answered
 * (never before); after the last question, the badge ([o].maintenant its date). True when something moved.
 */
function mnAvance(p, o) {
  const m = mnMoment(p, o);
  if (m.sorte === 'question' && m.choix == null) return false;
  if (m.k < m.n - 1) { p.ligne = m.k + 1; return true; }
  if (!mnRecap(p.etape)) { p.etape++; p.ligne = 0; p.max = Math.max(p.max, p.etape); return true; }
  if (p.badge) return false;
  p.badge = (o && o.maintenant) || 1;
  return true;
}
/** One moment back (the previous step's last line before a step's first). */
function mnRecule(p, o) {
  const m = mnMoment(p, o);
  if (m.k > 0) { p.ligne = m.k - 1; return true; }
  if (p.etape === 0) return false;
  p.etape--; p.ligne = Math.max(0, mnLongueur(p.etape, o) - 1);
  return true;
}
/** Straight to step [i], only one already reached. */
function mnVa(p, i) {
  if (!Number.isInteger(i) || i < 0 || i > p.max || i >= MN.etapes.length) return false;
  p.etape = i; p.ligne = 0;
  return true;
}
/** Gesture [id] done by the player. */
function mnGesteFait(p, id) { if (MN.gestes.indexOf(id) < 0 || p.gestes.indexOf(id) >= 0) return false; p.gestes.push(id); return true; }
/**
 * Answer [choix] to question [id]: the first answer is the one kept. What to show, right or wrong: the right choice,
 * why it is right, and why the one chosen was not.
 */
function mnRepond(p, id, choix) {
  const q = MN.questions.find(x => x.id === id);
  if (!q) return null;
  if (!(id in p.reponses)) { if (!Number.isInteger(choix) || choix < 0 || choix >= q.choix.length) return null; p.reponses[id] = choix; }
  const c = p.reponses[id];
  return { juste: c === q.bon, choix: c, bon: q.bon, explication: q.explication, pourquoi: c === q.bon ? null : q.pourquoi[c] };
}
/** The score: right answers, gestures done (counted in the demonstration only), stars, and whether the badge is won. */
function mnBilan(p, o) {
  const justes = MN.questions.filter(q => p.reponses[q.id] === q.bon).length, gestes = o && o.demo ? MN.gestes.length : 0, faits = o && o.demo ? p.gestes.length : 0;
  return { justes: justes, questions: MN.questions.length, gestes: gestes, gestesFaits: Math.min(faits, gestes), etoiles: justes + Math.min(faits, gestes), etoilesMax: MN.questions.length + gestes, fini: !!p.badge };
}
"""
}
