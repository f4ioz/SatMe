# SatMe — amateur radio satellite tracking
# Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
# SPDX-License-Identifier: GPL-2.0-or-later
#
# Free software under the GNU GPL, version 2 or later. Without any warranty.
# The full licence text is in the LICENSE file.
"""
SatMe-PC's speech-to-text helper (« Phonie → texte »), on faster-whisper.

Started by SatMe-PC as a long-lived child process, only when the user turns
the feature on. Reads frames on stdin, writes one JSON object per line on
stdout (see fr.f4ioz.satcombo.phonie.ProtocolePhonie):

  in : [u32 BE header length][header JSON][u32 BE PCM length][PCM s16le 16 kHz mono]
  out: {"pret":true,...} once the model is loaded, then {"id":..,"segments":[..]} per frame.

Ham radio's words: the header's "prompt" goes to Whisper as its initial_prompt
and "mots" as its hotwords (faster-whisper 1.0 and later; left out on an older
one), both written by SatMe (fr.f4ioz.satcombo.phonie.LangageOm), which also
rewrites the text afterwards. Nothing heard is ever an order: text only.

Translation: the header's "cible" (a language code) translates the text
heard into it, offline, with Argos Translate's language packages (OPUS-MT
models run by CTranslate2, read with sentencepiece), through English when
no direct pair exists. An empty "cible" (or "whisper") keeps Whisper's own
« translate » task (English only, large-v3).

Other uses:
  --traduction-seule   the same frames, the "traduis" ones only, without Whisper (nothing loaded but the language pairs, on the
                       processor): « Traduction parlée » translates a phrase while the recogniser writes the next one
  --verifie            what is installed (imports, CUDA, models, language pairs present), then exit
  --telecharge         download the model into --modeles, with progress lines, then exit
  --installe-traduction --paires pl_en,en_fr
                       download those language pairs (Argos Translate's index) into --traduction, then exit

A frame whose header says "tache":"traduis" carries no sound: its "textes" are translated from "de" into
"cible", each on its own (the subtitles' lines), answered {"id":..,"traductions":[..],"langue_cible":".."}.

Never downloads anything unless --telecharge or --installe-traduction is given.
"""
import glob
import json
import os
import re
import shutil
import struct
import sys
import threading
import time
import zipfile


def bibliotheques_nvidia():
    """The NVIDIA libraries installed by pip (nvidia-cublas-cu12, nvidia-cudnn-cu12): their folders."""
    import site
    import sysconfig
    racines = set()
    for cle in ("purelib", "platlib"):
        p = sysconfig.get_paths().get(cle)
        if p:
            racines.add(p)
    try:
        racines.update(site.getsitepackages())
    except Exception:
        pass
    dossiers = []
    for r in racines:
        for sous in ("lib", "bin"):
            dossiers += glob.glob(os.path.join(r, "nvidia", "*", sous))
    return sorted(set(d for d in dossiers if os.path.isdir(d)))


def prepare_nvidia():
    """Makes pip's NVIDIA libraries findable: DLL folders on Windows, LD_LIBRARY_PATH (re-exec) on Linux."""
    dossiers = bibliotheques_nvidia()
    if not dossiers:
        return
    if os.name == "nt":
        for d in dossiers:
            try:
                os.add_dll_directory(d)
            except Exception:
                pass
        os.environ["PATH"] = os.pathsep.join(dossiers + [os.environ.get("PATH", "")])
        return
    if sys.platform == "darwin":
        return
    actuel = os.environ.get("LD_LIBRARY_PATH", "")
    if all(d in actuel.split(":") for d in dossiers) or os.environ.get("SATME_PHONIE_REEXEC") == "1":
        return
    # The loader reads LD_LIBRARY_PATH only at start: the same program again, with it set.
    os.environ["LD_LIBRARY_PATH"] = ":".join(dossiers + ([actuel] if actuel else []))
    os.environ["SATME_PHONIE_REEXEC"] = "1"
    sys.stdout.flush()
    os.execv(sys.executable, [sys.executable] + sys.argv)


def arguments():
    a = {"modele": "large-v3", "modeles": None, "calcul": "auto", "verifie": False, "telecharge": False,
         "traduction": None, "paires": "", "installe-traduction": False, "traduction-seule": False}
    i = 1
    while i < len(sys.argv):
        x = sys.argv[i]
        if x in ("--modele", "--modeles", "--calcul", "--traduction", "--paires") and i + 1 < len(sys.argv):
            a[x[2:]] = sys.argv[i + 1]
            i += 1
        elif x == "--verifie":
            a["verifie"] = True
        elif x == "--telecharge":
            a["telecharge"] = True
        elif x == "--installe-traduction":
            a["installe-traduction"] = True
        elif x == "--traduction-seule":
            a["traduction-seule"] = True
        i += 1
    if not a["traduction"]:
        # Beside the models: stt/traduction.
        a["traduction"] = os.path.join(os.path.dirname(os.path.abspath(a["modeles"] or "modeles")), "traduction")
    return a


_sortie = sys.stdout


def isole_sortie():
    """stdout carries only our lines: whatever a library prints goes to stderr."""
    global _sortie
    _sortie = os.fdopen(os.dup(1), "w", encoding="utf-8", buffering=1)
    os.dup2(2, 1)
    sys.stdout = sys.stderr


def dit(obj):
    _sortie.write(json.dumps(obj, ensure_ascii=False) + "\n")
    _sortie.flush()


MODELES = ("large-v3", "turbo", "medium", "small")


def present(nom, modeles):
    from faster_whisper.utils import download_model
    try:
        download_model(nom, local_files_only=True, cache_dir=modeles)
        return True
    except Exception:
        return False


def verifie(a):
    r = {"ok": False, "python": sys.version.split()[0]}
    try:
        import faster_whisper
        r["faster_whisper"] = getattr(faster_whisper, "__version__", "?")
    except Exception as e:
        r["erreur"] = "faster-whisper absent : " + str(e)
        dit(r)
        return
    try:
        import ctranslate2
        r["cuda"] = ctranslate2.get_cuda_device_count()
    except Exception as e:
        r["cuda"] = 0
        r["cuda_erreur"] = str(e)
    r["nvidia"] = len(bibliotheques_nvidia()) > 0
    try:
        from faster_whisper import WhisperModel
        r["mots_cles"] = a_mots_cles(WhisperModel)
    except Exception:
        r["mots_cles"] = False
    r["modeles"] = [m for m in MODELES if present(m, a["modeles"])]
    r["traduction"] = verifie_traduction(a)
    r["ok"] = True
    dit(r)


