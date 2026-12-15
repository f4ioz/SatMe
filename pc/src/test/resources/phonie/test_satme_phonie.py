# SatMe — amateur radio satellite tracking
# Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
# SPDX-License-Identifier: GPL-2.0-or-later
#
# Free software under the GNU GPL, version 2 or later. Without any warranty.
# The full licence text is in the LICENSE file.
"""satme_phonie.py's own parts (no Whisper model, no network): run by PhoniePythonTest when the environment exists."""
import os
import sys
import unittest

sys.path.insert(0, os.environ.get("SATME_PHONIE_DIR", os.path.dirname(os.path.abspath(__file__))))
import satme_phonie as p  # noqa: E402
import numpy as np  # noqa: E402

RATE = 16000


def voix(duree, f0=140.0, seed=1):
    """A voiced sound: a fundamental and its harmonics, a slow syllable rhythm."""
    t = np.arange(int(duree * RATE)) / RATE
    x = sum(np.sin(2 * np.pi * f0 * k * t) / k for k in range(1, 12))
    return (x * (0.5 + 0.5 * np.sin(2 * np.pi * 3 * t)) * 0.15).astype(np.float32)


def souffle(duree, niveau=0.05, seed=2):
    return (np.random.RandomState(seed).randn(int(duree * RATE)) * niveau).astype(np.float32)


class Masque(unittest.TestCase):
    def test_voix_dans_le_souffle(self):
        a = np.concatenate([souffle(4, seed=1), voix(4) + souffle(4, seed=3), souffle(4, seed=4)])
        m = p.masque_modulation(a, RATE)
        n = len(m)
        tiers = n // 3
        self.assertLess(m[:tiers - 4].mean(), 0.15)
        self.assertGreater(m[tiers + 4:2 * tiers - 4].mean(), 0.8)
        self.assertLess(m[2 * tiers + 4:].mean(), 0.15)

    def test_trop_court(self):
        self.assertIsNone(p.masque_modulation(souffle(0.1), RATE))

    def test_part_modulee(self):
        m = np.array([False] * 10 + [True] * 10)
        self.assertEqual(p.part_modulee(m, 0.0, 0.2, RATE), 0.0)
        self.assertEqual(p.part_modulee(None, 0.0, 1.0, RATE), 1.0)
        self.assertGreater(p.part_modulee(m, 0.35, 0.6, RATE), 0.9)


class Nettoyage(unittest.TestCase):
    def test_silence_la_ou_rien(self):
        a = np.concatenate([souffle(4, seed=1), voix(4) + souffle(4, seed=3), souffle(4, seed=4)])
        m = p.masque_modulation(a, RATE)
        y = p.nettoie_audio(a, m, RATE)
        self.assertEqual(len(y), len(a))
        self.assertLess(np.sqrt(np.mean(y[:3 * RATE] ** 2)), 1e-3)
        self.assertGreater(np.sqrt(np.mean(y[5 * RATE:7 * RATE] ** 2)), 0.02)
        self.assertTrue(np.all(np.abs(y) <= 1.0))

    def test_hors_bande(self):
        t = np.arange(8 * RATE) / RATE
        grave = (0.3 * np.sin(2 * np.pi * 80 * t)).astype(np.float32)
        y = p.nettoie_audio(grave, None, RATE, debruite=False, agc=False, silence=False)
        self.assertLess(np.sqrt(np.mean(y ** 2)), 0.3 * 0.7071 / 10)

    def test_court_inchange(self):
        a = souffle(0.05)
        self.assertEqual(len(p.nettoie_audio(a, None, RATE)), len(a))


class Inventees(unittest.TestCase):
    def test_phrases_connues(self):
        self.assertTrue(p.invente("Sous-titrage ST' 501"))
        self.assertTrue(p.invente("Thanks for watching!"))
        self.assertTrue(p.invente("Merci d'avoir regardé cette vidéo."))
        self.assertFalse(p.invente("Foxtrot four India Oscar Zulu, over."))

    def test_boucles(self):
        self.assertTrue(p.boucle_mots("yes yes yes yes yes"))
        self.assertTrue(p.boucle_mots("de la de la de la de la"))
        self.assertFalse(p.boucle_mots("CQ CQ CQ CQ CQ"))
        self.assertFalse(p.boucle_mots("CQ CQ de F4IOZ"))


