/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

/**
 * Two simulated rigs.
 *
 * A simulator that always says yes proves nothing: that is how a misencoded
 * access tone, politely acknowledged and never applied, went unnoticed for
 * months. These refuse what the real rigs refuse (out-of-range tone, commands
 * forbidden on SUB in satellite mode) and count their refusals, so a test can
 * demand zero refusals for a sane sequence.
 */

/**
 * An in-memory IC-9700: two bands, satellite mode, split, VFOs.
 *
 * Can echo what it receives ("CI-V USB Echo Back" on real rigs) — the fault
 * that made the driver read back its own question.
 */
class Ic9700Sim(
    val radioAddr: Int = 0xA2,
    val ctrlAddr: Int = 0xE0,
    /** The rig simulated: the IC-910 takes its satellite mode on 0x1A 0x07, and none but the IC-9700 knows 0x25/0x26. */
    val modele: ModeleIcom = ModeleIcom.IC9700
) : SerialLink {

    /** Satellite mode; a test may set it (left on by the last pass). */
    var satMode: Boolean = false
    var split: Boolean = false; private set
    /** Downlink: MAIN band. */
    var mainHz: Long = 435_000_000L; private set
    /** Uplink: SUB band. */
    var subHz: Long = 145_000_000L; private set
    /** True when SUB is the selected band. */
    var onSub: Boolean = false; private set
    var mainMode: Int = 0x01; private set
    var subMode: Int = 0x01; private set
    /** Data mode (1A 06) of each band: USB-D when on with USB. A mode written with 06 turns it off, as Hamlib assumes. */
    var mainData: Boolean = false
    var subData: Boolean = false
    /** Every mode or data-mode write (06, 1A 06, 26) received while keyed: must stay empty. */
    val modesPendantEmission = ArrayList<ByteArray>()
    var toneOn: Boolean = false; private set
    var toneTenthHz: Int = 0; private set
    /** Keyed over CI-V (0x1C 0x00 0x01), or set by a test. */
    var transmitting: Boolean = false
    /** Every key/unkey command, in order: a test reads the sequence back. */
    val commandesPtt = ArrayList<Boolean>()
    /** RF power level (0x14 0x0A, 0..255) of each band: MAIN and SUB keep their own. */
    var puissanceMain: Int = 255
    var puissanceSub: Int = 255
    /** The output meter (0x15 0x11) answered while keyed. */
    var poMeter: Int = 143
    /** The ALC meter (0x15 0x13) answered while keyed. */
    var alcMeter: Int = 0
    /** Menus read by 1A 05: MOD Input > DATA MOD (0116, 0..5) and USB MOD Level (0113, 0..255). Only USB MOD Level takes a write (the operator's click). */
    var menuDataMod: Int = 3
    var menuUsbModLevel: Int = 50
    /** Output Select of the USB (0105) and LAN (0110) AF/IF outputs: 0 = AF, 1 = IF. */
    var menuSortieUsb: Int = 0
    var menuSortieLan: Int = 0
    /** Every menu write received (must stay empty). */
    val ecrituresMenu = ArrayList<Int>()
    /** The data of every menu write received (sub-command 05, the item number, the value bytes). */
    val octetsEcrituresMenu = ArrayList<ByteArray>()
    /** A test may make the rig refuse the USB MOD Level write (NAK), or take it without changing the value. */
    var ecritureUsbModRefusee = false
    var ecritureUsbModIgnoree = false
    /** Break-in (16 47): 0 off, 1 semi, 2 full. A test may make the rig refuse the write, take it without changing, or not answer the read. */
    var breakIn: Int = 0
    var breakInRefuse: Boolean = false
    var breakInFige: Boolean = false
    var breakInMuet: Boolean = false
    /** CW messages (17) the rig took, and those that really went on the air (break-in on, or keyed): without break-in only the side tone. */
    val messagesCw = ArrayList<String>()
    val messagesCwEmis = ArrayList<String>()
    /** « FF » received (17 FF): the CW message cut. */
    var arretsCw: Int = 0; private set
    /** The mode of the leg that transmits: SUB in satellite mode, VFO B in split, else the band in use. */
    val modeTx: Int get() = if (satMode || split) subMode else if (onSub) subMode else mainMode
    /** Every frame other than PTT received while keyed (a test checks the tuning goes on during TX). */
    val pendantEmission = ArrayList<ByteArray>()

    /** Number of commands refused so far. */
    var refusals: Int = 0; private set

    /** Receiver settings answered when read ([InfosIcom]): key (cmd shl 8 or sub; 11 has no sub) to the answer's data. A test may change them or remove one (the rig then refuses). */
    val infos: MutableMap<Int, ByteArray> = hashMapOf(
        0x1409 to byteArrayOf(0x01, 0x28), 0x1A03 to byteArrayOf(0x09), 0x1407 to byteArrayOf(0x01, 0x28), 0x1408 to byteArrayOf(0x01, 0x28),
        0x1656 to byteArrayOf(0x01), 0x1602 to byteArrayOf(0x01), 0x1100 to byteArrayOf(0x00), 0x1612 to byteArrayOf(0x02),
        0x1640 to byteArrayOf(0x00), 0x1406 to byteArrayOf(0x01, 0x28), 0x1622 to byteArrayOf(0x00), 0x1412 to byteArrayOf(0x01, 0x28),
        0x1641 to byteArrayOf(0x00), 0x1648 to byteArrayOf(0x00), 0x1403 to byteArrayOf(0x00, 0x00), 0x1501 to byteArrayOf(0x00),
        0x1401 to byteArrayOf(0x01, 0x28), 0x1402 to byteArrayOf(0x02, 0x55), 0x1646 to byteArrayOf(0x00), 0x1644 to byteArrayOf(0x00))
    /** Questions about those settings received, for the tests (never a write). */
    var questionsInfos: Int = 0; private set

    /** Scope data output on CI-V (27 11 01) and the sweeps sent since; carriers (Hz from the dial) the simulated band holds. */
    var sortieScope: Boolean = false; private set
    var balayagesEnvoyes: Int = 0; private set
    var porteuses: List<Int> = listOf(-18_200, -9_700, 600, 7_300)
    /** S-meter level (0..241) answered to 15 02. */
    var niveauS: Int = 60
    /** Scope span (Hz, either side of the dial in centre mode) and number of points. */
    var demiLargeurScopeHz: Int = 25_000
    var pointsScope: Int = 475

    private fun bcd2(v: Int) = (((v / 10) shl 4) or (v % 10)).toByte()

    /** One sweep as 27 00 frames, in parts of 50 points (the first with the header), centre mode. */
    private fun emetsBalayage() {
        val n = pointsScope
        val centre = if (onSub) subHz else mainHz
        val rnd = java.util.Random(balayagesEnvoyes * 7919L)
        val pts = ByteArray(n) { i ->
            val off = ((i - n / 2).toDouble() / n * 2 * demiLargeurScopeHz).toInt()
            var v = 18.0 + rnd.nextGaussian() * 4
            for (p in porteuses) { val d = (off - p).toDouble(); v += 110.0 * Math.exp(-d * d / (2 * 120.0 * 120.0)) }
            v.toInt().coerceIn(0, 160).toByte()
        }
        val parts = (n + 49) / 50
        for (k in 0 until parts) {
            var d = byteArrayOf(0x00, 0x00, bcd2(k + 1), bcd2(parts))
            if (k == 0) d += byteArrayOf(0x00) + CatDecode.freqToBcdLe(centre) + CatDecode.freqToBcdLe(demiLargeurScopeHz.toLong()) + byteArrayOf(0x00)
            d += pts.copyOfRange(k * 50, minOf(n, k * 50 + 50))
            emit(frameToCtrl(0x27, d))
        }
        balayagesEnvoyes++
    }

    /**
     * Real rig rule: **MAIN and SUB never on the same band at once**. The real
     * rig NAKs and the band doesn't change; a simulator that accepted this
     * missed the band-swap bug entirely.
     */
    var bandExclusive: Boolean = true

    /** True if setting [hz] on that VFO would put both on one band. */
    private fun collision(surSub: Boolean, hz: Long): Boolean {
        if (!bandExclusive) return false
        val b = BandPlan.band(hz)
        if (b == BandPlan.Band.AUTRE) return false
        if (b == BandPlan.Band.L && !module23cm) return true
        // Split out of satellite mode: the two frequencies stand for VFO A and VFO B of ONE band (the ISS on 2 m both ways), not for MAIN and SUB.
        if (split && !satMode) return false
        return b == BandPlan.band(if (surSub) mainHz else subHz)
    }

    /** Send the question back before the answer, like "CI-V Echo Back". */
    var echo: Boolean = false

    /**
     * Precede each reply with an ACK. Some rigs do; a single-read driver then
     * returned the ACK and lost the real answer.
     */
    var ackBeforeReply: Boolean = false

    /** Every frame received, for tests. */
    val received = ArrayList<ByteArray>()

    private val outbox = ArrayDeque<Byte>()
    private val inbox = ArrayList<Byte>()
    private var closed = false

    override fun write(bytes: ByteArray, timeoutMs: Int): Boolean {
        if (closed) return false
        bytes.forEach { inbox += it }
        // Only complete frames are handled; the rest waits for more bytes.
        val buf = inbox.toByteArray()
        val frames = CatDecode.splitCiv(buf)
        if (frames.isNotEmpty()) {
            val consumed = frames.sumOf { it.size }
            // Deliberate shortcut: tests send no noise between frames, so the
            // remainder is a partial frame.
            val lastEnd = buf.indexOfLast { (it.toInt() and 0xFF) == CatDecode.END } + 1
            val keep = if (lastEnd in 1..buf.size) buf.copyOfRange(lastEnd, buf.size) else ByteArray(0)
            inbox.clear(); keep.forEach { inbox += it }
            if (consumed > 0) frames.forEach { handle(it) }
        }
        return true
    }

    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        var n = 0
        while (n < buf.size && outbox.isNotEmpty()) { buf[n++] = outbox.removeFirst() }
        return n
    }

    override fun close() { closed = true; outbox.clear(); inbox.clear() }

    val isClosed: Boolean get() = closed

    private fun emit(f: ByteArray) { f.forEach { outbox.addLast(it) } }

    private fun frameToCtrl(cmd: Int, data: ByteArray = ByteArray(0)): ByteArray =
        byteArrayOf(0xFE.toByte(), 0xFE.toByte(), ctrlAddr.toByte(), radioAddr.toByte(),
            cmd.toByte()) + data + byteArrayOf(CatDecode.END.toByte())

    private fun ack() = emit(frameToCtrl(CatDecode.ACK))

    /** A reply, preceded by an ACK if configured. */
    private fun reply(cmd: Int, data: ByteArray) {
        if (ackBeforeReply) emit(frameToCtrl(CatDecode.ACK))
        emit(frameToCtrl(cmd, data))
    }
    private fun nak() { refusals++; emit(frameToCtrl(CatDecode.NAK)) }

    /** The function tables' settings ([fr.f4ioz.satcombo.cat.fonctions.CapacitesPoste]): value by `cmd shl 8 or sub`, read back as written. A test may change them. */
    val niveaux = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    /** Keys the rig refuses (read or write); [figes]: acknowledged but never changed; [muets]: a read it never answers. */
    val refusFonctions = java.util.concurrent.CopyOnWriteArraySet<Int>()
    val figes = java.util.concurrent.CopyOnWriteArraySet<Int>()
    val muets = java.util.concurrent.CopyOnWriteArraySet<Int>()
    /** The memory recalled by `08`, and the A = B (`07 A0`) / swap (`07 B0`) asked: for the tests. */
    @Volatile var memoire = 0; @Volatile var egalise = 0; @Volatile var echange = 0

    /**
     * The settings of the function tables: `11`, `12`, `21`, `08`, `14` / `16` other than power, break-in and satellite mode, `07 A0 / B0`.
     * A level (`14`) is two BCD bytes 0000–0255, the others one byte; a setting is kept, a read answers it. Never a PTT, a CW message or a tuner start.
     */
    private fun reglagesFonctions(cmd: Int, d: ByteArray): Boolean {
        val l = d.map { it.toInt() and 0xFF }
        val sub = l.firstOrNull() ?: -1
        val aSub = cmd == 0x14 || cmd == 0x16 || cmd == 0x21
        val concerne = when (cmd) {
            0x11, 0x12, 0x21, 0x08 -> true
            0x14 -> sub != 0x0A
            0x16 -> sub != 0x47 && sub != 0x5A && sub != 0x42
            0x07 -> l == listOf(0xA0) || l == listOf(0xB0)
            else -> false
        }
        if (!concerne) return false
        if (cmd == 0x07) {
            if (sub == 0xA0) egalise++ else {
                echange++
                // The IC-9700's 07 B0 exchanges the MAIN and SUB bands: frequency, mode, data flag and power go with the band.
                if (modele.vfoDirect) {
                    if (echangeRefuse) { nak(); return true }
                    val h = mainHz; mainHz = subHz; subHz = h
                    val m = mainMode; mainMode = subMode; subMode = m
                    val dd = mainData; mainData = subData; subData = dd
                    val pw = puissanceMain; puissanceMain = puissanceSub; puissanceSub = pw
                }
            }
            ack(); return true
        }
        if (cmd == 0x08) { if (l.size == 2) { memoire = (l[0] shr 4) * 1000 + (l[0] and 15) * 100 + (l[1] shr 4) * 10 + (l[1] and 15); ack() } else nak(); return true }
        val cle = (cmd shl 8) or (if (aSub) sub else 0)
        if (cle in refusFonctions) { nak(); return true }
        val lecture = if (aSub) l.size == 1 else l.isEmpty()
        if (lecture) {
            if (cle in muets) return true
            val v = niveaux[cle] ?: 0
            reply(cmd, (if (aSub) byteArrayOf(sub.toByte()) else ByteArray(0)) + (if (cmd == 0x14) PuissanceRf.encode(v) else byteArrayOf(v.toByte())))
        } else {
            val charge = (if (aSub) l.drop(1) else l).map { it.toByte() }.toByteArray()
            val v = if (cmd == 0x14) PuissanceRf.decode(charge) else charge.firstOrNull()?.let { it.toInt() and 0xFF }
            if (v == null) nak() else { if (cle !in figes) { niveaux[cle] = v; infos[cle]?.let { infos[cle] = (if (cmd == 0x14) PuissanceRf.encode(v) else byteArrayOf(v.toByte())) } }; ack() }
        }
        return true
    }

    /**
     * For the tests: called with each complete frame **before** the rig handles it, so that a test can turn the dial at the very
     * moment a band is selected (the operator's click landing between a read and a write of the Doppler loop).
     */
    @Volatile var avantTrame: ((ByteArray) -> Unit)? = null

    /** A test may make the rig refuse the MAIN/SUB exchange (07 B0). */
    var echangeRefuse = false
    /** The 1200 MHz band is there (always on a real IC-9700; a test may take it away: its register and its frequencies are then refused). */
    var module23cm = true
    /** The band stacking registers answered to `1A 01 <band> 01` (band 1 = 144, 2 = 430, 3 = 1200): frequency, mode byte, data flag. Never written. */
    val registres: MutableMap<Int, Triple<Long, Int, Boolean>> = hashMapOf(
        1 to Triple(145_500_000L, 0x05, false), 2 to Triple(433_500_000L, 0x05, false), 3 to Triple(1_296_200_000L, 0x01, false))

    /** For the tests: the operator turns MAIN's dial (no command received). */
    fun tourneMolette(mainHz: Long) { this.mainHz = mainHz }

    /**
     * A test may make the rig recall a band's own last mode when a frequency written moves a receiver to another band (the
     * band stacking register, as many Icom rigs do on a band change). Off by default: the rig keeps the mode it had.
     */
    var rappelModeBande = false
    /** The last mode left on each band by each receiver (SUB: true), for [rappelModeBande]. */
    val modeParBande = HashMap<Pair<Boolean, BandPlan.Band>, Int>()
    /** How many times a band change brought back a band's own mode. */
    var rappels = 0; private set

    private fun changeFrequence(sub: Boolean, hz: Long) {
        val avant = BandPlan.band(if (sub) subHz else mainHz)
        val apres = BandPlan.band(hz)
        if (rappelModeBande && avant != apres) {
            modeParBande[sub to avant] = if (sub) subMode else mainMode
            modeParBande[sub to apres]?.let { m -> rappels++; if (sub) { subMode = m; subData = false } else { mainMode = m; mainData = false } }
        }
        if (sub) subHz = hz else mainHz = hz
    }

    /** For the tests: the operator presses the mode key of MAIN or SUB on the front panel (no command received). */
    fun modeALaMain(sub: Boolean, mode: Int) { if (sub) { subMode = mode; subData = false } else { mainMode = mode; mainData = false } }

    private fun handle(f: ByteArray) {
        avantTrame?.invoke(f)
        received += f
        // Ignore frames not addressed to us: shared-bus rule, and it also
        // covers our own echo.
        if (f.size < 6) return
        val to = f[2].toInt() and 0xFF
        if (to != radioAddr) return
        if (echo) emit(f)

        val cmd = f[4].toInt() and 0xFF
        val d = f.copyOfRange(5, f.size - 1)
        fun at(i: Int) = if (d.size > i) d[i].toInt() and 0xFF else -1
        if (transmitting && cmd != 0x1C) pendantEmission += f
        if (transmitting && (cmd == 0x06 || cmd == 0x26 || (cmd == 0x1A && at(0) == 0x06 && d.size > 1))) modesPendantEmission += f

        // A read of one of the receiver's settings ([infos]); a write (more data) is not one and goes on to be refused.
        val sansSub = cmd == 0x11
        if (d.size == (if (sansSub) 0 else 1)) {
            val cle = (cmd shl 8) or (if (sansSub) 0 else at(0))
            infos[cle]?.let { questionsInfos++; reply(cmd, (if (sansSub) ByteArray(0) else byteArrayOf(at(0).toByte())) + it); return }
        }
        if (reglagesFonctions(cmd, d)) return
        when (cmd) {
            0x14 -> when {
                // Key speed (14 0C): taken, nothing more.
                at(0) == 0x0C && d.size >= 3 -> ack()
                at(0) != 0x0A -> nak()
                d.size < 3 -> reply(0x14, byteArrayOf(0x0A) + PuissanceRf.encode(if (onSub) puissanceSub else puissanceMain))
                else -> {
                    val v = PuissanceRf.decode(d, 1)
                    if (v == null) nak() else { if (onSub) puissanceSub = v else puissanceMain = v; ack() }
                }
            }
            0x15 -> when (at(0)) {
                0x02 -> reply(0x15, byteArrayOf(0x02, bcd2(niveauS / 100), bcd2(niveauS % 100)))
                0x11 -> reply(0x15, byteArrayOf(0x11) + PuissanceRf.encode(if (transmitting) poMeter else 0))
                0x13 -> reply(0x15, byteArrayOf(0x13) + PuissanceRf.encode(if (transmitting) alcMeter else 0))
                else -> nak()
            }
            0x27 -> when {
                // Scope: output on CI-V (11) on/off; 10 scope on/off (display only). Whole sweeps while the output is on.
                at(0) == 0x11 -> { sortieScope = at(1) == 1; ack(); if (sortieScope) repeat(3) { emetsBalayage() } }
                at(0) == 0x10 -> ack()
                else -> nak()
            }
            0x03 -> reply(0x03, CatDecode.freqToBcdLe(if (onSub) subHz else mainHz))
            0x04 -> reply(0x04, byteArrayOf((if (onSub) subMode else mainMode).toByte(), 0x01))
            0x05 -> {
                val hz = CatDecode.bcdLeToFreq(d)
                if (hz == null || collision(onSub, hz)) nak() else {
                    changeFrequence(onSub, hz)
                    ack()
                }
            }
            0x06 -> {
                if (d.isEmpty()) nak() else {
                    if (onSub) { subMode = at(0); subData = false } else { mainMode = at(0); mainData = false }
                    ack()
                }
            }
            0x07 -> when (at(0)) {
                0x00 -> { onSub = false; ack() }
                0x01 -> { onSub = true; ack() }
                0xD0 -> { onSub = false; ack() }
                0xD1 -> { onSub = true; ack() }
                else -> nak()
            }
            0x0F -> when (at(0)) {
                -1 -> reply(0x0F, byteArrayOf(if (split) 0x01 else 0x00))
                0x00 -> { split = false; ack() }
                0x01 -> { split = true; ack() }
                else -> nak()
            }
            0x1A -> when {
                // Data mode with filter (IC-9700 only): 1A 06 reads, 1A 06 <data> <filter> writes.
                at(0) == 0x06 && modele.donnees -> when {
                    d.size < 2 -> reply(0x1A, byteArrayOf(0x06, if (if (onSub) subData else mainData) 0x01 else 0x00, 0x01))
                    // Data off goes with filter 00; data on needs a filter, and a mode that has a data variant.
                    at(1) == 0x00 && at(2) == 0x00 -> { if (onSub) subData = false else mainData = false; ack() }
                    at(1) == 0x01 && at(2) in 1..3 && (if (onSub) subMode else mainMode) in CivController.MODES_DONNEES ->
                        { if (onSub) subData = true else mainData = true; ack() }
                    else -> nak()
                }
                at(0) == 0x05 && modele.donnees -> {
                    val num = (at(1) shr 4) * 1000 + (at(1) and 15) * 100 + (at(2) shr 4) * 10 + (at(2) and 15)
                    if (d.size > 3) {
                        ecrituresMenu += num; octetsEcrituresMenu += d.copyOfRange(1, d.size)
                        // Only USB MOD Level (0113) takes a write (the operator's one click in « Régler le niveau »); a test may make it refuse or ignore it.
                        if (num == 113 && d.size == 5 && !ecritureUsbModRefusee) {
                            val v = PuissanceRf.decode(d, 3)
                            if (v == null) nak() else { if (!ecritureUsbModIgnoree) menuUsbModLevel = v; ack() }
                        } else nak()
                    }
                    else when (num) {
                        113 -> reply(0x1A, byteArrayOf(0x05, 0x01, 0x13) + PuissanceRf.encode(menuUsbModLevel))
                        116 -> reply(0x1A, byteArrayOf(0x05, 0x01, 0x16, bcd2(menuDataMod)))
                        105 -> reply(0x1A, byteArrayOf(0x05, 0x01, 0x05, bcd2(menuSortieUsb)))
                        110 -> reply(0x1A, byteArrayOf(0x05, 0x01, 0x10, bcd2(menuSortieLan)))
                        else -> nak()
                    }
                }
                // Band stacking register (IC-9700): read only here, a write is refused.
                at(0) == 0x01 && modele.vfoDirect -> {
                    val r = registres[at(1)]
                    if (d.size != 3 || r == null || at(2) !in 1..3 || (at(1) == 3 && !module23cm)) nak()
                    else reply(0x1A, byteArrayOf(0x01, at(1).toByte(), at(2).toByte()) + CatDecode.freqToBcdLe(r.first) +
                        byteArrayOf(r.second.toByte(), 0x01, if (r.third) 0x10 else 0x00, 0x00, 0x08, 0x85.toByte(), 0x00, 0x08, 0x85.toByte()))
                }
                modele.commandeSat == 0x1A && at(0) == modele.sousCommandeSat ->
                    if (d.size < 2) reply(0x1A, byteArrayOf(modele.sousCommandeSat.toByte(), if (satMode) 0x01 else 0x00))
                    else { satMode = at(1) == 1; ack() }
                else -> nak()
            }
            0x16 -> when (at(0)) {
                0x5A -> if (modele.commandeSat != 0x16) nak()
                        else if (d.size < 2) reply(0x16, byteArrayOf(0x5A, if (satMode) 0x01 else 0x00))
                        else { satMode = at(1) == 1; ack() }
                0x42 -> { toneOn = at(1) == 1; ack() }
                // Break-in: read, or 00/01/02 written; unknown to the models whose manual does not give it.
                0x47 -> when {
                    !modele.breakIn -> nak()
                    d.size < 2 -> if (breakInMuet) nak() else reply(0x16, byteArrayOf(0x47, breakIn.toByte()))
                    breakInRefuse || at(1) !in 0..2 -> nak()
                    else -> { if (!breakInFige) breakIn = at(1); ack() }
                }
                else -> nak()
            }
            // CW message by the rig's keyer: taken in CW only (the leg that transmits); on the air only with break-in or keyed.
            0x17 -> when {
                at(0) == 0xFF -> { arretsCw++; ack() }
                d.isEmpty() || d.size > 30 || modeTx !in setOf(0x03, 0x07) -> nak()
                else -> { val m = String(d, Charsets.US_ASCII); messagesCw += m; if (breakIn != 0 || transmitting) messagesCwEmis += m; ack() }
            }
            0x1C -> when {
                at(0) != 0x00 -> nak()
                d.size < 2 -> reply(0x1C, byteArrayOf(0x00, if (transmitting) 0x01 else 0x00))
                else -> { transmitting = at(1) == 1; commandesPtt += transmitting; ack() }
            }
            0x1B -> {
                if (at(0) != 0x00) { nak(); return }
                if (d.size < 4) {
                    reply(0x1B, byteArrayOf(0x00) + CatDecode.toneToBcdBe(toneTenthHz))
                    return
                }
                val t = CatDecode.bcdBeToTone(d, 1)
                // The old encoder sent 88.5 Hz as 00 88 50 = 885.0 Hz, out of
                // range. The real rig refuses it; so does this one, and counts it.
                if (t == null || !CatDecode.toneInRange(t)) nak() else { toneTenthHz = t; ack() }
            }
            0x25, 0x26 -> {
                if (!modele.vfoDirect) { nak(); return }
                // In satellite mode these can't reach SUB on an IC-9700. They
                // are refused, not silently applied to MAIN (much worse).
                val unselected = at(0) == 0x01
                if (satMode && unselected) { nak(); return }
                if (cmd == 0x25) {
                    if (d.size < 6) {
                        reply(0x25, byteArrayOf(d.getOrElse(0) { 0 }) +
                            CatDecode.freqToBcdLe(if (unselected) subHz else mainHz))
                        return
                    }
                    val hz = CatDecode.bcdLeToFreq(d, 1)
                    if (hz == null || collision(unselected, hz)) nak() else {
                        changeFrequence(unselected == !onSub, hz)
                        ack()
                    }
                } else {
                    if (d.size < 2) { nak(); return }
                    if (unselected) { subMode = at(1); subData = at(2) == 1 } else { mainMode = at(1); mainData = at(2) == 1 }
                    ack()
                }
            }
            else -> nak()
        }
    }
}

