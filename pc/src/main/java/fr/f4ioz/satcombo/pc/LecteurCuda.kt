/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.skimmer.DescCouche
import fr.f4ioz.satcombo.cw.skimmer.LecteurCw
import fr.f4ioz.satcombo.cw.skimmer.ModeleCw
import java.io.File
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * **The skimmer's network on an NVIDIA graphics card** (« Skimmer IA » › GPU). The same network as [ModeleCw], the same
 * arithmetic, written as a few CUDA kernels (`pc/src/main/cuda/cw_reseau.cu`, shipped as PTX) and run through the
 * driver's own library (`libcuda.so.1` / `nvcuda.dll`, which the NVIDIA driver installs) by Java's foreign-function
 * interface (Java 22 or later). Nothing is downloaded and no CUDA toolkit is needed: the driver compiles the PTX for
 * the card it finds. An AMD or Intel card, no driver, an older Java: [cree] says why not, and the skimmer keeps the
 * processor ([fr.f4ioz.satcombo.cw.skimmer.MaterielIa]).
 *
 * Windows of the same length are read together ([probabilitesLot]): that is where a card wins over a processor, which
 * reads one window after the other. The context waits with the thread asleep (blocking sync), so waiting for the card
 * costs the processor nothing — SatMe-PC's sound keeps its share. Reception only.
 */
class LecteurCuda private constructor(private val api: Api, private val desc: List<DescCouche>, override val nom: String, override val norme: Int = 0) : LecteurCw, AutoCloseable {

    override val gpu: Boolean get() = true

    /** The driver's functions we use. */
    class Api(val lookup: SymbolLookup) {
        private val linker = Linker.nativeLinker()
        private fun h(nom: String, fd: FunctionDescriptor, opt: Boolean = false): MethodHandle? {
            val s = lookup.find(nom)
            if (s.isEmpty) { if (opt) return null; throw IllegalStateException("le pilote n'a pas $nom") }
            return linker.downcallHandle(s.get(), fd)
        }
        private val I = ValueLayout.JAVA_INT; private val L = ValueLayout.JAVA_LONG; private val A = ValueLayout.ADDRESS
        val init = h("cuInit", FunctionDescriptor.of(I, I))!!
        val driverVersion = h("cuDriverGetVersion", FunctionDescriptor.of(I, A))!!
        val deviceCount = h("cuDeviceGetCount", FunctionDescriptor.of(I, A))!!
        val deviceGet = h("cuDeviceGet", FunctionDescriptor.of(I, A, I))!!
        val deviceName = h("cuDeviceGetName", FunctionDescriptor.of(I, A, I, I))!!
        val deviceMem = h("cuDeviceTotalMem_v2", FunctionDescriptor.of(I, A, I))!!
        val deviceAttr = h("cuDeviceGetAttribute", FunctionDescriptor.of(I, A, I, I))!!
        val primaryFlags = h("cuDevicePrimaryCtxSetFlags_v2", FunctionDescriptor.of(I, I, I), true) ?: h("cuDevicePrimaryCtxSetFlags", FunctionDescriptor.of(I, I, I))!!
        val primaryRetain = h("cuDevicePrimaryCtxRetain", FunctionDescriptor.of(I, A, I))!!
        val primaryRelease = h("cuDevicePrimaryCtxRelease_v2", FunctionDescriptor.of(I, I), true) ?: h("cuDevicePrimaryCtxRelease", FunctionDescriptor.of(I, I))!!
        val ctxSet = h("cuCtxSetCurrent", FunctionDescriptor.of(I, L))!!
        val ctxSync = h("cuCtxSynchronize", FunctionDescriptor.of(I))!!
        val modLoad = h("cuModuleLoadData", FunctionDescriptor.of(I, A, A))!!
        val modFunc = h("cuModuleGetFunction", FunctionDescriptor.of(I, A, L, A))!!
        val modUnload = h("cuModuleUnload", FunctionDescriptor.of(I, L))!!
        val alloc = h("cuMemAlloc_v2", FunctionDescriptor.of(I, A, L))!!
        val free = h("cuMemFree_v2", FunctionDescriptor.of(I, L))!!
        val htod = h("cuMemcpyHtoD_v2", FunctionDescriptor.of(I, L, A, L))!!
        val dtoh = h("cuMemcpyDtoH_v2", FunctionDescriptor.of(I, A, L, L))!!
        val launch = h("cuLaunchKernel", FunctionDescriptor.of(I, L, I, I, I, I, I, I, I, L, A, A))!!
        val errName = h("cuGetErrorName", FunctionDescriptor.of(I, I, A), true)
    }

