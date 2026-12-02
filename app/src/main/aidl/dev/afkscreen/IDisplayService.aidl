package dev.afkscreen;

import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;

interface IDisplayService {
    void destroy() = 16777114;
    void exit() = 1;
    int startDisplay(int width, int height, int densityDpi, String targetPackage) = 2;
    void stopDisplay(int displayId) = 3;
    int[] getActiveDisplayIds() = 4;
    boolean isDisplayAlive(int displayId) = 5;
    String getLastError() = 6;
    String getBackendInfo() = 7;
    String getDiagnosticsLog() = 8;
    String runDisplayDiagnostics(int width, int height, int densityDpi) = 9;
    void attachViewerSurface(int displayId, in Surface surface) = 10;
    void detachViewerSurface(int displayId) = 11;
    boolean injectMotionEvent(int displayId, in MotionEvent event) = 12;
    boolean injectKeyEvent(int displayId, in KeyEvent event) = 13;
    boolean resizeDisplay(int displayId, int width, int height, int densityDpi) = 14;
    int[] getDisplaySize(int displayId) = 15;
    void launchPackageOnDisplay(int displayId, String packageName) = 16;
    byte[] captureScreenshot(int displayId) = 17;
    void launchHomeOnDisplay(int displayId) = 18;
    void setViewerFrameRate(int displayId, int framesPerSecond) = 19;
    String getDisplayTargetPackage(int displayId) = 20;
    String getRunningTasks(int displayId) = 21;
    boolean removeTask(int displayId, int taskId) = 22;
    boolean bringTaskToFront(int displayId, int taskId) = 23;
    void forceStopPackage(String packageName) = 24;
    void clearDiagnostics() = 25;
    void setDisplayPreviewEnabled(int displayId, boolean enabled) = 26;
    byte[] getDisplayPreviewFrame(int displayId) = 27;
    void setSaverOutputPacing(int displayId, boolean enabled, int intervalMs) = 28;
    String getPerformanceMetrics(int displayId) = 29;
    boolean launchUriOnDisplay(int displayId, String packageName, String launchUri) = 30;
    String runPackageManagementCommand(in String[] arguments) = 31;
    void setFrameSamplingEnabled(int displayId, boolean enabled, int maxLongSide) = 32;
    byte[] getLatestFrameSample(int displayId) = 33;
    long getFrameChangeTimestamp(int displayId) = 34;
    String executeShellCommand(String command) = 35;
    void setViewerKeyboardEnabled(int displayId, boolean enabled) = 36;
    String getResourceUsage(int displayId) = 37;
    void setViewerDimmedSaver(int displayId, boolean enabled, int intervalMs) = 38;
    void refreshSaverBackgroundPolicy() = 39;
    void setPhysicalDisplayPowerMode(boolean enabled) = 40;
}
