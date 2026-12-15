/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.demo.ReponseWeb
import fr.f4ioz.satcombo.i18n.t
import fr.f4ioz.satcombo.i18n.tf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * A Python engine in a folder of its own (`venv/` inside), its packages at the exact versions of the install tried on
 * SatMe-PC (`--no-deps`, the whole list pinned: nothing else comes in), Linux 64 bits only.
 */
abstract class MoteurPythonIa(id: String, racine: File, o: OutilsInstallIa, protected val simule: Boolean) : MoteurIa(id, racine, o) {
    val venv: File get() = File(dossier, "venv")
    fun pythonVenv(): File = File(venv, "bin/python")

    override fun refusPlateforme(): String? = if (!linux || arch() != "amd64") tf("mia_linux_seul", nom) else null

    /** A Python 3.12 or 3.11 of the system (the versions the pins were made with), null when none. */
    fun pythonSysteme(): String? {
        for (c in listOf("python3.12", "python3.11", "python3")) {
            val p = o.trouve(c) ?: continue
            if (c != "python3") return p
            val v = StringBuilder()
            o.lance(listOf(p, "--version"), ENV, null, { v.append(it) }, { false })
            if (Regex("Python 3\\.1[12]\\.").containsMatchIn(v)) return p
        }
        return null
    }

    override fun prerequis(): String? = if (pythonVenv().isFile || pythonSysteme() != null) null else t("mia_python_absent")

    protected fun etapeVenv() = Etape("venv", t("mia_e_venv"), 20_000_000L, { pythonVenv().isFile }) {
        val py = pythonSysteme() ?: throw IllegalStateException(t("mia_python_absent"))
        lance(listOf(py, "-m", "venv", venv.absolutePath))
        if (!pythonVenv().isFile) throw IllegalStateException(t("mia_venv_echec"))
    }

    protected fun pip(vararg args: String) =
        lance(listOf(pythonVenv().absolutePath, "-m", "pip", "install", "--no-cache-dir", "--progress-bar", "off") + args)

    protected fun fichiers(l: List<Fichier>): List<Fichier> = if (simule) l.map { MoteursIaPc.simule(it) } else l

    /** The weights' list beside them, as the hand-made installs have it. */
    protected fun ecritEmpreintes(l: List<Fichier>) = File(dossier, "SHA256-poids.txt").writeText(listeEmpreintes(l), Charsets.UTF_8)

    protected fun verifieImports(modules: String) = lance(listOf(pythonVenv().absolutePath, "-I", "-c",
        "import $modules, torch; print('torch', torch.__version__, 'cuda', torch.version.cuda)"), ENV + HORS_LIGNE)

    protected fun pret(d: File): Boolean = File(d, "genere.sh").let { it.isFile && it.canExecute() } && File(d, "venv/bin/python").exists() &&
        (File(d, "modeles").listFiles()?.isNotEmpty() == true)

    companion object {
        val HORS_LIGNE = mapOf("HF_HUB_OFFLINE" to "1", "TRANSFORMERS_OFFLINE" to "1")
    }
}

/**
 * The Journal's background music: ACE-Step 1.5 turbo in `musique/`, as installed by hand on F4IOZ's station
 * (~/Documents/musique-journal-cadrage.md): torch 2.10.0+cu128, the code at commit ca1e85fe (pip -e, no nano-vllm, no
 * gradio), the weights of Hugging Face ACE-Step/Ace-Step1.5 at revision 19671f40 (turbo DiT, VAE, Qwen3-Embedding, the
 * 1.7B LM for « --lm »), `projet/checkpoints → ../modeles`, genere.sh / genere.py.
 */
