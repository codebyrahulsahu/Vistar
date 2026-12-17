package com.vistaar.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeOrientationTest {
    @Test fun portraitAndLandscapeHaveDeadZones() {
        assertTrue(isPhysicalPortrait(0)); assertTrue(isPhysicalPortrait(350))
        assertTrue(isPhysicalLandscape(90)); assertTrue(isPhysicalLandscape(270))
        assertFalse(isPhysicalLandscape(45)); assertFalse(isPhysicalPortrait(45))
        assertFalse(isPhysicalPortrait(-1)); assertFalse(isPhysicalLandscape(-1))
    }
}