/**
 * An in-memory IC-705: **one** receiver, a mode, a tone and a TX state, at
 * CI-V address 0xA4.
 *
 * It refuses what only an IC-9700 understands — satellite mode (0x16 0x5A),
 * MAIN/SUB selection (0x07 D0/D1), unselected-VFO writes (0x25/0x26) — and
 * counts those refusals: a pair driver that slipped one in would show up in
 * [refusals], as it would on the real rig.
 */
class Ic705Sim(
    val radioAddr: Int = 0xA4,
    val ctrlAddr: Int = 0xE0
) : SerialLink {

    /** Starts on HF, far from any satellite: a read-back that matches was written. */
    var hz: Long = 14_074_000L; private set
    var mode: Int = 0x01; private set
    var toneOn: Boolean = false; private set
    var toneTenthHz: Int = 0; private set
    /** Set by a test to play the operator pressing PTT. */
    var transmitting: Boolean = false
    var refusals: Int = 0; private set
    /** "CI-V USB Echo Back": the rig repeats each frame before answering. */
    var echo: Boolean = false

    private val outbox = ArrayDeque<Byte>()
    private val inbox = ArrayList<Byte>()
    private var closed = false

    override fun write(bytes: ByteArray, timeoutMs: Int): Boolean {
        if (closed) return false
        bytes.forEach { inbox += it }
        val buf = inbox.toByteArray()
        val frames = CatDecode.splitCiv(buf)
        if (frames.isNotEmpty()) {
            val lastEnd = buf.indexOfLast { (it.toInt() and 0xFF) == CatDecode.END } + 1
            val keep = if (lastEnd in 1..buf.size) buf.copyOfRange(lastEnd, buf.size) else ByteArray(0)
            inbox.clear(); keep.forEach { inbox += it }
            frames.forEach { handle(it) }
        }
        return true
    }

    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        var n = 0
        while (n < buf.size && outbox.isNotEmpty()) { buf[n++] = outbox.removeFirst() }
        return n
    }

    override fun close() { closed = true; outbox.clear(); inbox.clear() }

    private fun emit(f: ByteArray) { f.forEach { outbox.addLast(it) } }
    private fun frameToCtrl(cmd: Int, data: ByteArray = ByteArray(0)): ByteArray =
        byteArrayOf(0xFE.toByte(), 0xFE.toByte(), ctrlAddr.toByte(), radioAddr.toByte(),
            cmd.toByte()) + data + byteArrayOf(CatDecode.END.toByte())
    private fun ack() = emit(frameToCtrl(CatDecode.ACK))
    private fun nak() { refusals++; emit(frameToCtrl(CatDecode.NAK)) }

    private fun handle(f: ByteArray) {
        if (f.size < 6) return
        if ((f[2].toInt() and 0xFF) != radioAddr) return
        if (echo) emit(f)
        val cmd = f[4].toInt() and 0xFF
        val d = f.copyOfRange(5, f.size - 1)
        fun at(i: Int) = if (d.size > i) d[i].toInt() and 0xFF else -1
        when (cmd) {
            0x03 -> emit(frameToCtrl(0x03, CatDecode.freqToBcdLe(hz)))
            0x04 -> emit(frameToCtrl(0x04, byteArrayOf(mode.toByte(), 0x01)))
            0x05 -> CatDecode.bcdLeToFreq(d)?.let { hz = it; ack() } ?: nak()
            0x06 -> if (d.isEmpty()) nak() else { mode = at(0); ack() }
            0x07 -> if (at(0) == 0x00 || at(0) == 0x01) ack() else nak()
            0x16 -> if (at(0) == 0x42) { toneOn = at(1) == 1; ack() } else nak()
            0x1B -> {
                if (at(0) != 0x00) { nak(); return }
                if (d.size < 4) { emit(frameToCtrl(0x1B, byteArrayOf(0x00) + CatDecode.toneToBcdBe(toneTenthHz))); return }
                val t = CatDecode.bcdBeToTone(d, 1)
                if (t == null || !CatDecode.toneInRange(t)) nak() else { toneTenthHz = t; ack() }
            }
            0x1C -> if (at(0) == 0x00)
                emit(frameToCtrl(0x1C, byteArrayOf(0x00, if (transmitting) 0x01 else 0x00))) else nak()
            else -> nak()
        }
    }
}