class Langue(unittest.TestCase):
    class Info:
        def __init__(self, langue, proba, probs=()):
            self.language, self.language_probability, self.all_language_probs = langue, proba, list(probs)

    def test_dans_la_liste(self):
        self.assertIsNone(p.langue_restreinte(self.Info("en", 0.3), ["fr", "en"]))

    def test_sur_de_lui(self):
        # A Dutch QSO on the ISS repeater stays Dutch, even when the engine is not sure.
        self.assertIsNone(p.langue_restreinte(self.Info("nl", 0.4), ["fr", "en"]))

    def test_souffle_pris_pour_du_russe(self):
        i = self.Info("ru", 0.9, [("ru", 0.4), ("en", 0.25), ("fr", 0.05)])
        self.assertEqual(p.langue_restreinte(i, ["fr", "en"]), "en")

    def test_sans_liste(self):
        self.assertIsNone(p.langue_restreinte(self.Info("ru", 0.2), []))


class Options(unittest.TestCase):
    def test_ameliorees(self):
        o = p.options_ameliorees({}, 0.5)
        self.assertFalse(o["condition_on_previous_text"])
        self.assertEqual(o["beam_size"], 5)
        self.assertEqual(o["vad_parameters"]["threshold"], 0.5)
        strict, large = p.options_ameliorees({}, 0.0), p.options_ameliorees({}, 1.0)
        self.assertGreater(strict["vad_parameters"]["threshold"], large["vad_parameters"]["threshold"])
        self.assertGreater(strict["log_prob_threshold"], large["log_prob_threshold"])

    def test_vocabulaire(self):
        o = p.options_vocabulaire({"prompt": "x" * 900, "mots": "CQ 73"}, True)
        self.assertEqual(len(o["initial_prompt"]), 600)
        self.assertEqual(o["hotwords"], "CQ 73")
        self.assertNotIn("hotwords", p.options_vocabulaire({"mots": "CQ"}, False))
        self.assertNotIn("hotwords", p.options_vocabulaire({"mots": "CQ", "sans_mots": True}, True))
        self.assertNotIn("hotwords", p.options_vocabulaire({"mots": "CQ", "ameliore": True}, True))


class Segment:
    def __init__(self, texte, avg_logprob=-0.4, no_speech_prob=0.05):
        self.text, self.avg_logprob, self.no_speech_prob = texte, avg_logprob, no_speech_prob


def morse_audio(texte="CQ CQ DE F4IOZ F4IOZ K", wpm=20, hz=700.0, snr_rms=0.02):
    """Keyed tone in a little hiss (the CW a receiver in SSB gives)."""
    u = 1.2 / wpm
    table = {"C": "-.-.", "Q": "--.-", "D": "-..", "E": ".", "F": "..-.", "4": "....-", "I": "..", "O": "---", "Z": "--..", "K": "-.-"}
    env = []
    for mot in texte.split():
        for c in mot:
            for e in table.get(c, ""):
                env += [1.0] * int((u if e == "." else 3 * u) * RATE) + [0.0] * int(u * RATE)
            env += [0.0] * int(2 * u * RATE)
        env += [0.0] * int(4 * u * RATE)
    env = np.array(env, dtype=np.float32)
    t = np.arange(len(env)) / RATE
    return (0.2 * env * np.sin(2 * np.pi * hz * t)).astype(np.float32) + souffle(len(env) / RATE, snr_rms, seed=5)


