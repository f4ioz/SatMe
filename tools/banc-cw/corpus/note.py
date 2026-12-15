#!/usr/bin/env python3
"""Note les lectures du banc Kotlin (build/reports/banc-cw/corpus.json) contre la référence du corpus (clips/manifeste.json).

Joker « * » de la référence : un mot incertain ; il absorbe zéro ou plusieurs caractères hors espace de l'hypothèse
sans coût et ne compte pas dans le nombre de caractères. CER avec espaces, CER sans espaces, indicatifs retrouvés,
faux indicatifs (forme d'indicatif, ni dans les indicatifs de la référence ni parmi les lectures incertaines),
indicatifs « validés » par la vérification du skimmer (justes / faux).
usage : note.py corpus.json [manifeste.json] [--par-clip] [--groupes]
"""
import os, json, re, sys
from collections import OrderedDict
from pathlib import Path

RAC = Path(os.environ.get('CW_CORPUS', os.path.expanduser('~/lecture-autres/cw-corpus')))
CALL = re.compile(r'^(?=.*\d)(?=.*[A-Z])[A-Z0-9]{1,3}\d[A-Z]{1,4}$')
MOTS = {'CQ', 'DE', 'TU', 'TEST', '5NN', '599', 'QRZ', 'PSE', 'UR', 'RST', 'BK', 'QSL', 'TNX', 'FB', 'OM', 'GM', 'GE', 'GA', 'ES', 'HR', 'NAME', 'QTH', 'SK', 'KN', 'AR', '73'}


def dist(ref, hyp):
    """Distance d'édition caractère par caractère avec jokers dans ref."""
    n, m = len(ref), len(hyp)
    prev = list(range(m + 1))
    for i in range(1, n + 1):
        r = ref[i - 1]
        cur = [0] * (m + 1)
        if r == '*':
            cur[0] = prev[0]
            for j in range(1, m + 1):
                cur[j] = min(prev[j], cur[j - 1] if hyp[j - 1] != ' ' else cur[j - 1] + 1)
        else:
            cur[0] = prev[0] + 1
            for j in range(1, m + 1):
                cur[j] = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (r != hyp[j - 1]))
        prev = cur
    return prev[m]


def mesure(hyp, c, valides):
    ref = c['ref']
    h = ' '.join(hyp.split())
    car = sum(len(w) for w in ref.split() if w != '*') + max(0, len([w for w in ref.split() if w != '*']) - 1)
    ce = dist(ref, h)
    cs = dist(ref.replace(' ', ''), h.replace(' ', ''))
    cs_n = sum(len(w) for w in ref.split() if w != '*')
    mots = set(h.split())
    appels = c['appels']
    neutres = set(c.get('neutres', []))
    faux = sorted(w for w in mots if CALL.match(w) and w not in appels and w not in neutres and w not in MOTS)
    return dict(ce=ce, c=car, cs=cs, cs_n=cs_n, ap=sum(a in mots for a in appels), a=len(appels), faux=len(faux),
                vok=sum(a in valides for a in appels), vfaux=sum(1 for v in valides if v not in appels and v not in neutres), lfaux=faux)


def groupe(cid):
    return 'satellite' if not cid.startswith('hf') else 'HF'


def main():
    res = json.load(open(sys.argv[1]))
    man = {c['id']: c for c in json.load(open(sys.argv[2] if len(sys.argv) > 2 and not sys.argv[2].startswith('--') else RAC / 'clips/manifeste.json'))['clips']}
    par_clip = '--par-clip' in sys.argv
    dec = ['neuronal faisceau', 'neuronal glouton'] + (['rapide', 'fin'] if '--tous' in sys.argv else [])
    print(f"{'variante':22s} {'lecteur':18s} {'CER':>6s} {'sans esp':>8s} {'indic.':>8s} {'faux':>5s} {'valid.':>7s} {'fx val':>6s} {'CPU/s':>6s}")
    for var, v in res.items():
        for d in dec:
            for g in (['tout', 'satellite', 'HF'] if '--groupes' in sys.argv else ['tout']):
                T = dict(ce=0, c=0, cs=0, cs_n=0, ap=0, a=0, faux=0, vok=0, vfaux=0)
                for cid, r in v['clips'].items():
                    if cid not in man or (g != 'tout' and groupe(cid) != g): continue
                    m = mesure(r[d], man[cid], set(r.get('valides ' + d, [])))
                    for k in T: T[k] += m[k]
                    if par_clip and var == 'base' and d == 'neuronal faisceau':
                        print(f"   {cid:28s} CER {100*m['ce']/max(1,m['c']):5.1f}  {m['lfaux']}\n      ref {man[cid]['ref'][:110]}\n      hyp {r[d][:110]}")
                lab = d if g == 'tout' else f"{d[:10]} {g}"
                print(f"{var:22s} {lab:18s} {100*T['ce']/max(1,T['c']):5.1f}% {100*T['cs']/max(1,T['cs_n']):7.1f}% {T['ap']:3d}/{T['a']:<3d} {T['faux']:5d} {T['vok']:3d}/{T['a']:<3d} {T['vfaux']:6d} {v['cpu_par_s']:6.3f}")


if __name__ == '__main__':
    main()
