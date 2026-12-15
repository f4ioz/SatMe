#!/bin/bash
# Usage : genere.sh "<prompt>" <largeur> <hauteur> <sortie.png> [--seed N] [--etapes N]
D="$(cd "$(dirname "$0")" && pwd)"
export OMP_NUM_THREADS=4 TOKENIZERS_PARALLELISM=false
exec nice -n 19 ionice -c3 "$D/venv/bin/python" -I "$D/genere.py" "$@"
