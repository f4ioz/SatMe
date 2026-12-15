#!/usr/bin/env python3
"""Banc d'essai CW sur de vrais enregistrements : outils du développeur (hors produit, rien n'est embarqué).

  extrait   : découpe un morceau d'un enregistrement SatMe (WAV) en un clip mono 6000 Hz (le débit du banc Kotlin)
  juge      : fait lire les clips du manifeste par DeepCW (ONNX Runtime, processeur), écrit juge-deepcw.json
  rapport   : fusionne résultats Kotlin + juge DeepCW en un rapport Markdown reproductible
  enveloppe : aide à écrire une référence : temps de marche/arrêt du ton suivi, lecture « à la règle » (pas un décodeur du produit)

DeepCW : modèle MIT (e04, 2026), dépôt deepcw-engine ; utilisé ici seulement comme second avis, jamais embarqué.
Dépendances : numpy scipy onnxruntime (python -m venv, pip install). Voir tools/banc-cw/LISEZ-MOI.txt.
"""
import argparse, json, os, subprocess, sys, tempfile, wave
from pathlib import Path
import numpy as np

MANIFESTE = Path(__file__).resolve().parents[2] / "pc/src/test/resources/fr/f4ioz/satcombo/cw/skimmer/banc/manifeste.json"
# Les clips audio restent hors du dépôt (ce sont des QSO de tiers captés par SatMe) : BANC_CW_DIR, ~/.satme/banc-cw par défaut.
RES = Path(os.environ.get("BANC_CW_DIR", os.path.expanduser("~/.satme/banc-cw")))
DEEPCW = Path(os.environ.get("DEEPCW", os.path.expanduser("~/lecture-autres/deepcw-engine")))


def lis_wav(p):
    with wave.open(str(p)) as w:
        sr, n = w.getframerate(), w.getnframes()
        x = np.frombuffer(w.readframes(n), dtype=np.int16).astype(np.float32)
        if w.getnchannels() > 1:
            x = x.reshape(-1, w.getnchannels()).mean(1)
    return sr, x


def extrait(a):
    out = RES / f"{a.id}.wav"
    out.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-ss", str(a.debut), "-t", str(a.fin - a.debut), "-i", a.source,
                    "-ac", "1", "-ar", "6000", "-sample_fmt", "s16", str(out)], check=True)
    print(out, out.stat().st_size, "octets")


def lit_juge(wav):
    with tempfile.TemporaryDirectory() as d:
        t = Path(d) / "c.wav"
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", str(wav), "-ac", "1", "-ar", "3200", "-sample_fmt", "s16", str(t)], check=True)
        r = subprocess.run([sys.executable, str(DEEPCW / "examples/python/decode_morse.py"), "--model", str(DEEPCW / "model.onnx"),
                            "--metadata", str(DEEPCW / "model.onnx.json"), "--wav", str(t)], capture_output=True, text=True,
                           env={**os.environ, "OMP_NUM_THREADS": "1"})
    return " ".join(r.stdout.split())


def juge(a):
    """DeepCW (modèle MIT, ONNX Runtime processeur) lit les clips réels du manifeste et les scènes synthétiques du banc."""
    man = json.loads(MANIFESTE.read_text())
    res = {}
    for c in man["clips"]:
        if (RES / c["wav"]).is_file():
            res[c["id"]] = lit_juge(RES / c["wav"]); print(c["id"], "->", res[c["id"]])
    if a.synthese:
        for w in sorted(Path(a.synthese).glob("synth-*.wav")):
            res[w.stem] = lit_juge(w); print(w.stem, "->", res[w.stem])
    a.sortie.write_text(json.dumps(res, ensure_ascii=False, indent=1))


def lev(a, b):
    d = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        p, d[0] = d[0], i
        for j in range(1, len(b) + 1):
            p, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, p + (a[i - 1] != b[j - 1]))
    return d[len(b)]


def rapport(a):
    """Rapport Markdown : par jeu (réels, synthétiques), CER/WER/indicatifs de chaque décodeur, « avant » (fenêtres glissantes)
    et « après » pour le neuronal, et DeepCW en juge externe sur les mêmes clips."""
    d = Path(a.dossier)
    jg = json.loads(Path(a.juge).read_text()) if a.juge and Path(a.juge).exists() else {}
    L = ["# Banc d'essai CW", "", "Généré par `tools/banc-cw/banc_cw.py rapport` à partir de `build/reports/banc-cw/*.json` (BancCwTest). "
         "CER : erreurs de caractères (espaces compris) / caractères de référence ; WER : idem par mots.", ""]
    for nom, titre in (("reels", "Enregistrements réels (FO-29, RS-44)"), ("synthese", "Scènes synthétiques longues (60 s, QSB 9 dB)")):
        f = d / f"{nom}.json"
        if not f.is_file(): continue
        ap = json.loads(f.read_text()); av = json.loads((d / f"{nom}-avant.json").read_text()) if (d / f"{nom}-avant.json").is_file() else None
        clips = ap["clips"]
        refs = {k: " ".join((v["ref"] or "").upper().split()) for k, v in clips.items() if v["ref"]}
        jc = {k: " ".join(jg[k].upper().split()) for k in refs if k in jg}
        dec = ap["decodeurs"]
        L += [f"## {titre}", "", f"{len(clips)} clips, {sum(len(r) for r in refs.values())} caractères de référence.", ""]
        cols = [(n, ap["totaux"][n]) for n in dec]
        if av:
            cols = [(n + (" (avant : fenêtres glissantes)" if n.startswith("neuronal") else ""), av["totaux"][n]) if False else (n, ap["totaux"][n]) for n in dec]
        L += ["| lecteur | CER | WER | indicatifs trouvés | faux indicatifs |", "|---|---:|---:|---:|---:|"]
        for n in dec:
            t = ap["totaux"][n]
            L.append(f"| {n} | {100*t['cer']:.1f} % | {100*t['wer']:.1f} % | {t['appelsTrouves']}/{t['appels']} | {t['faux']} |")
            if av and n.startswith("neuronal"):
                t = av["totaux"][n]
                L.append(f"| {n} (avant : fenêtres glissantes) | {100*t['cer']:.1f} % | {100*t['wer']:.1f} % | {t['appelsTrouves']}/{t['appels']} | {t['faux']} |")
        if jc:
            e = sum(lev(refs[k], jc[k]) for k in jc); n = sum(len(refs[k]) for k in jc)
            ew = sum(lev(refs[k].split(), jc[k].split()) for k in jc); nw = sum(len(refs[k].split()) for k in jc)
            L.append(f"| **DeepCW (juge externe)** | {100*e/max(1,n):.1f} % | {100*ew/max(1,nw):.1f} % | | |")
        L += ["", "| clip | référence | DeepCW | neuronal (faisceau) |", "|---|---|---|---|"]
        for k, v in clips.items():
            if k in refs: L.append(f"| {k} | {refs[k][:70]} | {jc.get(k, '')[:70]} | {v['neuronal faisceau'][:70]} |")
        L.append("")
    Path(a.sortie).write_text("\n".join(L) + "\n")
    print("\n".join(L))


