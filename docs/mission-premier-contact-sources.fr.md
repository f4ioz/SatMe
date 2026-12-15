# Mission « Premier contact par l'ISS » : les faits et leurs sources

La mission d'initiation de SatMe-PC (module « Mission d'initiation », désactivé par défaut ; texte dans
`moteur/src/main/java/fr/f4ioz/satcombo/demo/MissionContenuJs.kt`) ne dit que des faits vérifiés. Chaque fait
technique est listé ici avec sa source. **Règle** : on ne change un chiffre, une fréquence ou un indicatif dans la
mission qu'en mettant ce fichier à jour (un test, `MissionJsTest`, vérifie que chaque nombre du texte figure ici).

Sources consultées le 21 novembre 2026. Les pages d'ARISS (état, contact, tables Doppler), ariss.net et le guide K9JKM ont été relus directement ; les citations NASA, AMSAT et AMSAT-UK viennent d'une lecture automatique de la page (à recouper d'un clic en cas de doute).

## À relire en premier : l'état réel de l'APRS de l'ISS change

La page d'état d'ARISS (« Status as of November 4, 2026 ») indique, pour le poste du module Zvezda (RS0ISS) :
« we're still in the process of troubleshooting and testing this radio. APRS is currently active on 437.825 MHz ».
Le poste de Columbus (NA1SS) est, lui, en répéteur vocal (145,990 MHz montée, 437,800 MHz descente).
Autrement dit, **à cette date, l'APRS de l'ISS n'est pas annoncé sur 145,825 MHz mais sur 437,825 MHz**.

La mission enseigne donc 145,825 MHz comme la fréquence *habituelle* (c'est la fréquence « VHF Packet » publiée par
ARISS, et celle de la table des émetteurs de SatMe), dit qu'ARISS utilise aussi 437,825 MHz, et renvoie à la page
d'état d'ARISS avant un vrai passage. Si cette nuance ne convient pas, c'est l'étape 3 (« Le relais de l'ISS »)
qu'il faut retoucher.

## Les faits

| # | Ce que dit la mission | Source |
|---|---|---|
| 1 | L'ISS tourne à environ 400 km d'altitude. | NASA, *International Space Station* (reference) : « ISS orbits at an altitude of between 370–460 km ». https://www.nasa.gov/reference/international-space-station/ |
| 2 | Un tour de Terre en à peu près 90 minutes. | NASA, *Space Station Facts and Figures* : « orbiting Earth about every 90 minutes » ; « In 24 hours, the space station makes 16 orbits of Earth ». https://www.nasa.gov/international-space-station/space-station-facts-and-figures/ |
| 3 | Elle va à environ 28 000 km/h. | Même page NASA : « traveling at a speed of five miles per second » (5 mi/s ≈ 8 km/s ≈ 29 000 km/h). Recoupement par le calcul : orbite circulaire à 400 km, v = √(GM/r) ≈ 7,67 km/s ≈ 27 600 km/h. « Environ 28 000 km/h » est entre les deux. |
| 4 | Un passage : le temps où le satellite est au-dessus de l'horizon ; AOS (Acquisition Of Signal) au début, LOS (Loss Of Signal) à la fin ; l'élévation maximale est le point le plus haut. | Définitions d'usage (article « Orbital pass » de Wikipédia, d'après le résumé d'une recherche et non relu mot à mot : le début d'un passage est l'« acquisition of signal (AOS) », sa fin le « loss of signal (LOS) ») ; ce sont aussi les mots de SatMe (onglet Suivi : « AOS … · El max … · LOS … »). |
| 5 | Un passage de l'ISS dure une dizaine de minutes au mieux. | Calcul géométrique : à 400 km, l'arc vu d'un point au sol est 2·arccos(R/(R+h)) ≈ 39,8° ; sur une orbite de 92 à 93 min, cela fait 10 min environ pour un passage au zénith. Recoupé par les passages de l'ISS calculés par SatMe dans la démonstration (durées de 10 min 23 s à 10 min 48 s pour les plus hauts). |
| 6 | Plus l'ISS est haute dans le ciel, plus elle est proche. | Géométrie : la distance vaut environ 2 300 km à l'horizon et 400 km au zénith. |
| 7 | Effet Doppler : reçue plus haut en fréquence quand elle s'approche, plus bas quand elle s'éloigne, à la fréquence d'origine au plus près. | Physique de l'effet Doppler : Δf = f · v_radiale / c ; la vitesse radiale s'annule au point le plus proche. |
| 8 | Le décalage vaut la fréquence multipliée par la vitesse d'approche, divisée par la vitesse de la lumière. | Même formule (valable pour v ≪ c) ; c = 299 792 458 m/s (définition du mètre, BIPM). |
| 9 | Sur 145,825 MHz : environ 3,5 kHz au plus. | Calcul : vitesse radiale maximale à l'horizon ≈ v·R/(R+h) ≈ 7,67 × 6371/6771 ≈ 7,2 km/s ; 145,825 MHz × 7,2 / 299 792 ≈ 3,5 kHz. Recoupé par ARISS (ligne suivante, à l'échelle des fréquences). |
| 10 | Vers 437 MHz : environ 10 kHz (trois fois plus). | ARISS, *Doppler Correction Tables* : « The Doppler shift at 437.550 MHz is approximately +/- 10kHz ». https://www.ariss.org/doppler-correction-tables.html — 437/145,8 ≈ 3. |
| 11 | ARISS = Amateur Radio on the International Space Station ; il y a des postes radioamateurs à bord. | ARISS, *Current Status of ISS Stations* : « There are two ham radio and one Ham TV stations aboard the International Space Station ». https://www.ariss.org/current-status-of-iss-stations.html |
| 12 | Un digipeater reçoit un paquet et le réémet sur la même fréquence. | AMSAT-UK, *The Satellite Glossary of Terms* : « digipeater – A store-and-forward digital repeater which will receive and transmit a data packet on the same frequency ». https://amsat-uk.org/faq/the-satellite-glossary-of-terms/ — ARISS, *Contact the ISS* : « There is one radio on the ISS that operates as a packet digipeater ». |
| 13 | Le relais est entendu à plus de 1 000 km. | Géométrie : à 400 km d'altitude, l'ISS est visible dans un rayon d'environ 2 200 km au sol ; deux stations sous la même empreinte peuvent être bien plus loin l'une de l'autre que 1 000 km. |
| 14 | APRS : position, court message, statut ; en FM, à 1 200 bits par seconde. | AMSAT, *Amateur Radio on the ISS* : « Mode V APRS (Worldwide APRS Digipeater) … 145.825 MHz FM 1200 BPS Packet ». https://www.amsat.org/amateur-radio-on-the-iss/ — J. Maenpaa K9JKM, *Getting on the air with ARISS packet* (AMSAT Symposium 2012, lié depuis la page ARISS) : « 1200 baud AX.25 AFSK ». |
| 15 | Fréquence habituelle : 145,825 MHz, à la montée comme à la descente. | ARISS, *Contact the ISS* : « VHF Packet Uplink and Downlink: 145.825 (Worldwide) ». https://www.ariss.org/contact-the-iss.html |
| 16 | ARISS utilise aussi 437,825 MHz ; lire la page d'état avant un vrai passage. | ARISS, *Contact the ISS* : « UHF Packet Uplink and Downlink: 437.825 » ; page d'état du 4 novembre 2026 : « APRS is currently active on 437.825 MHz ». |
| 17 | La trame porte le chemin ARISS : le nom auquel le relais répond. | ARISS, *Contact the ISS* : « It will respond to the alias "ARISS" » ; K9JKM : « UNPROTO CQ VIA ARISS ». |
| 18 | Une trame répétée est signée RS0ISS suivi d'une étoile. | http://www.ariss.net/ (journal en direct, relevé le 21/11/2026) : « K9JKM]CQ,RS0ISS*,qAR,K2ERK:… » ; K9JKM : « The asterisk shows the last station to digipeat my packet ». |
| 19 | RS0ISS est l'indicatif du poste du module russe. | ARISS, *Current Status* : « Kenwood D710GA in the Zvezda Service Module - Call sign RS0ISS » ; *Contact the ISS* : « Russian: RS0ISS ». |
| 20 | La balise du relais : « ARISS-International Space Station » (exemple de trame du dessin de l'étape 4). | ariss.net, même relevé : « RS0ISS]…:'v&l SI]ARISS-International Space Station= ». |
| 21 | « Voir sa trame revenir » : la trame répétée redescend vers toutes les stations, la sienne aussi ; c'est la preuve que l'ISS l'a reçue. | K9JKM : « is all you need for your packet to get into space and be digipeated back to earth » ; « your packets will in fact still be digipeated – and, that you will see on your screen ». |
| 22 | Pas revenue : le relais est partagé par beaucoup de stations ; messages courts. | K9JKM : « You will likely have better luck getting through and being digipeated if you transmit short messages ». Le relais émet et reçoit sur la même fréquence, pour toutes les stations sous son empreinte. |
| 23 | L'heure du carnet est en UTC. | Usage radioamateur ; c'est la colonne « Date (UTC) » du Carnet de SatMe. |

## Ce qui vient de SatMe lui-même (vérifié dans le code, pas sur le web)

- Les trois repères AOS / El max / LOS de l'onglet Suivi ; la tuile « Fréquences (Doppler) » qui recalcule RX et TX
  et recale le poste connecté.
- La légende de la carte APRS (direct, digipeater, satellite, Internet), le filtre « Via satellite », le panneau
  « Trames ».
- « Contact par satellite » : l'aperçu `INDICATIF>APZSME,ARISS:…`, le message « Ta trame est revenue du
  satellite » (`AprsEmissionJs`), l'échange « fait » quand les messages sont passés dans les deux sens et le bouton
  « Noter au carnet » (`AssistantQso`, `aprsAssistantNote` : date, indicatif, locator, satellite, mode APRS).
- En démonstration, rien de réel n'est ouvert (`ModeDemo`) et le bouton « Émettre cette trame » reste grisé faute de
  voie d'émission (vérifié à l'écran) ; les stations et leurs indicatifs sont inventés (`AprsDemo`).

Les exemples des dessins (« 14:32 UTC », « QG7ISS », « QE4ABC », « QI1XYZ », « QF4DMO », le message « 73 via
l'ISS ») sont des stations inventées de la démonstration, marquées « Exemple (stations inventées) ».

## Ce qui a été écarté, faute de vérification

- « Écouter est libre, émettre demande une licence » : vrai dans l'esprit, mais c'est du droit national ; aucune
  source citée ici, donc pas dans la mission.
- L'inclinaison de l'orbite (51,6°) et « l'ISS survole 90 % de la Terre habitée » : sourcé (NASA) mais inutile à
  la mission.
- « Sur 2 m en FM, pas besoin de corriger le Doppler » : conseil courant mais non sourcé de façon sûre ; la mission
  dit seulement que SatMe calcule le décalage.
- Le rythme « une trame toutes les 20 à 30 s » : c'est une garde de SatMe, pas une règle publiée ; non repris.
- La puissance des postes de bord, le nom du créateur d'APRS, l'empreinte « un continent » : non repris.
- Le poste qui tient le relais (Columbus/NA1SS ou Zvezda/RS0ISS) : les deux pages d'ARISS ne disent pas la même
  chose ; la mission dit seulement « un de ces postes ».
