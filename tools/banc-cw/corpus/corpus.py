#!/usr/bin/env python3
"""Constitution du corpus CW réel (privé, local) : choix des segments, extraction, lecteurs de référence, consensus.

  choisis   : candidats/{sat,hf}.json -> liste.json (segments variés, ≤ 45 s, fichiers différents)
  extrais   : liste.json -> clips/ et juges/ (outils/extrait.py)
  juge      : DeepCW large + DeepCW étroit (MIT, e04 ; jamais embarqué) + lecture à la règle (outils/regle.py) -> lectures.json
  reference : consensus -> manifeste.json (pour le banc Kotlin) + reference.json (détail : vérifié / probable / incertain)

Référence d'un clip : les mots de DeepCW large ; un mot est « vérifié » si la lecture à la règle (durées) donne les mêmes
lettres, « probable » si DeepCW étroit les donne (la règle non), sinon « incertain » : remplacé par « * » (joker : n'importe
quel mot, ne compte ni en erreurs ni en caractères). Les lecteurs de SatMe ne votent jamais (pas d'auto-complaisance).
"""
import json, os, re, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

RAC = Path(os.environ.get('CW_CORPUS', os.path.expanduser('~/lecture-autres/cw-corpus')))
PY = os.environ.get('PYTHON', sys.executable)  # numpy, scipy, onnxruntime
DEEPCW = Path(os.path.expanduser('~/lecture-autres/deepcw-engine'))
CALL = re.compile(r'^(?=.*\d)(?=.*[A-Z])[A-Z0-9]{1,3}\d[A-Z]{1,4}$')


# Fragments relevés à la relecture (données du corpus, restent locales) : un par ligne dans fragments.txt.
FRAGMENTS = set((RAC / 'fragments.txt').read_text().split()) if (RAC / 'fragments.txt').exists() else set()


def lev(a, b):
    d = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        p, d[0] = d[0], i
        for j in range(1, len(b) + 1):
            p, d[j] = d[j], min(d[j] + 1, d[j - 1] + 1, p + (a[i - 1] != b[j - 1]))
    return d[len(b)]


def choisis():
    out = []
    for nom, kind, n_max in (('sat', 'audio', 22), ('hf', 'iq', 22)):
        c = json.load(open(RAC / 'candidats' / f'{nom}.json'))
        c.sort(key=lambda s: -(min(s['fin'] - s['debut'], 60) + 0.5 * s['snr']))
        par_fichier = {}; pris = []
        for s in c:
            k = s['fichier']
            lim = 2 if kind == 'audio' else 8
            if par_fichier.get(k, 0) >= lim: continue
            if kind == 'iq' and any(p['fichier'] == k and abs(p['hz'] - s['hz']) < 300 for p in pris): continue
            if s['fin'] - s['debut'] < 24: continue
            par_fichier[k] = par_fichier.get(k, 0) + 1
            de = s['debut'] + (4 if s['debut'] > 4 else 0); a = min(s['fin'], de + 45)
            pris.append(dict(s, debut=de, fin=a, kind=kind))
            if len(pris) >= n_max: break
        for i, p in enumerate(pris):
            f = Path(p['fichier']).name
            if kind == 'audio':
                sat = f.split('_')[1].lower().replace('-', ''); date = f.split('_')[2][4:8]
                p['id'] = f"{sat}-{date}-{int(p['debut'])}s-{int(p['hz'])}"
            else:
                band = '40m' if '7.023' in f else '30m'
                p['id'] = f"hf{band}-{f.split('-')[3][:4]}-{int(p['debut'])}s-{int(p['hz']):+d}"
        out += pris
    json.dump(out, open(RAC / 'liste.json', 'w'), indent=1)
    print(len(out), 'segments', sum(p['fin'] - p['debut'] for p in out), 's')


