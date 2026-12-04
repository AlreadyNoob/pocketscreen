package dev.afkscreen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.util.Log
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

object ShizukuBridge {
    private const val TAG = "AFKScreen.Shizuku"
    private const val PERMISSION_REQUEST_CODE = 1001
    private const val BIND_TIMEOUT_MS = 35_000L
    private const val SETTINGS_FILE = "afkscreen_settings"
    private const val ACCESS_BACKEND_KEY = "access_backend"
    private const val ROOT_BACKEND = "root"

    sealed interface State {
        data object Checking : State
        data object Unavailable : State
        data object PermissionRequired : State
        data object PermissionDenied : State
        data object Binding : State
        data object Ready : State
        data class Error(val message: String) : State
    }

    private val mutableState = MutableStateFlow<State>(State.Checking)
    val state: StateFlow<State> = mutableState.asStateFlow()

    @Volatile
    var displayService: IDisplayService? = null
        private set
    @Volatile
    var isRootBackend: Boolean = false
        private set

    val backendLabel: String
        get() = if (isRootBackend) "Root" else "Shizuku"

    private var appContext: Context? = null
    private var isBound = false
    private var isBinding = false
    private var rootBinding = false
    private var initialized = false
    private val rootScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val inputInjectionMutex = Mutex()
    private val rootBindingTimeout = Runnable {
        if (rootBinding && !isRootBackend) {
            rootBinding = false
            clearPreferredBackend()
            mutableState.value = State.Error("The root display service did not respond. Retry root authorization.")
        }
    }
    private val bindingTimeout = Runnable {
        if (isBinding && displayService == null) {
            isBinding = false
            runCatching { unbindShizukuUserService() }
            mutableState.value = State.Error(
                "Shizuku permission is granted, but its display service did not connect within " +
                    "${BIND_TIMEOUT_MS / 1_000} seconds. VScreen did not receive the service binder; " +
                    "check Shizuku's UserService logs for a startup crash or OEM compatibility issue.",
            )
        }
    }

