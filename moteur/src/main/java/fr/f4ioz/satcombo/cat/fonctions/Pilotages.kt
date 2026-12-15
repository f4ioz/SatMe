/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat.fonctions

import fr.f4ioz.satcombo.cat.CatDecode
import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.PuissanceRf
import kotlinx.coroutines.runBlocking

/**
 * **One rig's functions on its own line** ([Capacites] says which): read one, write one. Everything goes through the rig's own line and its
 * guard (the line guards of each program (TellusMe's LienKenwood, LienYaesu, LienReception; SatMe-PC's [LigneKenwoodPc])), which lets out only
 * the frames the table lists ([Capacites.autorisesKw] and its siblings): a frame the table does not hold is refused before the wire.
 * The answers are never trusted blindly: a read that does not parse is « null » (the rig is mute, or said no), a write that is not
 * acknowledged is « false ».
 */
interface PilotageCat {
    val capacites: Capacites
    /** The rig's value of [f], null when it did not say (silent, refused, another form). Read only. */
    fun lis(f: Fonction): Int?
    /** Sets [f] to [v] ([Fonction.accepte] was checked); false when the rig refused or did not acknowledge. The caller reads it back. */
    fun ecris(f: Fonction, v: Int): Boolean
}

/** A Kenwood line: one `;`-ended command, its answer (null: silent) — [reponse] false: nothing is waited for (a setting). One conversation at a time. */
interface LigneKenwood { fun commande(c: String, reponse: Boolean = true): String? }
/** An old Yaesu line: a five-byte block (four parameters, then [op]); [attendus] bytes of answer (0: none, an empty array when sent). */
interface LigneYaesu { fun commande(p: ByteArray, op: Int, attendus: Int = 0): ByteArray? }

/** The TS-2000: Kenwood's `;`-ended commands, through a [LigneKenwood] (one conversation at a time on its line). */
class PilotageKenwood(private val p: LigneKenwood) : PilotageCat {
    override val capacites: Capacites get() = CapacitesPoste.TS2000
    private val ac = Regex("^AC(\\d)(\\d)\\d;$")

    override fun lis(f: Fonction): Int? = when (val c = f.cmd) {
        is Cmd.Kw -> if (c.avant != null && p.commande(c.avant, reponse = false) == null) null
            else p.commande(c.lire)?.let { r -> c.rep.find(r)?.groupValues?.get(1)?.toIntOrNull() }
        is Cmd.KwCoupleur -> p.commande("AC;")?.let { r -> ac.find(r)?.groupValues?.get(2)?.toIntOrNull() }
        else -> null
    }

    override fun ecris(f: Fonction, v: Int): Boolean = when (val c = f.cmd) {
        is Cmd.Kw -> c.ecrire?.let { e -> p.commande(e(v), reponse = false) != null } ?: false
        // P1 (the receive side's tuner) is kept as the rig says it; P3 = 0: stop, never a tuning.
        is Cmd.KwCoupleur -> p.commande("AC;")?.let { r -> ac.find(r)?.groupValues?.get(1) }
            ?.let { p1 -> p.commande("AC$p1${v}0;", reponse = false) != null } ?: false
        else -> false
    }
}

/** An Icom rig on CI-V (IC-7000, IC-9700, G90): the engine's [CivController] (framing, echo, addresses, line lock). */
class PilotageIcom(private val civ: CivController, override val capacites: Capacites) : PilotageCat {
    private fun bytes(l: List<Int>) = ByteArray(l.size) { l[it].toByte() }

    override fun lis(f: Fonction): Int? = runBlocking {
        when (val c = f.cmd) {
            is Cmd.Civ -> {
                val sub = c.sub.firstOrNull() ?: -1
                val frames = civ.exchange(c.cmd, bytes(c.sub), expect = c.cmd, expectSub = sub, timeoutMs = 400)
                val p = CatDecode.payload(frames, civ.radioAddr, civ.controllerAddr, c.cmd, sub) ?: return@runBlocking null
                when (c.forme) {
                    Forme.NIVEAU -> PuissanceRf.decode(p)
                    Forme.OCTET -> p.firstOrNull()?.let { it.toInt() and 0xFF }
                }
            }
            is Cmd.CivFiltre -> civ.readModeFiltre()?.second
            else -> null
        }
    }

    override fun ecris(f: Fonction, v: Int): Boolean = runBlocking {
        fun ack(frames: List<ByteArray>) = CatDecode.isAck(frames, civ.radioAddr, civ.controllerAddr)
        when (val c = f.cmd) {
            is Cmd.Civ -> ack(civ.exchange(c.cmd, bytes(c.sub + Capacites.octets(c.forme, v))))
            is Cmd.CivFixe -> ack(civ.exchange(c.cmd, bytes(c.data)))
            is Cmd.CivMemoire -> ack(civ.exchange(0x08, bytes(Capacites.bcd4(v))))
            is Cmd.CivFiltre -> civ.readModeFiltre()?.first?.let { m -> civ.setMode(m, v) } ?: false
            else -> false
        }
    }
}

/** The FT-920: five-byte blocks, through a [LigneYaesu]. Reads come from the status flags (`FA`). */
class PilotageYaesu(private val p: LigneYaesu) : PilotageCat {
    override val capacites: Capacites get() = CapacitesPoste.FT920

    override fun lis(f: Fonction): Int? {
        val c = f.cmd as? Cmd.Yae ?: return null
        val quoi = c.lire ?: return null
        val fl = p.commande(byteArrayOf(0, 0, 0, 1), 0xFA, 5) ?: return null
        val s0 = fl[0].toInt() and 0xFF; val s2 = fl[2].toInt() and 0xFF
        return when (quoi) {
            // Status flag 0, bits 0-1 (Hamlib's reading): 0 = A, 3 = B, 1 / 2 = split with the receive side on A / on B.
            "vfo" -> if ((s0 and 3) >= 2) 1 else 0
            "split" -> if ((s0 and 3) in 1..2) 1 else 0
            "coupleur" -> (s2 shr 1) and 1
            else -> null
        }
    }

    override fun ecris(f: Fonction, v: Int): Boolean {
        val c = f.cmd as? Cmd.Yae ?: return false
        val e = c.ecrire ?: return false
        return p.commande(ByteArray(4) { e(v)[it].toByte() }, c.op) != null
    }
}

/**
 * The CI-V guard made from a table: a frame leaves only when its command and its data are one the table lists (a read, or a write at a value
 * the function accepts). Nothing in any table is a PTT (`1C 00`), a CW message (`17`) or a tuner start (`1C 01 02`).
 */
object FiltreCivFonctions {
    fun permis(trame: ByteArray, c: Capacites): Boolean {
        if (trame.size < 6) return false
        val cmd = trame[4].toInt() and 0xFF
        val d = (5 until trame.size - 1).map { trame[it].toInt() and 0xFF }
        return c.autorisesCiv[cmd]?.contains(d) == true
    }
}
