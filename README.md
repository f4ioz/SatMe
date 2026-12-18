# SatMe-PC

**Français** · [English below](#english)

SatMe-PC suit les satellites radioamateurs depuis votre ordinateur (Linux, Windows, Raspberry Pi) : passages, pointage, Doppler, carnet de trafic, décodage SSTV / SSDV / FT8 / APRS / télémesure / CW en réception, DATV QO-100. Il s'utilise dans le navigateur, sur ce PC ou sur votre réseau. Une application Android existe aussi : [Google Play](https://play.google.com/store/apps/details?id=fr.f4ioz.satcombo).

## Dernière version : 2026.12.11

- **Nouveau dans la 2026.12.11 : prise en main complète à distance** : un bouton dans Réglages › Accès à distance donne à une page connectée par mot de passe tout ce que fait la page du PC de la station (émission, automatismes, réglages), avec un bandeau rouge visible partout et les garde-fous conservés.
- **Explorateur audio** dans le Journal : la forme d'onde d'un enregistrement de passage, avec lecture, zoom et des repères (AOS/LOS, QSO, décodages FT4/FT8, APRS, SSTV, phonie, émissions).
- **CW** : palettes et pioche depuis la page (iambique A/B, poids, break-in), et la vitesse du manipulateur du poste envoyée seulement quand elle change.
- **Suivi** : un curseur pour se déplacer dans le transpondeur. **Rotor** : arrêt propre d'un rotor réseau (rotctld) et garde de butée. **Carnet** : noms LoTW d'AO-7 et de QMR-KWT-2. **Skeds** : recherche jusqu'à 90 jours, annulable.
- **Dans la 2026.12.10 : FT4/FT8 en émission automatique fiabilisé** : réponse au créneau suivant, 73 renvoyé si la station ne l'a pas reçu, CQ d'un nouveau pays ou locator appelé tout seul, pause visible avec « Reprendre l'auto ». La fiche QRZ.com du correspondant (photo, nom, QTH) s'affiche dans la fenêtre « QSO en cours ». SatMe-PC ne grossit plus en mémoire au fil des heures.
- **Dans la 2026.12.9 : l’APRS se lance d’un bouton** en haut de son onglet, avec l’état du décodeur à côté ; le bouton du mode direct est aussi dans les onglets FT8/FT4 et APRS.
- **Dans la 2026.12.8 : un mode « Direct (sans satellite) »** : pour trafiquer en terrestre avec le poste, en dépannage, sans suivre un satellite : CW avec son décodeur et le skimmer, FT4/FT8, et une trame APRS au clic.
- **Le poste suit le module** : lancer l'écoute FT4 met le poste sur la fréquence FT4 du satellite (RS-44 par exemple), en USB-D / LSB-D ; l'arrêter revient au transpondeur en USB / LSB. Pareil pour la CW. Une petite fenêtre de 2 s (durée réglable) dit ce qui a été fait.
- **Un seul module à la fois sur le poste** : démarrer la CW arrête l'écoute FT4/FT8, et inversement.
- **FT4** : les CQ s'affichent plus tôt, une station en plein contact n'est plus appelée, et en option SatMe-PC appelle tout seul le CQ d'un nouveau pays ou d'un nouveau locator. Plus de faux « m'appelle » après un passage.
- **CW** : plus de boîte de confirmation avant d'émettre, passage en émission presque immédiat, et la note du PC part quand le poste émet.
- **Suivi** : les passages du satellite choisi sur les 3 prochains jours.
- **Réglages** : le choix du poste, sa liaison CAT et son son sont réunis dans un seul bloc.
- **Bande LED Yeelight** en lumière d'ambiance de la station (désactivée d'origine).
- **Dans la 2026.12.7 : le FT4/FT8 décode au plus près du satellite** : quand le Doppler change vite, au milieu du passage, le poste est recalé plus finement et les sauts de fréquence sont retirés du son du décodeur. Mesuré sur un passage de RS-44 : 32 créneaux décodés sur 32 au plus fort du Doppler, contre 0 sur 28 avant.
- **Avant d'émettre vers un satellite**, SatMe-PC vérifie que le poste est bien sur la montée, et refuse en disant pourquoi s'il est ailleurs.
- **Dans la 2026.12.6 : Windows, le son d'émission part vers le poste** : SatMe-PC trouve tout seul la sortie de la carte du poste (plus de « Line unsupported »).
- **Suivi** : clique sur un passage à venir pour voir son tracé polaire et ses informations.
- **Poste** : un cadran pour régler la fréquence à la main, et sur l'IC-9700 le mode satellite et l'échange MAIN ⇄ SUB.
- **Dans la 2026.12.5 : une interface plus simple** : le menu de gauche est rangé en groupes, les Réglages ont une recherche et des sous-onglets, le son du poste se pilote à un seul endroit et une tuile « À l'écoute » lance les décodeurs.
- Aussi dans la 2026.12.5 : une liste de passages bien plus courte (6, 12 ou 24 h), le satellite au soleil ou en éclipse, et une fiche « prêt pour le passage ».
- **SSTV** : la SSTV de QO-100 d'un geste, et l'identifiant de fin d'image (FSK ID) affiché sous l'image.
- **SDR** : les satellites levés étiquetés sur la chute d'eau, et un bilan de réception après chaque passage.
- **Carnet** : saisie plus rapide au clavier et export Cabrillo.
- Dans la 2026.12.4 : **la CW en émission**, le bilan FT4 / FT8 après chaque passage et la reprise d'un QSO interrompu.