def enveloppe(a):
    from scipy.signal import stft
    sr, x = lis_wav(a.wav)
    fr, t, Z = stft(x, fs=sr, nperseg=int(sr * 0.04), noverlap=int(sr * 0.04) - int(sr * 0.004))
    A = np.abs(Z)
    if a.de is not None or a.a is not None:
        m = (t >= (a.de or 0)) & (t <= (a.a or 1e9)); A = A[:, m]; t = t[m]
    k0 = int(np.argmin(abs(fr - a.hz)))
    band = A[max(0, k0 - 2):k0 + 3].max(0)
    # suit le ton : pic local de ±40 Hz autour de a.hz à chaque instant
    lo, hi = int(np.argmin(abs(fr - (a.hz - 40)))), int(np.argmin(abs(fr - (a.hz + 40))))
    env = A[lo:hi + 1].max(0)
    thr = (np.percentile(env, 92) + np.percentile(env, 30)) / 2
    on = env > thr
    ch = np.flatnonzero(np.diff(on.astype(int))) + 1
    seg = np.split(np.arange(len(on)), ch)
    dt = t[1] - t[0]
    runs = [(bool(on[s[0]]), len(s) * dt) for s in seg]
    marks = sorted(d for o, d in runs if o and d > 0.02)
    if not marks:
        print("rien"); return
    u = np.median(marks[: max(1, len(marks) // 2)])  # le point = médiane de la moitié courte
    from itertools import groupby
    MORSE = {".-": "A", "-...": "B", "-.-.": "C", "-..": "D", ".": "E", "..-.": "F", "--.": "G", "....": "H", "..": "I", ".---": "J", "-.-": "K", ".-..": "L", "--": "M", "-.": "N", "---": "O", ".--.": "P", "--.-": "Q", ".-.": "R", "...": "S", "-": "T", "..-": "U", "...-": "V", ".--": "W", "-..-": "X", "-.--": "Y", "--..": "Z",
             "-----": "0", ".----": "1", "..---": "2", "...--": "3", "....-": "4", ".....": "5", "-....": "6", "--...": "7", "---..": "8", "----.": "9", "-..-.": "/", "..--..": "?", ".-.-.-": ".", "--..--": ","}
    out, cur = [], ""
    for o, d in runs:
        if o:
            if d < 0.02: continue
            cur += "." if d < 2 * u else "-"
        else:
            if d > 5 * u:
                out.append(MORSE.get(cur, "*") if cur else ""); cur = ""; out.append(" ")
            elif d > 2 * u:
                out.append(MORSE.get(cur, "*") if cur else ""); cur = ""
    if cur: out.append(MORSE.get(cur, "*"))
    if getattr(a,"brut",False):
        print(" ".join(("#" if o else "_")+f"{d/u:.1f}" for o,d in runs))
    print(f"point ~ {u*1000:.0f} ms ({1.2/u:.0f} WPM) ; seuil {thr:.1f}")
    print("".join(out))


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    s = p.add_subparsers(dest="cmd", required=True)
    e = s.add_parser("extrait"); e.add_argument("source"); e.add_argument("id"); e.add_argument("debut", type=float); e.add_argument("fin", type=float); e.set_defaults(f=extrait)
    j = s.add_parser("juge"); j.add_argument("--sortie", type=Path, default=Path("juge-deepcw.json")); j.add_argument("--synthese", help="dossier des WAV synthétiques écrits par BancCwTest (build/reports/banc-cw)"); j.set_defaults(f=juge)
    r = s.add_parser("rapport"); r.add_argument("dossier", help="build/reports/banc-cw"); r.add_argument("--juge"); r.add_argument("--sortie", default="rapport-banc-cw.md"); r.set_defaults(f=rapport)
    v = s.add_parser("enveloppe"); v.add_argument("wav"); v.add_argument("hz", type=float); v.add_argument("--brut", action="store_true"); v.add_argument("--de", type=float); v.add_argument("--a", type=float); v.set_defaults(f=enveloppe)
    a = p.parse_args(); a.f(a)


if __name__ == "__main__":
    main()
