package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceSearchNumberTest {
    @Test fun normalizesDigitsWithoutChangingChannelNames() {
        assertEquals("123", normalizeVoiceNumber("one two three"))
        assertEquals("123", normalizeVoiceNumber("एक दो तीन"))
        assertEquals("Star One", normalizeVoiceNumber("Star One"))
    }
}
