package dev.afkscreen

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.AtomicFile
import android.graphics.PixelFormat
import android.graphics.Bitmap
import android.graphics.Color
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.util.Log
import androidx.annotation.Keep
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.lang.reflect.Method
import java.util.concurrent.TimeUnit
import java.util.concurrent.CompletableFuture
import java.util.ArrayDeque
import org.json.JSONObject

class DisplayUserService @Keep constructor(context: Context) : IDisplayService.Stub() {
    private data class SessionResources(
        val display: VirtualDisplay,
        var reader: ImageReader,
        var width: Int,
        var height: Int,
        var densityDpi: Int,
        val targetPackage: String?,
        var saverOriginalResolution: DisplayResolution? = null,
        var viewerSurface: Surface? = null,
        var dimmedViewerSurface: Surface? = null,
        var dimmedSaverEnabled: Boolean = false,
        @Volatile var screenshotWaiter: CompletableFuture<ByteArray>? = null,
        @Volatile var previewEnabled: Boolean = false,
        @Volatile var latestPreviewFrame: ByteArray? = null,
        @Volatile var lastPreviewFrameAt: Long = 0L,
        var saverEnabled: Boolean = false,
        var outputIntervalMs: Int = DEFAULT_SAVER_OUTPUT_INTERVAL_MS,
        var outputDrainRunnable: Runnable? = null,
        var frameSamplingEnabled: Boolean = false,
        var frameSampleMaxLongSide: Int = 480,
        var latestFrameSample: ByteArray? = null,
        var lastFrameSampleAt: Long = 0L,
        var lastFrameChangeAt: Long = 0L,
        var lastFrameFingerprint: FrameFingerprint? = null,
        val acquiredFrameTimes: ArrayDeque<Long> = ArrayDeque(),
        val consumerWakeTimes: ArrayDeque<Long> = ArrayDeque(),
    )

    private data class FlagValue(val value: Int)
    private data class TaskOnDisplay(val taskId: Int, val component: android.content.ComponentName?)

    private val context = context.applicationContext
    private val identityContext = BackendIdentityContext(this.context)
    private val physicalDisplayRecoveryFile = AtomicFile(File(PHYSICAL_DISPLAY_RECOVERY_PATH))
    private val imageThread = HandlerThread("AFKScreen-ImageDrain").apply { start() }
    private val imageHandler = Handler(imageThread.looper)
    private val saverPolicyThread = HandlerThread("AFKScreen-SaverPolicy").apply { start() }
    private val saverPolicyHandler = Handler(saverPolicyThread.looper)
    private val sessions = linkedMapOf<Int, SessionResources>()
    private val diagnosticBuffer = StringBuilder()
    private val saverDozeAddedWhitelist = mutableSetOf<String>()
    private val saverForceStoppedPackages = mutableSetOf<String>()
    private var saverDozeActive = false
    private var physicalDisplayPoweredOff = false
    private var cachedSystemServerDisplayControl: Class<*>? = null
    private val saverPolicyRunnable = Runnable {
        synchronized(this) {
            runCatching { syncSaverBackgroundPolicyLocked() }
                .onFailure { recordDiagnostic("Periodic Saver app policy update failed.", it) }
        }
    }

    @Volatile
    private var lastError = ""

    @Volatile
    private var identityDisplayManager: DisplayManager? = null
    @Volatile
    private var inputDisplayIdSetter: Method? = null
    @Volatile
    private var inputInjectionMethod: Method? = null