class MoteurMusiqueIa(racine: File, o: OutilsInstallIa, private val script: () -> File = { File(racine, "musique/genere.sh") }, simule: Boolean = false) :
    MoteurPythonIa("musique", racine, o, simule) {
    override val nom = "ACE-Step 1.5 turbo"
    override val version = "ACE-Step 1.5 turbo (code ${COMMIT.take(8)}, poids ${REVISION.take(8)})"
    override val dossier = File(racine, "musique")
    override val vramMinMib = VRAM_8_GO
    override val telechargeOctets = 14_500_000_000L
    override val disqueOctets = 18_000_000_000L
    override val licences = listOf(
        Licence(t("mia_lic_n_acestep_code"), "MIT", "https://github.com/ACE-Step/ACE-Step-1.5"),
        Licence(t("mia_lic_n_acestep_poids"), "MIT ; Qwen3-Embedding : Apache-2.0", "https://huggingface.co/ACE-Step/Ace-Step1.5", t("mia_lic_acestep")),
        Licence(t("mia_lic_n_pytorch"), "BSD-3-Clause + " + t("mia_lic_n_chaque"), "https://pypi.org/project/torch/"))

    override fun utilisableIci() = pret(dossier)
    override fun utilisable() = pret(dossier) || runCatching { pret(script().absoluteFile.parentFile) }.getOrDefault(false)

    override fun etapes(): List<Etape> {
        val poids = fichiers(POIDS)
        val code = fichiers(listOf(CODE)).first()
        val modeles = File(dossier, "modeles")
        return listOf(
            etapeVenv(),
            Etape("torch", t("mia_e_torch"), 1_000_000_000L) {
                pip("--no-deps", "--index-url", TORCH_CU128, "torch==2.10.0+cu128", "torchaudio==2.10.0+cu128")
            },
            Etape("paquets", t("mia_e_paquets"), 3_300_000_000L) {
                val f = File(dossier, "paquets.txt"); ressource("musique/paquets.txt", f); pip("--no-deps", "-r", f.absolutePath)
            },
            Etape("code", tf("mia_e_code", "ACE-Step 1.5 (${COMMIT.take(8)})"), code.octets, { File(dossier, "src/pyproject.toml").isFile }) {
                val arch = File(dossier, "telechargement")
                telechargeTout(listOf(code), arch)
                val tmp = File(dossier, "src.tmp")
                if (tmp.exists()) supprimeSous(tmp, racine)
                tmp.mkdirs()
                lance(listOf("tar", "-xzf", File(arch, code.chemin).absolutePath, "-C", tmp.absolutePath))
                val haut = tmp.listFiles()?.singleOrNull { it.isDirectory } ?: throw IllegalStateException(tf("mia_archive", code.chemin))
                val src = File(dossier, "src")
                if (src.exists()) supprimeSous(src, racine)
                if (!haut.renameTo(src)) throw IllegalStateException(tf("mia_ecriture", src.absolutePath))
                supprimeSous(tmp, racine); supprimeSous(arch, racine)
            },
            Etape("code-pip", t("mia_e_code_pip"), 5_000_000L) { pip("--no-deps", "-e", File(dossier, "src").absolutePath) },
            Etape("poids", tf("mia_e_poids", "ACE-Step/Ace-Step1.5 @ ${REVISION.take(8)}"), poids.sumOf { it.octets }) { telechargeTout(poids, modeles) },
            Etape("projet", t("mia_e_projet"), 0L, { Files_estLien(File(dossier, "projet/checkpoints")) }) {
                val l = File(dossier, "projet/checkpoints"); l.parentFile.mkdirs()
                if (!Files_estLien(l)) { l.delete(); java.nio.file.Files.createSymbolicLink(l.toPath(), java.nio.file.Paths.get("../modeles")) }
            },
            Etape("verification", t("mia_e_verification"), 0L) { verifieImports("soundfile, diffusers, transformers, acestep") },
            Etape("scripts", t("mia_e_scripts"), 0L) {
                ressource("musique/genere.py", File(dossier, "genere.py"), exec = true)
                ecritEmpreintes(poids.map { Fichier("./" + it.chemin, it.url, it.octets, it.empreinte) })
                ressource("musique/genere.sh", File(dossier, "genere.sh"), exec = true)
            },
        )
    }

    companion object {
        const val COMMIT = "ca1e85fe9430179831e6bc6be790c332190a3866"
        const val REVISION = "19671f406d603126926c1b7e2adc169acbcade22"
        const val TORCH_CU128 = "https://download.pytorch.org/whl/cu128"
        private const val HF = "https://huggingface.co/ACE-Step/Ace-Step1.5/resolve/$REVISION/"
        val CODE = Fichier("ACE-Step-1.5-$COMMIT.tar.gz", "https://github.com/ACE-Step/ACE-Step-1.5/archive/$COMMIT.tar.gz", 8_439_408L,
            "sha256:b464c11f00af00e1e089a09f58a03962f803c080f116fd0517dbe5ec839706b3")
        private fun f(p: String, o: Long, e: String) = Fichier(p, HF + p, o, if (e.length == 64) "sha256:$e" else "git:$e")
        /** Hugging Face's tree at [REVISION]: SHA-256 for the large files, the git blob's print for the small ones. */
        val POIDS = listOf(
            f(".gitattributes", 1740L, "a8d4cbb214bda0ce6b6e4453c02ca1a826b9f08a"),
            f("README.md", 5496L, "a3115cec283fbdc2d500aa50fdffac3c87e6689a"),
            f("config.json", 1968L, "6a0b5c09a654614302947fd1d7041f7ed0764d8c"),
            f("Qwen3-Embedding-0.6B/added_tokens.json", 707L, "b54f9135e44c1e81047e8d05cb027af8bc039eed"),
            f("Qwen3-Embedding-0.6B/chat_template.jinja", 4116L, "699ff8df401fe4788525e9c1f9b86a99eadd6230"),
            f("Qwen3-Embedding-0.6B/config.json", 1359L, "21bd712c76114dc22587c6eeb84ab64186c9d245"),
            f("Qwen3-Embedding-0.6B/merges.txt", 1671853L, "31349551d90c7606f325fe0f11bbb8bd5fa0d7c7"),
            f("Qwen3-Embedding-0.6B/model.safetensors", 1191586416L, "0437e45c94563b09e13cb7a64478fc406947a93cb34a7e05870fc8dcd48e23fd"),
            f("Qwen3-Embedding-0.6B/special_tokens_map.json", 613L, "ac23c0aaa2434523c494330aeb79c58395378103"),
            f("Qwen3-Embedding-0.6B/tokenizer.json", 11423705L, "def76fb086971c7867b829c23a26261e38d9d74e02139253b38aeb9df8b4b50a"),
            f("Qwen3-Embedding-0.6B/tokenizer_config.json", 5404L, "ddaf69808214a44fdd26d3785b66c1367c78277a"),
            f("Qwen3-Embedding-0.6B/vocab.json", 2776833L, "4783fe10ac3adce15ac8f358ef5462739852c569"),
            f("acestep-5Hz-lm-1.7B/added_tokens.json", 2217787L, "584075018edeacd6dcc031b3e2cbbf90836eba41"),
            f("acestep-5Hz-lm-1.7B/chat_template.jinja", 4168L, "01be9b307daa2d425f7c168c9fb145a286e0afb4"),
            f("acestep-5Hz-lm-1.7B/config.json", 1385L, "1325891e0f2cb06ea22906f9c89047d09d0dac1f"),
            f("acestep-5Hz-lm-1.7B/merges.txt", 1671853L, "31349551d90c7606f325fe0f11bbb8bd5fa0d7c7"),
            f("acestep-5Hz-lm-1.7B/model.safetensors", 3708521528L, "f161689da73e5ecefa28ff780d51c2d92a00f056d021d7933c779ed5c6cd7db8"),
            f("acestep-5Hz-lm-1.7B/special_tokens_map.json", 1824199L, "aa26266349a0f38be608e07138c9047356309551"),
            f("acestep-5Hz-lm-1.7B/tokenizer.json", 24321939L, "35af56c3f5cb3ea2cc578aa28a8937770981d504f183ac5c8c38baf4bbd4af4d"),
            f("acestep-5Hz-lm-1.7B/tokenizer_config.json", 14072925L, "6cd70cdd89425971794f5235562edcc608b0629a6c4686ae51a8b8c8b8ba5e95"),
            f("acestep-5Hz-lm-1.7B/vocab.json", 2776833L, "4783fe10ac3adce15ac8f358ef5462739852c569"),
            f("acestep-v15-turbo/config.json", 1968L, "6a0b5c09a654614302947fd1d7041f7ed0764d8c"),
            f("acestep-v15-turbo/configuration_acestep_v15.py", 13130L, "965a1b73afb1c89d0959c7d80691e487fdfde505"),
            f("acestep-v15-turbo/model.safetensors", 4787825604L, "3f6e0797fad420a39bd33979eb6e840e30989e34a3794e843d23b60ec6e422d7"),
            f("acestep-v15-turbo/modeling_acestep_v15_turbo.py", 96036L, "fa1162a5a01cc45c7959f3c531e2a8272ca05104"),
            f("acestep-v15-turbo/silence_latent.pt", 3841215L, "a778e9dd942f5e8b2c09c55370782d318834432b03dabbcdf70e6ed49ad6358b"),
            f("vae/config.json", 425L, "f49eb7b261dde15ed29c0fa1e790251dcecbd280"),
            f("vae/diffusion_pytorch_model.safetensors", 337431388L, "da17edb604c40deaf09e9b24974e590d1ca83a374070e5d0884cfa4bed9a99b0"),
        )
    }
}