    private val arena = Arena.ofShared()
    private var ctxDevice = 0
    private var ctx = 0L
    private var module = 0L
    private val fonctions = HashMap<String, Long>()
    private val poids = ArrayList<Long>()
    private val tampons = HashMap<String, LongArray>()   // name → [ptr, bytes]
    private val couches = ArrayList<CoucheGpu>()
    private val sortieClasses: Int

    private class CoucheGpu(val d: DescCouche, val p: LongArray)

    init {
        // Called under [cree]'s try: whatever fails there frees what was taken.
        sortieClasses = (desc.last() as DescCouche.Lineaire).cout
    }

    // ------------------------------------------------------------------ driver calls

    private fun ok(code: Any?, quoi: String) {
        val c = code as Int
        if (c != 0) {
            var nom = ""
            api.errName?.let { f -> runCatching { Arena.ofConfined().use { a -> val p = a.allocate(ValueLayout.ADDRESS); f.invoke(c, p); nom = texte(p.get(ValueLayout.ADDRESS, 0).reinterpret(64)) } } }
            throw IllegalStateException("$quoi : erreur CUDA $c $nom".trim())
        }
    }

    private fun alloue(octets: Long): Long = Arena.ofConfined().use { a ->
        val p = a.allocate(ValueLayout.JAVA_LONG)
        ok(api.alloc.invoke(p, octets), "mémoire de la carte ($octets octets)")
        p.get(ValueLayout.JAVA_LONG, 0)
    }

    private fun envoie(dev: Long, x: FloatArray) {
        if (x.isEmpty()) return
        Arena.ofConfined().use { a ->
            val s = a.allocate(x.size * 4L, 8)
            MemorySegment.copy(x, 0, s, ValueLayout.JAVA_FLOAT, 0, x.size)
            ok(api.htod.invoke(dev, s, x.size * 4L), "envoi à la carte")
        }
    }

    private fun televerse(x: FloatArray): Long { val p = alloue(maxOf(4L, x.size * 4L)); poids += p; envoie(p, x); return p }

    private fun tampon(nom: String, octets: Long): Long {
        val t = tampons[nom]
        if (t != null && t[1] >= octets) return t[0]
        if (t != null) ok(api.free.invoke(t[0]), "libération")
        val p = alloue(octets)
        tampons[nom] = longArrayOf(p, octets)
        return p
    }

    private fun fonction(nom: String): Long = fonctions.getOrPut(nom) {
        Arena.ofConfined().use { a ->
            val f = a.allocate(ValueLayout.JAVA_LONG)
            val b = nom.toByteArray(Charsets.US_ASCII)
            val n = a.allocate(b.size + 1L, 1)
            MemorySegment.copy(b, 0, n, ValueLayout.JAVA_BYTE, 0, b.size); n.set(ValueLayout.JAVA_BYTE, b.size.toLong(), 0)
            ok(api.modFunc.invoke(f, module, n), "noyau $nom")
            f.get(ValueLayout.JAVA_LONG, 0)
        }
    }

    private fun lance(a: Arena, nom: String, total: Long, vararg args: Any) {
        val f = fonction(nom)
        val blocs = ((total + 127) / 128).toInt()
        val params = a.allocate(8L * args.size, 8)
        args.forEachIndexed { i, v ->
            val s = a.allocate(8, 8)
            when (v) { is Int -> s.set(ValueLayout.JAVA_INT, 0, v); is Long -> s.set(ValueLayout.JAVA_LONG, 0, v); else -> error("argument $v") }
            params.setAtIndex(ValueLayout.ADDRESS, i.toLong(), s)
        }
        ok(api.launch.invoke(f, blocs, 1, 1, 128, 1, 1, 0, 0L, params, MemorySegment.NULL), "lancement de $nom")
    }

    // ------------------------------------------------------------------ the network

    override fun probabilites(x: FloatArray, t: Int): FloatArray = probabilitesLot(listOf(x), t)[0]

