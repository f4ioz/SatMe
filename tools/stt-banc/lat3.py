import sys, time, os
sys.path.insert(0, '.')
import numpy as np, banc_halluc as b, satme_phonie as p
from faster_whisper import WhisperModel
m = WhisperModel("mobiuslabsgmbh/faster-whisper-large-v3-turbo", device="cuda", compute_type="float16", download_root=os.path.expanduser('~/.tellusme/stt/modeles'), local_files_only=True)
mots = p.a_mots_cles(m)
fs = {n: b.lis_wav(os.path.expanduser(f'~/SatMe-atelier/wt/essais-cwstt/corpus/{n}.wav')) for n in ("v1","v2","v3","v4")}
def run(x, ent, n=4):
    p.transcrit_audio(m, x, ent, mots); ts=[]
    for _ in range(n):
        t=time.time(); segs, info, det = p.transcrit_audio(m, x, ent, mots); ts.append(time.time()-t)
    return min(ts), " ".join(s.text.strip() for s in segs), info.language if info else "", det
for n, x in fs.items():
    lang = "fr" if n=="v4" else "en"
    for nom, ent in [("auto, sans garde", {"sans_garde_voix": True}), ("auto, gardes", {}), (f"supposée ~{lang}", {"langue": "~"+lang}), ("supposée fausse", {"langue": "~fr" if lang=="en" else "~en"})]:
        t, txt, l, det = run(x, ent)
        print(f"{n} {len(x)/16000:4.1f}s {nom:18s} {t:.2f}s lang={l} refaite={det.get('langue_supposee_refaite',False)} | {txt[:60]}")
