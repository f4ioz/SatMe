/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

/**
 * From HamDRM packets to files: packet mode of ETSI ES 201 980 §6.6
 * (one packet per multiplex frame in HamDRM), MSC data groups (ETSI EN 300 401
 * §5.3.3, which DRM refers to) and the MOT object transfer (ETSI EN 301 234:
 * header core, ContentName parameter, body segments).
 *
 * Reception only. Repeated segments are simply kept once; missing ones are
 * reported (the senders' "BSR" repeat requests make no sense here).
 */
class AssembleurMot {

    /** One packet (§6.6.1): flags, packet id, continuity index, useful bytes. */
    class Paquet(val premier: Boolean, val dernier: Boolean, val id: Int, val continuite: Int, val donnees: ByteArray)

    /** An object being received, keyed by its transport id. */
    class Objet(val transportId: Int) {
        var nom: String = ""
        var tailleCorps = -1
        var typeContenu = -1
        var sousType = -1
        var enTeteRecu = false
        /** Body segments by number. */
        val segments = HashMap<Int, ByteArray>()
        /** Segment count, known once the last one has been seen. */
        var total = -1
        var tailleSegment = 0
        var indicatif = ""
        var premierS = Double.NaN
        var dernierS = Double.NaN
        var repetitions = 0
        /** MSC settings it came with. */
        var reglage: ReglageMsc? = null

        val recus get() = segments.size
        val attendus get() = if (total > 0) total else (segments.keys.maxOrNull()?.plus(1) ?: 0)
        fun manquants(): List<Int> = (0 until attendus).filter { it !in segments }
        val complet get() = total > 0 && segments.size == total

        /** Body with zeros in place of the missing segments (sizes from the segments seen). */
        fun corps(): ByteArray {
            val n = attendus
            val taille = (0 until n).sumOf { segments[it]?.size ?: tailleSegment }
            val out = ByteArray(taille)
            var o = 0
            for (i in 0 until n) {
                val s = segments[i]
                if (s != null) s.copyInto(out, o)
                o += s?.size ?: tailleSegment
            }
            return out
        }
    }

    val objets = LinkedHashMap<Int, Objet>()
    var paquetsLus = 0; private set
    var groupesBons = 0; private set
    var groupesRejetes = 0; private set

    private val enCours = HashMap<Int, java.io.ByteArrayOutputStream>()
    private val continuite = HashMap<Int, Int>()

    /** Reads one multiplex frame whose CRC is good; [tempsS] and [indicatif] are noted on the object. */
    fun trame(octets: ByteArray, tempsS: Double = Double.NaN, indicatif: String = ""): Objet? {
        val p = paquet(octets) ?: return null
        paquetsLus++
        val id = p.id
        if (p.premier) {
            enCours[id] = java.io.ByteArrayOutputStream()
        } else {
            val attendu = continuite[id]?.let { (it + 1) % 8 }
            if (attendu == null || attendu != p.continuite || enCours[id] == null) { enCours.remove(id); continuite.remove(id); return null }
        }
        continuite[id] = p.continuite
        enCours[id]!!.write(p.donnees)
        if (!p.dernier) return null
        val g = enCours.remove(id)!!.toByteArray()
        return groupe(g, tempsS, indicatif)
    }

