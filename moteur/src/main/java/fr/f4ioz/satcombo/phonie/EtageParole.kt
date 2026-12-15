/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import kotlin.concurrent.thread

/**
 * One stage of « Traduction parlée »'s chain — the translation, the synthesis, the playing — each on its own thread with its
 * own short queue, so that while a phrase is played the next is synthesised and the one after is translated (and the
 * recogniser, upstream, writes the one after that). Chained by [suite]: what [travail] makes is handed to the next stage.
 *
 * The queue holds [max] at most (when it is full, the oldest goes: what is said now matters more); one that waited longer
 * than its freshness allows ([perime]) is not worked on. One at a time per stage: two phrases are never played over each
 * other. The thread starts with the first one pushed, and ends with [arrete].
 */
class EtageParole<I : Any, O : Any>(
    private val nom: String,
    private val max: Int,
    private val travail: (I) -> O?,
    private val suite: (O) -> Unit = {},
    /** Whether one taken from the queue is too old to be worked on. */
    private val perime: (I) -> Boolean = { false },
    /** A failure ([travail] threw): told, the stage goes on with the next. */
    private val echec: (I, Throwable) -> Unit = { _, _ -> },
) {
    private val file = ArrayDeque<I>()
    @Volatile private var fil: Thread? = null
    @Volatile private var generation = 0
    /** Dropped because the queue was full. */
    @Volatile var sautees = 0L; private set
    /** Dropped because too old. */
    @Volatile var perimees = 0L; private set
    /** Worked on. */
    @Volatile var faites = 0L; private set
    /** One being worked on now. */
    @Volatile var occupe = false; private set

    @Synchronized fun taille(): Int = file.size

    /** Queues [x] (starting the thread when needed). */
    fun pousse(x: I) {
        synchronized(this) {
            file.addLast(x)
            while (file.size > max) { file.removeFirst(); sautees++ }
            (this as Object).notifyAll()
            if (fil?.isAlive != true) { val g = generation; fil = thread(isDaemon = true, name = "satme-parole-$nom") { boucle(g) } }
        }
    }

    /** Stops the thread (the one being worked on ends first) and empties the queue. */
    fun arrete() = synchronized(this) { generation++; file.clear(); fil = null; (this as Object).notifyAll() }

    /** Empties the queue only. */
    @Synchronized fun vide() { file.clear() }

    /** Waits until nothing is queued nor being worked on, at most [ms]; true when idle. */
    fun attendVide(ms: Long): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { if (taille() == 0 && !occupe) return true; Thread.sleep(5) }
        return taille() == 0 && !occupe
    }

    private fun prend(g: Int): I? = synchronized(this) {
        while (file.isEmpty() && g == generation) (this as Object).wait(500)
        if (g != generation) return null
        occupe = true
        file.removeFirst()
    }

    private fun boucle(g: Int) {
        while (g == generation) {
            val x = prend(g) ?: return
            try {
                if (perime(x)) { perimees++; continue }
                val y = try { travail(x) } catch (e: Throwable) { echec(x, e); null }
                faites++
                if (y != null && g == generation) runCatching { suite(y) }.onFailure { echec(x, it) }
            } finally { occupe = false }
        }
    }
}