/** A symbolic link (not followed). */
internal fun Files_estLien(f: File): Boolean = java.nio.file.Files.isSymbolicLink(f.toPath())

/**
 * The sheet's AI illustration: FLUX.1-schnell quantised (GGUF Q4_K_S) in `image-ia/`, as installed by hand
 * (~/Documents/image-ia-cadrage.md): torch 2.10.0, diffusers 0.39.0, transformers 4.57.6, gguf; the transformer from
 * city96/FLUX.1-schnell-gguf, CLIP-L and T5-XXL fp8 from comfyanonymous/flux_text_encoders, the VAE (BFL's
 * ae.safetensors, the same bytes) from ffxvs/vae-flux, the small configuration files from the mirror
 * Niansuh/FLUX.1-schnell (identical to BFL's gated repository, git prints compared) — each at a fixed revision.
 */
class MoteurImageIa(racine: File, o: OutilsInstallIa, private val script: () -> File = { File(racine, "image-ia/genere.sh") }, simule: Boolean = false) :
    MoteurPythonIa("image", racine, o, simule) {
    override val nom = "FLUX.1-schnell (GGUF Q4_K_S)"
    override val version = "FLUX.1-schnell Q4_K_S (city96 ${R_GGUF.take(8)}), diffusers 0.39.0"
    override val dossier = File(racine, "image-ia")
    override val vramMinMib = VRAM_8_GO
    override val telechargeOctets = 16_000_000_000L
    override val disqueOctets = 19_500_000_000L
    override val licences = listOf(
        Licence("FLUX.1-schnell (Black Forest Labs), GGUF city96", "Apache-2.0", "https://huggingface.co/black-forest-labs/FLUX.1-schnell", t("mia_lic_flux")),
        Licence("CLIP-L (OpenAI), T5-XXL fp8 (Google) — comfyanonymous/flux_text_encoders", "MIT (CLIP) ; Apache-2.0 (T5)", "https://huggingface.co/comfyanonymous/flux_text_encoders"),
        Licence(t("mia_lic_n_miroirs"), "Apache-2.0", "https://huggingface.co/Niansuh/FLUX.1-schnell", t("mia_lic_miroirs")),
        Licence(t("mia_lic_n_pytorch"), "BSD-3-Clause, Apache-2.0 + " + t("mia_lic_n_chaque"), "https://pypi.org/project/diffusers/"))

    override fun utilisableIci() = pret(dossier)
    override fun utilisable() = pret(dossier) || runCatching { pret(script().absoluteFile.parentFile) }.getOrDefault(false)

    override fun etapes(): List<Etape> {
        val poids = fichiers(POIDS)
        val configs = fichiers(CONFIGS)
        return listOf(
            etapeVenv(),
            Etape("paquets", t("mia_e_paquets"), 3_800_000_000L) {
                val f = File(dossier, "paquets.txt"); ressource("image-ia/paquets.txt", f); pip("--no-deps", "-r", f.absolutePath)
            },
            Etape("configs", t("mia_e_configs"), configs.sumOf { it.octets }) { telechargeTout(configs, File(dossier, "configs")) },
            Etape("poids", tf("mia_e_poids", "FLUX.1-schnell Q4_K_S, CLIP-L, T5-XXL fp8, VAE"), poids.sumOf { it.octets }) { telechargeTout(poids, File(dossier, "modeles")) },
            Etape("verification", t("mia_e_verification"), 0L) { verifieImports("diffusers, transformers, gguf, safetensors") },
            Etape("scripts", t("mia_e_scripts"), 0L) {
                ressource("image-ia/genere.py", File(dossier, "genere.py"))
                ecritEmpreintes(poids)
                ressource("image-ia/genere.sh", File(dossier, "genere.sh"), exec = true)
            },
        )
    }

    companion object {
        const val R_GGUF = "f495746ed9c5efcf4661f53ef05401dceadc17d2"
        const val R_TEXTE = "6af2a98e3f615bdfa612fbd85da93d1ed5f69ef5"
        const val R_VAE = "1419d8cd542a9bc785f834a7bdb456fb7ebfd1e1"
        const val R_CONFIGS = "e69accbbbb51bd4722bc6ec9a3a2fa620e7ce7e5"
        val POIDS = listOf(
            Fichier("flux1-schnell-Q4_K_S.gguf", "https://huggingface.co/city96/FLUX.1-schnell-gguf/resolve/$R_GGUF/flux1-schnell-Q4_K_S.gguf",
                6783943712L, "sha256:4fd16477b3a5296d0cf722c4b92a9fd7f30d09ac7495826e4465d8de9c9fd973"),
            Fichier("t5xxl_fp8_e4m3fn.safetensors", "https://huggingface.co/comfyanonymous/flux_text_encoders/resolve/$R_TEXTE/t5xxl_fp8_e4m3fn.safetensors",
                4893934904L, "sha256:7d330da4816157540d6bb7838bf63a0f02f573fc48ca4d8de34bb0cbfd514f09"),
            Fichier("clip_l.safetensors", "https://huggingface.co/comfyanonymous/flux_text_encoders/resolve/$R_TEXTE/clip_l.safetensors",
                246144152L, "sha256:660c6f5b1abae9dc498ac2d21e1347d2abdb0cf6c0c0c8576cd796491d9a6cdd"),
            Fichier("flux_ae.safetensors", "https://huggingface.co/ffxvs/vae-flux/resolve/$R_VAE/ae.safetensors",
                335304388L, "sha256:afc8e28272cd15db3919bacdb6918ce9c1ed22e96cb12c4d5ed0fba823529e38"),
        )
        private fun c(local: String, distant: String, o: Long, e: String) =
            Fichier(local, "https://huggingface.co/Niansuh/FLUX.1-schnell/resolve/$R_CONFIGS/$distant", o, if (e.length == 64) "sha256:$e" else "git:$e")
        /** The diffusers configuration and tokenizers (no weights); scheduler/config.json kept as scheduler_config.json. */
        val CONFIGS = listOf(
            c("model_index.json", "model_index.json", 536L, "f2dcd899e03be059304cc980a87bb9389008ba2f"),
            c("scheduler/scheduler_config.json", "scheduler/config.json", 274L, "0bdb1b0ee10b0b31745d2654369613d432dc297a"),
            c("text_encoder/config.json", "text_encoder/config.json", 613L, "5ebd923ce51522c605f64ab3d26ea024672777b6"),
            c("text_encoder_2/config.json", "text_encoder_2/config.json", 782L, "b00a8a6908682a2091f1194b81f220fd2b67c41c"),
            c("tokenizer/merges.txt", "tokenizer/merges.txt", 524619L, "76e821f1b6f0a9709293c3b6b51ed90980b3166b"),
            c("tokenizer/special_tokens_map.json", "tokenizer/special_tokens_map.json", 588L, "cf0682d6de72c1547f41b4f6d7c59f62deffef94"),
            c("tokenizer/tokenizer_config.json", "tokenizer/tokenizer_config.json", 705L, "180a4e1be2a7d0b38a44108d6f24f585f35147b1"),
            c("tokenizer/vocab.json", "tokenizer/vocab.json", 1059962L, "469be27c5c010538f845f518c4f5e8574c78f7c8"),
            c("tokenizer_2/special_tokens_map.json", "tokenizer_2/special_tokens_map.json", 2543L, "17ade346a1042cbe0c1436f5bedcbd85c099d582"),
            c("tokenizer_2/spiece.model", "tokenizer_2/spiece.model", 791656L, "d60acb128cf7b7f2536e8f38a5b18a05535c9e14c7a355904270e15b0945ea86"),
            c("tokenizer_2/tokenizer.json", "tokenizer_2/tokenizer.json", 2424235L, "21ed409afa3df5a822caa0fd5da30d13941f90b5"),
            c("tokenizer_2/tokenizer_config.json", "tokenizer_2/tokenizer_config.json", 20817L, "b336fa236135e6c87e246485e4d69e415cc57da0"),
            c("transformer/config.json", "transformer/config.json", 321L, "67e7b3526946734ed5f9014dc8fc2557714cce3e"),
            c("vae/config.json", "vae/config.json", 774L, "b43183d0f5f0274bccd8054cd0069fc1d5f64586"),
        )
    }
}