class NonVocal(unittest.TestCase):
    def test_cw_est_une_tonalite(self):
        for wpm in (12, 20, 30):
            self.assertTrue(p.sonorite_tonale(morse_audio(wpm=wpm), RATE)[0], wpm)

    def test_porteuse_et_sifflement(self):
        t = np.arange(8 * RATE) / RATE
        self.assertTrue(p.sonorite_tonale((0.2 * np.sin(2 * np.pi * 1000 * t)).astype(np.float32) + souffle(8, 0.02), RATE)[0])

    def test_voix_et_souffle_ne_sont_pas_des_tonalites(self):
        self.assertFalse(p.sonorite_tonale(voix(5) + souffle(5, 0.02), RATE)[0])
        self.assertFalse(p.sonorite_tonale(souffle(8, 0.1), RATE)[0])

    def test_trop_court(self):
        self.assertFalse(p.sonorite_tonale(souffle(0.2), RATE)[0])


class Hallucinations(unittest.TestCase):
    """The user's real case of 29/11/2026: Whisper on CW wrote this, then the translation looped."""
    BOUCLE_FR = ("…et Corg, et Corp… un système électronique et électronique avec un marché intérieur et avec un système électronique "
                 "et électronique et un système électronique et électronique avec un marché")

    def test_traduction_en_boucle_rejetee(self):
        self.assertTrue(p.repetitif(self.BOUCLE_FR))
        self.assertTrue(p.segment_suspect(Segment(self.BOUCLE_FR)))

    def test_phrase_fantome_seule_rejetee(self):
        self.assertTrue(p.segment_suspect(Segment("Thank you.", -0.8, 0.1)))
        self.assertTrue(p.segment_suspect(Segment("Oh", -1.2, 0.5)))
        self.assertTrue(p.segment_suspect(Segment("Thanks for watching!", -0.4, 0.05)))

    def test_cq_de_x_sur_du_cw_peu_sur(self):
        self.assertTrue(p.segment_suspect(Segment("Thank you, Taker 73… CQ de X, CQ de X…", -1.3, 0.5)))

    def test_vrai_qso_garde(self):
        for t in ("CQ CQ CQ, this is Papa Alpha 3 Bravo Uniform, calling CQ and listening. Over.",
                  "PA3BU PA3BU PA3BU, this is F4IOZ, you are five nine.", "See you next time, 73 and good luck.",
                  "Thank you very much for your call. The weather is sunny here and I use a dipole.", "Thank you.",
                  "Ici Fox quatre India Oscar Zoulou, bonsoir à tous, je vous reçois cinq neuf, mon nom est Olivier."):
            self.assertFalse(p.segment_suspect(Segment(t)), t)


class Chemin(unittest.TestCase):
    """The direct pair when there is one, else through English (the same choice as CheminTraduction.kt)."""

    def test_direct_d_abord(self):
        self.assertEqual(["de_fr"], p.chemin_traduction("de", "fr", {"de_fr": "", "de_en": "", "en_fr": ""}))

    def test_pivot_par_l_anglais(self):
        self.assertEqual(["pl_en", "en_fr"], p.chemin_traduction("pl", "fr", {"pl_en": "", "en_fr": ""}))

    def test_meme_langue_et_manque(self):
        self.assertEqual([], p.chemin_traduction("fr", "fr", {}))
        self.assertIsNone(p.chemin_traduction("pl", "fr", {"pl_en": ""}))
        self.assertEqual(["nb_en", "en_fr"], p.chemin_traduction("no", "fr", {"nb_en": "", "en_fr": ""}))


class NettoyageLeger(unittest.TestCase):
    def test_ni_silence_ni_gain(self):
        x = np.concatenate([souffle(1.0), voix(1.0) + souffle(1.0, seed=3), souffle(1.0, seed=4)])
        m = p.masque_modulation(x)
        y = p.nettoie_audio(x, m, agc=False, silence=False, force=0.5)
        self.assertEqual(len(x), len(y))
        # The hiss is lowered a little, not silenced; the voice keeps its level (no AGC).
        e = lambda a: float(np.sqrt(np.mean(a ** 2)))
        self.assertGreater(e(y[:RATE]), 0.2 * e(x[:RATE]))
        self.assertLess(abs(e(y[RATE + 2000:2 * RATE - 2000]) / e(x[RATE + 2000:2 * RATE - 2000]) - 1.0), 0.5)


if __name__ == "__main__":
    unittest.main()