# ---------------------------------------------------------------------- translation (Argos Translate's packages)

INDEX_ARGOS = "https://raw.githubusercontent.com/argosopentech/argospm-index/main/index.json"
# Whisper's codes that Argos names otherwise.
CODES_ARGOS = {"no": "nb", "jw": "jv"}


def paires_installees(dossier):
    """The pairs unpacked in [dossier]: {"pl_en": path}."""
    r = {}
    if not dossier or not os.path.isdir(dossier):
        return r
    for n in sorted(os.listdir(dossier)):
        d = os.path.join(dossier, n)
        if re.fullmatch(r"[a-z]{2,3}_[a-z]{2,3}", n) and os.path.isfile(os.path.join(d, "model", "model.bin")) \
                and (os.path.isfile(os.path.join(d, "sentencepiece.model")) or os.path.isfile(os.path.join(d, "bpe.model"))):
            r[n] = d
    return r


def verifie_traduction(a):
    r = {"paires": sorted(paires_installees(a["traduction"])), "dossier": a["traduction"]}
    try:
        import sentencepiece
        r["sentencepiece"] = getattr(sentencepiece, "__version__", "?")
    except Exception:
        r["sentencepiece"] = ""
    return r


def chemin_traduction(de, vers, paires):
    """The pairs to chain from [de] to [vers]: direct, else through English; None when one is missing."""
    de = CODES_ARGOS.get(de, de)
    if de == vers:
        return []
    if de + "_" + vers in paires:
        return [de + "_" + vers]
    if de != "en" and vers != "en" and de + "_en" in paires and "en_" + vers in paires:
        return [de + "_en", "en_" + vers]
    return None


class DecoupeBpe:
    """The packages cut by BPE codes (bpe.model, « @@ » joins): Moses words, then the codes; and back."""

    def __init__(self, codes, de, vers):
        from sacremoses import MosesTokenizer, MosesDetokenizer
        from subword_nmt.apply_bpe import BPE
        with open(codes, encoding="utf-8") as f:
            self.bpe = BPE(f, separator="@@")
        self.mots = MosesTokenizer(lang=de)
        self.texte = MosesDetokenizer(lang=vers)

    def encode(self, x, out_type=str):
        return self.bpe.process_line(self.mots.tokenize(x, return_str=True, escape=False)).split()

    def decode_pieces(self, jetons):
        return self.texte.detokenize(" ".join(jetons).replace("@@ ", "").replace("@@", "").split())


class Traducteur:
    """Argos Translate's packages, read directly: sentencepiece (or BPE codes) in, CTranslate2, the same out."""

    def __init__(self, dossier, calcul):
        self.dossier = dossier
        self.calcul = calcul
        self.charges = {}

    def paire(self, nom):
        p = self.charges.get(nom)
        if p is not None:
            return p
        import ctranslate2
        import sentencepiece
        d = os.path.join(self.dossier, nom)
        meta = {}
        try:
            with open(os.path.join(d, "metadata.json"), encoding="utf-8") as f:
                meta = json.load(f)
        except Exception:
            pass
        if os.path.isfile(os.path.join(d, "sentencepiece.model")):
            sp = sentencepiece.SentencePieceProcessor(model_file=os.path.join(d, "sentencepiece.model"))
        else:
            de, _, vers = nom.partition("_")
            sp = DecoupeBpe(os.path.join(d, "bpe.model"), de, vers)
        essais = ([("cuda", "int8_float16")] if self.calcul == "cuda" else []) + [("cpu", "int8")]
        tr, raison = None, ""
        for calcul, type_ in essais:
            try:
                tr = ctranslate2.Translator(os.path.join(d, "model"), device=calcul, compute_type=type_)
                break
            except Exception as e:
                raison = str(e)
        if tr is None:
            raise RuntimeError("paire " + nom + " illisible : " + raison)
        p = (sp, tr, meta.get("target_prefix", ""))
        self.charges[nom] = p
        return p

    def une_etape(self, nom, phrases):
        sp, tr, prefixe = self.paire(nom)
        vides = [i for i, x in enumerate(phrases) if not x.strip()]
        if vides:
            # An empty sentence (dropped as a loop at the first step) stays empty.
            pleins = [x for x in phrases if x.strip()]
            fait = iter(self.une_etape(nom, pleins) if pleins else [])
            return [next(fait) if x.strip() else "" for x in phrases]
        jetons = [sp.encode(x, out_type=str) for x in phrases]
        # A translation never runs away: its length is bounded by the sentence's, and it may not loop (repetition_penalty, no_repeat_ngram_size).
        r = tr.translate_batch(jetons, target_prefix=[[prefixe]] * len(jetons) if prefixe else None,
                               replace_unknowns=True, beam_size=4, num_hypotheses=1, length_penalty=0.2,
                               max_decoding_length=max(24, 3 * max(len(j) for j in jetons) + 8),
                               repetition_penalty=1.15, no_repeat_ngram_size=4)
        sortie = []
        for x, source in zip(r, phrases):
            t = sp.decode_pieces(x.hypotheses[0]).replace("▁", " ")
            if prefixe and t.startswith(prefixe):
                t = t[len(prefixe):]
            t = t.strip()
            # Still a loop, or far longer than what was said: not given (the heard text is shown, the translation is left empty).
            if len(t) > 3 * len(source) + 30 or repetitif(t):
                t = ""
            sortie.append(t)
        return sortie

    def traduit(self, textes, de, vers):
        """[textes] (one per segment) from [de] to [vers]: one translation each; LookupError when a pair is missing."""
        chemin = chemin_traduction(de, vers, paires_installees(self.dossier))
        if chemin is None:
            raise LookupError(de + " → " + vers)
        # Each segment cut into sentences: the models learnt on sentences.
        phrases, index = [], []
        for i, t in enumerate(textes):
            t = glossaire_avant(t, de)
            for ph in re.split(r"(?<=[.!?…])\s+", t.strip()):
                if ph.strip():
                    phrases.append(ph.strip())
                    index.append(i)
        for nom in chemin:
            if phrases:
                phrases = self.une_etape(nom, phrases)
        sortie = [[] for _ in textes]
        for i, m in zip(index, phrases):
            sortie[i].append(m)
        return [glossaire_apres(" ".join(x).strip(), vers) for x in sortie]


