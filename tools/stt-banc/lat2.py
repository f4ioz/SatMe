import sys, time, os
import numpy as np
sys.path.insert(0, '.')
import banc_halluc as b, satme_phonie as p
from faster_whisper import WhisperModel
mod = os.path.expanduser('~/.tellusme/stt/modeles')
x = np.concatenate([b.lis_wav(f) for f in sys.argv[1:]])[:12*16000]
m = WhisperModel("mobiuslabsgmbh/faster-whisper-large-v3-turbo", device="cuda", compute_type="float16", download_root=mod, local_files_only=True)
def T(f, n=4):
    f(); ts=[]
    for _ in range(n):
        t=time.time(); f(); ts.append(time.time()-t)
    return min(ts)
print("avec VAD   %.2f" % T(lambda: list(m.transcribe(x, beam_size=5, vad_filter=True, condition_on_previous_text=False)[0])))
print("sans VAD   %.2f" % T(lambda: list(m.transcribe(x, beam_size=5, vad_filter=False, condition_on_previous_text=False)[0])))
print("langue fixée (en), sans VAD %.2f" % T(lambda: list(m.transcribe(x, beam_size=5, vad_filter=False, language='en', condition_on_previous_text=False)[0])))
print("langue fixée, VAD %.2f" % T(lambda: list(m.transcribe(x, beam_size=5, vad_filter=True, language='en', condition_on_previous_text=False)[0])))
# VAD alone
from faster_whisper.vad import get_speech_timestamps, VadOptions
print("VAD seul   %.2f" % T(lambda: get_speech_timestamps(x, VadOptions(min_silence_duration_ms=500))))
# translation
tr = p.Traducteur(os.path.expanduser('~/.tellusme/stt/traduction'), "cuda")
print("paires", sorted(p.paires_installees(os.path.expanduser('~/.tellusme/stt/traduction'))))
txt = ["Hello from Poland. My name is Dominique. Thank you for the contact, I copy you five nine, and my QTH is Warsaw. Seventy three."]
t=time.time(); r=tr.traduit(txt,"en","fr"); print("traduction (1er appel, charge) %.2f"%(time.time()-t), r)
print("traduction chaude %.2f" % T(lambda: tr.traduit(txt,"en","fr")))
