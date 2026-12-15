# VARA SAT dans SatMe-PC

*[English](VARA-SAT.en.md)*

> **Où c'est :** onglet **QO-100**, colonne de droite, carte « VARA SAT », et sa page plein écran (bouton « ⤢ Page VARA SAT ») : conversation, fichiers, Winlink. Module décoché d'origine : Réglages › Modules › « VARA SAT ».

VARA (José Alberto Nieto Ros, EA5HVK) est un modem logiciel pour Windows, fermé, shareware. **SatMe ne contient rien de VARA** : il lance le programme de l'opérateur sous Wine, lui donne le son du récepteur QO-100 et lit ce que le modem annonce sur son port TCP. Le protocole de VarAC par-dessus VARA n'est pas publié et ses conditions interdisent la rétro-ingénierie : SatMe ne le pilote pas et ne l'imite pas.

## Réception, installation, chat en lecture

- **Reconnaissance dans la cascade.** Un signal OFDM plat d'environ 1 kHz (28 porteuses) ou de 1,75 à 2,6 kHz (52 porteuses), émis en salves de 8 à 60 s séparées de silences de 4 à 20 s, est étiqueté « VARA (Winlink) ? ». Un clic sur l'étiquette règle le récepteur sur le signal (USB, réception seule) et ouvre la carte.
- **Assistant d'installation**, une étape à la fois : paquets (Wine 32 bits, winetricks, cabextract, pulseaudio-utils : une commande `sudo` affichée, à lancer soi-même), dossier Wine de SatMe (`vb6run`, `pdh_nt4`, `comdlg32ocx`, Windows 7), archive « VARA SAT … setup.zip » que vous avez téléchargée (cherchée dans Téléchargements, ou chemin saisi), installation. Contrôlé sur un préfixe jetable le 07/12/2026 avec la v4.4.5 : l'installateur dépose `C:\VARA SAT\VARASAT.exe`.
- **Son.** Deux cartes virtuelles PulseAudio/PipeWire, `satme_vara_rx` et `satme_vara_tx`. Le son du récepteur choisi (SDR, ou carte son du poste) est recopié par `pacat` vers `satme_vara_rx` ; le modem écoute son « monitor ». Le modem est configuré (`VARASAT.ini`) sur « PulseAudio Input / Output ».
- **Port de commande 8300, port de données 8301.** Le modem est ouvert en `LISTEN OFF` (il ne répond à aucun appel), puis `VERSION` et `MYCALL`. Le port de commande n'est jamais « sondé » : fermer cette connexion peut faire quitter VARA ; le démarrage réessaie la vraie connexion.
- **La carte** montre : canal (BUSY), S/N, débit, liaison, stations entendues (CQ, liaisons), et le texte reçu pendant une liaison (chat en lecture).
- Fenêtre « Free Trial Version Restriction » : si le bouton « Continue to Evaluate » est retrouvé dans le programme, SatMe le presse (xdotool, X11), comme TellusMe ; sinon l'opérateur le fait.

## Émission (lot 2, jamais essayée en vrai)

