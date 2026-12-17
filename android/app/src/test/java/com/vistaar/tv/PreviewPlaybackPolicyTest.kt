package com.vistaar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewPlaybackPolicyTest {
    @Test fun previewAndFullQualityLimitsAreIndependentOfPlaybackPosition() {
        assertEquals(854 to 480, previewVideoLimit(false, 854, 480))
        assertEquals(Int.MAX_VALUE to Int.MAX_VALUE, previewVideoLimit(true, 854, 480))
    }
    @Test fun mutePreferenceIsRespectedInBothModes() {
        assertEquals(0f, previewVolume(false, false), 0f)
        assertEquals(0f, previewVolume(false, true), 0f)
        assertEquals(0f, previewVolume(true, true), 0f)
        assertEquals(1f, previewVolume(true, false), 0f)
    }
}