    private val rootServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            rootBinding = false
            mainHandler.removeCallbacks(rootBindingTimeout)
            if (service == null) {
                clearPreferredBackend()
                mutableState.value = State.Error("Root access returned an empty display-service binder.")
                return
            }
            try {
                service.linkToDeath(rootBinderDeathRecipient, 0)
                displayService = IDisplayService.Stub.asInterface(service)
                isRootBackend = true
                mutableState.value = State.Ready
            } catch (error: Exception) {
                clearPreferredBackend()
                Log.e(TAG, "Unable to initialize the root display-service binder", error)
                mutableState.value = State.Error("Could not connect to the root display service: ${error.message}")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mainHandler.removeCallbacks(rootBindingTimeout)
            rootBinding = false
            isRootBackend = false
            displayService = null
            mutableState.value = State.Unavailable
        }
    }

    private val rootBinderDeathRecipient = IBinder.DeathRecipient {
        rootBinding = false
        isRootBackend = false
        displayService = null
        mutableState.value = State.Unavailable
        Log.w(TAG, "Root display-service binder died; user action is required to reconnect")
    }

    private val binderDeathRecipient = IBinder.DeathRecipient {
        if (isRootBackend) return@DeathRecipient
        mainHandler.removeCallbacks(bindingTimeout)
        displayService = null
        isBound = false
        isBinding = false
        mutableState.value = State.Unavailable
        Log.w(TAG, "Shizuku UserService binder died; user action is required to reconnect")
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            mainHandler.removeCallbacks(bindingTimeout)
            if (service == null) {
                isBinding = false
                isBound = false
                displayService = null
                mutableState.value = State.Error("Shizuku returned an empty UserService binder.")
                return
            }
            try {
                service.linkToDeath(binderDeathRecipient, 0)
                displayService = IDisplayService.Stub.asInterface(service)
                isBound = true
                isBinding = false
                mainHandler.removeCallbacks(bindingTimeout)
                mutableState.value = State.Ready
            } catch (error: Exception) {
                isBinding = false
                isBound = false
                Log.e(TAG, "Unable to initialize the AFK Screen UserService binder", error)
                mutableState.value = State.Error("Could not connect to the privileged display service: ${error.message}")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            if (isRootBackend) return
            mainHandler.removeCallbacks(bindingTimeout)
            displayService = null
            isBound = false
            isBinding = false
            mutableState.value = State.Unavailable
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refreshStatus() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        if (isRootBackend) return@OnBinderDeadListener
        mainHandler.removeCallbacks(bindingTimeout)
        displayService = null
        isBound = false
        isBinding = false
        mutableState.value = State.Unavailable
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                refreshStatus()
            } else {
                mutableState.value = State.PermissionDenied
            }
        }
    }

    @Synchronized
    fun initialize(context: Context) {
        appContext = context.applicationContext
        if (initialized) {
            refreshStatus()
            return
        }
        initialized = true
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        if (context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .getString(ACCESS_BACKEND_KEY, null) == ROOT_BACKEND
        ) {
            connectAsRoot()
        } else {
            refreshStatus()
        }
    }

    fun refreshStatus() {
        try {
            if (isRootBackend || rootBinding) return
            if (appContext?.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                    ?.getString(ACCESS_BACKEND_KEY, null) == ROOT_BACKEND
            ) {
                connectAsRoot()
                return
            }
            if (Shizuku.isPreV11() || !Shizuku.pingBinder()) {
                if (isBound || isBinding) unbindShizukuUserService()
                mainHandler.removeCallbacks(bindingTimeout)
                displayService = null
                isBound = false
                isBinding = false
                mutableState.value = State.Unavailable
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                if (!isBound || displayService == null) {
                    isBound = false
                    if (!isBinding) bindUserService()
                }
            } else {
                if (isBound || isBinding) unbindUserService()
                mutableState.value = State.PermissionRequired
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to query Shizuku availability or permission", error)
            mutableState.value = State.Error("Shizuku status check failed: ${error.message}")
        }
    }

    fun requestPermission() {
        try {
            appContext?.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                ?.edit()?.putString(ACCESS_BACKEND_KEY, "shizuku")?.apply()
            if (isRootBackend) unbindRootService()
            if (!Shizuku.pingBinder()) {
                mutableState.value = State.Unavailable
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                bindUserService()
            } else {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            }
        } catch (error: Exception) {
            Log.e(TAG, "Shizuku permission request failed", error)
            mutableState.value = State.Error("Could not request Shizuku permission: ${error.message}")
        }
    }

    fun connectAsRoot() {
        val context = appContext ?: return
        if (isRootBackend || rootBinding) return
        context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
            .edit().putString(ACCESS_BACKEND_KEY, ROOT_BACKEND).apply()
        if (isBound || isBinding) unbindShizukuUserService()
        rootBinding = true
        mutableState.value = State.Binding
        mainHandler.removeCallbacks(rootBindingTimeout)
        mainHandler.postDelayed(rootBindingTimeout, 30_000L)
        rootScope.launch {
            try {
                val shell = Shell.getShell()
                if (!shell.isRoot) {
                    withContext(Dispatchers.Main) {
                        rootBinding = false
                        clearPreferredBackend()
                        mutableState.value = State.Error("Root access was denied. Approve the superuser request, then retry.")
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    RootService.bind(
                        Intent(context, RootDisplayService::class.java)
                            .addCategory(RootService.CATEGORY_DAEMON_MODE),
                        rootServiceConnection,
                    )
                }
            } catch (error: Exception) {
                mainHandler.removeCallbacks(rootBindingTimeout)
                Log.e(TAG, "Unable to start the root display service", error)
                withContext(Dispatchers.Main) {
                    rootBinding = false
                    clearPreferredBackend()
                    mutableState.value = State.Error("Could not obtain root access: ${error.message}")
                }
            }
        }
    }

    fun bindUserService() {
        val context = appContext ?: return
        if (isRootBackend || isBound || isBinding) return
        try {
            val args = Shizuku.UserServiceArgs(
                ComponentName(context, DisplayUserService::class.java),
            )
                .daemon(true)
                .processNameSuffix("display")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE)
            isBinding = true
            mutableState.value = State.Binding
            Shizuku.bindUserService(args, serviceConnection)
            mainHandler.removeCallbacks(bindingTimeout)
            mainHandler.postDelayed(bindingTimeout, BIND_TIMEOUT_MS)
        } catch (error: Exception) {
            isBinding = false
            Log.e(TAG, "Unable to bind the Shizuku display UserService", error)
            mutableState.value = State.Error("Could not start the Shizuku service: ${error.message}")
        }
    }

    fun unbindUserService() {
        if (isRootBackend) {
            unbindRootService()
            return
        }
        unbindShizukuUserService()
    }

    private fun unbindShizukuUserService() {
        val context = appContext ?: return
        mainHandler.removeCallbacks(bindingTimeout)
        try {
            val args = Shizuku.UserServiceArgs(ComponentName(context, DisplayUserService::class.java))
                .daemon(true)
                .processNameSuffix("display")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE)
            Shizuku.unbindUserService(args, serviceConnection, true)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to unbind the Shizuku display UserService", error)
        } finally {
            displayService = null
            isBound = false
            isBinding = false
        }
    }

    private fun unbindRootService() {
        try {
            RootService.unbind(rootServiceConnection)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to unbind the root display service", error)
            mutableState.value = State.Error("Could not stop the root service cleanly: ${error.message}")
        } finally {
            mainHandler.removeCallbacks(rootBindingTimeout)
            displayService = null
            isRootBackend = false
            rootBinding = false
        }
    }

    private fun clearPreferredBackend() {
        appContext?.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
            ?.edit()?.remove(ACCESS_BACKEND_KEY)?.apply()
    }

    suspend fun startDisplay(width: Int, height: Int, densityDpi: Int, targetPackage: String): Result<Int> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Shizuku display service is not connected."))
                val id = service.startDisplay(width, height, densityDpi, targetPackage)
                if (id >= 0) Result.success(id)
                else Result.failure(IllegalStateException(service.lastError.ifBlank { "Virtual display creation failed." }))
            } catch (error: Exception) {
                Log.e(TAG, "Remote display creation failed", error)
                Result.failure(error)
            }
        }

    suspend fun stopDisplay(displayId: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            displayService?.stopDisplay(displayId)
                ?: return@withContext Result.failure(IllegalStateException("Shizuku display service is not connected."))
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Remote display stop failed for id=$displayId", error)
            Result.failure(error)
        }
    }

    suspend fun attachViewerSurface(displayId: Int, surface: Surface): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                service.attachViewerSurface(displayId, surface)
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "Could not attach viewer Surface to display $displayId", error)
                Result.failure(error)
            }
        }

    suspend fun detachViewerSurface(displayId: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            service.detachViewerSurface(displayId)
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not restore ImageReader Surface for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun setViewerActive(displayId: Int, active: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            service.setViewerActive(displayId, active)
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not update viewer state for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun setViewerKeyboardEnabled(displayId: Int, enabled: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(
                        IllegalStateException("Display service is not connected."),
                    )
                service.setViewerKeyboardEnabled(displayId, enabled)
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "Could not configure keyboard routing for display $displayId", error)
                Result.failure(error)
            }
        }

    suspend fun injectMotionEvent(displayId: Int, event: MotionEvent): Result<Unit> =
        inputInjectionMutex.withLock {
            withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                if (!service.injectMotionEvent(displayId, event)) {
                    return@withContext Result.failure(
                        IllegalStateException("MotionEvent injection was rejected for display $displayId."),
                    )
                }
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "MotionEvent injection failed for display $displayId", error)
                Result.failure(error)
            }
            }
        }

    suspend fun injectKeyEvent(displayId: Int, event: KeyEvent): Result<Unit> =
        inputInjectionMutex.withLock {
            withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                if (!service.injectKeyEvent(displayId, event)) {
                    return@withContext Result.failure(
                        IllegalStateException("KeyEvent injection was rejected for display $displayId."),
                    )
                }
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "KeyEvent injection failed for display $displayId", error)
                Result.failure(error)
            }
            }
        }

    suspend fun resizeDisplay(displayId: Int, width: Int, height: Int, densityDpi: Int): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                if (!service.resizeDisplay(displayId, width, height, densityDpi)) {
                    return@withContext Result.failure(
                        IllegalStateException("Display $displayId rejected resize to ${width}x$height @ $densityDpi."),
                    )
                }
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "Display $displayId resize failed", error)
                Result.failure(error)
            }
        }

    suspend fun getDisplaySize(displayId: Int): Result<IntArray> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            Result.success(service.getDisplaySize(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Could not query size for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun getDisplayTargetPackage(displayId: Int): Result<String> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            Result.success(service.getDisplayTargetPackage(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Could not query target package for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun getRunningTasks(displayId: Int): Result<List<DisplayTask>> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            Result.success(SessionDomain.parseDisplayTasks(service.getRunningTasks(displayId)))
        } catch (error: Exception) {
            Log.e(TAG, "Could not enumerate tasks on display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun removeTask(displayId: Int, taskId: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            check(service.removeTask(displayId, taskId)) {
                "The system did not remove task $taskId from display $displayId."
            }
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not remove task $taskId from display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun bringTaskToFront(displayId: Int, taskId: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            check(service.bringTaskToFront(displayId, taskId)) {
                "The system did not focus task $taskId on display $displayId."
            }
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not focus task $taskId on display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun forceStopPackage(packageName: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            service.forceStopPackage(packageName)
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not force-stop package $packageName", error)
            Result.failure(error)
        }
    }

    suspend fun runPackageManagementCommand(arguments: List<String>): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                Result.success(service.runPackageManagementCommand(arguments.toTypedArray()))
            } catch (error: Exception) {
                Log.e(TAG, "Package-management command failed", error)
                appContext?.let {
                    ServiceEventLog.append(it, "Package-management command failed: ${error.message}")
                }
                Result.failure(error)
            }
        }

    suspend fun launchPackageOnDisplay(
        displayId: Int,
        packageName: String,
        launchUri: String? = null,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                require(LaunchLinkDomain.validatePackageName(packageName)) {
                    "Invalid Android package name: $packageName"
                }
                if (!launchUri.isNullOrBlank()) {
                    when (val validation = LaunchLinkDomain.validate(launchUri)) {
                        is LaunchLinkValidation.Valid -> {
                            val linkOpened = try {
                                service.launchUriOnDisplay(displayId, packageName, validation.uri)
                            } catch (error: Exception) {
                                logLaunchLinkFallback(displayId, packageName, error.message ?: "link method failed")
                                false
                            }
                            if (linkOpened) return@withContext Result.success(Unit)
                            logLaunchLinkFallback(displayId, packageName, "the app did not handle the link")
                        }
                        is LaunchLinkValidation.Invalid -> {
                            logLaunchLinkFallback(displayId, packageName, validation.reason)
                        }
                    }
                }
                service.launchPackageOnDisplay(displayId, packageName)
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "Could not restart $packageName on display $displayId", error)
                appContext?.let {
                    ServiceEventLog.append(
                        it,
                        "Could not launch $packageName on display $displayId: ${error.message}",
                    )
                }
                Result.failure(error)
            }
        }

    suspend fun launchUriOnDisplay(displayId: Int, packageName: String, launchUri: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                require(LaunchLinkDomain.validatePackageName(packageName)) {
                    "Invalid Android package name: $packageName"
                }
                val validatedUri = when (val validation = LaunchLinkDomain.validate(launchUri)) {
                    is LaunchLinkValidation.Valid -> validation.uri
                    is LaunchLinkValidation.Invalid -> throw IllegalArgumentException(validation.reason)
                }
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                Result.success(service.launchUriOnDisplay(displayId, packageName, validatedUri))
            } catch (error: Exception) {
                Log.e(TAG, "Could not test launch link for $packageName on display $displayId", error)
                appContext?.let {
                    ServiceEventLog.append(
                        it,
                        "Could not test launch link for $packageName on display $displayId: ${error.message}",
                    )
                }
                Result.failure(error)
            }
        }

    private fun logLaunchLinkFallback(displayId: Int, packageName: String, reason: String) {
        val message = "Launch link for $packageName on display $displayId was not used ($reason); trying the default app launch."
        Log.w(TAG, message)
        appContext?.let { ServiceEventLog.append(it, message) }
    }

    suspend fun captureScreenshot(displayId: Int): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            Result.success(service.captureScreenshot(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Screenshot capture failed for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun setDisplayPreviewEnabled(displayId: Int, enabled: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(
                        IllegalStateException("Display service is not connected."),
                    )
                service.setDisplayPreviewEnabled(displayId, enabled)
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "Could not ${if (enabled) "enable" else "disable"} preview for display $displayId", error)
                Result.failure(error)
            }
        }

    suspend fun getDisplayPreviewFrame(displayId: Int): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(
                    IllegalStateException("Display service is not connected."),
                )
            Result.success(service.getDisplayPreviewFrame(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Could not read live preview for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun setSaverOutputPacing(displayId: Int, enabled: Boolean, intervalMs: Int): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                service.setSaverOutputPacing(displayId, enabled, intervalMs)
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "Could not update Saver output pacing for display $displayId", error)
                Result.failure(error)
            }
        }

    suspend fun refreshSaverBackgroundPolicy(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            service.refreshSaverBackgroundPolicy()
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not refresh Saver background policy", error)
            Result.failure(error)
        }
    }

    suspend fun setPhysicalDisplayPowerMode(enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            service.setPhysicalDisplayPowerMode(enabled)
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not ${if (enabled) "restore" else "turn off"} the physical display", error)
            Result.failure(error)
        }
    }

    suspend fun getPerformanceMetrics(displayId: Int): Result<String> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            Result.success(service.getPerformanceMetrics(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Could not read performance metrics for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun getResourceUsage(displayId: Int): Result<String> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(
                    IllegalStateException("Display service is not connected."),
                )
            Result.success(service.getResourceUsage(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Could not read resource usage for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun setFrameSamplingEnabled(
        displayId: Int,
        enabled: Boolean,
        maxLongSide: Int,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            service.setFrameSamplingEnabled(displayId, enabled, maxLongSide)
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not configure frame sampling for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun getLatestFrameSample(displayId: Int): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            Result.success(service.getLatestFrameSample(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Could not read the cached frame sample for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun getFrameChangeTimestamp(displayId: Int): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            Result.success(service.getFrameChangeTimestamp(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Could not read frame-change time for display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun launchHomeOnDisplay(displayId: Int): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            service.launchHomeOnDisplay(displayId)
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not launch home on display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun setViewerFrameRate(displayId: Int, framesPerSecond: Int): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                service.setViewerFrameRate(displayId, framesPerSecond)
                Result.success(Unit)
            } catch (error: Exception) {
                Log.e(TAG, "Could not set viewer frame rate for display $displayId", error)
                Result.failure(error)
            }
        }

    suspend fun startParkingActivity(displayId: Int, launchToken: String): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val service = displayService
                    ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
                Result.success(service.startParkingActivity(displayId, launchToken))
            } catch (error: Exception) {
                Log.e(TAG, "Could not start parking activity on display $displayId", error)
                Result.failure(error)
            }
        }

    suspend fun activeDisplayIds(): Result<IntArray> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Shizuku display service is not connected."))
            Result.success(service.activeDisplayIds)
        } catch (error: Exception) {
            Log.e(TAG, "Could not query active virtual displays", error)
            Result.failure(error)
        }
    }

    suspend fun isDisplayAlive(displayId: Int): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            Result.success(service.isDisplayAlive(displayId))
        } catch (error: Exception) {
            Log.e(TAG, "Could not check liveness of display $displayId", error)
            Result.failure(error)
        }
    }

    suspend fun runDiagnostics(width: Int, height: Int, densityDpi: Int): Result<String> =
        withContext(Dispatchers.IO) {
            if (isRootBackend) {
                val service = displayService
                    ?: return@withContext Result.success("Root access active\nDisplay service connected: false")
                return@withContext try {
                    val backendInfo = service.getBackendInfo()
                    val displayResult = service.runDisplayDiagnostics(width, height, densityDpi)
                    val backendLogs = service.getDiagnosticsLog()
                    Result.success(
                        "Root access active\nDisplay service connected: true\n\n$backendInfo\n" +
                            "$displayResult\n\nBackend logs:\n$backendLogs",
                    )
                } catch (error: Exception) {
                    Log.e(TAG, "The root backend diagnostics Binder call failed", error)
                    Result.success(
                        "Root backend diagnostics failed:\n${Log.getStackTraceString(error)}",
                    )
                }
            }
            val binderAlive = try {
                Shizuku.pingBinder()
            } catch (error: Exception) {
                Log.e(TAG, "Diagnostics could not ping the Shizuku binder", error)
                return@withContext Result.success(
                    "Shizuku binder alive: check failed\n${Log.getStackTraceString(error)}",
                )
            }
            val permissionGranted = try {
                binderAlive && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            } catch (error: Exception) {
                Log.e(TAG, "Diagnostics could not check Shizuku permission", error)
                return@withContext Result.success(
                    "Shizuku binder alive: $binderAlive\nPermission check failed\n${Log.getStackTraceString(error)}",
                )
            }
            val connectionState = when (val current = mutableState.value) {
                is State.Error -> "Error: ${current.message}"
                else -> current.toString()
            }
            val header = "Shizuku binder alive: $binderAlive\n" +
                "Shizuku permission granted: $permissionGranted\n" +
                "Display service state: $connectionState"
            if (!binderAlive || !permissionGranted) {
                return@withContext Result.success(header)
            }

            val service = displayService
                ?: return@withContext Result.success("$header\nDisplay UserService connected: false")
            try {
                val backendInfo = service.getBackendInfo()
                val displayResult = service.runDisplayDiagnostics(width, height, densityDpi)
                val backendLogs = service.getDiagnosticsLog()
                Result.success(
                    "$header\nDisplay UserService connected: true\n\n$backendInfo\n" +
                        "$displayResult\n\nBackend logs:\n$backendLogs",
                )
            } catch (error: Exception) {
                Log.e(TAG, "The backend diagnostics Binder call failed", error)
                Result.success(
                    "$header\nDisplay UserService diagnostics failed:\n${Log.getStackTraceString(error)}",
                )
            }
        }

    suspend fun getDiagnosticsLog(): Result<String> = withContext(Dispatchers.IO) {
        try {
            Result.success(
                displayService?.getDiagnosticsLog()
                    ?: "Display service is not connected. Connect through Shizuku or root, then run diagnostics.",
            )
        } catch (error: Exception) {
            Log.e(TAG, "Could not read diagnostic log from the UserService", error)
            Result.failure(error)
        }
    }

    suspend fun clearDiagnostics(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val service = displayService
                ?: return@withContext Result.failure(IllegalStateException("Display service is not connected."))
            service.clearDiagnostics()
            Result.success(Unit)
        } catch (error: Exception) {
            Log.e(TAG, "Could not clear backend diagnostics", error)
            Result.failure(error)
        }
    }
}