    /** MSC data group (EN 300 401 §5.3.3.1) carrying a MOT header or body segment. */
    fun groupe(g: ByteArray, tempsS: Double = Double.NaN, indicatif: String = ""): Objet? {
        if (g.size < 4) { groupesRejetes++; return null }
        val h = u(g, 0)
        val extension = h and 0x80 != 0
        val avecCrc = h and 0x40 != 0
        val session = h and 0x20 != 0
        val acces = h and 0x10 != 0
        val type = h and 0x0F
        var fin = g.size
        if (avecCrc) {
            if (!CodageDrm.crc16Bon(g)) { groupesRejetes++; return null }
            fin -= 2
        }
        var i = 2
        if (extension) i += 2
        var numero = -1; var dernier = false
        if (session) {
            if (i + 2 > fin) { groupesRejetes++; return null }
            dernier = u(g, i) and 0x80 != 0
            numero = ((u(g, i) and 0x7F) shl 8) or u(g, i + 1)
            i += 2
        }
        var transport = -1
        if (acces) {
            if (i + 1 > fin) { groupesRejetes++; return null }
            val ua = u(g, i); i++
            val longueur = ua and 0x0F
            if (ua and 0x10 != 0 && longueur >= 2 && i + 2 <= fin) transport = (u(g, i) shl 8) or u(g, i + 1)
            i += longueur
        }
        if (type != 3 && type != 4 || i + 2 > fin || numero < 0) { groupesRejetes++; return null }
        // Segmentation header: repetition count (3 bits), segment size (13 bits).
        val taille = ((u(g, i) and 0x1F) shl 8) or u(g, i + 1)
        i += 2
        val seg = g.copyOfRange(i, minOf(fin, i + taille))
        groupesBons++
        val o = objets.getOrPut(transport) { Objet(transport) }
        if (o.premierS.isNaN()) o.premierS = tempsS
        o.dernierS = tempsS
        if (indicatif.isNotBlank() && o.indicatif.isBlank()) o.indicatif = indicatif
        if (type == 3) enTete(o, seg)
        else {
            if (o.segments.containsKey(numero)) o.repetitions++ else o.segments[numero] = seg
            if (dernier) o.total = numero + 1 else if (seg.size > o.tailleSegment) o.tailleSegment = seg.size
        }
        return o
    }

    /** MOT header core (28-bit body size, 13-bit header size, content type/subtype) and parameters. */
    private fun enTete(o: Objet, d: ByteArray) {
        if (d.size < 7) return
        o.tailleCorps = (u(d, 0) shl 20) or (u(d, 1) shl 12) or (u(d, 2) shl 4) or (u(d, 3) ushr 4)
        o.typeContenu = (u(d, 5) shr 1) and 0x3F
        o.sousType = ((u(d, 5) and 1) shl 8) or u(d, 6)
        o.enTeteRecu = true
        var i = 7
        while (i < d.size) {
            val pli = u(d, i) ushr 6; val pid = u(d, i) and 0x3F; i++
            val n = when (pli) {
                0 -> 0; 1 -> 1; 2 -> 4
                else -> {
                    if (i >= d.size) return
                    val b = u(d, i); i++
                    if (b and 0x80 != 0) { if (i >= d.size) return; val v = ((b and 0x7F) shl 8) or u(d, i); i++; v } else b and 0x7F
                }
            }
            if (i + n > d.size) return
            // ContentName (0x0C): a character set byte, then the name.
            if (pid == 0x0C && n >= 2) o.nom = String(d, i + 1, n - 1, Charsets.ISO_8859_1).trimEnd('\u0000')
            i += n
        }
    }

    companion object {
        private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

        /** Packet header (§6.6.1.1): first, last, id (2 bits), PPI, continuity (3 bits); CRC at the end. */
        fun paquet(o: ByteArray): Paquet? {
            if (o.size < 4) return null
            val h = u(o, 0)
            val ppi = h and 0x08 != 0
            val donnees = if (ppi) {
                val n = u(o, 1)
                if (2 + n > o.size - 2) return null
                o.copyOfRange(2, 2 + n)
            } else o.copyOfRange(1, o.size - 2)
            return Paquet(h and 0x80 != 0, h and 0x40 != 0, (h shr 4) and 3, h and 7, donnees)
        }
    }
}

/**
 * The ".rs1" to ".rs4" containers of the HamDRM image programs, written from
 * the description of their behaviour: the file is cut into blocks of K bytes
 * (K = 224, 192, 160, 128) each completed to a Reed-Solomon (255, K) word over
 * GF(2^8) (x^8 + x^4 + x^3 + x^2 + 1, first root α); the first block starts
 * with a 7-byte header (padding count, block count on 2 bytes little end
 * first, the 3-letter extension, a zero); the words are sent column by
 * column (byte j of every word, then byte j + 1…). Since we know which MOT
 * segments are missing, decoding is by erasures only: up to 255 − K bytes
 * per word.
 */