# Ham radio's own words, which a general translator takes literally ("ham" = jambon): the English put in plain words before
# the translation, and the French put right after it.
EN_AVANT = [
    (re.compile(r"\bham[\s\-]?radio\b", re.I), "amateur radio"),
    (re.compile(r"\bham[\s\-]?operators?\b", re.I), "amateur radio operator"),
    (re.compile(r"\bhams\b", re.I), "amateur radio operators"),
]
FR_APRES = [
    (re.compile(r"\bla\s+radio[\s\-]+(?:de[\s\-]+)?jambons?\b", re.I), lambda m: m.group(0)[:2] + " radio amateur"),
    (re.compile(r"\bradio[\s\-]+(?:de[\s\-]+)?jambons?\b", re.I), "radioamateur"),
    (re.compile(r"\bjambons?[\s\-]+(?:de[\s\-]+)?radio\b", re.I), lambda m: "radioamateur" + ("s" if m.group(0).lower().split()[0].rstrip("-").endswith("s") else "")),
]


def glossaire_avant(t, de):
    if de == "en":
        for motif, vers in EN_AVANT:
            t = motif.sub(vers, t)
    return t


def glossaire_apres(t, vers):
    if vers == "fr":
        for motif, par in FR_APRES:
            t = motif.sub(par, t)
    return t


def ouvre(url):
    import urllib.request
    # Python's default agent is refused by the packages' host.
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "SatMe-PC (satme_phonie.py)"}), timeout=60)


def telecharge_url(url, chemin, etiquette):
    tmp = chemin + ".part"
    with ouvre(url) as r, open(tmp, "wb") as f:
        total = int(r.headers.get("Content-Length") or 0)
        lu, dernier = 0, 0.0
        while True:
            b = r.read(1 << 16)
            if not b:
                break
            f.write(b)
            lu += len(b)
            if time.time() - dernier > 1.0:
                dernier = time.time()
                dit({"progres": etiquette, "mo": round(lu / 1e6, 1), "total": round(total / 1e6, 1)})
    os.replace(tmp, chemin)


def deballe(archive, cible):
    """An .argosmodel (a zip, one top folder) unpacked into [cible], without stanza's files (not used here)."""
    tmp = cible + ".tmp"
    shutil.rmtree(tmp, ignore_errors=True)
    with zipfile.ZipFile(archive) as z:
        for info in z.infolist():
            parties = info.filename.split("/", 1)
            if len(parties) < 2 or not parties[1] or parties[1].startswith("stanza/") or ".." in parties[1].split("/"):
                continue
            dest = os.path.join(tmp, parties[1])
            if info.is_dir():
                os.makedirs(dest, exist_ok=True)
                continue
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            with z.open(info) as src, open(dest, "wb") as out:
                shutil.copyfileobj(src, out)
    decoupe = os.path.isfile(os.path.join(tmp, "sentencepiece.model")) or os.path.isfile(os.path.join(tmp, "bpe.model"))
    if not decoupe or not os.path.isfile(os.path.join(tmp, "model", "model.bin")):
        shutil.rmtree(tmp, ignore_errors=True)
        raise RuntimeError("format non pris en charge (ni sentencepiece.model ni bpe.model)")
    shutil.rmtree(cible, ignore_errors=True)
    os.replace(tmp, cible)


def installe_traduction(a):
    """Downloads the pairs asked (--paires pl_en,en_fr) listed by Argos Translate's index, unpacked into --traduction."""
    dossier = a["traduction"]
    os.makedirs(dossier, exist_ok=True)
    voulues = [p for p in a["paires"].split(",") if re.fullmatch(r"[a-z]{2,3}_[a-z]{2,3}", p)]
    try:
        with ouvre(INDEX_ARGOS) as r:
            index = json.loads(r.read().decode("utf-8"))
        with open(os.path.join(dossier, "index.json"), "w", encoding="utf-8") as f:
            json.dump(index, f)
    except Exception as e:
        dit({"erreur": "index des paires de langues illisible : " + str(e), "fatal": True})
        sys.exit(2)
    offertes = {p["from_code"] + "_" + p["to_code"]: p for p in index if p.get("links")}
    deja = paires_installees(dossier)
    absentes = [p for p in voulues if p not in offertes]
    echecs = []
    for nom in voulues:
        if nom in deja or nom not in offertes:
            continue
        archive = os.path.join(dossier, nom + ".argosmodel")
        try:
            liens, raison = offertes[nom]["links"], ""
            for i, lien in enumerate(liens):
                try:
                    telecharge_url(lien, archive, nom.replace("_", " → "))
                    break
                except Exception as e:
                    raison = str(e)
                    if i == len(liens) - 1:
                        raise RuntimeError("téléchargement impossible : " + raison)
            deballe(archive, os.path.join(dossier, nom))
            dit({"paire": nom, "mo": round(taille(os.path.join(dossier, nom)) / 1e6, 1)})
        except Exception as e:
            # One pair failing does not stop the others.
            echecs.append(nom)
            dit({"erreur": "paire " + nom + " : " + str(e)})
        finally:
            for f in (archive, archive + ".part"):
                try:
                    os.remove(f)
                except OSError:
                    pass
    dit({"fini": True, "paires": sorted(paires_installees(dossier)), "absentes": absentes, "echecs": echecs,
         "mo": round(taille(dossier) / 1e6, 1)})
    if echecs:
        sys.exit(2)


def taille(d):
    t = 0
    for racine, _, fichiers in os.walk(d):
        for f in fichiers:
            try:
                t += os.path.getsize(os.path.join(racine, f))
            except OSError:
                pass
    return t