    init {
        val legacyRecoveryPending = try {
            this.context.getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE)
                .getBoolean(LEGACY_PHYSICAL_DISPLAY_POWER_OFF_KEY, false)
        } catch (error: Exception) {
            recordDiagnostic("Could not read the legacy physical display recovery state.", error)
            false
        }
        physicalDisplayPoweredOff = readPhysicalDisplayRecoveryState() || legacyRecoveryPending
        if (physicalDisplayPoweredOff) {
            runCatching { setPhysicalDisplayPowerMode(enabled = true) }
                .onFailure {
                    recordDiagnostic("Could not restore physical display power during service startup.", it)
                }
        }
        recordDiagnostic(
            "UserService started; appContextPackage=${this.context.packageName}; " +
                "backendUid=${identityContext.backendUid}; backendPackage=${identityContext.backendPackageName}; " +
                "process=${Application.getProcessName()}",
        )
    }

    override fun setFrameSamplingEnabled(displayId: Int, enabled: Boolean, maxLongSide: Int) {
        require(maxLongSide in setOf(320, 480, 720)) { "Frame sample long side must be 320, 480, or 720 pixels." }
        synchronized(this) {
            val session = sessions[displayId]
                ?: throw IllegalStateException("Cannot configure frame sampling: display $displayId is not active.")
            session.frameSamplingEnabled = enabled
            session.frameSampleMaxLongSide = maxLongSide
            if (!enabled) {
                session.latestFrameSample = null
                session.lastFrameFingerprint = null
                session.lastFrameSampleAt = 0L
                session.lastFrameChangeAt = 0L
            }
            recordDiagnostic("Frame sampling ${if (enabled) "enabled" else "disabled"} for display $displayId.")
        }
    }

    override fun getLatestFrameSample(displayId: Int): ByteArray = synchronized(this) {
        val session = sessions[displayId]
            ?: throw IllegalStateException("Cannot read frame sample: display $displayId is not active.")
        session.latestFrameSample?.copyOf() ?: byteArrayOf()
    }

    override fun getFrameChangeTimestamp(displayId: Int): Long = synchronized(this) {
        sessions[displayId]?.lastFrameChangeAt
            ?: throw IllegalStateException("Cannot read frame status: display $displayId is not active.")
    }

    override fun setDisplayPreviewEnabled(displayId: Int, enabled: Boolean) {
        synchronized(this) {
            val session = sessions[displayId]
                ?: throw IllegalStateException("Cannot update preview: display $displayId is not active.")
            check(!enabled || !session.saverEnabled) {
                "Live preview is unavailable while Saver is enabled."
            }
            session.previewEnabled = enabled
            if (enabled) session.lastPreviewFrameAt = 0L
        }
    }

    private fun fingerprint(image: Image): FrameFingerprint {
        val plane = image.planes.firstOrNull()
            ?: throw IllegalStateException("ImageReader returned an image without pixel planes.")
        val values = ArrayList<Int>(FrameFingerprint.PIXELS_PER_FINGERPRINT)
        val buffer = plane.buffer
        for (sampleY in 0 until FrameFingerprint.SIDE) {
            val y = ((sampleY + 0.5) * image.height / FrameFingerprint.SIDE)
                .toInt().coerceIn(0, image.height - 1)
            for (sampleX in 0 until FrameFingerprint.SIDE) {
                val x = ((sampleX + 0.5) * image.width / FrameFingerprint.SIDE)
                    .toInt().coerceIn(0, image.width - 1)
                val offset = y * plane.rowStride + x * plane.pixelStride
                val red = buffer.get(offset).toInt() and 0xff
                val green = buffer.get(offset + 1).toInt() and 0xff
                val blue = buffer.get(offset + 2).toInt() and 0xff
                values += (red * 77 + green * 150 + blue * 29) shr 8
            }
        }
        return FrameFingerprint(values)
    }

    override fun setSaverOutputPacing(displayId: Int, enabled: Boolean, intervalMs: Int) {
        require(!enabled || intervalMs in SAVER_OUTPUT_INTERVALS_MS) {
            "Saver output interval must be 500, 1000, 2000, or 5000 milliseconds."
        }
        synchronized(this) {
            val session = sessions[displayId]
                ?: throw IllegalStateException("Cannot configure Saver: display $displayId is not active.")
            if (enabled) {
                val original = session.saverOriginalResolution
                    ?: DisplayResolution(session.width, session.height, session.densityDpi)
                val incompatiblePackages = UnifiedPocketSettings.saverResizeIncompatiblePackages(context)
                val target = if (
                    UnifiedPocketSettings.reduceResolutionInSaver(context) &&
                    session.viewerSurface?.isValid != true &&
                    session.targetPackage?.let { it !in incompatiblePackages } != false
                ) {
                    SaverDomain.scaledResolution(
                        original.width,
                        original.height,
                        original.densityDpi,
                        UnifiedPocketSettings.saverResolutionScale(context),
                    )
                } else {
                    original
                }
                resizeDisplayLocked(session, target)
                session.saverOriginalResolution = original
                session.saverEnabled = true
                session.outputIntervalMs = intervalMs
                session.previewEnabled = false
            } else {
                session.saverOriginalResolution?.let { resizeDisplayLocked(session, it) }
                session.saverOriginalResolution = null
                session.saverEnabled = false
            }
            applyOutputPacingLocked(session)
            syncSaverBackgroundPolicyLocked()
            recordDiagnostic(
                "Saver ${if (enabled) "enabled" else "disabled"}; displayId=$displayId; " +
                    "size=${session.width}x${session.height} @ ${session.densityDpi} dpi; " +
                    "intervalMs=${session.outputIntervalMs}; viewerAttached=${session.viewerSurface != null}.",
            )
        }
    }

    override fun setViewerDimmedSaver(displayId: Int, enabled: Boolean, intervalMs: Int) {
        require(!enabled || intervalMs in SAVER_OUTPUT_INTERVALS_MS) {
            "Saver output interval must be 500, 1000, 2000, or 5000 milliseconds."
        }
        synchronized(this) {
            val session = sessions[displayId]
                ?: throw IllegalStateException("Cannot configure dimmed Saver: display $displayId is not active.")
            if (enabled == session.dimmedSaverEnabled) return
            if (enabled) {
                val original = session.saverOriginalResolution
                    ?: DisplayResolution(session.width, session.height, session.densityDpi)
                val previousResolution = DisplayResolution(session.width, session.height, session.densityDpi)
                val previousOriginalResolution = session.saverOriginalResolution
                val previousSaverEnabled = session.saverEnabled
                val previousIntervalMs = session.outputIntervalMs
                val viewerSurface = session.viewerSurface?.takeIf { it.isValid }
                    ?: session.dimmedViewerSurface?.takeIf { it.isValid }
                val target = if (
                    UnifiedPocketSettings.reduceResolutionInSaver(context) &&
                    session.targetPackage?.let {
                        it !in UnifiedPocketSettings.saverResizeIncompatiblePackages(context)
                    } != false
                ) {
                    SaverDomain.scaledResolution(
                        original.width,
                        original.height,
                        original.densityDpi,
                        UnifiedPocketSettings.saverResolutionScale(context),
                    )
                } else {
                    original
                }
                try {
                    session.dimmedViewerSurface = viewerSurface
                    session.viewerSurface = null
                    session.display.setSurface(session.reader.surface)
                    session.saverOriginalResolution = original
                    session.saverEnabled = true
                    session.outputIntervalMs = intervalMs
                    session.previewEnabled = false
                    resizeDisplayLocked(session, target)
                    session.dimmedSaverEnabled = true
                    applyOutputPacingLocked(session)
                } catch (error: Exception) {
                    session.dimmedSaverEnabled = false
                    session.viewerSurface = viewerSurface
                    session.dimmedViewerSurface = null
                    session.saverOriginalResolution = previousOriginalResolution
                    session.saverEnabled = previousSaverEnabled
                    session.outputIntervalMs = previousIntervalMs
                    runCatching {
                        resizeDisplayLocked(session, previousResolution)
                        session.display.setSurface(viewerSurface ?: session.reader.surface)
                        applyOutputPacingLocked(session)
                    }.onFailure { rollbackError ->
                        recordDiagnostic("Could not roll back dimmed Saver for display $displayId.", rollbackError)
                    }
                    throw IllegalStateException("Could not enable dimmed Saver for display $displayId.", error)
                }
            } else {
                val original = session.saverOriginalResolution
                    ?: DisplayResolution(session.width, session.height, session.densityDpi)
                val dimmedResolution = DisplayResolution(session.width, session.height, session.densityDpi)
                val viewerSurface = session.dimmedViewerSurface?.takeIf { it.isValid }
                try {
                    session.viewerSurface = null
                    resizeDisplayLocked(session, original)
                    if (viewerSurface != null) {
                        session.display.setSurface(viewerSurface)
                        session.viewerSurface = viewerSurface
                    }
                    session.saverEnabled = false
                    session.saverOriginalResolution = null
                    session.dimmedSaverEnabled = false
                    session.dimmedViewerSurface = null
                    applyOutputPacingLocked(session)
                } catch (error: Exception) {
                    if (session.viewerSurface == null) {
                        runCatching { resizeDisplayLocked(session, dimmedResolution) }
                            .onFailure { rollbackError ->
                                recordDiagnostic(
                                    "Could not restore dimmed Saver after disable failed for display $displayId.",
                                    rollbackError,
                                )
                            }
                    }
                    throw IllegalStateException("Could not disable dimmed Saver for display $displayId.", error)
                }
            }
            syncSaverBackgroundPolicyLocked()
            recordDiagnostic(
                "Dimmed Saver ${if (enabled) "enabled" else "disabled"}; displayId=$displayId; " +
                    "size=${session.width}x${session.height} @ ${session.densityDpi} dpi; " +
                    "viewerSurfaceAttached=${session.viewerSurface != null}.",
            )
        }
    }

    override fun getPerformanceMetrics(displayId: Int): String {
        val snapshot = synchronized(this) {
            val session = sessions[displayId]
                ?: throw IllegalStateException("Cannot read performance metrics: display $displayId is not active.")
            val now = SystemClock.elapsedRealtime()
            trimMetricWindow(session.acquiredFrameTimes, now)
            trimMetricWindow(session.consumerWakeTimes, now)
            PerformanceSnapshot(
                framesPerSecond = session.acquiredFrameTimes.size / METRICS_WINDOW_SECONDS,
                wakeupsPerSecond = session.consumerWakeTimes.size / METRICS_WINDOW_SECONDS,
                bufferBytes = SessionDomain.estimatedDisplayBufferBytes(session.width, session.height),
                targetPackage = session.targetPackage,
                saverEnabled = session.saverEnabled,
                outputIntervalMs = session.outputIntervalMs,
                previewEnabled = session.previewEnabled,
                viewerAttached = session.viewerSurface?.isValid == true,
            )
        }

        val resumedOnDisplay = snapshot.targetPackage?.let { packageName ->
            readResumedActivityOnDisplay(packageName, displayId)
        }
        val processStats = if (UnifiedPocketSettings.showMemoryAndCpu(context)) {
            snapshot.targetPackage?.let(::readProcessStats)
        } else null
        val metrics = JSONObject()
            .put("displayId", displayId)
            .put("framesPerSecond5s", snapshot.framesPerSecond)
            .put("consumerWakeupsPerSecond5s", snapshot.wakeupsPerSecond)
            .put("estimatedBufferBytes", snapshot.bufferBytes)
            .put("hostedAppResumed", resumedOnDisplay ?: JSONObject.NULL)
            .put("hostedAppResumeKnown", resumedOnDisplay != null)
            .put("saverEnabled", snapshot.saverEnabled)
            .put("outputIntervalMs", snapshot.outputIntervalMs)
            .put("previewEnabled", snapshot.previewEnabled)
            .put("viewerAttached", snapshot.viewerAttached)
            .put("memoryPssMb", processStats?.first ?: JSONObject.NULL)
            .put("cpuPercent", processStats?.second ?: JSONObject.NULL)
            .toString()
        synchronized(this) { recordDiagnostic("Performance metrics; $metrics") }
        return metrics
    }

    override fun refreshSaverBackgroundPolicy() {
        synchronized(this) {
            syncSaverBackgroundPolicyLocked()
        }
    }

    override fun setPhysicalDisplayPowerMode(enabled: Boolean) {
        synchronized(this) {
            if (enabled == !physicalDisplayPoweredOff) return
            try {
                if (!enabled) {
                    persistPhysicalDisplayRecoveryState(poweredOff = true)
                }
                val surfaceControl = Class.forName("android.view.SurfaceControl")
                check(
                    HiddenApiBypass.addHiddenApiExemptions("Landroid/view/SurfaceControl;"),
                ) { "HiddenApiBypass rejected the SurfaceControl exemption." }
                val displayTokens = physicalDisplayTokens(surfaceControl)
                val powerMode = if (enabled) PHYSICAL_DISPLAY_POWER_MODE_NORMAL else PHYSICAL_DISPLAY_POWER_MODE_OFF
                displayTokens.forEach { token ->
                    HiddenApiBypass.getDeclaredMethod(
                        surfaceControl,
                        "setDisplayPowerMode",
                        android.os.IBinder::class.java,
                        Int::class.javaPrimitiveType,
                    ).invoke(null, token, powerMode)
                }
                physicalDisplayPoweredOff = !enabled
                if (enabled) persistPhysicalDisplayRecoveryState(poweredOff = false)
                recordDiagnostic("Physical display power mode set to ${if (enabled) "NORMAL" else "OFF"}.")
            } catch (error: Exception) {
                val cause = (error as? java.lang.reflect.InvocationTargetException)?.targetException ?: error
                recordDiagnostic(
                    "Could not set physical display power mode to ${if (enabled) "NORMAL" else "OFF"}.",
                    cause,
                )
                throw IllegalStateException(
                    "Could not set physical display power mode: ${cause.message}",
                    cause,
                )
            }
        }
    }

    private fun persistPhysicalDisplayRecoveryState(poweredOff: Boolean) {
        val output = try {
            physicalDisplayRecoveryFile.startWrite()
        } catch (error: IOException) {
            throw IllegalStateException("Could not open the physical display recovery file.", error)
        }
        try {
            output.write(if (poweredOff) 1 else 0)
            physicalDisplayRecoveryFile.finishWrite(output)
        } catch (error: IOException) {
            physicalDisplayRecoveryFile.failWrite(output)
            throw IllegalStateException("Could not write the physical display recovery file.", error)
        }
    }

    private fun readPhysicalDisplayRecoveryState(): Boolean {
        return try {
            physicalDisplayRecoveryFile.openRead().use { it.read() == 1 }
        } catch (_: FileNotFoundException) {
            false
        } catch (error: IOException) {
            recordDiagnostic("Could not read the physical display recovery file.", error)
            false
        }
    }

    private fun physicalDisplayTokens(surfaceControl: Class<*>): List<android.os.IBinder> {
        val honorAndroid14 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            Build.BRAND.equals("honor", ignoreCase = true) &&
            runCatching {
                HiddenApiBypass.getDeclaredMethod(surfaceControl, "getInternalDisplayToken")
            }.isSuccess
        if (honorAndroid14) {
            val token = HiddenApiBypass.getDeclaredMethod(surfaceControl, "getInternalDisplayToken").invoke(null)
            return listOf(
                token as? android.os.IBinder
                    ?: throw IllegalStateException("Android did not provide an internal display token."),
            )
        }
        val surfaceControlIdsMethod = runCatching {
            HiddenApiBypass.getDeclaredMethod(surfaceControl, "getPhysicalDisplayIds")
        }.getOrNull()
        if (surfaceControlIdsMethod == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return listOf(internalDisplayToken(surfaceControl))
        }
        val displayControl = if (surfaceControlIdsMethod == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            systemServerDisplayControl()
        } else {
            null
        }
        val idsClass = displayControl ?: surfaceControl
        val idsMethod = surfaceControlIdsMethod ?: HiddenApiBypass.getDeclaredMethod(
            idsClass,
            "getPhysicalDisplayIds",
        )
        val physicalIds = idsMethod.invoke(null) as? LongArray
            ?: throw IllegalStateException("Android did not return physical display IDs.")
        if (physicalIds.isNotEmpty()) {
            return physicalIds.map { physicalId ->
                val token = HiddenApiBypass.getDeclaredMethod(
                    idsClass,
                    "getPhysicalDisplayToken",
                    Long::class.javaPrimitiveType,
                ).invoke(null, physicalId)
                token as? android.os.IBinder
                    ?: throw IllegalStateException("Android returned an invalid token for physical display $physicalId.")
            }
        }
        check(surfaceControlIdsMethod == null && displayControl == null) {
            "Android reported no physical displays."
        }

        return listOf(internalDisplayToken(surfaceControl))
    }

    private fun internalDisplayToken(surfaceControl: Class<*>): android.os.IBinder {
        val token = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            HiddenApiBypass.getDeclaredMethod(
                surfaceControl,
                "getBuiltInDisplay",
                Int::class.javaPrimitiveType,
            ).invoke(null, BUILT_IN_DISPLAY_ID_MAIN)
        } else {
            HiddenApiBypass.getDeclaredMethod(surfaceControl, "getInternalDisplayToken").invoke(null)
        }
        return token as? android.os.IBinder
            ?: throw IllegalStateException("Android did not provide an internal display token.")
    }

    private fun systemServerDisplayControl(): Class<*> {
        cachedSystemServerDisplayControl?.let { return it }
        check(
            HiddenApiBypass.addHiddenApiExemptions(
                "Lcom/android/internal/os/ClassLoaderFactory;",
                "Lcom/android/server/display/DisplayControl;",
                "Ljava/lang/Runtime;",
            ),
        ) { "HiddenApiBypass rejected Android 14+ display API exemptions." }
        val className = "com.android.server.display.DisplayControl"
        val existingClassLoaders = listOfNotNull(
            ClassLoader.getSystemClassLoader(),
            Thread.currentThread().contextClassLoader,
            DisplayUserService::class.java.classLoader,
        ).distinct()
        for (existingClassLoader in existingClassLoaders) {
            val existingClass = try {
                existingClassLoader.loadClass(className)
            } catch (_: ClassNotFoundException) {
                continue
            }
            cachedSystemServerDisplayControl = existingClass
            recordDiagnostic(
                "Using existing Android system-server DisplayControl class loader " +
                    "${existingClass.classLoader}.",
            )
            return existingClass
        }

        val factory = Class.forName("com.android.internal.os.ClassLoaderFactory")
        val classLoader = HiddenApiBypass.getDeclaredMethod(
            factory,
            "createClassLoader",
            String::class.java,
            String::class.java,
            String::class.java,
            ClassLoader::class.java,
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            String::class.java,
        ).invoke(
            null,
            android.system.Os.getenv("SYSTEMSERVERCLASSPATH")
                ?: throw IllegalStateException("SYSTEMSERVERCLASSPATH is unavailable."),
            null,
            null,
            ClassLoader.getSystemClassLoader(),
            0,
            true,
            null,
        ) as? ClassLoader ?: throw IllegalStateException("Could not create the system-server class loader.")
        val displayControl = classLoader.loadClass(className)
        HiddenApiBypass.getDeclaredMethod(
            Runtime::class.java,
            "loadLibrary0",
            Class::class.java,
            String::class.java,
        ).apply { isAccessible = true }
            .invoke(Runtime.getRuntime(), displayControl, "android_servers")
        cachedSystemServerDisplayControl = displayControl
        return displayControl
    }

    override fun getResourceUsage(displayId: Int): String {
        val snapshot = synchronized(this) {
            val session = sessions[displayId]
                ?: throw IllegalStateException("Cannot read resource usage: display $displayId is not active.")
            val now = SystemClock.elapsedRealtime()
            trimMetricWindow(session.acquiredFrameTimes, now)
            trimMetricWindow(session.consumerWakeTimes, now)
            PerformanceSnapshot(
                framesPerSecond = session.acquiredFrameTimes.size / METRICS_WINDOW_SECONDS,
                wakeupsPerSecond = session.consumerWakeTimes.size / METRICS_WINDOW_SECONDS,
                bufferBytes = SessionDomain.estimatedDisplayBufferBytes(session.width, session.height),
                targetPackage = session.targetPackage,
                saverEnabled = session.saverEnabled,
                outputIntervalMs = session.outputIntervalMs,
                previewEnabled = session.previewEnabled,
                viewerAttached = session.viewerSurface?.isValid == true,
            )
        }
        val displaySize = synchronized(this) {
            sessions[displayId]?.let { DisplayResolution(it.width, it.height, it.densityDpi) }
        } ?: throw IllegalStateException("Display $displayId stopped while reading resource usage.")
        val packages = (queryTasksOnDisplay(displayId).mapNotNull { it.component?.packageName } +
            listOfNotNull(snapshot.targetPackage)).distinct()
        val cpuOutput = if (UnifiedPocketSettings.showMemoryAndCpu(context)) {
            runCatching { runCommand(listOf("dumpsys", "cpuinfo")) }
                .onFailure { recordDiagnostic("Could not read CPU usage for display $displayId.", it) }
                .getOrNull()
        } else {
            null
        }
        val appStats = packages.map { packageName ->
            val memoryPssMb = if (UnifiedPocketSettings.showMemoryAndCpu(context)) {
                runCatching { readProcessPss(packageName) }
                    .onFailure { recordDiagnostic("Could not read memory usage for $packageName.", it) }
                    .getOrNull()
            } else {
                null
            }
            val cpuPercent = cpuOutput?.let { readCpuPercent(packageName, it) }
            JSONObject()
                .put("packageName", packageName)
                .put("memoryPssMb", memoryPssMb ?: JSONObject.NULL)
                .put("cpuPercent", cpuPercent ?: JSONObject.NULL)
        }
        val memoryInfo = android.app.ActivityManager.MemoryInfo()
        context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(memoryInfo)
        val sessionPssMb = appStats.sumOf {
            if (it.isNull("memoryPssMb")) 0 else it.optInt("memoryPssMb")
        }
        val sessionCpuPercent = appStats.sumOf {
            if (it.isNull("cpuPercent")) 0.0 else it.optDouble("cpuPercent")
        }
        val result = JSONObject()
            .put("displayId", displayId)
            .put("width", displaySize.width)
            .put("height", displaySize.height)
            .put("densityDpi", displaySize.densityDpi)
            .put("framesPerSecond5s", snapshot.framesPerSecond)
            .put("consumerWakeupsPerSecond5s", snapshot.wakeupsPerSecond)
            .put("displayBufferBytes", snapshot.bufferBytes)
            .put("sessionMemoryPssMb", if (appStats.isEmpty()) JSONObject.NULL else sessionPssMb)
            .put("sessionCpuPercent", if (cpuOutput == null) JSONObject.NULL else sessionCpuPercent)
            .put("deviceTotalRamMb", memoryInfo.totalMem / (1024 * 1024))
            .put("deviceAvailableRamMb", memoryInfo.availMem / (1024 * 1024))
            .put("saverEnabled", snapshot.saverEnabled)
            .put("viewerAttached", snapshot.viewerAttached)
            .put("apps", org.json.JSONArray(appStats))
        recordDiagnostic(
            "Resource usage read; displayId=$displayId; apps=${packages.size}; " +
                "bufferBytes=${snapshot.bufferBytes}.",
        )
        return result.toString()
    }

    private data class PerformanceSnapshot(
        val framesPerSecond: Double,
        val wakeupsPerSecond: Double,
        val bufferBytes: Long,
        val targetPackage: String?,
        val saverEnabled: Boolean,
        val outputIntervalMs: Int,
        val previewEnabled: Boolean,
        val viewerAttached: Boolean,
    )

    private fun readResumedActivityOnDisplay(packageName: String, displayId: Int): Boolean? {
        val process = try {
            ProcessBuilder("dumpsys", "activity", "activities")
                .redirectErrorStream(true)
                .start()
        } catch (error: Exception) {
            synchronized(this) {
                recordDiagnostic("Could not inspect resumed activity for display $displayId.", error)
            }
            return null
        }
        val output = ByteArrayOutputStream()
        var overflow = false
        val reader = Thread({
            process.inputStream.use { input ->
                val buffer = ByteArray(8_192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total <= MAX_ACTIVITY_DUMP_BYTES) output.write(buffer, 0, count) else overflow = true
                }
            }
        }, "AFKScreen-ActivityDump").apply { isDaemon = true }
        reader.start()
        if (!process.waitFor(ACTIVITY_DUMP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            reader.join(1_000)
            synchronized(this) {
                recordDiagnostic("Timed out checking resumed activity on display $displayId.")
            }
            return null
        }
        reader.join(1_000)
        if (reader.isAlive || overflow || process.exitValue() != 0) {
            synchronized(this) {
                recordDiagnostic("Could not reliably inspect resumed activity on display $displayId.")
            }
            return null
        }
        return SaverDomain.resumedActivityOnDisplay(
            output.toString(Charsets.UTF_8.name()),
            packageName,
            displayId,
        )
    }

    private fun trimMetricWindow(times: ArrayDeque<Long>, now: Long) {
        while (times.isNotEmpty() && now - times.first() > METRICS_WINDOW_MS) times.removeFirst()
    }

    private fun applyOutputPacingLocked(session: SessionResources) {
        val reader = session.reader
        session.outputDrainRunnable?.let(imageHandler::removeCallbacks)
        session.outputDrainRunnable = null
        val viewerAttached = session.viewerSurface?.isValid == true
        val shouldPace = session.saverEnabled && !viewerAttached
        val shouldListen = !session.saverEnabled && !viewerAttached
        reader.setOnImageAvailableListener(if (shouldListen) ::drainImages else null, if (shouldListen) imageHandler else null)
        if (shouldPace) scheduleOutputDrainLocked(session)
    }

    private fun syncSaverBackgroundPolicyLocked() {
        val saverActive = sessions.values.any { it.saverEnabled }
        val shouldForceDoze = saverActive && UnifiedPocketSettings.enableSaverDoze(context)
        val selectedPackages = UnifiedPocketSettings.saverForceStopPackages(context)
        val automaticBackgroundStop = UnifiedPocketSettings.forceStopBackgroundAppsInSaver(context)
        val shouldForceStopApps = saverActive &&
            UnifiedPocketSettings.forceStopAppsInSaver(context) &&
            (selectedPackages.isNotEmpty() || automaticBackgroundStop)
        saverPolicyHandler.removeCallbacks(saverPolicyRunnable)
        if (saverActive && shouldForceStopApps) {
            saverPolicyHandler.postDelayed(saverPolicyRunnable, SAVER_APP_POLICY_INTERVAL_MS)
        }
        try {
            val protectedPackages = if (shouldForceDoze || shouldForceStopApps) {
                saverProtectedPackagesLocked()
            } else {
                setOf(context.packageName)
            }
            if (shouldForceDoze) {
                val whitelist = runCommand(listOf("cmd", "deviceidle", "whitelist"))
                val additions = protectedPackages.filterNot {
                    BackgroundProtectionDomain.isPackageWhitelisted(whitelist, it)
                }
                try {
                    additions.forEach { packageName ->
                        runCommand(listOf("cmd", "deviceidle", "whitelist", "+$packageName"))
                        saverDozeAddedWhitelist += packageName
                    }
                    if (!saverDozeActive) runCommand(listOf("cmd", "deviceidle", "force-idle"))
                    saverDozeActive = true
                } catch (error: Exception) {
                    if (!saverDozeActive) {
                        additions.filter { it in saverDozeAddedWhitelist }.forEach { packageName ->
                            runCatching {
                                runCommand(listOf("cmd", "deviceidle", "whitelist", "-$packageName"))
                                saverDozeAddedWhitelist -= packageName
                            }.onFailure {
                                recordDiagnostic("Could not roll back Doze whitelist for $packageName.", it)
                            }
                        }
                    }
                    throw error
                }
            } else if (saverDozeActive || saverDozeAddedWhitelist.isNotEmpty()) {
                if (saverDozeActive) {
                    runCommand(listOf("cmd", "deviceidle", "unforce"))
                    saverDozeActive = false
                }
                saverDozeAddedWhitelist.toList().forEach { packageName ->
                    val currentlyWhitelisted = BackgroundProtectionDomain.isPackageWhitelisted(
                        runCommand(listOf("cmd", "deviceidle", "whitelist")),
                        packageName,
                    )
                    if (currentlyWhitelisted) {
                        runCommand(listOf("cmd", "deviceidle", "whitelist", "-$packageName"))
                    }
                    saverDozeAddedWhitelist -= packageName
                }
            }

            if (shouldForceStopApps) {
                val installedApps = context.packageManager.getInstalledApplications(0)
                val installedPackages = installedApps.mapTo(mutableSetOf()) { it.packageName }
                val processSnapshot = SaverAppPolicyDomain.runningProcessSnapshot(
                    runCommand(listOf("dumpsys", "activity", "processes")),
                    installedPackages,
                )
                check(processSnapshot.parsedProcessCount > 0) {
                    "Android's process list contained no recognizable process states."
                }
                val userPackages = installedApps.asSequence()
                    .filter { it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0 }
                    .mapTo(mutableSetOf()) { it.packageName }
                val effectiveProtectedPackages = protectedPackages + processSnapshot.foregroundPackages
                val targets = SaverAppPolicyDomain.packagesToForceStop(
                    installedPackages = installedPackages,
                    selectedPackages = selectedPackages,
                    protectedPackages = effectiveProtectedPackages,
                    mode = UnifiedPocketSettings.saverForceStopMode(context),
                    automaticPackages = if (automaticBackgroundStop) {
                        processSnapshot.backgroundPackages.intersect(userPackages)
                    } else {
                        emptySet()
                    },
                )
                saverForceStoppedPackages.retainAll(targets)
                val failures = mutableListOf<String>()
                (targets - saverForceStoppedPackages).forEach { packageName ->
                    try {
                        runCommand(listOf("am", "force-stop", packageName))
                        saverForceStoppedPackages += packageName
                    } catch (error: Exception) {
                        failures += "$packageName: ${error.message}"
                    }
                }
                check(failures.isEmpty()) {
                    "Could not force-stop selected Saver apps: ${failures.joinToString("; ")}."
                }
            } else {
                saverForceStoppedPackages.clear()
            }
        } catch (error: Exception) {
            lastError = "Could not apply Saver Doze/force-stop policy: ${error.message}"
            recordDiagnostic(lastError, error)
            throw IllegalStateException(lastError, error)
        }
        recordDiagnostic(
            "Saver background policy synced; saverActive=$saverActive; forcedDoze=$saverDozeActive; " +
                "forceStopped=${saverForceStoppedPackages.size}.",
        )
    }

    private fun saverProtectedPackagesLocked(): Set<String> = buildSet {
        add(context.packageName)
        sessions.values.forEach { session ->
            session.targetPackage?.let(::add)
            queryTasksOnDisplay(session.display.display.displayId)
                .mapNotNull { it.component?.packageName }
                .forEach(::add)
        }
    }

    private fun scheduleOutputDrainLocked(session: SessionResources) {
        val expectedReader = session.reader
        val runnable = object : Runnable {
            override fun run() {
                synchronized(this@DisplayUserService) {
                    if (sessions[session.display.display.displayId] !== session ||
                        session.reader !== expectedReader ||
                        !session.saverEnabled ||
                        session.viewerSurface?.isValid == true
                    ) {
                        return
                    }
                    val now = SystemClock.elapsedRealtime()
                    session.consumerWakeTimes.addLast(now)
                    trimMetricWindow(session.consumerWakeTimes, now)
                    acquireAndConsumeLatestLocked(session)
                    imageHandler.postDelayed(this, session.outputIntervalMs.toLong())
                }
            }
        }
        session.outputDrainRunnable = runnable
        imageHandler.postDelayed(runnable, session.outputIntervalMs.toLong())
    }

    private fun acquireAndConsumeLatestLocked(session: SessionResources) {
        var image: Image? = null
        try {
            image = session.reader.acquireLatestImage() ?: return
            val now = SystemClock.elapsedRealtime()
            session.acquiredFrameTimes.addLast(now)
            trimMetricWindow(session.acquiredFrameTimes, now)
            consumeImageLocked(session, image)
        } catch (error: Exception) {
            recordDiagnostic("Failed to acquire latest ImageReader frame; displayId=${session.display.display.displayId}.", error)
        } finally {
            image?.close()
        }
    }

    private fun consumeImageLocked(session: SessionResources, image: Image) {
        val now = SystemClock.elapsedRealtime()
        if (session.frameSamplingEnabled && now - session.lastFrameSampleAt >= FRAME_SAMPLE_INTERVAL_MS) {
            session.lastFrameSampleAt = now
            try {
                val fingerprint = fingerprint(image)
                val previous = session.lastFrameFingerprint
                if (previous == null || FrozenFrameDomain.hasMeaningfulChange(previous, fingerprint)) {
                    session.lastFrameChangeAt = now
                }
                session.lastFrameFingerprint = fingerprint
                session.latestFrameSample = imageToPreviewJpeg(image, session.frameSampleMaxLongSide, FRAME_SAMPLE_JPEG_QUALITY)
            } catch (error: Exception) {
                recordDiagnostic("Could not sample frame for display ${session.display.display.displayId}.", error)
            }
        }
        if ((session.previewEnabled || session.latestPreviewFrame == null) &&
            now - session.lastPreviewFrameAt >= PREVIEW_FRAME_INTERVAL_MS
        ) {
            session.lastPreviewFrameAt = now
            try {
                session.latestPreviewFrame = imageToPreviewJpeg(image, PREVIEW_MAX_WIDTH, PREVIEW_JPEG_QUALITY)
            } catch (error: Exception) {
                recordDiagnostic("Could not encode live preview frame; displayId=${session.display.display.displayId}.", error)
            }
        }
        session.screenshotWaiter?.takeIf { !it.isDone }?.let { waiter ->
            try {
                waiter.complete(imageToJpeg(image))
            } catch (error: Exception) {
                waiter.completeExceptionally(error)
            }
        }
    }

    override fun getDisplayPreviewFrame(displayId: Int): ByteArray = synchronized(this) {
        val session = sessions[displayId]
            ?: throw IllegalStateException("Cannot read preview: display $displayId is not active.")
        if (!session.previewEnabled && !session.saverEnabled) {
            throw IllegalStateException("Live preview is disabled for display $displayId.")
        }
        session.latestPreviewFrame?.copyOf() ?: byteArrayOf()
    }

    override fun startDisplay(width: Int, height: Int, densityDpi: Int, targetPackage: String?): Int {
        synchronized(this) {
            if (width !in 320..4096 || height !in 320..4096 || densityDpi !in 120..640) {
                lastError = "Invalid display dimensions or density: ${width}x$height @ $densityDpi dpi."
                recordDiagnostic(lastError)
                return -1
            }
            val existingBufferBytes = sessions.values.sumOf {
                SessionDomain.estimatedDisplayBufferBytes(it.width, it.height)
            }
            if (!SessionDomain.canAllocateDisplayBuffers(existingBufferBytes, width, height)) {
                lastError = "Display ${width}x$height exceeds the per-display or total image-buffer budget."
                recordDiagnostic(lastError)
                return -1
            }

            val reader = try {
                ImageReader.newInstance(
                    width,
                    height,
                    PixelFormat.RGBA_8888,
                    SessionDomain.DISPLAY_BUFFER_COUNT,
                )
            } catch (error: Exception) {
                lastError = "ImageReader allocation failed: ${error.message}"
                recordDiagnostic("Could not allocate ImageReader ${width}x$height.", error)
                return -1
            }
            reader.setOnImageAvailableListener(::drainImages, imageHandler)

            val display = createVirtualDisplayWithFallback(reader, densityDpi)
            if (display == null) {
                reader.setOnImageAvailableListener(null, null)
                reader.close()
                return -1
            }

            val displayId = display.display.displayId
            if (!targetPackage.isNullOrBlank()) {
                try {
                    val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPackage)
                    val component = launchIntent?.component
                        ?: throw IllegalStateException("No launchable activity was found for $targetPackage.")
                    launchOnDisplay(component.flattenToShortString(), displayId)
                } catch (error: Exception) {
                    lastError = "Display $displayId was created, but launching $targetPackage failed: ${error.message}"
                    recordDiagnostic(lastError, error)
                    releaseDisplay(display, reader)
                    return -1
                }
            }

            sessions[displayId] = SessionResources(display, reader, width, height, densityDpi, targetPackage)
            lastError = ""
            recordDiagnostic("Virtual display created successfully; displayId=$displayId.")
            return displayId
        }
    }

    override fun stopDisplay(displayId: Int) {
        synchronized(this) {
            val session = sessions[displayId] ?: return
            var removedCount = 0
            while (true) {
                val batch = queryTasksOnDisplay(displayId)
                if (batch.isEmpty()) break
                batch.forEach { task ->
                    check(queryTasksOnDisplay(displayId).any { it.taskId == task.taskId }) {
                        "Task ${task.taskId} moved off display $displayId before it could be closed."
                    }
                    val removed = removeTaskFromSystem(task.taskId)
                    check(removed || queryTasksOnDisplay(displayId).none { it.taskId == task.taskId }) {
                        "Android did not close task ${task.taskId}; keeping display $displayId active to avoid moving it to the main screen."
                    }
                    removedCount++
                }
            }
            sessions.remove(displayId)
            session.outputDrainRunnable?.let(imageHandler::removeCallbacks)
            releaseDisplay(session.display, session.reader)
            syncSaverBackgroundPolicyLocked()
            recordDiagnostic("Stopped display $displayId after closing $removedCount hosted task(s).")
        }
    }

    override fun getActiveDisplayIds(): IntArray = synchronized(this) { sessions.keys.toIntArray() }

    override fun isDisplayAlive(displayId: Int): Boolean = synchronized(this) {
        sessions.containsKey(displayId) && getDisplayManager().getDisplay(displayId) != null
    }

    override fun getLastError(): String = lastError

    override fun getBackendInfo(): String = buildString {
        appendLine("Android SDK: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})")
        appendLine("Manufacturer/display: ${Build.MANUFACTURER} / ${Build.DISPLAY}")
        appendLine("Backend uid: ${identityContext.backendUid}")
        appendLine("Backend process: ${Application.getProcessName()}")
        appendLine("App context package: ${context.packageName}")
        appendLine("Identity context package: ${identityContext.packageName}")
        appendLine("Identity context opPackageName: ${identityContext.opPackageName}")
        appendLine("Identity attribution uid/package: ${identityContext.attributionSource.uid}/${identityContext.attributionSource.packageName}")
        appendLine("AOSP package argument source: Context.getPackageName()")
    }

    override fun getDiagnosticsLog(): String = synchronized(diagnosticBuffer) {
        diagnosticBuffer.toString().ifBlank { "No backend diagnostics recorded yet." }
    }

    override fun clearDiagnostics() {
        synchronized(diagnosticBuffer) { diagnosticBuffer.setLength(0) }
    }

    override fun runDisplayDiagnostics(width: Int, height: Int, densityDpi: Int): String {
        recordDiagnostic("Display diagnostic requested for ${width}x$height @ $densityDpi dpi.")
        val existingBufferBytes = synchronized(this) {
            sessions.values.sumOf { SessionDomain.estimatedDisplayBufferBytes(it.width, it.height) }
        }
        if (width !in 320..4096 || height !in 320..4096 || densityDpi !in 120..640 ||
            !SessionDomain.canAllocateDisplayBuffers(existingBufferBytes, width, height)
        ) {
            lastError = "Diagnostic display ${width}x$height @ $densityDpi dpi exceeds the supported resource budget."
            recordDiagnostic(lastError)
            return "Display diagnostic FAILED.\n$lastError"
        }
        val reader = try {
            ImageReader.newInstance(
                width,
                height,
                PixelFormat.RGBA_8888,
                SessionDomain.DISPLAY_BUFFER_COUNT,
            )
        } catch (error: Exception) {
            lastError = "Diagnostic ImageReader allocation failed: ${error.message}"
            recordDiagnostic(lastError, error)
            return lastError
        }
        reader.setOnImageAvailableListener(::drainImages, imageHandler)

        val display = createVirtualDisplayWithFallback(reader, densityDpi)
        if (display == null) {
            reader.setOnImageAvailableListener(null, null)
            reader.close()
            return "Display diagnostic FAILED.\n$lastError"
        }

        val displayId = display.display.displayId
        releaseDisplay(display, reader)
        lastError = ""
        val success = "Display diagnostic PASSED: created and released virtual display $displayId."
        recordDiagnostic(success)
        return success
    }

    override fun attachViewerSurface(displayId: Int, surface: Surface?) {
        synchronized(this) {
            val session = sessions[displayId]
                ?: throw IllegalStateException("Cannot attach viewer: display $displayId is not active.")
            requireNotNull(surface) { "Cannot attach viewer: Surface is null." }
            check(surface.isValid) { "Cannot attach viewer: Surface is invalid." }
            try {
                if (session.dimmedSaverEnabled) {
                    session.dimmedViewerSurface = surface
                    session.display.setSurface(session.reader.surface)
                    applyOutputPacingLocked(session)
                    recordDiagnostic("Viewer Surface retained but Saver output kept active; displayId=$displayId.")
                    return
                }
                session.display.setSurface(surface)
                session.viewerSurface = surface
                session.saverOriginalResolution?.let { resizeDisplayLocked(session, it) }
                applyOutputPacingLocked(session)
                recordDiagnostic("Viewer Surface attached; displayId=$displayId.")
            } catch (error: Exception) {
                lastError = describeInjectionFailure("attach viewer Surface", displayId, error)
                recordDiagnostic(lastError, error)
                throw IllegalStateException(lastError, error)
            }
        }
    }

    override fun detachViewerSurface(displayId: Int) {
        synchronized(this) {
            val session = sessions[displayId] ?: return
            try {
                if (session.dimmedSaverEnabled) {
                    session.viewerSurface = null
                    session.dimmedViewerSurface = null
                    val original = session.saverOriginalResolution
                    if (original != null) resizeDisplayLocked(session, original)
                    session.saverOriginalResolution = null
                    session.saverEnabled = false
                    session.dimmedSaverEnabled = false
                    session.display.setSurface(session.reader.surface)
                    applyOutputPacingLocked(session)
                    recordDiagnostic("Dimmed Saver disabled as viewer detached; displayId=$displayId.")
                }
                session.viewerSurface = null
                val normalResolution = session.saverOriginalResolution
                if (session.saverEnabled && normalResolution != null &&
                    UnifiedPocketSettings.reduceResolutionInSaver(context) &&
                    session.targetPackage?.let {
                        it !in UnifiedPocketSettings.saverResizeIncompatiblePackages(context)
                    } != false
                ) {
                    resizeDisplayLocked(
                        session,
                        SaverDomain.scaledResolution(
                            normalResolution.width,
                            normalResolution.height,
                            normalResolution.densityDpi,
                            UnifiedPocketSettings.saverResolutionScale(context),
                        ),
                    )
                } else {
                    session.display.setSurface(session.reader.surface)
                }
                applyOutputPacingLocked(session)
                syncSaverBackgroundPolicyLocked()
                recordDiagnostic("Viewer Surface detached; persistent ImageReader restored; displayId=$displayId.")
            } catch (error: Exception) {
                lastError = "Could not restore persistent ImageReader Surface for display $displayId: ${error.message}"
                recordDiagnostic(lastError, error)
                throw IllegalStateException(lastError, error)
            }
            try {
                applyViewerKeyboardPolicy(displayId, enabled = false)
                recordDiagnostic("Viewer keyboard requests suppressed after detaching display $displayId.")
            } catch (error: Exception) {
                recordDiagnostic(
                    "Viewer detached, but keyboard requests could not be suppressed for display $displayId.",
                    error,
                )
                throw IllegalStateException(
                    "Viewer detached, but keyboard requests could not be suppressed for display $displayId.",
                    error,
                )
            }
        }
    }

    override fun setViewerKeyboardEnabled(displayId: Int, enabled: Boolean) {
        synchronized(this) {
            check(sessions.containsKey(displayId)) {
                "Cannot configure keyboard routing: display $displayId is not active."
            }
            try {
                applyViewerKeyboardPolicy(displayId, enabled)
                recordDiagnostic(
                    "Viewer keyboard ${if (enabled) "requests enabled" else "requests suppressed"} for display $displayId.",
                )
            } catch (error: Exception) {
                recordDiagnostic("Could not configure viewer keyboard routing for display $displayId.", error)
                throw IllegalStateException("Could not configure keyboard routing for display $displayId.", error)
            }
        }
    }

    private fun applyViewerKeyboardPolicy(displayId: Int, enabled: Boolean) {
        val policy = if (enabled) DISPLAY_IME_POLICY_FALLBACK_DISPLAY else DISPLAY_IME_POLICY_HIDE
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, "window")
            ?: throw IllegalStateException("Window manager service is unavailable.")
        val windowManager = Class.forName("android.view.IWindowManager\$Stub")
            .getMethod("asInterface", Class.forName("android.os.IBinder"))
            .invoke(null, binder)
            ?: throw IllegalStateException("Window manager interface is unavailable.")
        val policySetter = windowManager.javaClass.methods.firstOrNull {
            it.name == "setDisplayImePolicy" && it.parameterCount == 2
        }
        if (policySetter != null) {
            policySetter.invoke(windowManager, displayId, policy)
        } else {
            val legacySetter = windowManager.javaClass.methods.firstOrNull {
                it.name == "setShouldShowIme" && it.parameterCount == 2
            } ?: throw IllegalStateException("Display keyboard policy is unsupported.")
            legacySetter.invoke(windowManager, displayId, enabled)
        }
    }

    override fun injectMotionEvent(displayId: Int, event: MotionEvent?): Boolean =
        injectInput(displayId, event, "MotionEvent")

    override fun injectKeyEvent(displayId: Int, event: KeyEvent?): Boolean =
        injectInput(displayId, event, "KeyEvent")

    override fun resizeDisplay(displayId: Int, width: Int, height: Int, densityDpi: Int): Boolean {
        require(width in 320..4096 && height in 320..4096 && densityDpi in 120..640) {
            "Invalid display dimensions: ${width}x$height @ $densityDpi dpi."
        }
        synchronized(this) {
            val session = sessions[displayId]
                ?: throw IllegalStateException("Cannot resize: display $displayId is not active.")
            resizeDisplayLocked(session, DisplayResolution(width, height, densityDpi))
            return true
        }
    }

    private fun resizeDisplayLocked(session: SessionResources, resolution: DisplayResolution) {
        val (width, height, densityDpi) = resolution
        if (session.width == width && session.height == height && session.densityDpi == densityDpi) return
        val displayId = session.display.display.displayId
        val existingBufferBytes = sessions.values
            .filterNot { it === session }
            .sumOf { SessionDomain.estimatedDisplayBufferBytes(it.width, it.height) }
        check(SessionDomain.canAllocateDisplayBuffers(existingBufferBytes, width, height)) {
            "Display ${width}x$height exceeds the per-display or total image-buffer budget."
        }
        val replacement = ImageReader.newInstance(
            width,
            height,
            PixelFormat.RGBA_8888,
            SessionDomain.DISPLAY_BUFFER_COUNT,
        )
        val previousReader = session.reader
        val previousResolution = DisplayResolution(session.width, session.height, session.densityDpi)
        val viewerSurface = session.viewerSurface?.takeIf { it.isValid }
        try {
            check(session.screenshotWaiter == null) {
                "Cannot resize display $displayId while a screenshot is being captured."
            }
            session.display.resize(width, height, densityDpi)
            session.display.setSurface(viewerSurface ?: replacement.surface)
            verifyDisplayResolutionLocked(session, resolution)
            session.viewerSurface = viewerSurface
            session.reader = replacement
            session.width = width
            session.height = height
            session.densityDpi = densityDpi
            session.latestPreviewFrame = null
            session.lastPreviewFrameAt = 0L
            applyOutputPacingLocked(session)
            recordDiagnostic("Display resized and verified; displayId=$displayId; size=${width}x$height @ ${densityDpi} dpi.")
            releaseReader(previousReader)
        } catch (error: Exception) {
            session.reader = previousReader
            session.width = previousResolution.width
            session.height = previousResolution.height
            session.densityDpi = previousResolution.densityDpi
            session.viewerSurface = viewerSurface
            runCatching {
                session.display.resize(
                    previousResolution.width,
                    previousResolution.height,
                    previousResolution.densityDpi,
                )
                session.display.setSurface(viewerSurface ?: previousReader.surface)
                verifyDisplayResolutionLocked(session, previousResolution)
            }.onFailure { rollbackError ->
                recordDiagnostic("Could not roll back failed display resize for display $displayId.", rollbackError)
            }
            releaseReader(replacement)
            applyOutputPacingLocked(session)
            lastError = "Could not resize display $displayId to ${width}x$height @ ${densityDpi} dpi: ${error.message}"
            recordDiagnostic(lastError, error)
            throw IllegalStateException(lastError, error)
        }
    }

    private fun verifyDisplayResolutionLocked(session: SessionResources, expected: DisplayResolution) {
        val displayId = session.display.display.displayId
        val deadline = SystemClock.elapsedRealtime() + DISPLAY_RESIZE_VERIFY_TIMEOUT_MS
        var actualSize = intArrayOf()
        do {
            val display = getDisplayManager().getDisplay(displayId)
            val mode = display?.mode
            if (mode != null &&
                mode.physicalWidth == expected.width &&
                mode.physicalHeight == expected.height
            ) {
                return
            }
            actualSize = intArrayOf(mode?.physicalWidth ?: 0, mode?.physicalHeight ?: 0)
            if (SystemClock.elapsedRealtime() < deadline) {
                SystemClock.sleep(DISPLAY_RESIZE_VERIFY_INTERVAL_MS)
            }
        } while (SystemClock.elapsedRealtime() < deadline)
        throw IllegalStateException(
            "Display reports ${actualSize[0]}x${actualSize[1]}, expected ${expected.width}x${expected.height}.",
        )
    }

    override fun getDisplaySize(displayId: Int): IntArray = synchronized(this) {
        val display = getDisplayManager().getDisplay(displayId)
            ?: return@synchronized intArrayOf()
        val mode = display.mode
        val session = sessions[displayId]
        intArrayOf(
            mode.physicalWidth,
            mode.physicalHeight,
            session?.densityDpi ?: 320,
        )
    }

    override fun getDisplayTargetPackage(displayId: Int): String =
        synchronized(this) { sessions[displayId]?.targetPackage.orEmpty() }

    override fun getRunningTasks(displayId: Int): String {
        try {
            val encoded = queryTasksOnDisplay(displayId).mapNotNull { task ->
                val component = task.component ?: return@mapNotNull null
                DisplayTask(task.taskId, component.packageName, component.flattenToShortString())
            }
            val result = SessionDomain.encodeTasks(encoded)
            recordDiagnostic("Enumerated ${encoded.size} tasks on display $displayId.")
            return result
        } catch (error: Exception) {
            val cause = (error as? java.lang.reflect.InvocationTargetException)?.targetException ?: error
            recordDiagnostic("Task enumeration failed on display $displayId.", cause)
            throw IllegalStateException(
                "Could not enumerate tasks on display $displayId: ${cause.message}",
                cause,
            )
        }
    }

    override fun removeTask(displayId: Int, taskId: Int): Boolean {
        try {
            requireTaskOnDisplay(displayId, taskId)
            val removed = removeTaskFromSystem(taskId)
            recordDiagnostic("removeTask taskId=$taskId displayId=$displayId result=$removed.")
            return removed
        } catch (error: Exception) {
            val cause = (error as? java.lang.reflect.InvocationTargetException)?.targetException ?: error
            recordDiagnostic("Task removal failed; taskId=$taskId displayId=$displayId.", cause)
            throw IllegalStateException(
                "Could not close task $taskId on display $displayId: ${cause.message}",
                cause,
            )
        }
    }

    override fun bringTaskToFront(displayId: Int, taskId: Int): Boolean {
        try {
            requireTaskOnDisplay(displayId, taskId)
            val service = activityTaskManagerService()
            activityTaskManagerMethod("setFocusedTask", Int::class.javaPrimitiveType).invoke(service, taskId)
            recordDiagnostic("Focused taskId=$taskId on displayId=$displayId.")
            return true
        } catch (error: Exception) {
            val cause = (error as? java.lang.reflect.InvocationTargetException)?.targetException ?: error
            recordDiagnostic("Bringing task to front failed; taskId=$taskId displayId=$displayId.", cause)
            throw IllegalStateException(
                "Could not bring task $taskId to the front on display $displayId: ${cause.message}",
                cause,
            )
        }
    }

    override fun forceStopPackage(packageName: String?) {
        require(!packageName.isNullOrBlank()) { "Package name is empty." }
        require(LaunchLinkDomain.validatePackageName(packageName)) {
            "Invalid package name: $packageName"
        }
        try {
            val result = runCommand(listOf("am", "force-stop", packageName))
            recordDiagnostic("Force-stopped package=$packageName; output=$result")
        } catch (error: Exception) {
            recordDiagnostic("Force-stop failed for package=$packageName.", error)
            throw IllegalStateException("Could not force-stop $packageName: ${error.message}", error)
        }
    }

    override fun runPackageManagementCommand(arguments: Array<out String>?): String {
        val args = arguments?.toList() ?: throw IllegalArgumentException("Package-management arguments are missing.")
        require(args.size in 3..6) { "Unsupported package-management command." }
        val packageName = args.firstOrNull { it.contains('.') && !it.startsWith("-") }
            ?.removePrefix("+")
            ?.removePrefix("-")
        require(packageName == null || LaunchLinkDomain.validatePackageName(packageName)) {
            "Invalid package name in package-management command."
        }
        val allowed = when {
            args == listOf("cmd", "deviceidle", "whitelist") -> true
            args.size == 4 &&
                args.take(3) == listOf("cmd", "deviceidle", "whitelist") &&
                (args[3].startsWith("+") || args[3].startsWith("-")) ->
                LaunchLinkDomain.validatePackageName(args[3].drop(1))
            args.size == 5 && args.take(3) == listOf("cmd", "appops", "get") &&
                LaunchLinkDomain.validatePackageName(args[3]) &&
                args[4] in setOf("RUN_ANY_IN_BACKGROUND", "RUN_IN_BACKGROUND", "PLAY_AUDIO") -> true
            args.size == 6 && args.take(3) == listOf("cmd", "appops", "set") &&
                LaunchLinkDomain.validatePackageName(args[3]) &&
                args[4] in setOf("RUN_ANY_IN_BACKGROUND", "RUN_IN_BACKGROUND", "PLAY_AUDIO") &&
                args[5] in setOf("allow", "ignore", "deny", "default", "foreground") -> true
            args.size == 3 && args.take(2) == listOf("am", "get-standby-bucket") &&
                LaunchLinkDomain.validatePackageName(args[2]) -> true
            args.size == 4 && args.take(2) == listOf("am", "set-standby-bucket") &&
                LaunchLinkDomain.validatePackageName(args[2]) &&
                args[3] in setOf("active", "working_set", "frequent", "rare", "restricted", "never") -> true
            else -> false
        }
        require(allowed) { "Package-management command is not allow-listed." }
        return runCommand(args)
    }

    @SuppressLint("BlockedPrivateApi")
    private fun activityTaskManagerService(): Any {
        val serviceClass = Class.forName("android.app.ActivityTaskManager")
        check(
            HiddenApiBypass.addHiddenApiExemptions(
                "Landroid/app/ActivityTaskManager;",
                "Landroid/app/IActivityTaskManager;",
                "Landroid/app/ActivityManager\$RunningTaskInfo;",
                "Landroid/app/TaskInfo;",
            ),
        ) { "HiddenApiBypass rejected the activity-task API exemptions." }
        val accessor = serviceClass.getDeclaredMethod("getService")
        accessor.isAccessible = true
        return accessor.invoke(null)
            ?: throw IllegalStateException("ActivityTaskManager returned no service binder.")
    }

    private fun activityTaskManagerMethod(name: String, vararg parameterTypes: Class<*>?): Method =
        Class.forName("android.app.IActivityTaskManager")
            .getDeclaredMethod(name, *parameterTypes)
            .also { it.isAccessible = true }

    private fun queryTasksOnDisplay(displayId: Int): List<TaskOnDisplay> {
        checkDisplayExists(displayId, "enumerate tasks")
        val service = activityTaskManagerService()
        val method = activityTaskManagerMethod(
            "getTasks",
            Int::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Boolean::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
        val tasks = method.invoke(service, 100, false, true, displayId) as? List<*>
            ?: throw IllegalStateException("IActivityTaskManager.getTasks returned no task list.")
        return tasks.mapNotNull { task ->
            task ?: return@mapNotNull null
            val taskId = readTaskField(task, "taskId") as? Int
                ?: throw IllegalStateException("A system task is missing its taskId.")
            val taskDisplayId = readTaskField(task, "displayId") as? Int
                ?: throw IllegalStateException("Task $taskId is missing its displayId.")
            if (taskDisplayId != displayId) return@mapNotNull null
            val component = (readTaskField(task, "topActivity")
                ?: readTaskField(task, "baseActivity")) as? android.content.ComponentName
            TaskOnDisplay(taskId, component)
        }
    }

    private fun removeTaskFromSystem(taskId: Int): Boolean {
        val service = activityTaskManagerService()
        val method = activityTaskManagerMethod("removeTask", Int::class.javaPrimitiveType)
        return method.invoke(service, taskId) as? Boolean
            ?: throw IllegalStateException("IActivityTaskManager.removeTask returned an invalid result.")
    }

    private fun readTaskField(task: Any, name: String): Any? {
        var type: Class<*>? = task.javaClass
        while (type != null) {
            val currentType = type
            val field = runCatching { currentType.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                return field.get(task)
            }
            type = currentType.superclass
        }
        throw NoSuchFieldException("${task.javaClass.name}.$name")
    }

    private fun checkDisplayExists(displayId: Int, action: String) {
        check(synchronized(this) { sessions.containsKey(displayId) } &&
            getDisplayManager().getDisplay(displayId) != null
        ) { "Cannot $action: display $displayId is no longer active." }
    }

    private fun requireTaskOnDisplay(displayId: Int, taskId: Int) {
        check(SessionDomain.parseDisplayTasks(getRunningTasks(displayId)).any { it.taskId == taskId }) {
            "Task $taskId is not currently on display $displayId."
        }
    }

    override fun executeShellCommand(command: String): String = try {
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            "Command timed out"
        } else {
            output
        }
    } catch (error: Exception) {
        "Command failed: ${error.message}"
    }

    private fun readProcessStats(packageName: String): Pair<Int?, Double?> {
        val pss = runCatching { readProcessPss(packageName) }.getOrNull()
        val cpu = runCatching { readCpuPercent(packageName, runCommand(listOf("dumpsys", "cpuinfo"))) }.getOrNull()
        return pss to cpu
    }

    private fun readProcessPss(packageName: String): Int? =
        Regex("""(?i)\bTOTAL\s+PSS:\s+([\d,]+)""")
            .find(runCommand(listOf("dumpsys", "meminfo", packageName)))
            ?.groupValues?.get(1)
            ?.replace(",", "")
            ?.toIntOrNull()
            ?.div(1024)

    private fun readCpuPercent(packageName: String, output: String): Double? =
        Regex(
            """(?m)^\s*([0-9]+(?:\.[0-9]+)?)%\s+.*?\b${Regex.escape(packageName)}(?:[:\s]|$)""",
        ).findAll(output)
            .sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 }

    private fun runCommand(command: List<String>): String {
        recordDiagnostic("Executing command=${command.joinToString(" ")}.")
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = ByteArrayOutputStream()
        val outputThread = Thread({
            process.inputStream.use { it.copyTo(output) }
        }, "AFKScreen-command-output").apply { isDaemon = true; start() }
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            outputThread.join(1_000)
            throw IllegalStateException(
                "Command timed out: ${command.joinToString(" ")}; output=${output.toString(Charsets.UTF_8.name())}",
            )
        }
        outputThread.join(1_000)
        val result = output.toString(Charsets.UTF_8.name()).trim()
        val exitCode = process.exitValue()
        val isDumpCommand = command.firstOrNull() == "dumpsys"
        val outputSummary = if (isDumpCommand) {
            "${result.length} chars omitted"
        } else {
            result.take(MAX_COMMAND_DIAGNOSTIC_BYTES) +
                if (result.length > MAX_COMMAND_DIAGNOSTIC_BYTES) "… [truncated]" else ""
        }
        recordDiagnostic(
            "Command exitCode=$exitCode; output=$outputSummary",
        )
        if (exitCode != 0 || result.contains("Error:", ignoreCase = true)) {
            throw IllegalStateException(
                "Command failed (exit=$exitCode): ${command.joinToString(" ")}; " +
                    "output=${result.take(MAX_COMMAND_DIAGNOSTIC_BYTES)}" +
                    if (result.length > MAX_COMMAND_DIAGNOSTIC_BYTES) "… [truncated]" else "",
            )
        }
        return result
    }

    override fun launchPackageOnDisplay(displayId: Int, packageName: String?) {
        require(!packageName.isNullOrBlank()) { "Target package is empty." }
        require(LaunchLinkDomain.validatePackageName(packageName)) { "Invalid Android package name: $packageName" }
        if (!synchronized(this) { sessions.containsKey(displayId) }) {
            throw IllegalStateException("Cannot launch $packageName: display $displayId is not active.")
        }
        try {
            val component = context.packageManager.getLaunchIntentForPackage(packageName)?.component
                ?: throw IllegalStateException("No launchable activity was found for $packageName.")
            launchOnDisplay(component.flattenToShortString(), displayId)
        } catch (error: Exception) {
            lastError = "Could not launch $packageName on display $displayId: ${error.message}"
            recordDiagnostic(lastError, error)
            throw IllegalStateException(lastError, error)
        }
    }

    override fun launchUriOnDisplay(displayId: Int, packageName: String?, launchUri: String?): Boolean {
        require(!packageName.isNullOrBlank()) { "Target package is empty." }
        require(LaunchLinkDomain.validatePackageName(packageName)) { "Invalid Android package name: $packageName" }
        val validatedUri = when (val result = LaunchLinkDomain.validate(launchUri.orEmpty())) {
            is LaunchLinkValidation.Valid -> result.uri
            is LaunchLinkValidation.Invalid -> throw IllegalArgumentException(result.reason)
        }
        if (!synchronized(this) { sessions.containsKey(displayId) }) {
            throw IllegalStateException("Cannot launch a link: display $displayId is not active.")
        }

        val command = listOf(
            "am",
            "start",
            "-W",
            "--display",
            displayId.toString(),
            "-a",
            Intent.ACTION_VIEW,
            "-d",
            validatedUri,
            "-p",
            packageName,
        )
        return try {
            runActivityManagerCommand(command)
            recordDiagnostic("Opened launch URI for $packageName on display $displayId.")
            true
        } catch (error: Exception) {
            val cause = (error as? java.lang.reflect.InvocationTargetException)?.targetException ?: error
            recordDiagnostic("Launch URI was not handled by $packageName on display $displayId.", cause)
            false
        }
    }

    override fun captureScreenshot(displayId: Int): ByteArray {
        val (session, waiter, viewerSurface) = synchronized(this) {
            val active = sessions[displayId]
                ?: throw IllegalStateException("Cannot capture screenshot: display $displayId is not active.")
            check(active.screenshotWaiter == null) {
                "A screenshot is already in progress for display $displayId."
            }
            val screenshotWaiter = CompletableFuture<ByteArray>()
            val previousSurface = active.viewerSurface
            active.display.setSurface(active.reader.surface)
            active.screenshotWaiter = screenshotWaiter
            Triple(active, screenshotWaiter, previousSurface)
        }
        try {
            val jpeg = waiter.get(SCREENSHOT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            recordDiagnostic("Screenshot captured; displayId=$displayId; bytes=${jpeg.size}.")
            return jpeg
        } catch (error: Exception) {
            val cause = (error as? java.util.concurrent.ExecutionException)?.cause ?: error
            if (cause is Exception) throw cause
            throw IllegalStateException("Screenshot capture failed for display $displayId.", cause)
        } finally {
            synchronized(this) {
                session.screenshotWaiter = null
                try {
                    session.display.setSurface(viewerSurface?.takeIf { it.isValid } ?: session.reader.surface)
                } catch (restoreError: Exception) {
                    recordDiagnostic("Could not restore display output after screenshot; displayId=$displayId.", restoreError)
                }
            }
        }
    }

    override fun launchHomeOnDisplay(displayId: Int) {
        if (!synchronized(this) { sessions.containsKey(displayId) }) {
            throw IllegalStateException("Cannot launch home: display $displayId is not active.")
        }
        runActivityManagerCommand(
            listOf(
                "am", "start", "-W", "--display", displayId.toString(),
                "-a", "android.intent.action.MAIN",
                "-c", "android.intent.category.HOME",
            ),
        )
    }

    override fun setViewerFrameRate(displayId: Int, framesPerSecond: Int) {
        require(framesPerSecond == 30 || framesPerSecond == 60) {
            "Viewer frame-rate cap must be 30 or 60 fps."
        }
        val surface = synchronized(this) {
            sessions[displayId]?.viewerSurface
                ?: throw IllegalStateException("Viewer Surface is not attached to display $displayId.")
        }
        try {
            surface.setFrameRate(
                framesPerSecond.toFloat(),
                Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
            )
            recordDiagnostic("Viewer frame-rate hint set to $framesPerSecond fps; displayId=$displayId.")
        } catch (error: Exception) {
            recordDiagnostic("Could not set viewer frame-rate hint; displayId=$displayId.", error)
            throw IllegalStateException("Could not set viewer frame rate: ${error.message}", error)
        }
    }

    private fun <T : InputEvent> injectInput(displayId: Int, event: T?, kind: String): Boolean {
        requireNotNull(event) { "$kind was null." }
        if (!synchronized(this) { sessions.containsKey(displayId) }) {
            throw IllegalStateException("Cannot inject $kind: display $displayId is not active.")
        }
        try {
            setInputDisplayId(event, displayId)
            val inputManager = identityContext.getSystemService(Context.INPUT_SERVICE) as? InputManager
                ?: throw IllegalStateException("InputManager is unavailable in backend uid ${Process.myUid()}.")
            val injected = injectInputManagerEvent(inputManager, event)
            if (!injected) {
                throw IllegalStateException("InputManager.injectInputEvent returned false for display $displayId.")
            }
            return true
        } catch (error: Exception) {
            val detail = describeInjectionFailure("$kind injection", displayId, error)
            lastError = detail
            recordDiagnostic(detail, error)
            throw IllegalStateException(detail, error)
        } finally {
            when (event) {
                is MotionEvent -> event.recycle()
                is KeyEvent -> Unit
            }
        }
    }

    @SuppressLint("BlockedPrivateApi")
    private fun setInputDisplayId(event: InputEvent, displayId: Int) {
        val setter = inputDisplayIdSetter ?: synchronized(this) {
            inputDisplayIdSetter ?: try {
                InputEvent::class.java.getDeclaredMethod(
                    "setDisplayId",
                    Int::class.javaPrimitiveType,
                ).also {
                    it.isAccessible = true
                    inputDisplayIdSetter = it
                }
            } catch (reflectionError: Exception) {
            recordDiagnostic(
                "Regular reflection could not set InputEvent displayId; trying scoped hidden-API bypass.",
                reflectionError,
            )
                try {
                check(
                    HiddenApiBypass.addHiddenApiExemptions(
                        "Landroid/view/InputEvent;",
                    ),
                ) { "HiddenApiBypass rejected the InputEvent exemption." }
                    HiddenApiBypass.getDeclaredMethod(
                    InputEvent::class.java,
                    "setDisplayId",
                    Int::class.javaPrimitiveType,
                    ).also { inputDisplayIdSetter = it }
                } catch (bypassError: Exception) {
                    throw IllegalStateException(
                        "Could not assign target displayId=$displayId to the input event.",
                        bypassError,
                    )
                }
            }
        }
        try {
            setter.invoke(event, displayId)
        } catch (error: Exception) {
            val cause = (error as? java.lang.reflect.InvocationTargetException)?.targetException ?: error
            throw IllegalStateException("Could not assign target displayId=$displayId to the input event.", cause)
        }
    }

    private fun injectInputManagerEvent(inputManager: InputManager, event: InputEvent): Boolean {
        try {
            val method = inputInjectionMethod ?: synchronized(this) {
                inputInjectionMethod ?: InputManager::class.java.getDeclaredMethod(
                    "injectInputEvent",
                    InputEvent::class.java,
                    Int::class.javaPrimitiveType,
                ).also {
                    it.isAccessible = true
                    inputInjectionMethod = it
                }
            }
            return method.invoke(inputManager, event, INJECT_INPUT_EVENT_MODE_ASYNC) as? Boolean
                ?: throw IllegalStateException("InputManager.injectInputEvent returned an invalid result.")
        } catch (reflectionError: Exception) {
            val cause = (reflectionError as? java.lang.reflect.InvocationTargetException)?.targetException
            if (cause is SecurityException) throw cause
            recordDiagnostic(
                "Regular reflection could not invoke InputManager.injectInputEvent; trying scoped hidden-API bypass.",
                reflectionError,
            )
            try {
                check(
                    HiddenApiBypass.addHiddenApiExemptions(
                        "Landroid/hardware/input/InputManager;",
                    ),
                ) { "HiddenApiBypass rejected the InputManager exemption." }
                val method = inputInjectionMethod ?: synchronized(this) {
                    inputInjectionMethod ?: HiddenApiBypass.getDeclaredMethod(
                        InputManager::class.java,
                        "injectInputEvent",
                        InputEvent::class.java,
                        Int::class.javaPrimitiveType,
                    ).also { inputInjectionMethod = it }
                }
                return try {
                    method.invoke(inputManager, event, INJECT_INPUT_EVENT_MODE_ASYNC) as? Boolean
                        ?: throw IllegalStateException("InputManager.injectInputEvent returned an invalid result.")
                } catch (invokeError: java.lang.reflect.InvocationTargetException) {
                    throw invokeError.targetException
                }
            } catch (bypassError: Exception) {
                throw bypassError
            }
        }
    }

    private fun describeInjectionFailure(action: String, displayId: Int, error: Exception): String {
        val securityHint = if (generateSequence<Throwable>(error) { it.cause }
                .any { it is SecurityException && it.message.orEmpty().contains("INJECT_EVENTS", true) }
        ) {
            " HyperOS may require enabling Developer options > USB debugging (Security settings)."
        } else {
            ""
        }
        return "$action failed: sdk=${Build.VERSION.SDK_INT}; manufacturer=${Build.MANUFACTURER}; " +
            "display=${Build.DISPLAY}; uid=${Process.myUid()}; displayId=$displayId;" +
            "$securityHint\n${describeThrowable(error)}"
    }

    override fun exit() {
        synchronized(this) {
            runCatching {
                if (physicalDisplayPoweredOff) setPhysicalDisplayPowerMode(enabled = true)
            }.onFailure { recordDiagnostic("Could not restore physical display power during service shutdown.", it) }
            sessions.values.forEach {
                it.outputDrainRunnable?.let(imageHandler::removeCallbacks)
                releaseDisplay(it.display, it.reader)
            }
            sessions.clear()
            saverPolicyHandler.removeCallbacks(saverPolicyRunnable)
            saverPolicyThread.quitSafely()
            runCatching { syncSaverBackgroundPolicyLocked() }
                .onFailure { recordDiagnostic("Could not exit forced Doze during service shutdown.", it) }
            imageThread.quitSafely()
        }
    }

    override fun destroy() {
        exit()
    }

    private fun getDisplayManager(): DisplayManager {
        identityDisplayManager?.let { return it }
        synchronized(this) {
            identityDisplayManager?.let { return it }
            val constructorError: Exception
            try {
                val constructor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
                constructor.isAccessible = true
                return constructor.newInstance(identityContext).also { identityDisplayManager = it }
            } catch (error: Exception) {
                constructorError = error
                recordDiagnostic(
                    "Normal reflection could not construct DisplayManager with BackendIdentityContext; " +
                        "attempting a narrowly scoped hidden-API bypass.",
                    error,
                )
            }

            return try {
                val exempted = HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/hardware/display/DisplayManager;",
                )
                if (!exempted) {
                    throw IllegalStateException("HiddenApiBypass rejected the DisplayManager exemption.")
                }
                val manager = HiddenApiBypass.getDeclaredConstructor(
                    DisplayManager::class.java,
                    Context::class.java,
                ).newInstance(identityContext) as DisplayManager
                identityDisplayManager = manager
                manager
            } catch (error: Exception) {
                lastError = "Could not create an identity-bound DisplayManager: ${error.message}"
                recordDiagnostic(
                    "DisplayManager constructor failed with regular reflection and the scoped hidden-API bypass. " +
                        "Original reflection failure: ${describeThrowable(constructorError)}",
                    error,
                )
                throw IllegalStateException(lastError, error)
            }
        }
    }

    private fun createVirtualDisplayWithFallback(reader: ImageReader, densityDpi: Int): VirtualDisplay? {
        val publicFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        val touch = readOptionalFlag("VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH")
        val trusted = readOptionalFlag("VIRTUAL_DISPLAY_FLAG_TRUSTED")
        val ownGroup = readOptionalFlag("VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP")

        val attempts = listOf(
            "preferred (public/own-content/touch/trusted/own-group)" to
                (publicFlags or touch.value or trusted.value or ownGroup.value),
            "fallback without TRUSTED (public/own-content/touch)" to
                (publicFlags or touch.value),
            "public and own-content only" to publicFlags,
        ).distinctBy { it.second }
        val errors = mutableListOf<String>()

        for ((label, flags) in attempts) {
            try {
                logCreateAttempt(label, reader, densityDpi, flags)
                val requestedRefreshRate = UnifiedPocketSettings.refreshRate(context)
                if (Build.VERSION.SDK_INT >= 34 && requestedRefreshRate > 0) {
                    try {
                        val configClass = Class.forName("android.hardware.display.VirtualDisplayConfig")
                        val builderClass = Class.forName("android.hardware.display.VirtualDisplayConfig\$Builder")
                        val builder = builderClass.getConstructor(
                            String::class.java,
                            Int::class.javaPrimitiveType,
                            Int::class.javaPrimitiveType,
                            Int::class.javaPrimitiveType,
                        ).newInstance("AFK Screen", reader.width, reader.height, densityDpi)
                        builderClass.getMethod("setSurface", Surface::class.java).invoke(builder, reader.surface)
                        builderClass.getMethod("setFlags", Int::class.javaPrimitiveType).invoke(builder, flags)
                        builderClass.getMethod("setRequestedRefreshRate", Float::class.javaPrimitiveType)
                            .invoke(builder, requestedRefreshRate.toFloat())
                        val config = builderClass.getMethod("build").invoke(builder)
                        val callbackClass = Class.forName("android.hardware.display.VirtualDisplay\$Callback")
                        val handlerClass = Handler::class.java
                        val method = DisplayManager::class.java.getMethod(
                            "createVirtualDisplay",
                            configClass,
                            handlerClass,
                            callbackClass,
                        )
                        val display = method.invoke(getDisplayManager(), config, null, null) as? VirtualDisplay
                        if (display != null) {
                            recordDiagnostic("$label succeeded with $requestedRefreshRate Hz; displayId=${display.display.displayId}.")
                            return display
                        }
                    } catch (_: Throwable) {
                        recordDiagnostic("Requested refresh-rate API unavailable; using the platform fallback.")
                    }
                }
                val display = getDisplayManager().createVirtualDisplay(
                    "AFK Screen",
                    reader.width,
                    reader.height,
                    densityDpi,
                    reader.surface,
                    flags,
                ) ?: throw IllegalStateException("DisplayManager.createVirtualDisplay returned null.")
                recordDiagnostic("$label succeeded; displayId=${display.display.displayId}.")
                return display
            } catch (error: Exception) {
                val detail = "$label failed:\n${describeThrowable(error)}"
                errors += detail
                recordDiagnostic(detail, error)
            }
        }

        lastError = errors.joinToString("\n\n")
        return null
    }

    private fun logCreateAttempt(label: String, reader: ImageReader, densityDpi: Int, flags: Int) {
        val details = "createVirtualDisplay attempt=$label; sdk=${Build.VERSION.SDK_INT}; " +
            "manufacturer=${Build.MANUFACTURER}; buildDisplay=${Build.DISPLAY}; uid=${Process.myUid()}; " +
            "process=${Application.getProcessName()}; appContextPackage=${context.packageName}; " +
            "packageName=${identityContext.packageName}; opPackageName=${identityContext.opPackageName}; " +
            "attributionUid=${identityContext.attributionSource.uid}; " +
            "attributionPackage=${identityContext.attributionSource.packageName}; " +
            "flags=0x${flags.toString(16)}; width=${reader.width}; height=${reader.height}; dpi=$densityDpi"
        recordDiagnostic(details)
    }

    private fun readOptionalFlag(name: String): FlagValue {
        try {
            val field = DisplayManager::class.java.getDeclaredField(name)
            field.isAccessible = true
            return FlagValue(field.getInt(null))
        } catch (error: Exception) {
            recordDiagnostic("Regular reflection could not read optional flag $name; attempting scoped bypass.", error)
            return try {
                val exempted = HiddenApiBypass.addHiddenApiExemptions(
                    "Landroid/hardware/display/DisplayManager;",
                )
                if (!exempted) throw IllegalStateException("HiddenApiBypass rejected the DisplayManager exemption.")
                val field = DisplayManager::class.java.getDeclaredField(name)
                field.isAccessible = true
                FlagValue(field.getInt(null))
            } catch (bypassError: Exception) {
                recordDiagnostic(
                    "Optional flag $name is unavailable after the scoped hidden-API bypass; continuing without it.",
                    bypassError,
                )
                FlagValue(0)
            }
        }
    }

    private fun launchOnDisplay(componentName: String, displayId: Int) {
        val activityFlags = Intent.FLAG_ACTIVITY_NEW_TASK or (
            if (UnifiedPocketSettings.hideFromRecents(context)) {
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            } else {
                0
            }
        )
        val command = buildList {
            addAll(listOf("am", "start", "-W", "--display", displayId.toString(), "-f", activityFlags.toString()))
            addAll(listOf("-n", componentName))
        }
        runActivityManagerCommand(command)
    }

    private fun drainImages(reader: ImageReader) {
        synchronized(this) {
            val session = sessions.values.firstOrNull { it.reader === reader }
            if (session == null) {
                drainUntrackedReaderLocked(reader)
                return
            }
            if (session.saverEnabled && session.viewerSurface?.isValid != true) return
            val now = SystemClock.elapsedRealtime()
            session.consumerWakeTimes.addLast(now)
            trimMetricWindow(session.consumerWakeTimes, now)
            try {
                while (true) {
                    var image: Image? = null
                    try {
                        image = reader.acquireLatestImage() ?: break
                        session.acquiredFrameTimes.addLast(SystemClock.elapsedRealtime())
                        trimMetricWindow(session.acquiredFrameTimes, SystemClock.elapsedRealtime())
                        consumeImageLocked(session, image)
                    } finally {
                        image?.close()
                    }
                }

            } catch (error: Exception) {
                recordDiagnostic("Failed while draining an ImageReader frame.", error)
            }
        }
    }

    private fun drainUntrackedReaderLocked(reader: ImageReader) {
        try {
            while (true) {
                val image = reader.acquireLatestImage() ?: return
                image.close()
            }
        } catch (error: Exception) {
            recordDiagnostic("Failed while draining an untracked ImageReader frame.", error)
        }
    }

    private fun imageToPreviewJpeg(image: Image, maxLongSide: Int, quality: Int): ByteArray {
        val plane = image.planes.firstOrNull()
            ?: throw IllegalStateException("ImageReader returned an image without pixel planes.")
        val scaleX = kotlin.math.ceil(image.width / maxLongSide.toDouble()).toInt()
        val scaleY = kotlin.math.ceil(image.height / maxLongSide.toDouble()).toInt()
        val scale = maxOf(maxOf(1, scaleX), scaleY)
        val width = (image.width + scale - 1) / scale
        val height = (image.height + scale - 1) / scale
        val buffer = plane.buffer
        val pixels = IntArray(width * height)
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        for (y in 0 until height) {
            val sourceY = minOf(y * scale, image.height - 1)
            for (x in 0 until width) {
                val sourceX = minOf(x * scale, image.width - 1)
                val offset = sourceY * rowStride + sourceX * pixelStride
                val red = buffer.get(offset).toInt() and 0xff
                val green = buffer.get(offset + 1).toInt() and 0xff
                val blue = buffer.get(offset + 2).toInt() and 0xff
                val alpha = buffer.get(offset + 3).toInt() and 0xff
                pixels[y * width + x] = Color.argb(alpha, red, green, blue)
            }
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return try {
            ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                    "Live preview JPEG encoding failed."
                }
                output.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun imageToJpeg(image: Image): ByteArray {
        val plane = image.planes.firstOrNull()
            ?: throw IllegalStateException("ImageReader returned an image without pixel planes.")
        val buffer = plane.buffer
        val pixels = IntArray(image.width * image.height)
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        for (y in 0 until image.height) {
            val rowStart = y * rowStride
            for (x in 0 until image.width) {
                val offset = rowStart + x * pixelStride
                val red = buffer.get(offset).toInt() and 0xff
                val green = buffer.get(offset + 1).toInt() and 0xff
                val blue = buffer.get(offset + 2).toInt() and 0xff
                val alpha = buffer.get(offset + 3).toInt() and 0xff
                pixels[y * image.width + x] = Color.argb(alpha, red, green, blue)
            }
        }
        val bitmap = Bitmap.createBitmap(pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
        try {
            var current = bitmap
            while (true) {
                val encoded = ByteArrayOutputStream().use { output ->
                    check(current.compress(Bitmap.CompressFormat.JPEG, 85, output)) {
                        "Bitmap JPEG encoding failed."
                    }
                    output.toByteArray()
                }
                if (encoded.size <= MAX_SCREENSHOT_BYTES ||
                    current.width <= MIN_SCREENSHOT_DIMENSION ||
                    current.height <= MIN_SCREENSHOT_DIMENSION
                ) {
                    if (current !== bitmap) current.recycle()
                    return encoded
                }
                val smaller = Bitmap.createScaledBitmap(
                    current,
                    (current.width * 0.8f).toInt().coerceAtLeast(MIN_SCREENSHOT_DIMENSION),
                    (current.height * 0.8f).toInt().coerceAtLeast(MIN_SCREENSHOT_DIMENSION),
                    true,
                )
                if (current !== bitmap) current.recycle()
                current = smaller
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun runActivityManagerCommand(command: List<String>) {
        recordDiagnostic("Executing activity-manager argv=${command.joinToString(" ")}.")
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (error: IOException) {
            recordDiagnostic("Could not start the activity-manager command.", error)
            throw IllegalStateException("Could not start ${command.first()}: ${error.message}", error)
        }
        val output = ByteArrayOutputStream()
        val outputThread = Thread({
            process.inputStream.use { it.copyTo(output) }
        }, "AFKScreen-am-output").apply { isDaemon = true; start() }
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            outputThread.join(1_000)
            val detail = "Activity-manager command timed out: ${command.joinToString(" ")}; output=$output"
            recordDiagnostic(detail)
            throw IllegalStateException(detail)
        }
        outputThread.join(1_000)
        val result = output.toString(Charsets.UTF_8.name()).trim()
        val exitCode = process.exitValue()
        recordDiagnostic("Activity-manager exitCode=$exitCode; output=$result")
        if (exitCode != 0 || result.contains("Error:", ignoreCase = true) ||
            result.contains("Exception", ignoreCase = true)
        ) {
            throw IllegalStateException(
                "Activity-manager command failed (exit=$exitCode): ${command.joinToString(" ")}; output=$result",
            )
        }
    }

    private fun releaseDisplay(display: VirtualDisplay, reader: ImageReader) {
        try {
            display.release()
        } catch (error: Exception) {
            recordDiagnostic("Could not release VirtualDisplay cleanly.", error)
        }
        releaseReader(reader)
    }

    private fun releaseReader(reader: ImageReader) {
        try {
            reader.setOnImageAvailableListener(null, null)
            reader.close()
        } catch (error: Exception) {
            recordDiagnostic("Could not close ImageReader cleanly.", error)
        }
    }

    private fun recordDiagnostic(message: String, error: Throwable? = null) {
        val entry = buildString {
            appendLine("${System.currentTimeMillis()} $message")
            if (error != null) {
                appendLine(describeThrowable(error))
            }
        }
        synchronized(diagnosticBuffer) {
            diagnosticBuffer.append(entry)
            if (diagnosticBuffer.length > MAX_DIAGNOSTIC_LENGTH) {
                diagnosticBuffer.delete(0, diagnosticBuffer.length - MAX_DIAGNOSTIC_LENGTH)
            }
        }
        if (error == null) {
            Log.i(TAG, message)
        } else {
            Log.e(TAG, message, error)
        }
    }

    private fun describeThrowable(error: Throwable): String {
        val trace = StringWriter()
        error.printStackTrace(PrintWriter(trace))
        val causes = generateSequence(error) { it.cause }
            .mapIndexed { index, cause ->
                "cause[$index]=${cause.javaClass.name}: ${cause.message}"
            }
            .joinToString("\n")
        return "$causes\nFull stack trace:\n$trace"
    }

    companion object {
        private const val SAVER_APP_POLICY_INTERVAL_MS = 30_000L
        private const val LEGACY_PHYSICAL_DISPLAY_POWER_OFF_KEY = "dim_physical_display_power_off_active"
        private const val PHYSICAL_DISPLAY_RECOVERY_PATH =
            "/data/local/tmp/com.hiderlab.vd_dim_physical_display_recovery"
        private const val PHYSICAL_DISPLAY_POWER_MODE_OFF = 0
        private const val PHYSICAL_DISPLAY_POWER_MODE_NORMAL = 2
        private const val BUILT_IN_DISPLAY_ID_MAIN = 0
        private const val ACTIVITY_DUMP_TIMEOUT_SECONDS = 5L
        private const val MAX_ACTIVITY_DUMP_BYTES = 1_000_000
        private const val METRICS_WINDOW_MS = 5_000L
        private const val METRICS_WINDOW_SECONDS = 5.0
        private const val DEFAULT_SAVER_OUTPUT_INTERVAL_MS = 1_000
        private val SAVER_OUTPUT_INTERVALS_MS = setOf(500, 1_000, 2_000, 5_000)
        private const val TAG = "AFKScreen.UserService"
        private const val MAX_DIAGNOSTIC_LENGTH = 100_000
        private const val INJECT_INPUT_EVENT_MODE_ASYNC = 0
        private const val SCREENSHOT_TIMEOUT_SECONDS = 8L
        private const val PREVIEW_FRAME_INTERVAL_MS = 1_000L
        private const val FRAME_SAMPLE_INTERVAL_MS = 1_000L
        private const val PREVIEW_MAX_WIDTH = 360
        private const val PREVIEW_MAX_HEIGHT = 640
        private const val PREVIEW_JPEG_QUALITY = 72
        private const val FRAME_SAMPLE_JPEG_QUALITY = 60
        private const val MAX_SCREENSHOT_BYTES = 850_000
        private const val MIN_SCREENSHOT_DIMENSION = 320
        private const val DISPLAY_IME_POLICY_FALLBACK_DISPLAY = 1
        private const val DISPLAY_IME_POLICY_HIDE = 2
        private const val DISPLAY_RESIZE_VERIFY_TIMEOUT_MS = 1_000L
        private const val DISPLAY_RESIZE_VERIFY_INTERVAL_MS = 50L
        private const val MAX_COMMAND_DIAGNOSTIC_BYTES = 2_000
    }
}