object FichierRs {

    class Resultat(val octets: ByteArray, val extension: String, val motsCorriges: Int, val motsEchoues: Int, val convention: String)

    fun k(extension: String): Int? = when (extension.lowercase()) { "rs1" -> 224; "rs2" -> 192; "rs3" -> 160; "rs4" -> 128; else -> null }

    /**
     * Sending side: the .rsN container of [fichier] whose own extension is
     * [extension] (3 characters at most), K data bytes per word. Header: the
     * padding count as the senders compute it (K − size mod K, on one byte),
     * the word count (2 bytes, low first), the extension, a zero. Each word is
     * data then parity (data byte j is x^(255−K+j), the layout [decode] finds
     * on the air), roots α^1 … α^(255−K); words sent column by column.
     */
    fun encode(fichier: ByteArray, extension: String, k: Int): ByteArray {
        require(k in 1..254)
        val nk = 255 - k
        val nMots = (fichier.size + 7 + k - 1) / k
        require(nMots <= 0xFFFF) { "fichier trop grand pour un conteneur .rs" }
        val plat = ByteArray(nMots * k)
        plat[0] = (k - fichier.size % k).toByte(); plat[1] = (nMots and 0xFF).toByte(); plat[2] = (nMots shr 8).toByte()
        val ext = extension.toByteArray(Charsets.ISO_8859_1)
        for (i in 0 until 3) plat[3 + i] = if (i < ext.size) ext[i] else 0
        fichier.copyInto(plat, 7)
        val g = generateur(nk)
        val r = IntArray(255)
        val mots = Array(nMots) { m ->
            // c(x) = d(x)·x^nk + (d(x)·x^nk mod g): parity byte j is x^j.
            r.fill(0)
            for (j in 0 until k) r[nk + j] = plat[m * k + j].toInt() and 0xFF
            for (deg in 254 downTo nk) {
                val c = r[deg]; if (c == 0) continue
                for (j in g.indices) r[deg - nk + j] = r[deg - nk + j] xor Gf.mul(c, g[j])
            }
            IntArray(255) { j -> if (j < k) plat[m * k + j].toInt() and 0xFF else r[j - k] }
        }
        return ByteArray(nMots * 255) { t -> mots[t % nMots][t / nMots].toByte() }
    }

    /** g(x) = Π (x + α^i), i = 1..nk, coefficients low degree first. */
    private fun generateur(nk: Int): IntArray {
        var g = intArrayOf(1)
        for (i in 1..nk) {
            val q = IntArray(g.size + 1)
            for (j in g.indices) { q[j + 1] = q[j + 1] xor g[j]; q[j] = q[j] xor Gf.mul(g[j], Gf.alpha(i)) }
            g = q
        }
        return g
    }

