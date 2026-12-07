package ru.apokali4.konspekt.glass

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassTuningTest {
    @Test
    fun glassUsesNoEdgeRenderingAndNoChromeBlur() {
        assertEquals(GlassEdge.None, GlassTuning.edge)
        assertEquals(0.dp, GlassTuning.chromeBlur)
        assertEquals(0f, GlassTuning.lightChromeTintStrength, 0.0001f)
        assertEquals(0f, GlassTuning.darkChromeTintStrength, 0.0001f)
    }

    @Test
    fun contentCardsUseLightweightRefractionWithoutAnOpaqueFill() {
        assertEquals(3.dp, GlassTuning.cardBlur)
        assertEquals(8.dp, GlassTuning.cardRefraction)
        assertEquals(16.dp, GlassTuning.cardBezel)
        assertTrue(GlassTuning.cardTintStrength > 0f)
        assertEquals(0.14f, GlassTuning.cardTintStrength, 0.0001f)
        assertEquals(GlassEdge.None, GlassTuning.edge)
    }

    @Test
    fun chromeUsesAConvexMagnifyingLens() {
        assertTrue(GlassTuning.chromeMagnification >= 1.12f)
        assertEquals(8.dp, GlassTuning.chromeRefraction)
        assertEquals(16.dp, GlassTuning.chromeBezel)
        assertEquals(0f, GlassTuning.softEdgeLight, 0.0001f)
        assertEquals(0f, GlassTuning.softShadowScale, 0.0001f)
        assertEquals(0f, GlassTuning.softContourTopAlpha, 0.0001f)
        assertEquals(0f, GlassTuning.softContourMidAlpha, 0.0001f)
        assertEquals(0f, GlassTuning.softContourBottomAlpha, 0.0001f)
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
