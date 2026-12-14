package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGridResizeTest {
    @Test
    fun rightResizeHandleIncludesTheOuterGrabBoundary() {
        val edges = edgesAt(IntRect(0, 0, 100, 100), Offset(120f, 50f), grab = 20, sideGrab = 30)

        assertTrue(edges.right)
    }

    @Test
    fun providerResizeModeFiltersPhysicalEdgesBeforeTurnedGridMapping() {
        val horizontal = android.appwidget.AppWidgetProviderInfo.RESIZE_HORIZONTAL
        val vertical = android.appwidget.AppWidgetProviderInfo.RESIZE_VERTICAL
        val both = android.appwidget.AppWidgetProviderInfo.RESIZE_BOTH
        val right = Edges(false, false, true, false)

        assertEquals(right, mapGridEdges(filterResizeEdges(right, horizontal), turned = false))
        assertFalse(mapGridEdges(filterResizeEdges(right, vertical), turned = true).any)
        assertEquals(right, mapGridEdges(filterResizeEdges(right, both), turned = false))
        assertEquals(Edges(false, false, false, true), mapGridEdges(filterResizeEdges(right, horizontal), turned = true))
    }
}
