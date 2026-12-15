#!/bin/bash
# Usage : genere.sh "<prompt>" <secondes> <sortie.wav> [options de genere.py]
D="$(cd "$(dirname "$0")" && pwd)"
export OMP_THREAD_LIMIT=1 TOKENIZERS_PARALLELISM=false
exec nice -n 19 ionice -c3 "$D/venv/bin/python" -I "$D/genere.py" "$@"
