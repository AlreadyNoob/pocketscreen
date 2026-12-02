package dev.afkscreen

import android.app.Activity
import android.content.Intent
import android.content.Context
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.text.InputType
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import androidx.lifecycle.lifecycleScope
import dev.afkscreen.AfkButton as Button
import dev.afkscreen.AfkButton as OutlinedButton
import dev.afkscreen.AfkTextField as OutlinedTextField

class DisplayViewerActivity : ComponentActivity() {
    private var displayId = -1
    private var targetPackage = ""
    private var displayWidth = 720
    private var displayHeight = 1280
    private var displayDensity = 320
    private var saverOutputIntervalMs = 1_000
    private val dimmedSaverMutex = Mutex()
    private val physicalDisplayPowerMutex = Mutex()
    private var dimmedSaverSyncJob: Job? = null
    private var physicalDisplayPowerJob: Job? = null
    private var physicalDisplayPoweredOff = false
    var dimFallbackVisible by mutableStateOf(false)
        private set
    private var brightnessBeforeDim = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    private var keepScreenOnBeforeDim = false
    private var volumeUpPressed = false
    private var volumeDownPressed = false
    private var volumeChordConsumed = false
    var screenDimmed by mutableStateOf(false)
        private set

    fun toggleScreenDimmed() {
        if (screenDimmed) {
            if (physicalDisplayPoweredOff) {
                physicalDisplayPowerJob = lifecycleScope.launch {
                    requestPhysicalDisplayPowerMode(enabled = true)
                        .onSuccess {
                            physicalDisplayPoweredOff = false
                            restoreScreenBrightness()
                        }
                        .onFailure {
                            Toast.makeText(
                                this@DisplayViewerActivity,
                                "Could not restore the display. Keep the volume keys pressed and try again.",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                }
            } else {
                restoreScreenBrightness()
            }
        } else {
            val attributes = window.attributes
            brightnessBeforeDim = attributes.screenBrightness
            keepScreenOnBeforeDim =
                attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
            attributes.screenBrightness = 0f
            window.attributes = attributes
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            screenDimmed = true
            dimFallbackVisible = true
            syncDimmedSaverMode()
            physicalDisplayPowerJob = lifecycleScope.launch {
                requestPhysicalDisplayPowerMode(enabled = false)
                    .onSuccess {
                        physicalDisplayPoweredOff = true
                        if (screenDimmed) {
                            dimFallbackVisible = false
                        } else {
                            requestPhysicalDisplayPowerMode(enabled = true)
                                .onSuccess { physicalDisplayPoweredOff = false }
                                .onFailure {
                                    Toast.makeText(
                                        this@DisplayViewerActivity,
                                        "Could not restore the display after Dim was cancelled.",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                        }
                    }
                    .onFailure {
                        Toast.makeText(
                            this@DisplayViewerActivity,
                            "Display power-off failed (${it.message.orEmpty().take(120)}); " +
                                "using the black-screen fallback.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
            }
        }
    }

    private fun restoreScreenBrightness() {
        if (!screenDimmed) return
        dimFallbackVisible = false
        val attributes = window.attributes
        attributes.screenBrightness = brightnessBeforeDim
        window.attributes = attributes
        if (!keepScreenOnBeforeDim) {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        screenDimmed = false
        syncDimmedSaverMode()
    }

    private suspend fun requestPhysicalDisplayPowerMode(enabled: Boolean): Result<Unit> {
        return physicalDisplayPowerMutex.withLock {
            val backendState = withTimeoutOrNull(DIMMED_SAVER_CONNECT_TIMEOUT_MS) {
                ShizukuBridge.state.first { state ->
                    state == ShizukuBridge.State.Ready ||
                        state == ShizukuBridge.State.Unavailable ||
                        state == ShizukuBridge.State.PermissionRequired ||
                        state == ShizukuBridge.State.PermissionDenied ||
                        state is ShizukuBridge.State.Error
                }
            }
            if (backendState != ShizukuBridge.State.Ready) {
                return@withLock Result.failure(IllegalStateException("Display service isn't ready."))
            }
            ShizukuBridge.setPhysicalDisplayPowerMode(enabled)
        }
    }

    fun onViewerSurfaceChanged(surface: Surface?) {
        if (surface?.isValid == true && screenDimmed) syncDimmedSaverMode()
    }

    private fun syncDimmedSaverMode() {
        if (displayId < 0) return
        dimmedSaverSyncJob?.cancel()
        dimmedSaverSyncJob = lifecycleScope.launch {
            dimmedSaverMutex.withLock {
                val shouldEnable = screenDimmed
                val backendState = withTimeoutOrNull(DIMMED_SAVER_CONNECT_TIMEOUT_MS) {
                    ShizukuBridge.state.first { state ->
                        state == ShizukuBridge.State.Ready ||
                            state == ShizukuBridge.State.Unavailable ||
                            state == ShizukuBridge.State.PermissionRequired ||
                            state == ShizukuBridge.State.PermissionDenied ||
                            state is ShizukuBridge.State.Error
                    }
                }
                if (shouldEnable != screenDimmed) return@withLock
                if (backendState != ShizukuBridge.State.Ready) {
                    Toast.makeText(
                        this@DisplayViewerActivity,
                        "Saver couldn't sync with screen dimming: display service isn't ready.",
                        Toast.LENGTH_LONG,
                    ).show()
                    return@withLock
                }
                ShizukuBridge.setViewerDimmedSaver(displayId, shouldEnable, saverOutputIntervalMs)
                    .onFailure {
                        Toast.makeText(
                            this@DisplayViewerActivity,
                            "Saver couldn't ${if (shouldEnable) "start" else "stop"} with screen dimming: " +
                                "${it.message}",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if ((event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            (screenDimmed || volumeChordConsumed)
        ) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                        volumeUpPressed = true
                    } else {
                        volumeDownPressed = true
                    }
                    if (screenDimmed && volumeUpPressed && volumeDownPressed) {
                        volumeChordConsumed = true
                        toggleScreenDimmed()
                    }
                }
                KeyEvent.ACTION_UP -> {
                    if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                        volumeUpPressed = false
                    } else {
                        volumeDownPressed = false
                    }
                    if (!volumeUpPressed && !volumeDownPressed) volumeChordConsumed = false
                }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        restoreScreenBrightness()
        val pendingPowerOperation = physicalDisplayPowerJob
        if (physicalDisplayPoweredOff || pendingPowerOperation?.isActive == true) {
            physicalDisplayPowerJob = lifecycleScope.launch {
                pendingPowerOperation?.join()
                requestPhysicalDisplayPowerMode(enabled = true)
                    .onSuccess { physicalDisplayPoweredOff = false }
                    .onFailure {
                        Toast.makeText(
                            this@DisplayViewerActivity,
                            "Could not restore physical display power when leaving the viewer.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
            }
        }
        volumeUpPressed = false
        volumeDownPressed = false
        volumeChordConsumed = false
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing && displayId >= 0) {
            getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE)
                .edit()
                .putLong("viewer_closed_at_ms", System.currentTimeMillis())
                .apply()
        }
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appearance = readAppearanceSettings()
        enableAfkEdgeToEdge(appearance)
        window.setSoftInputMode(
            if (UnifiedPocketSettings.suppressKeyboard(applicationContext)) {
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            } else {
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            },
        )
        if (getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE)
                .getBoolean("keep_screen_on", false)
        ) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        ShizukuBridge.initialize(applicationContext)
        displayId = intent.getIntExtra(EXTRA_DISPLAY_ID, -1)
        targetPackage = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        displayWidth = intent.getIntExtra(EXTRA_WIDTH, 720)
        displayHeight = intent.getIntExtra(EXTRA_HEIGHT, 1280)
        displayDensity = intent.getIntExtra(EXTRA_DENSITY, 320)
        saverOutputIntervalMs = SaverDomain.normalizedInterval(
            intent.getIntExtra(EXTRA_SAVER_OUTPUT_INTERVAL, 1_000),
        )
        if (displayId < 0) {
            Toast.makeText(this, "No active virtual display was selected.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (intent.getBooleanExtra(EXTRA_START_DIMMED, false)) {
            toggleScreenDimmed()
        }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!UnifiedPocketSettings.backGestureSentToApp(applicationContext)) {
                        finish()
                        return
                    }
                    lifecycleScope.launch {
                        val now = SystemClock.uptimeMillis()
                        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0)
                        val up = KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0)
                        ShizukuBridge.injectKeyEvent(displayId, down)
                        ShizukuBridge.injectKeyEvent(displayId, up)
                    }
                }
            },
        )
        setContent {
            AFKScreenTheme(appearance) {
                ViewerContent(
                    activity = this,
                    displayId = displayId,
                    packageName = targetPackage,
                    initialWidth = displayWidth,
                    initialHeight = displayHeight,
                    densityDpi = displayDensity,
                )
            }
        }

    }

    companion object {
        const val EXTRA_DISPLAY_ID = "display_id"
        const val EXTRA_PACKAGE = "package_name"
        const val EXTRA_WIDTH = "display_width"
        const val EXTRA_HEIGHT = "display_height"
        const val EXTRA_DENSITY = "display_density"
        const val EXTRA_START_DIMMED = "start_dimmed"
        const val EXTRA_SAVER_OUTPUT_INTERVAL = "saver_output_interval_ms"
        private const val DIMMED_SAVER_CONNECT_TIMEOUT_MS = 30_000L
    }
}

@Composable
private fun ViewerContent(
    activity: DisplayViewerActivity,
    displayId: Int,
    packageName: String,
    initialWidth: Int,
    initialHeight: Int,
    densityDpi: Int,
) {
    val scope = rememberCoroutineScope()
    val appCatalog = remember(activity) {
        applicationAppCatalog(activity)
    }
    val motionEventQueue = remember(displayId) { Channel<MotionEvent>(capacity = 64) }
    val launcherApps by appCatalog.apps.collectAsState()
    var width by remember { mutableStateOf(initialWidth) }
    var height by remember { mutableStateOf(initialHeight) }
    var density by remember { mutableStateOf(densityDpi) }
    var targetPackage by remember { mutableStateOf(packageName) }
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Connecting viewer…") }
    var isAttached by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var inputBarVisible by remember { mutableStateOf(false) }
    var inputBlocked by remember { mutableStateOf(false) }
    var pendingRestart by remember { mutableStateOf(false) }
    var pendingStop by remember { mutableStateOf(false) }
    var runningTasks by remember { mutableStateOf<List<DisplayTask>>(emptyList()) }
    var showRunningApps by remember { mutableStateOf(false) }
    var showAddApp by remember { mutableStateOf(false) }
    var appSearch by remember { mutableStateOf("") }
    var pendingForceStopPackage by remember { mutableStateOf<String?>(null) }
    var expandedTaskMenuId by remember { mutableStateOf<Int?>(null) }

    fun recordInputResult(error: Throwable?) {
        val blocked = error?.requiresSecurityDebuggingSetting() == true
        activity.getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE)
            .edit().putBoolean("input_injection_blocked", blocked).apply()
        if (error != null) status = "Input couldn't be sent. Check Shizuku and try again."
    }

    LaunchedEffect(motionEventQueue) {
        try {
            for (event in motionEventQueue) {
                try {
                    val result = ShizukuBridge.injectMotionEvent(displayId, event)
                    recordInputResult(result.exceptionOrNull())
                } finally {
                    event.recycle()
                }
            }
        } finally {
            while (true) {
                val queuedEvent = motionEventQueue.tryReceive().getOrNull() ?: break
                queuedEvent.recycle()
            }
        }
    }

    LaunchedEffect(displayId) {
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastTaskRefresh = 0L
            while (true) {
                kotlinx.coroutines.delay(1_000)
                if (targetPackage.isBlank()) {
                    ShizukuBridge.getDisplayTargetPackage(displayId).getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { targetPackage = it }
                }
                ShizukuBridge.getDisplaySize(displayId).getOrNull()?.let { size ->
                    if (size.size >= 2 && size[0] > 0 && size[1] > 0 &&
                        (size[0] != width || size[1] != height)
                    ) {
                        width = size[0]
                        height = size[1]
                    }
                    if (size.size >= 3 && size[2] > 0) density = size[2]
                }
                val now = SystemClock.uptimeMillis()
                if (now - lastTaskRefresh >= 5_000) {
                    ShizukuBridge.getRunningTasks(displayId).onSuccess { runningTasks = it }
                    lastTaskRefresh = now
                }
            }
        }
    }

    fun injectKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        scope.launch {
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, keyCode, 0)
            val downResult = ShizukuBridge.injectKeyEvent(displayId, down)
            val upResult = ShizukuBridge.injectKeyEvent(displayId, up)
            val error = downResult.exceptionOrNull() ?: upResult.exceptionOrNull()
            recordInputResult(error)
            if (error != null) {
                if (keyCode == KeyEvent.KEYCODE_HOME) {
                    ShizukuBridge.launchHomeOnDisplay(displayId)
                        .onFailure { status = "Home couldn't be opened on the display." }
                        .onSuccess { status = "Opened the home activity on display $displayId." }
                }
            }
        }
    }

    fun sendText(value: String) {
        val generated = runCatching {
            KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(value.toCharArray())
        }.getOrNull()
        if (generated == null) {
            status = "The virtual keyboard could not generate key events for this text."
            return
        }
        scope.launch {
            generated.forEach { keyEvent ->
                val result = ShizukuBridge.injectKeyEvent(displayId, keyEvent)
                val error = result.exceptionOrNull()
                recordInputResult(error)
                if (error != null) {
                    status = "Text couldn't be sent to the display."
                    return@launch
                }
            }
        }
    }

    fun saveScreenshot() {
        scope.launch {
            ShizukuBridge.captureScreenshot(displayId).onSuccess { bytes ->
                ScreenshotSaver.savePng(activity, bytes)
                    .onSuccess { status = it }
                    .onFailure { status = "Screenshot couldn't be saved." }
            }.onFailure { status = "Screenshot couldn't be captured." }
        }
    }

    fun stopSession() {
        scope.launch {
            ShizukuBridge.stopDisplay(displayId)
                .onSuccess {
                    isAttached = false
                    SessionStore.remove(activity, displayId)
                    activity.startService(
                        Intent(activity, DisplayKeepAliveService::class.java)
                            .setAction(DisplayKeepAliveService.ACTION_STOP_SESSION)
                            .putExtra(DisplayKeepAliveService.EXTRA_DISPLAY_ID, displayId),
                    )
                    activity.setResult(Activity.RESULT_OK)
                    activity.finish()
                }
                .onFailure { status = "Session couldn't be stopped." }
        }
    }

    fun requestStopSession() {
        val confirm = activity.getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE)
            .getBoolean("confirm_before_stop", true)
        if (confirm) pendingStop = true else stopSession()
    }

    fun returnToDashboard() {
        activity.startActivity(
            Intent(activity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        activity.finish()
    }

    fun rotateDisplay() {
        val newWidth = height
        val newHeight = width
        scope.launch {
            ShizukuBridge.resizeDisplay(displayId, newWidth, newHeight, density)
                .onSuccess {
                    width = newWidth
                    height = newHeight
                }
                .onFailure { status = "Display couldn't be resized." }
        }
    }

    fun restartApp() {
        val approve = activity.getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE)
            .getBoolean("auto_approve_restart", false)
        if (approve) {
            scope.launch {
                DisplayKeepAliveService.pauseAutomaticRestart(activity, displayId, targetPackage)
                val launchUri = SessionStore.readAppLaunchLink(activity, targetPackage)
                ShizukuBridge.launchPackageOnDisplay(displayId, targetPackage, launchUri)
                    .onSuccess {
                        SessionStore.markPackageRunning(activity, displayId, targetPackage)
                        status = "Restarted $targetPackage on display $displayId."
                    }
                    .onFailure { status = "App couldn't be restarted." }
            }
        } else {
            pendingRestart = true
        }
    }

    // Status messages are transient: they fade after a moment instead of staying on screen.
    LaunchedEffect(status) {
        if (status.contains("INJECT_EVENTS", ignoreCase = true)) inputBlocked = true
        if (status.isNotBlank()) {
            val failed = status.contains("couldn't", ignoreCase = true) ||
                status.contains("failed", ignoreCase = true)
            delay(if (failed) 5_000 else 2_500)
            status = ""
        }
    }

    LaunchedEffect(fullScreen, activity.screenDimmed) {
        val controller = activity.window.insetsController ?: return@LaunchedEffect
        if (fullScreen || activity.screenDimmed) {
            controller.systemBarsBehavior =
                android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(android.view.WindowInsets.Type.systemBars())
        } else {
            controller.show(android.view.WindowInsets.Type.systemBars())
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (fullScreen) {
            Box(Modifier.fillMaxSize().imePadding()) {
                DisplayPreview(
                    modifier = Modifier.fillMaxSize(),
                    activity = activity,
                    displayId = displayId,
                    width = width,
                    height = height,
                    motionEventQueue = motionEventQueue,
                    scope = scope,
                    edgeToEdge = true,
                    onKeyboardText = { sendText(it) },
                    onKeyboardKey = { injectKey(it) },
                    onStatus = { status = it },
                    onAttachedChanged = { isAttached = it },
                    onViewerSurfaceChanged = { activity.onViewerSurfaceChanged(it) },
                    onOutsideDoubleTap = {
                        fullScreen = false
                        controlsVisible = true
                    },
                )
                if (controlsVisible) ViewerToolbar(
                    fullScreen = true,
                    runningAppCount = runningTasks.size,
                    canRestart = targetPackage.isNotBlank(),
                    onKey = { injectKey(it) },
                    onRotate = { rotateDisplay() },
                    onToggleFullScreen = { fullScreen = false },
                    onReturnHome = { returnToDashboard() },
                    onToggleKeyboard = { inputBarVisible = !inputBarVisible },
                    onApps = {
                        fullScreen = false
                        showRunningApps = true
                    },
                    onScreenshot = { saveScreenshot() },
                    onRestart = {
                        fullScreen = false
                        restartApp()
                    },
                    onStop = {
                        fullScreen = false
                        requestStopSession()
                    },
                    onHideControls = { controlsVisible = false },
                    translucent = true,
                    modifier = Modifier.align(Alignment.TopCenter),
                    onToggleScreenDimmed = { activity.toggleScreenDimmed() },
                )
                if (controlsVisible && inputBarVisible) Row(
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                            RoundedCornerShape(AfkRadii.medium),
                        )
                        .imePadding()
                        .padding(horizontal = AfkSpacing.x2, vertical = AfkSpacing.x2),
                    horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { changed ->
                            val newCharacters = changed.drop(text.length)
                            val deleted = changed.length < text.length
                            text = changed
                            if (newCharacters.isNotEmpty()) sendText(newCharacters)
                            if (deleted) injectKey(KeyEvent.KEYCODE_DEL)
                        },
                        modifier = Modifier.weight(1f)
                            .background(
                                MaterialTheme.colorScheme.surfaceContainer,
                                RoundedCornerShape(AfkRadii.small),
                            )
                            .padding(AfkSpacing.x3),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        decorationBox = { inner ->
                            if (text.isEmpty()) {
                                Text(
                                    "Type text for the virtual display…",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        },
                    )
                    Button(onClick = { injectKey(KeyEvent.KEYCODE_ENTER) }, variant = AfkButtonVariant.TEXT) { Text("Enter") }
                    Button(onClick = { injectKey(KeyEvent.KEYCODE_DEL) }, variant = AfkButtonVariant.TEXT) { Text("Delete") }
                }
                if (!controlsVisible) {
                    AfkIconButton(
                        R.drawable.ic_more_vertical,
                        "Show controls",
                        { controlsVisible = true },
                        modifier = Modifier.align(Alignment.TopEnd).padding(AfkSpacing.x2),
                    )
                }
            }
        } else {
        Column(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .padding(AfkSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
        ) {
            if (controlsVisible) ViewerToolbar(
                fullScreen = false,
                runningAppCount = runningTasks.size,
                canRestart = targetPackage.isNotBlank(),
                onKey = { injectKey(it) },
                onRotate = { rotateDisplay() },
                onToggleFullScreen = { fullScreen = true },
                onReturnHome = { returnToDashboard() },
                onToggleKeyboard = { inputBarVisible = !inputBarVisible },
                onApps = { showRunningApps = true },
                onScreenshot = { saveScreenshot() },
                onRestart = { restartApp() },
                onStop = { requestStopSession() },
                onToggleScreenDimmed = { activity.toggleScreenDimmed() },
            )

            if (showRunningApps) {
                AfkAlertDialog(
                    onDismissRequest = { showRunningApps = false },
                    title = { Text("Apps on display $displayId") },
                    text = {
                        LazyColumn(Modifier.height(AfkSizes.viewerTasksListHeight)) {
                            items(runningTasks, key = { it.taskId }) { task ->
                                val appLabel = launcherApps.firstOrNull { it.packageName == task.packageName }?.label
                                    ?: task.packageName
                                AfkListRow(
                                    title = appLabel,
                                    supporting = "Running",
                                    leading = { AppIcon(task.packageName, appCatalog) },
                                    trailing = {
                                        AfkMenuBox(
                                            expanded = expandedTaskMenuId == task.taskId,
                                            onDismissRequest = { expandedTaskMenuId = null },
                                            anchor = {
                                                AfkIconButton(
                                                    icon = R.drawable.ic_more_vertical,
                                                    contentDescription = "Actions for $appLabel",
                                                    onClick = { expandedTaskMenuId = task.taskId },
                                                )
                                            },
                                            menuContent = {
                                                DropdownMenuItem(
                                                    text = { Text("Dim") },
                                                    onClick = {
                                                        expandedTaskMenuId = null
                                                        showRunningApps = false
                                                        activity.toggleScreenDimmed()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Front") },
                                                    onClick = {
                                                        expandedTaskMenuId = null
                                                        scope.launch {
                                                            ShizukuBridge.bringTaskToFront(displayId, task.taskId)
                                                                .onFailure {
                                                                    status = "App couldn't be brought to the front."
                                                                }
                                                        }
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Close") },
                                                    onClick = {
                                                        expandedTaskMenuId = null
                                                        scope.launch {
                                                            DisplayKeepAliveService.pauseAutomaticRestart(
                                                                activity,
                                                                displayId,
                                                                task.packageName,
                                                            )
                                                            ShizukuBridge.removeTask(displayId, task.taskId)
                                                                .onSuccess {
                                                                    runningTasks =
                                                                        runningTasks.filterNot {
                                                                            it.taskId == task.taskId
                                                                        }
                                                                    SessionStore.markTaskStopped(activity, displayId, task)
                                                                    status = "Closed $appLabel."
                                                                }
                                                                .onFailure {
                                                                    status = "App couldn't be closed."
                                                                }
                                                        }
                                                    },
                                                )
                                                HorizontalDivider()
                                                DropdownMenuItem(
                                                    text = {
                                                        Text("Force stop", color = MaterialTheme.colorScheme.error)
                                                    },
                                                    onClick = {
                                                        expandedTaskMenuId = null
                                                        pendingForceStopPackage = task.packageName
                                                    },
                                                )
                                            },
                                        )
                                    },
                                )
                            }
                            if (runningTasks.isEmpty()) {
                                item {
                                    AfkEmptyState(
                                        title = "No apps running",
                                        message = "Apps opened on this display will appear here.",
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                            OutlinedButton(onClick = {
                                showRunningApps = false
                                showAddApp = true
                            }) { Text("Add app") }
                            OutlinedButton(onClick = { showRunningApps = false }) { Text("Done") }
                        }
                    },
                )
            }

            if (showAddApp) {
                AfkAlertDialog(
                    onDismissRequest = { showAddApp = false },
                    title = { Text("Launch app on display $displayId") },
                    text = {
                        Column {
                            OutlinedTextField(
                                value = appSearch,
                                onValueChange = { appSearch = it },
                                label = { Text("Search apps") },
                                singleLine = true,
                            )
                            val matchingApps = launcherApps.filter {
                                it.label.contains(appSearch, true) ||
                                    it.packageName.contains(appSearch, true)
                            }
                            LazyColumn(Modifier.height(AfkSizes.viewerAppsListHeight)) {
                                if (launcherApps.isEmpty()) {
                                    items(3) { AfkLoadingRow() }
                                } else if (matchingApps.isEmpty()) {
                                    item {
                                        AfkEmptyState(
                                            title = if (appSearch.isBlank()) "No apps available" else "No apps match that search",
                                            message = if (appSearch.isBlank()) {
                                                "No apps are available to add right now."
                                            } else {
                                                "Try a different app name or package."
                                            },
                                        )
                                    }
                                } else {
                                    items(matchingApps, key = { it.packageName }) { app ->
                                        AfkListRow(
                                            title = app.label,
                                            supporting = app.packageName,
                                            leading = { AppIcon(app.packageName, appCatalog) },
                                            trailing = {
                                                OutlinedButton(onClick = {
                                                    showAddApp = false
                                                    scope.launch {
                                                        DisplayKeepAliveService.pauseAutomaticRestart(
                                                            activity,
                                                            displayId,
                                                            app.packageName,
                                                        )
                                                        val launchUri = SessionStore.readAppLaunchLink(
                                                            activity,
                                                            app.packageName,
                                                        )
                                                        ShizukuBridge.launchPackageOnDisplay(
                                                            displayId,
                                                            app.packageName,
                                                            launchUri,
                                                        )
                                                            .onSuccess {
                                                                val saved = SessionStore.read(activity)
                                                                    .firstOrNull { it.displayId == displayId }
                                                                if (saved != null && saved.apps.none {
                                                                        it.packageName == app.packageName &&
                                                                            !it.ownedByUser
                                                                    }
                                                                ) {
                                                                    SessionStore.save(
                                                                        activity,
                                                                        saved.copy(
                                                                            apps = saved.apps + SavedHostedApp(
                                                                                app.packageName,
                                                                                app.label,
                                                                                launchUri = launchUri,
                                                                            ),
                                                                        ),
                                                                    )
                                                                }
                                                                appCatalog.markRecentlyUsed(app.packageName)
                                                                status = "Launched ${app.label} on display $displayId."
                                                            }
                                                            .onFailure {
                                                                status = "${app.label} couldn't be launched."
                                                            }
                                                    }
                                                }) { Text("Launch") }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        OutlinedButton(onClick = { showAddApp = false }) { Text("Done") }
                    },
                )
            }

            pendingForceStopPackage?.let { packageName ->
                AfkAlertDialog(
                    onDismissRequest = { pendingForceStopPackage = null },
                    title = { Text("Force-stop package?") },
                    text = {
                        Text(
                            "This also stops $packageName if it is running on your main screen. " +
                                "Closing the task is safer.",
                        )
                    },
                    confirmButton = {
                        Button(onClick = {
                            pendingForceStopPackage = null
                            scope.launch {
                                DisplayKeepAliveService.pauseAutomaticRestart(
                                    activity,
                                    displayId,
                                    packageName,
                                )
                                ShizukuBridge.forceStopPackage(packageName)
                                    .onSuccess {
                                        runningTasks = runningTasks.filterNot { it.packageName == packageName }
                                        SessionStore.markPackageStopped(activity, displayId, packageName)
                                        status = "Force-stopped $packageName."
                                    }
                                    .onFailure { status = "Force stop failed. Check Shizuku and try again." }
                            }
                        }, variant = AfkButtonVariant.DESTRUCTIVE) { Text("Force stop") }
                    },
                    dismissButton = {
                        Button(
                            onClick = { pendingForceStopPackage = null },
                            variant = AfkButtonVariant.TEXT,
                        ) { Text("Cancel") }
                    },
                )
            }

            Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                DisplayPreview(
                    modifier = Modifier.fillMaxSize(),
                    activity = activity,
                    displayId = displayId,
                    width = width,
                    height = height,
                    motionEventQueue = motionEventQueue,
                    scope = scope,
                    onKeyboardText = { sendText(it) },
                    onKeyboardKey = { injectKey(it) },
                    onStatus = { status = it },
                    onAttachedChanged = { isAttached = it },
                    onViewerSurfaceChanged = { activity.onViewerSurfaceChanged(it) },
                    onOutsideDoubleTap = {
                        fullScreen = true
                        controlsVisible = false
                    },
                )
            }

            if (controlsVisible && inputBarVisible) Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { changed ->
                        val newCharacters = changed.drop(text.length)
                        val deleted = changed.length < text.length
                        text = changed
                        if (newCharacters.isNotEmpty()) sendText(newCharacters)
                        if (deleted) injectKey(KeyEvent.KEYCODE_DEL)
                    },
                    modifier = Modifier.weight(1f)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainer,
                            RoundedCornerShape(AfkRadii.small),
                        )
                        .padding(AfkSpacing.x3),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            Text(
                                "Type text for the virtual display…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        inner()
                    },
                )
                Button(onClick = { injectKey(KeyEvent.KEYCODE_ENTER) }, variant = AfkButtonVariant.TEXT) { Text("Enter") }
                Button(onClick = { injectKey(KeyEvent.KEYCODE_DEL) }, variant = AfkButtonVariant.TEXT) { Text("Delete") }
            }
            if (controlsVisible && status.isNotBlank()) {
                AfkBanner(
                    message = status,
                    severity = if (
                        status.contains("couldn't", ignoreCase = true) ||
                        status.contains("failed", ignoreCase = true)
                    ) {
                        AfkBannerSeverity.ERROR
                    } else {
                        AfkBannerSeverity.INFO
                    },
                )
            }
            if (controlsVisible && inputBlocked) {
                Text(
                    "HyperOS may block Shizuku input. Enable Developer options > USB debugging (Security settings).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = {
                    runCatching {
                        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    }.onFailure { status = "Developer options couldn't be opened." }
                }) {
                    Text("Open Developer options")
                }
            }
            if (pendingRestart) {
                AfkAlertDialog(
                    onDismissRequest = { pendingRestart = false },
                    title = { Text("Restart app?") },
                    text = { Text("Restart $targetPackage on virtual display $displayId?") },
                    confirmButton = {
                        Button(onClick = {
                            pendingRestart = false
                            scope.launch {
                                DisplayKeepAliveService.pauseAutomaticRestart(activity, displayId, targetPackage)
                                val launchUri = SessionStore.readAppLaunchLink(activity, targetPackage)
                                ShizukuBridge.launchPackageOnDisplay(displayId, targetPackage, launchUri)
                                    .onSuccess {
                                        SessionStore.markPackageRunning(activity, displayId, targetPackage)
                                        status = "Restarted $targetPackage on display $displayId."
                                    }
                                    .onFailure { status = "App couldn't be restarted." }
                            }
                        }) { Text("Restart") }
                    },
                    dismissButton = {
                        Button(onClick = { pendingRestart = false }, variant = AfkButtonVariant.TEXT) {
                            Text("Cancel")
                        }
                    },
                )
            }
            if (pendingStop) {
                AfkAlertDialog(
                    onDismissRequest = { pendingStop = false },
                    title = { Text("Stop session?") },
                    text = { Text("Stop the virtual display and its hosted app?") },
                    confirmButton = {
                        Button(onClick = {
                            pendingStop = false
                            stopSession()
                        }, variant = AfkButtonVariant.DESTRUCTIVE) { Text("Stop") }
                    },
                    dismissButton = {
                        Button(onClick = { pendingStop = false }, variant = AfkButtonVariant.TEXT) {
                            Text("Cancel")
                        }
                    },
                )
            }
        }
        }
        if (activity.screenDimmed && activity.dimFallbackVisible) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    },
            )
        }
    }

    DisposableEffect(activity, displayId) {
        onDispose {
            motionEventQueue.close()
            if (isAttached) scope.launch {
                ShizukuBridge.detachViewerSurface(displayId)
            }
        }
    }
}

@Composable
private fun DisplayPreview(
    modifier: Modifier,
    activity: DisplayViewerActivity,
    displayId: Int,
    width: Int,
    height: Int,
    motionEventQueue: Channel<MotionEvent>,
    scope: kotlinx.coroutines.CoroutineScope,
    edgeToEdge: Boolean = false,
    onKeyboardText: (String) -> Unit,
    onKeyboardKey: (Int) -> Unit,
    onStatus: (String) -> Unit,
    onAttachedChanged: (Boolean) -> Unit,
    onViewerSurfaceChanged: (Surface?) -> Unit,
    onOutsideDoubleTap: (() -> Unit)? = null,
) {
    val currentWidth by rememberUpdatedState(width)
    val currentHeight by rememberUpdatedState(height)
    val currentOnKeyboardText by rememberUpdatedState(onKeyboardText)
    val currentOnKeyboardKey by rememberUpdatedState(onKeyboardKey)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = width.toFloat() / height.toFloat()
        val viewWidth = if (maxWidth / ratio <= maxHeight) maxWidth else maxHeight * ratio
        val viewHeight = viewWidth / ratio
        val viewModifier = Modifier.width(viewWidth).height(viewHeight)
        AndroidView(
            modifier = if (edgeToEdge) {
                viewModifier
            } else {
                viewModifier.clip(RoundedCornerShape(AfkRadii.medium))
                    .border(
                        BorderStroke(
                            AfkBorders.hairlineWidth,
                            MaterialTheme.colorScheme.onSurface.copy(alpha = AfkBorders.hairlineAlpha),
                        ),
                        RoundedCornerShape(AfkRadii.medium),
                    )
            },
            factory = { context ->
                DisplayInputSurfaceView(
                    context = context,
                    editorAllowed = !UnifiedPocketSettings.suppressKeyboard(activity.applicationContext),
                    onText = { currentOnKeyboardText(it) },
                    onKey = { currentOnKeyboardKey(it) },
                ).apply {
                    holder.setFixedSize(width, height)
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            scope.launch {
                                for (attempt in 0 until 40) {
                                    if (ShizukuBridge.displayService != null) break
                                    delay(250)
                                }
                                if (ShizukuBridge.displayService == null) {
                                    onStatus("Waiting for ${ShizukuBridge.backendLabel}…")
                                    return@launch
                                }
                                ShizukuBridge.attachViewerSurface(displayId, holder.surface)
                                    .onSuccess {
                                        onAttachedChanged(true)
                                        val keyboardEnabled =
                                            !UnifiedPocketSettings.suppressKeyboard(activity.applicationContext)
                                        val keyboardResult =
                                            ShizukuBridge.setViewerKeyboardEnabled(displayId, keyboardEnabled)
                                        onStatus(
                                            if (keyboardResult.isSuccess) {
                                                "Viewer connected to display $displayId."
                                            } else {
                                                "Automatic keyboard routing couldn't be configured."
                                            },
                                        )
                                        val fps = activity.getSharedPreferences(
                                            "afkscreen_settings",
                                            Context.MODE_PRIVATE,
                                        ).getInt("viewer_frame_rate", 60)
                                        ShizukuBridge.setViewerFrameRate(displayId, fps)
                                        onViewerSurfaceChanged(holder.surface)
                                    }
                                    .onFailure {
                                        onStatus("Viewer couldn't connect to this display.")
                                    }
                            }
                        }

                        override fun surfaceChanged(
                            holder: SurfaceHolder,
                            format: Int,
                            surfaceWidth: Int,
                            surfaceHeight: Int,
                        ) = Unit

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            onAttachedChanged(false)
                            onViewerSurfaceChanged(null)
                            scope.launch {
                                ShizukuBridge.detachViewerSurface(displayId)
                                    .onFailure {
                                        onStatus("Viewer output or keyboard routing couldn't be restored.")
                                    }
                            }
                        }
                    })
                    setOnTouchListener { view, event ->
                        if (view.width <= 0 || view.height <= 0 || event.pointerCount == 0) {
                            return@setOnTouchListener false
                        }
                        val scaled = scaleEvent(
                            event,
                            currentWidth,
                            currentHeight,
                            view.width,
                            view.height,
                        )
                        enqueueMotionEvent(motionEventQueue, scope, scaled, onStatus)
                        true
                    }
                    setOnGenericMotionListener { view, event ->
                        if (event.action != MotionEvent.ACTION_SCROLL ||
                            view.width <= 0 || view.height <= 0 || event.pointerCount == 0
                        ) {
                            return@setOnGenericMotionListener false
                        }
                        val scaled = scaleEvent(
                            event,
                            currentWidth,
                            currentHeight,
                            view.width,
                            view.height,
                        )
                        enqueueMotionEvent(motionEventQueue, scope, scaled, onStatus)
                        true
                    }
                    requestFocus()
                }
            },
            update = { surfaceView ->
                val frame = surfaceView.holder.surfaceFrame
                if (frame.width() != width || frame.height() != height) {
                    surfaceView.holder.setFixedSize(width, height)
                }
            },
        )
        if (onOutsideDoubleTap != null) {
            val outsideTapModifier = Modifier.pointerInput(onOutsideDoubleTap) {
                detectTapGestures(onDoubleTap = { onOutsideDoubleTap() })
            }
            val sideGutter = (maxWidth - viewWidth) / 2
            val topGutter = (maxHeight - viewHeight) / 2
            if (sideGutter > 0.dp) {
                Box(
                    Modifier.align(Alignment.CenterStart)
                        .width(sideGutter)
                        .fillMaxHeight()
                        .then(outsideTapModifier),
                )
                Box(
                    Modifier.align(Alignment.CenterEnd)
                        .width(sideGutter)
                        .fillMaxHeight()
                        .then(outsideTapModifier),
                )
            }
            if (topGutter > 0.dp) {
                Box(
                    Modifier.align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(topGutter)
                        .then(outsideTapModifier),
                )
                Box(
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(topGutter)
                        .then(outsideTapModifier),
                )
            }
        }
    }
}

