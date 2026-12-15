package dev.omalauncher.widgets

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.SparseIntArray
import androidx.compose.runtime.mutableStateListOf

data class AndroidWidgetRecord(
    val appWidgetId: Int,
    val provider: ComponentName,
    val onHome: Boolean = true,
)

data class AndroidWidgetCellSize(
    val minimum: Pair<Int, Int>,
    val target: Pair<Int, Int>,
    val maximum: Pair<Int, Int>,
    val resizeMode: Int = AppWidgetProviderInfo.RESIZE_BOTH,
    val geometryReady: Boolean = true,
    val fits: Boolean = true,
    val resizeMinimum: Pair<Int, Int> = minimum,
)

internal fun allowedResizeDimensions(resizeMode: Int): Pair<Boolean, Boolean> =
    ((resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0) to
        ((resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL) != 0)

internal fun hasOptionalInitialWidgetConfiguration(widgetFeatures: Int): Boolean =
    widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0 &&
        widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0

internal fun shouldSaveConfiguredWidget(
    resultCode: Int,
    providerPackage: String?,
    actualProviderPackage: String?,
): Boolean = resultCode == Activity.RESULT_OK

internal fun providerCellSize(
    geometry: WidgetGridGeometry?,
    screen: Screen,
    turned: Boolean,
    minWidthPx: Int,
    minHeightPx: Int,
    minResizeWidthPx: Int,
    minResizeHeightPx: Int,
    targetCellWidth: Int?,
    targetCellHeight: Int?,
    maxResizeWidthPx: Int,
    maxResizeHeightPx: Int,
    resizeMode: Int = AppWidgetProviderInfo.RESIZE_BOTH,
): AndroidWidgetCellSize {
    val g = geometry?.takeIf {
        it.screen == screen && it.cellWidthPx > 0 && it.cellHeightPx > 0 && it.columns > 0 && it.rows > 0 &&
            it.availableWidthPx > 0 && it.availableHeightPx > 0
    }
        ?: return AndroidWidgetCellSize(1 to 1, 1 to 1, 1 to 1, resizeMode, geometryReady = false, resizeMinimum = 1 to 1)
    fun widthCells(px: Int) = kotlin.math.ceil((px.coerceAtLeast(0) + g.gapPx) / g.cellWidthPx).toInt().coerceAtLeast(1)
    fun heightCells(px: Int) = kotlin.math.ceil((px.coerceAtLeast(0) + g.gapPx) / g.cellHeightPx).toInt().coerceAtLeast(1)
    fun physical(w: Int, h: Int) = if (turned) h to w else w to h
    val resizeWidth = if (minResizeWidthPx > 0) minResizeWidthPx else minWidthPx
    val resizeHeight = if (minResizeHeightPx > 0) minResizeHeightPx else minHeightPx
    val rawResizeMinimum = physical(widthCells(resizeWidth), heightCells(resizeHeight))
    val columns = g.columns
    val rows = g.rows
    val physicalCapacity = if (turned) rows to columns else columns to rows
    val targetWidth = targetCellWidth?.takeIf { it in 1..physicalCapacity.first } ?: widthCells(minWidthPx)
    val targetHeight = targetCellHeight?.takeIf { it in 1..physicalCapacity.second } ?: heightCells(minHeightPx)
    val target = physical(targetWidth, targetHeight).let { it.first.coerceIn(1, columns) to it.second.coerceIn(1, rows) }
    val minimum = rawResizeMinimum.first.coerceIn(1, columns).coerceAtMost(target.first) to
        rawResizeMinimum.second.coerceIn(1, rows).coerceAtMost(target.second)
    val resizeMinimum = rawResizeMinimum.first.coerceIn(1, columns) to rawResizeMinimum.second.coerceIn(1, rows)
    val rawMaximum =
        physical(
            if (maxResizeWidthPx > 0) widthCells(maxResizeWidthPx) else physicalCapacity.first,
            if (maxResizeHeightPx > 0) heightCells(maxResizeHeightPx) else physicalCapacity.second,
        )
    val maximum = rawMaximum.let {
        it.first.coerceIn(resizeMinimum.first, columns) to it.second.coerceIn(resizeMinimum.second, rows)
    }
    val boundedTarget = target.let {
        it.first.coerceIn(1, maximum.first) to it.second.coerceIn(1, maximum.second)
    }
    return AndroidWidgetCellSize(minimum, boundedTarget, maximum, resizeMode, true, true, resizeMinimum)
}

internal fun appWidgetIdsToDelete(
    hostIds: Set<Int>,
    declaredIds: Set<Int>,
    pendingIds: Set<Int>,
    layoutAccepted: Boolean = true,
): Set<Int> = if (layoutAccepted) hostIds - declaredIds - pendingIds else emptySet()

internal fun legacyWidgetIdsWithoutRecords(
    legacyIds: Set<Int>,
    hostIds: Set<Int>,
    recordedIds: Set<Int>,
): Set<Int> = (legacyIds intersect hostIds) - recordedIds

internal fun confirmedUninstalled(
    actualProviderPackage: String?,
    storedPackageInstalled: Boolean,
): Boolean = actualProviderPackage == null && !storedPackageInstalled

internal fun packageRemovalMatches(
    storedProviderPackage: String,
    actualProviderPackage: String?,
    removedPackage: String,
    replacing: Boolean,
): Boolean =
    !replacing && storedProviderPackage == removedPackage &&
        (actualProviderPackage == null || actualProviderPackage == removedPackage)

class AndroidWidgets(
    context: Context,
    hostId: Int = DEFAULT_HOST_ID,
) {
    private val appContext = context.applicationContext
    private val host = object : AppWidgetHost(appContext, hostId) {
        fun clearHostedViews() = clearViews()
    }
    fun startConfigureActivityForResult(activity: Activity, appWidgetId: Int, requestCode: Int) {
        host.startAppWidgetConfigureActivityForResult(activity, appWidgetId, 0, requestCode, null)
    }
    private val manager = AppWidgetManager.getInstance(appContext)
    private val legacy = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    fun providerInfo(appWidgetId: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(appWidgetId)
    private val sizes = mutableMapOf<Int, Pair<Int, Int>>()
    private var viewOwner: android.app.Activity? = null
    private val pendingIds = mutableSetOf<Int>()
    val records = mutableStateListOf<AndroidWidgetRecord>()

    init {
        importLegacy()
    }

    fun allocateId(): Int = host.allocateAppWidgetId().also(pendingIds::add)

    fun keepPendingId(appWidgetId: Int?) {
        if (appWidgetId != null && appWidgetId in host.appWidgetIds) pendingIds.add(appWidgetId)
    }

    fun add(appWidgetId: Int): Boolean {
        if (appWidgetId < 0) return false
        val provider = manager.getAppWidgetInfo(appWidgetId)?.provider ?: return false
        val existing = records.indexOfFirst { it.appWidgetId == appWidgetId }
        val record = AndroidWidgetRecord(appWidgetId, provider)
        if (existing < 0) records.add(record) else records[existing] = record
        return true
    }

    fun registerFromLayout(appWidgetId: Int, provider: ComponentName): Boolean {
        if (appWidgetId !in host.appWidgetIds || manager.getAppWidgetInfo(appWidgetId)?.provider != provider) return false
        val index = records.indexOfFirst { it.appWidgetId == appWidgetId }
        val record = AndroidWidgetRecord(appWidgetId, provider)
        if (index < 0) records.add(record) else records[index] = record
        return true
    }

    fun reconcile(placed: Map<Int, ComponentName>, declaredIds: Set<Int>, layoutAccepted: Boolean = true) {
        val validIds = host.appWidgetIds.toSet()
        val active = placed.filter { (id, provider) ->
            id in validIds && manager.getAppWidgetInfo(id)?.provider == provider
        }
        val unavailable = records.filter { it.appWidgetId in declaredIds } +
            if (layoutAccepted) placed.mapNotNull { (id, provider) ->
                if (id !in validIds || manager.getAppWidgetInfo(id)?.provider != provider) AndroidWidgetRecord(id, provider) else null
            } else emptyList()
        records.clear()
        records.addAll((active.map { AndroidWidgetRecord(it.key, it.value) } + unavailable)
            .distinctBy { it.appWidgetId })
        appWidgetIdsToDelete(validIds, declaredIds, pendingIds, layoutAccepted).forEach(host::deleteAppWidgetId)
    }

    fun packageRemoved(packageName: String, replacing: Boolean): Set<Int> =
        records.filter { it.onHome }.filter { record ->
            packageRemovalMatches(
                record.provider.packageName,
                manager.getAppWidgetInfo(record.appWidgetId)?.provider?.packageName,
                packageName,
                replacing,
            )
        }.map { it.appWidgetId }.toSet()

    fun layoutWritten(ids: Set<Int>) {
        pendingIds.removeAll(ids)
    }

    fun installed(packageName: String): Boolean =
        try {
            appContext.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            false
        }

    fun confirmedUninstalled(appWidgetId: Int, provider: ComponentName): Boolean {
        val actualProvider = manager.getAppWidgetInfo(appWidgetId)?.provider
        return confirmedUninstalled(actualProvider?.packageName, installed(provider.packageName))
    }

    fun view(context: Context, appWidgetId: Int, colors: Map<String, Int>): AppWidgetHostView? {
        val record = records.firstOrNull { it.appWidgetId == appWidgetId } ?: return null
        val info = manager.getAppWidgetInfo(appWidgetId) ?: return null
        if (info.provider != record.provider) return null
        val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>()
            .firstOrNull() ?: return null
        if (viewOwner !== activity) {
            host.clearHostedViews()
            viewOwner = activity
        }
        val view = try {
            host.createView(activity, appWidgetId, info)
        } catch (_: IllegalArgumentException) {
            return null
        }
        view.setPadding(0, 0, 0, 0)
        updateColors(activity, view, colors)
        return view
    }

    fun updateColors(context: Context, view: AppWidgetHostView, colors: Map<String, Int>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val resources = context.resources
            val overrides = SparseIntArray()
            colors.forEach { (name, color) ->
                val id = resources.getIdentifier(name, "color", "android")
                if (id != 0) overrides.put(id, color)
            }
            if (overrides.size() > 0) view.setColorResources(overrides)
        }
    }

    fun updateSize(appWidgetId: Int, widthDp: Int, heightDp: Int) {
        if (records.none { it.appWidgetId == appWidgetId } || widthDp <= 0 || heightDp <= 0) return
        val size = widthDp to heightDp
        if (sizes[appWidgetId] == size) return
        sizes[appWidgetId] = size
        val options = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(widthDp.toFloat(), heightDp.toFloat())))
            }
        }
        manager.updateAppWidgetOptions(appWidgetId, options)
    }

    fun providerSize(appWidgetId: Int, screen: Screen, geometry: WidgetGridGeometry?): AndroidWidgetCellSize {
        val info = manager.getAppWidgetInfo(appWidgetId) ?: return AndroidWidgetCellSize(1 to 1, 1 to 1, 1 to 1, geometryReady = false, resizeMinimum = 1 to 1)
        return providerSize(info, screen, geometry)
    }

    @SuppressLint("NewApi")
    fun providerSize(info: AppWidgetProviderInfo, screen: Screen, geometry: WidgetGridGeometry?): AndroidWidgetCellSize {
        val supportsTargetCells = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val density = appContext.resources.displayMetrics.density
        fun px(dp: Int) = kotlin.math.ceil(dp.coerceAtLeast(0) * density).toInt()
        return providerCellSize(
            geometry = geometry,
            screen = screen,
            turned = geometry?.turned ?: false,
            minWidthPx = px(info.minWidth),
            minHeightPx = px(info.minHeight),
            minResizeWidthPx = px(info.minResizeWidth),
            minResizeHeightPx = px(info.minResizeHeight),
            targetCellWidth = if (supportsTargetCells) info.targetCellWidth.takeIf { it > 0 } else null,
            targetCellHeight = if (supportsTargetCells) info.targetCellHeight.takeIf { it > 0 } else null,
            maxResizeWidthPx = if (supportsTargetCells) px(info.maxResizeWidth) else 0,
            maxResizeHeightPx = if (supportsTargetCells) px(info.maxResizeHeight) else 0,
            resizeMode = info.resizeMode,
        )
    }

    fun remove(appWidgetId: Int) {
        pendingIds.remove(appWidgetId)
        records.removeAll { it.appWidgetId == appWidgetId }
        sizes.remove(appWidgetId)
        host.deleteAppWidgetId(appWidgetId)
    }

    fun startListening() = host.startListening()
    fun stopListening() = host.stopListening()
    fun clearViews(activity: android.app.Activity) {
        if (viewOwner !== activity) return
        host.clearHostedViews()
        viewOwner = null
    }

    fun canonicalLayoutWritten() {
        val legacyIds = legacy.getString(KEY_IDS, null)?.split(',')?.mapNotNull(String::toIntOrNull)?.toSet().orEmpty()
        val hostIds = host.appWidgetIds.toSet()
        val recordedIds = records.map { it.appWidgetId }.toSet()
        if (legacyWidgetIdsWithoutRecords(legacyIds, hostIds, recordedIds).isNotEmpty()) return
        legacy.edit().clear().apply()
    }

    private fun importLegacy() {
        val ids = legacy.getString(KEY_IDS, null)?.split(',')?.mapNotNull(String::toIntOrNull).orEmpty()
        val live = host.appWidgetIds.toSet()
        for (id in ids) {
            if (id !in live) continue
            val oldProvider = legacy.getString("$KEY_PROVIDER_PREFIX$id", null)?.let(ComponentName::unflattenFromString)
            val provider = manager.getAppWidgetInfo(id)?.provider ?: oldProvider ?: continue
            records.add(AndroidWidgetRecord(id, provider, legacy.getBoolean("$KEY_HOME_PREFIX$id", true)))
        }
    }

    companion object {
        private const val DEFAULT_HOST_ID = 0x4f4d
        private const val PREFERENCES = "android_app_widgets"
        private const val KEY_IDS = "ids"
        private const val KEY_PROVIDER_PREFIX = "provider_"
        private const val KEY_HOME_PREFIX = "home_"
    }
}
