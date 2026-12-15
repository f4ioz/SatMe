# VARA SAT in SatMe-PC

*[Français](VARA-SAT.fr.md)*

> **Where:** the **QO-100** tab, right-hand column, « VARA SAT » card, and its full-screen page (« ⤢ Page VARA SAT » button): conversation, files, Winlink. A module, off by default: Settings › Modules › « VARA SAT ».

VARA (José Alberto Nieto Ros, EA5HVK) is a closed, shareware Windows modem. **SatMe contains nothing of VARA**: it runs the operator's program under Wine, gives it the QO-100 receiver's sound and reads what the modem says on its TCP port. VarAC's protocol above VARA is not published and its terms forbid reverse engineering: SatMe neither drives nor imitates it.

## Reception, installation, chat in reading

- **Recognition in the waterfall.** A flat OFDM signal of about 1 kHz (28 carriers) or 1.75 to 2.6 kHz (52 carriers), sent in bursts of 8 to 60 s with silences of 4 to 20 s, is labelled « VARA (Winlink) ? ». Clicking the label tunes the receiver to it (USB, listening only) and opens the card.
- **Installation assistant**, one step at a time: packages (32-bit Wine, winetricks, cabextract, pulseaudio-utils: a `sudo` command is shown, you run it yourself), SatMe's own Wine folder (`vb6run`, `pdh_nt4`, `comdlg32ocx`, Windows 7), the « VARA SAT … setup.zip » archive you downloaded (looked for in Downloads, or a typed path), installation. Checked on a throw-away prefix on 2026-12-07 with v4.4.5: the installer puts `C:\VARA SAT\VARASAT.exe`.
- **Sound.** Two virtual PulseAudio/PipeWire cards, `satme_vara_rx` and `satme_vara_tx`. The chosen receiver's sound (SDR, or the rig's sound card) is copied by `pacat` to `satme_vara_rx`; the modem listens to its monitor. The modem is set (`VARASAT.ini`) to « PulseAudio Input / Output ».
- **Command port 8300, data port 8301.** The modem is opened in `LISTEN OFF` (it answers no call), then `VERSION` and `MYCALL`. The command port is never probed: closing that connection may make VARA quit; start-up retries the real connection.
- **The card** shows: channel (BUSY), S/N, speed, link, stations heard (CQ, links), and the text received during a link (chat, reading only).
- « Free Trial Version Restriction » window: when the « Continue to Evaluate » button is found in the program, SatMe presses it (xdotool, X11), as TellusMe does; otherwise the operator does.

## Emission (lot 2, never tried for real)

- **A session is opened by the operator's click**: « Connecter à… » (callsign), « CQ », « Balise » (one CQ frame, nothing scheduled) or « Accepter les appels » (`LISTEN ON`: VARA then answers calls by itself until the session ends; without this click, `LISTEN OFF`, no call is ever answered).
- During the session, and only then, the modem drives its own PTT (ARQ acknowledgements). Each `PTT ON` starts the **Pluto's QO-100 narrow-band transmit chain** already in SatMe-PC (the « Émission Pluto » block: gain limits, dummy load by default, time-out, LEILA, the emission journal): the modem's sound (`satme_vara_tx`) is its only source. The uplink follows the tuned downlink (Doppler and calibration already handled).
- **QO-100 rules**: the wide digital segment only (10 489.580 to 650 MHz; the 500 Hz narrow one is refused), 2.7 kHz at most, never a beacon, emergency or broadcast. **Level**: the Pluto's level guard (our signal must not exceed the middle beacon) is turned on for the session; the gain stays under every cap of the chain.
- **Time**: 15 min by default, lengthened by a click (« + 15 min »), 60 min at most in all. **STOP** (big button, Esc, the TX banner) releases the PTT, closes the session and sends the modem `ABORT`, `CLEANTXBUFFER`, `DISCONNECT`, `LISTEN OFF`. Everything also closes when the ARQ link ends (`DISCONNECTED`), when the time is up, when the modem closes or goes quiet, when the chain cuts out (level guard, time-out, LEILA), and, for a CQ or a beacon, a few seconds after the frame when there is no link.
- A click from another device goes through SatMe-PC's remote-emission rules (« network emission allowed », one controller, confirmation).
- **Not done**: the uplink through the rig (IC-9700 and up-converter); a scheduled beacon; automatic answers to an incoming call; VarAC.
- **Uncertain**: `LISTEN ON` makes VARA answer by itself, SatMe cannot make it ask the operator call by call; VARA SAT's exact behaviour when a link is lost (`DISCONNECTED` alone?) is not checked; the Pluto's gain and the level on the air are to be set with the operator.