- **Une session s'ouvre par un clic de l'opérateur** : « Connecter à… » (indicatif), « CQ », « Balise » (une seule trame CQ, rien n'est programmé) ou « Accepter les appels » (`LISTEN ON` : VARA répond alors tout seul aux appels, jusqu'à la fin de la session ; sans ce clic, `LISTEN OFF`, aucun appel n'est jamais répondu).
- Pendant la session, et seulement alors, le modem commande lui-même son PTT (acquittements ARQ). Chaque `PTT ON` met en route la **chaîne d'émission QO-100 bande étroite du Pluto** déjà en place (le bloc « Émission Pluto », ses limites de gain, la charge fictive d'origine, la minuterie, LEILA, le journal des émissions) : le son du modem (`satme_vara_tx`) en est la source, rien d'autre. La fréquence de montée suit la descente réglée (Doppler et calage déjà gérés).
- **Règles de QO-100** : segment numérique large seulement (10 489,580 à 650 MHz ; le segment étroit de 500 Hz est refusé), 2,7 kHz au plus, jamais balise, urgence ni diffusion. **Niveau** : la garde de niveau du Pluto (le signal ne doit pas dépasser celui de la balise médiane) est mise en route pour la session ; le gain reste sous tous les plafonds de la chaîne.
- **Durée** : 15 min par défaut, prolongeable par un clic (« + 15 min »), 60 min au plus au total. **STOP** (gros bouton, Échap, bandeau TX) coupe le PTT, ferme la session et dit au modem `ABORT`, `CLEANTXBUFFER`, `DISCONNECT`, `LISTEN OFF`. Tout se referme aussi quand la liaison ARQ se termine (`DISCONNECTED`), quand la durée est écoulée, quand le modem se ferme ou ne donne plus signe de vie, quand la chaîne se coupe (garde de niveau, minuterie, LEILA), et pour un CQ ou une balise quelques secondes après la trame s'il n'y a pas de liaison.
- Un clic venu d'un autre appareil passe par les règles de l'émission à distance de SatMe-PC (« émission par le réseau autorisée », un seul pilote, confirmation).
- **Pas fait** : la montée par le poste (IC-9700 et transverter) ; une balise programmée ; une réponse automatique à un appel entrant ; VarAC.
- **Incertain** : `LISTEN ON` fait répondre VARA tout seul, SatMe ne peut pas lui faire demander l'avis de l'opérateur appel par appel ; le comportement exact de VARA SAT à la perte de liaison (`DISCONNECTED` seul ?) n'est pas vérifié ; le gain du Pluto et le niveau sur l'air restent à régler avec l'opérateur.

## Page VARA SAT plein écran (`/vara-sat`)

Bouton « ⤢ Page VARA SAT » de la carte : la page s'ouvre dans un nouvel onglet et tient dans l'écran.

