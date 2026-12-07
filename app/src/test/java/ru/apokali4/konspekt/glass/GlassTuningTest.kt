package ru.apokali4.konspekt.glass

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassTuningTest {
    @Test
    fun everyVisibleSurfaceUsesACompactBezel() {
        assertTrue(GlassTuning.cardBezel <= 2.dp)
        assertTrue(GlassTuning.chromeBezel <= 2.dp)
        assertTrue(GlassTuning.lensBezel <= 1.5.dp)
    }

    @Test
    fun floatingChromeHasReadableTintAndSafeStudyInsets() {
        assertTrue(GlassTuning.lightChromeTintStrength >= 0.28f)
        assertTrue(GlassTuning.darkChromeTintStrength in 0.08f..0.18f)
        assertTrue(GlassTuning.studyTopContentInset >= 120.dp)
        assertTrue(GlassTuning.studyBottomContentInset >= 136.dp)
    }

    @Test
    fun softGlassKeepsOpticalEffectsButRestrainsTheContour() {
        assertEquals(GlassEdge.Soft, GlassTuning.edge)
        assertEquals(8.dp, GlassTuning.chromeRefraction)
        assertEquals(0.06f, GlassTuning.softEdgeLight, 0.0001f)
        assertTrue(GlassTuning.softContourWidth <= 0.35.dp)
        assertTrue(GlassTuning.softShadowScale < 0.05f)
    }
}