private class DisplayInputSurfaceView(
    context: Context,
    private val editorAllowed: Boolean,
    private val onText: (String) -> Unit,
    private val onKey: (Int) -> Unit,
) : SurfaceView(context) {
    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor(): Boolean = editorAllowed

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            private var composing = ""

            private fun tap(keyCode: Int) = onKey(keyCode)

            private fun updateComposing(text: String) {
                val commonPrefix = (0 until minOf(composing.length, text.length))
                    .takeWhile { composing[it] == text[it] }
                    .count()
                repeat(composing.length - commonPrefix) { tap(KeyEvent.KEYCODE_DEL) }
                if (text.length > commonPrefix) onText(text.substring(commonPrefix))
                composing = text
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                updateComposing(text?.toString().orEmpty())
                return true
            }

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                updateComposing(text?.toString().orEmpty())
                composing = ""
                return true
            }

            override fun finishComposingText(): Boolean {
                composing = ""
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                composing = ""
                repeat(beforeLength) { tap(KeyEvent.KEYCODE_DEL) }
                repeat(afterLength) { tap(KeyEvent.KEYCODE_FORWARD_DEL) }
                return true
            }

            override fun deleteSurroundingTextInCodePoints(
                beforeLength: Int,
                afterLength: Int,
            ): Boolean = deleteSurroundingText(beforeLength, afterLength)

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> onKey(event.keyCode)
                    KeyEvent.ACTION_MULTIPLE -> event.characters?.let(onText)
                }
                return true
            }

            override fun performEditorAction(editorAction: Int): Boolean {
                tap(KeyEvent.KEYCODE_ENTER)
                return true
            }
        }
    }
}

