/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * satme_phonie.py's own tests (squelch mask, cleaning, hallucination filter, language choice) (Python's unittest), when the speech engine's
 * environment is on this PC (SATME_PHONIE_PYTHON, else ~/.satme/stt): skipped
 * otherwise. Nothing is installed, nothing downloaded.
 */
class PhoniePythonTest {

    @Test fun `tests du programme satme_phonie py`() {
        val py = System.getenv("SATME_PHONIE_PYTHON")?.let { File(it) }
            ?: File(System.getProperty("user.home"), ".satme/stt/" + if (OutilsPc.windows) "Scripts/python.exe" else "bin/python")
        assumeTrue("pas d'environnement Python : ${py.path}", py.isFile)
        val d = File(System.getProperty("java.io.tmpdir"), "satme-phonie-py-" + System.nanoTime()).apply { mkdirs() }
        try {
            for (n in listOf("/phonie/satme_phonie.py", "/phonie/test_satme_phonie.py"))
                File(d, n.substringAfterLast('/')).writeBytes(javaClass.getResourceAsStream(n)!!.readBytes())
            val numpy = ProcessBuilder(py.path, "-c", "import numpy").start().waitFor(60, TimeUnit.SECONDS)
            assumeTrue(numpy)
            val p = ProcessBuilder(py.path, "-m", "unittest", "-v", "test_satme_phonie").directory(d).redirectErrorStream(true)
                .apply { environment()["SATME_PHONIE_DIR"] = d.path }.start()
            val sortie = p.inputStream.bufferedReader().readText()
            p.waitFor(120, TimeUnit.SECONDS)
            println(sortie)
            assertEquals(sortie, 0, p.exitValue())
        } finally { d.deleteRecursively() }
    }
}
