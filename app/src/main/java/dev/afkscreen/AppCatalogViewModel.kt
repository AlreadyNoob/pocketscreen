package dev.afkscreen

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject

data class LauncherApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

fun applicationAppCatalog(context: Context): AppCatalogViewModel {
    val application = context.applicationContext as AFKScreenApplication
    val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(application)
    return ViewModelProvider(application, factory)[AppCatalogViewModel::class.java]
}

class AppCatalogViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences(CACHE_FILE, Context.MODE_PRIVATE)
    private val mutableApps = MutableStateFlow<List<LauncherApp>>(emptyList())
    val apps: StateFlow<List<LauncherApp>> = mutableApps.asStateFlow()
    private val mutableInstalledApps = MutableStateFlow<List<InstalledApp>>(emptyList())
    val installedApps: StateFlow<List<InstalledApp>> = mutableInstalledApps.asStateFlow()
    private val mutableRecentPackages = MutableStateFlow(readRecentPackages())
    val recentPackages: StateFlow<List<String>> = mutableRecentPackages.asStateFlow()
    private val iconCache = object : LruCache<String, Bitmap>(ICON_CACHE_BYTES) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int = bitmap.byteCount
    }
    private var refreshJob: Job? = null

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val packageName = intent.data?.schemeSpecificPart ?: return
            when (intent.action) {
                Intent.ACTION_PACKAGE_REMOVED -> {
                    if (!intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) removePackage(packageName)
                }
                Intent.ACTION_PACKAGE_ADDED, Intent.ACTION_PACKAGE_REPLACED -> refreshPackage(packageName)
            }
        }
    }

    init {
        readCache()?.let { mutableApps.value = it }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            application.registerReceiver(packageReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            application.registerReceiver(packageReceiver, filter)
        }
        refresh()
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(Dispatchers.Default) {
            val packageManager = getApplication<Application>().packageManager
            val installed = packageManager.getInstalledApplications(0).mapNotNull { appInfo ->
                if (appInfo.packageName == getApplication<Application>().packageName) return@mapNotNull null
                runCatching {
                    val category = when {
                        appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0 ->
                            InstalledAppCategory.UPDATED_SYSTEM
                        appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 ->
                            InstalledAppCategory.SYSTEM
                        else -> InstalledAppCategory.USER
                    }
                    InstalledApp(
                        packageName = appInfo.packageName,
                        label = packageManager.getApplicationLabel(appInfo).toString(),
                        category = category,
                    )
                }.getOrNull()
            }.sortedWith(compareBy({ it.category.ordinal }, { it.label.lowercase() }))
            mutableInstalledApps.value = installed
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val results = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    query,
                    PackageManager.ResolveInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(query, 0)
            }
            val resolved = results.distinctBy { it.activityInfo?.packageName }
            val loaded = mutableListOf<LauncherApp>()
            resolved.chunked(LABEL_BATCH_SIZE).forEach { batch ->
                val mapped = batch.mapNotNull { info ->
                    val activityInfo = info.activityInfo ?: return@mapNotNull null
                    if (activityInfo.packageName == getApplication<Application>().packageName) {
                        return@mapNotNull null
                    }
                    runCatching {
                        val appInfo = activityInfo.applicationInfo
                        LauncherApp(
                            packageName = activityInfo.packageName,
                            label = activityInfo.loadLabel(packageManager).toString(),
                            isSystem = appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        )
                    }.getOrNull()
                }
                loaded += mapped
                yield()
            }
            mutableApps.value = loaded.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
            writeCache(mutableApps.value)
        }
    }

    fun markRecentlyUsed(packageName: String) {
        val updated = (listOf(packageName) + mutableRecentPackages.value.filterNot { it == packageName })
            .take(RECENT_LIMIT)
        mutableRecentPackages.value = updated
        preferences.edit().putString(RECENT_KEY, JSONArray(updated).toString()).apply()
    }

    suspend fun loadIcon(packageName: String): Bitmap? {
        iconCache.get(packageName)?.let { return it }
        val bitmap = withContext(Dispatchers.Default) {
            runCatching {
                val drawable = getApplication<Application>().packageManager.getApplicationIcon(packageName)
                drawable.toSmallBitmap()
            }.getOrNull()
        } ?: return null
        synchronized(iconCache) { iconCache.put(packageName, bitmap) }
        return bitmap
    }

    suspend fun findApp(packageName: String): LauncherApp? =
        mutableApps.value.firstOrNull { it.packageName == packageName }
            ?: withContext(Dispatchers.Default) {
                runCatching {
                    val manager = getApplication<Application>().packageManager
                    val info = manager.getApplicationInfo(packageName, 0)
                    LauncherApp(
                        packageName,
                        manager.getApplicationLabel(info).toString(),
                        info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    )
                }.getOrNull()
            }

    private fun refreshPackage(packageName: String) {
        viewModelScope.launch(Dispatchers.Default) {
            val packageManager = getApplication<Application>().packageManager
            val installedApp = runCatching {
                if (packageName == getApplication<Application>().packageName) return@runCatching null
                val info = packageManager.getApplicationInfo(packageName, 0)
                val category = when {
                    info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0 ->
                        InstalledAppCategory.UPDATED_SYSTEM
                    info.flags and ApplicationInfo.FLAG_SYSTEM != 0 -> InstalledAppCategory.SYSTEM
                    else -> InstalledAppCategory.USER
                }
                InstalledApp(
                    packageName,
                    packageManager.getApplicationLabel(info).toString(),
                    category,
                )
            }.getOrNull()
            mutableInstalledApps.value = (
                mutableInstalledApps.value.filterNot { it.packageName == packageName } +
                    listOfNotNull(installedApp)
                ).sortedWith(compareBy({ it.category.ordinal }, { it.label.lowercase() }))
            val app = runCatching {
                val info = packageManager.getApplicationInfo(packageName, 0)
                val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                if (launchIntent == null) null else LauncherApp(
                    packageName,
                    packageManager.getApplicationLabel(info).toString(),
                    info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                )
            }.getOrNull()
            updatePackage(packageName, app)
        }
    }

    private fun removePackage(packageName: String) {
        updatePackage(packageName, null)
        mutableInstalledApps.value = mutableInstalledApps.value.filterNot { it.packageName == packageName }
        synchronized(iconCache) { iconCache.remove(packageName)?.recycle() }
        val updatedRecent = mutableRecentPackages.value.filterNot { it == packageName }
        mutableRecentPackages.value = updatedRecent
        preferences.edit().putString(RECENT_KEY, JSONArray(updatedRecent).toString()).apply()
    }

    private fun updatePackage(packageName: String, app: LauncherApp?) {
        val next = (mutableApps.value.filterNot { it.packageName == packageName } + listOfNotNull(app))
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
        mutableApps.value = next
        writeCache(next)
    }

    private fun readCache(): List<LauncherApp>? = runCatching {
        val encoded = preferences.getString(APPS_KEY, null) ?: return null
        val array = JSONArray(encoded)
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            LauncherApp(
                item.getString("package"),
                item.getString("label"),
                item.optBoolean("system"),
            )
        }
    }.getOrNull()

    private fun writeCache(apps: List<LauncherApp>) {
        val encoded = JSONArray().apply {
            apps.forEach { app ->
                put(
                    JSONObject()
                        .put("package", app.packageName)
                        .put("label", app.label)
                        .put("system", app.isSystem),
                )
            }
        }
        preferences.edit().putString(APPS_KEY, encoded.toString()).apply()
    }

    private fun readRecentPackages(): List<String> = runCatching {
        val array = JSONArray(preferences.getString(RECENT_KEY, "[]"))
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    override fun onCleared() {
        getApplication<Application>().unregisterReceiver(packageReceiver)
        super.onCleared()
    }

    companion object {
        private const val CACHE_FILE = "launcher_catalog"
        private const val APPS_KEY = "apps_json"
        private const val RECENT_KEY = "recent_packages"
        private const val LABEL_BATCH_SIZE = 64
        private const val RECENT_LIMIT = 12
        private const val ICON_CACHE_BYTES = 2 * 1024 * 1024
    }
}

private fun Drawable.toSmallBitmap(): Bitmap {
    val bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, ICON_SIZE, ICON_SIZE)
    draw(canvas)
    return bitmap
}

private const val ICON_SIZE = 48
