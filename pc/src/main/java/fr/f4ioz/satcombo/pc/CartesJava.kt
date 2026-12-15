/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.util.concurrent.ConcurrentHashMap
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Mixer

/**
 * Lot « fuiteson » (15/12/2026): Java's list of sound cards, read again at most every [DUREE_MS].
 *
 * Seen: SatMe-PC grew by about 2 GB an hour outside the Java heap and was killed by the kernel (14 GB, night of 14-15/12).
 * A jemalloc profile put it all in libdbus, under `iteratePCMDevices` → `snd_pcm_open` → PipeWire's ALSA plugin
 * (`pw_context_new` loads a module that registers on D-Bus and never gives it back). Every [AudioSystem.getMixerInfo] and
 * every [AudioSystem.getMixer] makes Java's ALSA provider walk the devices again, which opens PipeWire's PCM: about 15 kB lost
 * each time, measured alone. The pages ask for the card lists several times a second, hence the growth.
 *
 * The cure: everyone asks here. The list is kept [DUREE_MS]; a name not in it is looked for again at once (a card just
 * plugged in), at most every [RELECTURE_MIN_MS]. The mixers are kept by name (Java keeps the same objects anyway) and
 * forgotten with [MixersJava.oublie].
 */
object CartesJava {
    const val DUREE_MS = 30_000L
    const val RELECTURE_MIN_MS = 3_000L

    @Volatile var horloge: () -> Long = System::currentTimeMillis
    /** What the system lists (replaced by the tests). */
    @Volatile var lecture: () -> Array<Mixer.Info> = { AudioSystem.getMixerInfo() }
    /** Java's mixer for one card (replaced by the tests). */
    @Volatile var fabrique: (Mixer.Info) -> Mixer = { AudioSystem.getMixer(it) }

    @Volatile private var infos: Array<Mixer.Info>? = null
    @Volatile private var luMs = 0L
    private val mixers = ConcurrentHashMap<String, Mixer>()
    /** How many times the system was really asked (for the tests and the log). */
    @Volatile var lectures = 0; private set

    @Synchronized private fun relit(): Array<Mixer.Info> {
        val l = lecture()
        lectures++
        // A card plugged in, pulled out or renumbered: Java builds its mixers again, so ours are all forgotten.
        if (infos?.map { it.name } != l.map { it.name }) mixers.clear()
        infos = l; luMs = horloge()
        return l
    }

    /** The cards, as Java listed them at most [DUREE_MS] ago. */
    fun infos(): Array<Mixer.Info> {
        val l = infos
        if (l != null && horloge() - luMs < DUREE_MS) return l
        return relit()
    }

    /** The names only. */
    fun noms(): List<String> = infos().map { it.name }

    /** Card [nom]; when the kept list does not have it, the system is asked again (at most every [RELECTURE_MIN_MS]). */
    fun info(nom: String): Mixer.Info? {
        infos().firstOrNull { it.name == nom }?.let { return it }
        synchronized(this) {
            if (horloge() - luMs < RELECTURE_MIN_MS) return infos?.firstOrNull { it.name == nom }
            return relit().firstOrNull { it.name == nom }
        }
    }

    /** Java's mixer for [info], kept by name. */
    fun mixer(info: Mixer.Info): Mixer = mixers[info.name] ?: fabrique(info).also { mixers[info.name] = it }

    /** Forgets the mixer kept for [nom] (after [MixersJava.oublie], the next [mixer] asks Java again). */
    fun oublieMixer(nom: String) { mixers.remove(nom) }

    /** Forgets everything (tests). */
    @Synchronized fun remet() { infos = null; luMs = 0L; mixers.clear(); lectures = 0 }
}