- **Conversation en bulles** : les vôtres à droite (rouge), celles de la station reliée à gauche (vert), avec l'heure et l'indicatif ; les événements (session ouverte, liaison établie, fichier reçu…) au milieu, en gris.
- **Saisie et « Envoyer »** : le texte part par le **port de données** de VARA, ligne terminée par un retour chariot. Seulement dans une session que vous avez ouverte, une fois la liaison établie ; sinon le bouton est grisé et une phrase dit pourquoi (« aucune session ouverte… », « pas encore de liaison… »). La touche Entrée n'envoie rien : seul le clic envoie.
- **Jauges** : signal/bruit, débit (et niveau de vitesse du modem), état de la liaison, canal ou émission en cours.
- **Chute d'eau** : le spectre, de 0 à 3 kHz, du son que SatMe donne au modem (avec le modem simulé et sans son : une bande inventée, marquée « simulation »).
- **Stations entendues** (CQ, liaisons, sessions).
- **Gros STOP**, **compte à rebours** de la session et **+10 min** (dix minutes de plus que ce qui reste, jamais au-delà de 60 min depuis l'ouverture).
- Les gestes de session (Connecter à…, CQ, Accepter les appels) sont aussi sur la page, avec la même confirmation pour l'air que la carte.
- **Démonstration** (`--demo`) : le modem simulé a un correspondant simulé (indicatif de la série Q) qui salue, répond à chaque ligne, parle TM1 et renvoie une image ; la démonstration ne touche à aucune carte son du PC.
- **Garde** : les routes qui peuvent faire émettre (`api/vara/session/ouvre`, `…/prolonge`, `api/vara/texte`) ne sont appelées que depuis des gestionnaires de clic ; aucune minuterie, aucune touche ne les appelle (test `PageVaraSatTest`).

## Fichiers et images (format TM1, comme TellusMe)

- **Trombone** 📎 à côté de la saisie : choisir un fichier. Une image est d'abord réduite dans la page (480 px au plus, moins de 30 ko visés), puis SatMe la réécrit en **JPEG progressif**. Limite : **45 ko** par fichier sur cette liaison (la même que TellusMe). Avant l'envoi, la page affiche la taille et le **temps estimé** selon le débit mesuré par le modem ; le fichier ne part que par le bouton « Envoyer ce fichier », dans une session ouverte et une liaison établie.
- **À la réception** : une carte de fichier avec barre de progression ; une image apparaît **progressivement** (floue puis nette) pendant qu'elle arrive ; une fois finie et vérifiée (CRC-32), bouton « Télécharger ». Les fichiers reçus sont rangés dans le dossier de réglages de SatMe, sous-dossier `vara-sat/recus/` (par exemple `~/.satme/vara-sat/recus/`), sous un nom donné par SatMe (date, indicatif, nom nettoyé), jamais un chemin choisi par l'autre station.
- **Arrêter** : un envoi ou une réception en cours s'arrête par son bouton ; l'autre station est prévenue (`STOP`) tant que la session est ouverte.
- **Format TM1** (ouvert, décrit dans `docs/VARA.fr.md` de TellusMe, code repris de TellusMe) : le texte reste du texte (ligne terminée par CR) ; une ligne de contrôle commence par l'octet 01 et finit par CR :
  - `␁TM1 HELLO <programme> <version>` — « je parle TM1 » (SatMe dit `SatMe`, TellusMe `TellusMe`) ;
  - `␁TM1 FILE <id> <taille> <crc32> <IMG|BIN> <nom en base64url>` ;
  - `␁TM1 DATA <id> <position> <longueur>` suivi des octets bruts (blocs de 512) ;
  - `␁TM1 OK <id>` / `␁TM1 BAD <id>` — le verdict du destinataire ; `␁TM1 STOP <id>` — l'un des deux abandonne.
- **Une station qui n'est ni SatMe ni TellusMe** ne reçoit aucune trame TM1 sans l'avoir demandé : seule une ligne `HELLO` part, juste avant le premier fichier ; sans réponse `HELLO` en 60 s, le fichier n'est pas envoyé.

## Messagerie Winlink (client B2F, onglet « Winlink » de la page)

SatMe parle lui-même le protocole B2F de Winlink, par VARA SAT, vers une **passerelle RMS** que vous choisissez. Pas besoin de Pat ni de Winlink Express.

- **Ce que vous faites vous-même** : avoir un compte Winlink (créé avec Winlink Express ou Pat, ou sur winlink.org) ; taper **votre mot de passe** dans le champ prévu (type mot de passe) et « Enregistrer » ; choisir **la passerelle** (son indicatif) et **sa fréquence de descente QO-100** en kHz ; « Accorder le récepteur » règle le récepteur QO-100 dessus (réception seule).
- **Le mot de passe** est gardé dans les réglages locaux de SatMe (sur ce PC), jamais réaffiché, jamais écrit dans un journal, jamais renvoyé à une page (elle sait seulement s'il y en a un). Il ne quitte le PC que sous la forme de la **réponse au défi** de la passerelle (`;PQ:` → `;PR:`), comme le prévoit le protocole ; le journal de l'échange montre cette ligne en étoiles. « Oublier » l'efface. Les mots de passe Winlink créés avant le 31/01/2018 doivent être tapés en MAJUSCULES (remarque de Pat).
- **Boîte de réception, boîte d'envoi, envoyés** : « Écrire » (À : indicatifs ou adresses électroniques, Objet, Texte, une pièce jointe de 45 ko au plus) met le message dans la boîte d'envoi. Les messages sont des fichiers `.b2f` dans le dossier de réglages de SatMe, sous-dossier `vara-sat/winlink/` (`in`, `out`, `sent`).
- **« Connecter : relever et envoyer »** : un clic ouvre une **session d'émission** comme les autres (même garde : 15 min, +10 min, STOP, journal, règles QO-100, confirmation pour l'air) et appelle la passerelle (`CONNECT`). Une fois reliés : poignée de main (SID, `;FW:`, `;PR:`), envoi de la boîte d'envoi (propositions `FC EM`, 5 au plus par bloc, somme `F>`, message compressé LZHUF en blocs `STX`, `EOT` et somme), réception des messages de la passerelle, puis `FF`/`FQ` et `DISCONNECT` : la session se referme d'elle-même. **Aucune relève automatique, aucune connexion programmée.**
- Pendant une session Winlink, le texte et les fichiers TM1 ne sont pas possibles (la passerelle n'attend que du B2F).
- **Pas fait** : Winlink en pair à pair (P2P), les formulaires Winlink (HTML/XML), les catalogues (« inquiries ») et les rapports de position, les adresses auxiliaires (`;FW:` à plusieurs indicatifs), la reprise d'un message interrompu (SatMe accepte toujours depuis le début ; il sait envoyer depuis une position demandée, sans l'avoir essayé en vrai), la liste des passerelles téléchargée, l'en-tête `;PM:` (ignoré), les sujets hors ASCII codés RFC 2047.
- **Incertain** : jamais essayé contre une vraie passerelle ni sur l'air ; l'ordre des lignes de la poignée de main suit wl2k-go (`;FW:` avant le SID) ; le nom de logiciel annoncé (`[SatMe-pc-B2FHM$]`) n'est pas enregistré chez Winlink et une passerelle pourrait le refuser ; le comportement de VARA SAT pour une session Winlink (`WINLINK SESSION`, utilisé par Pat sur VARA HF) n'est pas envoyé.

## Limites

- **Hors session, aucune émission** : la sortie du modem va sur une carte virtuelle que personne ne lit ; son `PTT ON` est noté et refusé.
- VARA SAT n'a pas de spécification publique du signal : la reconnaissance est faite par la forme (largeur, salves, platitude). Le peigne de porteuses (37,5 Hz) est trop fin pour les cases d'analyse de 16 Hz. D'autres modems OFDM plats en salves peuvent donc être pris pour VARA : d'où le point d'interrogation.
- Rien n'a été essayé avec un vrai VARA SAT en liaison, ni aucune émission réelle : essais avec un faux modem et une fausse chaîne seulement ; la première émission est faite par l'opérateur.
- Le port, l'indicatif (Réglages › Station) et la source du son se règlent dans la carte.

## Sources

- Winlink (B2F) : « Winlink Data Flow and Data Packaging », Winlink Development Team, 2017 (winlink.org/sites/default/files/downloads/winlink_data_flow_and_data_packaging.pdf) — connexion sécurisée, propositions, mise en blocs, en-têtes ; page « FBB forward protocol » de F6FBB (www.f6fbb.org/protocole.html) — réponses FS, FF, FQ, format compressé ; le client Pat et sa bibliothèque wl2k-go (github.com/la5nta/pat, github.com/la5nta/wl2k-go, licence MIT), lus pour comprendre (ordre de la poignée de main, sel de la connexion sécurisée, vecteurs d'essai de LZHUF et de `;PR:`), **réécrits, pas copiés**. La page winlink.org/B2F n'a pas pu être lue (contrôle de navigateur).
- LZHUF : algorithme de Haruyasu Yoshizaki et Haruhiko Okumura (1988, domaine public), fenêtre de 2048 octets, correspondances de 3 à 60 octets, CRC-16 « XMODEM » devant la taille.


- « VARA Protocol Native TNC Commands », EA5HVK (révision du 10/10/2025, lié depuis rosmodem.wordpress.com) : ports, fin de ligne par retour chariot seul, commandes et messages (`CONNECTED`, `PTT ON`, `BUFFER`, `BUSY ON`, `PENDING`, `CQFRAME`, `SN`, `BITRATE`, `MYCALL`, `LISTEN`, `CONNECT`, `DISCONNECT`, `ABORT`, `CLEANTXBUFFER`) ; lu à travers `docs/VARA.fr.md` de TellusMe, pas revérifié ici.
- `ChangeLog.txt` livré avec VARA SAT v4.4.5 : `VERSION`, `CLEANTXBUFFER`, choix du canal son dans `VARASAT.ini`.
- Mesure sur un enregistrement réel de QO-100 (07/12/2026) : symbole utile de 26,67 ms, 37,5 Hz entre porteuses, environ 28 porteuses, 1 054 Hz à −10 dB, PAPR 6,6 dB, salves de 23 s et silences de 7 s.
- Recettes Wine de TellusMe (VARA HF) et du manuel de VarAC (composants Windows).