/**
 * The SSTV slides' AI reading: Ollama and the vision model (qwen2.5vl:7b by default), on the processor. Ollama found
 * answering (the system's service, installed by hand): only the model is fetched, through its own API. Else Ollama's
 * official release (v0.40.15, the version run here) is fetched from GitHub, checked against its SHA-256, unpacked into
 * `ollama/` — no sudo, nothing in the system — and run by SatMe-PC beside it (`ollama serve`, its models in
 * `ollama/modeles/`). Never the remote install script: for a system-wide install its command is shown, to be copied.
 */
class MoteurOllamaIa(racine: File, o: OutilsInstallIa, private val url: () -> String = { fr.f4ioz.satcombo.sstv.LectureIa.URL_DEFAUT },
                     private val modele: () -> String = { MODELE_DEFAUT }, private val windows: Boolean = OutilsPc.windows,
                     private val simule: Boolean = false) : MoteurIa("ollama", racine, o) {
    override val nom = "Ollama + qwen2.5vl:7b"
    override val version: String get() = "Ollama $VERSION, " + modele()
    override val dossier = File(racine, "ollama")
    override val licences = listOf(
        Licence("Ollama", "MIT", "https://github.com/ollama/ollama"),
        Licence("Qwen2.5-VL-7B-Instruct (Alibaba Cloud, Qwen)", "Apache-2.0", "https://huggingface.co/Qwen/Qwen2.5-VL-7B-Instruct", t("mia_lic_qwen")))

    private fun base() = url().trim().trimEnd('/')
    /** What the service said, kept a second and a half (the page asks often, an address may be slow to refuse). */
    @Volatile private var sonde: Triple<Long, String?, JSONArray?>? = null
    private fun sonde(): Triple<Long, String?, JSONArray?> {
        sonde?.let { if (System.currentTimeMillis() - it.first < 1500L) return it }
        val v = o.get(base() + "/api/version", 3000)?.let { runCatching { JSONObject(it).optString("version") }.getOrNull() }
        val t = if (v == null) null else o.get(base() + "/api/tags", 4000)?.let { runCatching { JSONObject(it).getJSONArray("models") }.getOrNull() }
        return Triple(System.currentTimeMillis(), v, t).also { sonde = it }
    }
    private fun oublieSonde() { sonde = null }
    fun versionService(): String? = sonde().second
    private fun tags(): JSONArray? = sonde().third
    private fun digest(): String? { val m = modele(); val a = tags() ?: return null
        return (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("name").let { n -> n == m || n == "$m:latest" } }?.optString("digest") }
    fun modelePresent(): Boolean = digest() != null

    /** Ollama unpacked here by SatMe (its program), null when not. */
    fun binaireIci(): File? = listOf(File(dossier, "bin/ollama"), File(dossier, "ollama.exe"), File(dossier, "ollama")).firstOrNull { it.isFile }
    /** Ollama of the system (on the PATH), not SatMe's. */
    private fun binaireSysteme(): String? = o.trouve("ollama")

    override fun utilisable() = versionService() != null && modelePresent()

    override fun statut(): Statut {
        val r = enregistre()
        val marche = utilisable()
        return when {
            r != null && r.has("fini") && (marche || binaireIci() != null) -> Statut.INSTALLE
            r != null -> Statut.PARTIEL
            marche -> Statut.MANUEL
            dossier.isDirectory && (dossier.list()?.isNotEmpty() == true) -> Statut.ETRANGER
            else -> Statut.ABSENT
        }
    }

    private val local: Boolean get() = runCatching { java.net.URI(base()).host?.lowercase() in setOf("localhost", "127.0.0.1", "::1", "[::1]") }.getOrDefault(false)
    /** The release file for this system, null when there is none here. */
    private fun archive(): Fichier? {
        val a = when {
            windows && arch() == "amd64" -> ARCHIVES["windows-amd64"]
            linux && arch() == "amd64" -> ARCHIVES["linux-amd64"]
            linux && arch() == "arm64" -> ARCHIVES["linux-arm64"]
            else -> null
        } ?: return null
        return if (simule) MoteursIaPc.simule(a) else a
    }
    private fun binaireNecessaire() = versionService() == null && binaireSysteme() == null && binaireIci() == null

    override fun refusPlateforme(): String? = when {
        !local -> tf("mia_ollama_distant", base())
        binaireNecessaire() && archive() == null -> t("mia_ollama_plateforme")
        else -> null
    }

    override fun prerequis(): String? = if (binaireNecessaire() && !windows && o.trouve("zstd") == null) t("mia_zstd_absent") else null

    override val telechargeOctets: Long get() = TAILLE_MODELE + if (binaireNecessaire()) (archive()?.octets ?: 0L) else 0L
    override val disqueOctets: Long get() = TAILLE_MODELE + 500_000_000L + if (binaireNecessaire()) 5_500_000_000L else 0L
    override fun restantOctets(): Long = if (modelePresent()) 0L else (disqueOctets - taille(dossier)).coerceAtLeast(0L)
    override fun disque(): File = if (binaireIci() != null || binaireNecessaire()) dossier
        else File(System.getProperty("user.home"), ".ollama").takeIf { it.exists() } ?: File("/usr/share/ollama").takeIf { it.exists() } ?: dossier

    override fun detail(): String {
        val v = versionService()
        return when {
            v != null && binaireIci() != null && serveur != null -> tf("mia_ollama_satme", v) + if (modelePresent()) "" else " · " + tf("mia_ollama_modele_absent", modele())
            v != null -> tf("mia_ollama_service", v) + if (modelePresent()) "" else " · " + tf("mia_ollama_modele_absent", modele())
            binaireIci() != null -> t("mia_ollama_arrete")
            binaireSysteme() != null -> t("mia_ollama_systeme_arrete")
            else -> ""
        }
    }

    override fun commandeManuelle(): String = if (windows) "https://ollama.com/download/windows" else "curl -fsSL https://ollama.com/install.sh | sh"

    // ---------------------------------------------------------------- SatMe's own server

    @Volatile private var serveur: Process? = null
    @Volatile var demarrage: Boolean = false; private set

    /** Starts Ollama (SatMe's, or the system's whose service is stopped), waits until it answers; false when it does not. */
    @Synchronized fun demarre(): Boolean {
        if (versionService() != null) return true
        val ici = binaireIci()
        val bin = ici?.absolutePath ?: binaireSysteme() ?: return false
        val hote = runCatching { java.net.URI(base()).let { (it.host ?: "127.0.0.1") + ":" + (if (it.port > 0) it.port else 11434) } }.getOrDefault("127.0.0.1:11434")
        val env = buildMap {
            put("OLLAMA_HOST", hote)
            if (ici != null) put("OLLAMA_MODELS", File(dossier, "modeles").absolutePath)
        }
        val cmd = if (windows) listOf(bin, "serve") else PhoniePc.prioriteBasse(listOf(bin, "serve"))
        serveur = o.demarre(cmd, env, File(dossier, "ollama.log"))
        if (!arretPrevu) { arretPrevu = true; runCatching { Runtime.getRuntime().addShutdownHook(Thread { arrete() }) } }
        demarrage = true
        try {
            repeat(60) { oublieSonde(); if (versionService() != null) return true; Thread.sleep(if (simule) 10L else 1000L) }
        } finally { demarrage = false }
        return versionService() != null
    }
    @Volatile private var arretPrevu = false

    fun arrete() { serveur?.let { p -> runCatching { p.descendants().forEach { it.destroy() } }; p.destroy() }; serveur = null }

    /** At SatMe-PC's start: SatMe's Ollama started when it was installed by SatMe and nothing answers. */
    fun demarreSiBesoin() {
        if (enregistre()?.has("fini") == true && binaireIci() != null && local && versionService() == null) runCatching { demarre() }
    }

    // ---------------------------------------------------------------- the steps

    override fun etapes(): List<Etape> {
        val l = mutableListOf<Etape>()
        if (binaireNecessaire()) {
            val a = archive() ?: throw IllegalStateException(t("mia_ollama_plateforme"))
            l += Etape("binaire", tf("mia_e_ollama_binaire", VERSION), a.octets, { binaireIci() != null }) {
                val arch = File(dossier, "telechargement")
                telechargeTout(listOf(a), arch)
                val f = File(arch, a.chemin)
                note(t("mia_e_extraction"))
                if (a.chemin.endsWith(".zip")) dezippe(f, dossier)
                else lance(listOf("tar", "-I", "zstd", "-xf", f.absolutePath, "-C", dossier.absolutePath))
                supprimeSous(arch, racine)
                if (binaireIci() == null) throw IllegalStateException(tf("mia_archive", a.chemin))
            }
        }
        l += Etape("service", t("mia_e_ollama_service"), 0L, { versionService() != null }) {
            if (!demarre()) throw IllegalStateException(t("mia_ollama_demarre_pas"))
        }
        l += Etape("modele", tf("mia_e_ollama_modele", modele()), TAILLE_MODELE, { modelePresent() }) { tire() }
        l += Etape("verification", t("mia_e_verification"), 0L) {
            val d = digest() ?: throw IllegalStateException(tf("mia_ollama_modele_absent", modele()))
            if (modele() == MODELE_DEFAUT && d != DIGEST_DEFAUT) note(t("mia_ollama_digest_autre"))
            else note(tf("mia_ollama_digest_ok", d.take(12)))
        }
        return l
    }

    /** `ollama pull` through the API, its progress followed (each layer's bytes added up); Ollama checks each layer's SHA-256. */
    private fun tire() {
        val parCouche = HashMap<String, Long>()
        var erreurOllama = ""
        val ok = o.envoie(base() + "/api/pull", JSONObject().put("model", modele()).put("stream", true).toString(), "POST", { l ->
            val j = runCatching { JSONObject(l) }.getOrNull() ?: return@envoie
            if (j.has("error")) { erreurOllama = j.optString("error"); return@envoie }
            if (j.has("digest") && j.has("completed")) { parCouche[j.optString("digest")] = j.optLong("completed"); avance(parCouche.values.sum()) }
            else j.optString("status").takeIf { it.isNotBlank() && !it.startsWith("pulling") }?.let { note(it) }
        }, { annule })
        if (annule) throw AnnuleIa()
        oublieSonde()
        if (!ok || erreurOllama.isNotEmpty()) throw IllegalStateException(tf("mia_ollama_pull", erreurOllama.ifBlank { "?" }))
        tireParSatme = true
    }
    private var tireParSatme: Boolean
        get() = enregistre()?.optBoolean("modeleTire") == true
        set(v) { val r = enregistre() ?: return; r.put("modeleTire", v); fichierEtat.writeText(r.toString(1), Charsets.UTF_8) }

    override fun avantSuppression() {
        // The model fetched by SatMe into a system Ollama: taken back from it (its other models untouched).
        if (binaireIci() == null && tireParSatme && versionService() != null)
            o.envoie(base() + "/api/delete", JSONObject().put("model", modele()).toString(), "DELETE")
        arrete(); oublieSonde()
    }

    /** A zip unpacked into [dans] (no entry outside it). */
    private fun dezippe(zip: File, dans: File) {
        val racineZ = dans.canonicalFile
        ZipInputStream(zip.inputStream().buffered()).use { z ->
            while (true) {
                if (annule) throw AnnuleIa()
                val e = z.nextEntry ?: break
                val f = File(dans, e.name).canonicalFile
                if (!f.path.startsWith(racineZ.path + File.separator)) continue
                if (e.isDirectory) f.mkdirs() else { f.parentFile.mkdirs(); f.outputStream().use { z.copyTo(it) } }
            }
        }
    }

    companion object {
        const val VERSION = "0.40.15"
        const val MODELE_DEFAUT = "qwen2.5vl:7b"
        /** The manifest's print of qwen2.5vl:7b as pulled and run on SatMe-PC (registry.ollama.ai, November 2026). */
        const val DIGEST_DEFAUT = "5ced39dfa4bac325dc183dd1e4febaa1c46b3ea28bce48896c8e69c1e79611cc"
        const val TAILLE_MODELE = 5_969_245_856L
        private const val GH = "https://github.com/ollama/ollama/releases/download/v$VERSION/"
        val ARCHIVES = mapOf(
            "linux-amd64" to Fichier("ollama-linux-amd64.tar.zst", GH + "ollama-linux-amd64.tar.zst", 1543547172L,
                "sha256:628c018404a4206493efd38e46251c154ede5141b8b8dc85c659b3b027c47379"),
            "linux-arm64" to Fichier("ollama-linux-arm64.tar.zst", GH + "ollama-linux-arm64.tar.zst", 1600157086L,
                "sha256:7f699ead5cdb4ae1ed89b888b148a238af188708800871e1889ab9dcee95f247"),
            "windows-amd64" to Fichier("ollama-windows-amd64.zip", GH + "ollama-windows-amd64.zip", 1614941966L,
                "sha256:9ca74a7ab66ec86870b1eecac7df160df08dc4e3a291ab5d2d59bcf9310221c6"),
        )
    }
}