def tri():
    """Satellites : tous les candidats (≤ 45 s, sans doublon), extraits puis lus par DeepCW large seul ; on garde ceux qui
    donnent au moins 4 mots de 2 lettres ou plus (le reste est de la phonie, de la télémesure ou du bruit)."""
    c = json.load(open(RAC / 'candidats' / 'sat.json'))
    c = [s for s in c if s['fin'] - s['debut'] >= 16]
    c.sort(key=lambda s: -s['snr'])
    pris = []
    for s in c:
        if any(p['fichier'] == s['fichier'] and abs(p['hz'] - s['hz']) < 80 and p['debut'] < s['fin'] and s['debut'] < p['fin'] for p in pris): continue
        pris.append(dict(s, fin=min(s['fin'], s['debut'] + 45), kind='audio'))
    for p in pris:
        f = Path(p['fichier']).name
        p['id'] = f"{f.split('_')[1].lower().replace('-', '')}-{f.split('_')[2][4:8]}{f.split('_')[3][:4]}-{int(p['debut'])}s-{int(p['hz'])}"
    print(len(pris), 'candidats satellite')
    def un(p):
        r = subprocess.run(['nice', '-n', '19', PY, '-I', str(Path(__file__).resolve().parent / 'extrait.py'), p['kind'], p['fichier'], str(p['debut']), str(p['fin']), str(p['hz']), p['id']],
                           capture_output=True, text=True)
        if r.returncode != 0: return None
        e = json.loads(r.stdout)
        t = deepcw(RAC / 'juges' / f"{p['id']}.wav", 'model')
        bons = [w for w in t.split() if len(w) >= 2]
        e['large'] = t
        if len(bons) >= 4: return e
        (RAC / 'clips' / f"{p['id']}.wav").unlink(); (RAC / 'juges' / f"{p['id']}.wav").unlink()
        return None
    with ThreadPoolExecutor(4) as ex: res = [r for r in ex.map(un, pris) if r]
    json.dump(res, open(RAC / 'tri-sat.json', 'w'), indent=1)
    for r in res: print(r['id'], '|', r['large'][:90])


def extrais():
    L = json.load(open(RAC / 'liste.json'))
    def un(p):
        r = subprocess.run(['nice', '-n', '19', PY, '-I', str(Path(__file__).resolve().parent / 'extrait.py'), p['kind'], p['fichier'], str(p['debut']), str(p['fin']), str(p['hz']), p['id']],
                           capture_output=True, text=True)
        return json.loads(r.stdout) if r.returncode == 0 else dict(id=p['id'], erreur=r.stderr[-300:])
    with ThreadPoolExecutor(3) as ex: res = list(ex.map(un, L))
    json.dump(res, open(RAC / 'extraits.json', 'w'), indent=1)
    print(sum('erreur' not in r for r in res), 'extraits')


def deepcw(wav, modele):
    with tempfile.TemporaryDirectory() as d:
        t = Path(d) / 'c.wav'
        subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', str(wav), '-ac', '1', '-ar', '3200', '-sample_fmt', 's16', str(t)], check=True)
        r = subprocess.run(['nice', '-n', '19', PY, str(DEEPCW / 'examples/python/decode_morse.py'), '--model', str(DEEPCW / f'{modele}.onnx'),
                            '--metadata', str(DEEPCW / f'{modele}.onnx.json'), '--wav', str(t)], capture_output=True, text=True,
                           env={**os.environ, 'OMP_NUM_THREADS': '1'})
    return ' '.join(r.stdout.split())


def juge():
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    import regle
    E = [e for e in json.load(open(RAC / 'extraits.json')) if 'erreur' not in e and e['id'].startswith('hf')]
    if (RAC / 'tri-sat.json').exists(): E += json.load(open(RAC / 'tri-sat.json'))
    json.dump(E, open(RAC / 'extraits-tout.json', 'w'), indent=1)
    def un(e):
        w = RAC / 'juges' / f"{e['id']}.wav"
        txt, wpm = regle.regle(str(w), 800.0)
        return e['id'], dict(large=deepcw(w, 'model'), etroit=deepcw(w, 'model_narrow'), regle=txt, wpm=round(wpm, 1))
    with ThreadPoolExecutor(3) as ex: res = dict(ex.map(un, E))
    json.dump(res, open(RAC / 'lectures.json', 'w'), indent=1, ensure_ascii=False)
    for k, v in res.items(): print(k, '|', v['large'][:80], '|', v['regle'][:60])


def aligne(a, b):
    """Pour chaque caractère de a, le caractère de b aligné (ou None), et les insertions de b avant chaque position de a."""
    n, m = len(a), len(b)
    D = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n + 1): D[i][0] = i
    for j in range(m + 1): D[0][j] = j
    for i in range(1, n + 1):
        for j in range(1, m + 1):
            D[i][j] = min(D[i - 1][j] + 1, D[i][j - 1] + 1, D[i - 1][j - 1] + (a[i - 1] != b[j - 1]))
    i, j = n, m; al = [None] * n; ins = [0] * (n + 1)
    while i > 0 or j > 0:
        if i > 0 and j > 0 and D[i][j] == D[i - 1][j - 1] + (a[i - 1] != b[j - 1]): al[i - 1] = b[j - 1]; i -= 1; j -= 1
        elif i > 0 and D[i][j] == D[i - 1][j] + 1: i -= 1
        else: ins[i] += 1; j -= 1
    return al, ins