    @Synchronized
    override fun probabilitesLot(xs: List<FloatArray>, t: Int): List<FloatArray> {
        if (xs.isEmpty()) return emptyList()
        val b = xs.size
        ok(api.ctxSet.invoke(ctx), "contexte")
        val bins = (desc.first() as DescCouche.Conv).cin
        val brut = FloatArray(b * t * bins)
        xs.forEachIndexed { i, x -> System.arraycopy(x, 0, brut, i * t * bins, t * bins) }
        var cur = tampon("a0", brut.size * 4L)
        envoie(cur, brut)
        var autre = "a1"; var nomCur = "a0"
        var n = t; var c = bins
        Arena.ofConfined().use { a ->
            for (cg in couches) {
                when (val d = cg.d) {
                    is DescCouche.Conv -> {
                        val to = (n + 2 * d.bord - d.k) / d.pas + 1
                        val y = tampon(autre, b.toLong() * to * d.cout * 4)
                        lance(a, "conv1d", b.toLong() * to * d.cout, cur, cg.p[0], cg.p[1], y, b, n, d.cin, d.cout, d.k, d.pas, d.bord, to, if (d.relu) 1 else 0)
                        cur = y; val t0 = nomCur; nomCur = autre; autre = t0; n = to; c = d.cout
                    }
                    is DescCouche.Gru -> {
                        val gi = tampon("gi", b.toLong() * 2 * n * 3 * d.h * 4)
                        lance(a, "gru_entree", b.toLong() * 2 * n * 3 * d.h, cur, cg.p[0], cg.p[2], gi, b, n, d.cin, d.h)
                        val y = tampon(autre, b.toLong() * n * 2 * d.h * 4)
                        val total = b.toLong() * 2 * d.h
                        for (s in 0 until n) lance(a, "gru_pas", total, gi, cg.p[1], cg.p[3], y, b, n, d.h, s)
                        cur = y; val t0 = nomCur; nomCur = autre; autre = t0; c = 2 * d.h
                    }
                    is DescCouche.Lineaire -> {
                        val y = tampon(autre, b.toLong() * n * d.cout * 4)
                        lance(a, "lineaire_softmax", b.toLong() * n, cur, cg.p[0], cg.p[1], y, b, n, d.cin, d.cout)
                        cur = y; c = d.cout
                    }
                }
            }
            ok(api.ctxSync.invoke(), "attente de la carte")
        }
        val sortie = FloatArray(b * n * c)
        Arena.ofConfined().use { a ->
            val s = a.allocate(sortie.size * 4L, 8)
            ok(api.dtoh.invoke(s, cur, sortie.size * 4L), "lecture de la carte")
            MemorySegment.copy(s, ValueLayout.JAVA_FLOAT, 0, sortie, 0, sortie.size)
        }
        return List(b) { i -> sortie.copyOfRange(i * n * c, (i + 1) * n * c) }
    }

    @Synchronized
    override fun close() {
        runCatching { api.ctxSet.invoke(ctx) }
        for (t in tampons.values) runCatching { api.free.invoke(t[0]) }
        for (p in poids) runCatching { api.free.invoke(p) }
        tampons.clear(); poids.clear()
        if (module != 0L) runCatching { api.modUnload.invoke(module) }
        module = 0L
        runCatching { api.primaryRelease.invoke(ctxDevice) }
    }

    // ------------------------------------------------------------------ setting up

    private fun prepare(dev: Int, ptx: ByteArray) {
        ctxDevice = dev
        // Blocking sync (4): waiting for the card puts the thread to sleep instead of spinning.
        ok(api.primaryFlags.invoke(dev, 4), "réglage du contexte")
        Arena.ofConfined().use { a ->
            val c = a.allocate(ValueLayout.JAVA_LONG)
            ok(api.primaryRetain.invoke(c, dev), "contexte de la carte")
            ctx = c.get(ValueLayout.JAVA_LONG, 0)
        }
        ok(api.ctxSet.invoke(ctx), "contexte")
        Arena.ofConfined().use { a ->
            val src = a.allocate(ptx.size + 1L, 8)
            MemorySegment.copy(ptx, 0, src, ValueLayout.JAVA_BYTE, 0, ptx.size)
            src.set(ValueLayout.JAVA_BYTE, ptx.size.toLong(), 0)
            val m = a.allocate(ValueLayout.JAVA_LONG)
            ok(api.modLoad.invoke(m, src), "chargement des noyaux (PTX)")
            module = m.get(ValueLayout.JAVA_LONG, 0)
        }
        for (d in desc) couches += when (d) {
            is DescCouche.Conv -> CoucheGpu(d, longArrayOf(televerse(d.w), televerse(d.b)))
            is DescCouche.Gru -> CoucheGpu(d, longArrayOf(televerse(d.wih[0] + d.wih[1]), televerse(d.whh[0] + d.whh[1]), televerse(d.bih[0] + d.bih[1]), televerse(d.bhh[0] + d.bhh[1])))
            is DescCouche.Lineaire -> CoucheGpu(d, longArrayOf(televerse(d.w), televerse(d.b)))
        }
    }

