#!/usr/bin/env python3
"""Lecture « à la règle » d'un clip CW (mono 6 kHz, une note à hz) : les durées de marche/arrêt du ton, rien d'appris.

Note suivie (pic à ±40 Hz, lissé), enveloppe toutes les 4 ms, seuil à mi-chemin (en dB) entre plancher et sommet
locaux (fenêtre glissante de 3 s : tient l'évanouissement), hystérésis 1,5 dB. Point = groupement des marques
(courtes/longues). Une lettre dont une marque ou un blanc est ambigu (rapport proche de 2 ou de 5 points, marque
trop près du seuil) est rendue en minuscule (= douteuse). Sortie : texte (MAJUSCULES sûres, minuscules douteuses).
"""
import sys, wave, json
import numpy as np
from scipy.signal import stft
from scipy.ndimage import uniform_filter1d, maximum_filter1d, minimum_filter1d

MORSE = {".-": "A", "-...": "B", "-.-.": "C", "-..": "D", ".": "E", "..-.": "F", "--.": "G", "....": "H", "..": "I", ".---": "J",
         "-.-": "K", ".-..": "L", "--": "M", "-.": "N", "---": "O", ".--.": "P", "--.-": "Q", ".-.": "R", "...": "S", "-": "T",
         "..-": "U", "...-": "V", ".--": "W", "-..-": "X", "-.--": "Y", "--..": "Z", "-----": "0", ".----": "1", "..---": "2",
         "...--": "3", "....-": "4", ".....": "5", "-....": "6", "--...": "7", "---..": "8", "----.": "9", "-..-.": "/",
         "..--..": "?", ".-.-.-": ".", "--..--": ",", "-...-": "=", ".-.-.": "+", "...-.-": "<SK>"}


def lis(p):
    w = wave.open(p); x = np.frombuffer(w.readframes(w.getnframes()), dtype='<i2').astype(np.float64); return w.getframerate(), x


def regle(path, hz, de=None, a=None):
    sr, x = lis(path)
    f, t, Z = stft(x, fs=sr, nperseg=int(sr * 0.012), noverlap=int(sr * 0.012) - int(sr * 0.004), nfft=1024)
    A = np.abs(Z) ** 2
    dt = t[1] - t[0]
    # suit la note : pic de la moyenne glissante (1 s) à ±40 Hz de la note courante
    lisse = uniform_filter1d(A, int(1.0 / dt), axis=1)
    k = int(np.argmin(abs(f - hz))); larg = int(40 / (f[1] - f[0]))
    env = np.empty(A.shape[1])
    for i in range(A.shape[1]):
        lo = max(1, k - larg); hi = min(len(f) - 2, k + larg)
        kk = lo + int(np.argmax(lisse[lo:hi + 1, i]))
        if i % 25 == 0: k = int(round(0.8 * k + 0.2 * kk))
        env[i] = A[k - 1:k + 2, i].sum()
    e = 10 * np.log10(env + 1e-9)
    e = uniform_filter1d(e, 5)
    w = int(3.0 / dt)
    haut = maximum_filter1d(uniform_filter1d(e, 5), w); bas = minimum_filter1d(uniform_filter1d(e, 5), w)
    haut = uniform_filter1d(haut, w); bas = uniform_filter1d(bas, w)
    seuil = (haut + bas) / 2
    marge = (haut - bas)
    on = np.zeros(len(e), bool); st = False
    for i in range(len(e)):
        if marge[i] < 6: st = False
        elif not st and e[i] > seuil[i] + 1.5: st = True
        elif st and e[i] < seuil[i] - 1.5: st = False
        on[i] = st
    # scintillements : marques de moins de 20 ms effacées, blancs de moins de 12 ms comblés
    for val, mini in ((True, 0.020), (False, 0.012)):
        ch = np.flatnonzero(np.diff(on.astype(int))) + 1
        for s_ in np.split(np.arange(len(on)), ch):
            if on[s_[0]] == val and len(s_) * dt < mini and s_[0] > 0 and s_[-1] < len(on) - 1: on[s_] = not val
    if de is not None or a is not None:
        m = (t >= (de or 0)) & (t <= (a or 1e9)); on = on[m]; e = e[m]; seuil = seuil[m]
    ch = np.flatnonzero(np.diff(on.astype(int))) + 1
    seg = np.split(np.arange(len(on)), ch)
    runs = [(bool(on[s[0]]), len(s) * dt, float(np.mean(e[s] - seuil[s]))) for s in seg]
    marks = np.array([d for o, d, _ in runs if o and d > 0.015])
    if len(marks) < 4: return "", 0
    # point : deux groupes (courtes, longues) sur le log des durées
    lm = np.log(marks); c1, c2 = np.percentile(lm, 25), np.percentile(lm, 85)
    for _ in range(20):
        g = np.abs(lm - c1) < np.abs(lm - c2)
        if g.all() or (~g).all(): break
        c1, c2 = lm[g].mean(), lm[~g].mean()
    # biais de l'enveloppe (fenêtre, seuil) : trait - point = 2 points vrais ; marque mesurée = vraie + b, blanc = vrai - b
    d1, d2 = float(np.exp(c1)), float(np.exp(c2))
    if d2 / d1 > 1.8:
        u = (d2 - d1) / 2; b = d1 - u
        if not (0.5 * d1 < u < 1.2 * d1): u, b = d1, 0.0
    else:
        u, b = d1, 0.0
    runs = [(o, d - b if o else d + b, s) for o, d, s in runs]
    out = []; cur = ""; dout = False
    def ferme():
        nonlocal cur, dout
        if cur:
            c = MORSE.get(cur, "*")
            out.append(c.lower() if (dout or c == "*") else c)
        cur = ""; dout = False
    for o, d, s in runs:
        r = d / u
        if o:
            if d < 0.015: continue
            cur += "." if r < 2 else "-"
            if 1.6 < r < 2.4 or s < 1.5: dout = True
        else:
            if r > 5:
                ferme(); out.append(" ")
                if r < 6: out.append("~")  # espace de mot douteux
            elif r > 2:
                ferme()
                if r < 2.5 or 4.3 < r: dout = True if cur else dout
            elif r > 1.6: dout = True
    ferme()
    txt = "".join(out).replace(" ~", " ").strip()
    return " ".join(txt.split()), 1.2 / u


if __name__ == "__main__":
    p, hz = sys.argv[1], float(sys.argv[2])
    txt, wpm = regle(p, hz)
    print(f"{wpm:.0f} WPM : {txt}")