def telecharge(a):
    from faster_whisper.utils import download_model
    os.makedirs(a["modeles"] or ".", exist_ok=True)
    fini = threading.Event()

    def progres():
        while not fini.wait(2.0):
            dit({"progres": "modèle " + a["modele"], "mo": round(taille(a["modeles"] or ".") / 1e6, 1)})

    threading.Thread(target=progres, daemon=True).start()
    try:
        download_model(a["modele"], cache_dir=a["modeles"])
        fini.set()
        dit({"fini": True, "modele": a["modele"], "mo": round(taille(a["modeles"] or ".") / 1e6, 1)})
    except Exception as e:
        fini.set()
        dit({"erreur": "téléchargement du modèle impossible : " + str(e), "fatal": True})
        sys.exit(2)


def charge(a):
    from faster_whisper import WhisperModel
    import numpy as np
    repli = ""
    essais = []
    if a["calcul"] in ("auto", "cuda"):
        try:
            import ctranslate2
            if ctranslate2.get_cuda_device_count() > 0:
                essais.append(("cuda", "float16"))
            elif a["calcul"] == "cuda":
                repli = "aucune carte NVIDIA vue par CUDA"
        except Exception as e:
            repli = str(e)
    if a["calcul"] != "cuda" or not essais:
        essais.append(("cpu", "int8"))
    t = time.time()
    for calcul, type_ in essais:
        try:
            m = WhisperModel(a["modele"], device=calcul, compute_type=type_, download_root=a["modeles"], local_files_only=True)
            # One second of silence: a missing CUDA library shows now, not on the first over.
            list(m.transcribe(np.zeros(16000, dtype=np.float32), beam_size=1, vad_filter=False)[0])
            return m, calcul, type_, time.time() - t, repli
        except Exception as e:
            texte = str(e)
            if "local_files_only" in texte or "snapshot" in texte.lower() or "Cannot find" in texte or "not found" in texte.lower():
                raise RuntimeError("modèle « " + a["modele"] + " » absent : Réglages › Phonie → texte › Installer le moteur")
            repli = calcul + " : " + texte
    raise RuntimeError("chargement impossible (" + repli + ")")


def options_vocabulaire(entete, mots_cles):
    """The header's "prompt" and "mots" as transcribe()'s arguments (hotwords only when this faster-whisper has them)."""
    o = {}
    prompt = str(entete.get("prompt") or "").strip()
    if prompt:
        o["initial_prompt"] = prompt[:600]
    mots = str(entete.get("mots") or "").strip()
    # The improved profile leaves the hotwords out: with them the engine looped on « QSY 73 59 » and lost half of an astronaut's answer (bench).
    if mots and mots_cles and not entete.get("sans_mots") and not entete.get("ameliore"):
        o["hotwords"] = mots[:300]
    return o


def a_mots_cles(modele):
    """Whether transcribe() takes hotwords (faster-whisper 1.0 and later)."""
    try:
        import inspect
        return "hotwords" in inspect.signature(modele.transcribe).parameters
    except Exception:
        return False


# ---------------------------------------------------------------------- the sound before Whisper (cleaning, « modulated or not »)
#
# FM satellite audio is a voice in hiss. Whisper writes sentences in the hiss (« Thanks for watching »), loses the voice under it.
# Here: the voice band only (300-3400 Hz), the hiss lowered by a light spectral gate learnt from the recording's own unmodulated
# windows, a gentle AGC, and the windows with no modulation (no structure: flat spectrum) set to silence, so nothing is
# written there. The « modulated or not » test is the same as SquelchFilmPc.kt's (SatMe-PC's film squelch), ported with numpy only.

BANDE_BAS_HZ = 300.0
BANDE_HAUT_HZ = 3400.0
SQ_OUVRE = 0.32
SQ_TIENT = 0.42
SQ_MAINTIEN_S = 0.25


def fenetre_squelch(rate):
    return 1024 if rate >= 32000 else 512


