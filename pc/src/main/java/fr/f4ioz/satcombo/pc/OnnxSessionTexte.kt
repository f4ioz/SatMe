/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.util.function.Function

/**
 * A network on the processor whose picture may be any size: `[planes, w, h]`
 * in, its first output back; `"signes"` in, the signs written in the model; `"classes"`, its last
 * dimension.
 * Loaded only by [OnnxPc]'s class loader, as [OnnxSessionIa].
 */
class OnnxSessionTexte(modele: String, fils: Int) : Function<Array<Any>, Any>, AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { o ->
        o.setIntraOpNumThreads(fils)
        o.setInterOpNumThreads(1)
        // Waiting threads sleep: the station needs the processor more than this does.
        o.addConfigEntry("session.intra_op.allow_spinning", "0")
        // Every picture's lines have their own widths: no memory plan kept for each.
        o.setMemoryPatternOptimization(false)
        o.setCPUArenaAllocator(false)
        env.createSession(modele, o)
    }
    private val entree = session.inputNames.first()

    override fun apply(a: Array<Any>): Any {
        if (a[0] == "signes") return session.metadata.customMetadata["character"].orEmpty()
        if (a[0] == "classes") return ((session.outputInfo.values.first().info as ai.onnxruntime.TensorInfo).shape.last()).toInt()
        val w = a[1] as Int; val h = a[2] as Int
        OnnxTensor.createTensor(env, FloatBuffer.wrap(a[0] as FloatArray), longArrayOf(1, 3, h.toLong(), w.toLong())).use { t ->
            session.run(mapOf(entree to t)).use { r ->
                val fb = (r.get(0) as OnnxTensor).floatBuffer
                return FloatArray(fb.remaining()).also { fb.get(it) }
            }
        }
    }

    override fun close() = session.close()
}