/** An engine installed by SatMe's older installers (speech-to-text, translation, voices, the SSTV denoiser), seen through the same door. */
class MoteurExterneIa(val id: String, val nom: String, val taille: String, val licence: String,
                      private val installe: () -> Boolean, private val lance: () -> String?, private val suivi: () -> JSONObject) {
    fun installe(): String? = if (installe.invoke()) t("mia_deja_installe") else lance()
    fun json(): JSONObject {
        val s = suivi()
        val i = installe.invoke()
        return JSONObject().put("id", id).put("nom", nom).put("statut", if (i) "installe" else "absent").put("installe", i)
            .put("enCours", s.optBoolean("enCours")).put("etape", s.optString("etape")).put("erreur", s.optString("erreur"))
            .put("progres", s.optDouble("progres", 0.0)).put("telecharge", taille).put("externe", true)
            .put("licences", JSONArray().put(JSONObject().put("nom", nom).put("licence", licence).put("url", "").put("note", "")))
    }
}

/**
 * The optional AI engines in one place (`/api/moteurs-ia`): what is there, installed by SatMe or by hand, what can be
 * installed now (card, room, licences), the installations under way. GET `/api/moteurs-ia` (all), `/api/moteurs-ia/<id>`;
 * POST `/api/moteurs-ia/<id>/installe?accepte=1`, `/annule`, `/desinstalle`. The weights are never part of SatMe: they
 * come from their own source when the user asks. Nothing of it in the demonstration (unless simulated).
 */
