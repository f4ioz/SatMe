package fr.f4ioz.satcombo.pc.vara

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** VARA SAT on its own port, and only VARA SAT accepted on it (seen 07/12: TellusMe's Mercury answered as « VARA HF v4.9.0 » on 8300). */
class VaraSatPortTest {
    @Test fun son_propre_port() { assertEquals(8400, VaraSatPc.PORT_SAT); assertTrue(VaraSatPc.PORT_SAT != LienVara.PORT) }

    @Test fun seul_vara_sat_est_accepte() {
        assertTrue(VaraSatPc.modemSat("VARA SAT v4.4.5"))
        assertFalse(VaraSatPc.modemSat("VARA HF v4.9.0"))
        assertFalse(VaraSatPc.modemSat("VARA FM v4.4.3"))
    }
}
