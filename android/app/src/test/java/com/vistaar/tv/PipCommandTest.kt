package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PipCommandTest {
    @Test fun recognisesOnlySupportedRemoteActions() {
        assertEquals(PipCommand.PREVIOUS, pipCommand("previous"))
        assertEquals(PipCommand.TOGGLE, pipCommand("toggle"))
        assertEquals(PipCommand.NEXT, pipCommand("next"))
        assertNull(pipCommand(null))
        assertNull(pipCommand("close"))
        assertNull(pipCommand("NEXT"))
    }
}
