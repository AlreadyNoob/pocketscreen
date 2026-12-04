package dev.afkscreen

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Uri
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.widget.Toast
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FabPosition
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import dev.afkscreen.AfkAssistChip as AssistChip
import dev.afkscreen.AfkButton as Button
import dev.afkscreen.AfkButton as OutlinedButton
import dev.afkscreen.AfkChip
import dev.afkscreen.AfkChip as FilterChip
import dev.afkscreen.AfkTextField
import dev.afkscreen.AfkTextField as OutlinedTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.animation.core.spring
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime
import java.util.UUID
import java.io.File
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import org.json.JSONObject

internal data class ActiveDisplay(
    val displayId: Int,
    val app: LauncherApp,
    val width: Int,
    val height: Int,
    val density: Int,
    val startedAt: Long = System.currentTimeMillis(),
    val hostedApps: List<HostedApp> = listOf(
        HostedApp(app.packageName, app.label, -1, HostedAppState.RUNNING),
    ),
    val expanded: Boolean = false,
    val displayAlive: Boolean = true,
    val saverEnabled: Boolean = false,
    val guardSaverEnabled: Boolean = false,
    val outputIntervalMs: Int = 1_000,
    val originalWidth: Int? = null,
    val originalHeight: Int? = null,
    val originalDensity: Int? = null,
    val profileId: String? = null,
)

private data class Resolution(val label: String, val width: Int, val height: Int, val density: Int)

private val resolutions = listOf(
    Resolution("720 × 1280 @ 320 dpi", 720, 1280, 320),
    Resolution("1080 × 1920 @ 420 dpi", 1080, 1920, 420),
    Resolution("1280 × 720 @ 320 dpi (landscape)", 1280, 720, 320),
    Resolution("1920 × 1080 @ 420 dpi (landscape)", 1920, 1080, 420),
    Resolution("AFK saver (540 × 960 @ 240 dpi)", 540, 960, 240),
)

class MainActivity : ComponentActivity() {
    private val stopAllRequests = MutableStateFlow(false)
    val stopAllConfirmationRequested = stopAllRequests.asStateFlow()
    private val foregroundAppLaunchRequests = MutableStateFlow(false)
    val launchForegroundAppRequested = foregroundAppLaunchRequests.asStateFlow()
    var appearanceSettings by mutableStateOf(AppearanceSettings())
        private set

    companion object {
        const val ACTION_CONFIRM_STOP_ALL = "dev.afkscreen.action.CONFIRM_STOP_ALL"
        const val ACTION_LAUNCH_FOREGROUND_APP = "dev.afkscreen.action.LAUNCH_FOREGROUND_APP"
    }