    /**
     * [recu]: the body with zeros where segments are missing; [efface]: true
     * for each byte of [recu] that is missing. Null if the container cannot be read.
     */
    fun decode(recu: ByteArray, efface: BooleanArray, k: Int): Resultat? {
        val nMots = (recu.size + 254) / 255
        if (nMots == 0) return null
        val mots = Array(nMots) { IntArray(255) }
        val eff = Array(nMots) { BooleanArray(255) }
        for (t in 0 until nMots * 255) {
            val m = t % nMots; val j = t / nMots
            if (t < recu.size) { mots[m][j] = recu[t].toInt() and 0xFF; eff[m][j] = efface[t] } else eff[m][j] = true
        }
        val nk = 255 - k
        // Which power of x each byte of a word stands for: found on the words
        // that came whole (their syndromes are zero under the right reading).
        val conventions = listOf<Pair<String, (Int) -> Int>>(
            "donnees-en-tete" to { j -> if (j < k) nk + j else j - k },
            "croissant" to { j -> j },
            "decroissant" to { j -> 254 - j },
        )
        var conv = conventions[0]
        var meilleur = -1
        for (c in conventions) {
            val n = (0 until nMots).count { m -> eff[m].none { it } && syndromes(mots[m], c.second, nk).all { it == 0 } }
            if (n > meilleur) { meilleur = n; conv = c }
        }
        var corriges = 0; var echecs = 0
        for (m in 0 until nMots) {
            val pos = (0 until 255).filter { eff[m][it] }
            if (pos.isEmpty()) continue
            if (pos.size > nk || !effacements(mots[m], pos, conv.second, nk)) echecs++ else corriges++
        }
        val donnees = ByteArray(nMots * k)
        for (m in 0 until nMots) for (j in 0 until k) donnees[m * k + j] = mots[m][j].toByte()
        if (donnees.size < 7) return null
        val surplus = donnees[0].toInt() and 0xFF
        val ext = String(donnees, 3, 3, Charsets.ISO_8859_1).trimEnd('\u0000')
        val taille = (nMots * k - surplus).coerceIn(0, donnees.size - 7)
        return Resultat(donnees.copyOfRange(7, 7 + taille), ext, corriges, echecs, conv.first)
    }

    private fun syndromes(c: IntArray, puissance: (Int) -> Int, nk: Int): IntArray = IntArray(nk) { j ->
        var s = 0
        for (i in 0 until 255) if (c[i] != 0) s = s xor Gf.mul(c[i], Gf.alpha((j + 1) * puissance(i)))
        s
    }

    /** Erasure-only decoding (Forney), roots α^1 … α^nk. Corrects [c] in place. */
    private fun effacements(c: IntArray, pos: List<Int>, puissance: (Int) -> Int, nk: Int): Boolean {
        for (p in pos) c[p] = 0
        val s = syndromes(c, puissance, nk)
        if (s.all { it == 0 }) return true
        // Erasure locator Λ(x) = Π (1 + X_k x).
        var lam = intArrayOf(1)
        val xs = pos.map { Gf.alpha(puissance(it)) }
        for (x in xs) {
            val q = IntArray(lam.size + 1)
            for (i in lam.indices) { q[i] = q[i] xor lam[i]; q[i + 1] = q[i + 1] xor Gf.mul(lam[i], x) }
            lam = q
        }
        // Ω(x) = S(x) Λ(x) mod x^nk.
        val om = IntArray(nk)
        for (i in 0 until nk) for (j in lam.indices) if (i + j < nk) om[i + j] = om[i + j] xor Gf.mul(s[i], lam[j])
        for ((idx, p) in pos.withIndex()) {
            val xi = Gf.inv(xs[idx])
            var num = 0; var xp = 1
            for (i in 0 until nk) { num = num xor Gf.mul(om[i], xp); xp = Gf.mul(xp, xi) }
            // Λ'(x): odd terms only in characteristic 2.
            var den = 0; xp = 1
            for (i in 1 until lam.size step 2) { den = den xor Gf.mul(lam[i], xp); xp = Gf.mul(xp, Gf.mul(xi, xi)) }
            if (den == 0) return false
            c[p] = Gf.div(num, den)
        }
        return syndromes(c, puissance, nk).all { it == 0 }
    }

    private object Gf {
        fun mul(a: Int, b: Int) = fr.f4ioz.satcombo.aprs.Gf256.mul(a, b)
        fun div(a: Int, b: Int) = fr.f4ioz.satcombo.aprs.Gf256.div(a, b)
        fun alpha(i: Int) = fr.f4ioz.satcombo.aprs.Gf256.alpha(i)
        fun inv(a: Int) = fr.f4ioz.satcombo.aprs.Gf256.div(1, a)
    }
}

/** What a received file is, from its first bytes. */
enum class FormatImage(val extension: String) {
    JPEG("jpg"), JP2("jp2"), J2K("j2k"), PNG("png"), AUTRE("bin");