## Full-screen VARA SAT page (`/vara-sat`)

The card's « ⤢ Page VARA SAT » button opens it in a new tab; it fits the screen.

- **Conversation in bubbles**: yours on the right (red), the linked station's on the left (green), with the time and the call sign; events (session opened, link made, file received…) in the middle, in grey.
- **Typing and « Envoyer »**: the text goes through VARA's **data port**, the line ended by a carriage return. Only inside a session you opened, once the link is made; otherwise the button is greyed out and a sentence says why. The Enter key sends nothing: only the click sends.
- **Gauges**: signal to noise, speed (and the modem's speed level), link state, channel or transmission.
- **Waterfall**: the spectrum, 0 to 3 kHz, of the sound SatMe gives the modem (with the simulated modem and no sound: a made-up band, marked « simulation »).
- **Stations heard** (CQ, links, sessions).
- **Big STOP**, the session's **countdown** and **+10 min** (ten minutes more than what is left, never beyond 60 min since the opening).
- The session gestures (Connect to…, CQ, Accept calls) are on the page too, with the same confirmation for the air as the card.
- **Demonstration** (`--demo`): the simulated modem has a simulated correspondent (a Q-series call sign) who greets, answers each line, speaks TM1 and sends a picture back; the demonstration touches no sound card of the PC.
- **Guard**: the routes that may make the modem transmit (`api/vara/session/ouvre`, `…/prolonge`, `api/vara/texte`) are called from click handlers only; no timer and no key calls them (test `PageVaraSatTest`).

## Files and pictures (TM1 format, as TellusMe)

- **Paper clip** 📎 next to the text field: choose a file. A picture is first made small in the page (480 px at most, under 30 kB aimed at), then SatMe writes it again as a **progressive JPEG**. Limit: **45 kB** per file on this link (the same as TellusMe). Before sending, the page shows the size and the **estimated time** from the speed the modem measures; the file leaves only by the « Envoyer ce fichier » button, inside an open session and a link made.
- **On reception**: a file card with a progress bar; a picture shows **progressively** (blurred, then sharp) while it comes; once whole and checked (CRC-32), a « Télécharger » button. Received files are kept in SatMe's settings folder, sub-folder `vara-sat/recus/` (for example `~/.satme/vara-sat/recus/`), under a name SatMe gives (date, call sign, cleaned name), never a path the other station chose.
- **Stop**: a transfer under way stops by its button; the other station is told (`STOP`) while the session is open.
- **TM1 format** (open, described in TellusMe's `docs/VARA.fr.md`, code taken from TellusMe): text stays text (a line ended by CR); a control line starts with the byte 01 and ends with CR:
  - `␁TM1 HELLO <program> <version>` — « I speak TM1 » (SatMe says `SatMe`, TellusMe `TellusMe`);
  - `␁TM1 FILE <id> <size> <crc32> <IMG|BIN> <name in base64url>`;
  - `␁TM1 DATA <id> <offset> <length>` followed by the raw bytes (blocks of 512);
  - `␁TM1 OK <id>` / `␁TM1 BAD <id>` — the receiver's verdict; `␁TM1 STOP <id>` — either side gives up.
- **A station that is neither SatMe nor TellusMe** gets no TM1 frame it did not ask for: only one `HELLO` line, just before the first file; without a `HELLO` answer within 60 s, the file is not sent.

## Winlink mail (B2F client, the page's « Winlink » tab)

SatMe speaks Winlink's B2F protocol itself, through VARA SAT, to a **RMS gateway** you choose. Neither Pat nor Winlink Express is needed.

- **What you do yourself**: have a Winlink account (made with Winlink Express or Pat, or on winlink.org); type **your password** in the field meant for it (a password field) and « Enregistrer »; choose **the gateway** (its call sign) and **its QO-100 downlink frequency** in kHz; « Accorder le récepteur » tunes the QO-100 receiver to it (reception only).
- **The password** is kept in SatMe's local settings (on this PC), never shown again, never written to a journal, never given back to a page (it only knows whether one is kept). It leaves the PC only as the **answer to the gateway's challenge** (`;PQ:` → `;PR:`), as the protocol says; the exchange's journal shows that line as stars. « Oublier » erases it. Winlink passwords made before 31/01/2018 must be typed in CAPITALS (Pat's note).
- **Inbox, outbox, sent**: « Écrire » (To: call signs or e-mail addresses, Subject, Text, one attachment of 45 kB at most) puts the message in the outbox. Messages are `.b2f` files in SatMe's settings folder, sub-folder `vara-sat/winlink/` (`in`, `out`, `sent`).
- **« Connecter : relever et envoyer »**: one click opens an **emission session** like the others (the same guard: 15 min, +10 min, STOP, journal, QO-100 rules, confirmation for the air) and calls the gateway (`CONNECT`). Once linked: handshake (SID, `;FW:`, `;PR:`), the outbox sent (`FC EM` proposals, 5 at most per block, `F>` checksum, the LZHUF-compressed message in `STX` blocks, `EOT` and checksum), the gateway's messages received, then `FF`/`FQ` and `DISCONNECT`: the session closes by itself. **No automatic polling, no scheduled connection.**
- During a Winlink session, text and TM1 files are not possible (the gateway expects B2F only).
- **Not done**: peer-to-peer Winlink (P2P), Winlink forms (HTML/XML), catalogues (« inquiries ») and position reports, auxiliary addresses (`;FW:` with several call signs), resuming an interrupted message (SatMe always accepts from the start; it can send from a requested offset, never tried for real), a downloaded gateway list, the `;PM:` header (ignored), non-ASCII subjects encoded per RFC 2047.
- **Uncertain**: never tried against a real gateway nor on the air; the handshake's line order follows wl2k-go (`;FW:` before the SID); the program name announced (`[SatMe-pc-B2FHM$]`) is not registered with Winlink and a gateway might refuse it; VARA's `WINLINK SESSION` command (sent by Pat on VARA HF) is not sent.

## Limits

- **Outside a session, no transmission**: the modem's output goes to a virtual card nobody reads; its `PTT ON` is noted and refused.
- VARA SAT has no public signal specification: recognition is by shape (width, bursts, flatness). The 37.5 Hz carrier comb is too fine for the 16 Hz analysis bins. Other flat OFDM modems sent in bursts may therefore be taken for VARA: hence the question mark.
- Nothing was tried with a real VARA SAT in a link, nor any real transmission: made-up modem and made-up chain only; the first transmission is the operator's.
- The port, the callsign (Settings › Station) and the sound source are set in the card.

## Sources

- Winlink (B2F): « Winlink Data Flow and Data Packaging », Winlink Development Team, 2017 (winlink.org/sites/default/files/downloads/winlink_data_flow_and_data_packaging.pdf) — secure login, proposals, framing, headers; F6FBB's « FBB forward protocol » page (www.f6fbb.org/protocole.html) — FS answers, FF, FQ, compressed form; the client Pat and its library wl2k-go (github.com/la5nta/pat, github.com/la5nta/wl2k-go, MIT licence), read to understand (handshake order, the secure login's salt, LZHUF and `;PR:` test vectors), **written again, not copied**. The page winlink.org/B2F could not be read (browser check).
- LZHUF: the algorithm of Haruyasu Yoshizaki and Haruhiko Okumura (1988, public domain), a 2048-byte window, matches of 3 to 60 bytes, a « XMODEM » CRC-16 before the size.


- « VARA Protocol Native TNC Commands », EA5HVK (revision of 2025-10-10, linked from rosmodem.wordpress.com): ports, carriage-return line ends, commands and messages; read through TellusMe's `docs/VARA.fr.md`, not re-checked here.
- `ChangeLog.txt` shipped with VARA SAT v4.4.5: `VERSION`, `CLEANTXBUFFER`, sound channel choice in `VARASAT.ini`.
- A measurement on a real QO-100 recording (2026-12-07): 26.67 ms useful symbol, 37.5 Hz carrier spacing, about 28 carriers, 1 054 Hz at −10 dB, PAPR 6.6 dB, 23 s bursts and 7 s silences.
- TellusMe's Wine recipes (VARA HF) and the VarAC handbook (Windows components).