/**
 * An in-memory FT-817: one frequency, a mode, a tone, and the inverted status
 * bit that catches everyone once.
 *
 * Yaesu CAT has no address or delimiter: always five bytes out, and a reply
 * whose length depends on the question. Nothing to split, everything to count —
 * one extra byte shifts everything after it.
 */
class Ft817Sim : SerialLink {

    var hz: Long = 145_800_000L; private set
    var mode: Int = 0x01; private set
    var toneTenthHz: Int = 0; private set
    var toneMode: Int = 0x8A; private set
    /** True while transmitting. The status bit, however, is set on **receive**. */
    var transmitting: Boolean = false

    /** Commands not understood and left unanswered. */
    var refusals: Int = 0; private set

    val received = ArrayList<ByteArray>()

    private val outbox = ArrayDeque<Byte>()
    private val inbox = ArrayList<Byte>()
    private var closed = false

    override fun write(bytes: ByteArray, timeoutMs: Int): Boolean {
        if (closed) return false
        bytes.forEach { inbox += it }
        while (inbox.size >= 5) {
            val f = ByteArray(5) { inbox[it] }
            repeat(5) { inbox.removeAt(0) }
            handle(f)
        }
        return true
    }

    override fun read(buf: ByteArray, timeoutMs: Int): Int {
        var n = 0
        while (n < buf.size && outbox.isNotEmpty()) { buf[n++] = outbox.removeFirst() }
        return n
    }