    companion object {
        fun de(o: ByteArray): FormatImage {
            fun b(i: Int) = if (i < o.size) o[i].toInt() and 0xFF else -1
            return when {
                b(0) == 0xFF && b(1) == 0xD8 -> JPEG
                b(0) == 0 && b(1) == 0 && b(2) == 0 && b(3) == 0x0C && b(4) == 0x6A && b(5) == 0x50 -> JP2
                b(0) == 0xFF && b(1) == 0x4F && b(2) == 0xFF && b(3) == 0x51 -> J2K
                b(0) == 0x89 && b(1) == 0x50 && b(2) == 0x4E && b(3) == 0x47 -> PNG
                else -> AUTRE
            }
        }
    }
}

/**
 * A received file ready to be saved: the bytes (after Reed-Solomon if it came
 * in a container), its name and a short JSON description. Decoding the
 * picture itself is the platform's job (JPEG: ImageIO / BitmapFactory;
 * JPEG 2000: detected and reported only).
 */
class FichierRecu(
    val nom: String,
    val octets: ByteArray,
    val format: FormatImage,
    val objet: AssembleurMot.Objet,
    val reglage: ReglageMsc?,
    val heure: String,
    val rs: FichierRs.Resultat? = null,
) {
    val complet get() = objet.complet && (rs == null || rs.motsEchoues == 0)

    fun json(): String {
        fun e(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        val o = objet
        val champs = listOf(
            "indicatif" to e(o.indicatif),
            "heure" to e(heure),
            "mode" to e(reglage?.texte ?: ""),
            "nom" to e(nom),
            "nomMot" to e(o.nom),
            "format" to e(format.name),
            "taille" to octets.size.toString(),
            "transportId" to o.transportId.toString(),
            "segmentsRecus" to o.recus.toString(),
            "segmentsAttendus" to o.attendus.toString(),
            "dernierSegmentVu" to (o.total > 0).toString(),
            "segmentsManquants" to o.manquants().joinToString(",", "[", "]"),
            "repetitions" to o.repetitions.toString(),
            "reedSolomon" to (rs?.let { "{\"motsCorriges\":${it.motsCorriges},\"motsEchoues\":${it.motsEchoues}}" } ?: "null"),
            "complet" to complet.toString(),
        )
        return champs.joinToString(",\n  ", "{\n  ", "\n}\n") { (k, v) -> "${e(k)}: $v" }
    }

    companion object {
        /** Builds the file of [o]: plain, or through its .rsN container. Null if nothing usable yet. */
        fun de(o: AssembleurMot.Objet, reglage: ReglageMsc?, heure: String): FichierRecu? {
            if (o.recus == 0) return null
            val corps = o.corps()
            val ext = o.nom.substringAfterLast('.', "")
            val k = FichierRs.k(ext)
            if (k != null) {
                val eff = BooleanArray(corps.size)
                var p = 0
                for (i in 0 until o.attendus) {
                    val n = o.segments[i]?.size ?: o.tailleSegment
                    if (o.segments[i] == null) for (j in p until minOf(corps.size, p + n)) eff[j] = true
                    p += n
                }
                // The sender pads the container to whole words: the tail we never saw counts as erased too.
                val total = if (o.tailleCorps > corps.size) o.tailleCorps else corps.size
                val recu = corps.copyOf(total)
                val effTotal = BooleanArray(total) { if (it < eff.size) eff[it] else true }
                val r = FichierRs.decode(recu, effTotal, k) ?: return null
                val base = o.nom.substringBeforeLast('.')
                val nom = if (r.extension.isNotBlank()) "$base.${r.extension}" else base
                return FichierRecu(nom, r.octets, FormatImage.de(r.octets), o, o.reglage ?: reglage, heure, r)
            }
            val f = FormatImage.de(corps)
            val nom = o.nom.ifBlank { "hamdrm-${o.transportId}.${f.extension}" }
            return FichierRecu(nom, corps, f, o, o.reglage ?: reglage, heure)
        }
    }
}
