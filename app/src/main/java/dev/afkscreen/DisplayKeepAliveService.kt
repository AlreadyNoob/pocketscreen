package dev.afkscreen

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class DisplayKeepAliveService : Service() {
    private val sessionIds = linkedSetOf<Int>()
    private val saverSessionIds = linkedSetOf<Int>()
    private val sessionAppCounts = mutableMapOf<Int, Int>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resourceSaverController by lazy { ResourceSaverController(this) }
    private val restartEngine = RestartEngine()
    private val restartPausedUntil = ConcurrentHashMap<Pair<Int, String>, Long>()
    private val monitoringDisplays = ConcurrentHashMap.newKeySet<Int>()
    private val alertRateLimiter = GameAfkAlertRateLimiter()
    private val guardDecisionDomain = GuardDecisionDomain()
    private val guardStates = ConcurrentHashMap<Int, GuardState>()
    private val guardOfflineSince = ConcurrentHashMap<Int, Long>()
    private val thermalCoolingSince = ConcurrentHashMap<Int, Long>()
    private val lastGuardAlertAt = ConcurrentHashMap<Int, Long>()
    private val frameSamplingDisplays = ConcurrentHashMap.newKeySet<Int>()
    private var latestThermalStatus: Int? = null
    private var networkAvailable: Boolean? = null
    private var previouslyCharging: Boolean? = null
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val batteryChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val wasCharging = previouslyCharging
                if (wasCharging == true && !charging) {
                    synchronized(sessionIds) { sessionIds.toList() }.forEach { displayId ->
                        emitAfkAlert(
                            displayId,
                            AfkAlertType.GUARD_ACTION,
                            "Charger unplugged",
                            "The device is no longer charging.",
                            rateLimitMs = 10 * 60_000L,
                        )
                    }
                }
                previouslyCharging = charging
            }
        }
    }
    private var wakeLock: PowerManager.WakeLock? = null

    private val watchdog = object : Runnable {
        override fun run() {
            val ids = synchronized(sessionIds) { sessionIds.toList() }
            if (ids.isNotEmpty()) {
                ids.forEach { id ->
                    if (monitoringDisplays.add(id)) {
                        serviceScope.launch {
                            try {
                                val health = DisplayHealthDomain.classify(ShizukuBridge.isDisplayAlive(id))
                                when (health) {
                                    DisplayHealth.ConfirmedMissing -> emitAfkAlert(
                                        id,
                                        AfkAlertType.DISPLAY_LOST,
                                        "Virtual display lost",
                                        "Display $id is confirmed missing; user action is needed to recreate the session.",
                                    )
                                    DisplayHealth.ConfirmedAlive -> {
                                        try {
                                            monitorHostedApps(id)
                                            evaluateSessionFeatures(id)
                                        } catch (error: Exception) {
                                            if (error is CancellationException) throw error
                                            Log.e(TAG, "Could not monitor hosted apps on display $id", error)
                                            ServiceEventLog.append(
                                                this@DisplayKeepAliveService,
                                                "Could not monitor hosted apps on display $id: ${error.message}",
                                            )
                                        }
                                    }
                                    is DisplayHealth.Unknown -> {
                                        Log.w(TAG, "Watchdog health is unknown for display $id: ${health.reason}")
                                        ServiceEventLog.append(
                                            this@DisplayKeepAliveService,
                                            "Display $id health is unknown because the backend query failed: ${health.reason}",
                                        )
                                    }
                                }
                            } finally {
                                monitoringDisplays.remove(id)
                            }
                        }
                    }
                }
                renewWakeLock()
                updateNotification()
                mainHandler.postDelayed(this, watchdogIntervalMs())
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerGuardObservers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForeground()
        when (intent?.action) {
            ACTION_ADD_SESSION -> {
                val id = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
                if (id >= 0) {
                    synchronized(sessionIds) { sessionIds.add(id) }
                    synchronized(sessionIds) {
                        if (intent.getBooleanExtra(EXTRA_SAVER_ENABLED, false)) saverSessionIds.add(id)
                        else saverSessionIds.remove(id)
                    }
                    serviceScope.launch {
                        SessionStore.read(this@DisplayKeepAliveService)
                            .firstOrNull { it.displayId == id }
                            ?.let { AfkReportStore.begin(this@DisplayKeepAliveService, id, it.startedAt) }
                        scheduleAutoStop(id)
                    }
                    synchronized(sessionAppCounts) {
                        sessionAppCounts[id] = intent.getIntExtra(EXTRA_APP_COUNT, 1).coerceAtLeast(0)
                    }
                    ServiceEventLog.append(this, "Monitoring virtual display $id.")
                    acquireWakeLock()
                    mainHandler.removeCallbacks(watchdog)
                    mainHandler.post(watchdog)
                }
            }
            ACTION_UPDATE_SESSION -> {
                val id = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
                if (id >= 0) {
                    synchronized(sessionAppCounts) {
                        sessionAppCounts[id] = intent.getIntExtra(EXTRA_APP_COUNT, 0).coerceAtLeast(0)
                    }
                    synchronized(sessionIds) {
                        if (intent.getBooleanExtra(EXTRA_SAVER_ENABLED, false)) saverSessionIds.add(id)
                        else saverSessionIds.remove(id)
                    }
                    serviceScope.launch { scheduleAutoStop(id) }
                }
            }
            ACTION_PAUSE_RESTARTS -> {
                val displayId = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
                val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
                if (displayId >= 0 && LaunchLinkDomain.validatePackageName(packageName)) {
                    restartPausedUntil[displayId to packageName] =
                        System.currentTimeMillis() + MANUAL_RESTART_PAUSE_MS
                } else {
                    ServiceEventLog.append(this, "Ignored invalid automatic-restart pause request.")
                }
            }
            ACTION_RESTART_APP -> {
                val displayId = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
                val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
                if (displayId >= 0 && LaunchLinkDomain.validatePackageName(packageName)) {
                    serviceScope.launch {
                        pauseAutomaticRestart(this@DisplayKeepAliveService, displayId, packageName)
                        val app = SessionStore.read(this@DisplayKeepAliveService)
                            .firstOrNull { it.displayId == displayId }
                            ?.apps?.firstOrNull { it.packageName == packageName }
                        ShizukuBridge.launchPackageOnDisplay(displayId, packageName, app?.launchUri)
                            .onSuccess {
                                ServiceEventLog.append(
                                    this@DisplayKeepAliveService,
                                    "Alert action restarted $packageName on display $displayId.",
                                )
                            }
                            .onFailure {
                                ServiceEventLog.append(
                                    this@DisplayKeepAliveService,
                                    "Alert restart failed for $packageName: ${it.message}",
                                )
                            }
                    }
                } else {
                    ServiceEventLog.append(this, "Ignored invalid alert restart request.")
                }
            }
            ACTION_SCHEDULED_TRIGGER -> {
                val profileId = intent.getStringExtra(SessionAutoStopScheduler.EXTRA_PROFILE_ID)
                val displayId = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
                val action = intent.getStringExtra(SessionAutoStopScheduler.EXTRA_SCHEDULE_ACTION)
                    ?.let { runCatching { ScheduleAction.valueOf(it) }.getOrNull() }
                if (profileId == null || action == null) {
                    ServiceEventLog.append(this, "Ignored invalid scheduled profile trigger.")
                    finishIfIdle()
                } else {
                    serviceScope.launch { handleScheduledTrigger(profileId, displayId, action) }
                }
            }
            ACTION_STOP_SESSION -> {
                val id = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
                stopSession(id)
            }
            ACTION_STOP_ALL -> {
                serviceScope.launch {
                    val ids = (
                        synchronized(sessionIds) { sessionIds.toSet() } +
                            SessionStore.read(this@DisplayKeepAliveService).map { it.displayId }
                        ).toList()
                    synchronized(sessionIds) { sessionIds.addAll(ids) }
                    synchronized(sessionAppCounts) {
                        ids.forEach { sessionAppCounts.putIfAbsent(it, 0) }
                    }
                    val failed = mutableListOf<Int>()
                    ids.forEach { id ->
                        stopDisplayAndForget(id).onFailure {
                            failed += id
                            Log.e(TAG, "Could not stop display $id", it)
                        }
                    }
                    if (failed.isEmpty()) {
                        ServiceEventLog.append(this@DisplayKeepAliveService, "Stopped all hosted display sessions.")
                    } else {
                        ServiceEventLog.append(
                            this@DisplayKeepAliveService,
                            "Could not stop display(s) ${failed.joinToString()}; sessions remain tracked for retry.",
                        )
                    }
                    finishIfIdle()
                    mainHandler.post { updateNotification() }
                }
            }
        }
        updateNotification()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        unregisterGuardObservers()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerGuardObservers() {
        try {
            registerReceiver(batteryChangedReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (error: Exception) {
            ServiceEventLog.append(this, "Battery guard listener could not start: ${error.message}")
        }
        try {
            val powerManager = getSystemService(PowerManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && powerManager != null) {
                thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
                    latestThermalStatus = status
                }.also { powerManager.addThermalStatusListener(mainExecutor, it) }
                latestThermalStatus = powerManager.currentThermalStatus
            }
        } catch (error: Exception) {
            ServiceEventLog.append(this, "Thermal status listener could not start: ${error.message}")
        }
        try {
            val manager = getSystemService(ConnectivityManager::class.java)
            if (manager != null) {
                networkCallback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        networkAvailable = true
                    }

                    override fun onLost(network: Network) {
                        networkAvailable = isNetworkCurrentlyAvailable()
                    }
                }.also(manager::registerDefaultNetworkCallback)
                networkAvailable = isNetworkCurrentlyAvailable()
            }
        } catch (error: Exception) {
            ServiceEventLog.append(this, "Network guard listener could not start: ${error.message}")
        }
    }

    private fun unregisterGuardObservers() {
        runCatching { unregisterReceiver(batteryChangedReceiver) }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                thermalListener?.let {
                    getSystemService(PowerManager::class.java)?.removeThermalStatusListener(it)
                }
            }
        }
        runCatching {
            networkCallback?.let { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        }
        thermalListener = null
        networkCallback = null
    }

    private fun stopSession(displayId: Int) {
        if (displayId < 0) return
        serviceScope.launch {
            stopDisplayAndForget(displayId)
                .onFailure {
                    Log.e(TAG, "Could not stop display $displayId", it)
                    ServiceEventLog.append(
                        this@DisplayKeepAliveService,
                        "Could not stop display $displayId; it remains tracked: ${it.message}",
                    )
                }
            finishIfIdle()
            mainHandler.post { updateNotification() }
        }
    }

    private suspend fun monitorHostedApps(displayId: Int) {
        val saved = SessionStore.read(this).firstOrNull { it.displayId == displayId } ?: return
        val settings = getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE)
        val maintenance = settings.getBoolean("maintenance_$displayId", false) ||
            saved.profileId?.let { settings.getBoolean("maintenance_profile_$it", false) } == true
        val tasks = ShizukuBridge.getRunningTasks(displayId).getOrElse {
            ServiceEventLog.append(this, "Could not inspect hosted apps on display $displayId: ${it.message}")
            return
        }
        val profiles = SessionStore.readProfiles(this)
        saved.apps.forEach { app ->
            val profile = profiles.firstOrNull { it.id == app.profileId }
            val boostEnabled = profile?.reliabilityBoost
                ?: getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE).getBoolean("game_afk_reliability_boost", true)
            if (boostEnabled && !app.ownedByUser) {
                GameAfkPackageStateStore.applyReliabilityBoost(this, app.packageName)
                    .onFailure {
                        ServiceEventLog.append(
                            this,
                            "Reliability boost could not be applied for ${app.packageName}: ${it.message}",
                        )
                    }
            } else if (!boostEnabled || app.ownedByUser) {
                GameAfkPackageStateStore.restoreReliabilityBoost(this, app.packageName)
            }
            if (app.ownedByUser && GameAfkPackageStateStore.isMuted(this, app.packageName)) {
                GameAfkPackageStateStore.setMuted(this, app.packageName, false)
            }
        }
        if (maintenance) return
        val now = System.currentTimeMillis()
        val launches = mutableListOf<SavedHostedApp>()
        var changed = false
        val apps = saved.apps.map { app ->
            val isRunning = tasks.any { it.packageName == app.packageName }
            val profile = profiles.firstOrNull { it.id == app.profileId }
            val decision = restartEngine.decide(
                RestartObservation(
                    policy = app.restartPolicy,
                    ownedByUser = app.ownedByUser,
                    isRunning = isRunning,
                    restartCount = app.restartCount,
                    maxRestartAttempts = profile?.maxRestartAttempts ?: 5,
                    sessionStartedAtMs = saved.startedAt,
                    lastRestartAtMs = app.lastRestartAt,
                    missingSinceAtMs = app.missingSinceAt,
                    pauseUntilMs = restartPausedUntil[displayId to app.packageName],
                ),
            )
            ServiceEventLog.append(
                this,
                "Restart decision display=$displayId package=${app.packageName}: $decision",
            )
            when (decision) {
                is RestartDecision.Wait -> app.copy(missingSinceAt = decision.missingSinceAtMs)
                is RestartDecision.Relaunch -> app.copy(
                    restartCount = decision.attemptNumber,
                    lastRestartAt = now,
                    missingSinceAt = null,
                    restartGaveUp = false,
                ).also { launches += it }
                is RestartDecision.AttemptsExhausted -> {
                    if (app.restartGaveUp) {
                        app
                    } else {
                        notifyRestartLimitReached(displayId, app)
                        app.copy(restartGaveUp = true)
                    }
                }
                is RestartDecision.ResetAttempts -> app.copy(
                    restartCount = 0,
                    lastRestartAt = null,
                    missingSinceAt = null,
                    restartGaveUp = false,
                )
                is RestartDecision.Suppressed -> when {
                    isRunning && app.missingSinceAt != null ->
                        app.copy(missingSinceAt = null, restartGaveUp = false)
                    isRunning && app.restartGaveUp -> app.copy(restartGaveUp = false)
                    !isRunning && app.ownedByUser -> app.copy(missingSinceAt = null)
                    else -> app
                }
            }.also { updated -> if (updated != app) changed = true }
        }
        if (changed) SessionStore.save(this, saved.copy(apps = apps))

        launches.forEach { app ->
            if (!LaunchLinkDomain.validatePackageName(app.packageName)) {
                ServiceEventLog.append(this, "Restart skipped for invalid package name ${app.packageName}.")
                return@forEach
            }
            ShizukuBridge.launchPackageOnDisplay(displayId, app.packageName, app.launchUri)
                .onSuccess {
                    val resourceSettings = profiles.firstOrNull { it.id == app.profileId }?.resourceSaver
                        ?: ResourceSaverSettings()
                    resourceSaverController.onGameRestarted(app.packageName, resourceSettings)
                    updateReportCounters(displayId, restartDelta = 1, crashDelta = 1)
                    emitAfkAlert(
                        displayId,
                        AfkAlertType.APP_CRASHED,
                        "App restarted",
                        "${app.label} was missing and has been restarted.",
                        app.packageName,
                    )
                    ServiceEventLog.append(
                        this,
                        "Restarted ${app.packageName} on display $displayId (attempt ${app.restartCount}).",
                    )
                }
                .onFailure {
                    ServiceEventLog.append(
                        this,
                        "Restart attempt ${app.restartCount} for ${app.packageName} on display $displayId failed: ${it.message}",
                    )
                }
        }
    }

    private data class BatteryState(
                val percent: Int?,
                val charging: Boolean,
                val temperatureC: Float?,
        )

    private suspend fun evaluateSessionFeatures(displayId: Int) {
                val saved = SessionStore.read(this).firstOrNull { it.displayId == displayId } ?: return
                val profiles = SessionStore.readProfiles(this)
                val profile = saved.profileId?.let { profileId -> profiles.firstOrNull { it.id == profileId } }
                val resourceApps = saved.apps.filterNot { it.ownedByUser }.distinctBy { it.packageName }.map { app ->
                    val appProfile = profiles.firstOrNull { it.id == (app.profileId ?: saved.profileId) }
                    app to (appProfile?.resourceSaver ?: ResourceSaverSettings())
                }
                val needsCompaction = resourceApps.any { (_, settings) ->
                    settings.compactionEnabled && settings.compactionIntervalMinutes > 0
                }
                val viewerOpen = if (needsCompaction) {
                    ShizukuBridge.getPerformanceMetrics(displayId).getOrNull()
                        ?.let {
                            runCatching { org.json.JSONObject(it).optBoolean("viewerAttached", true) }
                                .getOrDefault(true)
                        }
                        ?: true
                } else {
                    false
                }
                val deviceInUse = getSystemService(PowerManager::class.java)?.isInteractive ?: true
                resourceApps.forEach { (app, resourceSettings) ->
                    resourceSaverController.startSession(displayId, app.packageName, resourceSettings)
                    resourceSaverController.tickSession(
                        displayId = displayId,
                        packageName = app.packageName,
                        settings = resourceSettings,
                        saverEnabled = saved.saverEnabled,
                        viewerOpen = viewerOpen,
                        deviceInUse = deviceInUse,
                    )
                }
                val preferences = getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE)
                val guards = profile?.guards ?: GameGuardSettings(
                    saverBatteryPercent = preferences.getInt("game_afk_saver_battery", 25).coerceIn(1, 100),
                    stopBatteryPercent = preferences.getInt("game_afk_stop_battery", 10).coerceIn(0, 99),
                    stopAtLowBattery = preferences.getBoolean("game_afk_stop_low_battery", true),
                    thermalSaverStatus = preferences.getInt("game_afk_thermal_saver_status", 2).coerceIn(1, 6),
                    stopAtSevereThermal = preferences.getBoolean("game_afk_stop_severe_thermal", false),
                    offlineAlertSeconds = preferences.getInt("game_afk_offline_alert_seconds", 30).coerceIn(5, 600),
                    relaunchAfterOfflineMinutes = preferences.getInt("game_afk_offline_relaunch_minutes", 0).coerceIn(0, 1440),
                )
                val battery = readBatteryState()
                val available = networkAvailable ?: isNetworkCurrentlyAvailable()
                networkAvailable = available
                val now = System.currentTimeMillis()
                val wasOffline = guardOfflineSince.containsKey(displayId)
                if (available == true && wasOffline) {
                    ServiceEventLog.append(this, "Network recovered for virtual display $displayId.")
                }
                val offlineSince = if (available == false) guardOfflineSince[displayId] ?: now else null
                if (available == false && !wasOffline) {
                    updateReportCounters(displayId, networkOutageDelta = 1)
                }
                if (offlineSince != null) guardOfflineSince[displayId] = offlineSince else guardOfflineSince.remove(displayId)
                val previousState = guardStates[displayId] ?: GuardState.NORMAL
                val snapshot = GuardSnapshot(
                    batteryPercent = battery.percent,
                    batteryIsCharging = battery.charging,
                    batteryTemperatureC = battery.temperatureC,
                    thermalStatus = latestThermalStatus,
                    networkAvailable = available,
                )
                val decision = if (preferences.getBoolean("game_afk_guards_enabled", true)) {
                    guardDecisionDomain.decide(
                        previousState = previousState,
                        snapshot = snapshot,
                        config = guards,
                        previousEventAtMs = lastGuardAlertAt[displayId] ?: 0L,
                        coolingSinceAtMs = thermalCoolingSince[displayId],
                        networkOfflineSinceAtMs = offlineSince,
                    )
                } else {
                    GuardDecision(GuardState.NORMAL, "guards disabled")
                }
                guardStates[displayId] = decision.state
                decision.coolingSinceAtMs?.let { thermalCoolingSince[displayId] = it }
                    ?: thermalCoolingSince.remove(displayId)
                decision.networkOfflineSinceAtMs?.let { guardOfflineSince[displayId] = it }
                    ?: guardOfflineSince.remove(displayId)

                if (decision.shouldAlert) {
                    updateReportCounters(displayId, guardEventDelta = 1)
                    lastGuardAlertAt[displayId] = now
                    emitAfkAlert(
                        displayId,
                        AfkAlertType.GUARD_ACTION,
                        "AFK guard action",
                        decision.reason,
                        saved.apps.firstOrNull()?.packageName,
                    )
                }
                val guardSaverKey = guardSaverPreferenceKey(displayId)
                val guardSaverManuallyDisabledKey = guardSaverManuallyDisabledPreferenceKey(displayId)
                val guardForcedSaver = preferences.getBoolean(guardSaverKey, false)
                when (decision.state) {
                    GuardState.STOPPED -> {
                        updateAfkReport(displayId, saved, battery)
                        emitAfkAlert(
                            displayId,
                            AfkAlertType.GUARD_ACTION,
                            "Session stopped by guard",
                            decision.reason,
                            saved.apps.firstOrNull()?.packageName,
                        )
                        stopDisplayAndForget(displayId)
                        finishIfIdle()
                        mainHandler.post { updateNotification() }
                        return
                    }
                    GuardState.SAFE_SAVER -> {
                        val manuallyDisabled = preferences.getBoolean(guardSaverManuallyDisabledKey, false)
                        if (manuallyDisabled) {
                            val guardSaverTracked = guardForcedSaver ||
                                synchronized(sessionIds) { displayId in saverSessionIds }
                            if (guardSaverTracked) {
                                ShizukuBridge.setSaverOutputPacing(displayId, false, saved.outputIntervalMs)
                                    .onSuccess {
                                        preferences.edit().remove(guardSaverKey).apply()
                                        synchronized(sessionIds) { saverSessionIds.remove(displayId) }
                                        ServiceEventLog.append(this, "Guard Saver remains manually disabled for display $displayId.")
                                    }
                                    .onFailure {
                                        ServiceEventLog.append(this, "Could not keep Guard Saver disabled for display $displayId: ${it.message}")
                                    }
                            }
                        } else if (
                            shouldApplyGuardSaver(decision.state, saved.saverEnabled, manuallyDisabled) &&
                            (!guardForcedSaver || !synchronized(sessionIds) { displayId in saverSessionIds })
                        ) {
                            val interval = preferences.getInt("saver_output_interval_ms", 1_000)
                            ShizukuBridge.setSaverOutputPacing(displayId, true, SaverDomain.normalizedInterval(interval))
                                .onSuccess {
                                    preferences.edit().putBoolean(guardSaverKey, true).apply()
                                    synchronized(sessionIds) { saverSessionIds.add(displayId) }
                                    ServiceEventLog.append(this, "Guard enabled safe Saver for display $displayId: ${decision.reason}")
                                }
                                .onFailure {
                                    ServiceEventLog.append(this, "Guard could not enable safe Saver for display $displayId: ${it.message}")
                                }
                        }
                    }
                    GuardState.NORMAL -> {
                        preferences.edit().remove(guardSaverManuallyDisabledKey).apply()
                        if (guardForcedSaver && saved.saverEnabled) {
                            preferences.edit().remove(guardSaverKey).apply()
                            ServiceEventLog.append(this, "Guard cleared its Saver marker; user Saver remains enabled on display $displayId.")
                        } else if (guardForcedSaver) {
                            ShizukuBridge.setSaverOutputPacing(displayId, false, saved.outputIntervalMs)
                                .onSuccess {
                                    preferences.edit().remove(guardSaverKey).apply()
                                    synchronized(sessionIds) { saverSessionIds.remove(displayId) }
                                    ServiceEventLog.append(this, "Guard restored normal output for display $displayId.")
                                }
                                .onFailure {
                                    ServiceEventLog.append(this, "Guard could not restore normal output for display $displayId: ${it.message}")
                                }
                        }
                    }
                }

                val offlineSinceMs = guardOfflineSince[displayId]
                if (offlineSinceMs != null && guards.relaunchAfterOfflineMinutes > 0 &&
                    now - offlineSinceMs >= guards.relaunchAfterOfflineMinutes * 60_000L
                ) {
                    val relaunchKey = "game_afk_offline_relaunch_at_$displayId"
                    val lastRelaunch = preferences.getLong(relaunchKey, 0L)
                    if (now - lastRelaunch >= 15 * 60_000L) {
                        val tasks = ShizukuBridge.getRunningTasks(displayId).getOrElse {
                            ServiceEventLog.append(this, "Offline relaunch skipped; could not inspect display $displayId: ${it.message}")
                            emptyList()
                        }
                        saved.apps.filterNot { it.ownedByUser }.forEach { app ->
                            restartPausedUntil[displayId to app.packageName] = now + MANUAL_RESTART_PAUSE_MS
                            val task = tasks.firstOrNull { it.packageName == app.packageName }
                            if (task != null && ShizukuBridge.removeTask(displayId, task.taskId).isFailure) {
                                ServiceEventLog.append(this, "Offline relaunch skipped for ${app.packageName}; task close failed.")
                                return@forEach
                            }
                            ShizukuBridge.launchPackageOnDisplay(displayId, app.packageName, app.launchUri)
                                .onSuccess {
                                    val resourceSettings = profiles.firstOrNull {
                                        it.id == (app.profileId ?: saved.profileId)
                                    }?.resourceSaver ?: ResourceSaverSettings()
                                    resourceSaverController.onGameRestarted(app.packageName, resourceSettings)
                                    updateReportCounters(displayId, restartDelta = 1)
                                }
                                .onFailure {
                                    ServiceEventLog.append(this, "Offline relaunch failed for ${app.packageName}: ${it.message}")
                                }
                        }
                        preferences.edit().putLong(relaunchKey, now).apply()
                        ServiceEventLog.append(this, "Offline guard requested app relaunch on display $displayId.")
                    }
                }

                updateFrameFeatures(displayId, saved, profile)
                updateAfkReport(displayId, saved, battery)
        }

    private fun readBatteryState(): BatteryState {
                val intent = try {
                    registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                } catch (error: Exception) {
                    ServiceEventLog.append(this, "Could not read battery state: ${error.message}")
                    null
                } ?: return BatteryState(null, false, null)
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
                    .takeIf { it >= 0 }?.div(10f)
                return BatteryState(percent, charging, temperature)
        }

    private fun isNetworkCurrentlyAvailable(): Boolean? {
                return try {
                    val manager = getSystemService(ConnectivityManager::class.java) ?: return null
                    val network = manager.activeNetwork ?: return false
                    manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                } catch (error: Exception) {
                    ServiceEventLog.append(this, "Could not inspect network availability: ${error.message}")
                    null
                }
        }

    private suspend fun updateFrameFeatures(displayId: Int, saved: SavedSession, profile: GameProfile?) {
                val preferences = getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE)
                val frozenMinutes = profile?.frozenCheckMinutes
                    ?: preferences.getInt("game_afk_frozen_check_minutes", 0)
                val snapshotMinutes = profile?.snapshotIntervalMinutes
                    ?: preferences.getInt("game_afk_snapshot_interval_minutes", 0)
                val shouldSample = frozenMinutes > 0 || snapshotMinutes > 0
                if (shouldSample && frameSamplingDisplays.add(displayId)) {
                    ShizukuBridge.setFrameSamplingEnabled(
                        displayId,
                        true,
                        getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE).getInt("game_afk_sample_long_side", 480),
                    ).onFailure {
                        frameSamplingDisplays.remove(displayId)
                        ServiceEventLog.append(this, "Frame sampling could not start for display $displayId: ${it.message}")
                    }
                } else if (!shouldSample && frameSamplingDisplays.remove(displayId)) {
                    ShizukuBridge.setFrameSamplingEnabled(displayId, false, 480)
                }

                if (!shouldSample) return
                val sample = ShizukuBridge.getLatestFrameSample(displayId).getOrElse {
                    ServiceEventLog.append(this, "Cached frame sample unavailable for display $displayId: ${it.message}")
                    return
                }
                if (sample.isEmpty()) return

                if (frozenMinutes > 0) {
                    val changedAt = ShizukuBridge.getFrameChangeTimestamp(displayId).getOrNull() ?: 0L
                    val nowElapsed = android.os.SystemClock.elapsedRealtime()
                    val alertKey = "game_afk_frozen_alert_at_$displayId"
                    val lastAlert = preferences.getLong(alertKey, 0L)
                    if (FrozenFrameDomain.shouldAlertFrozen(
                            enabled = true,
                            lastChangedAtMs = changedAt,
                            nowMs = nowElapsed,
                            frozenForMs = frozenMinutes * 60_000L,
                            lastAlertAtMs = lastAlert,
                            cooldownMs = 30 * 60_000L,
                        )
                    ) {
                        preferences.edit().putLong(alertKey, nowElapsed).apply()
                        emitAfkAlert(
                            displayId,
                            AfkAlertType.FROZEN_SCREEN,
                            "Screen may be frozen",
                            "The display has shown no meaningful frame changes for $frozenMinutes minutes. Static idle screens can be normal.",
                            saved.apps.firstOrNull()?.packageName,
                        )
                    }
                }

                if (snapshotMinutes > 0) {
                    val snapshotKey = "game_afk_last_snapshot_at_$displayId"
                    val now = System.currentTimeMillis()
                    val lastSaved = preferences.getLong(snapshotKey, 0L)
                    if (now - lastSaved >= snapshotMinutes * 60_000L) {
                        SnapshotStore.save(this, displayId, sample, now).onSuccess {
                            preferences.edit().putLong(snapshotKey, now).apply()
                            ServiceEventLog.append(this, "Saved private AFK snapshot for display $displayId.")
                        }.onFailure {
                            ServiceEventLog.append(this, "Could not save snapshot for display $displayId: ${it.message}")
                        }
                    }
                }
        }

    private fun updateAfkReport(displayId: Int, session: SavedSession, battery: BatteryState) {
                AfkReportStore.begin(this, displayId, session.startedAt)
                val previous = AfkReportStore.read(this, displayId) ?: SessionMetricsDomain.SessionSnapshot()
                val now = System.currentTimeMillis()
                val longestStable = session.apps.maxOfOrNull { app ->
                    now - (app.lastRestartAt ?: session.startedAt)
                } ?: previous.longestStableMs
                val temperature = battery.temperatureC
                val report = previous.copy(
                    uptimeMs = maxOf(previous.uptimeMs, now - session.startedAt),
                    restarts = maxOf(previous.restarts, session.apps.sumOf { it.restartCount }),
                    longestStableMs = maxOf(previous.longestStableMs, longestStable),
                    batteryStart = previous.batteryStart ?: battery.percent,
                    batteryEnd = battery.percent ?: previous.batteryEnd,
                    maxTemperatureC = temperature?.let { maxOf(previous.maxTemperatureC ?: it, it) }
                        ?: previous.maxTemperatureC,
                )
                AfkReportStore.save(this, displayId, report)
    }

    private fun updateReportCounters(
                displayId: Int,
                restartDelta: Int = 0,
                crashDelta: Int = 0,
                guardEventDelta: Int = 0,
                networkOutageDelta: Int = 0,
    ) {
                val previous = AfkReportStore.read(this, displayId) ?: SessionMetricsDomain.SessionSnapshot()
                AfkReportStore.save(
                    this,
                    displayId,
                    previous.copy(
                        restarts = previous.restarts + restartDelta,
                        crashes = previous.crashes + crashDelta,
                        guardEvents = previous.guardEvents + guardEventDelta,
                        networkOutages = previous.networkOutages + networkOutageDelta,
                    ),
                )
    }

    private fun notifyRestartLimitReached(displayId: Int, app: SavedHostedApp) {
        val message = "Stopped restarting ${app.label} after ${app.restartCount} unsuccessful attempt(s)."
        emitAfkAlert(
            displayId = displayId,
            type = AfkAlertType.RESTART_GAVE_UP,
            title = "Game restart limit reached",
            message = message,
            packageName = app.packageName,
            notificationId = RESTART_LIMIT_NOTIFICATION_ID +
                (displayId * 31 + app.packageName.hashCode()).and(Int.MAX_VALUE),
        )
    }

    private fun emitAfkAlert(
        displayId: Int,
        type: AfkAlertType,
        title: String,
        message: String,
        packageName: String? = null,
        notificationId: Int = (displayId * 97 + type.ordinal * 31 + (packageName?.hashCode() ?: 0)).and(Int.MAX_VALUE),
        rateLimitMs: Long = 60_000L,
    ) {
        val alertKey = "game_afk_alert_${type.name.lowercase()}"
        if (!getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE).getBoolean(alertKey, true)) return
        val event = AfkAlertEvent(
            type = type,
            displayId = displayId,
            packageName = packageName,
            title = title,
            message = message,
        )
        if (!alertRateLimiter.shouldEmit(event, rateLimitMs)) {
            return
        }
        ServiceEventLog.append(this, message)
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                getSystemService(NotificationManager::class.java).createNotificationChannel(
                    NotificationChannel(ALERT_CHANNEL_ID, "AFK alerts", NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
            val stopIntent = stopSessionPendingIntent(displayId)
            val openIntent = viewerPendingIntent(displayId)
            val restartIntent = packageName?.let { restartAppPendingIntent(displayId, it) } ?: openIntent
            val notification = Notification.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle(title)
                .setContentText(message)
                .setAutoCancel(true)
                .setContentIntent(openIntent)
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(this, android.R.drawable.ic_menu_view),
                        "Open",
                        openIntent,
                    ).build(),
                )
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                        "Stop session",
                        stopIntent,
                    ).build(),
                )
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(this, android.R.drawable.ic_popup_sync),
                        "Restart app",
                        restartIntent,
                    ).build(),
                )
                .build()
            getSystemService(NotificationManager::class.java).notify(notificationId, notification)
        } catch (error: Exception) {
            Log.e(TAG, "Could not emit AFK alert for display $displayId", error)
            ServiceEventLog.append(this, "Could not show AFK alert: ${error.message}")
        }
    }

    private suspend fun stopDisplayAndForget(displayId: Int): Result<Unit> {
        return try {
            val service = ShizukuBridge.displayService
                ?: throw IllegalStateException("Privileged display service is disconnected.")
            if (service.activeDisplayIds.contains(displayId)) service.stopDisplay(displayId)
            SessionAutoStopScheduler.cancel(this, displayId)
            val savedSession = SessionStore.read(this).firstOrNull { it.displayId == displayId }
            savedSession?.let { updateAfkReport(displayId, it, readBatteryState()) }
            val stoppedPackages = savedSession
                ?.apps.orEmpty()
                .map { it.packageName }
                .toSet()
            resourceSaverController.stopSession(displayId, stoppedPackages)
            val report = AfkReportStore.read(this, displayId)
            SessionStore.remove(this, displayId)
            getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE).edit()
                .remove(guardSaverPreferenceKey(displayId))
                .remove(guardSaverManuallyDisabledPreferenceKey(displayId))
                .apply()
            guardStates.remove(displayId)
            guardOfflineSince.remove(displayId)
            thermalCoolingSince.remove(displayId)
            lastGuardAlertAt.remove(displayId)
            synchronized(sessionIds) { sessionIds.remove(displayId) }
            synchronized(sessionIds) { saverSessionIds.remove(displayId) }
            synchronized(sessionAppCounts) { sessionAppCounts.remove(displayId) }
            restorePackagesNoLongerHosted(stoppedPackages)
            report?.let { notifySessionSummary(displayId, it) }
            ServiceEventLog.append(this, "Stopped virtual display $displayId.")
            Result.success(Unit)
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    private fun notifySessionSummary(displayId: Int, report: SessionMetricsDomain.SessionSnapshot) {
            try {
                if (Build.VERSION.SDK_INT >= 26) {
                    getSystemService(NotificationManager::class.java).createNotificationChannel(
                        NotificationChannel(ALERT_CHANNEL_ID, "AFK alerts", NotificationManager.IMPORTANCE_DEFAULT),
                    )
                }
                val intent = Intent(this, AfkHistoryActivity::class.java)
                    .putExtra(AfkHistoryActivity.EXTRA_DISPLAY_ID, displayId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    displayId + 500,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = Notification.Builder(this, ALERT_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_menu_view)
                    .setContentTitle("AFK session summary")
                    .setContentText(
                        "${report.uptimeMs / 60_000} min · ${report.restarts} restarts · " +
                            "${report.guardEvents} guard events",
                    )
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .build()
                getSystemService(NotificationManager::class.java)
                    .notify(REPORT_NOTIFICATION_ID + displayId, notification)
            } catch (error: Exception) {
                Log.e(TAG, "Could not show session summary for display $displayId", error)
                ServiceEventLog.append(this, "Could not show AFK report notification: ${error.message}")
            }
        }

    private suspend fun scheduleAutoStop(displayId: Int) {
            val saved = SessionStore.read(this).firstOrNull { it.displayId == displayId } ?: return
            val profile = saved.profileId?.let { profileId ->
                SessionStore.readProfiles(this).firstOrNull { it.id == profileId }
            }
            if (profile != null) {
                runCatching { SessionAutoStopScheduler.scheduleProfile(this, profile) }
                    .onFailure {
                        ServiceEventLog.append(this, "Could not register profile schedule ${profile.name}: ${it.message}")
                    }
            }
            val globalHours = getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE)
                .getInt("game_afk_auto_stop_hours", 0)
            val hours = (profile?.schedule?.autoStopAfterHours?.takeIf { it > 0 } ?: globalHours)
                .coerceIn(0, 12)
            try {
                if (hours == 0) {
                    SessionAutoStopScheduler.cancel(this, displayId)
                } else {
                    SessionAutoStopScheduler.schedule(
                        this,
                        displayId,
                        saved.startedAt + hours * 60 * 60_000L,
                    )
                    ServiceEventLog.append(this, "Scheduled auto-stop for display $displayId after $hours hour(s).")
                }
            } catch (error: Exception) {
                ServiceEventLog.append(this, "Could not schedule auto-stop for display $displayId: ${error.message}")
            }
        }

    private suspend fun handleScheduledTrigger(profileId: String, requestedDisplayId: Int, action: ScheduleAction) {
            val profile = SessionStore.readProfiles(this).firstOrNull { it.id == profileId }
            if (profile == null) {
                ServiceEventLog.append(this, "Scheduled action ignored: profile $profileId was deleted.")
                finishIfIdle()
                return
            }
            if (action == ScheduleAction.MAINTENANCE_START || action == ScheduleAction.MAINTENANCE_END) {
                getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE).edit()
                    .putBoolean(
                        "maintenance_profile_${profile.id}",
                        action == ScheduleAction.MAINTENANCE_START,
                    )
                    .apply()
                ServiceEventLog.append(
                    this,
                    "Scheduled restart maintenance ${if (action == ScheduleAction.MAINTENANCE_START) "started" else "ended"} for profile ${profile.name}.",
                )
                finishIfIdle()
                return
            }
            if (ShizukuBridge.displayService == null) {
                ServiceEventLog.append(this, "Scheduled ${action.name.lowercase()} skipped: privileged access is unavailable.")
                emitAfkAlert(
                    requestedDisplayId.takeIf { it >= 0 } ?: 0,
                    AfkAlertType.GUARD_ACTION,
                    "Scheduled action needs attention",
                    "Start Shizuku or root access to run ${action.name.lowercase()} for ${profile.name}.",
                    profile.packageName,
                )
                finishIfIdle()
                return
            }
            val sessions = SessionStore.read(this)
            val existing = sessions.firstOrNull {
                it.profileId == profileId && (requestedDisplayId < 0 || it.displayId == requestedDisplayId)
            }
            when (action) {
                ScheduleAction.START -> {
                    if (existing == null) startProfileSession(profile) else {
                        ServiceEventLog.append(this, "Scheduled start skipped: ${profile.name} is already active.")
                    }
                }
                ScheduleAction.STOP, ScheduleAction.AUTO_STOP -> {
                    if (existing == null) {
                        ServiceEventLog.append(this, "Scheduled stop skipped: ${profile.name} has no active session.")
                    } else {
                        stopDisplayAndForget(existing.displayId).onFailure { error ->
                            ServiceEventLog.append(this, "Scheduled stop failed for ${profile.name}: ${error.message}")
                            emitAfkAlert(
                                existing.displayId,
                                AfkAlertType.GUARD_ACTION,
                                "Scheduled stop failed",
                                "Could not stop ${profile.name}: ${error.message}",
                                profile.packageName,
                            )
                        }
                    }
                }
                ScheduleAction.DAILY_RESTART -> {
                    if (existing == null) {
                        ServiceEventLog.append(this, "Daily restart skipped: ${profile.name} has no active session.")
                    } else {
                        val tasks = ShizukuBridge.getRunningTasks(existing.displayId).getOrElse {
                            ServiceEventLog.append(
                                this,
                                "Could not inspect ${profile.name} before daily restart: ${it.message}",
                            )
                            emptyList()
                        }
                        var restartDelta = 0
                        val apps = existing.apps.map { app ->
                            if (app.ownedByUser) return@map app
                            restartPausedUntil[existing.displayId to app.packageName] =
                                System.currentTimeMillis() + MANUAL_RESTART_PAUSE_MS
                            val task = tasks.firstOrNull { it.packageName == app.packageName }
                            if (task != null && ShizukuBridge.removeTask(existing.displayId, task.taskId).isFailure) {
                                ServiceEventLog.append(
                                    this,
                                    "Daily restart did not relaunch ${app.packageName}; task close failed.",
                                )
                                return@map app
                            }
                            val launchResult = ShizukuBridge.launchPackageOnDisplay(
                                existing.displayId,
                                app.packageName,
                                app.launchUri,
                            )
                            if (launchResult.isFailure) {
                                ServiceEventLog.append(
                                    this,
                                    "Scheduled restart failed for ${app.packageName}: ${launchResult.exceptionOrNull()?.message}",
                                )
                                app
                            } else {
                                restartDelta++
                                app.copy(
                                    restartCount = app.restartCount + 1,
                                    lastRestartAt = System.currentTimeMillis(),
                                    missingSinceAt = null,
                                    restartGaveUp = false,
                                )
                            }
                        }
                        if (restartDelta > 0) {
                            SessionStore.save(this, existing.copy(apps = apps))
                            updateReportCounters(existing.displayId, restartDelta = restartDelta)
                        }
                    }
                }
                ScheduleAction.MAINTENANCE_START, ScheduleAction.MAINTENANCE_END -> Unit
            }
            finishIfIdle()
            mainHandler.post { updateNotification() }
        }

    private suspend fun startProfileSession(profile: GameProfile) {
            val result = ShizukuBridge.startDisplay(profile.width, profile.height, profile.densityDpi, "")
            val displayId = result.getOrElse {
                ServiceEventLog.append(this, "Scheduled start for ${profile.name} failed: ${it.message}")
                emitAfkAlert(
                    -1,
                    AfkAlertType.GUARD_ACTION,
                    "Scheduled start failed",
                    "Could not start ${profile.name}: ${it.message}",
                    profile.packageName,
                )
                return
            }
            val launchResult = ShizukuBridge.launchPackageOnDisplay(displayId, profile.packageName, profile.launchUri)
            if (launchResult.isFailure) {
                val launchError = launchResult.exceptionOrNull()?.message ?: "Unknown launch failure."
                val cleanup = ShizukuBridge.stopDisplay(displayId)
                if (cleanup.isSuccess) {
                    ServiceEventLog.append(this, "Scheduled start for ${profile.name} could not launch the app: $launchError")
                } else {
                    val trackedApp = SavedHostedApp(
                        packageName = profile.packageName,
                        label = profile.name,
                        restartPolicy = RestartPolicy.NEVER,
                        profileId = profile.id,
                        ownedByUser = true,
                    )
                    val trackedSession = SavedSession(
                        displayId = displayId,
                        apps = listOf(trackedApp),
                        width = profile.width,
                        height = profile.height,
                        density = profile.densityDpi,
                        profileId = profile.id,
                        saverEnabled = false,
                    )
                    SessionStore.save(this, trackedSession)
                    synchronized(sessionIds) { sessionIds.add(displayId) }
                    synchronized(sessionAppCounts) { sessionAppCounts[displayId] = 0 }
                    acquireWakeLock()
                    mainHandler.removeCallbacks(watchdog)
                    mainHandler.post(watchdog)
                    ServiceEventLog.append(
                        this,
                        "Scheduled launch failed for ${profile.name}; display $displayId remains tracked because cleanup failed: ${cleanup.exceptionOrNull()?.message}",
                    )
                }
                emitAfkAlert(
                    displayId,
                    AfkAlertType.GUARD_ACTION,
                    "Scheduled start failed",
                    "Could not launch ${profile.name}: $launchError",
                    profile.packageName,
                )
                return
            }
            val savedApp = SavedHostedApp(
                packageName = profile.packageName,
                label = profile.name,
                muted = profile.muteAudio,
                launchUri = profile.launchUri,
                restartPolicy = profile.restartPolicy,
                profileId = profile.id,
            )
            val saved = SavedSession(
                displayId = displayId,
                apps = listOf(savedApp),
                width = profile.width,
                height = profile.height,
                density = profile.densityDpi,
                profileId = profile.id,
                saverEnabled = profile.saver.enabled,
                outputIntervalMs = SaverDomain.normalizedInterval(profile.saver.outputIntervalMs),
            )
            SessionStore.save(this, saved)
            AfkReportStore.begin(this, displayId, saved.startedAt)
            synchronized(sessionIds) { sessionIds.add(displayId) }
            synchronized(sessionAppCounts) { sessionAppCounts[displayId] = 1 }
            if (profile.saver.enabled) {
                ShizukuBridge.setSaverOutputPacing(displayId, true, saved.outputIntervalMs)
                    .onFailure { ServiceEventLog.append(this, "Scheduled profile Saver setup failed: ${it.message}") }
                synchronized(sessionIds) { saverSessionIds.add(displayId) }
            }
            resourceSaverController.startSession(displayId, profile.packageName, profile.resourceSaver)
            if (profile.muteAudio) GameAfkPackageStateStore.setMuted(this, profile.packageName, true)
            if (profile.reliabilityBoost) GameAfkPackageStateStore.applyReliabilityBoost(this, profile.packageName)
            if (profile.schedule.autoStopAfterHours > 0) {
                runCatching {
                    SessionAutoStopScheduler.schedule(
                        this,
                        displayId,
                        saved.startedAt + profile.schedule.autoStopAfterHours * 60 * 60_000L,
                    )
                }.onFailure { ServiceEventLog.append(this, "Could not schedule profile auto-stop: ${it.message}") }
            }
            runCatching { SessionAutoStopScheduler.scheduleProfile(this, profile) }
                .onFailure { ServiceEventLog.append(this, "Could not schedule profile triggers: ${it.message}") }
            acquireWakeLock()
            mainHandler.removeCallbacks(watchdog)
            mainHandler.post(watchdog)
            ServiceEventLog.append(this, "Started scheduled profile ${profile.name} on display $displayId.")
        }

    private suspend fun restorePackagesNoLongerHosted(packages: Set<String>) {
            val stillHosted = SessionStore.read(this)
                .flatMap { session -> session.apps.filterNot { it.ownedByUser }.map { it.packageName } }
                .toSet()
            packages.filterNot { it in stillHosted }.forEach { packageName ->
                if (GameAfkPackageStateStore.isMuted(this, packageName)) {
                    GameAfkPackageStateStore.setMuted(this, packageName, false)
                }
                GameAfkPackageStateStore.restoreReliabilityBoost(this, packageName)
            }
        }
    private fun finishIfIdle() {
        if (synchronized(sessionIds) { sessionIds.isEmpty() }) {
            mainHandler.post {
                mainHandler.removeCallbacks(watchdog)
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun startAsForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_CONFIRM_STOP_ALL)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val stopPendingIntent = PendingIntent.getActivity(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val count = synchronized(sessionIds) { sessionIds.size }
        val ids = synchronized(sessionIds) { sessionIds.toList() }
        val appCount = synchronized(sessionAppCounts) { sessionAppCounts.values.sum() }
        val saverCount = synchronized(sessionIds) { saverSessionIds.size }
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("VScreen")
            .setContentText(
                "$count display${if (count == 1) "" else "s"} · " +
                    "$appCount app${if (appCount == 1) "" else "s"}" +
                    if (saverCount > 0) " · $saverCount in Saver" else "",
            )
            .setOngoing(true)
            .setContentIntent(ids.firstOrNull()?.let(::viewerPendingIntent))
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                    "Stop all",
                    stopPendingIntent,
                ).build(),
            )
        ids.take(MAX_NOTIFICATION_OPEN_ACTIONS).forEach { displayId ->
            val hostedCount = synchronized(sessionAppCounts) { sessionAppCounts[displayId] ?: 0 }
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_view),
                    "Open $displayId · $hostedCount",
                    viewerPendingIntent(displayId),
                ).build(),
            )
        }
        return builder.build()
    }

    private fun viewerPendingIntent(displayId: Int): PendingIntent {
        val intent = Intent(this, DisplayViewerActivity::class.java)
            .setAction("dev.afkscreen.action.OPEN_DISPLAY.$displayId")
            .putExtra(DisplayViewerActivity.EXTRA_DISPLAY_ID, displayId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            this,
            displayId + 100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun stopSessionPendingIntent(displayId: Int): PendingIntent {
        val intent = Intent(this, DisplayKeepAliveService::class.java)
            .setAction(ACTION_STOP_SESSION)
            .putExtra(EXTRA_DISPLAY_ID, displayId)
        return PendingIntent.getService(
            this,
            displayId + 200,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun restartAppPendingIntent(displayId: Int, packageName: String): PendingIntent {
        val intent = Intent(this, DisplayKeepAliveService::class.java)
            .setAction(ACTION_RESTART_APP)
            .putExtra(EXTRA_DISPLAY_ID, displayId)
            .putExtra(EXTRA_PACKAGE_NAME, packageName)
        return PendingIntent.getService(
            this,
            displayId * 31 + packageName.hashCode() + 300,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Virtual display sessions", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun watchdogIntervalMs(): Long {
        val settings = getSharedPreferences(SETTINGS_FILE, MODE_PRIVATE)
        val configured = settings.getInt(WATCHDOG_INTERVAL_KEY, DEFAULT_WATCHDOG_INTERVAL_SECONDS).coerceIn(5, 120)
        val effective = if (settings.getBoolean("slow_background_checks_in_saver", true) &&
            synchronized(sessionIds) { saverSessionIds.isNotEmpty() }
        ) {
            maxOf(configured, 60)
        } else {
            configured
        }
        return effective * 1_000L
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val powerManager = getSystemService(PowerManager::class.java)
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AFKScreen:DisplaySession").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun renewWakeLock() {
        val lock = wakeLock ?: return
        if (lock.isHeld) {
            lock.release()
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
        } else {
            acquireWakeLock()
        }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        if (lock.isHeld) lock.release()
        wakeLock = null
    }

    companion object {
        const val ACTION_ADD_SESSION = "dev.afkscreen.action.ADD_SESSION"
        const val ACTION_UPDATE_SESSION = "dev.afkscreen.action.UPDATE_SESSION"
        const val ACTION_STOP_SESSION = "dev.afkscreen.action.STOP_SESSION"
        const val ACTION_STOP_ALL = "dev.afkscreen.action.STOP_ALL"
        const val ACTION_PAUSE_RESTARTS = "dev.afkscreen.action.PAUSE_RESTARTS"
        const val ACTION_RESTART_APP = "dev.afkscreen.action.RESTART_APP"
        const val ACTION_SCHEDULED_TRIGGER = "dev.afkscreen.action.SCHEDULED_TRIGGER"
        const val EXTRA_DISPLAY_ID = "display_id"
        const val EXTRA_APP_COUNT = "app_count"
        const val EXTRA_SAVER_ENABLED = "saver_enabled"
        const val EXTRA_PACKAGE_NAME = "package_name"

        fun pauseAutomaticRestart(context: Context, displayId: Int, packageName: String): Result<Unit> =
            try {
                context.startService(
                    Intent(context, DisplayKeepAliveService::class.java)
                        .setAction(ACTION_PAUSE_RESTARTS)
                        .putExtra(EXTRA_DISPLAY_ID, displayId)
                        .putExtra(EXTRA_PACKAGE_NAME, packageName),
                )
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "Could not pause automatic restarts for $packageName on display $displayId", error)
                ServiceEventLog.append(
                    context,
                    "Could not pause automatic restarts for $packageName on display $displayId: ${error.message}",
                )
                Result.failure(error)
            }

        private const val TAG = "AFKScreen.KeepAlive"
        private const val CHANNEL_ID = "display_sessions"
        private const val ALERT_CHANNEL_ID = "afk_alerts"
        private const val NOTIFICATION_ID = 101
        private const val RESTART_LIMIT_NOTIFICATION_ID = 10_000
        private const val REPORT_NOTIFICATION_ID = 20_000
        private const val SETTINGS_FILE = "afkscreen_settings"
        private const val WATCHDOG_INTERVAL_KEY = "watchdog_interval_seconds"
        private const val DEFAULT_WATCHDOG_INTERVAL_SECONDS = 15
        private const val MAX_NOTIFICATION_OPEN_ACTIONS = 3
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L
        private const val MANUAL_RESTART_PAUSE_MS = 30_000L
    }
}
