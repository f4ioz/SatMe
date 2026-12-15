#!/usr/bin/env python3
"""Cherche des signaux CW manipulés dans les enregistrements de la station (audio SatMe 24 kHz, I/Q TellusMe 96 kHz).

Détecteur simple (outil de constitution du corpus, hors produit) : spectrogramme ~23 Hz, pour chaque bloc de 8 s et
chaque case de fréquence, une note « manipulée » = bimodale (niveau haut > 10 dB au-dessus du plancher, niveau bas
proche du plancher), 25 à 80 % du temps allumée, 2 à 25 transitions par seconde. Les blocs voisins (±40 Hz) sont
fusionnés en segments. Sortie : JSON des segments (fichier, début, fin, Hz, SNR).

usage : trouve_cw.py audio <wav...>  |  trouve_cw.py iq <sigmf-data...>   (> candidats.json)
"""
import json, sys, wave
import numpy as np
from scipy.signal import resample_poly

FS = 6000
NPER = 256; HOP = 64
BLOC = 8.0


def spectro_audio(path):
    w = wave.open(path)
    sr = w.getframerate(); n = w.getnframes()
    x = np.frombuffer(w.readframes(n), dtype='<i2').astype(np.float32)
    if w.getnchannels() > 1: x = x.reshape(-1, w.getnchannels()).mean(1)
    if sr != FS: x = resample_poly(x, FS, sr).astype(np.float32)
    win = np.hanning(NPER).astype(np.float32)
    nf = (len(x) - NPER) // HOP
    if nf <= 0: return None, None
    idx = np.arange(NPER)[None, :] + HOP * np.arange(nf)[:, None]
    S = np.abs(np.fft.rfft(x[idx] * win, axis=1)) ** 2
    f = np.fft.rfftfreq(NPER, 1 / FS)
    return 10 * np.log10(S + 1e-3), f


def spectro_iq(path, sr=96000, morceau=60):
    nper = int(NPER * sr / FS); hop = int(HOP * sr / FS)
    raw = np.memmap(path, dtype='<i2', mode='r')
    n = len(raw) // 2
    win = np.hanning(nper).astype(np.float32)
    out = []
    for d in range(0, n - nper, morceau * sr):
        z = raw[2 * d: 2 * min(n, d + morceau * sr + nper)].astype(np.float32)
        z = z[0::2] + 1j * z[1::2]
        nf = (len(z) - nper) // hop
        if nf <= 0: break
        for a in range(0, nf, 2000):
            b = min(nf, a + 2000)
            idx = np.arange(nper)[None, :] + hop * np.arange(a, b)[:, None]
            S = np.abs(np.fft.fftshift(np.fft.fft(z[idx] * win, axis=1), axes=1)) ** 2
            # cases de ~23 Hz : regroupe
            out.append(10 * np.log10(S + 1e-3).astype(np.float32))
        # recouvrement des morceaux : on accepte un léger doublon (détection seulement)
    S = np.concatenate(out)
    f = np.fft.fftshift(np.fft.fftfreq(nper, 1 / sr))
    return S, f


def segments(S, f, fmin, fmax):
    fr = FS / HOP  # trames par seconde (même cadence pour l'I/Q)
    nb = int(BLOC * fr)
    ks = np.flatnonzero((f >= fmin) & (f <= fmax))
    res = []
    for b0 in range(0, S.shape[0] - nb, nb):
        B = S[b0:b0 + nb][:, ks]
        plancher = np.median(B, axis=1, keepdims=True)
        sn = B - plancher
        # max sur ±1 case (petite dérive)
        m = np.maximum(sn, np.maximum(np.roll(sn, 1, 1), np.roll(sn, -1, 1)))
        hi = np.percentile(m, 90, axis=0); lo = np.percentile(m, 15, axis=0)
        on = m > (hi + lo) / 2
        frac = on.mean(0)
        tr = np.abs(np.diff(on.astype(np.int8), axis=0)).sum(0) / BLOC
        ok = (hi > 10) & (lo < 6) & (frac > 0.2) & (frac < 0.8) & (tr > 2) & (tr < 25)
        # garde le meilleur pic local
        cand = np.flatnonzero(ok)
        # la phonie (BLU) allume plusieurs harmoniques ensemble : une note dont la manipulation ressemble à celle d'une
        # case éloignée de plus de 100 Hz (corrélation > 0,5) n'est pas du CW.
        if len(cand) > 1:
            O = on[:, cand].astype(np.float32); O = (O - O.mean(0)) / (O.std(0) + 1e-6)
            C = (O.T @ O) / O.shape[0]
            loin = np.abs(cand[:, None] - cand[None, :]) * (f[1] - f[0]) > 100
            cand = cand[~((C > 0.5) & loin).any(1)]
        # largeur : pendant les marques, la case à ±4 (~90 Hz) doit rester 10 dB plus bas
        garde = []
        for c in cand:
            o = on[:, c]
            if o.sum() < 5: continue
            cote = max(m[o, max(0, c - 4)].mean(), m[o, min(m.shape[1] - 1, c + 4)].mean())
            if m[o, c].mean() - cote > 8: garde.append(c)
        cand = np.array(garde, dtype=int)
        pris = []
        for c in sorted(cand, key=lambda c: -hi[c]):
            if any(abs(c - p) < 3 for p in pris): continue
            pris.append(c)
            res.append(dict(t=b0 / fr, hz=float(f[ks[c]]), snr=float(hi[c]), tr=float(tr[c]), frac=float(frac[c])))
    # fusion
    res.sort(key=lambda r: (r['hz'], r['t']))
    segs = []
    for r in sorted(res, key=lambda r: r['t']):
        for s in segs:
            if abs(s['hz'] - r['hz']) < 40 and abs(s['fin'] - r['t']) < 1e-6 + BLOC + 0.1 and r['t'] >= s['fin'] - 0.1:
                s['fin'] = r['t'] + BLOC; s['snr'] = max(s['snr'], r['snr']); s['hz'] = 0.7 * s['hz'] + 0.3 * r['hz']; s['n'] += 1; break
        else:
            segs.append(dict(debut=r['t'], fin=r['t'] + BLOC, hz=r['hz'], snr=r['snr'], n=1))
    return segs


def main():
    mode = sys.argv[1]
    tout = []
    for p in sys.argv[2:]:
        try:
            if mode == 'audio':
                S, f = spectro_audio(p); lim = (300, 2700)
            else:
                S, f = spectro_iq(p); lim = (-45000, 45000)
            if S is None: continue
            for s in segments(S, f, *lim):
                if s['n'] >= 2: s['fichier'] = p; tout.append(s)
            print(p, sum(1 for s in tout if s['fichier'] == p), file=sys.stderr, flush=True)
        except Exception as e:
            print(p, 'ERREUR', e, file=sys.stderr)
    json.dump(tout, sys.stdout, indent=0)


if __name__ == '__main__':
    main()