class MoteursIaPc(val racine: File, val outils: OutilsInstallIa = OutilsInstallIaReels(), val simule: Boolean = false,
                  scriptMusique: () -> File = { File(racine, "musique/genere.sh") }, scriptImage: () -> File = { File(racine, "image-ia/genere.sh") },
                  urlOllama: () -> String = { fr.f4ioz.satcombo.sstv.LectureIa.URL_DEFAUT }, modeleOllama: () -> String = { MoteurOllamaIa.MODELE_DEFAUT }) {

    val ollama = MoteurOllamaIa(racine, outils, urlOllama, modeleOllama, simule = simule)
    val musique = MoteurMusiqueIa(racine, outils, scriptMusique, simule)
    val image = MoteurImageIa(racine, outils, scriptImage, simule)
    val moteurs: List<MoteurIa> = listOf(ollama, musique, image)
    /** The older ones, added by Main (whisper, traduction, voix, clonage, scunet). */
    val externes = mutableListOf<MoteurExterneIa>()

    /** A pass under way or near (its words), set by Main. */
    var occupe: () -> String? = { null }
        set(v) { field = v; moteurs.forEach { it.occupe = v } }
    var refusDemo: () -> String? = { null }
        set(v) { field = v; moteurs.forEach { it.refusDemo = v } }

    fun moteur(id: String): MoteurIa? = moteurs.firstOrNull { it.id == id }

    fun json(): JSONObject {
        val g = outils.gpu()
        return JSONObject().put("ok", true).put("simule", simule)
            .put("gpu", g?.let { JSONObject().put("nom", it.nom).put("mib", it.mib) } ?: JSONObject.NULL)
            .put("libre", MoteurIa.go(outils.libre(racine))).put("textes", textes())
            .put("moteurs", JSONArray(moteurs.map { it.json() } + externes.map { it.json() }))
    }

    /** The page's words (the page itself is the same in both languages). */
    private fun textes(): JSONObject = JSONObject().apply {
        for (k in listOf("installer", "reprendre", "annuler", "desinstaller", "desinstaller_q", "accepte", "licences", "installe", "manuel", "absent",
                "partiel", "etranger", "en_cours", "pause", "echec", "telecharge", "disque", "carte", "commande", "dossier", "refus", "fini", "simule"))
            put(k, t("mia_p_$k"))
    }

    fun sert(chemin: String, methode: String, p: (String) -> String): ReponseWeb {
        val reste = chemin.removePrefix("/api/moteurs-ia").trim('/')
        if (reste.isEmpty()) return json(json())
        val id = reste.substringBefore('/'); val action = reste.substringAfter('/', "")
        val ext = externes.firstOrNull { it.id == id }
        val m = moteur(id)
        if (m == null && ext == null) return json(JSONObject().put("ok", false).put("erreur", "inconnu : $id"))
        if (action.isEmpty() || methode != "POST") return json((m?.json() ?: ext!!.json()).put("ok", true).put("simule", simule).put("textes", textes()))
        val raison = when (action) {
            "installe" -> if (m != null) m.installe(p("accepte") == "1") else refusDemo() ?: ext!!.installe()
            "annule" -> { m?.annule(); null }
            "desinstalle" -> if (m != null) m.desinstalle() else "—"
            else -> "inconnu : $action"
        }
        return json(JSONObject().put("ok", raison == null).put("erreur", raison ?: "").put("moteur", m?.json() ?: ext!!.json()))
    }

    private fun json(o: JSONObject) = ReponseWeb("200 OK", "application/json; charset=utf-8", o.toString().toByteArray())

    companion object {
        /** The fake bytes for [url] (a few hundred kilobytes, always the same). */
        fun contenuSimule(url: String): ByteArray {
            val n = 50_000 + (url.hashCode() and 0x3ffff)
            val graine = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            return ByteArray(n) { i -> (graine[i % graine.size].toInt() xor (i * 31)).toByte() }
        }
        /** The same file as a fake one: its bytes and print those of [contenuSimule]. */
        fun simule(f: MoteurIa.Fichier): MoteurIa.Fichier {
            val u = "simule://" + f.url.substringAfter("://")
            val b = contenuSimule(u)
            val sha = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
            return MoteurIa.Fichier(f.chemin, u, b.size.toLong(), "sha256:$sha")
        }
    }
}

/** 8 Go cards report 8192 MiB (some a little less). */
const val VRAM_8_GO = 7800
