package dev.omalauncher.widgets

import org.junit.Assert.*
import org.junit.Test

class AndroidWidgetProviderSizeTest {
    private val geometry = WidgetGridGeometry(100f, 80f, 10, 500, 400, 5, 5, Screen.MAIN, false)

    private fun size(g: WidgetGridGeometry? = geometry, screen: Screen = Screen.MAIN, turned: Boolean = false,
                     minW: Int = 0, minH: Int = 0, targetW: Int? = null, targetH: Int? = null,
                     maxW: Int = 0, maxH: Int = 0) =
        providerCellSize(g, screen, turned, minW, minH, 0, 0, targetW, targetH, maxW, maxH)

    @Test fun physicalCeilGapAndUnequalAxes() {
        assertEquals(2 to 3, size(minW = 180, minH = 151).minimum)
    }

    @Test fun turnedMapsPhysicalAxesToLogicalAxes() {
        assertEquals(3 to 2, size(turned = true, minW = 180, minH = 151).minimum)
    }

    @Test fun targetsAndMaximaRespectBounds() {
        val actual = size(minW = 100, minH = 80, targetW = 4, targetH = 4, maxW = 210, maxH = 170)
        assertEquals(3 to 3, actual.target)
        assertEquals(3 to 3, actual.maximum)
    }

    @Test fun missingOrWrongScreenGeometryIsNotReady() {
        assertFalse(size(null).geometryReady)
        assertFalse(size(screen = Screen.COVER).geometryReady)
    }

    @Test fun impossibleMinimumPreserved() {
        val actual = size(minW = 900, minH = 500)
        assertEquals(10 to 7, actual.minimum)
        assertFalse(actual.fits)
    }

    @Test fun minimumAtPhysicalGridBoundaryFits() {
        val exactGrid = geometry.copy(cellWidthPx = 102f, cellHeightPx = 82f)
        val actual = size(geometry = exactGrid, minW = 500, minH = 400)
        assertEquals(5 to 5, actual.minimum)
        assertTrue(actual.fits)
    }

    @Test fun tooTallMinimumFailsEvenWhenGridHasManyRows() {
        val tallGrid = geometry.copy(rows = 20, availableHeightPx = 300)
        val actual = size(geometry = tallGrid, minH = 350)
        assertTrue(actual.minimum.second <= tallGrid.rows)
        assertFalse(actual.fits)
    }

    @Test fun turnedTooWideMinimumFailsAgainstPhysicalViewport() {
        val narrowViewport = geometry.copy(availableWidthPx = 180, columns = 20, rows = 20, turned = true)
        val actual = size(geometry = narrowViewport, turned = true, minW = 200)
        assertTrue(actual.minimum.second <= narrowViewport.rows)
        assertFalse(actual.fits)
    }

    @Test fun absentMaximumUsesGridCapacity() {
        val actual = size()
        assertEquals(5 to 5, actual.maximum)
    }

    @Test fun turnedAbsentMaximumUsesSwappedLogicalCapacity() {
        val actual = size(geometry = geometry.copy(columns = 4, rows = 3), turned = true)
        assertEquals(4 to 3, actual.maximum)
    }
}