def masque_modulation(audio, rate=16000):
    """Per window (512 samples at 16 kHz): True where something is modulated (voice, tones), False in plain hiss. None if too short."""
    import numpy as np
    n = fenetre_squelch(rate)
    nw = len(audio) // n
    if nw < 12:
        return None
    hann = 0.5 - 0.5 * np.cos(2 * np.pi * np.arange(n) / n)
    k0 = int(np.ceil(BANDE_BAS_HZ * n / rate))
    k1 = min(int(np.floor(BANDE_HAUT_HZ * n / rate)), n // 2 - 1)
    x = audio[:nw * n].astype(np.float64).reshape(nw, n) * hann
    sp = np.abs(np.fft.rfft(x, axis=1)[:, k0:k1 + 1]) ** 2 + 1e-14

    def plat(m):
        r = sp / m
        return np.exp(np.mean(np.log(r), axis=1)) / np.mean(r, axis=1)

    def par_bin(idx, q):
        v = np.sort(sp[idx], axis=0)
        return v[int(q * (len(idx) - 1))]

    tous = np.arange(nw)
    modele, meilleur = par_bin(tous, 0.5), -1.0
    for q in (0.15, 0.25, 0.35, 0.5):
        m = par_bin(tous, q)
        for _ in range(3):
            bruit = np.nonzero(plat(m) > 0.45)[0]
            if len(bruit) < 10:
                break
            m = np.median(sp[bruit], axis=0)
        p = plat(m)
        part = float(np.mean((p >= 0.45) & (p <= 0.70)))
        if part > meilleur:
            meilleur, modele = part, m
    t = plat(modele)
    maintien = int(np.ceil(SQ_MAINTIEN_S * rate / n))
    sortie = np.zeros(nw, dtype=bool)
    ouvert, reste = False, 0
    for i in range(nw):
        ouvre = t[i] < SQ_OUVRE and (i + 1 >= nw or t[i + 1] < SQ_OUVRE + 0.08)
        tient = t[i] < SQ_TIENT
        if ouvre or (ouvert and tient):
            ouvert, reste = True, maintien
        elif ouvert:
            reste -= 1
            if reste <= 0:
                ouvert = False
        sortie[i] = ouvert
    brut = sortie.copy()
    for i in range(1, nw):
        if brut[i] and not brut[i - 1]:
            sortie[i - 1] = True
    return sortie


def part_modulee(masque, debut_s, fin_s, rate=16000):
    """The share (0..1) of [debut_s, fin_s] that is modulated according to [masque]; 1.0 when there is no mask."""
    if masque is None or len(masque) == 0:
        return 1.0
    n = fenetre_squelch(rate)
    a = max(0, int(debut_s * rate / n))
    b = min(len(masque), max(a + 1, int(fin_s * rate / n) + 1))
    if a >= len(masque):
        return 0.0
    return float(masque[a:b].mean())


def nettoie_audio(audio, masque, rate=16000, bande=True, debruite=True, agc=True, silence=True, force=1.0):
    """[audio] (float32, -1..1) cleaned for the recogniser. [masque]: from masque_modulation (None: no gate, no silence)."""
    import numpy as np
    x = audio.astype(np.float32)
    n_fft, hop = 512, 128
    if len(x) < n_fft * 4:
        return x
    n = fenetre_squelch(rate)
    if bande or debruite:
        fen = np.sqrt(0.5 - 0.5 * np.cos(2 * np.pi * np.arange(n_fft) / n_fft)).astype(np.float32)
        pad = np.concatenate([np.zeros(n_fft, np.float32), x, np.zeros(n_fft + hop, np.float32)])
        nf = (len(pad) - n_fft) // hop + 1
        idx = np.arange(n_fft)[None, :] + hop * np.arange(nf)[:, None]
        spec = np.fft.rfft(pad[idx] * fen, axis=1)
        p = np.abs(spec) ** 2
        freqs = np.fft.rfftfreq(n_fft, 1.0 / rate)
        gain = np.ones_like(p, dtype=np.float32)
        if debruite:
            centre = (np.arange(nf) * hop + n_fft // 2 - n_fft) // n
            if masque is not None and len(masque):
                ferme = np.array([0 <= c < len(masque) and not masque[c] for c in centre])
            else:
                ferme = np.zeros(nf, dtype=bool)
            if ferme.sum() >= 12:
                bruit = np.mean(p[ferme], axis=0)
            else:
                bruit = np.percentile(p, 15, axis=0)
            # Wiener-like gate, floored at about -14 dB (light: the voice keeps its body), smoothed over 3 frames.
            g = np.maximum(0.2, 1.0 - 1.4 * force * bruit[None, :] / (p + 1e-12))
            g = np.sqrt(g)
            g = (g + np.roll(g, 1, axis=0) + np.roll(g, -1, axis=0)) / 3.0
            gain = g.astype(np.float32)
        if bande:
            rampe = np.clip((freqs - (BANDE_BAS_HZ - 100)) / 100.0, 0, 1) * np.clip(((BANDE_HAUT_HZ + 200) - freqs) / 200.0, 0, 1)
            gain = gain * rampe[None, :].astype(np.float32)
        sortie = np.fft.irfft(spec * gain, n=n_fft, axis=1).astype(np.float32) * fen
        y = np.zeros(len(pad), dtype=np.float32)
        norm = np.zeros(len(pad), dtype=np.float32)
        w2 = fen * fen
        for i in range(nf):
            y[i * hop:i * hop + n_fft] += sortie[i]
            norm[i * hop:i * hop + n_fft] += w2
        y = y / np.maximum(norm, 1e-3)
        x = y[n_fft:n_fft + len(x)]
    if agc:
        x = agc_douce(x, masque, rate)
    if silence and masque is not None and len(masque):
        cible = np.ones(len(x), dtype=np.float32)
        ferme = ~masque
        # per window, then eased over about 30 ms
        c = np.repeat((~ferme).astype(np.float32), n)
        c = np.concatenate([c, np.full(len(x) - len(c), c[-1] if len(c) else 1.0, dtype=np.float32)])[:len(x)]
        k = int(0.03 * rate)
        noyau = np.ones(k, dtype=np.float32) / k
        cible = np.convolve(c, noyau, mode="same").astype(np.float32)
        x = x * cible
    return x.astype(np.float32)


def agc_douce(x, masque, rate=16000, cible_rms=0.08, gain_max=20.0):
    """A gentle AGC: a slow gain (about 0.4 s) bringing the voiced parts to [cible_rms]; the hiss between is not pumped up."""
    import numpy as np
    pas = int(0.05 * rate)
    nb = len(x) // pas
    if nb < 4:
        return x
    r = np.sqrt(np.mean(x[:nb * pas].reshape(nb, pas) ** 2, axis=1) + 1e-12)
    n = fenetre_squelch(rate)
    if masque is not None and len(masque):
        ouv = np.array([bool(masque[min(len(masque) - 1, int((i * pas + pas // 2) / n))]) for i in range(nb)])
    else:
        ouv = r > np.percentile(r, 50)
    if ouv.sum() < 3:
        return x
    g = np.empty(nb, dtype=np.float64)
    courant = min(gain_max, cible_rms / max(np.percentile(r[ouv], 80), 1e-5))
    for i in range(nb):
        if ouv[i]:
            voulu = min(gain_max, max(0.25, cible_rms / max(r[i], 1e-5)))
            # fast down (attack), slow up (release)
            courant += (voulu - courant) * (0.5 if voulu < courant else 0.08)
        g[i] = courant
    gp = np.repeat(g, pas)
    gp = np.concatenate([gp, np.full(len(x) - len(gp), g[-1])])
    k = int(0.1 * rate)
    gp = np.convolve(gp, np.ones(k) / k, mode="same")
    y = x * gp.astype(np.float32)
    return np.tanh(y * 0.9).astype(np.float32) / 0.9 if np.max(np.abs(y)) > 0.8 else y.astype(np.float32)


# ---------------------------------------------------------------------- decoding settings (« improved » profile)

LANGUES_LEO = ("fr", "en")
INVENTEES = (
    "merci d avoir regarde", "thanks for watching", "thank you for watching", "sous titrage st", "sous titrage", "sous titres realises par",
    "sous titres par", "abonnez vous", "subtitles by", "transcribed by", "amara org", "please subscribe", "like and subscribe",
    "see you in the next video", "see you next time", "i ll see you in the next", "a la prochaine", "untertitel von", "untertitel im auftrag",
    "subtitulos realizados por", "sottotitoli", "napisy",
)


def normalise_texte(s):
    import unicodedata
    d = unicodedata.normalize("NFD", s.lower())
    d = "".join(c for c in d if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9]+", " ", d).strip()


def invente(texte):
    n = " " + normalise_texte(texte) + " "
    return any((" " + p + " ") in n or n.strip().startswith(p) for p in INVENTEES)


def boucle_mots(texte, mini=4):
    """The same short phrase (1 to 4 words) said [mini] times or more in a row (« CQ CQ CQ » is ham talk: left alone)."""
    m = normalise_texte(texte).split()
    for l in range(1, 5):
        for d in range(0, len(m) - l * mini + 1):
            p = m[d:d + l]
            if p != ["cq"] and all(m[d + k * l:d + k * l + l] == p for k in range(1, mini)):
                return True
    return False


# ---------------------------------------------------------------------- « is it a voice at all? » (before Whisper) and the output filter
#
# Whisper writes sentences in anything: CW, FT8, a carrier, hiss (« Thank you », « CQ de X, CQ de X »), and the translation then loops on
# those. Two guards, both for every profile: (1) a piece of sound that is not a voice (a few stable narrow tones: CW, a data mode, a carrier,
# a whistle) is not given to the engine; (2) a segment that looks hallucinated (looping text, a known phantom phrase alone, low confidence
# with a high no-speech probability) is dropped before anything — the translation included — is built from it.

TON_CORRELATION = 0.90        # two consecutive active frames this alike (cosine of their power spectra): the sound stands still
TON_PART = 0.70               # the share of the frame pairs that must be that alike
TON_PICS = 0.50               # and a handful of narrow peaks must hold this share of the long-term spectrum (a voice: 0.3 to 0.45)
TON_MIN_ACTIVES = 8           # fewer active frames than this (about 0.25 s): not judged


def sonorite_tonale(audio, rate=16000):
    """(tonal, détails): True when the sound is a few stable narrow tones (CW, FT8 and the like, a carrier, a whistle), not a voice.

    On the active frames (32 ms, voice band; CW is keyed, its gaps are not the signal): a voice changes from one frame to the next
    (its harmonics move, its vowels change: the spectra's cosine stays under 0.8), tones stand still (0.98 and more), and the
    long-term spectrum of a voice is spread while a tone's is four narrow peaks. Both must say « tones ».
    """
    import numpy as np
    n = fenetre_squelch(rate)
    nw = len(audio) // n
    det = {"actives": 0, "part": 0.0, "pics": 0.0}
    if nw < 12:
        return False, det
    hann = 0.5 - 0.5 * np.cos(2 * np.pi * np.arange(n) / n)
    k0 = int(np.ceil(BANDE_BAS_HZ * n / rate))
    k1 = min(int(np.floor(BANDE_HAUT_HZ * n / rate)), n // 2 - 1)
    x = audio[:nw * n].astype(np.float64).reshape(nw, n) * hann
    sp = np.abs(np.fft.rfft(x, axis=1)[:, k0:k1 + 1]) ** 2
    e = sp.sum(axis=1)
    emax = float(e.max())
    if emax <= 1e-9:
        return False, det
    plancher = emax * 1e-3
    p20 = float(np.percentile(e, 20))
    # Keyed or spoken: the frames well above the quiet ones. Steady (a carrier, FT8, hum): all of them.
    act = np.nonzero(e > max(p20 * 1.5, plancher))[0] if emax > 3.0 * p20 else np.nonzero(e > plancher)[0]
    det["actives"] = int(len(act))
    if len(act) < TON_MIN_ACTIVES:
        return False, det
    s = sp[act]
    suite = np.nonzero(np.diff(act) == 1)[0]
    if len(suite) < TON_MIN_ACTIVES:
        return False, det
    a, b = s[suite], s[suite + 1]
    cos = (a * b).sum(axis=1) / np.sqrt((a * a).sum(axis=1) * (b * b).sum(axis=1) + 1e-30)
    part = float((cos >= TON_CORRELATION).mean())
    m = (s / s.sum(axis=1, keepdims=True)).mean(axis=0)
    pics = float(np.sort(m)[::-1][:4].sum() / m.sum())
    det["part"] = round(part, 3)
    det["pics"] = round(pics, 3)
    # Fast CW (30 WPM and more) has few steady frame pairs, but its peaks are very narrow: the two together.
    return (part >= TON_PART and pics >= TON_PICS) or (part >= 0.55 and pics >= 0.75), det


# Phrases Whisper puts on hiss, tones and silence, whole (a real over has more than this).
PHANTOMES = (
    "thank you", "thanks", "thank you very much", "thank you so much", "bye", "bye bye", "you", "okay", "ok", "oh", "yeah", "so",
    "merci", "merci beaucoup", "au revoir", "a bientot", "the end", "fin", "gracias", "danke", "dankeschon", "grazie", "obrigado",
)


def repetitif(texte):
    """The text loops: a high zlib compression ratio, or the same 3 words coming back again and again (« CQ CQ CQ » alone is ham talk)."""
    import zlib
    t = texte.strip()
    b = t.encode("utf-8")
    if len(t) >= 40 and len(b) / max(1, len(zlib.compress(b))) > (2.0 if len(t) >= 120 else 2.4):
        return True
    m = normalise_texte(t).split()
    if len(m) >= 15:
        tri = [" ".join(m[i:i + 3]) for i in range(len(m) - 2)]
        tri = [x for x in tri if x != "cq cq cq"]
        if tri and len(set(tri)) <= len(tri) * 0.7:
            return True
    return boucle_mots(t)


def segment_suspect(s):
    """True when the segment [s] (a faster-whisper segment) is probably not speech: not shown, not translated."""
    t = s.text.strip()
    if not t:
        return True
    nsp = float(getattr(s, "no_speech_prob", 0.0) or 0.0)
    lp = float(getattr(s, "avg_logprob", 0.0) or 0.0)
    if repetitif(t):
        return True
    # « See you next time » is ham talk too: a known video phrase only when the engine is not sure of it (or it stands alone).
    if invente(t) and (nsp > 0.2 or lp < -0.6 or len(normalise_texte(t).split()) <= 6):
        return True
    if normalise_texte(t) in PHANTOMES and (nsp > 0.2 or lp < -0.7):
        return True
    if lp < -1.0 and nsp > 0.4:
        return True
    return lp < -1.6


# Languages heard for real on the low-orbit passes (ARISS, the ISS and other repeaters, RS-44): never forced away. Hiss taken for Russian,
# Arabic, Chinese… is what the short list is for.
LANGUES_EUROPE = ("fr", "en", "de", "nl", "it", "es", "pt", "pl", "ca", "da", "sv", "no", "cs", "ro", "hu", "fi")


def langue_restreinte(info, liste, plausibles=LANGUES_EUROPE):
    """After a first pass with the engine's own detection: the language to redo it in, or None to keep what was heard.

    The engine's choice stays when it is in [liste] or among [plausibles] (Dutch or German hams on the ISS repeater are real);
    otherwise (hiss taken for Russian, Arabic…) the best of [liste] by the engine's own probabilities.
    """
    if not liste or info.language in liste or info.language in plausibles:
        return None
    p = {k: v for k, v in (getattr(info, "all_language_probs", None) or []) if k in liste}
    return max(p, key=p.get) if p else liste[0]


def options_ameliorees(entete, sens=None):
    """transcribe()'s settings of the improved profile (the header's « ameliore »); the « quantity of text » (sens) loosens/tightens them."""
    k = 0.0 if sens is None else float(sens) - 0.5
    return {
        "beam_size": 5, "best_of": 5,
        "temperature": (0.0, 0.2, 0.4),
        "condition_on_previous_text": False,
        "compression_ratio_threshold": round(2.4 + k * 1.2, 2),
        "log_prob_threshold": round(-1.0 - k * 2.0, 2),
        "no_speech_threshold": round(0.6 + k * 0.7, 2),
        "hallucination_silence_threshold": 1.5,
        "word_timestamps": True,
        "vad_filter": True,
        "vad_parameters": {"threshold": round(0.5 - k * 0.6, 2), "min_silence_duration_ms": 400, "speech_pad_ms": 250, "min_speech_duration_ms": 150},
    }


def transcrit_audio(modele, audio, entete, mots_cles, rate=16000):
    """One audio piece into segments, following the header; returns (segments, info, details).

    Header keys beyond the base: « nettoyer » (cleaning + silence where nothing is modulated), « ameliore » (the improved
    decoding settings), « langues » (a short list among which the language is detected when « langue » is empty).
    Without them it does exactly what SatMe always did.
    """
    import numpy as np
    det = {}
    masque = None
    if entete.get("nettoyer") or entete.get("ameliore"):
        masque = masque_modulation(audio, rate)
        det["modulee"] = round(float(masque.mean()), 3) if masque is not None else None
    if entete.get("nettoyer") == "leger":
        # « Traduction parlée »: the voice band and a gentle denoising only (no AGC, no silence put in): light, nothing invented.
        audio = nettoie_audio(audio, masque, rate, agc=False, silence=False, force=0.5)
    elif entete.get("nettoyer"):
        audio = nettoie_audio(audio, masque, rate)
    langue = entete.get("langue") or None
    # « ~fr »: the language is a guess (the last over's): no detection pass (about 0.3 s saved on the card), redone in automatic detection
    # when the engine is not sure of what it wrote in it.
    supposee = None
    if langue and langue.startswith("~"):
        supposee, langue = langue[1:] or None, None
        langue = supposee
    sens = entete.get("sensibilite")
    if entete.get("ameliore"):
        o = options_ameliorees(entete, sens)
    else:
        seuil_vad = 0.5
        o = {"beam_size": 5, "condition_on_previous_text": False, "word_timestamps": bool(entete.get("horodatage_mots")),
             "vad_filter": True}
        if sens is not None:
            k = float(sens) - 0.5
            seuil_vad = round(0.5 - k * 0.6, 2)
            o.update({"no_speech_threshold": round(0.6 + k * 0.7, 2), "log_prob_threshold": round(-1.0 - k * 2.0, 2)})
        o["vad_parameters"] = {"min_silence_duration_ms": 500, "threshold": seuil_vad}
    o.update(options_vocabulaire(entete, mots_cles))
    # Not a voice (CW, a data mode, a carrier, a whistle): the engine is not asked, it would write sentences in it.
    if not entete.get("sans_garde_voix"):
        tonal, dt = sonorite_tonale(audio, rate)
        det["ton"] = dt
        if tonal:
            det["non_vocal"] = True
            return [], None, det
    o.setdefault("compression_ratio_threshold", 2.4)
    segs, info = modele.transcribe(audio, language=langue, task="transcribe", **o)
    liste = list(segs)
    if supposee:
        if not liste or sum(x.avg_logprob for x in liste) / len(liste) < -0.7:
            det["langue_supposee_refaite"] = True
            langue = None
            segs, info = modele.transcribe(audio, language=None, task="transcribe", **o)
            liste = list(segs)
    autre = None if langue else langue_restreinte(info, [l for l in (entete.get("langues") or []) if isinstance(l, str)])
    if autre:
        det["langue_imposee"] = autre
        segs, info = modele.transcribe(audio, language=autre, task="transcribe", **o)
        liste = list(segs)
    if entete.get("ameliore") and masque is not None:
        # Nothing was modulated there, or a phrase Whisper knows from its videos: not heard.
        gardes = []
        retires = 0
        det["hors_modulation_brut"] = sum(1 for s in liste if part_modulee(masque, s.start, s.end, rate) < 0.15)
        for s in liste:
            if part_modulee(masque, s.start, s.end, rate) < 0.15 or invente(s.text) or boucle_mots(s.text):
                retires += 1
            else:
                gardes.append(s)
        liste = gardes
        det["retires"] = retires
    if not entete.get("sans_garde_voix"):
        sains = [s for s in liste if not segment_suspect(s)]
        det["suspects"] = len(liste) - len(sains)
        liste = sains
    return liste, info, det


def lit_exact(f, n):
    b = bytearray()
    while len(b) < n:
        c = f.read(n - len(b))
        if not c:
            return None
        b += c
    return bytes(b)


class SansVoix:
    """The « info » of a piece of sound that was not given to the engine (not a voice): no language, no probability."""
    language = ""
    language_probability = 0.0


def boucle(a):
    import numpy as np
    seule = a.get("traduction-seule")
    if seule:
        # Translation only: no Whisper, the pairs on the processor (the card is the recogniser's).
        modele, calcul, type_, duree, repli = None, "cpu", "int8", 0.0, ""
        try:
            import ctranslate2  # noqa: F401  (said now, not at the first phrase)
            import sentencepiece  # noqa: F401
        except Exception as e:
            dit({"erreur": "traduction indisponible : " + str(e), "fatal": True})
            sys.exit(2)
    else:
        try:
            modele, calcul, type_, duree, repli = charge(a)
        except Exception as e:
            dit({"erreur": str(e), "fatal": True})
            sys.exit(2)
    traducteur = Traducteur(a["traduction"], calcul)
    mots_cles = a_mots_cles(modele) if modele is not None else False
    dit({"pret": True, "modele": "traduction" if seule else a["modele"], "calcul": calcul, "type": type_, "charge_s": round(duree, 1),
         "repli": repli, "paires": sorted(paires_installees(a["traduction"]))})
    entree = sys.stdin.buffer
    while True:
        b = lit_exact(entree, 4)
        if b is None:
            return
        (n,) = struct.unpack(">I", b)
        entete = json.loads(lit_exact(entree, n).decode("utf-8"))
        (p,) = struct.unpack(">I", lit_exact(entree, 4))
        brut = lit_exact(entree, p)
        if brut is None:
            return
        ident = entete.get("id")
        if entete.get("tache") == "traduis":
            # Text only (the subtitles' lines): each text translated on its own, the same pairs and pivot as the segments'.
            try:
                textes = [str(x) for x in (entete.get("textes") or [])]
                de = str(entete.get("de") or "").strip().lower()
                vers = str(entete.get("cible") or "").strip().lower()
                if not vers or vers == "whisper":
                    raise ValueError("langue cible absente")
                if CODES_ARGOS.get(de, de) == vers:
                    par = list(textes)
                else:
                    par = traducteur.traduit(textes, de, vers) if textes else []
                dit({"id": ident, "traductions": par, "langue_cible": vers})
            except LookupError:
                dit({"id": ident, "erreur": "traduction " + str(entete.get("de")) + " → " + str(entete.get("cible")) + " non installée"})
            except Exception as e:
                dit({"id": ident, "erreur": "traduction impossible : " + str(e)})
            continue
        if seule:
            dit({"id": ident, "erreur": "traduction seule : pas de son ici"})
            continue
        try:
            t = time.time()
            audio = np.frombuffer(brut, dtype="<i2").astype(np.float32) / 32768.0
            langue = entete.get("langue") or None
            # The subtitles' « quantity of text » (0 strict … 1 keeps what is faint): the voice detector's threshold, the engine's own
            # no-speech and confidence limits (0.5 = the usual values). transcrit_audio() holds the settings.
            segs_liste, info, detail = transcrit_audio(modele, audio, entete, mots_cles)
            morceaux = [{"debut": round(s.start, 2), "fin": round(s.end, 2), "texte": s.text.strip(),
                         "avg_logprob": round(s.avg_logprob, 3), "no_speech_prob": round(s.no_speech_prob, 3),
                         "compression": round(s.compression_ratio, 2)} for s in segs_liste]
            # The words' own times (asked for the subtitles: a line is placed on its first and last word, not on the segment's rounded ends).
            if entete.get("horodatage_mots"):
                for m, s in zip(morceaux, segs_liste):
                    m["mots"] = [[round(w.start, 2), round(w.end, 2), w.word, round(w.probability, 2)] for w in (s.words or [])]
            traduction, cible, erreur_tr, duree_tr = "", "", "", 0.0
            if info is None:
                info = SansVoix()
            demandee = str(entete.get("cible") or "").strip().lower()
            if entete.get("traduire") and morceaux:
                t_tr = time.time()
                whisper = demandee in ("", "whisper")
                if not whisper and CODES_ARGOS.get(info.language, info.language) != demandee:
                    try:
                        par = traducteur.traduit([m["texte"] for m in morceaux], info.language, demandee)
                        for m, x in zip(morceaux, par):
                            m["traduction"] = x
                        traduction = " ".join(x for x in par if x).strip()
                        cible = demandee
                    except LookupError:
                        erreur_tr = "traduction " + info.language + " → " + demandee + " non installée (Réglages › Phonie → texte › Installer la traduction)"
                        # English asked: Whisper's own translation meanwhile.
                        whisper = demandee == "en"
                    except Exception as e:
                        erreur_tr = "traduction impossible : " + str(e)
                if whisper and info.language != "en":
                    tr, _ = modele.transcribe(audio, language=info.language, task="translate", beam_size=5,
                                              vad_filter=True, condition_on_previous_text=False)
                    traduction = " ".join(s.text.strip() for s in tr).strip()
                    cible = "en"
                    erreur_tr = ""
                duree_tr = time.time() - t_tr
            r = {"id": ident, "langue": info.language, "proba": round(info.language_probability, 3),
                 "calcul_s": round(time.time() - t, 2), "segments": morceaux, "traduction": traduction}
            if detail:
                r["detail"] = detail
            if demandee:
                r["langue_cible"] = cible
                r["traduction_s"] = round(duree_tr, 2)
                if erreur_tr:
                    r["traduction_erreur"] = erreur_tr
            dit(r)
        except Exception as e:
            dit({"id": ident, "erreur": str(e)})


def main():
    a = arguments()
    prepare_nvidia()
    isole_sortie()
    if a["verifie"]:
        verifie(a)
    elif a["telecharge"]:
        telecharge(a)
    elif a["installe-traduction"]:
        installe_traduction(a)
    else:
        boucle(a)


if __name__ == "__main__":
    main()
