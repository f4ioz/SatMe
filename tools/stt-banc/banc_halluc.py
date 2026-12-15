# SatMe — amateur radio satellite tracking
# Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
# SPDX-License-Identifier: GPL-2.0-or-later
"""
Bench « Phonie -> texte » : fausses phrases sur du non-vocal (CW, FT8, porteuse, bruit) et latence.
Outil du développeur, hors produit. Usage (avec le Python du moteur) :

  python banc_halluc.py detecteur --voix a.wav b.wav        détecteur de tonalité seul (sans modèle)
  python banc_halluc.py whisper --modeles DIR --voix a.wav  avant/après avec le vrai modèle (carte graphique)

« avant » = ce que faisait le moteur (aucune garde) ; « après » = les gardes de satme_phonie.transcrit_audio.
"""
import os
import sys
import time
import wave

import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "pc", "src", "main", "resources", "phonie"))
import satme_phonie as p  # noqa: E402

R = 16000
MORSE = {"A": ".-", "B": "-...", "C": "-.-.", "D": "-..", "E": ".", "F": "..-.", "G": "--.", "H": "....", "I": "..", "J": ".---", "K": "-.-",
         "L": ".-..", "M": "--", "N": "-.", "O": "---", "P": ".--.", "Q": "--.-", "R": ".-.", "S": "...", "T": "-", "U": "..-", "V": "...-",
         "W": ".--", "X": "-..-", "Y": "-.--", "Z": "--..", "0": "-----", "1": ".----", "2": "..---", "3": "...--", "4": "....-",
         "5": ".....", "6": "-....", "7": "--...", "8": "---..", "9": "----.", "/": "-..-."}


def lis_wav(chemin):
    with wave.open(chemin) as w:
        return np.frombuffer(w.readframes(w.getnframes()), dtype="<i2").astype(np.float32) / 32768.0


def bruit(n, rng, niveau):
    """Band-limited hiss (the audio of an SSB receiver: 300-3000 Hz)."""
    x = rng.standard_normal(n + 2048)
    X = np.fft.rfft(x)
    f = np.fft.rfftfreq(len(x), 1 / R)
    X[(f < 300) | (f > 3000)] = 0
    y = np.fft.irfft(X)[:n]
    return (y / (np.std(y) + 1e-9) * niveau).astype(np.float32)


def cw(texte, wpm, hz, rng, snr_db, qsb=False):
    u = 1.2 / wpm
    seg = []
    for mot in texte.split():
        for c in mot:
            for e in MORSE.get(c, ""):
                seg.append((1, u if e == "." else 3 * u)); seg.append((0, u))
            seg.append((0, 2 * u))
        seg.append((0, 4 * u))
    env = np.concatenate([np.full(int(d * R), v, dtype=np.float32) for v, d in seg])
    k = int(0.005 * R)
    env = np.convolve(env, np.ones(k) / k, mode="same")
    t = np.arange(len(env)) / R
    x = env * np.sin(2 * np.pi * hz * t)
    if qsb:
        x *= (0.6 + 0.4 * np.sin(2 * np.pi * 0.2 * t)).astype(np.float32)
    n = bruit(len(x), rng, 1.0)
    a = np.sqrt(2 * 10 ** (snr_db / 10)) * np.std(n)
    return (x * a + n).astype(np.float32) / 6.0


