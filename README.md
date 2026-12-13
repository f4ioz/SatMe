# SatMe-PC

**Français** · [English below](#english)

SatMe-PC suit les satellites radioamateurs depuis votre ordinateur (Linux, Windows, Raspberry Pi) : passages, pointage, Doppler, carnet de trafic, décodage SSTV / SSDV / FT8 / APRS / télémesure / CW en réception, DATV QO-100. Il s'utilise dans le navigateur, sur ce PC ou sur votre réseau. Une application Android existe aussi : [Google Play](https://play.google.com/store/apps/details?id=fr.f4ioz.satcombo).

## Dernière version : 2026.12.7

- **Nouveau dans la 2026.12.7 : le FT4/FT8 décode au plus près du satellite** : quand le Doppler change vite, au milieu du passage, le poste est recalé plus finement et les sauts de fréquence sont retirés du son du décodeur. Mesuré sur un passage de RS-44 : 32 créneaux décodés sur 32 au plus fort du Doppler, contre 0 sur 28 avant.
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

Le détail est dans la [page de la version](https://github.com/f4ioz/SatMe/releases/tag/satme-pc-2026.12.7).

### En images

<p>
<img src="docs/images/pc-reglages-materiel.webp" width="49%" alt="Réglages › Poste et rotor : le schéma de la station, les tuiles « Quel poste ? », le poste et son son">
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

SatMe est un logiciel libre, **GNU GPL version 2 ou ultérieure**. Le développement a lieu dans un dépôt privé ; chaque version publiée ici est accompagnée de son **code source complet** (`satme-pc-<version>-source.tar.gz`). Les composants tiers sont listés dans `THIRD-PARTY.md`, joint à chaque source. Aucune garantie.

SatMe peut piloter un émetteur : l'opérateur reste seul responsable de ses émissions et du respect de sa licence et de la réglementation radioamateur. Aucune émission ne part sans un geste de sa part.

## Contact

Olivier Gouyen, **F4IOZ** : [f4ioz.fr](https://f4ioz.fr) · [Issues](https://github.com/f4ioz/SatMe/issues) pour signaler un défaut.

---

## English

SatMe-PC tracks amateur radio satellites from your computer (Linux, Windows, Raspberry Pi): passes, pointing, Doppler, logbook, and receive-only decoding of SSTV / SSDV / FT8 / APRS / telemetry / CW, plus QO-100 DATV. It runs in your browser, on this PC or across your network. An Android app exists too: [Google Play](https://play.google.com/store/apps/details?id=fr.f4ioz.satcombo).

### Latest version: 2026.12.7

- **New in 2026.12.7: FT4/FT8 decodes at the closest point of a pass**: when the Doppler changes fast, mid-pass, the rig is retuned more finely and the frequency steps are taken out of the decoder's sound. Measured on an RS-44 pass: 32 slots decoded out of 32 at the fastest Doppler, against 0 out of 28 before.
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

Details are on the [release page](https://github.com/f4ioz/SatMe/releases/tag/satme-pc-2026.12.7).

### In pictures

<p>
<img src="docs/images/pc-reglages-materiel.webp" width="49%" alt="Settings › Rig and rotator: the station diagram, the 'Which rig?' tiles, the rig and its sound">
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

SatMe is free software, **GNU GPL version 2 or later**. Development takes place in a private repository; every version published here comes with its **complete corresponding source code** (`satme-pc-<version>-source.tar.gz`). Third-party components are listed in `THIRD-PARTY.md`, included in each source archive. No warranty.

SatMe can drive a transmitter: the operator alone is responsible for what is transmitted and for complying with their licence and amateur radio regulations. Nothing is ever transmitted without the operator's own action.

### Contact

Olivier Gouyen, **F4IOZ**: [f4ioz.fr](https://f4ioz.fr) · [Issues](https://github.com/f4ioz/SatMe/issues) to report a bug.