Le détail est dans la [page de la version](https://github.com/f4ioz/SatMe/releases/tag/satme-pc-2026.12.11).

### En images

<p>
<img src="docs/images/pc-direct-cw.webp" width="49%" alt="Onglet CW en mode « Direct (sans satellite) » : le bandeau du mode direct avec la fréquence du poste et les raccourcis">
<img src="docs/images/pc-ft4-frequence-auto.webp" width="49%" alt="FT4 sur RS-44 : la petite fenêtre qui annonce la fréquence FT4 du satellite et le passage en USB-D / LSB-D">
</p>
<p>
<img src="docs/images/pc-suivi-3-jours.webp" width="49%" alt="Suivi : les passages du satellite choisi sur les 3 prochains jours, rangés par jour">
<img src="docs/images/pc-led-yeelight.webp" width="49%" alt="Réglages › Interfaces : la bande LED Yeelight et ses effets">
</p>
<p>
<img src="docs/images/pc-reglages-poste-cat-son.webp" width="49%" alt="Réglages › Poste et rotor : le choix du poste, sa liaison CAT et son son dans un seul bloc">
<img src="docs/images/pc-ft4-qso.webp" width="49%" alt="Onglet FT4/FT8 : la fenêtre « QSO en cours » avec la frise des étapes et les pastilles Tx">
</p>
<p>
<img src="docs/images/pc-ft4-deja-contacte.webp" width="49%" alt="La question « déjà contacté sur ce passage — Appeler quand même ? »">
<img src="docs/images/pc-ft8-clair.webp" width="49%" alt="Onglet FT8/FT4 en thème clair">
</p>
<p>
<img src="docs/images/pc-carnet-lieux.webp" width="49%" alt="Carnet : la barre des lieux de la station, les filtres et la liste des contacts">
<img src="docs/images/pc-carnet-fun.webp" width="49%" alt="Carnet, vue Fun : jour record, plus longue série, heure favorite, stations les plus contactées">
</p>
<p>
<img src="docs/images/pc-aprs-defis.webp" width="49%" alt="APRS : la carte des stations et les défis du passage, avec « Qui sera là ? »">
<img src="docs/images/pc-aprs-telemesure.webp" width="49%" alt="APRS : la télémesure d'une station en graphiques et l'album d'aventures">
</p>
<p>
<img src="docs/images/pc-cw-onglet.webp" width="49%" alt="Onglet CW : le décodeur, les notes entendues et les mémoires d'émission">
<img src="docs/images/pc-eme-lune.webp" width="49%" alt="Onglet EME : le suivi de la Lune, ses fenêtres, la dégradation et le Doppler de l'écho">
</p>
<p>
<img src="docs/images/pc-planning-frise.webp" width="49%" alt="Onglet Planning : la frise des passages, une ligne par satellite avec les arcs d'élévation">
<img src="docs/images/pc-journal-liste.webp" width="49%" alt="Journal : la liste des passages enregistrés, avec une pastille par type de contenu">
</p>

Captures de la démonstration (`satme --demo`) : stations, indicatifs et images fictifs, rien d'émis.

## Télécharger

Les versions sont dans l'onglet **[Releases](https://github.com/f4ioz/SatMe/releases/latest)** :

- Linux / Raspberry Pi : `satme-pc.tar` (Java 17 ou plus) ;
- Windows : `satme-pc-windows.msi` (installeur) ou `satme-pc-windows.zip` (sans installer) ;
- `SHA256SUMS` pour vérifier le téléchargement, et le manuel en PDF.

Pour essayer sans matériel : `satme --demo`. Le guide complet est dans le programme (touche **F1**) et sur **[f4ioz.fr](https://f4ioz.fr)**.

## Licence et avertissement

SatMe est un logiciel libre, **GNU GPL version 2 ou ultérieure**. Le code source de chaque version publiée est dans ce dépôt, et joint à la version (`satme-pc-<version>-source.tar.gz`). Les composants tiers sont listés dans `THIRD-PARTY.md`, joint à chaque source. Aucune garantie.

SatMe peut piloter un émetteur : l'opérateur reste seul responsable de ses émissions et du respect de sa licence et de la réglementation radioamateur. Aucune émission ne part sans un geste de sa part.

## Signature du code et vie privée

Signature gratuite du code fournie par [SignPath.io](https://about.signpath.io), certificat de la [SignPath Foundation](https://signpath.org) (en cours de mise en place : les versions actuelles ne sont pas encore signées). Détail en anglais : [Code signing policy](#code-signing-policy).

SatMe-PC ne collecte aucune donnée personnelle et n'en envoie aucune à l'auteur. Voir [Privacy](#privacy).

## Contact

Olivier Gouyen, **F4IOZ** : [f4ioz.fr](https://f4ioz.fr) · [Issues](https://github.com/f4ioz/SatMe/issues) pour signaler un défaut.

---

## English

SatMe-PC tracks amateur radio satellites from your computer (Linux, Windows, Raspberry Pi): passes, pointing, Doppler, logbook, and receive-only decoding of SSTV / SSDV / FT8 / APRS / telemetry / CW, plus QO-100 DATV. It runs in your browser, on this PC or across your network. An Android app exists too: [Google Play](https://play.google.com/store/apps/details?id=fr.f4ioz.satcombo).

### Latest version: 2026.12.11

- **New in 2026.12.11: full remote control**: a button in Settings › Remote access gives a password-protected remote page everything the station PC's page can do (transmitting, automations, settings), with a red banner shown everywhere and the safety limits kept.
- **Audio explorer** in the Journal: the waveform of a pass recording, with playback, zoom and markers (AOS/LOS, QSOs, FT4/FT8 decodes, APRS, SSTV, voice, transmissions).
- **CW**: paddles and straight key from the page (iambic A/B, weight, break-in), and the rig keyer's speed sent only when it changes.
- **Track**: a slider to move through the transponder. **Rotator**: clean stop of a network rotator (rotctld) and an end-stop guard. **Log**: LoTW names for AO-7 and QMR-KWT-2. **Skeds**: searches up to 90 days, with cancel.
- **In 2026.12.10: more reliable automatic FT4/FT8 transmission**: answer in the next slot, 73 sent again when the station did not get it, a CQ from a new country or square called by itself, a visible pause with « Reprendre l'auto ». The partner's QRZ.com record (photo, name, town) shows in the « QSO en cours » window. SatMe-PC no longer grows in memory over the hours.
- **In 2026.12.9: APRS starts from one button** at the top of its tab, with the decoder's state beside it; the direct-mode button is also in the FT8/FT4 and APRS tabs.
- **In 2026.12.8: a "Direct (no satellite)" mode**: work terrestrial stations with the rig, as a fallback, without following a satellite: CW with its decoder and the skimmer, FT4/FT8, and one APRS frame per click.
- **The rig follows the module**: starting FT4 listening puts the rig on the satellite's FT4 frequency (RS-44 for instance), in USB-D / LSB-D; stopping it goes back to the transponder in USB / LSB. The same for CW. A small 2 s window (adjustable) says what was done.
- **One module at a time on the rig**: starting CW stops FT4/FT8 listening, and the other way round.
- **FT4**: CQs show up sooner, a station in the middle of a contact is no longer called, and as an option SatMe-PC calls the CQ of a new country or a new locator by itself. No more false "calling me" after a pass.
- **CW**: no confirmation box before sending, the rig keys almost at once, and the PC's side tone starts when the rig transmits.
- **Tracking**: the chosen satellite's passes for the next 3 days.
- **Settings**: the rig choice, its CAT link and its sound are now one block.
- **Yeelight LED strip** as the station's mood light (off by default).
- **In 2026.12.7: FT4/FT8 decodes at the closest point of a pass**: when the Doppler changes fast, mid-pass, the rig is retuned more finely and the frequency steps are taken out of the decoder's sound. Measured on an RS-44 pass: 32 slots decoded out of 32 at the fastest Doppler, against 0 out of 28 before.
- **Before transmitting to a satellite**, SatMe-PC checks that the rig really is on the uplink, and refuses with the reason when it is elsewhere.
- **In 2026.12.6: Windows, the transmit sound reaches the rig**: SatMe-PC finds the output of the rig's sound card by itself (no more "Line unsupported").
- **Tracking**: click an upcoming pass to see its polar plot and details.
- **Rig**: a dial to tune the frequency by hand, and on the IC-9700 satellite mode and the MAIN ⇄ SUB exchange.
- **In 2026.12.5: a simpler interface**: the left menu is grouped, Settings have a search box and sub-tabs, the rig sound is driven from one place, and a "Listening" tile starts the decoders.
- Also in 2026.12.5: a much shorter pass list (6, 12 or 24 h), sunlit or eclipsed satellite, and a "ready for the pass" checklist.
- **SSTV**: QO-100 SSTV in one click, and the end-of-image identifier (FSK ID) shown under the picture.
- **SDR**: satellites above the horizon labelled on the waterfall, and a reception summary after each pass.
- **Logbook**: faster keyboard entry and Cabrillo export.
- In 2026.12.4: **CW transmit**, the FT4 / FT8 summary after each pass, and one click to resume an interrupted QSO.

Details are on the [release page](https://github.com/f4ioz/SatMe/releases/tag/satme-pc-2026.12.11).

### In pictures

<p>
<img src="docs/images/pc-direct-cw.webp" width="49%" alt="CW tab in 'Direct (no satellite)' mode: the direct-mode banner with the rig's frequency and the shortcuts">
<img src="docs/images/pc-ft4-frequence-auto.webp" width="49%" alt="FT4 on RS-44: the small window announcing the satellite's FT4 frequency and the switch to USB-D / LSB-D">
</p>
<p>
<img src="docs/images/pc-suivi-3-jours.webp" width="49%" alt="Tracking: the chosen satellite's passes for the next 3 days, grouped by day">
<img src="docs/images/pc-led-yeelight.webp" width="49%" alt="Settings › Interfaces: the Yeelight LED strip and its effects">
</p>
<p>
<img src="docs/images/pc-reglages-poste-cat-son.webp" width="49%" alt="Settings › Rig and rotator: the rig choice, its CAT link and its sound in one block">
<img src="docs/images/pc-ft4-qso.webp" width="49%" alt="FT4/FT8 tab: the 'QSO in progress' window with the steps timeline and the Tx chips">
</p>
<p>
<img src="docs/images/pc-ft4-deja-contacte.webp" width="49%" alt="The question 'already worked on this pass: call anyway?'">
<img src="docs/images/pc-ft8-clair.webp" width="49%" alt="FT8/FT4 tab in the light theme">
</p>
<p>
<img src="docs/images/pc-carnet-lieux.webp" width="49%" alt="Log: the bar of the station's places, the filters and the contact list">
<img src="docs/images/pc-carnet-fun.webp" width="49%" alt="Log, Fun view: record day, longest run, favourite hour, most worked stations">
</p>
<p>
<img src="docs/images/pc-aprs-defis.webp" width="49%" alt="APRS: the map of stations and the pass challenges, with 'Who will be there?'">
<img src="docs/images/pc-aprs-telemesure.webp" width="49%" alt="APRS: a station's telemetry as graphs and the adventure album">
</p>
<p>
<img src="docs/images/pc-cw-onglet.webp" width="49%" alt="CW tab: the decoder, the notes heard and the transmit memories">
<img src="docs/images/pc-eme-lune.webp" width="49%" alt="EME tab: Moon tracking, its windows, the degradation and the echo's Doppler">
</p>
<p>
<img src="docs/images/pc-planning-frise.webp" width="49%" alt="Planning tab: the timeline of passes, one line per satellite with elevation arcs">
<img src="docs/images/pc-journal-liste.webp" width="49%" alt="Journal: the list of recorded passes, with a chip per kind of content">
</p>

Screenshots of the demonstration (`satme --demo`): made-up stations, callsigns and pictures, nothing transmitted.

### Download

Versions are under **[Releases](https://github.com/f4ioz/SatMe/releases/latest)**:

- Linux / Raspberry Pi: `satme-pc.tar` (Java 17 or later);
- Windows: `satme-pc-windows.msi` (installer) or `satme-pc-windows.zip` (no install);
- `SHA256SUMS` to check the download, and the PDF manual.

To try it without any hardware: `satme --demo`. The full guide is inside the program (key **F1**) and on **[f4ioz.fr](https://f4ioz.fr)**.

### Licence and disclaimer

SatMe is free software, **GNU GPL version 2 or later**. The source code of every published version is in this repository, and attached to the release (`satme-pc-<version>-source.tar.gz`). Third-party components are listed in `THIRD-PARTY.md`, included in each source archive. No warranty.

SatMe can drive a transmitter: the operator alone is responsible for what is transmitted and for complying with their licence and amateur radio regulations. Nothing is ever transmitted without the operator's own action.

### Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io), certificate by [SignPath Foundation](https://signpath.org). Signing is being set up: current releases are not signed yet.

- Committers and reviewers: [Olivier Gouyen (F4IOZ)](https://github.com/f4ioz)
- Approvers: [Olivier Gouyen (F4IOZ)](https://github.com/f4ioz)

Every signed file is built automatically by GitHub Actions from the source code in this repository, and each release is approved by hand before it is signed.

### Privacy

SatMe-PC collects no personal data and sends none to its author. It contacts outside services only to fetch public data (satellite orbits, satellite status and activities) and, when the user turns them on and enters their own account, services such as QRZ.com or LoTW, and the optional station page on the user's own site. Nothing else is sent to other networked systems unless the user asks for it.

### Contact

Olivier Gouyen, **F4IOZ**: [f4ioz.fr](https://f4ioz.fr) · [Issues](https://github.com/f4ioz/SatMe/issues) to report a bug.
