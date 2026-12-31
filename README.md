# SatMe-PC

**Français** · [English below](#english)

SatMe-PC suit les satellites radioamateurs depuis votre ordinateur (Linux, Windows, Raspberry Pi) : passages, pointage, Doppler, carnet de trafic, décodage SSTV / SSDV / FT8 / APRS / télémesure / CW en réception, DATV QO-100. Il s'utilise dans le navigateur, sur ce PC ou sur votre réseau. Une application Android existe aussi : [Google Play](https://play.google.com/store/apps/details?id=fr.f4ioz.satcombo).

## Dernière version

La dernière version se télécharge sur la [page des versions](https://github.com/f4ioz/SatMe/releases/latest). Ce qui change d'une version à l'autre s'affiche dans SatMe-PC (« Quoi de neuf »).

En bref, SatMe-PC fait :

- **Suivi** : passages, pointage du rotor, Doppler du poste par CAT (IC-9700, IC-705, FT-817/818, TS-2000…).
- **Décodage en réception** : SSTV, SSDV, FT4/FT8, APRS, télémesure, CW, et la DATV de QO-100.
- **Trafic** : FT4/FT8, CW et SSTV en émission, toujours lancés par l'opérateur, avec leurs garde-fous.
- **Carnet** : export ADIF et Cabrillo, LoTW, eQSL, Wavelog.
- **Journal** : l'enregistrement de chaque passage, à réécouter, et des vidéos à partager.
- **À distance** : tout dans le navigateur, sur le PC de la station ou sur votre réseau.

### En images

<p>
<img src="docs/images/pc-sstv-onglet.webp" width="49%" alt="Onglet SSTV : plusieurs images reçues en même temps à gauche, l’image à émettre à droite">
<img src="docs/images/pc-sstv-galerie.webp" width="49%" alt="Galerie SSTV">
</p>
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

Les versions actuelles ne sont pas encore signées : Windows peut afficher un avertissement à l’installation. `SHA256SUMS` permet de vérifier le téléchargement. Détail en anglais : [Code signing policy](#code-signing-policy).

SatMe-PC ne collecte aucune donnée personnelle et n'en envoie aucune à l'auteur. Voir [Privacy](#privacy).

## Contact

Olivier Gouyen, **F4IOZ** : [f4ioz.fr](https://f4ioz.fr) · [Issues](https://github.com/f4ioz/SatMe/issues) pour signaler un défaut.

---

## English

SatMe-PC tracks amateur radio satellites from your computer (Linux, Windows, Raspberry Pi): passes, pointing, Doppler, logbook, and receive-only decoding of SSTV / SSDV / FT8 / APRS / telemetry / CW, plus QO-100 DATV. It runs in your browser, on this PC or across your network. An Android app exists too: [Google Play](https://play.google.com/store/apps/details?id=fr.f4ioz.satcombo).

### Latest version

Download the latest version from the [releases page](https://github.com/f4ioz/SatMe/releases/latest). What changes from one version to the next is shown inside SatMe-PC (« Quoi de neuf »).

In short, SatMe-PC does:

- **Tracking**: passes, rotator pointing, rig Doppler over CAT (IC-9700, IC-705, FT-817/818, TS-2000…).
- **Receive decoding**: SSTV, SSDV, FT4/FT8, APRS, telemetry, CW, and QO-100 DATV.
- **Operating**: FT4/FT8, CW and SSTV transmit, always started by the operator, with their safety limits.
- **Logbook**: ADIF and Cabrillo export, LoTW, eQSL, Wavelog.
- **Journal**: every pass recorded, to listen again, and videos to share.
- **Remote**: everything in the browser, on the station PC or across your network.

### In pictures

<p>
<img src="docs/images/pc-sstv-onglet.webp" width="49%" alt="SSTV tab: several pictures received at once on the left, the picture to send on the right">
<img src="docs/images/pc-sstv-galerie.webp" width="49%" alt="SSTV gallery">
</p>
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

Current releases are not signed yet: Windows may show a warning when installing. Check the download with `SHA256SUMS`.

- Committers and reviewers: [Olivier Gouyen (F4IOZ)](https://github.com/f4ioz)
- Approvers: [Olivier Gouyen (F4IOZ)](https://github.com/f4ioz)

Every released file is built automatically by GitHub Actions from the source code in this repository, and each release is approved by hand.

### Privacy

SatMe-PC collects no personal data and sends none to its author. It contacts outside services only to fetch public data (satellite orbits, satellite status and activities) and, when the user turns them on and enters their own account, services such as QRZ.com or LoTW, and the optional station page on the user's own site. Nothing else is sent to other networked systems unless the user asks for it.

### Contact

Olivier Gouyen, **F4IOZ**: [f4ioz.fr](https://f4ioz.fr) · [Issues](https://github.com/f4ioz/SatMe/issues) to report a bug.
