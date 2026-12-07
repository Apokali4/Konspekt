package ru.apokali4.konspekt.glass

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassTuningTest {
    @Test
    fun importedGlassKeepsItsConfiguredOpticalParameters() {
        assertEquals(0.dp, GlassTuning.cardBlur)
        assertTrue(GlassTuning.cardRefraction >= 20.dp)
        assertTrue(GlassTuning.cardBezel >= 20.dp)
        assertEquals(0.dp, GlassTuning.chromeBlur)
        assertEquals(24.dp, GlassTuning.chromeRefraction)
        assertEquals(28.dp, GlassTuning.chromeBezel)
        assertEquals(0f, GlassTuning.lightChromeTintStrength, 0.0001f)
        assertEquals(0f, GlassTuning.darkChromeTintStrength, 0.0001f)
    }

    @Test
    fun studyContentKeepsClearanceFromFloatingChrome() {
        assertTrue(GlassTuning.studyTopContentInset >= 120.dp)
        assertTrue(GlassTuning.studyBottomContentInset >= 136.dp)
    }
}
