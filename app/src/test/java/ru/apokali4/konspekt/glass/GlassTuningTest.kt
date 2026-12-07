package ru.apokali4.konspekt.glass

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassTuningTest {
    @Test
    fun visibleGlassHasNoBlurOrDrawnContour() {
        assertEquals(GlassEdge.None, GlassTuning.edge)
        assertEquals(0.dp, GlassTuning.cardBlur)
        assertEquals(0.dp, GlassTuning.chromeBlur)
        assertEquals(0f, GlassTuning.lightChromeTintStrength, 0.0001f)
        assertEquals(0f, GlassTuning.darkChromeTintStrength, 0.0001f)
    }

    @Test
    fun chromeUsesAConvexMagnifyingLens() {
        assertTrue(GlassTuning.chromeMagnification >= 1.12f)
        assertTrue(GlassTuning.chromeRefraction >= 20.dp)
        assertTrue(GlassTuning.chromeBezel >= 20.dp)
    }

    @Test
    fun shaderLayerIncludesBleedOutsideTheVisiblePanel() {
        assertEquals(148, lensLayerExtent(100, 24))
        assertEquals(196, lensLayerExtent(120, 38))
    }

    @Test
    fun studyContentKeepsClearanceFromFloatingChrome() {
        assertTrue(GlassTuning.studyTopContentInset >= 120.dp)
        assertTrue(GlassTuning.studyBottomContentInset >= 136.dp)
    }
}
