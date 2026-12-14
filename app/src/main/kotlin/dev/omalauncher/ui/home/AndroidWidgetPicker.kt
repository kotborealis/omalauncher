package dev.omalauncher.ui.home

import android.appwidget.AppWidgetProviderInfo
import android.annotation.SuppressLint
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.omalauncher.R
import dev.omalauncher.ui.BracketAction
import dev.omalauncher.ui.DialogFrame
import dev.omalauncher.ui.Mono
import dev.omalauncher.ui.Palette
import dev.omalauncher.ui.TextSize
import dev.omalauncher.widgets.WidgetGridGeometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class WidgetPickerEntry(
    val packageName: String,
    val info: AppWidgetProviderInfo,
    val title: String,
    val appName: String,
    val description: String?,
    val sizeLabel: String,
)

internal fun groupWidgetPickerEntries(entries: List<WidgetPickerEntry>): List<Pair<String, List<WidgetPickerEntry>>> {
    val appNames = entries.groupBy { it.packageName }
        .mapValues { (_, widgets) -> widgets.first().appName }
    return entries.groupBy { it.packageName }.entries
        .sortedWith(compareBy<Map.Entry<String, List<WidgetPickerEntry>>>(
            { appNames[it.key].orEmpty().trim().lowercase() },
            { it.key.lowercase() },
            { it.key },
        ))
        .map { it.key to it.value }
}

@SuppressLint("NewApi")
internal fun pickerDescription(info: AppWidgetProviderInfo, api: Int, context: android.content.Context): CharSequence? =
    if (api >= Build.VERSION_CODES.S) runCatching { info.loadDescription(context) }.getOrNull()?.takeIf { it.isNotBlank() } else null

internal fun pickerCellSize(width: Int, height: Int, geometry: WidgetGridGeometry?): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    val capacity = geometry?.let { if (it.turned) it.rows to it.columns else it.columns to it.rows }
    if (capacity != null && (width > capacity.first || height > capacity.second)) return null
    return width to height
}

internal fun pickerSizeLabel(cells: Pair<Int, Int>?, minWidthDp: Int, minHeightDp: Int): String =
    cells?.let { "${it.first}×${it.second}" } ?: "${minWidthDp}×${minHeightDp} dp"

@Composable
@SuppressLint("NewApi")
internal fun AndroidWidgetPicker(
    providers: List<AppWidgetProviderInfo>,
    geometry: WidgetGridGeometry?,
    onSelect: (AppWidgetProviderInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val entries by produceState<List<WidgetPickerEntry>>(emptyList(), providers, geometry) {
        value = withContext(Dispatchers.IO) {
            providers.mapNotNull { info ->
                runCatching {
                    val app = context.packageManager.getApplicationInfo(info.provider.packageName, 0)
                    val targetCells =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) pickerCellSize(info.targetCellWidth, info.targetCellHeight, geometry)
                        else null
                    WidgetPickerEntry(
                        info.provider.packageName, info, info.loadLabel(context.packageManager).toString(),
                        context.packageManager.getApplicationLabel(app).toString(),
                        pickerDescription(info, Build.VERSION.SDK_INT, context)?.toString(),
                        pickerSizeLabel(targetCells, info.minWidth, info.minHeight),
                    )
                }.getOrNull()
            }
        }
    }
    val needle = query.trim()
    val filtered = entries.filter {
        needle.isEmpty() || it.title.contains(needle, true) || it.appName.contains(needle, true) ||
            it.description.orEmpty().contains(needle, true)
    }
    val groups = groupWidgetPickerEntries(filtered)
    val searchDescription = stringResource(R.string.files_search)

    DialogFrame(onDismiss) {
        BasicText(stringResource(R.string.home_add_android_widget), style = Mono.copy(fontSize = TextSize.Title))
        BasicTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            textStyle = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item),
            cursorBrush = SolidColor(Palette.accent),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(Palette.background).padding(horizontal = 12.dp, vertical = 10.dp)
                .semantics { contentDescription = searchDescription },
            decorationBox = { inner -> Box {
                if (query.isEmpty()) BasicText(stringResource(R.string.files_search), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Item))
                inner()
            } },
        )
        if (groups.isEmpty()) BasicText(stringResource(R.string.files_no_matches), style = Mono.copy(color = Palette.muted))
        else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            groups.forEach { (packageName, appEntries) ->
                val appName = appEntries.first().appName
                item(key = "app:$packageName") {
                    AppGroupHeader(appName, packageName)
                }
                items(appEntries, key = { it.info.provider.flattenToString() }) { entry ->
                    WidgetProviderRow(entry) { onSelect(entry.info) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BracketAction(stringResource(R.string.store_cancel), Palette.muted, onClick = onDismiss)
        }
    }
}

@Composable
private fun AppGroupHeader(appName: String, packageName: String) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(null, packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toBitmap().asImageBitmap()
            }.getOrNull()
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)
        .semantics { contentDescription = appName }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        bitmap?.let { Image(it, appName, Modifier.size(28.dp)) }
        BasicText(appName, style = Mono.copy(color = Palette.accent, fontSize = TextSize.Item))
    }
}

@Composable
private fun WidgetProviderRow(entry: WidgetPickerEntry, onClick: () -> Unit) {
    val context = LocalContext.current
    val info = entry.info
    val bitmap by produceState<ImageBitmap?>(null, info) {
        value = withContext(Dispatchers.IO) {
            val density = context.resources.displayMetrics.densityDpi
            val drawable = runCatching { info.loadPreviewImage(context, density) }.getOrNull()
                ?: runCatching { info.loadIcon(context, density) }.getOrNull()
            runCatching { drawable?.toBitmap()?.asImageBitmap() }.getOrNull()
        }
    }
    val size = entry.sizeLabel
    val a11y = listOfNotNull(entry.title, entry.appName, size, entry.description)
        .joinToString(", ")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.background)
            .clickable(onClick = onClick).semantics { contentDescription = a11y }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (bitmap != null) Image(bitmap!!, a11y, Modifier.size(64.dp))
        else Box(Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).background(Palette.surface), contentAlignment = Alignment.Center) {
            BasicText(entry.title.take(1).uppercase(), style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title))
        }
        Column {
            BasicText(entry.title, style = Mono.copy(fontSize = TextSize.Item), maxLines = 2, overflow = TextOverflow.Ellipsis)
            BasicText(size, style = Mono.copy(color = Palette.muted))
            entry.description?.let { BasicText(it, style = Mono.copy(color = Palette.muted), maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}
