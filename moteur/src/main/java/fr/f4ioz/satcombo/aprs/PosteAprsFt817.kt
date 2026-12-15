/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.cat.Ft817Cat

/**
 * The FT-817 as seen by APRS transmit: audio through the USB sound card, PTT by CAT
 * (no VOX, no RTS/DTR). Frequency and mode are read back from the rig; the FT-817 has
 * no satellite mode (never "satellite on"). Its mode byte is translated to the CI-V
 * byte [AprsEmission] checks (FM: 0x08 on the FT-817, 0x05 for the check).
 */
class PosteAprsFt817(private val rig: Ft817Cat) : PosteAprs {
    override suspend fun frequence(): Long? = rig.readFrequencyAndMode()?.first
    override suspend fun mode(): Int? = rig.readFrequencyAndMode()?.second?.let { if (it == Ft817Cat.MODE_FM) 0x05 else it or 0x100 }
    override suspend fun modeSatellite(): Boolean? = false
    override suspend fun emission(on: Boolean): Boolean = rig.ptt(on)
    override suspend fun enEmission(): Boolean? = rig.isTransmitting()
}