private fun enqueueMotionEvent(
    queue: Channel<MotionEvent>,
    scope: kotlinx.coroutines.CoroutineScope,
    event: MotionEvent,
    onStatus: (String) -> Unit,
) {
    if (queue.trySend(event).isSuccess) return
    if (event.actionMasked == MotionEvent.ACTION_MOVE) {
        event.recycle()
        return
    }

    scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
        try {
            queue.send(event)
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            event.recycle()
            throw cancellation
        } catch (_: ClosedSendChannelException) {
            event.recycle()
            onStatus("Touch input queue is closed; reopen the viewer.")
        }
    }
}

private fun Throwable.requiresSecurityDebuggingSetting(): Boolean =
    generateSequence(this) { it.cause }
        .any { it is SecurityException && it.message.orEmpty().contains("INJECT_EVENTS", ignoreCase = true) }

private fun scaleEvent(
    event: MotionEvent,
    displayWidth: Int,
    displayHeight: Int,
    viewWidth: Int,
    viewHeight: Int,
): MotionEvent {
    return MotionEvent.obtain(event).apply {
        transform(
            Matrix().apply {
                setScale(
                    displayWidth.toFloat() / viewWidth,
                    displayHeight.toFloat() / viewHeight,
                )
            },
        )
    }
}
