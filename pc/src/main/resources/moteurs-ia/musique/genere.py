#!/usr/bin/env python3
"""Génère une musique de fond instrumentale avec ACE-Step 1.5 (turbo), en local.
Usage : genere.sh "<prompt>" <secondes> <sortie.wav> [--seed N] [--bpm N] [--cle "C Major"] [--lm]
Refuse de tourner si un passage est en cours ou à moins de 10 min (SatMe-PC, port 8090)."""
import argparse, json, os, sys, time, shutil, subprocess, urllib.request

RACINE = os.path.dirname(os.path.abspath(__file__))
MARGE_S = 600
VRAM_MIN_MIB = 6500

def garde():
    try:
        with urllib.request.urlopen("http://localhost:8090/api/etat", timeout=4) as r:
            e = json.load(r)
    except Exception:
        return  # SatMe-PC arrêté : pas de passage à protéger
    now = time.time() * 1000
    occ = e.get("occupation", {}) or {}
    sat = occ.get("satellite") or {}
    if occ.get("passageEnCours"):
        sys.exit("Refus : un passage est en cours.")
    aos, los = sat.get("aos"), sat.get("los")
    if aos and los and aos - MARGE_S * 1000 <= now <= los + 60000:
        sys.exit("Refus : passage de %s dans %d min (ou en cours)." % (sat.get("nom", "?"), max(0, (aos - now) // 60000)))
    for q in (e.get("passagesSuivi") or []):
        if isinstance(q, dict) and q.get("aos") and q.get("los") and q["aos"] - MARGE_S * 1000 <= now <= q["los"] + 60000:
            sys.exit("Refus : passage suivi (%s) imminent ou en cours." % q.get("nom", "?"))
    deb, fin = occ.get("debut"), occ.get("fin")
    if deb and fin and deb - MARGE_S * 1000 <= now <= fin + 60000:
        sys.exit("Refus : fenêtre d'occupation du poste (%s) en cours ou à moins de 10 min." % (occ.get("raison") or "passage"))
    p = e.get("passage") or {}
    if p.get("aos") and p.get("los") and p["aos"] - MARGE_S * 1000 <= now <= p["los"] + 60000:
        sys.exit("Refus : passage imminent ou en cours.")

def vram_libre():
    try:
        o = subprocess.check_output(["nvidia-smi", "--query-gpu=memory.free", "--format=csv,noheader,nounits"], text=True)
        return int(o.split()[0])
    except Exception:
        return None

def main():
    a = argparse.ArgumentParser()
    a.add_argument("prompt"); a.add_argument("secondes", type=int); a.add_argument("sortie")
    a.add_argument("--seed", type=int, default=-1); a.add_argument("--bpm", type=int, default=None)
    a.add_argument("--cle", default=""); a.add_argument("--lm", action="store_true")
    a.add_argument("--force-passage", action="store_true", help="ignore la garde (déconseillé)")
    x = a.parse_args()
    if not (10 <= x.secondes <= 240):
        sys.exit("Durée : 10 à 240 s")
    if not x.force_passage:
        garde()
    v = vram_libre()
    if v is not None and v < VRAM_MIN_MIB:
        sys.exit("Refus : seulement %d MiB de VRAM libre (il en faut %d)." % (v, VRAM_MIN_MIB))
    os.environ.setdefault("OMP_NUM_THREADS", "4")
    os.environ["HF_HUB_OFFLINE"] = "1"
    os.environ["ACESTEP_CHECKPOINTS_DIR"] = os.path.join(RACINE, "modeles")
    try:
        os.nice(19)
    except Exception:
        pass
    import tempfile, torch, soundfile as sf
    from acestep.handler import AceStepHandler
    from acestep.llm_inference import LLMHandler
    from acestep.inference import GenerationParams, GenerationConfig, generate_music
    t0 = time.time()
    dit = AceStepHandler()
    dit.initialize_service(project_root=os.path.join(RACINE, "projet"), config_path="acestep-v15-turbo",
                           device="cuda", offload_to_cpu=True)
    llm = LLMHandler()
    if x.lm:
        llm.initialize(checkpoint_dir=os.path.join(RACINE, "modeles"), lm_model_path="acestep-5Hz-lm-1.7B",
                       backend="pt", device="cuda", offload_to_cpu=True)
    p = GenerationParams(task_type="text2music", caption=x.prompt, lyrics="[Instrumental]", instrumental=True,
                         duration=x.secondes, bpm=x.bpm, keyscale=x.cle, inference_steps=8, shift=3.0,
                         thinking=x.lm, seed=x.seed)
    cfg = GenerationConfig(batch_size=1, use_random_seed=(x.seed < 0), audio_format="wav")
    tmp = tempfile.mkdtemp(prefix="genere-", dir=RACINE)
    t1 = time.time()
    r = generate_music(dit, llm, p, cfg, save_dir=tmp)
    if not r.success:
        sys.exit("Échec : %s" % r.error)
    src = r.audios[0]["path"]
    os.makedirs(os.path.dirname(os.path.abspath(x.sortie)), exist_ok=True)
    shutil.move(src, x.sortie)
    shutil.rmtree(tmp, ignore_errors=True)
    print(json.dumps({"sortie": x.sortie, "init_s": round(t1 - t0, 1), "generation_s": round(time.time() - t1, 1),
                      "vram_pic_mib": int(torch.cuda.max_memory_allocated() / 2**20), "seed": r.audios[0]["params"].get("seed")}))

if __name__ == "__main__":
    main()
