# SatMe-PC

**Français** · [English below](#english)

SatMe-PC suit les satellites radioamateurs depuis votre ordinateur (Linux, Windows, Raspberry Pi) : passages, pointage, Doppler, carnet de trafic, décodage SSTV / SSDV / FT8 / APRS / télémesure / CW en réception, DATV QO-100. Il s'utilise dans le navigateur, sur ce PC ou sur votre réseau. Une application Android existe aussi : [Google Play](https://play.google.com/store/apps/details?id=fr.f4ioz.satcombo).

## Dernière version : 2026.12.2

- **Nouveau dans la 2026.12.2** : **Réglages › Poste et rotor** refaite, avec le schéma « Ta station en un coup d'œil » (vert, ambre, gris, rouge), des tuiles « Quel poste ? » et un seul endroit pour le **son du poste**, qui suit le poste choisi.
- **Mémoire par poste** : le port, la vitesse, la carte son et la liaison Icom de chaque poste sont retrouvés quand on change de poste. Une carte son prise par un autre logiciel est dite en clair, puis reprise toute seule.
- **TS-2000** : AO-7 en mode A sur 10 m, mode de la montée revérifié, refus du poste dits en clair.
- **FT4 / FT8 plus visuel** : pictogrammes, bande de séquence, carte qui se cadre seule, fenêtre « QSO en cours », pastilles Tx, thème clair ; une question avant de rappeler une station déjà contactée sur le même passage.
- **Journal** : un passage FT4/FT8 peut être envoyé vers votre site.
- Dans la 2026.12.1 : le **Sked** comme le Planning, un onglet **HamDRM** (réception seule), un **skimmer CW** qui garde mieux sa note.

Le détail est dans la [page de la version](https://github.com/f4ioz/SatMe/releases/tag/satme-pc-2026.12.2).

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

### Latest version: 2026.12.2

- **New in 2026.12.2**: **Settings › Rig and rotator** redone, with the "Your station at a glance" diagram (green, amber, grey, red), "Which rig?" tiles and one place for the **rig's sound**, which follows the chosen rig.
- **Memory per rig**: each rig's port, speed, sound card and Icom link come back when you change rig. A sound card used by another program is reported plainly, then taken back by itself.
- **TS-2000**: AO-7 mode A on 10 m, uplink mode checked again, the rig's refusals reported plainly.
- **FT4 / FT8 more visual**: icons, sequence strip, a map that frames itself, a "QSO in progress" window, Tx chips, light theme; a question before calling again a station already worked on the same pass.
- **Log**: an FT4/FT8 pass can be sent to your site.
- In 2026.12.1: **Sked** like the Planning, a **HamDRM** tab (receive only), a **CW skimmer** that holds its note better.

Details are on the [release page](https://github.com/f4ioz/SatMe/releases/tag/satme-pc-2026.12.2).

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