    companion object {
        /** A C string (the Java 21 and 22 names for this differ: read it byte by byte). */
        private fun texte(m: MemorySegment): String {
            val o = java.io.ByteArrayOutputStream()
            var i = 0L
            while (i < m.byteSize()) { val c = m.get(ValueLayout.JAVA_BYTE, i); if (c.toInt() == 0) break; o.write(c.toInt()); i++ }
            return o.toString(Charsets.US_ASCII)
        }

        const val PTX = "/fr/f4ioz/satcombo/cw/skimmer/cw_reseau.ptx"

        /** What the driver says about the first NVIDIA card, or why there is none (for the page). */
        class Carte(val nom: String, val memoMo: Long, val capacite: String, val pilote: String)

        private fun nomBiblio(): String {
            val os = System.getProperty("os.name", "").lowercase()
            return when { "win" in os -> "nvcuda"; "mac" in os -> throw IllegalStateException("pas de CUDA sur macOS : calcul sur le processeur"); else -> "libcuda.so.1" }
        }

        /** Other makers' cards (Linux: the DRM devices' vendor ids), to say why the processor is used. */
        fun autresCartes(): String {
            val v = HashSet<String>()
            runCatching {
                File("/sys/class/drm").listFiles { f -> f.name.matches(Regex("card\\d+")) }?.forEach { c ->
                    when (File(c, "device/vendor").takeIf { it.isFile }?.readText()?.trim()?.lowercase()) { "0x1002" -> v += "AMD"; "0x8086" -> v += "Intel"; "0x10de" -> v += "NVIDIA" }
                }
            }
            return v.joinToString(" + ")
        }

        private fun ouvre(): Api {
            if (Runtime.version().feature() < 22) throw IllegalStateException("Java 22 ou plus est nécessaire pour la carte graphique (ici Java ${Runtime.version().feature()}) : calcul sur le processeur")
            val lookup = try { SymbolLookup.libraryLookup(nomBiblio(), Arena.global()) } catch (e: IllegalArgumentException) {
                val autres = autresCartes()
                throw IllegalStateException(if ("NVIDIA" in autres) "carte NVIDIA vue mais pilote CUDA introuvable (${nomBiblio()}) : installez le pilote NVIDIA" else
                    if (autres.isNotEmpty()) "carte $autres : seul CUDA (NVIDIA) est géré, calcul sur le processeur" else "pas de carte NVIDIA ni de pilote CUDA : calcul sur le processeur")
            }
            return Api(lookup)
        }

        /** The first NVIDIA card as the driver sees it; throws, with the reason in words, when there is none. */
        fun detecte(): Carte {
            val api = ouvre()
            Arena.ofConfined().use { a ->
                check(api.init.invoke(0) as Int == 0) { "le pilote NVIDIA ne s'initialise pas (cuInit)" }
                val nb = a.allocate(ValueLayout.JAVA_INT); api.deviceCount.invoke(nb)
                check(nb.get(ValueLayout.JAVA_INT, 0) > 0) { "le pilote NVIDIA ne voit aucune carte" }
                val dev = a.allocate(ValueLayout.JAVA_INT); api.deviceGet.invoke(dev, 0)
                val d = dev.get(ValueLayout.JAVA_INT, 0)
                val nom = a.allocate(256); api.deviceName.invoke(nom, 256, d)
                val mem = a.allocate(ValueLayout.JAVA_LONG); api.deviceMem.invoke(mem, d)
                val ma = a.allocate(ValueLayout.JAVA_INT); val mi = a.allocate(ValueLayout.JAVA_INT)
                api.deviceAttr.invoke(ma, 75, d); api.deviceAttr.invoke(mi, 76, d)
                val ver = a.allocate(ValueLayout.JAVA_INT); api.driverVersion.invoke(ver)
                val v = ver.get(ValueLayout.JAVA_INT, 0)
                return Carte(texte(nom), mem.get(ValueLayout.JAVA_LONG, 0) shr 20, "${ma.get(ValueLayout.JAVA_INT, 0)}.${mi.get(ValueLayout.JAVA_INT, 0)}", "CUDA ${v / 1000}.${(v % 1000) / 10}")
            }
        }

        /** The reader on the first NVIDIA card; throws, with the reason in words, when it cannot be had. */
        fun cree(modele: ModeleCw): LecteurCuda {
            val carte = detecte()
            val ptx = LecteurCuda::class.java.getResourceAsStream(PTX)?.use { it.readBytes() } ?: throw IllegalStateException("noyaux CUDA absents de cette version")
            val api = ouvre()
            val l = LecteurCuda(api, modele.description(), "${carte.nom} (CUDA, ${carte.memoMo} Mo)", modele.norme)
            try { l.prepare(0, ptx) } catch (e: Throwable) { l.close(); throw e }
            return l
        }
    }
}
