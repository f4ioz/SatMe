#!/usr/bin/env python3
"""Génère une illustration avec FLUX.1-schnell (Apache-2.0, quantifié GGUF Q4_K_S), en local, hors-ligne.
Usage : genere.sh "<prompt>" <largeur> <hauteur> <sortie.png> [--seed N] [--etapes 4] [--negatif ...]
Refuse de tourner si un passage est en cours ou à moins de 10 min (SatMe-PC, port 8090) ou si la VRAM libre est insuffisante."""
import argparse, json, os, sys, time, subprocess, urllib.request

RACINE = os.path.dirname(os.path.abspath(__file__))
MARGE_S = 600
VRAM_MIN_MIB = 8500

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
    a.add_argument("prompt"); a.add_argument("largeur", type=int); a.add_argument("hauteur", type=int); a.add_argument("sortie")
    a.add_argument("--seed", type=int, default=-1); a.add_argument("--etapes", type=int, default=4)
    a.add_argument("--force-passage", action="store_true", help="ignore la garde (déconseillé)")
    a.add_argument("--sans-vram", action="store_true", help="ignore le test de VRAM libre")
    x = a.parse_args()
    if not (256 <= x.largeur <= 1536 and 256 <= x.hauteur <= 1536):
        sys.exit("Taille : 256 à 1536 pixels par côté")
    w, h = x.largeur // 16 * 16, x.hauteur // 16 * 16
    if not x.force_passage:
        garde()
    v = vram_libre()
    if not x.sans_vram and v is not None and v < VRAM_MIN_MIB:
        sys.exit("Refus : seulement %d MiB de VRAM libre (il en faut %d)." % (v, VRAM_MIN_MIB))
    os.environ["HF_HUB_OFFLINE"] = "1"
    os.environ.setdefault("OMP_NUM_THREADS", "4")
    try:
        os.nice(19)
    except Exception:
        pass
    import torch, gc
    from transformers import CLIPTextModel, CLIPTextConfig, T5EncoderModel, T5Config, CLIPTokenizer, T5TokenizerFast
    from safetensors.torch import load_file
    from diffusers import FluxPipeline, FluxTransformer2DModel, AutoencoderKL, GGUFQuantizationConfig
    cfg = os.path.join(RACINE, "configs"); mod = os.path.join(RACINE, "modeles")
    seed = x.seed if x.seed >= 0 else int.from_bytes(os.urandom(3), "big")
    bf = torch.bfloat16
    t0 = time.time()
    # 1) encodage du texte sur le processeur (CLIP-L + T5-XXL fp8 remonté en bf16) : n'occupe pas la VRAM
    with torch.device("meta"):
        clip = CLIPTextModel(CLIPTextConfig.from_pretrained(os.path.join(cfg, "text_encoder")))
        t5 = T5EncoderModel(T5Config.from_pretrained(os.path.join(cfg, "text_encoder_2")))
    for m, f in ((clip, "clip_l.safetensors"), (t5, "t5xxl_fp8_e4m3fn.safetensors")):
        sd = {k: t.to(bf) for k, t in load_file(os.path.join(mod, f)).items()}
        r = m.load_state_dict(sd, strict=False, assign=True)
        if f.startswith("t5") and "encoder.embed_tokens.weight" in r.missing_keys:
            m.encoder.embed_tokens.weight = m.shared.weight
        m.to(bf).eval()
    # tampons non persistants (position_ids) recréés
    if hasattr(clip.text_model.embeddings, "position_ids"):
        clip.text_model.embeddings.position_ids = torch.arange(77).unsqueeze(0)
    tok1 = CLIPTokenizer.from_pretrained(os.path.join(cfg, "tokenizer"))
    tok2 = T5TokenizerFast.from_pretrained(os.path.join(cfg, "tokenizer_2"))
    pe = FluxPipeline(scheduler=None, vae=None, text_encoder=clip, tokenizer=tok1, text_encoder_2=t5, tokenizer_2=tok2, transformer=None)
    with torch.no_grad():
        emb, pooled, _ = pe.encode_prompt(prompt=x.prompt, prompt_2=None, device="cpu", max_sequence_length=256)
    del pe, clip, t5, sd; gc.collect()
    t1 = time.time()
    # 2) transformer GGUF Q4_K_S + VAE sur la carte
    tr = FluxTransformer2DModel.from_single_file(os.path.join(mod, "flux1-schnell-Q4_K_S.gguf"),
            quantization_config=GGUFQuantizationConfig(compute_dtype=bf), torch_dtype=bf, config=cfg, subfolder="transformer")
    vae = AutoencoderKL.from_single_file(os.path.join(mod, "flux_ae.safetensors"), config=cfg, subfolder="vae", torch_dtype=bf)
    from diffusers import FlowMatchEulerDiscreteScheduler
    sch = FlowMatchEulerDiscreteScheduler.from_pretrained(os.path.join(cfg, "scheduler"))
    pipe = FluxPipeline(scheduler=sch, vae=vae, text_encoder=None, tokenizer=None, text_encoder_2=None, tokenizer_2=None, transformer=tr)
    pipe.enable_model_cpu_offload()
    pipe.vae.enable_tiling()
    t2 = time.time()
    g = torch.Generator("cpu").manual_seed(seed)
    img = pipe(prompt_embeds=emb.to("cuda", bf), pooled_prompt_embeds=pooled.to("cuda", bf), height=h, width=w,
               num_inference_steps=x.etapes, guidance_scale=0.0, generator=g).images[0]
    os.makedirs(os.path.dirname(os.path.abspath(x.sortie)), exist_ok=True)
    img.save(x.sortie)
    print(json.dumps({"sortie": x.sortie, "largeur": w, "hauteur": h, "seed": seed, "texte_s": round(t1 - t0, 1),
                      "chargement_s": round(t2 - t1, 1), "generation_s": round(time.time() - t2, 1),
                      "vram_pic_mib": int(torch.cuda.max_memory_allocated() / 2**20)}))

if __name__ == "__main__":
    main()
