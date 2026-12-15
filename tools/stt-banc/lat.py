import sys, time, os
import numpy as np
sys.path.insert(0, '.')
import banc_halluc as b, satme_phonie as p
from faster_whisper import WhisperModel
mod = os.path.expanduser('~/.tellusme/stt/modeles')
clips = [b.lis_wav(f) for f in sys.argv[1:]]
# concatenate to make ~ 10 s and ~ 20 s overs
def over(n):
    x = np.concatenate(clips * 3)[: n * 16000]; return x
res = {}
for nom, depot, ct in [("turbo f16","mobiuslabsgmbh/faster-whisper-large-v3-turbo","float16"),("turbo int8f16","mobiuslabsgmbh/faster-whisper-large-v3-turbo","int8_float16"),("large-v3 f16","Systran/faster-whisper-large-v3","float16")]:
    t=time.time(); m = WhisperModel(depot, device="cuda", compute_type=ct, download_root=mod, local_files_only=True); ch=time.time()-t
    mots = p.a_mots_cles(m)
    print(f"== {nom} chargé {ch:.1f}s", flush=True)
    for beam in (5, 2, 1):
        for dur in (6, 12):
            x = over(dur)
            # warm
            list(m.transcribe(x, beam_size=beam, vad_filter=True, condition_on_previous_text=False)[0])
            ts=[]
            for _ in range(3):
                t=time.time(); segs=list(m.transcribe(x, beam_size=beam, vad_filter=True, condition_on_previous_text=False, vad_parameters={"min_silence_duration_ms":500})[0]); ts.append(time.time()-t)
            txt=" ".join(s.text.strip() for s in segs)
            print(f"  {nom} beam={beam} {dur}s : {min(ts):.2f}s (med {sorted(ts)[1]:.2f})  mots={len(txt.split())}", flush=True)
    del m