    override fun close() { closed = true; outbox.clear(); inbox.clear() }

    val isClosed: Boolean get() = closed

    private fun emit(vararg b: Byte) { b.forEach { outbox.addLast(it) } }

    private fun handle(f: ByteArray) {
        received += f
        fun p(i: Int) = f[i].toInt() and 0xFF
        when (p(4)) {
            0x00 -> { transmitting = true; emit(0x00) }
            0x81 -> { transmitting = false; emit(0x00) }
            // PTT as the FT-817 manual gives it (the two lines above are the older bench guess): 08 keys, 88 releases.
            0x08 -> { transmitting = true; emit(0x00) }
            0x88 -> { transmitting = false; emit(0x00) }
            0x01 -> {
                val v = CatDecode.yaesuFreqOf(f)
                if (v == null) { refusals++; return }
                hz = v; emit(0x00)
            }
            0x03 -> {
                val b = CatDecode.yaesuFreq(hz)
                emit(b[0], b[1], b[2], b[3], mode.toByte())
            }
            0x07 -> { mode = p(0); emit(0x00) }
            0x0A -> {
                if (p(0) != 0x8A && p(0) != 0x4A && p(0) != 0x2A) { refusals++; return }
                toneMode = p(0); emit(0x00)
            }
            0x0B -> {
                val t = (p(0) shr 4) * 1000 + (p(0) and 0x0F) * 100 +
                    (p(1) shr 4) * 10 + (p(1) and 0x0F)
                if (!CatDecode.toneInRange(t)) { refusals++; return }
                toneTenthHz = t; emit(0x00)
            }
            0xF7 -> {
                // Bit 7 is SET on receive, cleared on transmit. Counter-intuitive
                // but per the manual; inverting it means writing the VFO while
                // the rig transmits.
                val b = if (transmitting) 0x00 else 0x80
                emit(b.toByte())
            }
            else -> refusals++
        }
    }
}
