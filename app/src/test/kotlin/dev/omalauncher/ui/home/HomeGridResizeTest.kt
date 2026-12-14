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

        val grid = Grid(100, 100, 0, GridPad(0, 0, 0, 0), 2)
        val turnedGrid = Grid(100, 100, 0, GridPad(0, 0, 0, 0), 2, turned = true)

        assertEquals(right, grid.edges(filterResizeEdges(right, horizontal)))
        assertFalse(grid.edges(filterResizeEdges(right, vertical)).any)
        assertEquals(right, grid.edges(filterResizeEdges(right, both)))
        assertEquals(Edges(false, false, false, true), turnedGrid.edges(filterResizeEdges(right, horizontal)))
    }
}