def ft8(rng, snr_db, stations=3, duree=15.0):
    n = int(duree * R)
    x = np.zeros(n)
    sym = int(0.16 * R)
    for _ in range(stations):
        f0 = rng.uniform(500, 2800)
        ph = 0.0
        for i in range(n // sym):
            f = f0 + 6.25 * rng.integers(0, 8)
            seg = np.arange(sym)
            x[i * sym:(i + 1) * sym] += np.sin(ph + 2 * np.pi * f * seg / R)
            ph += 2 * np.pi * f * sym / R
    nz = bruit(n, rng, 1.0)
    a = np.sqrt(2 * 10 ** (snr_db / 10)) * np.std(nz) / np.sqrt(stations)
    return ((x * a + nz) / 6.0).astype(np.float32)


def porteuse(rng, snr_db, duree=10.0):
    n = int(duree * R)
    t = np.arange(n) / R
    nz = bruit(n, rng, 1.0)
    return ((np.sin(2 * np.pi * 1000 * t) * np.sqrt(2 * 10 ** (snr_db / 10)) * np.std(nz) + nz) / 6.0).astype(np.float32)


def voix_bruit(x, rng, snr_db):
    nz = bruit(len(x), rng, 1.0)
    return (x + nz * (np.std(x) / (np.std(nz) * 10 ** (snr_db / 20)))).astype(np.float32)


def corpus(voix):
    rng = np.random.default_rng(7)
    c = {"cw": [], "ft8": [], "porteuse": [], "bruit": [], "voix": []}
    cas = [("CQ CQ DE F4IOZ F4IOZ K", 18, 20), ("CQ TEST DL1ABC DL1ABC TEST", 25, 12), ("QRZ DE SP9XYZ 599 14 TU 73", 14, 25),
           ("CQ CQ DE W1AW W1AW PSE K", 30, 8), ("VVV VVV DE OH2B OH2B BEACON", 20, 15), ("DE F6ABC RST 579 QTH PARIS NAME OLI BK", 22, 18)]
    for i, (txt, wpm, snr) in enumerate(cas):
        c["cw"].append((f"cw{i}-{wpm}wpm-{snr}dB", cw(txt, wpm, 600 + 70 * i, rng, snr, qsb=i % 2 == 1)))
    for s, st in [(15, 1), (10, 3), (6, 5), (20, 2)]:
        c["ft8"].append((f"ft8-{st}st-{s}dB", ft8(rng, s, st)))
    for s in [30, 18, 8]:
        c["porteuse"].append((f"porteuse-{s}dB", porteuse(rng, s)))
    for niveau in [0.02, 0.1, 0.3]:
        c["bruit"].append((f"bruit-{niveau}", bruit(R * 10, rng, niveau)))
    for chemin in voix:
        x = lis_wav(chemin)
        nom = os.path.basename(chemin)[:-4]
        c["voix"].append((nom + "-propre", x))
        for snr in (20, 10, 5):
            c["voix"].append((f"{nom}-{snr}dB", voix_bruit(x, rng, snr)))
    return c


def detecteur(voix):
    for classe, liste in corpus(voix).items():
        oui = 0
        for nom, x in liste:
            t, d = p.sonorite_tonale(x, R)
            oui += t
            print(f"  {classe:9s} {nom:28s} tonal={t!s:5s} part={d['part']:.2f} pics={d['pics']:.2f} actives={d['actives']}")
        print(f"=> {classe}: {oui}/{len(liste)} jugés non vocaux\n")


def charge_modele(modeles, nom="turbo"):
    from faster_whisper import WhisperModel
    depot = {"turbo": "mobiuslabsgmbh/faster-whisper-large-v3-turbo", "large-v3": "Systran/faster-whisper-large-v3"}.get(nom, nom)
    t = time.time()
    m = WhisperModel(depot, device="cuda", compute_type="float16", download_root=modeles, local_files_only=True)
    print(f"modèle {nom} chargé en {time.time() - t:.1f} s")
    return m


def whisper(modeles, voix):
    m = charge_modele(modeles)
    mots = p.a_mots_cles(m)
    for classe, liste in corpus(voix).items():
        av = ap = nav = nap = 0
        for nom, x in liste:
            segs, _ = m.transcribe(x, beam_size=5, condition_on_previous_text=False, vad_filter=True,
                                   vad_parameters={"min_silence_duration_ms": 500, "threshold": 0.5})
            sa = list(segs)
            sb, _, _ = p.transcrit_audio(m, x, {}, mots)
            av += bool(sa); ap += bool(sb); nav += len(sa); nap += len(sb)
            ta = " ".join(s.text.strip() for s in sa)
            tb = " ".join(s.text.strip() for s in sb)
            print(f"  {classe:9s} {nom:26s} avant[{len(sa)}] {ta[:60]!r} | après[{len(sb)}] {tb[:60]!r}")
        print(f"=> {classe}: clips avec du texte : avant {av}/{len(liste)} ({nav} segments), après {ap}/{len(liste)} ({nap} segments)\n")


def main():
    cmd = sys.argv[1]
    modeles = sys.argv[sys.argv.index("--modeles") + 1] if "--modeles" in sys.argv else None
    voix = sys.argv[sys.argv.index("--voix") + 1:] if "--voix" in sys.argv else []
    if cmd == "detecteur":
        detecteur(voix)
    elif cmd == "whisper":
        whisper(modeles, voix)


if __name__ == "__main__":
    main()
