/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The AI engines' installers, with fake tools only: nothing is downloaded, nothing is installed for real. */
class MoteursIaPcTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun racine() = tmp.newFolder("satme")
    private fun attend(m: MoteurIa) { val fin = System.currentTimeMillis() + 20_000; while (m.enCours && System.currentTimeMillis() < fin) Thread.sleep(10); assertFalse("toujours en cours", m.enCours) }

    @Test fun la_musique_s_installe_en_entier_et_devient_disponible() {
        val r = racine(); val o = OutilsInstallIaSimules()
        val m = MoteurMusiqueIa(r, o, simule = true)
        assertEquals(MoteurIa.Statut.ABSENT, m.statut())
        assertNull(m.installe(true)); attend(m)
        assertEquals(m.erreur, "", m.erreur)
        assertEquals(MoteurIa.Statut.INSTALLE, m.statut())
        val d = File(r, "musique")
        assertTrue(File(d, "genere.sh").canExecute()); assertTrue(File(d, "genere.py").isFile)
        assertTrue(File(d, "venv/bin/python").isFile); assertTrue(File(d, "src/pyproject.toml").isFile)
        assertTrue(Files_estLien(File(d, "projet/checkpoints")))
        assertEquals(MoteurMusiqueIa.POIDS.size, MoteurMusiqueIa.POIDS.count { File(d, "modeles/" + it.chemin).isFile })
        val turbo = MoteurMusiqueIa.POIDS.first { it.chemin == "acestep-v15-turbo/model.safetensors" }
        assertEquals("sha256:3f6e0797fad420a39bd33979eb6e840e30989e34a3794e843d23b60ec6e422d7", turbo.empreinte)
        assertTrue(File(d, "SHA256-poids.txt").readText().contains(MoteursIaPc.simule(turbo).empreinte.removePrefix("sha256:") + "  ./acestep-v15-turbo/model.safetensors"))
        // The pinned packages, without their dependencies, and torch from the CUDA 12.8 index.
        assertTrue(o.commandes.any { it.contains("--no-deps") && it.contains("torch==2.10.0+cu128") && it.contains(MoteurMusiqueIa.TORCH_CU128) })
        assertTrue(File(d, "paquets.txt").readText().contains("transformers==4.57.6"))
        assertFalse(File(d, "telechargement").exists())
        // The Journal sees it by itself.
        assertTrue(MusiqueGenereePc(File(r, "journal/musique"), { File(d, "genere.sh") }).disponible())
    }

    @Test fun l_image_s_installe_avec_ses_configurations() {
        val r = racine(); val m = MoteurImageIa(r, OutilsInstallIaSimules(), simule = true)
        assertNull(m.installe(true)); attend(m)
        assertEquals("", m.erreur)
        val d = File(r, "image-ia")
        assertTrue(File(d, "configs/scheduler/scheduler_config.json").isFile)
        assertTrue(File(d, "modeles/flux_ae.safetensors").isFile)
        assertTrue(IllustrationActivitePc(File(r, "illustrations-ia"), { File(d, "genere.sh") }).disponible())
    }

    @Test fun une_installation_faite_a_la_main_est_reconnue_et_jamais_touchee() {
        val r = racine()
        val d = File(r, "musique").apply { mkdirs() }
        File(d, "genere.sh").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
        File(d, "venv/bin").mkdirs(); File(d, "venv/bin/python").writeText("")
        File(d, "modeles").mkdirs(); File(d, "modeles/poids.bin").writeText("à moi")
        val o = OutilsInstallIaSimules()
        val m = MoteurMusiqueIa(r, o, simule = true)
        assertEquals(MoteurIa.Statut.MANUEL, m.statut())
        assertTrue(m.json().getBoolean("installe")); assertFalse(m.json().getBoolean("desinstallable"))
        assertNotNull(m.installe(true))
        assertNotNull(m.desinstalle())
        assertEquals("à moi", File(d, "modeles/poids.bin").readText())
        assertTrue(o.telechargees.isEmpty()); assertTrue(o.commandes.isEmpty()); assertFalse(m.fichierEtat.exists())
    }

    @Test fun un_script_regle_ailleurs_compte_comme_installe_a_la_main() {
        val r = racine(); val ailleurs = tmp.newFolder("ailleurs")
        File(ailleurs, "genere.sh").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
        File(ailleurs, "venv/bin").mkdirs(); File(ailleurs, "venv/bin/python").writeText(""); File(ailleurs, "modeles").mkdirs(); File(ailleurs, "modeles/x").writeText("x")
        val m = MoteurImageIa(r, OutilsInstallIaSimules(), { File(ailleurs, "genere.sh") }, simule = true)
        assertEquals(MoteurIa.Statut.MANUEL, m.statut())
    }

    @Test fun un_dossier_qui_n_est_pas_de_satme_n_est_pas_ecrit() {
        val r = racine(); File(r, "image-ia").mkdirs(); File(r, "image-ia/notes.txt").writeText("x")
        val o = OutilsInstallIaSimules(); val m = MoteurImageIa(r, o, simule = true)
        assertEquals(MoteurIa.Statut.ETRANGER, m.statut())
        assertNotNull(m.installe(true)); assertTrue(o.telechargees.isEmpty())
    }

    @Test fun sans_carte_ou_avec_une_petite_carte_refus_propre() {
        val r = racine()
        val sans = OutilsInstallIaSimules(carte = null)
        val m = MoteurMusiqueIa(r, sans, simule = true)
        val refus = m.installe(true)
        assertNotNull(refus); assertTrue(refus!!, refus.contains("NVIDIA"))
        assertFalse(m.enCours); assertTrue(sans.telechargees.isEmpty()); assertFalse(m.fichierEtat.exists())
        val petite = MoteurImageIa(r, OutilsInstallIaSimules(carte = GpuIa("GTX 1060", 6144)), simule = true)
        assertTrue(petite.installe(true)!!.contains("GTX 1060"))
        // Ollama runs on the processor: no card needed.
        val o = OutilsInstallIaSimules(carte = null)
        val ol = MoteurOllamaIa(r, o, simule = true, windows = false)
        assertNull(ol.refusMateriel())
    }

    @Test fun faute_de_place_refus_avant_tout_telechargement() {
        val r = racine(); val o = OutilsInstallIaSimules(libreOctets = 2_000_000_000L)
        val m = MoteurImageIa(r, o, simule = true)
        val refus = m.installe(true)
        assertNotNull(refus); assertTrue(refus!!, refus.contains("Go") || refus.contains("GB"))
        assertTrue(o.telechargees.isEmpty()); assertFalse(m.fichierEtat.exists())
    }

    @Test fun les_licences_doivent_etre_acceptees_et_pas_pendant_un_passage() {
        val r = racine(); val m = MoteurImageIa(r, OutilsInstallIaSimules(), simule = true)
        assertNotNull(m.installe(false)); assertFalse(m.enCours)
        m.occupe = { "passage de ISS dans 4 min" }
        assertTrue(m.installe(true)!!.contains("ISS")); assertFalse(m.enCours)
        assertTrue(m.json().getJSONArray("licences").toString().contains("Apache-2.0"))
    }

    @Test fun une_somme_fausse_rejette_le_fichier_puis_la_reprise_continue() {
        val r = racine(); val o = OutilsInstallIaSimules()
        val m = MoteurImageIa(r, o, simule = true)
        val vise = MoteursIaPc.simule(MoteurImageIa.POIDS[1])
        o.corrompues += vise.url
        assertNull(m.installe(true)); attend(m)
        assertTrue(m.erreur, m.erreur.isNotEmpty())
        assertFalse(File(r, "image-ia/modeles/" + vise.chemin).exists()); assertFalse(File(r, "image-ia/modeles/" + vise.chemin + ".part").exists())
        assertEquals(MoteurIa.Statut.PARTIEL, m.statut())
        val pipAvant = o.commandes.count { it.contains("pip") }
        o.corrompues.clear()
        assertNull(m.installe(true)); attend(m)
        assertEquals("", m.erreur)
        assertEquals(MoteurIa.Statut.INSTALLE, m.statut())
        // The steps done before were not run again; the first weight, already right, not fetched twice.
        assertEquals(pipAvant, o.commandes.count { it.contains("pip") })
        assertEquals(1, o.telechargees.count { it == MoteursIaPc.simule(MoteurImageIa.POIDS[0]).url })
    }

    @Test fun apres_une_coupure_le_telechargement_reprend_ou_il_en_etait() {
        val r = racine(); val o = OutilsInstallIaSimules()
        val m = MoteurMusiqueIa(r, o, simule = true)
        val vise = MoteursIaPc.simule(MoteurMusiqueIa.POIDS[7])
        o.coupees += vise.url
        assertNull(m.installe(true)); attend(m)
        assertTrue(m.erreur.isNotEmpty())
        val part = File(r, "musique/modeles/" + vise.chemin + ".part")
        assertTrue(part.isFile); assertTrue(part.length() in 1 until vise.octets)
        assertNull(m.installe(true)); attend(m)
        assertEquals("", m.erreur)
        assertEquals(2, o.telechargees.count { it == vise.url })
        assertTrue(MoteurIa.empreinteOk(File(r, "musique/modeles/" + vise.chemin), vise.empreinte))
    }

    @Test fun annuler_garde_ce_qui_est_fait() {
        val r = racine(); val o = OutilsInstallIaSimules(lenteurMs = 30)
        val m = MoteurImageIa(r, o, simule = true)
        assertNull(m.installe(true)); Thread.sleep(60); m.annule(); attend(m)
        assertEquals("", m.erreur)
        assertEquals(MoteurIa.Statut.PARTIEL, m.statut())
        o.lenteurMs = 0
        assertNull(m.installe(true)); attend(m)
        assertEquals(MoteurIa.Statut.INSTALLE, m.statut())
    }

    @Test fun desinstaller_n_efface_que_le_dossier_de_satme() {
        val r = racine(); File(r, "reglages.properties").writeText("garde")
        val m = MoteurMusiqueIa(r, OutilsInstallIaSimules(), simule = true)
        assertNull(m.installe(true)); attend(m)
        assertNull(m.desinstalle())
        assertFalse(File(r, "musique").exists()); assertFalse(m.fichierEtat.exists())
        assertEquals("garde", File(r, "reglages.properties").readText())
        assertEquals(MoteurIa.Statut.ABSENT, m.statut())
        // Never outside SatMe's folder, never the folder itself.
        assertFalse(MoteurIa.supprimeSous(tmp.root, r)); assertFalse(MoteurIa.supprimeSous(r, r)); assertTrue(r.isDirectory)
    }

    @Test fun ollama_du_systeme_avec_le_modele_reconnu_et_garde() {
        val r = racine(); val o = OutilsInstallIaSimules().apply { ollamaEnMarche = true; modelesOllama += MoteurOllamaIa.MODELE_DEFAUT }
        val m = MoteurOllamaIa(r, o, simule = true, windows = false)
        assertEquals(MoteurIa.Statut.MANUEL, m.statut())
        assertNotNull(m.installe(true)); assertNotNull(m.desinstalle())
        assertTrue(o.supprimesOllama.isEmpty()); assertTrue(MoteurOllamaIa.MODELE_DEFAUT in o.modelesOllama)
    }

    @Test fun ollama_du_systeme_sans_le_modele_seul_le_modele_est_tire() {
        val r = racine(); val o = OutilsInstallIaSimules().apply { ollamaEnMarche = true; modelesOllama += "autre:1b" }
        val m = MoteurOllamaIa(r, o, simule = true, windows = false)
        assertNull(m.installe(true)); attend(m)
        assertEquals("", m.erreur)
        assertTrue(o.telechargees.isEmpty())
        assertEquals(MoteurIa.Statut.INSTALLE, m.statut())
        assertTrue(m.lignes().any { it.contains("5ced39dfa4ba") })
        // Uninstalled: the model SatMe fetched taken back, the other one kept.
        assertNull(m.desinstalle())
        assertEquals(listOf(MoteurOllamaIa.MODELE_DEFAUT), o.supprimesOllama); assertTrue("autre:1b" in o.modelesOllama)
    }

    @Test fun sans_ollama_la_version_officielle_est_installee_lancee_puis_le_modele() {
        val r = racine(); val o = OutilsInstallIaSimules()
        val m = MoteurOllamaIa(r, o, simule = true, windows = false)
        assertEquals(MoteurIa.Statut.ABSENT, m.statut())
        assertNull(m.installe(true)); attend(m)
        assertEquals("", m.erreur)
        assertNotNull(m.binaireIci())
        assertTrue(o.commandes.any { it.firstOrNull()?.endsWith("tar") == true && "zstd" in it })
        assertTrue(o.commandes.any { it.lastOrNull() == "serve" })
        assertEquals(MoteurIa.Statut.INSTALLE, m.statut())
        assertFalse(File(r, "ollama/telechargement").exists())
    }

    @Test fun ollama_sans_zstd_ou_sur_une_autre_machine_explique_quoi_faire() {
        val r = racine(); val o = OutilsInstallIaSimules().apply { programmes.remove("zstd") }
        assertTrue(MoteurOllamaIa(r, o, simule = true, windows = false).installe(true)!!.contains("apt install zstd"))
        val loin = MoteurOllamaIa(r, OutilsInstallIaSimules(), url = { "http://192.168.0.50:11434" }, simule = true, windows = false)
        assertTrue(loin.installe(true)!!.contains("192.168.0.50"))
        assertTrue(MoteurOllamaIa(r, o, windows = false).commandeManuelle().contains("ollama.com/install.sh"))
    }

    @Test fun empreintes_sha256_et_git() {
        val f = tmp.newFile("x"); f.writeText("hello\n")
        assertTrue(MoteurIa.empreinteOk(f, "git:ce013625030ba8dba906f756967f9e9ca394464a"))
        assertTrue(MoteurIa.empreinteOk(f, "sha256:5891b5b522d5df086d0ff0b110fbd9d21bb4fc7163af34d08286a2e846f6be03"))
        assertFalse(MoteurIa.empreinteOk(f, "sha256:00"))
    }

    @Test fun l_api_donne_l_etat_et_refuse_sans_licence() {
        val r = racine(); val p = MoteursIaPc(r, OutilsInstallIaSimules(), simule = true)
        val tout = JSONObject(String(p.sert("/api/moteurs-ia", "GET") { "" }.corps))
        val ids = (0 until tout.getJSONArray("moteurs").length()).map { tout.getJSONArray("moteurs").getJSONObject(it).getString("id") }
        assertEquals(listOf("ollama", "musique", "image"), ids)
        val non = JSONObject(String(p.sert("/api/moteurs-ia/image/installe", "POST") { "" }.corps))
        assertFalse(non.getBoolean("ok"))
        p.refusDemo = { "démonstration" }
        assertEquals("démonstration", JSONObject(String(p.sert("/api/moteurs-ia/image/installe", "POST") { if (it == "accepte") "1" else "" }.corps)).getString("erreur"))
    }
}
