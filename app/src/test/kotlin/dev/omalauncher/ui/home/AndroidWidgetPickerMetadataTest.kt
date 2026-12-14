package dev.omalauncher.ui.home

import android.appwidget.AppWidgetProviderInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.omalauncher.widgets.Screen
import dev.omalauncher.widgets.WidgetGridGeometry

class AndroidWidgetPickerMetadataTest {
    @Test
    fun labelsValidTargetCellsAndFallsBackToDpWhenTargetsExceedGrid() {
        assertEquals(3 to 2, pickerCellSize(3, 2, WidgetGridGeometry(80f, 80f, 8, 400, 400, 5, 5, Screen.MAIN, false)))
        assertEquals("3×2", pickerSizeLabel(3 to 2, 200, 150))
        assertNull(pickerCellSize(16, 13, WidgetGridGeometry(80f, 80f, 8, 400, 400, 5, 5, Screen.MAIN, false)))
        assertEquals("110×80 dp", pickerSizeLabel(null, 110, 80))
    }

    @Test
    fun entriesGroupByPackageAndSortByDisplayName() {
        val first = entry("z.pkg", "Zeta")
        val second = entry("a.pkg", "Alpha")
        val third = entry("z.pkg", "Z widget")
        val sameNameOtherPackage = entry("b.pkg", "Alpha")
        val grouped = groupWidgetPickerEntries(listOf(first, second, third, sameNameOtherPackage))
        assertEquals("grouped packages: ${grouped.map { it.first }}", listOf("a.pkg", "b.pkg", "z.pkg"), grouped.map { it.first })
        assertEquals(listOf(first, third), grouped.single { it.first == "z.pkg" }.second)
        assertTrue(grouped.flatMap { it.second }.contains(second))
        assertTrue(grouped.flatMap { it.second }.contains(sameNameOtherPackage))
    }

    private fun entry(packageName: String, appName: String) = WidgetPickerEntry(
        packageName,
        AppWidgetProviderInfo(),
        "Widget", appName, null, "2×1",
    )
}
