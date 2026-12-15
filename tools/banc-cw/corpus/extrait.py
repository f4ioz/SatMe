#!/usr/bin/env python3
"""Découpe un clip du corpus dans un enregistrement de la station (données privées, restent dans ~/lecture-autres/cw-corpus).

Deux fichiers par clip :
  clips/<id>.wav       : ce que lit SatMe (audio de poste réel, 6 kHz mono) ; satellite : l'audio d'origine tel quel ;
                         HF (I/Q) : la note ramenée à 700 Hz, bande 200-2600 Hz comme un poste en BLU (voisins compris).
  juges/<id>.wav       : pour les lecteurs de référence : la note suivie (Doppler) et ramenée à 800 Hz, filtrée à ±120 Hz.
usage : extrait.py <audio|iq> <fichier> <début s> <fin s> <hz> <id>   → imprime JSON {id, hz_clip, ...}
"""
import os, json, sys, wave
import numpy as np
from scipy.signal import resample_poly, hilbert, firwin, lfilter, filtfilt, stft
from pathlib import Path

FS = 6000
RAC = Path(os.environ.get('CW_CORPUS', os.path.expanduser('~/lecture-autres/cw-corpus')))


def ecrit(p, x):
    x = np.real(x); x = x / (np.max(np.abs(x)) + 1e-9) * 0.5 * 32767
    with wave.open(str(p), 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(FS); w.writeframes(x.astype('<i2').tobytes())


def suit(b, f0=0.0, demi=60.0):
    """Fréquence instantanée de la note dans le complexe b (6 kHz) : pic à ±demi Hz, suivi lissé."""
    f, t, Z = stft(b, fs=FS, nperseg=512, noverlap=512 - 150, return_onesided=False)
    P = np.abs(Z) ** 2
    from scipy.ndimage import uniform_filter1d
    P = uniform_filter1d(P, 7, axis=1)
    fr = np.full(len(t), f0); cur = f0
    for i in range(len(t)):
        m = (f > cur - demi / 2) & (f < cur + demi / 2)
        if P[m, i].max() > 8 * np.median(P[:, i]):
            k = np.flatnonzero(m)[np.argmax(P[m, i])]
            cur = float(np.clip(0.9 * cur + 0.1 * f[k], f0 - 100, f0 + 100))
        fr[i] = cur
    from scipy.ndimage import median_filter
    fr = median_filter(fr, 9)
    return np.interp(np.arange(len(b)) / FS, t, fr)


def main():
    kind, src, de, a, hz, ident = sys.argv[1], sys.argv[2], float(sys.argv[3]), float(sys.argv[4]), float(sys.argv[5]), sys.argv[6]
    if kind == 'audio':
        w = wave.open(src); sr = w.getframerate()
        w.setpos(int(de * sr)); x = np.frombuffer(w.readframes(int((a - de) * sr)), dtype='<i2').astype(np.float64)
        x = resample_poly(x, FS, sr)
        clip = x; hz_clip = hz
        an = hilbert(x)
        tt = np.arange(len(x)) / FS
        b = an * np.exp(-2j * np.pi * hz * tt)  # note près de 0 Hz
    else:
        sr = 96000
        raw = np.memmap(src, dtype='<i2', mode='r')
        z = raw[2 * int(de * sr): 2 * int(a * sr)].astype(np.float64); z = z[0::2] + 1j * z[1::2]
        tt = np.arange(len(z)) / sr
        z = z * np.exp(-2j * np.pi * hz * tt)
        b = resample_poly(z, 1, sr // FS)
        # « poste en BLU » : de -500 à +1900 Hz autour de la note, note à 700 Hz
        h = firwin(255, 1200, fs=FS) * np.exp(2j * np.pi * 700 * np.arange(255) / FS)
        t2 = np.arange(len(b)) / FS
        clip = np.real(lfilter(h, 1, b) * np.exp(2j * np.pi * 700 * t2))
        hz_clip = 700.0
    t2 = np.arange(len(b)) / FS
    fi = suit(b)
    ph = 2 * np.pi * np.cumsum(fi) / FS
    bb = b * np.exp(-1j * ph)
    lp = firwin(301, 120, fs=FS)
    bb = filtfilt(lp, 1, bb)
    juge = np.real(bb * np.exp(2j * np.pi * 800 * t2))
    (RAC / 'clips').mkdir(exist_ok=True); (RAC / 'juges').mkdir(exist_ok=True)
    ecrit(RAC / 'clips' / f'{ident}.wav', clip)
    ecrit(RAC / 'juges' / f'{ident}.wav', juge)
    print(json.dumps(dict(id=ident, hz=round(float(hz_clip + (fi[:2 * FS].mean() if kind == 'audio' else 0)), 1), derive_hz=round(float(fi.max() - fi.min()), 1),
                          source=f"{Path(src).name} {de:.0f}-{a:.0f} s", duree=round(a - de, 1))))


if __name__ == '__main__':
    main()
