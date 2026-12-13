package dev.omalauncher.ui.home

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGridResizeTest {
    private val rect = IntRect(0, 0, 100, 100)

    @Test
    fun rightResizeHandleIncludesTheOuterGrabBoundary() {
        val edges = edgesAt(rect, Offset(120f, 50f), grab = 20, sideGrab = 30)

        assertTrue(edges.right)
        assertFalse(edges.top)
        assertFalse(edges.bottom)
    }

    @Test
    fun horizontalHandlesAreAvailableAtTheirMidpoints() {
        val left = edgesAt(rect, Offset(1f, 50f), grab = 20, sideGrab = 30)
        val right = edgesAt(rect, Offset(99f, 50f), grab = 20, sideGrab = 30)

        assertTrue(left.left)
        assertTrue(right.right)
        assertFalse(left.top || left.bottom)
        assertFalse(right.top || right.bottom)
    }

    @Test
    fun verticalHandlesAreAvailableAtTheirMidpoints() {
        val top = edgesAt(rect, Offset(50f, 1f), grab = 20, sideGrab = 30)
        val bottom = edgesAt(rect, Offset(50f, 99f), grab = 20, sideGrab = 30)

        assertTrue(top.top)
        assertTrue(bottom.bottom)
        assertFalse(top.left || top.right)
        assertFalse(bottom.left || bottom.right)
    }

    @Test
    fun cornersDoNotSelectOverlappingResizeAxes() {
        val edges = edgesAt(rect, Offset(1f, 1f), grab = 20, sideGrab = 30)

        assertFalse(edges.any)
    }
}