def accord(mots, autre):
    """Pour chaque mot de `mots` (liste), True si `autre` (texte) en a exactement les lettres au même endroit (espaces ignorés)."""
    a = ''.join(mots); b = autre.replace(' ', '').upper()
    al, ins = aligne(a, b)
    r = []; p = 0
    for w in mots:
        ok = all(al[p + i] == w[i] for i in range(len(w))) and all(ins[p + i] == 0 for i in range(1, len(w)))
        r.append(ok); p += len(w)
    return r


def reference():
    lec = json.load(open(RAC / 'lectures.json'))
    ext = {e['id']: e for e in json.load(open(RAC / 'extraits-tout.json'))}
    clips = []; detail = {}
    st = dict(verifie=0, probable=0, incertain=0)
    for k, v in lec.items():
        mots = v['large'].upper().split()
        if len(mots) < 3: continue
        # Indicatif coupé par DeepCW (« K2 M O », « LZ2P P ») : recollé quand le mot entier est lu ailleurs dans le clip.
        entiers = {w for w in mots if CALL.match(w)}
        i = 0
        while i < len(mots):
            for n in (3, 2):
                if i + n <= len(mots) and ''.join(mots[i:i + n]) in entiers:
                    mots[i:i + n] = [''.join(mots[i:i + n])]; break
            i += 1
        rg = accord(mots, v['regle']); et = accord(mots, v['etroit'])
        ref = []; etat = []
        for w, r, e in zip(mots, rg, et):
            if r: ref.append(w); etat.append('v')
            elif e: ref.append(w); etat.append('p')
            else: ref.append('*'); etat.append('i')
        # jokers consécutifs fusionnés
        ref2 = []
        for w in ref:
            if w == '*' and ref2 and ref2[-1] == '*': continue
            ref2.append(w)
        st['verifie'] += etat.count('v'); st['probable'] += etat.count('p'); st['incertain'] += etat.count('i')
        fiables = [w for w, s in zip(mots, etat) if s in 'vp']
        if len(fiables) < 0.5 * len(mots): continue  # clip trop douteux : écarté
        formes = {w for w in mots if CALL.match(w)}
        LOC = re.compile(r'^[A-R]{2}\d{2}([A-X]{2})?$')
        # indicatif de référence : lu et vérifié (ou probable), ni locator, ni morceau d'un indicatif plus long du clip
        appels = sorted({w for w in fiables if CALL.match(w) and not LOC.match(w) and '73' not in w and not any(w != x and w in x for x in formes)})
        # relecture : une variante à une lettre d'un indicatif plus souvent lu dans le clip n'en est qu'une mauvaise
        # lecture ; fragments relevés à l'écoute du spectre (indicatif coupé au bord du clip)
        def d1(a, b): return lev(a, b) == 1
        appels = [w for w in appels if not any(d1(w, x) and mots.count(x) > mots.count(w) for x in formes)]
        appels = [w for w in appels if w not in FRAGMENTS]
        incertains = sorted(({w for w, s in zip(mots, etat) if s == 'i'} | set(v['etroit'].upper().split()) | formes) - set(appels))
        e = ext[k]
        clips.append(dict(id=k, wav=f'{k}.wav', hz=e['hz'], ref=' '.join(ref2), appels=appels, source=e['source'],
                          neutres=[w for w in incertains if CALL.match(w)]))
        detail[k] = dict(mots=mots, etat=''.join(etat), wpm=v['wpm'], derive_hz=e.get('derive_hz'), large=v['large'], etroit=v['etroit'], regle=v['regle'])
    # Clip du banc d'origine vérifié à la main (fo29-1011-test, 2026-11-08) ; les autres recoupent ceux d'ici.
    clips.append(dict(id='fo29-1011-test', wav='fo29-1011-test.wav', hz=812, ref='VVV G VV TEST SAT VV 29', appels=[], neutres=[],
                      source='FO-29 2026-10-11 20:31:24Z, 66-84 s (banc SatMe, lu à la règle)'))
    import shutil; shutil.copy(os.path.expanduser('~/.satme/banc-cw/fo29-1011-test.wav'), RAC / 'clips' / 'fo29-1011-test.wav')
    json.dump(dict(clips=clips), open(RAC / 'clips' / 'manifeste.json', 'w'), indent=1, ensure_ascii=False)
    json.dump(dict(stats=st, clips=detail), open(RAC / 'reference.json', 'w'), indent=1, ensure_ascii=False)
    car = sum(len(c['ref'].replace('*', '').replace(' ', '')) for c in clips)
    print(len(clips), 'clips gardés ;', st, '; caractères de référence', car, '; indicatifs', sum(len(c['appels']) for c in clips))


if __name__ == '__main__':
    globals()[sys.argv[1]]()