    val appCatalog: AppCatalogViewModel by lazy {
        applicationAppCatalog(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appearanceSettings = readAppearanceSettings()
        stopAllRequests.value = intent.action == ACTION_CONFIRM_STOP_ALL
        foregroundAppLaunchRequests.value = intent.action == ACTION_LAUNCH_FOREGROUND_APP
        enableAfkEdgeToEdge(appearanceSettings)
        ShizukuBridge.initialize(applicationContext)
        setContent {
            AFKScreenTheme(appearanceSettings) {
                Dashboard(this)
            }
        }
    }

    fun updateAppearance(settings: AppearanceSettings) {
        appearanceSettings = settings
        getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE).edit()
            .putString("theme_mode", settings.mode.name)
            .putBoolean("pure_black", settings.pureBlack)
            .putBoolean("dynamic_color", settings.dynamicColor)
            .apply()
        enableAfkEdgeToEdge(settings)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_CONFIRM_STOP_ALL) stopAllRequests.value = true
        if (intent.action == ACTION_LAUNCH_FOREGROUND_APP) foregroundAppLaunchRequests.value = true
    }

    fun consumeStopAllConfirmation() {
        stopAllRequests.value = false
    }

    fun consumeForegroundAppLaunchRequest() {
        foregroundAppLaunchRequests.value = false
    }

    fun hasUsageStatsAccess(): Boolean {
        val appOps = getSystemService(AppOpsManager::class.java) ?: return false
        return appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    fun findLastForegroundPackage(): String? {
        val usageStats = getSystemService(UsageStatsManager::class.java) ?: return null
        val end = System.currentTimeMillis()
        val events = usageStats.queryEvents(end - 15 * 60_000L, end)
        val event = UsageEvents.Event()
        var latest: Pair<Long, String>? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            val candidate = event.packageName ?: continue
            if (candidate == packageName ||
                candidate == "com.android.systemui" ||
                candidate == "com.android.launcher" ||
                candidate == "com.miui.home"
            ) {
                continue
            }
            val seen = latest
            if (seen == null || event.timeStamp > seen.first) latest = event.timeStamp to candidate
        }
        return latest?.second?.takeIf(LaunchLinkDomain::validatePackageName)
    }
}

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
private fun Dashboard(activity: MainActivity) {
    val scope = rememberCoroutineScope()
    val lifecycleOwner = activity
    var activityResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    activityResumed = true
                    ShizukuBridge.refreshStatus()
                }
                Lifecycle.Event.ON_PAUSE -> activityResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val shizukuState by ShizukuBridge.state.collectAsState()
    val stopAllConfirmationRequested by activity.stopAllConfirmationRequested.collectAsState()
    val launchForegroundAppRequested by activity.launchForegroundAppRequested.collectAsState()
    val apps by activity.appCatalog.apps.collectAsState()
    val installedApps by activity.appCatalog.installedApps.collectAsState()
    val recentPackages by activity.appCatalog.recentPackages.collectAsState()
    val sessions = remember { mutableStateListOf<ActiveDisplay>() }
    var expandedPreviewDisplayId by remember { mutableStateOf<Int?>(null) }
    val settings = remember {
        activity.getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE)
    }
    var notificationGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    var batteryUnrestricted by remember {
        mutableStateOf(
            activity.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(activity.packageName) == true,
        )
    }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> notificationGranted = granted }
    val batterySettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        batteryUnrestricted = activity.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(activity.packageName) == true
    }

    var selectedTab by remember { mutableStateOf(0) }
    var selectedResolution by remember { mutableStateOf(resolutions[0]) }
    var resolutionMenuOpen by remember { mutableStateOf(false) }
    var customResolutionOpen by remember { mutableStateOf(false) }
    var customWidth by remember { mutableStateOf("1080") }
    var customHeight by remember { mutableStateOf("1920") }
    var customDensity by remember { mutableStateOf("420") }
    var showCustomResolutionErrors by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var debouncedSearch by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }
    var busyPackage by remember { mutableStateOf<String?>(null) }
    var eventLog by remember { mutableStateOf(ServiceEventLog.read(activity)) }
    var backendLog by remember { mutableStateOf("") }
    var crashLog by remember { mutableStateOf(ServiceEventLog.readCrash(activity)) }
    var resourceUsageDisplayId by remember { mutableStateOf<Int?>(null) }
    var resourceUsageJson by remember { mutableStateOf("") }
    var resourceUsageLoading by remember { mutableStateOf(false) }
    var logFilter by remember { mutableStateOf(0) }
    var logCategory by remember { mutableStateOf("all") }
    var logSearch by remember { mutableStateOf("") }
    var showClearLogs by remember { mutableStateOf(false) }
    var currentTime by remember { mutableStateOf(System.currentTimeMillis()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var diagnosticsText by remember { mutableStateOf("Run diagnostics to test Shizuku and display creation.") }
    var diagnosticsLoading by remember { mutableStateOf(false) }
    var diagnosticsProgress by remember { mutableStateOf("") }
    var diagnosticsChecks by remember { mutableStateOf<List<DiagnosticCheck>>(emptyList()) }
    var diagnosticFiles by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedDiagnosticCategory by remember { mutableStateOf(DiagnosticCategory.DEVICE_INFO) }
    var selectedDiagnosticApp by remember { mutableStateOf<LauncherApp?>(null) }
    var diagnosticsAppPickerOpen by remember { mutableStateOf(false) }
    var diagnosticsAppSearch by remember { mutableStateOf("") }
    var performanceMetrics by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    val saverOperationVersions = remember { mutableMapOf<Int, Int>() }
    val saverTransitionLocks = remember { mutableMapOf<Int, Mutex>() }
    val stoppingDisplayIds = remember { mutableStateMapOf<Int, Boolean>() }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showBatteryGuide by remember { mutableStateOf(false) }
    var showNewSessionSheet by remember { mutableStateOf(false) }
    var newSessionSearch by remember { mutableStateOf("") }
    var showMainMenu by remember { mutableStateOf(false) }
    var showLogSearch by remember { mutableStateOf(false) }
    var themeMode by remember { mutableStateOf(activity.appearanceSettings.mode) }
    var pendingStopSession by remember { mutableStateOf<ActiveDisplay?>(null) }
    var pendingRestartSession by remember { mutableStateOf<ActiveDisplay?>(null) }
    var pendingLaunchLinkApp by remember { mutableStateOf<LauncherApp?>(null) }
    var launchLinkText by remember { mutableStateOf("") }
    var launchLinkStatus by remember { mutableStateOf("") }
    var pendingCloseApp by remember { mutableStateOf<Pair<ActiveDisplay, HostedApp>?>(null) }
    var pendingForceStopApp by remember { mutableStateOf<Pair<ActiveDisplay, HostedApp>?>(null) }
    var pendingAddAppSession by remember { mutableStateOf<ActiveDisplay?>(null) }
    var stopWhenEmpty by remember {
        mutableStateOf(settings.getBoolean("stop_session_when_empty", false))
    }
    var confirmStopAll by remember { mutableStateOf(false) }
    var watchdogInterval by remember {
        mutableStateOf(settings.getInt("watchdog_interval_seconds", 15))
    }
    var saverOutputIntervalMs by remember {
        mutableStateOf(SaverDomain.normalizedInterval(settings.getInt("saver_output_interval_ms", 1_000)))
    }
    var reduceResolutionInSaver by remember {
        mutableStateOf(settings.getBoolean("reduce_resolution_in_saver", true))
    }
    var saverResolutionScale by remember {
        mutableStateOf(settings.getInt("saver_resolution_scale_percent", 0))
    }
    var slowBackgroundChecksInSaver by remember {
        mutableStateOf(settings.getBoolean("slow_background_checks_in_saver", true))
    }
    var autoSaverAfterMinutes by remember {
        mutableStateOf(settings.getInt("auto_saver_after_viewer_closed_minutes", 0))
    }
    var returnToNormalInViewer by remember {
        mutableStateOf(settings.getBoolean("return_to_normal_in_viewer", true))
    }
    var forceStopAppsInSaver by remember {
        mutableStateOf(settings.getBoolean("force_stop_apps_in_saver", false))
    }
    var forceStopBackgroundAppsInSaver by remember {
        mutableStateOf(settings.getBoolean("force_stop_background_apps_in_saver", false))
    }
    var saverForceStopMode by remember {
        mutableStateOf(
            if (settings.getString("saver_force_stop_mode", "blacklist") == "whitelist") {
                SaverAppSelectionMode.WHITELIST
            } else {
                SaverAppSelectionMode.BLACKLIST
            },
        )
    }
    var saverForceStopPackages by remember {
        mutableStateOf(settings.getStringSet("saver_force_stop_packages", emptySet()).orEmpty().toSet())
    }
    var showSaverAppPicker by remember { mutableStateOf(false) }
    var saverForceStopDraft by remember { mutableStateOf<Set<String>>(emptySet()) }
    var saverAppPickerSearch by remember { mutableStateOf("") }
    var saverAppPickerCategory by remember { mutableStateOf("All") }
    var pendingSaverResizeConfirmation by remember { mutableStateOf<ActiveDisplay?>(null) }
    var dontAskResizeConfirmationAgain by remember { mutableStateOf(false) }
    var autoApproveRestart by remember {
        mutableStateOf(settings.getBoolean("auto_approve_restart", false))
    }
    var useLaunchLinkForFirstLaunch by remember {
        mutableStateOf(settings.getBoolean("use_launch_link_for_first_launch", true))
    }
    var viewerFrameRate by remember {
        mutableStateOf(settings.getInt("viewer_frame_rate", 60))
    }
    var pocketHideFromRecents by remember {
        mutableStateOf(settings.getBoolean("pocket_hide_from_recents", true))
    }
    var pocketBackGesture by remember {
        mutableStateOf(settings.getBoolean("pocket_back_gesture", true))
    }
    var pocketSuppressKeyboard by remember {
        mutableStateOf(settings.getBoolean("pocket_suppress_keyboard", false))
    }
    var pocketShowStats by remember {
        mutableStateOf(settings.getBoolean("pocket_show_stats", true))
    }
    var pocketFreezeWhenOff by remember {
        mutableStateOf(settings.getBoolean("pocket_freeze_when_off", false))
    }
    var pocketRefreshHz by remember {
        mutableStateOf(settings.getInt("pocket_refresh_hz", 0))
    }
    var keepScreenOn by remember {
        mutableStateOf(settings.getBoolean("keep_screen_on", false))
    }
    var autostartDone by remember {
        mutableStateOf(settings.getBoolean("xiaomi_autostart_confirmed", false))
    }
    var inputBlocked by remember {
        mutableStateOf(settings.getBoolean("input_injection_blocked", false))
    }
    var confirmBeforeStop by remember {
        mutableStateOf(settings.getBoolean("confirm_before_stop", true))
    }
    val gameAfkAlertSettings = remember {
        mutableStateMapOf<AfkAlertType, Boolean>().apply {
            AfkAlertType.entries.forEach { type ->
                this[type] = settings.getBoolean("game_afk_alert_${type.name.lowercase()}", true)
            }
        }
    }
    var reliabilityBoostEnabled by remember {
        mutableStateOf(settings.getBoolean("game_afk_reliability_boost", true))
    }
    var gameAfkGuardsEnabled by remember {
        mutableStateOf(settings.getBoolean("game_afk_guards_enabled", true))
    }
    var gameAfkSaverBattery by remember {
        mutableStateOf(settings.getInt("game_afk_saver_battery", 25).takeIf { it in setOf(15, 20, 25, 30, 40) } ?: 25)
    }
    var gameAfkStopBattery by remember {
        mutableStateOf(settings.getInt("game_afk_stop_battery", 10).takeIf { it in setOf(5, 10, 15) } ?: 10)
    }
    var gameAfkStopLowBattery by remember {
        mutableStateOf(settings.getBoolean("game_afk_stop_low_battery", true))
    }
    var gameAfkStopSevereThermal by remember {
        mutableStateOf(settings.getBoolean("game_afk_stop_severe_thermal", false))
    }
    var gameAfkOfflineRelaunchMinutes by remember {
        mutableStateOf(
            settings.getInt("game_afk_offline_relaunch_minutes", 0)
                .takeIf { it in setOf(0, 5, 10, 30, 60) } ?: 0,
        )
    }
    var gameAfkFrozenMinutes by remember {
        mutableStateOf(settings.getInt("game_afk_frozen_check_minutes", 0))
    }
    var gameAfkSnapshotMinutes by remember {
        mutableStateOf(settings.getInt("game_afk_snapshot_interval_minutes", 0))
    }
    var gameAfkAutoStopHours by remember {
        mutableStateOf(settings.getInt("game_afk_auto_stop_hours", 0))
    }
    val gameProfiles = remember { mutableStateListOf<GameProfile>() }
    var editingProfile by remember { mutableStateOf<GameProfile?>(null) }
    var profileNameDraft by remember { mutableStateOf("") }
    var profileStartDraft by remember { mutableStateOf("") }
    var profileStopDraft by remember { mutableStateOf("") }
    var profileRestartDraft by remember { mutableStateOf("") }
    var profileMaintenanceStartDraft by remember { mutableStateOf("") }
    var profileMaintenanceEndDraft by remember { mutableStateOf("") }
    var profileDaysDraft by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var profileAutoStopHoursDraft by remember { mutableStateOf(0) }
    var resourceSaverDraft by remember { mutableStateOf(ResourceSaverSettings()) }
    var resourceStatusRefresh by remember { mutableStateOf(0) }

    val versionText = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val homeListState = rememberLazyListState()
    val appsListState = rememberLazyListState()
    val logsListState = rememberLazyListState()
    val listState = when (selectedTab) {
        1 -> appsListState
        2 -> logsListState
        else -> homeListState
    }
    val jumpToLatestVisible by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            layout.totalItemsCount > 0 &&
                (layout.visibleItemsInfo.lastOrNull()?.index ?: 0) < layout.totalItemsCount - 1
        }
    }
    var filteredApps by remember { mutableStateOf(emptyList<LauncherApp>()) }
    LaunchedEffect(apps, debouncedSearch, showSystemApps) {
        filteredApps = withContext(Dispatchers.Default) {
            apps.asSequence()
                .filter { showSystemApps || !it.isSystem }
                .filter {
                    debouncedSearch.isBlank() ||
                        it.label.contains(debouncedSearch, ignoreCase = true) ||
                        it.packageName.contains(debouncedSearch, ignoreCase = true)
                }
                .toList()
        }
    }
    val recentApps = remember(filteredApps, recentPackages) {
        recentPackages.mapNotNull { packageName ->
            filteredApps.firstOrNull { it.packageName == packageName }
        }
    }
    val recentPackageSet = remember(recentApps) { recentApps.mapTo(mutableSetOf()) { it.packageName } }
    val otherApps = remember(filteredApps, recentPackageSet) {
        filteredApps.filterNot { it.packageName in recentPackageSet }
    }
    val visibleLogGroups by produceState(
        emptyList<LogGroup>(),
        eventLog,
        backendLog,
        crashLog,
        logCategory,
        logFilter,
        logSearch,
    ) {
        val entries = withContext(Dispatchers.Default) {
            parseLogTimeline(eventLog, backendLog, crashLog)
                .filter { entry ->
                    when (logCategory) {
                        "backend" -> entry.source == "Backend"
                        "errors" -> entry.level != LogLevel.INFO
                        else -> true
                    }
                }
                .filter {
                    logFilter == 0 || it.source != "Session" ||
                        it.message.contains("display $logFilter", ignoreCase = true) ||
                        it.message.contains("displayId=$logFilter", ignoreCase = true)
                }
                .filter { logSearch.isBlank() || it.message.contains(logSearch, ignoreCase = true) }
        }
        value = withContext(Dispatchers.Default) { groupConsecutiveLogEntries(entries) }
    }

    LaunchedEffect(searchText) {
        delay(250)
        debouncedSearch = searchText.trim()
    }

    LaunchedEffect(Unit) {
        SessionAutoStopScheduler.scheduleSavedProfiles(activity)
    }

    LaunchedEffect(activityResumed) {
        if (activityResumed) {
            gameProfiles.clear()
            gameProfiles.addAll(SessionStore.readProfiles(activity))
        }
    }

    LaunchedEffect(stopAllConfirmationRequested) {
        if (stopAllConfirmationRequested) {
            confirmStopAll = true
            activity.consumeStopAllConfirmation()
        }
    }

    LaunchedEffect(shizukuState) {
        if (shizukuState == ShizukuBridge.State.Ready && sessions.isEmpty()) {
            runCatching {
                val saved = SessionStore.read(activity)
                val activeIds = ShizukuBridge.activeDisplayIds().getOrThrow().toSet()
                val activePackages = saved
                    .filter { it.displayId in activeIds }
                    .flatMap { session -> session.apps.filterNot { it.ownedByUser }.map { it.packageName } }
                    .toSet()
                GameAfkPackageStateStore.restoreOrphanedPackages(activity, activePackages)
                saved.filter { it.displayId in activeIds }.forEach { record ->
                    val app = activity.appCatalog.findApp(record.packageName)
                        ?: LauncherApp(record.packageName, record.packageName, false)
                    sessions.add(
                        ActiveDisplay(
                            record.displayId,
                            app,
                            record.width,
                            record.height,
                            record.density,
                            startedAt = record.startedAt,
                            saverEnabled = record.saverEnabled,
                            guardSaverEnabled = settings.getBoolean(
                                guardSaverPreferenceKey(record.displayId),
                                false,
                            ),
                            outputIntervalMs = record.outputIntervalMs,
                            originalWidth = record.originalWidth,
                            originalHeight = record.originalHeight,
                            originalDensity = record.originalDensity,
                            profileId = record.profileId,
                            hostedApps = record.apps.map { savedApp ->
                                HostedApp(
                                    packageName = savedApp.packageName,
                                    label = savedApp.label,
                                    taskId = savedApp.taskId,
                                    state = if (
                                        savedApp.ownedByUser || savedApp.restartPolicy == RestartPolicy.NEVER
                                    ) {
                                        HostedAppState.STOPPED
                                    } else {
                                        HostedAppState.RUNNING
                                    },
                                    ownedByUser = savedApp.ownedByUser,
                                    launchUri = savedApp.launchUri,
                                    restartPolicy = savedApp.restartPolicy,
                                    profileId = savedApp.profileId,
                                    restartCount = savedApp.restartCount,
                                    lastRestartAt = savedApp.lastRestartAt,
                                    missingSinceAt = savedApp.missingSinceAt,
                                    restartGaveUp = savedApp.restartGaveUp,
                                    muted = savedApp.muted,
                                )
                            },
                        ),
                    )
                    activity.startForegroundService(
                        Intent(activity, DisplayKeepAliveService::class.java)
                            .setAction(DisplayKeepAliveService.ACTION_ADD_SESSION)
                            .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, record.displayId)
                            .putExtra(
                                DisplayKeepAliveService.EXTRA_APP_COUNT,
                                record.apps.count { !it.ownedByUser },
                            )
                            .putExtra(DisplayKeepAliveService.EXTRA_SAVER_ENABLED, record.saverEnabled),
                    )
                    ShizukuBridge.setSaverOutputPacing(
                            record.displayId,
                            record.saverEnabled,
                            record.outputIntervalMs,
                    ).onFailure {
                            ServiceEventLog.append(
                                activity,
                                "Could not restore Saver output pacing for display ${record.displayId}: ${it.message}",
                            )
                    }
                }
            }.onFailure {
                errorMessage = "Could not restore saved sessions: ${it.message}"
            }
        }
    }

    val saverSessionCount = sessions.count { it.saverEnabled || it.guardSaverEnabled }
    LaunchedEffect(sessions.size, saverSessionCount, selectedTab, shizukuState, slowBackgroundChecksInSaver) {
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (sessions.isNotEmpty()) {
                if (selectedTab == 0) {
                    sessions.toList().forEach { session ->
                        val guardSaverEnabled = settings.getBoolean(
                            guardSaverPreferenceKey(session.displayId),
                            false,
                        )
                        if (session.guardSaverEnabled != guardSaverEnabled) {
                            val index = sessions.indexOfFirst { it.displayId == session.displayId }
                            if (index >= 0) {
                                sessions[index] = sessions[index].copy(guardSaverEnabled = guardSaverEnabled)
                            }
                        }
                    }
                }
                if (selectedTab == 0 && shizukuState == ShizukuBridge.State.Ready) {
                    for (session in sessions.toList()) {
                    val aliveResult = ShizukuBridge.isDisplayAlive(session.displayId)
                    if (aliveResult.isFailure) {
                        ServiceEventLog.append(
                            activity,
                            "Display health check failed for ${session.displayId}: " +
                                "${aliveResult.exceptionOrNull()?.message}",
                        )
                        continue
                    }
                    val alive = aliveResult.getOrThrow()
                    val activeSession = sessions.firstOrNull { it.displayId == session.displayId } ?: continue
                    if (activeSession.displayAlive != alive) {
                        val displayIndex = sessions.indexOfFirst { it.displayId == session.displayId }
                        if (displayIndex >= 0) sessions[displayIndex] = activeSession.copy(displayAlive = alive)
                        if (!alive) {
                            val stillSaved = SessionStore.read(activity)
                                .any { it.displayId == session.displayId }
                            if (stillSaved) {
                                ServiceEventLog.append(
                                    activity,
                                    "Display ${session.displayId} was destroyed; session needs recovery.",
                                )
                            } else {
                                sessions.removeAll { it.displayId == session.displayId }
                                activity.startService(
                                    Intent(activity, DisplayKeepAliveService::class.java)
                                        .setAction(DisplayKeepAliveService.ACTION_STOP_SESSION)
                                        .putExtra(
                                            DisplayKeepAliveService.EXTRA_DISPLAY_ID,
                                            session.displayId,
                                        ),
                                )
                            }
                        }
                    }
                    if (!alive) continue
                    ShizukuBridge.getRunningTasks(session.displayId).onSuccess { tasks ->
                        val existing = sessions.firstOrNull { it.displayId == session.displayId } ?: return@onSuccess
                        val unusedApps = existing.hostedApps.toMutableList()
                        val updated = tasks.map { task ->
                            val exactMatch = unusedApps.indexOfFirst {
                                it.packageName == task.packageName && it.taskId == task.taskId
                            }
                            val packageMatch = if (exactMatch < 0) {
                                unusedApps.indexOfFirst { it.packageName == task.packageName }
                            } else {
                                exactMatch
                            }
                            val prior = if (packageMatch >= 0) unusedApps.removeAt(packageMatch) else null
                            val app = activity.appCatalog.findApp(task.packageName)
                            if (prior != null) {
                                prior.copy(
                                    label = app?.label ?: prior.label,
                                    taskId = task.taskId,
                                    state = HostedAppState.RUNNING,
                                    ownedByUser = prior.ownedByUser && prior.taskId == task.taskId,
                                )
                            } else {
                                HostedApp(
                                    task.packageName,
                                    app?.label ?: task.packageName,
                                    task.taskId,
                                    HostedAppState.RUNNING,
                                )
                            }
                        }
                        val missing = unusedApps.map { it.copy(taskId = -1, state = HostedAppState.STOPPED) }
                        val index = sessions.indexOfFirst { it.displayId == session.displayId }
                        if (index >= 0) sessions[index] = existing.copy(hostedApps = updated + missing)
                    }.onFailure { error ->
                        ServiceEventLog.append(
                            activity,
                            "Task refresh failed for display ${session.displayId}: ${error.message}",
                        )
                    }
                    }
                }
                if (selectedTab == 2) {
                    eventLog = ServiceEventLog.read(activity)
                    crashLog = ServiceEventLog.readCrash(activity)
                }
                inputBlocked = settings.getBoolean("input_injection_blocked", false)
                currentTime = System.currentTimeMillis()
                delay(
                    if (selectedTab == 0 && slowBackgroundChecksInSaver &&
                        sessions.any { it.saverEnabled || it.guardSaverEnabled }
                    ) {
                        60_000
                    } else if (selectedTab == 0) {
                        5_000
                    } else {
                        2_000
                    },
                )
            }
        }
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == 2) {
            eventLog = ServiceEventLog.read(activity)
            ShizukuBridge.getDiagnosticsLog().onSuccess { backendLog = it }
        }
    }

    val performanceDisplayIds = sessions.map { it.displayId }.sorted()
    LaunchedEffect(showDiagnostics, activityResumed, performanceDisplayIds) {
        if (showDiagnostics && activityResumed) {
            activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val latest = mutableMapOf<Int, String>()
                    performanceDisplayIds.forEach { id ->
                        latest[id] = ShizukuBridge.getPerformanceMetrics(id)
                            .getOrElse { "Metrics unavailable: ${it.message}" }
                    }
                    performanceMetrics = latest
                    delay(5_000)
                }
            }
        }
    }

    LaunchedEffect(resourceUsageDisplayId, shizukuState) {
        val displayId = resourceUsageDisplayId ?: return@LaunchedEffect
        if (shizukuState != ShizukuBridge.State.Ready) {
            resourceUsageJson = ""
            return@LaunchedEffect
        }
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (resourceUsageDisplayId == displayId) {
                resourceUsageLoading = true
                ShizukuBridge.getResourceUsage(displayId)
                    .onSuccess { resourceUsageJson = it }
                    .onFailure {
                        resourceUsageJson = ""
                        errorMessage = "Could not read resources for display $displayId: ${it.message}"
                    }
                resourceUsageLoading = false
                delay(10_000)
            }
        }
    }

    fun persistSession(displayId: Int) {
        val session = sessions.firstOrNull { it.displayId == displayId } ?: return
        scope.launch {
            SessionStore.save(
                activity,
                SavedSession(
                    displayId = session.displayId,
                    apps = session.hostedApps.map { app ->
                        SavedHostedApp(
                            packageName = app.packageName,
                            label = app.label,
                            taskId = app.taskId,
                            ownedByUser = app.ownedByUser,
                            launchUri = app.launchUri,
                            restartPolicy = app.restartPolicy,
                            profileId = app.profileId,
                            restartCount = app.restartCount,
                            lastRestartAt = app.lastRestartAt,
                            missingSinceAt = app.missingSinceAt,
                            restartGaveUp = app.restartGaveUp,
                            muted = app.muted,
                        )
                    },
                    width = session.width,
                    height = session.height,
                    density = session.density,
                    startedAt = session.startedAt,
                    profileId = session.profileId,
                    saverEnabled = session.saverEnabled,
                    outputIntervalMs = session.outputIntervalMs,
                    originalWidth = session.originalWidth,
                    originalHeight = session.originalHeight,
                    originalDensity = session.originalDensity,
                ),
            )
        }
        activity.startService(
            Intent(activity, DisplayKeepAliveService::class.java)
                .setAction(DisplayKeepAliveService.ACTION_UPDATE_SESSION)
                .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, session.displayId)
                .putExtra(
                    DisplayKeepAliveService.EXTRA_APP_COUNT,
                    session.hostedApps.count { it.state == HostedAppState.RUNNING },
                )
                .putExtra(DisplayKeepAliveService.EXTRA_SAVER_ENABLED, session.saverEnabled),
        )
    }

    suspend fun syncDisplayResolution(
        session: ActiveDisplay,
        saverEnabled: Boolean,
    ): ActiveDisplay? {
        val size = ShizukuBridge.getDisplaySize(session.displayId).getOrElse {
            errorMessage = "Could not verify display ${session.displayId} resolution: ${it.message}"
            return null
        }
        if (size.size < 3) {
            errorMessage = "Android did not report the resolution for display ${session.displayId}."
            return null
        }
        val normal = DisplayResolution(
            session.originalWidth ?: session.width,
            session.originalHeight ?: session.height,
            session.originalDensity ?: session.density,
        )
        val changed = saverEnabled &&
            (size[0] != normal.width || size[1] != normal.height || size[2] != normal.densityDpi)
        val updated = session.copy(
            width = size[0],
            height = size[1],
            density = size[2],
            originalWidth = normal.width.takeIf { changed },
            originalHeight = normal.height.takeIf { changed },
            originalDensity = normal.densityDpi.takeIf { changed },
        )
        val index = sessions.indexOfFirst { it.displayId == session.displayId }
        if (index >= 0) {
            sessions[index] = updated
            persistSession(session.displayId)
        }
        return updated
    }

    fun saveSessionAsProfile(session: ActiveDisplay) {
        val hostedApp = session.hostedApps.firstOrNull()
        if (hostedApp == null) {
            errorMessage = "This session has no hosted app to save as a profile."
            return
        }
        val profile = GameProfile(
            id = UUID.randomUUID().toString(),
            name = hostedApp.label,
            packageName = hostedApp.packageName,
            launchUri = hostedApp.launchUri,
            width = session.width,
            height = session.height,
            densityDpi = session.density,
            saver = GameSaverSettings(
                enabled = session.saverEnabled,
                outputIntervalMs = session.outputIntervalMs,
            ),
            restartPolicy = hostedApp.restartPolicy,
            muteAudio = hostedApp.muted,
            reliabilityBoost = reliabilityBoostEnabled,
            guards = GameGuardSettings(
                saverBatteryPercent = gameAfkSaverBattery,
                stopBatteryPercent = gameAfkStopBattery,
                stopAtLowBattery = gameAfkStopLowBattery,
                stopAtSevereThermal = gameAfkStopSevereThermal,
                relaunchAfterOfflineMinutes = gameAfkOfflineRelaunchMinutes,
            ),
        )
        scope.launch {
            try {
                SessionStore.saveProfile(activity, profile)
                gameProfiles.add(profile)
                val sessionIndex = sessions.indexOfFirst { it.displayId == session.displayId }
                if (sessionIndex >= 0) {
                    val current = sessions[sessionIndex]
                    val updatedApps = current.hostedApps.mapIndexed { index, app ->
                        if (index == 0) app.copy(profileId = profile.id) else app
                    }
                    sessions[sessionIndex] = current.copy(
                        hostedApps = updatedApps,
                        profileId = profile.id,
                    )
                    persistSession(session.displayId)
                }
                errorMessage = "Saved ${profile.name} as a Game AFK profile."
            } catch (error: Exception) {
                errorMessage = "Could not save Game AFK profile: ${error.message}"
            }
        }
    }

    fun editProfileSchedule(profile: GameProfile) {
        editingProfile = profile
        profileNameDraft = profile.name
        profileStartDraft = profile.schedule.startTime.orEmpty()
        profileStopDraft = profile.schedule.stopTime.orEmpty()
        profileRestartDraft = profile.schedule.dailyRestartTime.orEmpty()
        profileMaintenanceStartDraft = profile.schedule.maintenanceStartTime.orEmpty()
        profileMaintenanceEndDraft = profile.schedule.maintenanceEndTime.orEmpty()
        profileDaysDraft = profile.schedule.daysOfWeek
        profileAutoStopHoursDraft = profile.schedule.autoStopAfterHours
        resourceSaverDraft = ResourceSaverDomain.normalized(profile.resourceSaver)
    }

    fun updateHostedApp(displayId: Int, target: HostedApp, transform: (HostedApp) -> HostedApp) {
        val index = sessions.indexOfFirst { it.displayId == displayId }
        if (index < 0) return
        val session = sessions[index]
        sessions[index] = session.copy(
            hostedApps = session.hostedApps.map { app ->
                if (app.packageName == target.packageName &&
                    (target.taskId < 0 || app.taskId == target.taskId)
                ) transform(app) else app
            },
        )
        persistSession(displayId)
    }

    fun launchAppOnSession(session: ActiveDisplay, app: LauncherApp) {
        scope.launch {
            DisplayKeepAliveService.pauseAutomaticRestart(activity, session.displayId, app.packageName)
            val launchUri = SessionStore.readAppLaunchLink(activity, app.packageName)
            ShizukuBridge.launchPackageOnDisplay(session.displayId, app.packageName, launchUri)
                .onSuccess {
                    val index = sessions.indexOfFirst { it.displayId == session.displayId }
                    if (index >= 0) {
                        val existing = sessions[index]
                        val hosted = existing.hostedApps.toMutableList()
                        val restartIndex = hosted.indexOfLast {
                            it.packageName == app.packageName &&
                                it.state in setOf(HostedAppState.RESTARTING, HostedAppState.STOPPED)
                        }
                        if (restartIndex >= 0) {
                            hosted[restartIndex] = hosted[restartIndex].copy(
                                taskId = -1,
                                state = HostedAppState.RESTARTING,
                                ownedByUser = false,
                                restartCount = 0,
                                lastRestartAt = null,
                                launchUri = launchUri,
                                missingSinceAt = null,
                                restartGaveUp = false,
                            )
                        } else {
                            hosted += HostedApp(
                                app.packageName,
                                app.label,
                                -1,
                                HostedAppState.RESTARTING,
                                launchUri = launchUri,
                            )
                        }
                        sessions[index] = existing.copy(hostedApps = hosted)
                        persistSession(session.displayId)
                    }
                    activity.appCatalog.markRecentlyUsed(app.packageName)
                    ServiceEventLog.append(
                        activity,
                        "Restart reason=user requested; launched ${app.packageName} on display ${session.displayId}.",
                    )
                }
                .onFailure { errorMessage = "Could not launch ${app.label}: ${it.message}" }
        }
    }

    fun startApp(app: LauncherApp, onComplete: (Result<ActiveDisplay>) -> Unit = {}) {
        if (busyPackage != null) {
            onComplete(Result.failure(IllegalStateException("Another app is already starting.")))
            return
        }
        busyPackage = app.packageName
        scope.launch {
            var startedSession: ActiveDisplay? = null
            var startFailure: Throwable? = null
            try {
                val spec = selectedResolution
                val launchUri = SessionStore.readAppLaunchLink(activity, app.packageName)
                val firstLaunchUri = launchUri.takeIf { useLaunchLinkForFirstLaunch }
                val result = ShizukuBridge.startDisplay(
                    spec.width,
                    spec.height,
                    spec.density,
                    if (firstLaunchUri == null) app.packageName else "",
                )
                if (result.isFailure) {
                    startFailure = result.exceptionOrNull()
                        ?: IllegalStateException("Virtual display launch failed.")
                    errorMessage = startFailure?.message ?: "Virtual display launch failed."
                    return@launch
                }

                val id = result.getOrThrow()
                if (firstLaunchUri != null) {
                    val launchResult =
                        ShizukuBridge.launchPackageOnDisplay(id, app.packageName, firstLaunchUri)
                    val launchError = launchResult.exceptionOrNull()
                    if (launchError != null) {
                        val stopError = ShizukuBridge.stopDisplay(id).exceptionOrNull()
                        if (stopError != null) {
                            val failedSession = ActiveDisplay(
                                id,
                                app,
                                spec.width,
                                spec.height,
                                spec.density,
                                hostedApps = listOf(
                                    HostedApp(
                                        app.packageName,
                                        app.label,
                                        -1,
                                        HostedAppState.STOPPED,
                                        launchUri = launchUri,
                                        restartPolicy = RestartPolicy.NEVER,
                                    ),
                                ),
                            )
                            sessions.add(failedSession)
                            SessionStore.save(
                                activity,
                                SavedSession(
                                    displayId = id,
                                    apps = listOf(
                                        SavedHostedApp(
                                            app.packageName,
                                            app.label,
                                            launchUri = launchUri,
                                            restartPolicy = RestartPolicy.NEVER,
                                        ),
                                    ),
                                    width = spec.width,
                                    height = spec.height,
                                    density = spec.density,
                                    startedAt = failedSession.startedAt,
                                ),
                            )
                            activity.startForegroundService(
                                Intent(activity, DisplayKeepAliveService::class.java)
                                    .setAction(DisplayKeepAliveService.ACTION_ADD_SESSION)
                                    .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, id)
                                    .putExtra(DisplayKeepAliveService.EXTRA_APP_COUNT, 0)
                                    .putExtra(DisplayKeepAliveService.EXTRA_SAVER_ENABLED, false),
                            )
                            ServiceEventLog.append(
                                activity,
                                "Could not roll back display $id after launch failure; the session remains tracked: ${stopError.message}",
                            )
                            errorMessage =
                                "Could not launch ${app.label}; display $id remains active and tracked because cleanup failed."
                        } else {
                            errorMessage = "Could not launch ${app.label}: ${launchError.message}"
                        }
                        startFailure = launchError
                        return@launch
                    }
                }
                activity.appCatalog.markRecentlyUsed(app.packageName)
                val newSession = ActiveDisplay(
                    id,
                    app,
                    spec.width,
                    spec.height,
                    spec.density,
                    hostedApps = listOf(HostedApp(
                        app.packageName,
                        app.label,
                        -1,
                        HostedAppState.RUNNING,
                        launchUri = launchUri,
                    )),
                )
                sessions.add(newSession)
                SessionStore.save(
                    activity,
                    SavedSession(
                        id,
                        listOf(SavedHostedApp(app.packageName, app.label, launchUri = launchUri)),
                        spec.width,
                        spec.height,
                        spec.density,
                        startedAt = newSession.startedAt,
                    ),
                )
                startedSession = newSession
                ServiceEventLog.append(activity, "Started ${app.label} on virtual display $id.")
                activity.startForegroundService(
                    Intent(activity, DisplayKeepAliveService::class.java)
                        .setAction(DisplayKeepAliveService.ACTION_ADD_SESSION)
                        .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, id)
                        .putExtra(DisplayKeepAliveService.EXTRA_APP_COUNT, 1)
                        .putExtra(DisplayKeepAliveService.EXTRA_SAVER_ENABLED, false),
                )
                if (Build.VERSION.SDK_INT >= 33 &&
                    activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }

            } catch (error: Exception) {
                startFailure = error
                errorMessage = "Could not start ${app.label}: ${error.message}"
            } finally {
                busyPackage = null
                onComplete(
                    startedSession?.let { Result.success(it) }
                        ?: Result.failure(startFailure ?: IllegalStateException("App launch did not complete.")),
                )
            }
        }
    }

    fun resultCheck(label: String, result: Result<*>, success: (Any?) -> String): DiagnosticCheck =
        result.fold(
            onSuccess = { DiagnosticCheck(label, DiagnosticStatus.PASS, success(it)) },
            onFailure = { DiagnosticCheck(label, DiagnosticStatus.FAIL, it.message ?: it.javaClass.simpleName) },
        )

    suspend fun collectDiagnosticChecks(
        category: DiagnosticCategory,
        app: LauncherApp?,
        launchedSession: ActiveDisplay? = null,
    ): List<DiagnosticCheck> = when (category) {
        DiagnosticCategory.DEVICE_INFO -> {
            val displayMetrics = activity.resources.displayMetrics
            val memory = ActivityManager.MemoryInfo().also {
                activity.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it)
            }
            val stat = StatFs(activity.filesDir.absolutePath)
            val battery = activity.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val batteryLevel = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val batteryScale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val batteryPercent = if (batteryLevel >= 0 && batteryScale > 0) {
                "${batteryLevel * 100 / batteryScale}%"
            } else {
                "Unavailable"
            }
            val powerManager = activity.getSystemService(PowerManager::class.java)
            val thermal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
                powerManager.currentThermalStatus.toString()
            } else {
                "Unavailable on this Android version"
            }
            val hasNetwork = activity.getSystemService(ConnectivityManager::class.java)
                ?.activeNetwork != null
            listOf(
                DiagnosticCheck("Device", DiagnosticStatus.INFO, "${Build.MANUFACTURER} ${Build.MODEL}"),
                DiagnosticCheck(
                    "VScreen version",
                    DiagnosticStatus.INFO,
                    "${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})",
                ),
                DiagnosticCheck(
                    "Android",
                    DiagnosticStatus.INFO,
                    "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), build ${Build.DISPLAY}, " +
                        "security patch ${Build.VERSION.SECURITY_PATCH}",
                ),
                DiagnosticCheck(
                    "Device identifiers",
                    DiagnosticStatus.INFO,
                    "Device=${Build.DEVICE}, product=${Build.PRODUCT}, hardware=${Build.HARDWARE}",
                ),
                DiagnosticCheck(
                    "Display",
                    DiagnosticStatus.INFO,
                    "${displayMetrics.widthPixels}×${displayMetrics.heightPixels} pixels, " +
                        "${displayMetrics.densityDpi} dpi",
                ),
                DiagnosticCheck(
                    "Memory",
                    DiagnosticStatus.INFO,
                    if (memory.totalMem > 0) {
                        "${memory.availMem / (1024 * 1024)} MiB available / " +
                            "${memory.totalMem / (1024 * 1024)} MiB total"
                    } else {
                        "Unavailable"
                    },
                ),
                DiagnosticCheck(
                    "App storage",
                    DiagnosticStatus.INFO,
                    "${stat.availableBytes / (1024 * 1024)} MiB available",
                ),
                DiagnosticCheck("Battery", DiagnosticStatus.INFO, batteryPercent),
                DiagnosticCheck("Thermal status", DiagnosticStatus.INFO, thermal),
                DiagnosticCheck("Network", DiagnosticStatus.INFO, if (hasNetwork) "A network is connected" else "No active network"),
            )
        }

        DiagnosticCategory.BACKEND -> {
            val spec = selectedResolution
            val output = ShizukuBridge.runDiagnostics(spec.width, spec.height, spec.density)
            if (output.isFailure) {
                listOf(
                    DiagnosticCheck(
                        "Backend diagnostics",
                        DiagnosticStatus.FAIL,
                        output.exceptionOrNull()?.message ?: "Failed",
                    ),
                )
            } else {
                val lines = output.getOrThrow().lineSequence().toList()
                val rootBackend = lines.any { it.equals("Root access active", ignoreCase = true) }
                fun backendValue(prefix: String): String? = lines.firstOrNull {
                    it.startsWith(prefix, ignoreCase = true)
                }?.substringAfter(':')?.trim()
                val checks = mutableListOf(
                    DiagnosticCheck(
                        "Backend authorization",
                        if (rootBackend || backendValue("Shizuku permission granted") == "true") {
                            DiagnosticStatus.PASS
                        } else {
                            DiagnosticStatus.FAIL
                        },
                        if (rootBackend) "Root backend active" else {
                            "Shizuku permission ${backendValue("Shizuku permission granted") ?: "not confirmed"}"
                        },
                    ),
                    DiagnosticCheck(
                        "Display service",
                        if (backendValue("Display UserService connected") == "true" ||
                            backendValue("Display service connected") == "true"
                        ) DiagnosticStatus.PASS else DiagnosticStatus.FAIL,
                        backendValue("Display UserService connected")
                            ?: backendValue("Display service connected")
                            ?: "Not connected",
                    ),
                )
                val displayLine = lines.firstOrNull { it.startsWith("Display diagnostic ", ignoreCase = true) }
                if (displayLine != null) {
                    checks += DiagnosticCheck(
                        "Temporary display allocation",
                        if (displayLine.contains("PASSED", true)) DiagnosticStatus.PASS else DiagnosticStatus.FAIL,
                        displayLine.substringAfter(':').trim(),
                    )
                }
                val details = lines.take(80).joinToString("\n").ifBlank { "No backend details returned." }
                checks += DiagnosticCheck("Backend output", DiagnosticStatus.INFO, details)
                checks
            }
        }

        DiagnosticCategory.VIRTUAL_DISPLAY -> {
            val active = ShizukuBridge.activeDisplayIds()
            if (active.isFailure) {
                listOf(DiagnosticCheck(
                    "Active displays",
                    DiagnosticStatus.FAIL,
                    active.exceptionOrNull()?.message ?: "Could not query display service",
                ))
            } else if (active.getOrThrow().isEmpty()) {
                val spec = selectedResolution
                val output = ShizukuBridge.runDiagnostics(spec.width, spec.height, spec.density)
                val details = output.getOrElse { it.message ?: "Temporary display test failed." }
                listOf(
                    DiagnosticCheck(
                        "Active displays",
                        DiagnosticStatus.INFO,
                        "No active sessions; ran a temporary allocate-and-release display test.",
                    ),
                    DiagnosticCheck(
                        "Temporary display test",
                        if (details.contains("Display diagnostic PASSED", true)) {
                            DiagnosticStatus.PASS
                        } else {
                            DiagnosticStatus.FAIL
                        },
                        details.lineSequence()
                            .filter { it.startsWith("Display diagnostic", true) || it.contains("FAILED", true) }
                            .take(4)
                            .joinToString("\n")
                            .ifBlank { details.take(500) },
                    ),
                )
            } else {
                buildList {
                    active.getOrThrow().forEach { displayId ->
                        val alive = ShizukuBridge.isDisplayAlive(displayId)
                        add(
                            resultCheck("Display $displayId alive", alive) {
                                if (it == true) "Alive" else "Not alive"
                            }.let { check ->
                                if (alive.getOrNull() == false) check.copy(status = DiagnosticStatus.FAIL) else check
                            },
                        )
                        val metrics = ShizukuBridge.getPerformanceMetrics(displayId)
                        if (metrics.isSuccess) {
                            val parsed = runCatching { JSONObject(metrics.getOrThrow()) }.getOrNull()
                            add(
                                DiagnosticCheck(
                                    "Display $displayId performance",
                                    DiagnosticStatus.INFO,
                                    parsed?.let {
                                        "Acquired ${it.optDouble("framesPerSecond5s", 0.0)} fps; " +
                                            "viewer/app state depends on platform diagnostics."
                                    } ?: "Metrics returned but could not be parsed.",
                                ),
                            )
                        } else {
                            add(
                                DiagnosticCheck(
                                    "Display $displayId performance",
                                    DiagnosticStatus.UNAVAILABLE,
                                    metrics.exceptionOrNull()?.message ?: "Metrics unavailable",
                                ),
                            )
                        }
                    }
                    add(
                        DiagnosticCheck(
                            "Viewer gestures & Screen-Off",
                            DiagnosticStatus.MANUAL,
                            "Open the viewer and try fullscreen, minimize, double-tap, input, and Screen-Off; " +
                                "these actions are not synthesized by diagnostics.",
                        ),
                    )
                }
            }
        }

        DiagnosticCategory.AFK_SESSION -> {
            val session = launchedSession
            if (app == null || session == null) {
                listOf(DiagnosticCheck(
                    "Selected app session",
                    DiagnosticStatus.FAIL,
                    "Choose an app and launch the AFK session test.",
                ))
            } else {
                val alive = ShizukuBridge.isDisplayAlive(session.displayId)
                val metrics = ShizukuBridge.getPerformanceMetrics(session.displayId)
                buildList {
                    add(DiagnosticCheck("Selected package", DiagnosticStatus.INFO, app.packageName))
                    add(
                        DiagnosticCheck(
                            "App launch on virtual display",
                            if (alive.getOrNull() == true) DiagnosticStatus.PASS else DiagnosticStatus.FAIL,
                            if (alive.getOrNull() == true) {
                                "${app.label} started on display ${session.displayId}; session is left running."
                            } else {
                                alive.exceptionOrNull()?.message ?: "Display is not alive after launch."
                            },
                        ),
                    )
                    add(
                        if (metrics.isSuccess) {
                            DiagnosticCheck(
                                "Live session metrics",
                                DiagnosticStatus.INFO,
                                metrics.getOrThrow().take(2_000),
                            )
                        } else {
                            DiagnosticCheck(
                                "Live session metrics",
                                DiagnosticStatus.UNAVAILABLE,
                                metrics.exceptionOrNull()?.message ?: "Unavailable",
                            )
                        },
                    )
                    add(
                        DiagnosticCheck(
                            "AFK behavior",
                            DiagnosticStatus.MANUAL,
                            "The app remains running. Verify multi-app launch, Saver, viewer return-to-normal, " +
                                "app restart, Stop all, and background behavior from the session controls.",
                        ),
                    )
                }
            }
        }

        DiagnosticCategory.SAVER -> {
            val profile = app?.let { selected -> gameProfiles.firstOrNull { it.packageName == selected.packageName } }
            val session = app?.let { selected ->
                sessions.firstOrNull { current -> current.hostedApps.any { it.packageName == selected.packageName } }
            }
            buildList {
                add(
                    DiagnosticCheck(
                        "Game profile",
                        if (profile != null) DiagnosticStatus.PASS else DiagnosticStatus.INFO,
                        profile?.name ?: "No saved profile for ${app?.packageName ?: "selected app"}",
                    ),
                )
                add(
                    DiagnosticCheck(
                        "Saver configuration",
                        DiagnosticStatus.INFO,
                        profile?.saver?.let {
                            "Enabled=${it.enabled}, output interval=${it.outputIntervalMs} ms, " +
                                "resolution reduction=${it.reduceResolution} (${it.resolutionScalePercent}%)"
                        } ?: "Global output interval=${settings.getInt("saver_output_interval_ms", 1_000)} ms, " +
                            "reduce-resolution=${settings.getBoolean("reduce_resolution_in_saver", true)}, " +
                            "slow-background-checks=${settings.getBoolean("slow_background_checks_in_saver", true)}, " +
                            "return-to-normal-in-viewer=${settings.getBoolean("return_to_normal_in_viewer", true)}, " +
                            "device-wide Doze mutation=disabled, " +
                            "force-stop=${settings.getBoolean("force_stop_apps_in_saver", false)}",
                    ),
                )
                add(
                    DiagnosticCheck(
                        "Resource Saver configuration",
                        DiagnosticStatus.INFO,
                        profile?.resourceSaver?.let {
                            "Game Mode=${it.gameModeEnabled} (${it.downscale}, ${it.fps} fps), " +
                                "compaction=${it.compactionEnabled}/${it.compactionIntervalMinutes} min, " +
                                "standby bucket=${it.standbyBucketEnabled}"
                        } ?: "No saved Resource Saver profile; no commands were applied by this test.",
                    ),
                )
                profile?.resourceSaver?.let { resourceSaver ->
                    if (resourceSaver.gameModeEnabled) {
                        add(
                            DiagnosticCheck(
                                "Android Game Mode support",
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    DiagnosticStatus.INFO
                                } else {
                                    DiagnosticStatus.UNAVAILABLE
                                },
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    "Supported by Android version; this diagnostic does not change it or confirm game readback."
                                } else {
                                    "Requires Android 12 (API 31) or newer."
                                },
                            ),
                        )
                    }
                    if (resourceSaver.compactionEnabled) {
                        add(
                            DiagnosticCheck(
                                "Memory compaction support",
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    DiagnosticStatus.INFO
                                } else {
                                    DiagnosticStatus.UNAVAILABLE
                                },
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                    "Android version is supported; command execution is not triggered by diagnostics."
                                } else {
                                    "Requires Android 11 (API 30) or newer."
                                },
                            ),
                        )
                    }
                }
                add(
                    DiagnosticCheck(
                        "Live session",
                        if (session != null) DiagnosticStatus.PASS else DiagnosticStatus.INFO,
                        session?.let {
                            "Display ${it.displayId}; Saver=${it.saverEnabled}; guard Saver=${it.guardSaverEnabled}"
                        } ?: "No active session found for this app.",
                    ),
                )
                add(
                    DiagnosticCheck(
                        "Resource Saver application state",
                        DiagnosticStatus.MANUAL,
                        "This test does not change Game Mode, standby bucket, or compact memory. " +
                            "Use the per-app Resource Saver status and service logs to confirm readback.",
                    ),
                )
                add(
                    DiagnosticCheck(
                        "Saver viewer behavior",
                        DiagnosticStatus.MANUAL,
                        "With Saver enabled, verify output pacing, resolution, viewer return-to-normal, " +
                            "fullscreen/minimize, and Screen-Off behavior.",
                    ),
                )
            }
        }

        DiagnosticCategory.GUARDS -> {
            val profile = app?.let { selected -> gameProfiles.firstOrNull { it.packageName == selected.packageName } }
            val battery = activity.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val batteryText = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "Unavailable"
            val networkConnected = activity.getSystemService(ConnectivityManager::class.java)
                ?.activeNetwork != null
            buildList {
                add(DiagnosticCheck("Current battery", DiagnosticStatus.INFO, batteryText))
                add(
                    DiagnosticCheck(
                        "Current network",
                        DiagnosticStatus.INFO,
                        if (networkConnected) "Connected" else "Disconnected",
                    ),
                )
                add(
                    DiagnosticCheck(
                        "Game guard settings",
                        DiagnosticStatus.INFO,
                        profile?.guards?.let {
                            "Low-battery stop=${it.stopAtLowBattery} at ${it.stopBatteryPercent}%; " +
                                "Saver threshold=${it.saverBatteryPercent}%; severe-thermal stop=${it.stopAtSevereThermal}; " +
                                "offline alert=${it.offlineAlertSeconds}s; offline relaunch=${it.relaunchAfterOfflineMinutes} min"
                        } ?: "No per-app guard profile exists.",
                    ),
                )
                add(
                    DiagnosticCheck(
                        "Global AFK guards",
                        DiagnosticStatus.INFO,
                        "Enabled=${settings.getBoolean("game_afk_guards_enabled", true)}, " +
                            "Saver threshold=${settings.getInt("game_afk_saver_battery", 25)}%, " +
                            "stop-low-battery=${settings.getBoolean("game_afk_stop_low_battery", true)} " +
                            "at ${settings.getInt("game_afk_stop_battery", 10)}%, " +
                            "stop-severe-thermal=${settings.getBoolean("game_afk_stop_severe_thermal", false)}, " +
                            "offline-relaunch=${settings.getInt("game_afk_offline_relaunch_minutes", 0)} min",
                    ),
                )
                add(
                    DiagnosticCheck(
                        "Restart policy",
                        DiagnosticStatus.INFO,
                        profile?.let {
                            "${it.restartPolicy.label}; max attempts=${it.maxRestartAttempts}; " +
                                "reliability boost=${it.reliabilityBoost}"
                        } ?: "No per-app restart profile exists.",
                    ),
                )
                add(
                    DiagnosticCheck(
                        "Guard trigger behavior",
                        DiagnosticStatus.MANUAL,
                        "Low-battery, thermal, and network triggers are not forced because they can stop or restart the app.",
                    ),
                )
            }
        }

        DiagnosticCategory.PROFILES -> {
            val profile = app?.let { selected -> gameProfiles.firstOrNull { it.packageName == selected.packageName } }
            buildList {
                add(DiagnosticCheck("Saved profiles", DiagnosticStatus.INFO, "${gameProfiles.size} profile(s)"))
                if (profile == null) {
                    add(
                        DiagnosticCheck(
                            "Selected app profile",
                            DiagnosticStatus.INFO,
                            "No profile saved for ${app?.packageName ?: "the selected app"}.",
                        ),
                    )
                } else {
                    val roundTrip = GameProfileCodec.decode(GameProfileCodec.encode(profile)) == profile
                    add(
                        DiagnosticCheck(
                            "Profile serialization",
                            if (roundTrip) DiagnosticStatus.PASS else DiagnosticStatus.FAIL,
                            if (roundTrip) "Profile encoded and decoded without data loss." else "Profile round-trip changed data.",
                        ),
                    )
                    add(
                        DiagnosticCheck(
                            "Schedule & auto-stop",
                            DiagnosticStatus.INFO,
                            "Start=${profile.schedule.startTime ?: "off"}, stop=${profile.schedule.stopTime ?: "off"}, " +
                                "days=${profile.schedule.daysOfWeek.sorted()}, auto-stop=${profile.schedule.autoStopAfterHours} h, " +
                                "daily restart=${profile.schedule.dailyRestartTime ?: "off"}, maintenance=" +
                                "${profile.schedule.maintenanceStartTime ?: "off"}–${profile.schedule.maintenanceEndTime ?: "off"}",
                        ),
                    )
                    add(
                        DiagnosticCheck(
                            "Restore & monitoring",
                            DiagnosticStatus.INFO,
                            "Reboot restore=${profile.autoRestoreAfterReboot}, " +
                                "frozen-app check=${profile.frozenCheckMinutes} min, " +
                                "snapshot interval=${profile.snapshotIntervalMinutes} min.",
                        ),
                    )
                }
                add(
                    DiagnosticCheck(
                        "Scheduled actions",
                        DiagnosticStatus.MANUAL,
                        "Schedules, reboot recovery, snapshots, and frozen-app detection are inspected, not triggered.",
                    ),
                )
            }
        }

        DiagnosticCategory.PERMISSIONS -> {
            val notificationAllowed = Build.VERSION.SDK_INT < 33 ||
                activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            val batteryUnrestricted = activity.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(activity.packageName) == true
            val exactAlarmsAllowed = Build.VERSION.SDK_INT < 31 ||
                activity.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
            listOf(
                DiagnosticCheck(
                    "Notification permission",
                    if (notificationAllowed) DiagnosticStatus.PASS else DiagnosticStatus.FAIL,
                    if (notificationAllowed) "Granted or not required" else "Not granted",
                ),
                DiagnosticCheck(
                    "Usage access",
                    if (activity.hasUsageStatsAccess()) DiagnosticStatus.PASS else DiagnosticStatus.FAIL,
                    if (activity.hasUsageStatsAccess()) "Granted" else "Not granted",
                ),
                DiagnosticCheck(
                    "Battery optimization",
                    if (batteryUnrestricted) DiagnosticStatus.PASS else DiagnosticStatus.INFO,
                    if (batteryUnrestricted) "VScreen is exempt" else "VScreen is subject to battery optimization",
                ),
                DiagnosticCheck(
                    "Exact alarms",
                    if (exactAlarmsAllowed) DiagnosticStatus.PASS else DiagnosticStatus.INFO,
                    if (exactAlarmsAllowed) "Allowed or not required" else "Not allowed; scheduled starts may be delayed",
                ),
                DiagnosticCheck(
                    "Input permission / access",
                    DiagnosticStatus.MANUAL,
                    "Input behavior depends on the selected backend and device; test in the viewer.",
                ),
                DiagnosticCheck(
                    "AFK alert preferences",
                    DiagnosticStatus.INFO,
                    AfkAlertType.entries.joinToString { type ->
                        "${type.name}=${settings.getBoolean("game_afk_alert_${type.name.lowercase()}", true)}"
                    },
                ),
                DiagnosticCheck(
                    "Keep-alive notification",
                    DiagnosticStatus.MANUAL,
                    if (sessions.isEmpty()) {
                        "No active session; start one to test the foreground notification."
                    } else {
                        "${sessions.size} active session(s); verify the persistent notification and Stop all action."
                    },
                ),
            )
        }

        DiagnosticCategory.LOGS_STORAGE -> {
            val sessionLog = ServiceEventLog.read(activity)
            val crashLog = ServiceEventLog.readCrash(activity)
            val reportRoot = activity.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                ?: activity.filesDir
            val reportDir = File(reportRoot, "VScreen/Diagnostics")
            listOf(
                DiagnosticCheck(
                    "Report folder",
                    if (reportDir.exists() || reportDir.parentFile?.canWrite() == true) {
                        DiagnosticStatus.PASS
                    } else {
                        DiagnosticStatus.INFO
                    },
                    reportDir.absolutePath,
                ),
                DiagnosticCheck(
                    "Session log",
                    DiagnosticStatus.INFO,
                    "${sessionLog.lineSequence().count { it.isNotBlank() }} non-empty line(s)",
                ),
                DiagnosticCheck(
                    "Crash log",
                    DiagnosticStatus.INFO,
                    if (crashLog.isBlank()) "No crash log recorded" else crashLog.lineSequence().toList().takeLast(10).joinToString("\n"),
                ),
                DiagnosticCheck(
                    "Report retention",
                    DiagnosticStatus.INFO,
                    "Reports are written as separate timestamped files; older files are not deleted automatically.",
                ),
            )
        }
    }

    suspend fun runDiagnosticCategories(categories: List<DiagnosticCategory>) {
        if (diagnosticsLoading) return
        val app = selectedDiagnosticApp
        if (categories.any { it.requiresApp } && app == null) {
            diagnosticsChecks = listOf(
                DiagnosticCheck("App selection", DiagnosticStatus.FAIL, "Choose an installed app before running these categories."),
            )
            diagnosticsText = DiagnosticReportFormatter.format(
                DiagnosticReport(
                    selectedDiagnosticCategory,
                    System.currentTimeMillis(),
                    null,
                    diagnosticsChecks,
                ),
            )
            return
        }
        diagnosticsLoading = true
        diagnosticFiles = emptyList()
        var launchedSession: ActiveDisplay? = null
        try {
            categories.forEach { category ->
                selectedDiagnosticCategory = category
                diagnosticsProgress = "Running ${category.title}…"
                val session: ActiveDisplay? = if (category == DiagnosticCategory.AFK_SESSION && app != null) {
                    val completion = CompletableDeferred<Result<ActiveDisplay>>()
                    startApp(app) { completion.complete(it) }
                    val startResult = completion.await()
                    if (startResult.isSuccess) {
                        startResult.getOrThrow().also { launchedSession = it }
                    } else {
                        val failed = listOf(DiagnosticCheck(
                            "App launch",
                            DiagnosticStatus.FAIL,
                            startResult.exceptionOrNull()?.message ?: "Could not start the selected app.",
                        ))
                        diagnosticsChecks = failed
                        null
                    }
                } else {
                    launchedSession
                }
                val checks = if (category == DiagnosticCategory.AFK_SESSION && session == null) {
                    diagnosticsChecks
                } else {
                    runCatching { collectDiagnosticChecks(category, app, session) }
                        .getOrElse { error ->
                            listOf(DiagnosticCheck(
                                "Diagnostic execution",
                                DiagnosticStatus.FAIL,
                                error.message ?: error.javaClass.simpleName,
                            ))
                        }
                }
                val report = DiagnosticReport(category, System.currentTimeMillis(), app?.packageName, checks)
                val reportText = DiagnosticReportFormatter.format(report)
                diagnosticsChecks = checks
                diagnosticsText = reportText
                try {
                    val savedPath = withContext(Dispatchers.IO) {
                        val root = activity.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                            ?: activity.filesDir
                        val directory = File(root, "VScreen/Diagnostics")
                        if (!directory.exists() && !directory.mkdirs()) {
                            throw IllegalStateException("Could not create ${directory.absolutePath}")
                        }
                        val file = File(
                            directory,
                            DiagnosticReportFormatter.fileName(category, report.timestampMillis),
                        )
                        val content = "$reportText\nSaved report: ${file.absolutePath}\n"
                        file.writeText(content)
                        file.absolutePath
                    }
                    diagnosticFiles = diagnosticFiles + savedPath
                    diagnosticsText = "$reportText\n\nSaved report: $savedPath"
                    ServiceEventLog.append(activity, "Diagnostic ${category.name} report saved: $savedPath")
                } catch (error: Exception) {
                    val failedChecks = checks + DiagnosticCheck(
                        "Report storage",
                        DiagnosticStatus.FAIL,
                        error.message ?: "Could not write diagnostic report.",
                    )
                    diagnosticsChecks = failedChecks
                    diagnosticsText = DiagnosticReportFormatter.format(
                        report.copy(checks = failedChecks),
                    )
                    ServiceEventLog.append(activity, "Diagnostic ${category.name} report save failed: ${error.message}")
                }
            }
        } finally {
            diagnosticsLoading = false
            diagnosticsProgress = ""
        }
    }

    LaunchedEffect(launchForegroundAppRequested) {
        if (!launchForegroundAppRequested) return@LaunchedEffect
        activity.consumeForegroundAppLaunchRequest()
        if (!activity.hasUsageStatsAccess()) {
            errorMessage = "Grant Usage access to VScreen, then tap the tile again to move the previous foreground app."
            runCatching { activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                .onFailure { ServiceEventLog.append(activity, "Could not open Usage access settings: ${it.message}") }
            return@LaunchedEffect
        }
        val packageName = activity.findLastForegroundPackage()
        if (packageName == null) {
            errorMessage = "Could not identify the previous foreground app. Open it and try the tile again."
            return@LaunchedEffect
        }
        val app = activity.appCatalog.findApp(packageName)
        if (app == null) {
            errorMessage = "The previous foreground app ($packageName) is not available in the app catalog."
            return@LaunchedEffect
        }
        startApp(app)
    }

    fun editLaunchLink(app: LauncherApp) {
        pendingLaunchLinkApp = app
        launchLinkText = ""
        launchLinkStatus = ""
        scope.launch {
            launchLinkText = SessionStore.readAppLaunchLink(activity, app.packageName).orEmpty()
        }
    }

    fun stopSession(session: ActiveDisplay) {
        val displayId = session.displayId
        if (stoppingDisplayIds[displayId] == true) return
        stoppingDisplayIds[displayId] = true
        synchronized(saverOperationVersions) {
            saverOperationVersions[displayId] = (saverOperationVersions[displayId] ?: 0) + 1
        }
        sessions.indexOfFirst { it.displayId == displayId }
            .takeIf { it >= 0 }
            ?.let { sessions[it] = sessions[it].copy(displayAlive = false) }
        if (expandedPreviewDisplayId == displayId) expandedPreviewDisplayId = null
        val transitionLock = synchronized(saverTransitionLocks) {
            saverTransitionLocks.getOrPut(displayId) { Mutex() }
        }
        scope.launch {
            try {
                transitionLock.withLock {
                    ShizukuBridge.stopDisplay(displayId)
                        .onSuccess {
                            activity.startService(
                                Intent(activity, DisplayKeepAliveService::class.java)
                                    .setAction(DisplayKeepAliveService.ACTION_STOP_SESSION)
                                    .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, displayId),
                            )
                            sessions.removeAll { it.displayId == displayId }
                            ServiceEventLog.append(activity, "Stopped virtual display $displayId.")
                        }
                        .onFailure {
                            errorMessage = "Could not stop session: ${it.message}"
                            sessions.indexOfFirst { current -> current.displayId == displayId }
                                .takeIf { it >= 0 }
                                ?.let { sessions[it] = sessions[it].copy(displayAlive = true) }
                        }
                }
            } finally {
                stoppingDisplayIds.remove(displayId)
            }
        }
    }

    fun closeHostedApp(session: ActiveDisplay, hostedApp: HostedApp) {
        scope.launch {
                DisplayKeepAliveService.pauseAutomaticRestart(activity, session.displayId, hostedApp.packageName)
                if (hostedApp.taskId >= 0) {
                    ShizukuBridge.removeTask(session.displayId, hostedApp.taskId)
                        .onFailure {
                            errorMessage = "Could not close ${hostedApp.label}: ${it.message}"
                            return@launch
                        }
                }
                updateHostedApp(session.displayId, hostedApp) {
                    it.copy(taskId = -1, state = HostedAppState.STOPPED, ownedByUser = true)
                }
                ServiceEventLog.append(
                    activity,
                    "User closed ${hostedApp.packageName} task on display ${session.displayId}; watchdog will not relaunch it.",
                )
                if (stopWhenEmpty &&
                    sessions.firstOrNull { it.displayId == session.displayId }
                        ?.hostedApps?.none { it.state == HostedAppState.RUNNING } == true
                ) {
                    ShizukuBridge.stopDisplay(session.displayId)
                        .onSuccess {
                            activity.startService(
                                Intent(activity, DisplayKeepAliveService::class.java)
                                    .setAction(DisplayKeepAliveService.ACTION_STOP_SESSION)
                                    .putExtra(
                                        DisplayKeepAliveService.EXTRA_DISPLAY_ID,
                                        session.displayId,
                                    ),
                            )
                            sessions.removeAll { it.displayId == session.displayId }
                        }
                        .onFailure {
                            errorMessage = "Could not stop empty display ${session.displayId}: ${it.message}"
                        }
                }
        }
    }

    fun setSaverEnabled(displayId: Int, enabled: Boolean) {
        if (stoppingDisplayIds[displayId] == true) return
        val operationVersion = synchronized(saverOperationVersions) {
            ((saverOperationVersions[displayId] ?: 0) + 1).also {
                saverOperationVersions[displayId] = it
            }
        }
        val transitionLock = synchronized(saverTransitionLocks) {
            saverTransitionLocks.getOrPut(displayId) { Mutex() }
        }
        scope.launch {
            transitionLock.lock()
            var transitionLockHeld = true
            try {
                if (synchronized(saverOperationVersions) {
                        saverOperationVersions[displayId] != operationVersion
                    }
                ) return@launch
                val currentIndex = sessions.indexOfFirst { it.displayId == displayId }
                if (currentIndex < 0) return@launch
                var current = sessions[currentIndex]
                val interval = saverOutputIntervalMs
                suspend fun restoreResolution(session: ActiveDisplay): Boolean {
                    val originalWidth = session.originalWidth ?: return true
                    val originalHeight = session.originalHeight ?: return true
                    val originalDensity = session.originalDensity ?: return true
                    val result = ShizukuBridge.resizeDisplay(
                        session.displayId,
                        originalWidth,
                        originalHeight,
                        originalDensity,
                    )
                    result.onFailure {
                        errorMessage = "Could not restore display ${session.displayId} resolution: ${it.message}"
                    }
                    result.onSuccess {
                        val index = sessions.indexOfFirst { it.displayId == session.displayId }
                        if (index >= 0) {
                            current = sessions[index].copy(
                                width = originalWidth,
                                height = originalHeight,
                                density = originalDensity,
                                originalWidth = null,
                                originalHeight = null,
                                originalDensity = null,
                            )
                            sessions[index] = current
                            persistSession(session.displayId)
                        }
                    }
                    return result.isSuccess
                }

                if (!enabled) {
                    ShizukuBridge.setSaverOutputPacing(displayId, false, interval)
                        .onFailure {
                            errorMessage = "Could not disable Saver: ${it.message}"
                            return@launch
                        }
                    if (!restoreResolution(current)) return@launch
                    current = current.copy(saverEnabled = false, outputIntervalMs = interval)
                    current = syncDisplayResolution(current, saverEnabled = false) ?: return@launch
                    sessions[currentIndex] = current
                    persistSession(displayId)
                    ServiceEventLog.append(activity, "Saver disabled for display $displayId.")
                    return@launch
                }

                val packageName = current.app.packageName
                val normalResolution = DisplayResolution(
                    current.originalWidth ?: current.width,
                    current.originalHeight ?: current.height,
                    current.originalDensity ?: current.density,
                )
                ShizukuBridge.setSaverOutputPacing(displayId, true, interval)
                    .onFailure {
                        errorMessage = "Could not enable Saver: ${it.message}"
                        ShizukuBridge.setSaverOutputPacing(displayId, false, interval)
                        restoreResolution(current)
                        return@launch
                    }
                current = syncDisplayResolution(current, saverEnabled = true) ?: run {
                    ShizukuBridge.setSaverOutputPacing(displayId, false, interval)
                    restoreResolution(current)
                    return@launch
                }
                val changedResolution = current.originalWidth != null
                val enabledSession = current.copy(
                    saverEnabled = true,
                    outputIntervalMs = interval,
                )
                val enabledIndex = sessions.indexOfFirst { it.displayId == displayId }
                if (enabledIndex >= 0) sessions[enabledIndex] = enabledSession
                persistSession(displayId)
                ServiceEventLog.append(activity, buildString {
                    append("Saver enabled for display $displayId at ")
                    append("${current.width}x${current.height} @ ${current.density} dpi; output interval=${interval}ms.")
                    if (changedResolution) append(" Normal size ${normalResolution.width}x${normalResolution.height} restored when Saver ends.")
                    else if (reduceResolutionInSaver && packageName in
                        settings.getStringSet("saver_resize_incompatible_packages", emptySet()).orEmpty()
                    ) append(" Resolution reduction was skipped because this app is marked incompatible.")
                    else if (reduceResolutionInSaver) append(" Display is already at the smallest supported resolution.")
                })

                transitionLock.unlock()
                transitionLockHeld = false
                suspend fun verifySaverAndRevertIfNeeded(reason: String): Boolean {
                    transitionLock.lock()
                    try {
                        if (synchronized(saverOperationVersions) {
                                saverOperationVersions[displayId] != operationVersion
                            }
                        ) return false
                        val latest = sessions.firstOrNull { it.displayId == displayId } ?: return false
                        if (!latest.saverEnabled ||
                            latest.hostedApps.none { it.state == HostedAppState.RUNNING }
                        ) return false
                        val metrics = ShizukuBridge.getPerformanceMetrics(displayId).getOrNull()
                            ?.let { raw ->
                                runCatching {
                                    JSONObject(raw).let { json ->
                                        if (json.optBoolean("hostedAppResumeKnown", false)) {
                                            json.optBoolean("hostedAppResumed", false)
                                        } else {
                                            null
                                        }
                                    }
                                }.getOrNull()
                            }
                        if (metrics == null) {
                            ServiceEventLog.append(activity, "Could not verify hosted-app resumed state for display $displayId.")
                            return false
                        }
                        if (metrics) return false
                        if (synchronized(saverOperationVersions) {
                                saverOperationVersions[displayId] != operationVersion
                            }
                        ) return false
                        val revertResult = ShizukuBridge.setSaverOutputPacing(displayId, false, interval)
                        if (revertResult.isFailure) {
                            errorMessage = "Saver safety revert failed for display $displayId: " +
                                revertResult.exceptionOrNull()?.message
                            return false
                        }
                        val latestIndex = sessions.indexOfFirst { it.displayId == displayId }
                        if (latestIndex >= 0) {
                            sessions[latestIndex] = sessions[latestIndex].copy(saverEnabled = false)
                            persistSession(displayId)
                        }
                        restoreResolution(latest)
                        if (latest.originalWidth != null) {
                            val incompatible = settings.getStringSet("saver_resize_incompatible_packages", emptySet())
                                .orEmpty().toMutableSet() + latest.app.packageName
                            settings.edit().putStringSet("saver_resize_incompatible_packages", incompatible).apply()
                        }
                        ServiceEventLog.append(activity, "Saver reverted: $reason (display $displayId).")
                        return true
                    } finally {
                        transitionLock.unlock()
                    }
                }

                val resolutionChanged = current.originalWidth != null
                val checks = SaverDomain.safetyCheckDelaysMs(resolutionChanged)
                checks.forEachIndexed { index, delayMs ->
                    delay(delayMs)
                    if (synchronized(saverOperationVersions) {
                            saverOperationVersions[displayId] != operationVersion
                        }
                    ) return@launch
                    val reason = when {
                        resolutionChanged -> "hosted app was not resumed 15 seconds after resolution change"
                        index == 0 -> "hosted app was not resumed after 5 seconds"
                        else -> "hosted app was not resumed after 10 seconds"
                    }
                    if (verifySaverAndRevertIfNeeded(reason)) return@launch
                }
            } finally {
                if (transitionLockHeld) transitionLock.unlock()
            }
        }
    }

    fun requestSaverToggle(session: ActiveDisplay, enabled: Boolean) {
        val guardSaverKey = guardSaverPreferenceKey(session.displayId)
        val manuallyDisabledKey = guardSaverManuallyDisabledPreferenceKey(session.displayId)
        val guardSaverActive = session.guardSaverEnabled || settings.getBoolean(guardSaverKey, false)
        if (SaverDomain.shouldManuallyDisableGuardSaver(enabled, guardSaverActive)) {
            settings.edit()
                .putBoolean(manuallyDisabledKey, true)
                .remove(guardSaverKey)
                .apply()
            val index = sessions.indexOfFirst { it.displayId == session.displayId }
            if (index >= 0) sessions[index] = sessions[index].copy(guardSaverEnabled = false)
            if (session.saverEnabled) {
                setSaverEnabled(session.displayId, false)
                ServiceEventLog.append(
                    activity,
                    "User disabled Saver while AFK guard Saver was active for display ${session.displayId}.",
                )
                return
            }
            scope.launch {
                ShizukuBridge.setSaverOutputPacing(
                    session.displayId,
                    false,
                    session.outputIntervalMs,
                ).onFailure {
                    settings.edit()
                        .remove(manuallyDisabledKey)
                        .putBoolean(guardSaverKey, true)
                        .apply()
                    val failedIndex = sessions.indexOfFirst { it.displayId == session.displayId }
                    if (failedIndex >= 0) {
                        sessions[failedIndex] = sessions[failedIndex].copy(guardSaverEnabled = true)
                    }
                    errorMessage = "Could not disable AFK guard Saver: ${it.message}"
                    return@launch
                }
                val index = sessions.indexOfFirst { it.displayId == session.displayId }
                if (index >= 0) {
                    sessions[index] = sessions[index].copy(guardSaverEnabled = false)
                }
                ServiceEventLog.append(
                    activity,
                    "AFK guard Saver manually disabled for display ${session.displayId}; " +
                        "the guard may re-enable it after conditions return to normal.",
                )
            }
            return
        }
        if (enabled && reduceResolutionInSaver &&
            !settings.getBoolean("saver_resize_confirmation_dismissed", false)
        ) {
            pendingSaverResizeConfirmation = session
        } else {
            setSaverEnabled(session.displayId, enabled)
        }
    }

    fun applySaverResolutionPreference() {
        sessions.filter { it.saverEnabled }.forEach { session ->
            scope.launch {
                ShizukuBridge.setSaverOutputPacing(
                    session.displayId,
                    true,
                    session.outputIntervalMs,
                ).onFailure {
                    errorMessage = "Could not apply Saver resolution to display ${session.displayId}: ${it.message}"
                    return@launch
                }
                val latest = sessions.firstOrNull { it.displayId == session.displayId } ?: return@launch
                syncDisplayResolution(latest, saverEnabled = true)
            }
        }
    }

    fun setSaverOutputInterval(intervalMs: Int) {
        val normalized = SaverDomain.normalizedInterval(intervalMs)
        saverOutputIntervalMs = normalized
        settings.edit().putInt("saver_output_interval_ms", normalized).apply()
        sessions.filter { it.saverEnabled }.forEach { session ->
            scope.launch {
                ShizukuBridge.setSaverOutputPacing(session.displayId, true, normalized)
                    .onSuccess {
                        val latest = sessions.firstOrNull { it.displayId == session.displayId } ?: return@onSuccess
                        syncDisplayResolution(
                            latest.copy(outputIntervalMs = normalized),
                            saverEnabled = true,
                        )
                    }
                    .onFailure {
                        errorMessage = "Could not update Saver interval for display ${session.displayId}: ${it.message}"
                    }
            }
        }
    }

    fun refreshSaverBackgroundPolicy() {
        if (ShizukuBridge.displayService == null) return
        scope.launch {
            ShizukuBridge.refreshSaverBackgroundPolicy().onFailure {
                errorMessage = "Could not apply Saver Doze/force-stop settings: ${it.message}"
            }
        }
    }

    LaunchedEffect(activityResumed, autoSaverAfterMinutes) {
        if (activityResumed && autoSaverAfterMinutes > 0) {
            val closedAt = settings.getLong("viewer_closed_at_ms", 0L)
            if (closedAt > 0L) {
                val waitMs = (closedAt + autoSaverAfterMinutes * 60_000L - System.currentTimeMillis())
                    .coerceAtLeast(0L)
                delay(waitMs)
                if (settings.getLong("viewer_closed_at_ms", 0L) == closedAt) {
                    sessions.filterNot { it.saverEnabled }.map { it.displayId }.forEach { id ->
                        setSaverEnabled(id, true)
                    }
                    settings.edit().putLong("viewer_closed_at_ms", 0L).apply()
                }
            }
        }
    }

    LaunchedEffect(activityResumed, returnToNormalInViewer, saverSessionCount, shizukuState) {
        if (activityResumed && returnToNormalInViewer && shizukuState == ShizukuBridge.State.Ready) {
            sessions.filter { it.saverEnabled }.forEach { session ->
                ShizukuBridge.setSaverOutputPacing(
                    session.displayId,
                    true,
                    session.outputIntervalMs,
                ).onSuccess {
                    sessions.firstOrNull { it.displayId == session.displayId }?.let {
                        syncDisplayResolution(it, saverEnabled = true)
                    }
                }.onFailure {
                    ServiceEventLog.append(
                        activity,
                        "Could not restore Saver after viewer closed for display ${session.displayId}: ${it.message}",
                    )
                }
            }
        }
    }

    fun openViewer(session: ActiveDisplay, startScreenOff: Boolean = false) {
        val useNormalResolution = session.saverEnabled && returnToNormalInViewer
        val intent = Intent(activity, DisplayViewerActivity::class.java)
            .putExtra(DisplayViewerActivity.EXTRA_DISPLAY_ID, session.displayId)
            .putExtra(DisplayViewerActivity.EXTRA_PACKAGE, session.app.packageName)
            .putExtra(DisplayViewerActivity.EXTRA_WIDTH, if (useNormalResolution) session.originalWidth ?: session.width else session.width)
            .putExtra(DisplayViewerActivity.EXTRA_HEIGHT, if (useNormalResolution) session.originalHeight ?: session.height else session.height)
            .putExtra(DisplayViewerActivity.EXTRA_DENSITY, if (useNormalResolution) session.originalDensity ?: session.density else session.density)
            .putExtra(DisplayViewerActivity.EXTRA_START_SCREEN_OFF, startScreenOff)
        activity.startActivity(intent)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                HorizontalDivider(
                    thickness = AfkBorders.hairlineWidth,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.background,
                    tonalElevation = AfkElevation.flat,
                ) {
                    listOf("Sessions", "Apps", "Logs").forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = {
                                selectedTab = index
                                expandedPreviewDisplayId = null
                            },
                            icon = {
                                val icon = when (index) {
                                    0 -> R.drawable.ic_nav_sessions
                                    1 -> R.drawable.ic_nav_apps
                                    else -> R.drawable.ic_nav_logs
                                }
                                AfkIcon(icon, label, size = AfkSizes.navIcon)
                            },
                            label = {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selectedTab == index) FontWeight.Medium else FontWeight.Normal,
                                )
                            },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.accentText,
                                selectedTextColor = MaterialTheme.colorScheme.accentText,
                                indicatorColor = Color.Transparent,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
        floatingActionButtonPosition = if (selectedTab == 2) FabPosition.Center else FabPosition.End,
        floatingActionButton = {
            when {
                selectedTab == 0 && sessions.isNotEmpty() -> ExtendedFloatingActionButton(
                    onClick = {
                        expandedPreviewDisplayId = null
                        showNewSessionSheet = true
                    },
                    modifier = Modifier.height(AfkSizes.fabHeight),
                    text = { Text("New session") },
                    icon = { AfkIcon(R.drawable.ic_plus, null, size = 20.dp) },
                    shape = RoundedCornerShape(AfkRadii.medium),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(
                        defaultElevation = AfkElevation.flat,
                        pressedElevation = AfkElevation.flat,
                        focusedElevation = AfkElevation.flat,
                        hoveredElevation = AfkElevation.flat,
                    ),
                )
                selectedTab == 2 && visibleLogGroups.isNotEmpty() && jumpToLatestVisible ->
                    Row(
                        Modifier.height(AfkSizes.latestPillHeight)
                            .clip(RoundedCornerShape(AfkRadii.small))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(
                                AfkBorders.hairlineWidth,
                                MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(AfkRadii.small),
                            )
                            .clickable(role = Role.Button) {
                                scope.launch {
                                    listState.animateScrollToItem(
                                        (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0),
                                    )
                                }
                            }
                            .semantics { contentDescription = "Jump to latest" }
                            .padding(horizontal = AfkSpacing.x3),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                    ) {
                        AfkIcon(R.drawable.ic_arrow_down, null, size = 16.dp)
                        Text("Latest", style = MaterialTheme.typography.labelLarge)
                    }
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding)
                .clickable(
                    enabled = selectedTab == 0 && expandedPreviewDisplayId != null,
                    onClick = { expandedPreviewDisplayId = null },
                ),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(
                    start = AfkSpacing.x4,
                    end = AfkSpacing.x2,
                    top = AfkSpacing.x2,
                    bottom = AfkSpacing.x2,
                ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        when (selectedTab) {
                            0 -> "Sessions"
                            1 -> "Apps"
                            else -> "Logs"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selectedTab == 0) {
                        val backendReady = shizukuState == ShizukuBridge.State.Ready
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                        ) {
                            AfkStatusDot(
                                if (backendReady) {
                                    semanticStatusColor(AppColors.success, AppColors.successOnLightSurface)
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                Modifier.size(AfkSizes.headerStatusDot),
                            )
                            Text(
                                sessionsHeaderSubtitle(
                                    runningCount = sessions.size,
                                    backendLabel = ShizukuBridge.backendLabel,
                                ),
                                style = AfkType.secondary,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                when (selectedTab) {
                    0 -> {
                        AfkIconButton(
                            icon = R.drawable.ic_settings,
                            contentDescription = "Settings",
                            onClick = { showSettings = true },
                        )
                        if (sessions.isNotEmpty()) {
                            AfkMenuBox(
                                expanded = showMainMenu,
                                onDismissRequest = { showMainMenu = false },
                                anchor = {
                                    AfkIconButton(
                                        icon = R.drawable.ic_more_vertical,
                                        contentDescription = "More options",
                                        onClick = { showMainMenu = true },
                                    )
                                },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Stop all sessions", color = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        showMainMenu = false
                                        confirmStopAll = true
                                    },
                                )
                            }
                        }
                    }
                    1 -> AfkIconButton(
                        icon = R.drawable.ic_settings,
                        contentDescription = "Settings",
                        onClick = { showSettings = true },
                    )
                    else -> {
                        AfkIconButton(
                            icon = R.drawable.ic_search,
                            contentDescription = "Search logs",
                            onClick = { showLogSearch = !showLogSearch },
                        )
                        AfkIconButton(
                            icon = R.drawable.ic_copy,
                            contentDescription = "Copy logs",
                            onClick = {
                                val all = "$eventLog\n${formatDiagnosticLog(backendLog)}\n$crashLog"
                                activity.getSystemService(ClipboardManager::class.java)
                                    .setPrimaryClip(ClipData.newPlainText("VScreen logs", all))
                                Toast.makeText(activity, "Logs copied", Toast.LENGTH_SHORT).show()
                            },
                        )
                        AfkIconButton(
                            icon = R.drawable.ic_share,
                            contentDescription = "Share logs",
                            onClick = {
                                val all = "$eventLog\n${formatDiagnosticLog(backendLog)}\n$crashLog"
                                activity.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND)
                                            .setType("text/plain")
                                            .putExtra(Intent.EXTRA_TEXT, all),
                                        "Share VScreen logs",
                                    ),
                                )
                            },
                        )
                        AfkMenuBox(
                            expanded = showMainMenu,
                            onDismissRequest = { showMainMenu = false },
                            anchor = {
                                AfkIconButton(
                                    icon = R.drawable.ic_more_vertical,
                                    contentDescription = "More options",
                                    onClick = { showMainMenu = true },
                                )
                            },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Clear logs") },
                                onClick = {
                                    showMainMenu = false
                                    showClearLogs = true
                                },
                            )
                        }
                    }
                }
            }

            if (selectedTab == 2) {
                val logTabs = buildList {
                    add("All")
                    add("Errors")
                    add("Backend")
                    sessions.forEach { add("Display ${it.displayId}") }
                }
                val selectedLogTab = if (logFilter != 0) {
                    "Display $logFilter"
                } else {
                    logCategory.replaceFirstChar { it.uppercase() }
                }
                AfkTabs(
                    options = logTabs,
                    selected = selectedLogTab,
                    onSelected = { label ->
                        if (label.startsWith("Display ")) {
                            logFilter = label.removePrefix("Display ").toIntOrNull() ?: 0
                            logCategory = "all"
                        } else {
                            logCategory = label.lowercase()
                            logFilter = 0
                        }
                    },
                )
            }

            if (showLogSearch && selectedTab == 2) {
                AfkSearchField(
                    value = logSearch,
                    onValueChange = { logSearch = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AfkSpacing.x4, vertical = AfkSpacing.x1),
                    placeholder = "Search logs",
                    leadingIcon = { AfkIcon(R.drawable.ic_search, null, size = AfkSizes.chevron) },
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .padding(horizontal = if (selectedTab == 2) 0.dp else AfkSpacing.x3),
                state = listState,
                verticalArrangement = if (selectedTab == 0) {
                    Arrangement.spacedBy(AfkSpacing.x3)
                } else if (selectedTab == 2) {
                    Arrangement.spacedBy(0.dp)
                } else {
                    Arrangement.spacedBy(AfkSpacing.segmentGap)
                },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = AfkSpacing.bottomListClearance),
            ) {
                if (selectedTab == 0) {
                    val isXiaomi = Build.MANUFACTURER.contains("xiaomi", ignoreCase = true)
                    if (shizukuState != ShizukuBridge.State.Ready || !batteryUnrestricted ||
                        !notificationGranted || inputBlocked || (isXiaomi && !autostartDone)
                    ) {
                        item {
                            val setupItems = buildList<SetupItem> {
                                if (shizukuState != ShizukuBridge.State.Ready) {
                                    val shizukuErrorMessage =
                                        (shizukuState as? ShizukuBridge.State.Error)?.message
                                    add(
                                        SetupItem(
                                            title = when {
                                                ShizukuBridge.backendLabel == "Root" -> "Root access isn't ready yet"
                                                shizukuErrorMessage != null -> shizukuErrorMessage
                                                shizukuState == ShizukuBridge.State.Binding -> "Connecting to Shizuku…"
                                                else -> "Shizuku isn't running or hasn't been allowed yet"
                                            },
                                            action = when (shizukuState) {
                                                ShizukuBridge.State.PermissionRequired -> "Grant"
                                                ShizukuBridge.State.Binding -> "Connecting…"
                                                else -> "Retry"
                                            },
                                            onAction = {
                                                if (shizukuState == ShizukuBridge.State.PermissionRequired) {
                                                    ShizukuBridge.requestPermission()
                                                } else {
                                                    ShizukuBridge.refreshStatus()
                                                }
                                            },
                                        ),
                                    )
                                    add(
                                        SetupItem(
                                            title = "Use Root instead",
                                            action = "Connect",
                                            onAction = ShizukuBridge::connectAsRoot,
                                        ),
                                    )
                                }
                                if (!batteryUnrestricted) {
                                    add(
                                        SetupItem(
                                            title = "Battery optimization is enabled",
                                            action = "Fix",
                                            onAction = {
                                                batterySettingsLauncher.launch(
                                                    Intent(
                                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                        Uri.parse("package:${activity.packageName}"),
                                                    ),
                                                )
                                            },
                                        ),
                                    )
                                }
                                if (!notificationGranted) {
                                    add(
                                        SetupItem(
                                            title = "Notifications are disabled",
                                            action = "Fix",
                                            onAction = {
                                                if (Build.VERSION.SDK_INT >= 33) {
                                                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                } else {
                                                    activity.startActivity(
                                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                                            .setData(Uri.parse("package:${activity.packageName}")),
                                                    )
                                                }
                                            },
                                        ),
                                    )
                                }
                                if (inputBlocked) {
                                    add(
                                        SetupItem(
                                            title = "Input injection was blocked by the system",
                                            action = "Developer options",
                                            onAction = {
                                                runCatching {
                                                    activity.startActivity(
                                                        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
                                                    )
                                                }.onFailure { errorMessage = it.message }
                                            },
                                        ),
                                    )
                                }
                                if (isXiaomi && !autostartDone) {
                                    add(
                                        SetupItem(
                                            title = "Xiaomi Autostart cannot be checked automatically",
                                            action = "Mark as done",
                                            onAction = {
                                                autostartDone = true
                                                settings.edit().putBoolean("xiaomi_autostart_confirmed", true).apply()
                                            },
                                        ),
                                    )
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                                AfkSectionHeader("Finish setup", Modifier.padding(start = AfkSpacing.x4))
                                AfkSegmentedGroup {
                                    setupItems.forEachIndexed { index, entry ->
                                        AfkSegmentedRow(
                                            title = entry.title,
                                            shape = segmentShape(index, setupItems.size),
                                            leading = {
                                                AfkStatusDot(semanticStatusColor(AppColors.warning, AppColors.warningOnLightSurface))
                                            },
                                            trailing = {
                                                Button(onClick = entry.onAction, variant = AfkButtonVariant.TEXT) {
                                                    Text(entry.action)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (sessions.isEmpty()) {
                        item {
                            AfkEmptyState(
                                title = "Nothing running yet",
                                message = "Pick an app and it runs on its own virtual screen.",
                                actionLabel = "New session",
                                onAction = { showNewSessionSheet = true },
                            )
                        }
                    }
                    items(sessions, key = { it.displayId }) { session ->
                        SessionPanel(
                            session = session,
                            previewExpanded = expandedPreviewDisplayId == session.displayId,
                            onPreviewExpandedChange = { expanded ->
                                expandedPreviewDisplayId = if (expanded) session.displayId else null
                            },
                            previewActive = selectedTab == 0 && activityResumed &&
                                !session.saverEnabled && !session.guardSaverEnabled,
                            uptimeMinutes = (currentTime - session.startedAt) / 60_000,
                            catalog = activity.appCatalog,
                            onOpen = { openViewer(session) },
                            onRestart = {
                                if (autoApproveRestart) {
                                    scope.launch {
                                        DisplayKeepAliveService.pauseAutomaticRestart(
                                            activity,
                                            session.displayId,
                                            session.app.packageName,
                                        )
                                        val launchUri = SessionStore.readAppLaunchLink(
                                            activity,
                                            session.app.packageName,
                                        )
                                        ShizukuBridge.launchPackageOnDisplay(
                                            session.displayId,
                                            session.app.packageName,
                                            launchUri,
                                        ).onFailure { errorMessage = it.message }
                                    }
                                } else {
                                    pendingRestartSession = session
                                }
                            },
                            onToggleExpand = {
                                val index = sessions.indexOfFirst { it.displayId == session.displayId }
                                if (index >= 0) sessions[index] = sessions[index].copy(expanded = !session.expanded)
                            },
                            onAddApp = { pendingAddAppSession = session },
                            onToggleSaver = { enabled -> requestSaverToggle(session, enabled) },
                            onCloseApp = { hostedApp ->
                                if (confirmBeforeStop) pendingCloseApp = session to hostedApp
                                else closeHostedApp(session, hostedApp)
                            },
                            onForceStopApp = { hostedApp ->
                                pendingForceStopApp = session to hostedApp
                            },
                            onBringToFront = { hostedApp ->
                                scope.launch {
                                    if (hostedApp.taskId >= 0) {
                                        ShizukuBridge.bringTaskToFront(session.displayId, hostedApp.taskId)
                                            .onFailure { errorMessage = "Could not focus ${hostedApp.label}: ${it.message}" }
                                    } else {
                                        errorMessage = "${hostedApp.label} is no longer active."
                                    }
                                }
                            },
                            onRestartApp = { hostedApp ->
                                scope.launch {
                                    DisplayKeepAliveService.pauseAutomaticRestart(
                                        activity,
                                        session.displayId,
                                        hostedApp.packageName,
                                    )
                                    if (hostedApp.taskId >= 0) {
                                        ShizukuBridge.removeTask(session.displayId, hostedApp.taskId)
                                            .onFailure {
                                                errorMessage = "Could not close ${hostedApp.label}: ${it.message}"
                                                return@launch
                                            }
                                    }
                                    updateHostedApp(session.displayId, hostedApp) {
                                        it.copy(taskId = -1, state = HostedAppState.RESTARTING, ownedByUser = false)
                                    }
                                    val app = activity.appCatalog.findApp(hostedApp.packageName)
                                        ?: LauncherApp(hostedApp.packageName, hostedApp.label, false)
                                    launchAppOnSession(session, app)
                                }
                            },
                            onToggleMute = { hostedApp ->
                                scope.launch {
                                    val muteResult = GameAfkPackageStateStore.setMuted(
                                        activity,
                                        hostedApp.packageName,
                                        !hostedApp.muted,
                                    )
                                    muteResult.onSuccess {
                                        updateHostedApp(session.displayId, hostedApp) {
                                            it.copy(muted = !hostedApp.muted)
                                        }
                                        if (!hostedApp.muted) {
                                            errorMessage =
                                                "${hostedApp.label} is muted on the main screen as well as the virtual display."
                                        }
                                    }.onFailure {
                                        errorMessage = "Could not change mute state: ${it.message}"
                                    }
                                }
                            },
                            onOpenHistory = {
                                activity.startActivity(
                                    Intent(activity, AfkHistoryActivity::class.java)
                                        .putExtra(AfkHistoryActivity.EXTRA_DISPLAY_ID, session.displayId),
                                )
                            },
                            onShowResources = {
                                resourceUsageJson = ""
                                resourceUsageDisplayId = session.displayId
                            },
                            onScreenOff = { openViewer(session, startScreenOff = true) },
                            onScreenshot = {
                                scope.launch {
                                    ShizukuBridge.captureScreenshot(session.displayId)
                                        .onSuccess { bytes ->
                                            ScreenshotSaver.savePng(activity, bytes)
                                                .onFailure { errorMessage = it.message }
                                        }
                                        .onFailure { errorMessage = it.message }
                                }
                            },
                            onStop = {
                                if (confirmBeforeStop) pendingStopSession = session else stopSession(session)
                            },
                            onResize = {
                                val size = selectedResolution
                                scope.launch {
                                    ShizukuBridge.resizeDisplay(
                                        session.displayId,
                                        size.width,
                                        size.height,
                                        size.density,
                                    ).onSuccess {
                                        val index = sessions.indexOfFirst { it.displayId == session.displayId }
                                        if (index >= 0) {
                                            sessions[index] = session.copy(
                                                width = size.width,
                                                height = size.height,
                                                density = size.density,
                                                originalWidth = null,
                                                originalHeight = null,
                                                originalDensity = null,
                                            )
                                        }
                                        persistSession(session.displayId)
                                    }.onFailure { errorMessage = "Resize failed: ${it.message}" }
                                }
                            },
                        )
                    }
                }

                if (selectedTab == 1) {
                    item {
                        Row(
                            Modifier.fillMaxWidth()
                                .defaultMinSize(minHeight = AfkSizes.listRowMinHeight)
                                .padding(
                                    horizontal = AfkSpacing.rowHorizontal,
                                    vertical = AfkSpacing.rowVertical,
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "New display size",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                    ),
                                )
                                Text(
                                    "${selectedResolution.width}×${selectedResolution.height} · " +
                                        "${selectedResolution.density} dpi",
                                    style = AfkType.mono.copy(fontSize = 14.sp, lineHeight = 20.sp),
                                )
                            }
                            AfkMenuBox(
                                expanded = resolutionMenuOpen,
                                onDismissRequest = { resolutionMenuOpen = false },
                                anchor = {
                                    Button(
                                        onClick = { resolutionMenuOpen = true },
                                        variant = AfkButtonVariant.TEXT,
                                    ) { Text("Change") }
                                },
                                menuContent = {
                                    resolutions.forEach { resolution ->
                                        DropdownMenuItem(
                                            text = { Text(resolution.label) },
                                            onClick = {
                                                selectedResolution = resolution
                                                resolutionMenuOpen = false
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Custom…") },
                                        onClick = {
                                            resolutionMenuOpen = false
                                            showCustomResolutionErrors = false
                                            customResolutionOpen = true
                                        },
                                    )
                                },
                            )
                        }
                    }
                    item {
                        AfkSearchField(
                            value = searchText,
                            onValueChange = { searchText = it },
                            modifier = Modifier.fillMaxWidth().padding(vertical = AfkSpacing.x1),
                            placeholder = "Search apps",
                            leadingIcon = { AfkIcon(R.drawable.ic_search, null, size = AfkSizes.chevron) },
                        )
                    }
                    item {
                        AfkSwitchRow(
                            title = "Show system apps",
                            checked = showSystemApps,
                            onCheckedChange = { showSystemApps = it },
                            shape = RoundedCornerShape(AfkRadii.card),
                            modifier = Modifier.padding(top = AfkSpacing.x1),
                        )
                    }
                    if (apps.isEmpty()) {
                        items(3) { AfkLoadingRow() }
                    } else if (filteredApps.isEmpty()) {
                        item {
                            AfkEmptyState(
                                title = if (searchText.isNotBlank()) {
                                    "No apps match “${searchText.trim()}”."
                                } else {
                                    "No apps to show"
                                },
                                message = if (searchText.isBlank()) {
                                    "Turn on Show system apps to include system apps."
                                } else {
                                    "Try a different app name or package."
                                },
                            )
                        }
                    }
                    if (recentApps.isNotEmpty()) item {
                        AfkSectionHeader(
                            "Recently used",
                            Modifier.padding(start = AfkSpacing.x4, top = AfkSpacing.x3, bottom = AfkSpacing.x1),
                        )
                    }
                    itemsIndexed(recentApps, key = { _, app -> "recent:${app.packageName}" }) { index, app ->
                        AppPickerRow(
                            app = app,
                            catalog = activity.appCatalog,
                            enabled = shizukuState == ShizukuBridge.State.Ready && busyPackage == null,
                            busy = busyPackage == app.packageName,
                            onStart = { startApp(app) },
                            shape = segmentShape(index, recentApps.size),
                            onAdd = sessions.firstOrNull()?.let { session ->
                                { launchAppOnSession(session, app) }
                            },
                            onLaunchLink = { editLaunchLink(app) },
                        )
                    }
                    if (otherApps.isNotEmpty()) item {
                        AfkSectionHeader(
                            "All apps",
                            Modifier.padding(start = AfkSpacing.x4, top = AfkSpacing.x3, bottom = AfkSpacing.x1),
                        )
                    }
                    itemsIndexed(otherApps, key = { _, app -> app.packageName }) { index, app ->
                        AppPickerRow(
                            app = app,
                            catalog = activity.appCatalog,
                            enabled = shizukuState == ShizukuBridge.State.Ready && busyPackage == null,
                            busy = busyPackage == app.packageName,
                            onStart = { startApp(app) },
                            shape = segmentShape(index, otherApps.size),
                            onAdd = sessions.firstOrNull()?.let { session ->
                                { launchAppOnSession(session, app) }
                            },
                            onLaunchLink = { editLaunchLink(app) },
                        )
                    }
                }

                if (selectedTab == 2) {
                    if (visibleLogGroups.isEmpty()) {
                        item {
                            AfkEmptyState(
                                modifier = Modifier.padding(horizontal = AfkSpacing.x3),
                                title = when {
                                    logSearch.isNotBlank() -> "Nothing matches that search"
                                    eventLog.isBlank() && backendLog.isBlank() && crashLog.isBlank() -> "No events yet"
                                    else -> "No events match these filters"
                                },
                                message = when {
                                    logSearch.isNotBlank() -> "Try a different search."
                                    eventLog.isBlank() && backendLog.isBlank() && crashLog.isBlank() ->
                                        "Events and diagnostics will appear here."
                                    else -> "Change the selected filters to see other events."
                                },
                            )
                        }
                    } else {
                        items(visibleLogGroups, key = { it.first.key }) { group ->
                            LogTimelineRow(
                                group = group,
                                onCopy = {
                                    activity.getSystemService(ClipboardManager::class.java)
                                        .setPrimaryClip(
                                            ClipData.newPlainText(
                                                "VScreen log entry",
                                                copyTextForGroup(group),
                                            ),
                                        )
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    errorMessage?.let { message ->
        AfkAlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("VScreen") },
            text = { Text(message) },
            confirmButton = { Button(onClick = { errorMessage = null }) { Text("OK") } },
        )
    }

    pendingStopSession?.let { session ->
        AfkAlertDialog(
            onDismissRequest = { pendingStopSession = null },
            title = { Text("Stop session?") },
            text = { Text("Stop ${session.app.label} on display ${session.displayId}?") },
            confirmButton = {
                Button(onClick = {
                    pendingStopSession = null
                    stopSession(session)
                }, variant = AfkButtonVariant.DESTRUCTIVE) { Text("Stop") }
            },
            dismissButton = {
                Button(onClick = { pendingStopSession = null }, variant = AfkButtonVariant.TEXT) { Text("Cancel") }
            },
        )
    }

    pendingCloseApp?.let { (session, hostedApp) ->
        AfkAlertDialog(
            onDismissRequest = { pendingCloseApp = null },
            title = { Text("Close ${hostedApp.label}?") },
            text = { Text("Close this app's task on display ${session.displayId}?") },
            confirmButton = {
                Button(onClick = {
                    pendingCloseApp = null
                    closeHostedApp(session, hostedApp)
                }, variant = AfkButtonVariant.DESTRUCTIVE) { Text("Close") }
            },
            dismissButton = {
                Button(onClick = { pendingCloseApp = null }, variant = AfkButtonVariant.TEXT) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingLaunchLinkApp?.let { app ->
        val testSession = sessions.firstOrNull()
        AfkAlertDialog(
            onDismissRequest = {
                pendingLaunchLinkApp = null
                launchLinkStatus = ""
            },
            title = { Text("Launch link · ${app.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                    OutlinedTextField(
                        value = launchLinkText,
                        onValueChange = { launchLinkText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("HTTP(S) or app link") },
                        singleLine = true,
                    )
                    Text(
                        "Links are restricted to this app; intent links and extras are rejected.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        launchLinkStatus.ifBlank {
                            if (testSession == null) {
                                "Start a session to test this link on a virtual display."
                            } else {
                                "Test opens the link on display ${testSession.displayId}."
                            }
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x1)) {
                    Button(
                        enabled = testSession != null &&
                            shizukuState == ShizukuBridge.State.Ready &&
                            launchLinkText.isNotBlank(),
                        onClick = {
                            when (val validation = LaunchLinkDomain.validate(launchLinkText)) {
                                is LaunchLinkValidation.Invalid -> launchLinkStatus = validation.reason
                                is LaunchLinkValidation.Valid -> scope.launch {
                                    val session = testSession ?: return@launch
                                    ShizukuBridge.launchUriOnDisplay(
                                        session.displayId,
                                        app.packageName,
                                        validation.uri,
                                    ).onSuccess { opened ->
                                        launchLinkStatus = if (opened) {
                                            "The app handled this link on display ${session.displayId}."
                                        } else {
                                            "The app did not handle this link."
                                        }
                                    }.onFailure {
                                        launchLinkStatus = "Link test failed: ${it.message}"
                                    }
                                }
                            }
                        },
                        variant = AfkButtonVariant.TEXT,
                    ) { Text("Test link") }
                    Button(
                        onClick = {
                            scope.launch {
                                try {
                                    val savedUri = launchLinkText.takeIf(String::isNotBlank)
                                    SessionStore.saveAppLaunchLink(activity, app.packageName, savedUri)
                                    SessionStore.updateAppLaunchUri(activity, app.packageName, savedUri)
                                    sessions.indices.forEach { index ->
                                        val session = sessions[index]
                                        sessions[index] = session.copy(
                                            hostedApps = session.hostedApps.map { hosted ->
                                                if (hosted.packageName == app.packageName) {
                                                    hosted.copy(launchUri = savedUri)
                                                } else {
                                                    hosted
                                                }
                                            },
                                        )
                                    }
                                    pendingLaunchLinkApp = null
                                } catch (error: Exception) {
                                    launchLinkStatus = "Could not save launch link: ${error.message}"
                                    ServiceEventLog.append(
                                        activity,
                                        "Could not save launch link for ${app.packageName}: ${error.message}",
                                    )
                                }
                            }
                        },
                        variant = AfkButtonVariant.SOLID,
                    ) { Text("Save") }
                }
            },
            dismissButton = {
                Button(
                    onClick = {
                        pendingLaunchLinkApp = null
                        launchLinkStatus = ""
                    },
                    variant = AfkButtonVariant.TEXT,
                ) { Text("Cancel") }
            },
        )
    }

    pendingRestartSession?.let { session ->
        AfkAlertDialog(
            onDismissRequest = { pendingRestartSession = null },
            title = { Text("Restart app?") },
            text = { Text("Launch ${session.app.label} again on display ${session.displayId}?") },
            confirmButton = {
                Button(onClick = {
                    pendingRestartSession = null
                    scope.launch {
                        DisplayKeepAliveService.pauseAutomaticRestart(
                            activity,
                            session.displayId,
                            session.app.packageName,
                        )
                        val launchUri = SessionStore.readAppLaunchLink(activity, session.app.packageName)
                        ShizukuBridge.launchPackageOnDisplay(
                            session.displayId,
                            session.app.packageName,
                            launchUri,
                        )
                            .onFailure { errorMessage = "Restart failed: ${it.message}" }
                    }
                }) { Text("Restart") }
            },
            dismissButton = {
                Button(onClick = { pendingRestartSession = null }, variant = AfkButtonVariant.TEXT) { Text("Cancel") }
            },
        )
    }

    pendingForceStopApp?.let { (session, hostedApp) ->
        AfkAlertDialog(
            onDismissRequest = { pendingForceStopApp = null },
            title = { Text("Force-stop ${hostedApp.label}?") },
            text = {
                Text(
                    "This force-stop affects the whole package and can also kill ${hostedApp.label} " +
                        "if it is running on your main screen. Close task is safer.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingForceStopApp = null
                    scope.launch {
                        DisplayKeepAliveService.pauseAutomaticRestart(
                            activity,
                            session.displayId,
                            hostedApp.packageName,
                        )
                        ShizukuBridge.forceStopPackage(hostedApp.packageName)
                            .onSuccess {
                                val index = sessions.indexOfFirst { it.displayId == session.displayId }
                                if (index >= 0) {
                                    val current = sessions[index]
                                    sessions[index] = current.copy(
                                        hostedApps = current.hostedApps.map { app ->
                                            if (app.packageName == hostedApp.packageName) {
                                                app.copy(
                                                    taskId = -1,
                                                    state = HostedAppState.STOPPED,
                                                    ownedByUser = true,
                                                )
                                            } else app
                                        },
                                    )
                                    persistSession(session.displayId)
                                }
                                ServiceEventLog.append(
                                    activity,
                                    "User force-stopped ${hostedApp.packageName} from display ${session.displayId}; watchdog will not relaunch it.",
                                )
                            }
                            .onFailure {
                                errorMessage = "Force-stop failed for ${hostedApp.packageName}: ${it.message}"
                            }
                    }
                }, variant = AfkButtonVariant.DESTRUCTIVE) { Text("Force stop") }
            },
            dismissButton = {
                Button(onClick = { pendingForceStopApp = null }, variant = AfkButtonVariant.TEXT) { Text("Cancel") }
            },
        )
    }

    pendingSaverResizeConfirmation?.let { session ->
        AfkAlertDialog(
            onDismissRequest = {
                pendingSaverResizeConfirmation = null
                dontAskResizeConfirmationAgain = false
            },
            title = { Text("Reduce resolution for Saver?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                    Text(
                        "Changing display size can cause some hosted apps to recreate or restart. " +
                            "VScreen will restore the exact original size when Saver is turned off and " +
                            "will automatically revert if the hosted app is no longer resumed.",
                    )
                    Text("Current display: ${session.width} × ${session.height} @ ${session.density} dpi")
                    SettingToggleRow(
                        title = "Don't ask again",
                        supporting = "Skip future resolution-change confirmations.",
                        checked = dontAskResizeConfirmationAgain,
                        onCheckedChange = { dontAskResizeConfirmationAgain = it },
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingSaverResizeConfirmation = null
                    if (dontAskResizeConfirmationAgain) {
                        settings.edit().putBoolean("saver_resize_confirmation_dismissed", true).apply()
                    }
                    dontAskResizeConfirmationAgain = false
                    setSaverEnabled(session.displayId, true)
                }) { Text("Enable Saver") }
            },
            dismissButton = {
                Button(
                    onClick = {
                        pendingSaverResizeConfirmation = null
                        dontAskResizeConfirmationAgain = false
                    },
                    variant = AfkButtonVariant.TEXT,
                ) { Text("Cancel") }
            },
        )
    }

    pendingAddAppSession?.let { session ->
        AfkAlertDialog(
            onDismissRequest = { pendingAddAppSession = null },
            title = { Text("Launch app on display ${session.displayId}") },
            text = {
                LazyColumn(
                    Modifier.heightIn(max = AfkSizes.dialogListMaxHeight),
                    verticalArrangement = Arrangement.spacedBy(AfkSpacing.segmentGap),
                ) {
                    itemsIndexed(filteredApps, key = { _, app -> "add:${app.packageName}" }) { index, app ->
                        AppPickerRow(
                            app = app,
                            catalog = activity.appCatalog,
                            enabled = shizukuState == ShizukuBridge.State.Ready,
                            busy = false,
                            onStart = {
                                pendingAddAppSession = null
                                launchAppOnSession(session, app)
                            },
                            shape = segmentShape(index, filteredApps.size),
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { pendingAddAppSession = null }, variant = AfkButtonVariant.TEXT) { Text("Close") }
            },
        )
    }

    if (confirmStopAll) {
        AfkAlertDialog(
            onDismissRequest = { confirmStopAll = false },
            title = { Text("Stop all sessions?") },
            text = { Text("This stops every hosted virtual display.") },
            confirmButton = {
                Button(onClick = {
                    confirmStopAll = false
                    scope.launch {
                        val failedIds = mutableListOf<Int>()
                        val displayIds = ShizukuBridge.activeDisplayIds()
                            .getOrElse { error ->
                                errorMessage = "Could not query active displays: ${error.message}"
                                return@launch
                            }
                            .toSet() + sessions.map { it.displayId }
                        displayIds.forEach { displayId ->
                            ShizukuBridge.stopDisplay(displayId)
                                .onSuccess {
                                    activity.startService(
                                        Intent(activity, DisplayKeepAliveService::class.java)
                                            .setAction(DisplayKeepAliveService.ACTION_STOP_SESSION)
                                            .putExtra(
                                                DisplayKeepAliveService.EXTRA_DISPLAY_ID,
                                                displayId,
                                            ),
                                    )
                                    sessions.removeAll { it.displayId == displayId }
                                }
                                .onFailure { error ->
                                    failedIds += displayId
                                    ServiceEventLog.append(
                                        activity,
                                        "Could not stop display $displayId: ${error.message}",
                                    )
                                }
                        }
                        if (failedIds.isNotEmpty()) {
                            errorMessage =
                                "Could not stop display(s) ${failedIds.joinToString()}. " +
                                    "They remain in the session list for retry."
                        }
                    }
                }, variant = AfkButtonVariant.DESTRUCTIVE) { Text("Stop all") }
            },
            dismissButton = {
                Button(onClick = { confirmStopAll = false }, variant = AfkButtonVariant.TEXT) { Text("Cancel") }
            },
        )
    }

    if (showClearLogs) {
        AfkAlertDialog(
            onDismissRequest = { showClearLogs = false },
            title = { Text("Clear logs?") },
            text = { Text("This clears saved app events, the crash log, and backend diagnostics.") },
            confirmButton = {
                Button(onClick = {
                    ServiceEventLog.clear(activity)
                    eventLog = ""
                    crashLog = ""
                    backendLog = ""
                    scope.launch {
                        ShizukuBridge.clearDiagnostics().onFailure {
                            errorMessage = "Could not clear backend diagnostics: ${it.message}"
                        }
                    }
                    showClearLogs = false
                }, variant = AfkButtonVariant.DESTRUCTIVE) { Text("Clear logs") }
            },
            dismissButton = {
                Button(onClick = { showClearLogs = false }, variant = AfkButtonVariant.TEXT) { Text("Cancel") }
            },
        )
    }

    if (customResolutionOpen) {
        val parsedWidth = customWidth.toIntOrNull()
        val parsedHeight = customHeight.toIntOrNull()
        val parsedDensity = customDensity.toIntOrNull()
        val widthInvalid = showCustomResolutionErrors && (parsedWidth == null || parsedWidth !in 320..4096)
        val heightInvalid = showCustomResolutionErrors && (parsedHeight == null || parsedHeight !in 320..4096)
        val densityInvalid = showCustomResolutionErrors && (parsedDensity == null || parsedDensity !in 120..640)
        AfkAlertDialog(
            onDismissRequest = {
                customResolutionOpen = false
                showCustomResolutionErrors = false
            },
            title = { Text("Custom display size") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                    OutlinedTextField(
                        value = customWidth,
                        onValueChange = { customWidth = it },
                        label = { Text("Width") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = {
                            Text(if (widthInvalid) "Use 320–4096 px" else "px")
                        },
                        isError = widthInvalid,
                    )
                    OutlinedTextField(
                        value = customHeight,
                        onValueChange = { customHeight = it },
                        label = { Text("Height") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = {
                            Text(if (heightInvalid) "Use 320–4096 px" else "px")
                        },
                        isError = heightInvalid,
                    )
                    OutlinedTextField(
                        value = customDensity,
                        onValueChange = { customDensity = it },
                        label = { Text("Density") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = {
                            Text(if (densityInvalid) "Use 120–640 dpi" else "dpi")
                        },
                        isError = densityInvalid,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val width = customWidth.toIntOrNull()
                    val height = customHeight.toIntOrNull()
                    val density = customDensity.toIntOrNull()
                    if (width == null || width !in 320..4096 ||
                        height == null || height !in 320..4096 ||
                        density == null || density !in 120..640
                    ) {
                        showCustomResolutionErrors = true
                    } else {
                        selectedResolution = Resolution("$width × $height @ $density dpi", width, height, density)
                        customResolutionOpen = false
                        showCustomResolutionErrors = false
                    }
                }) { Text("Apply") }
            },
            dismissButton = {
                Button(
                    onClick = {
                        customResolutionOpen = false
                        showCustomResolutionErrors = false
                    },
                    variant = AfkButtonVariant.TEXT,
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showNewSessionSheet) {
        val newSessionApps = remember(apps, newSessionSearch, showSystemApps) {
            apps.filter { app ->
                (showSystemApps || !app.isSystem) &&
                    (newSessionSearch.isBlank() ||
                        app.label.contains(newSessionSearch, ignoreCase = true) ||
                        app.packageName.contains(newSessionSearch, ignoreCase = true))
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showNewSessionSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = AfkRadii.large, topEnd = AfkRadii.large),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            dragHandle = { BottomSheetDefaults.DragHandle() },
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = AfkSizes.newSessionSheetMaxHeight).padding(horizontal = AfkSpacing.x4),
                verticalArrangement = Arrangement.spacedBy(AfkSpacing.x3),
            ) {
                Text("New session", style = MaterialTheme.typography.headlineSmall)
                Text("Choose a display size and pick an app.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                var sizeMenuOpen by remember { mutableStateOf(false) }
                AfkMenuBox(
                    expanded = sizeMenuOpen,
                    onDismissRequest = { sizeMenuOpen = false },
                    anchor = {
                        AfkSegmentedRow(
                            title = "Display size",
                            supporting = selectedResolution.label,
                            supportingMono = true,
                            shape = RoundedCornerShape(AfkRadii.card),
                            onClick = { sizeMenuOpen = true },
                            trailing = {
                                AfkIcon(
                                    R.drawable.ic_chevron_down,
                                    null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    size = AfkSizes.chevron,
                                )
                            },
                        )
                    },
                    menuContent = {
                        resolutions.forEach { resolution ->
                            DropdownMenuItem(
                                text = { Text(resolution.label) },
                                onClick = {
                                    selectedResolution = resolution
                                    sizeMenuOpen = false
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Custom…") },
                            onClick = {
                                sizeMenuOpen = false
                                showCustomResolutionErrors = false
                                customResolutionOpen = true
                                showNewSessionSheet = false
                            },
                        )
                    },
                )
                AfkSearchField(
                    value = newSessionSearch,
                    onValueChange = { newSessionSearch = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "Search apps",
                    leadingIcon = { AfkIcon(R.drawable.ic_search, null, size = AfkSizes.chevron) },
                )
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(AfkSpacing.segmentGap),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = AfkSpacing.x4),
                ) {
                    itemsIndexed(newSessionApps, key = { _, app -> "new:${app.packageName}" }) { index, app ->
                        AppPickerRow(
                            app = app,
                            catalog = activity.appCatalog,
                            enabled = shizukuState == ShizukuBridge.State.Ready && busyPackage == null,
                            busy = busyPackage == app.packageName,
                            onStart = {
                                showNewSessionSheet = false
                                startApp(app)
                            },
                            shape = segmentShape(index, newSessionApps.size),
                            onLaunchLink = { editLaunchLink(app) },
                        )
                    }
                    if (apps.isEmpty()) {
                        items(3) { AfkLoadingRow() }
                    } else if (newSessionApps.isEmpty()) {
                        item {
                            AfkEmptyState(
                                title = if (newSessionSearch.isNotBlank()) {
                                    "No apps match “${newSessionSearch.trim()}”."
                                } else {
                                    "No apps to show"
                                },
                                message = if (newSessionSearch.isBlank()) {
                                    "Turn on Show system apps to include system apps."
                                } else {
                                    "Try a different app name or package."
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    editingProfile?.let { profile ->
        AfkAlertDialog(
            onDismissRequest = { editingProfile = null },
            title = { Text("Profile settings") },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                ) {
                    AfkTextField(
                        value = profileNameDraft,
                        onValueChange = { profileNameDraft = it },
                        label = { Text("Profile name") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AfkSectionHeader("Start and stop")
                    AfkTextField(
                        value = profileStartDraft,
                        onValueChange = { profileStartDraft = it },
                        label = { Text("Start time") },
                        placeholder = { Text("HH:mm") },
                        supportingText = { Text("Optional") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AfkTextField(
                        value = profileStopDraft,
                        onValueChange = { profileStopDraft = it },
                        label = { Text("Stop time") },
                        placeholder = { Text("HH:mm") },
                        supportingText = { Text("Optional") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AfkSectionHeader("Daily restart")
                    AfkTextField(
                        value = profileRestartDraft,
                        onValueChange = { profileRestartDraft = it },
                        label = { Text("Restart time") },
                        placeholder = { Text("HH:mm") },
                        supportingText = { Text("Optional") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AfkSectionHeader("Maintenance window")
                    AfkTextField(
                        value = profileMaintenanceStartDraft,
                        onValueChange = { profileMaintenanceStartDraft = it },
                        label = { Text("Start time") },
                        placeholder = { Text("HH:mm") },
                        supportingText = { Text("Optional") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AfkTextField(
                        value = profileMaintenanceEndDraft,
                        onValueChange = { profileMaintenanceEndDraft = it },
                        label = { Text("End time") },
                        placeholder = { Text("HH:mm") },
                        supportingText = { Text("Optional") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AfkSectionHeader("Days")
                    Text(
                        "Leave all unselected for every day.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                    ) {
                        listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { index, label ->
                            val day = index + 1
                            FilterChip(
                                selected = day in profileDaysDraft,
                                onClick = {
                                    profileDaysDraft = if (day in profileDaysDraft) {
                                        profileDaysDraft - day
                                    } else {
                                        profileDaysDraft + day
                                    }
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    AfkSectionHeader("Auto-stop")
                    SettingOptionRow(
                        title = "Stop the session after",
                        options = listOf("Off", "1 h", "2 h", "4 h", "6 h", "8 h", "12 h"),
                        selected = if (profileAutoStopHoursDraft == 0) "Off" else "$profileAutoStopHoursDraft h",
                        onSelected = {
                            profileAutoStopHoursDraft = it.removeSuffix(" h").toIntOrNull() ?: 0
                        },
                    )
                    AfkSectionHeader("Resource saver")
                    val gameModeSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    val compactionSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    val standbySupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    val resourceSaverStatus = remember(activity) { ResourceSaverController(activity) }
                    LaunchedEffect(profile.packageName) {
                        while (true) {
                            delay(5_000)
                            resourceStatusRefresh++
                        }
                    }
                    val gameModeStatus = remember(profile.packageName, resourceStatusRefresh) {
                        resourceSaverStatus.status(profile.packageName, "game_mode")
                    }
                    val compactionStatus = remember(profile.packageName, resourceStatusRefresh) {
                        resourceSaverStatus.status(profile.packageName, "compaction")
                    }
                    val standbyStatus = remember(profile.packageName, resourceStatusRefresh) {
                        resourceSaverStatus.status(profile.packageName, "standby")
                    }
                    SettingToggleRow(
                        title = "Android Game Mode",
                        supporting = if (gameModeSupported) {
                            "Only works for games that support Android Game Mode."
                        } else {
                            "Requires Android 12 or newer."
                        },
                        checked = resourceSaverDraft.gameModeEnabled,
                        enabled = gameModeSupported,
                        onCheckedChange = {
                            resourceSaverDraft = resourceSaverDraft.copy(gameModeEnabled = it)
                        },
                    )
                    SettingNote(
                        gameModeStatus.ifBlank { "No Game Mode result for this session yet." },
                    )
                    if (gameModeSupported && resourceSaverDraft.gameModeEnabled) {
                        SettingOptionRow(
                            title = "Game Mode downscale",
                            options = ResourceSaverDomain.downscaleValues.map { "${it}×" },
                            selected = "${resourceSaverDraft.downscale}×",
                            onSelected = { value ->
                                resourceSaverDraft = resourceSaverDraft.copy(
                                    downscale = value.removeSuffix("×").toFloatOrNull() ?: 0.5f,
                                )
                            },
                        )
                        SettingOptionRow(
                            title = "Game Mode frame rate",
                            options = ResourceSaverDomain.fpsValues.map { "$it fps" },
                            selected = "${resourceSaverDraft.fps} fps",
                            onSelected = { value ->
                                resourceSaverDraft = resourceSaverDraft.copy(
                                    fps = value.removeSuffix(" fps").toIntOrNull() ?: 30,
                                )
                            },
                        )
                    } else {
                        SettingNote("Downscale and FPS are available when Android Game Mode is enabled.")
                    }
                    SettingToggleRow(
                        title = "Memory compaction",
                        supporting = if (compactionSupported) {
                            "May cause brief stutter; only runs while the viewer is closed and the device screen is off."
                        } else {
                            "Requires Android 11 or newer."
                        },
                        checked = resourceSaverDraft.compactionEnabled,
                        enabled = compactionSupported,
                        onCheckedChange = {
                            resourceSaverDraft = resourceSaverDraft.copy(compactionEnabled = it)
                        },
                    )
                    SettingNote(
                        compactionStatus.ifBlank { "No compaction result for this session yet." },
                    )
                    if (compactionSupported && resourceSaverDraft.compactionEnabled) {
                        SettingOptionRow(
                            title = "Compaction interval",
                            options = listOf("Off", "5 min", "10 min", "30 min"),
                            selected = if (resourceSaverDraft.compactionIntervalMinutes == 0) {
                                "Off"
                            } else {
                                "${resourceSaverDraft.compactionIntervalMinutes} min"
                            },
                            onSelected = { value ->
                                resourceSaverDraft = resourceSaverDraft.copy(
                                    compactionEnabled = value != "Off",
                                    compactionIntervalMinutes = value.removeSuffix(" min").toIntOrNull() ?: 0,
                                )
                            },
                        )
                    }
                    SettingToggleRow(
                        title = "Rare standby bucket",
                        supporting = if (standbySupported) {
                            "Limits background activity only, not the game's CPU use. Rare can delay notifications."
                        } else {
                            "Requires Android 9 or newer. Rare can delay notifications."
                        },
                        checked = resourceSaverDraft.standbyBucketEnabled,
                        enabled = standbySupported,
                        onCheckedChange = {
                            resourceSaverDraft = resourceSaverDraft.copy(standbyBucketEnabled = it)
                        },
                    )
                    SettingNote(
                        standbyStatus.ifBlank { "No standby-bucket result for this session yet." },
                    )
                    if (profile.packageName == "com.roblox.client") {
                        SettingActionRow(
                            title = "Apply Roblox preset",
                            onClick = {
                                resourceSaverDraft = ResourceSaverSettings(
                                    gameModeEnabled = true,
                                    downscale = 0.5f,
                                    fps = 30,
                                    compactionEnabled = true,
                                    compactionIntervalMinutes = 10,
                                    standbyBucketEnabled = false,
                                )
                            },
                        )
                        SettingNote(
                            "The preset only changes this profile. Game Mode may be ignored by Roblox or the device.",
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val times = listOf(
                            profileStartDraft,
                            profileStopDraft,
                            profileRestartDraft,
                            profileMaintenanceStartDraft,
                            profileMaintenanceEndDraft,
                        )
                        val invalidTime = times.firstOrNull { value ->
                            value.isNotBlank() && runCatching { LocalTime.parse(value) }.isFailure
                        }
                        if (profileNameDraft.isBlank()) {
                            errorMessage = "Profile name cannot be empty."
                        } else if (invalidTime != null) {
                            errorMessage = "Invalid schedule time: $invalidTime. Use HH:mm."
                        } else {
                            val updated = profile.copy(
                                name = profileNameDraft.trim(),
                                schedule = profile.schedule.copy(
                                    autoStopAfterHours = profileAutoStopHoursDraft,
                                    startTime = profileStartDraft.trim().takeIf(String::isNotEmpty),
                                    stopTime = profileStopDraft.trim().takeIf(String::isNotEmpty),
                                    daysOfWeek = profileDaysDraft,
                                    dailyRestartTime = profileRestartDraft.trim().takeIf(String::isNotEmpty),
                                    maintenanceStartTime = profileMaintenanceStartDraft.trim().takeIf(String::isNotEmpty),
                                    maintenanceEndTime = profileMaintenanceEndDraft.trim().takeIf(String::isNotEmpty),
                                ),
                                resourceSaver = ResourceSaverDomain.normalized(resourceSaverDraft),
                            )
                            scope.launch {
                                try {
                                    SessionStore.saveProfile(activity, updated)
                                    val index = gameProfiles.indexOfFirst { it.id == updated.id }
                                    if (index >= 0) gameProfiles[index] = updated
                                    editingProfile = null
                                    runCatching {
                                        SessionAutoStopScheduler.cancelProfile(activity, updated.id)
                                        SessionAutoStopScheduler.scheduleProfile(activity, updated)
                                    }.onFailure {
                                        ServiceEventLog.append(
                                            activity,
                                            "Profile saved but its next trigger could not be scheduled: ${it.message}",
                                        )
                                        errorMessage = "Profile saved, but schedule registration failed: ${it.message}"
                                    }
                                } catch (error: Exception) {
                                    errorMessage = "Could not save profile settings: ${error.message}"
                                }
                            }
                        }
                    },
                    variant = AfkButtonVariant.SOLID,
                ) { Text("Save") }
            },
            dismissButton = {
                Button(onClick = { editingProfile = null }, variant = AfkButtonVariant.TEXT) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showSettings) {
        Dialog(
            onDismissRequest = { showSettings = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnClickOutside = false,
            ),
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                color = MaterialTheme.colorScheme.background,
            ) {
                Column(
                    Modifier.fillMaxSize(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = AfkSpacing.x2, vertical = AfkSpacing.x1),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AfkIconButton(
                            icon = R.drawable.ic_arrow_left,
                            contentDescription = "Back",
                            onClick = { showSettings = false },
                        )
                        Text("Settings", style = MaterialTheme.typography.headlineSmall)
                    }
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = AfkSpacing.x3,
                            end = AfkSpacing.x3,
                            top = AfkSpacing.x2,
                            bottom = AfkSpacing.x6,
                        ),
                        verticalArrangement = Arrangement.spacedBy(AfkSpacing.x3),
                    ) {
                        item {
                            SettingsSection("Appearance") {
                                SettingOptionRow(
                                    title = "Theme",
                                    options = listOf("Dark", "Light", "System"),
                                    selected = when (themeMode) {
                                        AppThemeMode.DARK -> "Dark"
                                        AppThemeMode.LIGHT -> "Light"
                                        AppThemeMode.SYSTEM -> "System"
                                    },
                                    onSelected = { selected ->
                                        themeMode = when (selected) {
                                            "Light" -> AppThemeMode.LIGHT
                                            "System" -> AppThemeMode.SYSTEM
                                            else -> AppThemeMode.DARK
                                        }
                                        activity.updateAppearance(
                                            activity.appearanceSettings.copy(mode = themeMode),
                                        )
                                    },
                                )
                                SettingNote(
                                    "VScreen uses its accessible evergreen palette in both themes. " +
                                        "Older pure-black and wallpaper-color preferences are retained but no longer applied.",
                                )
                            }
                        }
                        item {
                            SettingsSection("Sessions") {
                                SettingOptionRow(
                                    title = "Watchdog interval",
                                    options = listOf("15 s", "30 s", "60 s"),
                                    selected = "$watchdogInterval s",
                                    onSelected = { value ->
                                        watchdogInterval = value.removeSuffix(" s").toInt()
                                        settings.edit().putInt("watchdog_interval_seconds", watchdogInterval).apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Auto-approve app restart",
                                    supporting = "Restart apps without asking each time.",
                                    checked = autoApproveRestart,
                                    onCheckedChange = {
                                        autoApproveRestart = it
                                        settings.edit().putBoolean("auto_approve_restart", it).apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Use launch links for first launch",
                                    supporting = "Use a saved per-app link when starting a new session.",
                                    checked = useLaunchLinkForFirstLaunch,
                                    onCheckedChange = {
                                        useLaunchLinkForFirstLaunch = it
                                        settings.edit()
                                            .putBoolean("use_launch_link_for_first_launch", it)
                                            .apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Confirm before stopping",
                                    supporting = "Ask before stopping a display or hosted app.",
                                    checked = confirmBeforeStop,
                                    onCheckedChange = {
                                        confirmBeforeStop = it
                                        settings.edit().putBoolean("confirm_before_stop", it).apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Stop session when its last app closes",
                                    supporting = "Keep the virtual display alive when off.",
                                    checked = stopWhenEmpty,
                                    onCheckedChange = {
                                        stopWhenEmpty = it
                                        settings.edit().putBoolean("stop_session_when_empty", it).apply()
                                    },
                                )
                            }
                        }
                        item {
                            SettingsSection("Performance") {
                                SettingOptionRow(
                                    title = "Saver output interval",
                                    options = listOf("0.5 s", "1 s", "2 s", "5 s"),
                                    selected = when (saverOutputIntervalMs) {
                                        500 -> "0.5 s"
                                        2_000 -> "2 s"
                                        5_000 -> "5 s"
                                        else -> "1 s"
                                    },
                                    onSelected = { value ->
                                        setSaverOutputInterval(
                                            when (value) {
                                                "0.5 s" -> 500
                                                "2 s" -> 2_000
                                                "5 s" -> 5_000
                                                else -> 1_000
                                            },
                                        )
                                    },
                                )
                                SettingToggleRow(
                                    title = "Reduce resolution in Saver",
                                    supporting = "Optional; some apps may restart when the display changes size.",
                                    checked = reduceResolutionInSaver,
                                    onCheckedChange = {
                                        reduceResolutionInSaver = it
                                        settings.edit().putBoolean("reduce_resolution_in_saver", it).apply()
                                        applySaverResolutionPreference()
                                    },
                                )
                                SettingOptionRow(
                                    title = "Saver resolution scale",
                                    options = listOf("75%", "50%", "Smallest"),
                                    selected = when (saverResolutionScale) {
                                        50 -> "50%"
                                        0 -> "Smallest"
                                        else -> "75%"
                                    },
                                    onSelected = { value ->
                                        saverResolutionScale = when (value) {
                                            "50%" -> 50
                                            "Smallest" -> 0
                                            else -> 75
                                        }
                                        settings.edit()
                                            .putInt("saver_resolution_scale_percent", saverResolutionScale)
                                            .apply()
                                        applySaverResolutionPreference()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Slow background checks in Saver",
                                    supporting = "Reduce health and task polling to at least once per minute.",
                                    checked = slowBackgroundChecksInSaver,
                                    onCheckedChange = {
                                        slowBackgroundChecksInSaver = it
                                        settings.edit().putBoolean("slow_background_checks_in_saver", it).apply()
                                    },
                                )
                                SettingNote(
                                    "VScreen does not force device-wide Doze or change the Doze whitelist from Saver. " +
                                        "Forcing idle affects the whole device and cannot be safely owned or restored after a service restart.",
                                )
                                SettingToggleRow(
                                    title = "Force-stop apps during Saver",
                                    supporting = "Off by default. Enables the app picker and automatic background-app mode. Force-stopped apps stay stopped after Saver ends.",
                                    checked = forceStopAppsInSaver,
                                    onCheckedChange = {
                                        forceStopAppsInSaver = it
                                        settings.edit().putBoolean("force_stop_apps_in_saver", it).apply()
                                        if (!it && forceStopBackgroundAppsInSaver) {
                                            forceStopBackgroundAppsInSaver = false
                                            settings.edit()
                                                .putBoolean("force_stop_background_apps_in_saver", false)
                                                .apply()
                                        }
                                        refreshSaverBackgroundPolicy()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Automatically stop background user apps",
                                    supporting = "Automatically enables force-stop in Saver. Detects background user-app processes every 30 seconds; system apps are only affected by your app-picker selection.",
                                    checked = forceStopBackgroundAppsInSaver,
                                    onCheckedChange = {
                                        forceStopBackgroundAppsInSaver = it
                                        if (it && !forceStopAppsInSaver) {
                                            forceStopAppsInSaver = true
                                            settings.edit().putBoolean("force_stop_apps_in_saver", true).apply()
                                        }
                                        settings.edit().putBoolean("force_stop_background_apps_in_saver", it).apply()
                                        refreshSaverBackgroundPolicy()
                                    },
                                )
                                SettingOptionRow(
                                    title = "App selection mode",
                                    options = listOf("Blacklist", "Whitelist"),
                                    selected = if (saverForceStopMode == SaverAppSelectionMode.WHITELIST) {
                                        "Whitelist"
                                    } else {
                                        "Blacklist"
                                    },
                                    onSelected = { value ->
                                        saverForceStopMode = if (value == "Whitelist") {
                                            SaverAppSelectionMode.WHITELIST
                                        } else {
                                            SaverAppSelectionMode.BLACKLIST
                                        }
                                        settings.edit()
                                            .putString(
                                                "saver_force_stop_mode",
                                                if (saverForceStopMode == SaverAppSelectionMode.WHITELIST) {
                                                    "whitelist"
                                                } else {
                                                    "blacklist"
                                                },
                                            )
                                            .apply()
                                        refreshSaverBackgroundPolicy()
                                    },
                                )
                                SettingActionRow(
                                    title = "Choose apps (${saverForceStopPackages.size} selected)",
                                    onClick = {
                                        saverForceStopDraft = saverForceStopPackages.toSet()
                                        saverAppPickerSearch = ""
                                        saverAppPickerCategory = "All"
                                        showSaverAppPicker = true
                                    },
                                )
                                SettingNote(
                                    if (saverForceStopMode == SaverAppSelectionMode.WHITELIST) {
                                        "The picker mode and automatic background mode are additive. Whitelist mode stops every installed app not selected above, but only when the list is non-empty. Blacklist mode stops only selected apps. Automatic mode adds background user apps; system apps are only affected by the picker. VScreen, foreground apps, and apps hosted in active sessions are protected."
                                    } else {
                                        "The picker mode and automatic background mode are additive. Blacklist mode stops only selected apps; an empty selection stops nothing unless automatic mode is enabled. Automatic mode adds background user apps; system apps are only affected by the picker. VScreen, foreground apps, and apps hosted in active sessions are protected."
                                    },
                                )
                                SettingOptionRow(
                                    title = "Auto-enable Saver after viewer closes",
                                    options = listOf("Off", "5 min", "15 min", "30 min"),
                                    selected = if (autoSaverAfterMinutes == 0) "Off" else "$autoSaverAfterMinutes min",
                                    onSelected = { value ->
                                        autoSaverAfterMinutes = when (value) {
                                            "5 min" -> 5
                                            "15 min" -> 15
                                            "30 min" -> 30
                                            else -> 0
                                        }
                                        settings.edit()
                                            .putInt("auto_saver_after_viewer_closed_minutes", autoSaverAfterMinutes)
                                            .putLong("viewer_closed_at_ms", 0L)
                                            .apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Return to Normal when I open the viewer",
                                    supporting = "Saver pacing pauses while viewing and resumes when the viewer closes.",
                                    checked = returnToNormalInViewer,
                                    onCheckedChange = {
                                        returnToNormalInViewer = it
                                        settings.edit().putBoolean("return_to_normal_in_viewer", it).apply()
                                    },
                                )
                            }
                        }
                        item {
                            SettingsSection("Game AFK") {
                                sessions.filter { it.hostedApps.isNotEmpty() }.forEach { session ->
                                    SettingActionRow(
                                        title = "Save ${session.hostedApps.first().label} as profile",
                                        onClick = { saveSessionAsProfile(session) },
                                    )
                                }
                                gameProfiles.forEach { profile ->
                                    Column(
                                        Modifier.fillMaxWidth().settingsRowSurface(),
                                        verticalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                                    ) {
                                        Text(profile.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${profile.packageName} · ${profile.width}×${profile.height} · " +
                                                listOfNotNull(
                                                    profile.schedule.startTime?.let { "Start $it" },
                                                    profile.schedule.stopTime?.let { "Stop $it" },
                                                    profile.schedule.dailyRestartTime?.let { "Restart $it" },
                                                ).joinToString(" · ").ifBlank { "No scheduled times" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                                            Button(
                                                onClick = {
                                                    if (shizukuState != ShizukuBridge.State.Ready) {
                                                        errorMessage = "Start Shizuku or root access before starting a profile."
                                                    } else {
                                                        scope.launch {
                                                            try {
                                                                activity.startForegroundService(
                                                                    Intent(activity, DisplayKeepAliveService::class.java)
                                                                        .setAction(DisplayKeepAliveService.ACTION_SCHEDULED_TRIGGER)
                                                                        .putExtra(
                                                                            SessionAutoStopScheduler.EXTRA_PROFILE_ID,
                                                                            profile.id,
                                                                        )
                                                                        .putExtra(
                                                                            DisplayKeepAliveService.EXTRA_DISPLAY_ID,
                                                                            -1,
                                                                        )
                                                                        .putExtra(
                                                                            SessionAutoStopScheduler.EXTRA_SCHEDULE_ACTION,
                                                                            ScheduleAction.START.name,
                                                                        ),
                                                                )
                                                                var startedRecord: SavedSession? = null
                                                                for (attempt in 0 until 20) {
                                                                    delay(250)
                                                                    val record = SessionStore.read(activity)
                                                                        .firstOrNull { it.profileId == profile.id }
                                                                    if (record != null) {
                                                                        startedRecord = record
                                                                        break
                                                                    }
                                                                }
                                                                val record = startedRecord
                                                                if (record != null &&
                                                                    sessions.none { it.displayId == record.displayId }
                                                                ) {
                                                                    val app = activity.appCatalog.findApp(profile.packageName)
                                                                        ?: LauncherApp(profile.packageName, profile.name, false)
                                                                    sessions.add(
                                                                        ActiveDisplay(
                                                                            displayId = record.displayId,
                                                                            app = app,
                                                                            width = record.width,
                                                                            height = record.height,
                                                                            density = record.density,
                                                                            startedAt = record.startedAt,
                                                                            saverEnabled = record.saverEnabled,
                                                                            guardSaverEnabled = settings.getBoolean(
                                                                                guardSaverPreferenceKey(record.displayId),
                                                                                false,
                                                                            ),
                                                                            outputIntervalMs = record.outputIntervalMs,
                                                                            hostedApps = record.apps.map { savedApp ->
                                                                                HostedApp(
                                                                                    packageName = savedApp.packageName,
                                                                                    label = savedApp.label,
                                                                                    taskId = savedApp.taskId,
                                                                                    ownedByUser = savedApp.ownedByUser,
                                                                                    launchUri = savedApp.launchUri,
                                                                                    restartPolicy = savedApp.restartPolicy,
                                                                                    profileId = savedApp.profileId,
                                                                                    restartCount = savedApp.restartCount,
                                                                                    lastRestartAt = savedApp.lastRestartAt,
                                                                                    missingSinceAt = savedApp.missingSinceAt,
                                                                                    restartGaveUp = savedApp.restartGaveUp,
                                                                                    muted = savedApp.muted,
                                                                                )
                                                                            },
                                                                            profileId = record.profileId,
                                                                        ),
                                                                    )
                                                                }
                                                            } catch (error: Exception) {
                                                                errorMessage = "Could not start ${profile.name}: ${error.message}"
                                                            }
                                                            if (sessions.none { it.profileId == profile.id }) {
                                                                errorMessage = "The profile did not start. Check Shizuku and the Logs tab."
                                                            }
                                                        }
                                                    }
                                                },
                                                variant = AfkButtonVariant.TONAL,
                                            ) { Text("Start") }
                                            Button(
                                                onClick = { editProfileSchedule(profile) },
                                                variant = AfkButtonVariant.TEXT,
                                            ) { Text("Settings") }
                                            Button(
                                                onClick = {
                                                    scope.launch {
                                                        SessionStore.removeProfile(activity, profile.id)
                                                        gameProfiles.removeAll { it.id == profile.id }
                                                    }
                                                },
                                                variant = AfkButtonVariant.TEXT,
                                            ) { Text("Delete") }
                                        }
                                    }
                                }
                                if (gameProfiles.isEmpty()) {
                                    SettingNote(
                                        "Save a running app session to create a profile. Profile schedules can start, stop, or restart that app.",
                                    )
                                }
                                SettingOptionRow(
                                    title = "Auto-stop session after",
                                    options = listOf("Off", "1 h", "2 h", "4 h", "6 h", "8 h", "12 h"),
                                    selected = if (gameAfkAutoStopHours == 0) "Off" else "$gameAfkAutoStopHours h",
                                    onSelected = { value ->
                                        gameAfkAutoStopHours = value.removeSuffix(" h").toIntOrNull() ?: 0
                                        settings.edit().putInt("game_afk_auto_stop_hours", gameAfkAutoStopHours).apply()
                                        sessions.forEach { persistSession(it.displayId) }
                                    },
                                )
                                SettingToggleRow(
                                    title = "Enable battery, thermal, and network guards",
                                    supporting = "Use a SAFE output-pacing mode at low battery, watch for heat, and alert after 30 seconds offline.",
                                    checked = gameAfkGuardsEnabled,
                                    onCheckedChange = {
                                        gameAfkGuardsEnabled = it
                                        settings.edit().putBoolean("game_afk_guards_enabled", it).apply()
                                    },
                                )
                                SettingOptionRow(
                                    title = "Enable SAFE Saver below",
                                    options = listOf("15%", "20%", "25%", "30%", "40%"),
                                    selected = "$gameAfkSaverBattery%",
                                    onSelected = { value ->
                                        gameAfkSaverBattery = value.removeSuffix("%").toInt()
                                        settings.edit().putInt("game_afk_saver_battery", gameAfkSaverBattery).apply()
                                    },
                                )
                                SettingOptionRow(
                                    title = "Stop below while not charging",
                                    options = listOf("Off", "5%", "10%", "15%"),
                                    selected = if (gameAfkStopLowBattery) "$gameAfkStopBattery%" else "Off",
                                    onSelected = { value ->
                                        gameAfkStopLowBattery = value != "Off"
                                        value.removeSuffix("%").toIntOrNull()?.let { gameAfkStopBattery = it }
                                        settings.edit()
                                            .putBoolean("game_afk_stop_low_battery", gameAfkStopLowBattery)
                                            .putInt("game_afk_stop_battery", gameAfkStopBattery)
                                            .apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Stop sessions at severe thermal status",
                                    supporting = "Off by default; moderate heat enables SAFE Saver and an alert.",
                                    checked = gameAfkStopSevereThermal,
                                    onCheckedChange = {
                                        gameAfkStopSevereThermal = it
                                        settings.edit().putBoolean("game_afk_stop_severe_thermal", it).apply()
                                    },
                                )
                                SettingOptionRow(
                                    title = "Relaunch apps after offline for",
                                    options = listOf("Off", "5 min", "10 min", "30 min", "60 min"),
                                    selected = if (gameAfkOfflineRelaunchMinutes == 0) {
                                        "Off"
                                    } else {
                                        "$gameAfkOfflineRelaunchMinutes min"
                                    },
                                    onSelected = { value ->
                                        gameAfkOfflineRelaunchMinutes =
                                            value.removeSuffix(" min").toIntOrNull() ?: 0
                                        settings.edit()
                                            .putInt("game_afk_offline_relaunch_minutes", gameAfkOfflineRelaunchMinutes)
                                            .apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Reliability boost",
                                    supporting = "Allow background execution and use the active standby bucket; changes are restored when the last session stops.",
                                    checked = reliabilityBoostEnabled,
                                    onCheckedChange = {
                                        reliabilityBoostEnabled = it
                                        settings.edit().putBoolean("game_afk_reliability_boost", it).apply()
                                    },
                                )
                                SettingOptionRow(
                                    title = "Frozen-screen warning",
                                    options = listOf("Off", "5 min", "10 min", "20 min", "30 min"),
                                    selected = if (gameAfkFrozenMinutes == 0) "Off" else "$gameAfkFrozenMinutes min",
                                    onSelected = { value ->
                                        gameAfkFrozenMinutes = value.removeSuffix(" min").toIntOrNull() ?: 0
                                        settings.edit()
                                            .putInt("game_afk_frozen_check_minutes", gameAfkFrozenMinutes)
                                            .apply()
                                    },
                                )
                                SettingOptionRow(
                                    title = "Private snapshots",
                                    options = listOf("Off", "5 min", "10 min", "30 min", "60 min"),
                                    selected = if (gameAfkSnapshotMinutes == 0) "Off" else "$gameAfkSnapshotMinutes min",
                                    onSelected = { value ->
                                        gameAfkSnapshotMinutes = value.removeSuffix(" min").toIntOrNull() ?: 0
                                        settings.edit()
                                            .putInt("game_afk_snapshot_interval_minutes", gameAfkSnapshotMinutes)
                                            .apply()
                                    },
                                )
                                SettingNote(
                                    "Samples and snapshots stay on this device. Static idle screens can trigger frozen warnings.",
                                )
                                SettingLabelRow("Alert types")
                                AfkAlertType.entries.forEach { type ->
                                    val title = when (type) {
                                        AfkAlertType.APP_CRASHED -> "App restarted"
                                        AfkAlertType.RESTART_GAVE_UP -> "Restart limit reached"
                                        AfkAlertType.DISPLAY_LOST -> "Display lost"
                                        AfkAlertType.FROZEN_SCREEN -> "Frozen screen"
                                        AfkAlertType.GUARD_ACTION -> "Guard actions"
                                    }
                                    SettingToggleRow(
                                        title = title,
                                        supporting = "Show notifications for ${title.lowercase()}.",
                                        checked = gameAfkAlertSettings[type] ?: true,
                                        onCheckedChange = { enabled ->
                                            gameAfkAlertSettings[type] = enabled
                                            settings.edit()
                                                .putBoolean("game_afk_alert_${type.name.lowercase()}", enabled)
                                                .apply()
                                        },
                                    )
                                }
                            }
                        }
                        item {
                            SettingsSection("Viewer") {
                                SettingToggleRow(
                                    title = "Hide hosted apps from Recents",
                                    supporting = "Launch virtual-screen apps outside the Recents list.",
                                    checked = pocketHideFromRecents,
                                    onCheckedChange = {
                                        pocketHideFromRecents = it
                                        settings.edit().putBoolean("pocket_hide_from_recents", it).apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Send back gesture to app",
                                    supporting = "Inject Back into the virtual display instead of closing the viewer.",
                                    checked = pocketBackGesture,
                                    onCheckedChange = {
                                        pocketBackGesture = it
                                        settings.edit().putBoolean("pocket_back_gesture", it).apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Suppress automatic keyboard",
                                    supporting = "Keep the virtual display keyboard closed unless requested.",
                                    checked = pocketSuppressKeyboard,
                                    onCheckedChange = {
                                        pocketSuppressKeyboard = it
                                        settings.edit().putBoolean("pocket_suppress_keyboard", it).apply()
                                    },
                                )
                                SettingOptionRow(
                                    title = "Frame-rate cap",
                                    options = listOf("30 fps", "60 fps"),
                                    selected = "$viewerFrameRate fps",
                                    onSelected = {
                                        viewerFrameRate = it.removeSuffix(" fps").toInt()
                                        settings.edit().putInt("viewer_frame_rate", viewerFrameRate).apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Keep screen on while viewing",
                                    supporting = "Prevent the screen from dimming in the viewer.",
                                    checked = keepScreenOn,
                                    onCheckedChange = {
                                        keepScreenOn = it
                                        settings.edit().putBoolean("keep_screen_on", it).apply()
                                    },
                                )
                            }
                        }
                        item {
                            SettingsSection("Keep-alive") {
                                SettingStatusRow(
                                    if (ShizukuBridge.isRootBackend) "Root access" else "Shizuku",
                                    shizukuState == ShizukuBridge.State.Ready,
                                    if (shizukuState == ShizukuBridge.State.Ready) {
                                        "${ShizukuBridge.backendLabel} connected"
                                    } else {
                                        "Needs attention"
                                    },
                                    onAction = ShizukuBridge::requestPermission,
                                )
                                SettingStatusRow(
                                    "Connect with root",
                                    ShizukuBridge.isRootBackend,
                                    if (ShizukuBridge.isRootBackend) "Connected" else "Root authorization required",
                                    onAction = ShizukuBridge::connectAsRoot,
                                )
                                SettingStatusRow(
                                    "Notifications",
                                    notificationGranted,
                                    if (notificationGranted) "Allowed" else "Disabled",
                                    onAction = {
                                        if (Build.VERSION.SDK_INT >= 33) {
                                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            activity.startActivity(
                                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                                    .setData(Uri.parse("package:${activity.packageName}")),
                                            )
                                        }
                                    },
                                )
                                SettingStatusRow(
                                    "Battery optimization",
                                    batteryUnrestricted,
                                    if (batteryUnrestricted) "Unrestricted" else "Optimized",
                                    onAction = {
                                        batterySettingsLauncher.launch(
                                            Intent(
                                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                Uri.parse("package:${activity.packageName}"),
                                            ),
                                        )
                                    },
                                )
                                if (Build.MANUFACTURER.contains("xiaomi", ignoreCase = true)) {
                                    SettingStatusRow(
                                        "Xiaomi Autostart",
                                        autostartDone,
                                        if (autostartDone) "Marked as done" else "Not verified",
                                        actionLabel = "Tips",
                                        onAction = { showBatteryGuide = true },
                                    )
                                }
                                SettingActionRow(
                                    title = "Keep-alive tips",
                                    onClick = { showBatteryGuide = true },
                                )
                            }
                        }
                        item {
                            SettingsSection("Tools") {
                                SettingOptionRow(
                                    title = "VScreen refresh rate",
                                    options = listOf("Auto", "30 Hz", "60 Hz", "90 Hz", "120 Hz", "144 Hz"),
                                    selected = if (pocketRefreshHz == 0) "Auto" else "$pocketRefreshHz Hz",
                                    onSelected = { value ->
                                        pocketRefreshHz = if (value == "Auto") 0 else value.removeSuffix(" Hz").toInt()
                                        settings.edit().putInt("pocket_refresh_hz", pocketRefreshHz).apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Show memory and CPU stats",
                                    supporting = "Display VScreen process metrics when available.",
                                    checked = pocketShowStats,
                                    onCheckedChange = {
                                        pocketShowStats = it
                                        settings.edit().putBoolean("pocket_show_stats", it).apply()
                                    },
                                )
                                SettingToggleRow(
                                    title = "Freeze hosted apps while screen is off",
                                    supporting = "Pause sessions with screen-off behavior on supported devices.",
                                    checked = pocketFreezeWhenOff,
                                    onCheckedChange = {
                                        pocketFreezeWhenOff = it
                                        settings.edit().putBoolean("pocket_freeze_when_off", it).apply()
                                    },
                                )
                                SettingActionRow(
                                    title = if (diagnosticsLoading) "Running diagnostics…" else "Run diagnostics",
                                    enabled = !diagnosticsLoading,
                                    onClick = {
                                        diagnosticsText = ""
                                        diagnosticsChecks = emptyList()
                                        diagnosticFiles = emptyList()
                                        selectedDiagnosticCategory = DiagnosticCategory.DEVICE_INFO
                                        selectedDiagnosticApp = null
                                        showDiagnostics = true
                                    },
                                )
                            }
                        }
                        item {
                            SettingsSection("About") {
                                AfkSegmentedRow(
                                    title = "Version details",
                                    supporting = "$versionText · ${BuildConfig.BUILD_TYPE} · Android ${Build.VERSION.RELEASE}",
                                    shape = RoundedCornerShape(AfkRadii.segmentedInner),
                                    onClick = { showAbout = true },
                                    trailing = {
                                        AfkIcon(
                                            R.drawable.ic_chevron_down,
                                            null,
                                            Modifier.rotate(-90f),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            size = AfkSizes.chevron,
                                        )
                                    },
                                )
                                SettingNote("Licenses and notices")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSaverAppPicker) {
        val activeHostedPackages = sessions.flatMap { session ->
            session.hostedApps.map { it.packageName }
        }.toSet()
        val matchingApps = installedApps.filter { app ->
            val matchesCategory = when (saverAppPickerCategory) {
                "User" -> app.category == InstalledAppCategory.USER
                "System" -> app.category == InstalledAppCategory.SYSTEM
                "Updated system" -> app.category == InstalledAppCategory.UPDATED_SYSTEM
                else -> true
            }
            matchesCategory && (
                saverAppPickerSearch.isBlank() ||
                    app.label.contains(saverAppPickerSearch, ignoreCase = true) ||
                    app.packageName.contains(saverAppPickerSearch, ignoreCase = true)
                )
        }
        Dialog(
            onDismissRequest = { showSaverAppPicker = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.9f),
                shape = RoundedCornerShape(AfkRadii.large),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(
                    Modifier.fillMaxSize().padding(AfkSpacing.x3),
                    verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                ) {
                    Text(
                        if (saverForceStopMode == SaverAppSelectionMode.BLACKLIST) {
                            "Choose apps to force-stop"
                        } else {
                            "Choose apps to keep"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        "Selected: ${saverForceStopDraft.size}. Invert applies only to the currently visible apps.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    AfkSearchField(
                        value = saverAppPickerSearch,
                        onValueChange = { saverAppPickerSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = "Search installed apps",
                        leadingIcon = { AfkIcon(R.drawable.ic_search, null, size = AfkSizes.chevron) },
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                    ) {
                        listOf("All", "User", "System", "Updated system").forEach { category ->
                            FilterChip(
                                selected = saverAppPickerCategory == category,
                                onClick = { saverAppPickerCategory = category },
                                label = { Text(category) },
                            )
                        }
                    }
                    Button(
                        onClick = {
                            saverForceStopDraft = SaverAppPolicyDomain.invertVisibleSelection(
                                saverForceStopDraft,
                                matchingApps.mapTo(mutableSetOf()) { it.packageName },
                            )
                        },
                        variant = AfkButtonVariant.TEXT,
                    ) {
                        Text("Invert visible selection")
                    }
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(AfkSpacing.segmentGap),
                    ) {
                        if (installedApps.isEmpty()) {
                            item { Text("Loading installed apps…") }
                        } else if (matchingApps.isEmpty()) {
                            item { Text("No apps match this filter.") }
                        } else {
                            InstalledAppCategory.values().forEach { category ->
                                val categoryApps = matchingApps.filter { it.category == category }
                                if (categoryApps.isNotEmpty()) {
                                    item(key = "category-${category.name}") {
                                        AfkSectionHeader(
                                            when (category) {
                                                InstalledAppCategory.USER -> "User apps"
                                                InstalledAppCategory.SYSTEM -> "System apps"
                                                InstalledAppCategory.UPDATED_SYSTEM -> "Updated system apps"
                                            },
                                        )
                                    }
                                    items(categoryApps, key = { it.packageName }) { app ->
                                        val checked = app.packageName in saverForceStopDraft
                                        val categoryLabel = when (app.category) {
                                            InstalledAppCategory.USER -> "User app"
                                            InstalledAppCategory.SYSTEM -> "System app"
                                            InstalledAppCategory.UPDATED_SYSTEM -> "Updated system app"
                                        }
                                        val hostedLabel = if (app.packageName in activeHostedPackages) {
                                            " · Running in a session (protected)"
                                        } else {
                                            ""
                                        }
                                        AfkListRow(
                                            title = app.label,
                                            supporting = "$categoryLabel$hostedLabel · ${app.packageName}",
                                            onClick = {
                                                saverForceStopDraft = if (checked) {
                                                    saverForceStopDraft - app.packageName
                                                } else {
                                                    saverForceStopDraft + app.packageName
                                                }
                                            },
                                            trailing = {
                                                Checkbox(
                                                    checked = checked,
                                                    onCheckedChange = { selected ->
                                                        saverForceStopDraft = if (selected) {
                                                            saverForceStopDraft + app.packageName
                                                        } else {
                                                            saverForceStopDraft - app.packageName
                                                        }
                                                    },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        "Force-stopped apps stay stopped after Saver ends. VScreen and apps hosted in active sessions are always protected.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Button(
                            onClick = { showSaverAppPicker = false },
                            variant = AfkButtonVariant.TEXT,
                        ) { Text("Cancel") }
                        Button(
                            onClick = {
                                saverForceStopPackages = saverForceStopDraft.toSet()
                                settings.edit()
                                    .putStringSet("saver_force_stop_packages", saverForceStopPackages)
                                    .apply()
                                showSaverAppPicker = false
                                refreshSaverBackgroundPolicy()
                            },
                        ) { Text("Save") }
                    }
                }
            }
        }
    }

    if (showBatteryGuide) {
        AfkAlertDialog(
            onDismissRequest = { showBatteryGuide = false },
            title = { Text("Xiaomi / HyperOS keep-alive") },
            text = {
                Text("Enable VScreen under Autostart, then set Battery saver to No restrictions.")
            },
            confirmButton = {
                Button(onClick = {
                    showBatteryGuide = false
                    runCatching {
                        batterySettingsLauncher.launch(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${activity.packageName}"),
                            ),
                        )
                    }.onFailure { errorMessage = "Could not open battery settings: ${it.message}" }
                }) { Text("Battery settings") }
            },
            dismissButton = {
                Button(onClick = { showBatteryGuide = false }, variant = AfkButtonVariant.TEXT) { Text("Close") }
            },
        )
    }

    if (resourceUsageDisplayId != null) {
        val usage = remember(resourceUsageJson) {
            runCatching { JSONObject(resourceUsageJson) }.getOrNull()
        }
        val usageApps = usage?.optJSONArray("apps")
        val displayBufferBytes = usage?.optLong("displayBufferBytes", -1L) ?: -1L
        AfkAlertDialog(
            onDismissRequest = { resourceUsageDisplayId = null },
            title = { Text("Session resources") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                ) {
                    if (usage == null) {
                        Text(if (resourceUsageLoading) "Reading resource usage…" else "No resource data available.")
                    } else {
                        val cpu = if (usage.isNull("sessionCpuPercent")) {
                            "Unavailable"
                        } else {
                            "%.1f%%".format(usage.optDouble("sessionCpuPercent"))
                        }
                        val pss = if (usage.isNull("sessionMemoryPssMb")) {
                            "Unavailable"
                        } else {
                            "${usage.optInt("sessionMemoryPssMb")} MiB"
                        }
                        val availableRam = usage.optLong("deviceAvailableRamMb", -1L)
                        val totalRam = usage.optLong("deviceTotalRamMb", -1L)
                        Text("Display ${usage.optInt("displayId")} · ${usage.optInt("width")}×${usage.optInt("height")} " +
                            "at ${usage.optInt("densityDpi")} dpi")
                        Text("Hosted apps CPU: $cpu · combined PSS: $pss")
                        Text(
                            "Estimated display buffers: " +
                                if (displayBufferBytes >= 0L) {
                                    "%.1f MiB".format(displayBufferBytes / (1024.0 * 1024.0))
                                } else {
                                    "Unavailable"
                                },
                        )
                        Text(
                            "Device RAM available: " +
                                if (availableRam >= 0L && totalRam >= 0L) "$availableRam / $totalRam MiB" else "Unavailable",
                        )
                        Text(
                            "Display output: %.1f fps · %.1f consumer wake-ups/s".format(
                                usage.optDouble("framesPerSecond5s"),
                                usage.optDouble("consumerWakeupsPerSecond5s"),
                            ),
                        )
                        Text("Per-app usage", style = MaterialTheme.typography.titleSmall)
                        if (usageApps == null || usageApps.length() == 0) {
                            Text("No hosted app processes were found.")
                        } else {
                            repeat(usageApps.length()) { index ->
                                val app = usageApps.optJSONObject(index) ?: return@repeat
                                val appCpu = if (app.isNull("cpuPercent")) {
                                    "CPU unavailable"
                                } else {
                                    "%.1f%% CPU".format(app.optDouble("cpuPercent"))
                                }
                                val appMemory = if (app.isNull("memoryPssMb")) {
                                    "memory unavailable"
                                } else {
                                    "${app.optInt("memoryPssMb")} MiB PSS"
                                }
                                Text("${app.optString("packageName")} · $appCpu · $appMemory")
                            }
                        }
                        Text(
                            "CPU and PSS are on-demand system snapshots; display-buffer memory is estimated. " +
                                "Device RAM is system-wide, not exclusive to this session.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (resourceUsageLoading) {
                            Text("Refreshing…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { resourceUsageDisplayId = null }) { Text("Close") }
            },
        )
    }

    if (showDiagnostics) {
        ModalBottomSheet(
            onDismissRequest = { showDiagnostics = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = AfkRadii.large, topEnd = AfkRadii.large),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            dragHandle = { BottomSheetDefaults.DragHandle() },
        ) {
            Column(
                Modifier.fillMaxWidth().fillMaxSize().padding(horizontal = AfkSpacing.x4),
                verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
            ) {
                Text("Diagnostics", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Run one category at a time; each category gets its own report in VScreen/Diagnostics.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(selectedDiagnosticApp?.label ?: "No app selected", style = MaterialTheme.typography.titleSmall)
                        Text(
                            selectedDiagnosticApp?.packageName ?: "Choose an app for AFK-specific checks.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        onClick = {
                            diagnosticsAppSearch = ""
                            diagnosticsAppPickerOpen = true
                        },
                        enabled = !diagnosticsLoading,
                    ) { Text("Choose app") }
                }
                Text("Categories", style = MaterialTheme.typography.titleMedium)
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 235.dp),
                    verticalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                ) {
                    items(DiagnosticCategory.entries.toList(), key = { it.name }) { category ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(AfkRadii.segmentedInner))
                                .clickable(enabled = !diagnosticsLoading) {
                                    selectedDiagnosticCategory = category
                                }
                                .padding(horizontal = AfkSpacing.x2, vertical = AfkSpacing.x1),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedDiagnosticCategory == category,
                                onClick = { selectedDiagnosticCategory = category },
                                enabled = !diagnosticsLoading,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(category.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    category.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (selectedDiagnosticCategory == DiagnosticCategory.AFK_SESSION) {
                    Text(
                        "This launches the selected app on a new virtual display and leaves the session running.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                ) {
                    Button(
                        onClick = {
                            scope.launch { runDiagnosticCategories(listOf(selectedDiagnosticCategory)) }
                        },
                        enabled = !diagnosticsLoading &&
                            (!selectedDiagnosticCategory.requiresApp || selectedDiagnosticApp != null),
                        modifier = Modifier.weight(1f),
                    ) { Text("Run category") }
                    Button(
                        onClick = {
                            scope.launch { runDiagnosticCategories(DiagnosticCategory.entries) }
                        },
                        enabled = !diagnosticsLoading && selectedDiagnosticApp != null,
                        modifier = Modifier.weight(1f),
                    ) { Text("Run all · separate reports") }
                }
                if (diagnosticsLoading) {
                    Text(diagnosticsProgress, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
                ) {
                    if (diagnosticsLoading) {
                        items(3) { AfkLoadingRow() }
                    } else {
                        items(diagnosticsChecks, key = { "${it.label}:${it.detail}" }) { result ->
                            val statusColor = when (result.status) {
                                DiagnosticStatus.PASS ->
                                    semanticStatusColor(AppColors.success, AppColors.successOnLightSurface)
                                DiagnosticStatus.FAIL -> MaterialTheme.colorScheme.error
                                DiagnosticStatus.MANUAL, DiagnosticStatus.UNAVAILABLE ->
                                    semanticStatusColor(AppColors.warning, AppColors.warningOnLightSurface)
                                DiagnosticStatus.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            AfkListRow(
                                title = "${result.status}: ${result.label}",
                                supporting = result.detail,
                                leading = { AfkStatusDot(statusColor) },
                            )
                        }
                        items(diagnosticFiles, key = { it }) { path ->
                            Text(
                                "Saved: $path",
                                Modifier.fillMaxWidth().padding(vertical = AfkSpacing.x1),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (diagnosticsText.isNotBlank()) {
                            item {
                                Text(
                                    diagnosticsText,
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(AfkRadii.small))
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .padding(AfkSpacing.x3),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(bottom = AfkSpacing.x4),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = { showDiagnostics = false }, variant = AfkButtonVariant.TEXT) {
                        Text("Close")
                    }
                    Button(onClick = {
                        activity.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("VScreen diagnostics", diagnosticsText))
                        Toast.makeText(activity, "Diagnostics copied", Toast.LENGTH_SHORT).show()
                    }) { Text("Copy logs") }
                }
            }
        }
    }

    if (diagnosticsAppPickerOpen) {
        val matchingApps = apps.filter {
            diagnosticsAppSearch.isBlank() ||
                it.label.contains(diagnosticsAppSearch, ignoreCase = true) ||
                it.packageName.contains(diagnosticsAppSearch, ignoreCase = true)
        }
        AfkAlertDialog(
            onDismissRequest = { diagnosticsAppPickerOpen = false },
            title = { Text("Choose an app") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                    OutlinedTextField(
                        value = diagnosticsAppSearch,
                        onValueChange = { diagnosticsAppSearch = it },
                        label = { Text("Search apps") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = AfkSizes.dialogListMaxHeight),
                    ) {
                        if (matchingApps.isEmpty()) {
                            item {
                                Text(
                                    "No launchable apps match this search.",
                                    Modifier.padding(vertical = AfkSpacing.x3),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        items(matchingApps, key = { it.packageName }) { app ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        selectedDiagnosticApp = app
                                        diagnosticsAppPickerOpen = false
                                    }
                                    .padding(vertical = AfkSpacing.x2),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(app.label)
                                    Text(
                                        app.packageName,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                RadioButton(
                                    selected = selectedDiagnosticApp?.packageName == app.packageName,
                                    onClick = {
                                        selectedDiagnosticApp = app
                                        diagnosticsAppPickerOpen = false
                                    },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { diagnosticsAppPickerOpen = false }) { Text("Cancel") }
            },
        )
    }

    if (showAbout) {
        AfkAlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("About VScreen") },
            text = { Text("Version $versionText") },
            confirmButton = { Button(onClick = { showAbout = false }) { Text("Close") } },
        )
    }
}

@Composable
internal fun semanticStatusColor(
    darkColor: androidx.compose.ui.graphics.Color,
    lightColor: androidx.compose.ui.graphics.Color,
) = if (contrastRatio(darkColor, MaterialTheme.colorScheme.surfaceContainer) >= 4.5) {
    darkColor
} else {
    lightColor
}

private data class SetupItem(val title: String, val action: String, val onAction: () -> Unit)

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
        AfkSectionHeader(title, modifier = Modifier.padding(start = AfkSpacing.x4))
        // Rows draw their own surface with 8 dp corners; clipping the group gives the 20 dp outer corners.
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(AfkRadii.card)),
            verticalArrangement = Arrangement.spacedBy(AfkSpacing.segmentGap),
            content = content,
        )
    }
}

@Composable
private fun Modifier.settingsRowSurface(): Modifier = this
    .clip(RoundedCornerShape(AfkRadii.segmentedInner))
    .background(MaterialTheme.colorScheme.surfaceContainer)
    .padding(horizontal = AfkSpacing.rowHorizontal, vertical = AfkSpacing.rowVertical)

@Composable
private fun SettingNote(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().settingsRowSurface(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun SettingLabelRow(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().settingsRowSurface(),
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
private fun SettingActionRow(
    title: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(AfkRadii.segmentedInner))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = AfkSizes.listRowMinHeight)
            .padding(horizontal = AfkSpacing.rowHorizontal, vertical = AfkSpacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = if (enabled) MaterialTheme.colorScheme.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Three options or fewer stay inline; longer lists show the current value and open a picker. */
@Composable
private fun SettingOptionRow(
    title: String,
    options: List<String>,
    selected: String,
    onSelected: (String) -> Unit,
) {
    if (options.size <= 3) {
        Column(
            Modifier.fillMaxWidth().settingsRowSurface(),
            verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            AfkSegmentedControl(options = options, selected = selected, onSelected = onSelected)
        }
    } else {
        var pickerOpen by remember { mutableStateOf(false) }
        AfkValueRow(
            title = title,
            value = selected,
            shape = RoundedCornerShape(AfkRadii.segmentedInner),
            onClick = { pickerOpen = true },
        )
        if (pickerOpen) {
            AfkAlertDialog(
                onDismissRequest = { pickerOpen = false },
                title = { Text(title) },
                text = {
                    Column(Modifier.selectableGroup()) {
                        options.forEach { option ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .defaultMinSize(minHeight = AfkSizes.buttonHeight)
                                    .selectable(
                                        selected = option == selected,
                                        role = Role.RadioButton,
                                        onClick = {
                                            onSelected(option)
                                            pickerOpen = false
                                        },
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x3),
                            ) {
                                RadioButton(selected = option == selected, onClick = null)
                                Text(option, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { pickerOpen = false }, variant = AfkButtonVariant.TEXT) { Text("Close") }
                },
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    supporting: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    AfkSwitchRow(
        title = title,
        supporting = supporting,
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        shape = RoundedCornerShape(AfkRadii.segmentedInner),
    )
}

@Composable
private fun SettingStatusRow(
    title: String,
    healthy: Boolean,
    status: String,
    actionLabel: String = "Fix",
    onAction: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(AfkRadii.segmentedInner))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .defaultMinSize(minHeight = AfkSizes.listRowMinHeight)
            .padding(horizontal = AfkSpacing.rowHorizontal, vertical = AfkSpacing.rowVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
    ) {
        AfkStatusDot(
            color = if (healthy) {
                semanticStatusColor(AppColors.success, AppColors.successOnLightSurface)
            } else MaterialTheme.colorScheme.error,
        )
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        if (!healthy && onAction != null) {
            Button(onClick = onAction, variant = AfkButtonVariant.TEXT) { Text(actionLabel) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppPickerRow(
    app: LauncherApp,
    catalog: AppCatalogViewModel,
    enabled: Boolean,
    busy: Boolean,
    onStart: () -> Unit,
    shape: androidx.compose.ui.graphics.Shape = segmentShape(0, 1),
    onAdd: (() -> Unit)? = null,
    onLaunchLink: (() -> Unit)? = null,
) {
    var menuOpen by remember(app.packageName) { mutableStateOf(false) }
    val primaryAction = onAdd ?: onStart
    AfkMenuBox(
        expanded = menuOpen,
        onDismissRequest = { menuOpen = false },
        anchor = {
            AfkSegmentedRow(
                title = app.label,
                supporting = app.packageName,
                supportingMono = true,
                shape = shape,
                contentPadding = PaddingValues(
                    horizontal = AfkSpacing.x3 + 2.dp,
                    vertical = AfkSpacing.x2 + 2.dp,
                ),
                leading = { AppIcon(app.packageName, catalog) },
                onClick = primaryAction,
                onLongClick = if (onLaunchLink != null) ({ menuOpen = true }) else null,
                modifier = Modifier.semantics {
                    if (onLaunchLink != null) {
                        customActions = listOf(
                            CustomAccessibilityAction("Launch link…") {
                                onLaunchLink()
                                true
                            },
                        )
                    }
                },
                trailing = {
                    IconButton(enabled = enabled, onClick = primaryAction) {
                        if (busy) {
                            Text("…")
                        } else {
                            AfkIcon(
                                if (onAdd != null) R.drawable.ic_plus else R.drawable.ic_play,
                                contentDescription = if (onAdd != null) {
                                    "Add ${app.label} to a display"
                                } else {
                                    "Start ${app.label}"
                                },
                                tint = MaterialTheme.colorScheme.accentTonalContent,
                            )
                        }
                    }
                },
            )
        },
        menuContent = {
            if (onLaunchLink != null) {
                DropdownMenuItem(
                    text = { Text("Launch link…") },
                    onClick = {
                        menuOpen = false
                        onLaunchLink()
                    },
                )
            }
        },
    )
}

@Composable
internal fun AppIcon(
    packageName: String,
    catalog: AppCatalogViewModel,
    size: androidx.compose.ui.unit.Dp = AfkSizes.appIcon,
) {
    var bitmap by remember(packageName) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(packageName) { bitmap = catalog.loadIcon(packageName) }
    val icon = bitmap
    if (icon == null) {
        Spacer(Modifier.size(size))
    } else {
        Image(
            icon.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.size(size)
                .clip(RoundedCornerShape(AfkRadii.small)),
        )
    }
}
