# Installer SatMe-PC sous Windows

*[English version](installer-satme-pc-windows.md) · Sous Linux : [Installer SatMe-PC](installer-satme-pc.fr.md) · Ce que fait SatMe-PC : [SatMe-PC](station-pc.fr.md)*

Tout en un : Java, SatMe-PC, ffmpeg (vidéos, GIF, DATV) et rtl_tcp (clé RTL-SDR) dans un seul installateur. Windows 10 ou 11, 64 bits. Rien d'autre à installer.

## 1. Télécharger et installer

Sur la [page des téléchargements](https://github.com/f4ioz/SatMe/releases/latest) :

- **`satme-pc-windows.msi`** : l'installateur. Double-cliquer dessus. Il s'installe pour votre compte seulement, sans droits d'administrateur, avec un raccourci dans le menu Démarrer (dossier *SatMe*) et, si vous le voulez, sur le bureau.
- ou **`satme-pc-windows.zip`** : la même chose sans installation. Le décompresser où vous voulez, puis lancer `SatMe-PC\SatMe-PC.exe`. C'est le **mode portable** (une clé USB) : un dossier `donnees` à côté de `SatMe-PC.exe` garde alors tous les réglages et fichiers.

**Windows peut avertir** (« Windows a protégé votre ordinateur ») : SatMe-PC n'est pas signé par un certificat payant. Cliquer sur **Informations complémentaires**, puis **Exécuter quand même**. Pour vérifier le fichier, comparer son empreinte avec `SHA256SUMS` :

```
certutil -hashfile satme-pc-windows.msi SHA256
```

## 2. Le lancer

Lancer **SatMe-PC** depuis le menu Démarrer. La page s'ouvre dans le navigateur (**http://localhost:8090/**) ; le premier lancement télécharge les éléments orbitaux (depuis `gp.f4ioz.fr`), quelques secondes.

SatMe-PC n'a pas de fenêtre à lui : il tourne en arrière-plan, avec **son icône près de l'horloge** (dans la flèche ^ si elle n'est pas visible). Un clic dessus rouvre la page ; un clic droit propose aussi le dossier des réglages et **Quitter SatMe-PC**. Le relancer alors qu'il tourne déjà ouvre simplement sa page.

Réglages, carnet, journal et enregistrements sont dans `%APPDATA%\SatMe` (ce que SatMe-PC écrit en marchant aussi : `satme-pc.log`) — **jamais dans le dossier du programme**, que l'installateur remplace à chaque mise à jour. Un dossier `donnees` trouvé dans le dossier du programme (le mode portable du ZIP) est copié au démarrage dans `%APPDATA%\SatMe` (ou `%APPDATA%\SatMe-portable-<date>` si celui-ci sert déjà), vérifié, puis utilisé ; l'original est gardé et une fenêtre dit où sont vos données. *Réglages › Démarrage* refuse un dossier des données placé dans celui du programme.

## 3. Ce que demande chaque fonction

| Pour | À faire |
|---|---|
| **Poste (CAT) ou rotor** | brancher l'interface : elle apparaît comme un port `COM…` dans l'onglet Station. Il faut parfois le pilote de son fabricant (FTDI, CP210x, CH340) ; Windows le trouve souvent tout seul. Pour un **IC-9700** (son pont CP2102N) sans pilote qui marche, *Réglages › Poste et rotor* le dit sous le choix du port et **Installer le pilote** installe le pilote officiel de Silicon Labs en un clic (Windows demande l'autorisation ; rien n'est installé sans le clic). |
| **Clé RTL-SDR** (SDR, radiosondes, METEOR, panorama QO-100) | une fois : installer le pilote **WinUSB** avec [Zadig](https://zadig.akeo.ie/) — brancher la clé, *Options → List All Devices*, choisir *Bulk-In, Interface (Interface 0)* (ou *RTL2838UHIDIR*), *WinUSB*, **Replace Driver**. |
| **Carte son** (le son du poste, SSTV, APRS, FT8) | rien : elle apparaît dans l'onglet Son. |
| **Premier lancement** (le son) | SatMe propose **Configurer le son…** (aussi dans *Réglages › Poste et rotor › Son du poste*) : cinq étapes pour vérifier la carte, l'écoute, les menus du poste et le niveau d'émission. |
| **Émettre en FT8/FT4 ou au micro** (IC-9700) | dans *Réglages › Poste et rotor › Son du poste*, cocher **Même carte pour les deux** (ou choisir la **Sortie** « IC-9700 (USB Audio CODEC) ») : c'est la carte du poste, les autres sont nommées « Carte du PC : … » (un « Haut-parleurs (Realtek…) » est celle du PC). Sur le poste, *MENU › SET › Connectors* : *MOD Input › DATA MOD* = **USB** (*DATA OFF MOD* = USB pour le micro) et **USB MOD Level** vers **50 %**. Dans Windows (*Paramètres › Son*), la sortie USB Audio CODEC non muette, volume vers 50–80 %. **Le poste passe en émission mais ne module pas** (ALC et Po à zéro) : presque toujours un niveau à 0 ou trop bas — *USB MOD Level*, le volume Windows, ou le niveau de *Réglages son* de la carte Émission FT8/FT4. Régler avec **Tune** : monter jusqu'à ce que l'ALC bouge à peine, puis redescendre un peu. |
| **Lecture IA des numéros SSTV** (facultatif) | SatMe-PC lit déjà seul les numéros des images SSTV (motifs, apprentissage, horaire). Pour qu'une image qu'il ne sait pas lire soit lue par une IA locale, installer [Ollama pour Windows](https://ollama.com/download), puis, dans une invite de commandes : `ollama pull qwen2.5vl:7b` (environ 6 Go, un PC récent de préférence). SatMe-PC le trouve seul sur `http://localhost:11434` ; le voyant est dans *Réglages*. Rien n'est envoyé sur Internet, et sans Ollama tout le reste fonctionne. Cette lecture n'a été essayée que sous Linux. |
| **Images HamDRM** (onglet HamDRM, facultatif) | l'aperçu des images JPEG 2000 passe par `opj_decompress.exe` d'OpenJPEG, s'il est dans le `PATH` ; sans lui, le fichier `.jp2` reçu est gardé et téléchargeable. Réception seule. Cette voie n'a été essayée qu'avec un remplaçant sous Linux. |
| **Skimmer CW sur carte graphique** (facultatif) | une carte NVIDIA avec son pilote (`nvcuda.dll`) et Java 22 ou plus récent ; sinon le réseau tourne sur le processeur (réglage « IA » de l'onglet CW). |
| **DATV avec un MiniTiouner** | LongMynd ne tourne que sous Linux : le MiniTiouner se branche sur un [SatMe-Node](installer-satme-node.fr.md) (un Raspberry Pi près de l'antenne), que SatMe-PC pilote par le réseau. VLC (facultatif) ouvre le flux dans sa propre fenêtre. |
| **Le téléphone rejoint par QR code**, ou la page ouverte aux autres machines | à la première fois, Windows demande si Java peut communiquer sur le réseau : accepter pour les **réseaux privés**. |

Rien ne s'ouvre tout seul : un port série ne s'ouvre que choisi et « Connecter » cliqué, RTS/DTR restent bas, et aucun ordre d'émission n'est jamais envoyé. Commencer avec le poste et le rotor simulés.

## 4. Options

Le raccourci lance `SatMe-PC.exe` sans option. Pour en ajouter (par exemple ouvrir la page aux autres machines du réseau), faire un raccourci vers `SatMe-PC.exe` avec, à la fin de la cible :

| Option | Effet |
|---|---|
| `--port 8090` | le port de la page |
| `--reseau` | la page ouverte aux autres machines du réseau ; sans elle, ce PC seulement |
| `--dossier DIR` | où sont gardés réglages, carnet, journal et enregistrements |

## 5. Mettre à jour, désinstaller

- **Mettre à jour** : quitter SatMe-PC (icône près de l'horloge → Quitter), puis installer le nouveau `.msi` : il remplace l'ancien, et ne retire que ses propres fichiers. Vos données restent dans `%APPDATA%\SatMe`. **Depuis la 2026.10.33 ou une plus ancienne** : copiez d'abord ailleurs un dossier `donnees` posé dans le dossier du programme — l'ancien installateur le vide encore une dernière fois en se retirant.
- **Désinstaller** : *Paramètres → Applications → SatMe-PC → Désinstaller*. Supprimer aussi `%APPDATA%\SatMe` pour effacer vos données.
