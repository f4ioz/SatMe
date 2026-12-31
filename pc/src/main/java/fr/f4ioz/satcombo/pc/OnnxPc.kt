/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.io.File
import java.net.URLClassLoader

/**
 * ONNX Runtime beside SatMe: its jar, downloaded into `ia/`, loaded once per
 * run in its own class loader (its native library loads once per process),
 * shared by what uses it — the pictures' denoiser ([IaSstvPc]) and the
 * reader of their texts ([LecteurSstvPc]).
 */
object OnnxPc {
    /** The classes run inside the loader, with ONNX Runtime. */
    private val SESSIONS = listOf("fr.f4ioz.satcombo.pc.OnnxSessionIa", "fr.f4ioz.satcombo.pc.OnnxSessionTexte")

    /** ONNX Runtime's classes from its jar, and [SESSIONS] with them (their bytes read from SatMe's own jar): the rest of SatMe from SatMe. */
    private class Chargeur(jar: File, private val parent0: ClassLoader) : URLClassLoader(arrayOf(jar.toURI().toURL()), parent0) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(getClassLoadingLock(name)) {
            findLoadedClass(name) ?: when {
                name.startsWith("ai.onnxruntime.") -> findClass(name)
                SESSIONS.any { name == it || name.startsWith("$it$") } -> {
                    val b = parent0.getResourceAsStream(name.replace('.', '/') + ".class")?.use { it.readBytes() } ?: throw ClassNotFoundException(name)
                    defineClass(name, b, 0, b.size)
                }
                else -> super.loadClass(name, resolve)
            }.also { if (resolve) resolveClass(it) }
        }
    }

    @Volatile private var chargeur: Chargeur? = null

    /** ONNX Runtime was loaded in this run: its files are in use until SatMe-PC stops. */
    val charge: Boolean get() = chargeur != null

    /** A session of [classe] on [modele], [fils] threads, ONNX Runtime from [jar]. */
    @Synchronized fun session(jar: File, classe: String, modele: File, fils: Int): Any {
        val c = chargeur ?: Chargeur(jar, OnnxPc::class.java.classLoader).also { chargeur = it }
        return c.loadClass("fr.f4ioz.satcombo.pc.$classe").getConstructor(String::class.java, Int::class.javaPrimitiveType).newInstance(modele.absolutePath, fils)
    }
}
