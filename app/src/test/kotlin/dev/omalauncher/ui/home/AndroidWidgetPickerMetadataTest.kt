package dev.omalauncher.ui.home

import android.appwidget.AppWidgetProviderInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidWidgetPickerMetadataTest {
    @Test
    fun usesTargetCellsOnlyWhenAvailable() {
        val info = AppWidgetProviderInfo().apply { targetCellWidth = 3; targetCellHeight = 2 }
        assertEquals(3 to 2, pickerCellSize(info, 31))
        assertNull(pickerCellSize(info, 30))
        info.targetCellWidth = 0
        assertNull(pickerCellSize(info, 31))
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
        "Widget", appName, null, 2, 1,
    )
}
