package com.controllerstar.x360bridge;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Small, local-only, rotating app event log plus user-initiated report export. */
final class DiagnosticLog {
    private static final String TAG = "X360Diagnostics";
    private static final long MAX_LOG_BYTES = 192L * 1024L;
    private static final String APP_LOG = "app.log";
    private static final String PREVIOUS_APP_LOG = "app-prev.log";

    private DiagnosticLog() {
    }

    static synchronized void record(Context context, String category, String message) {
        if (context == null || message == null || message.isEmpty()) return;
        File dir = directory(context);
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        File target = new File(dir, APP_LOG);
        String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date());
        String line = timestamp + " [" + category + "] " + message + "\n";
        byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
        try {
            if (target.length() + bytes.length > MAX_LOG_BYTES) rotate(dir, target);
            try (FileOutputStream out = new FileOutputStream(target, true)) {
                out.write(bytes);
            }
        } catch (IOException e) {
            Log.w(TAG, "Unable to append local diagnostic log", e);
        }
    }

    static synchronized File writeReport(Context context, BridgeManager manager,
                                         BridgeManager.Status status, String deviceList,
                                         String nativeDiagnostics) throws IOException {
        File logDir = directory(context);
        File reportDir = cacheDirectory(context);
        if (!reportDir.isDirectory() && !reportDir.mkdirs()) {
            throw new IOException("无法创建诊断日志目录");
        }
        /* Keep four previous reports in addition to the new one. A receiving app
         * may read a granted content URI asynchronously, so deleting the previous
         * report as soon as another is generated can break a legitimate share. */
        File[] oldReports = reportDir.listFiles((dir, name) ->
                name.startsWith("ControllerStarRail-diagnostic-") && name.endsWith(".txt"));
        if (oldReports != null && oldReports.length > 4) {
            java.util.Arrays.sort(oldReports, (left, right) ->
                    Long.compare(right.lastModified(), left.lastModified()));
            for (int i = 4; i < oldReports.length; ++i) {
                //noinspection ResultOfMethodCallIgnored
                oldReports[i].delete();
            }
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
        File report = new File(reportDir, "ControllerStarRail-diagnostic-" + stamp + ".txt");
        StringBuilder text = new StringBuilder(64 * 1024);
        text.append("ControllerStarRail diagnostic report\n");
        text.append("Generated: ").append(new SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(new Date())).append("\n");
        text.append("App: ").append(versionName(context)).append('\n');
        text.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        text.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n");
        text.append("Hardware: ").append(Build.HARDWARE).append(" / ").append(Build.BOARD).append('\n');
        text.append("ABI: ").append(join(Build.SUPPORTED_ABIS)).append("\n\n");

        text.append("[Shizuku]\ninstalled=").append(manager.isShizukuInstalled())
                .append("\nsheveryInstalled=").append(manager.isSheveryInstalled())
                .append("\nbackend=").append(manager.getBackendName())
                .append("\nrecommendShevery=").append(manager.shouldRecommendShevery())
                .append("\nversion=").append(manager.getShizukuVersion())
                .append("\nserver=").append(manager.getShizukuServerDetails())
                .append("\nrunning=").append(manager.isShizukuRunning())
                .append("\nauthorized=").append(manager.isShizukuReady())
                .append("\nserviceConnected=").append(manager.isServiceConnected())
                .append("\ncommandReady=").append(manager.isCommandReady())
                .append("\nremoteProcessFallback=").append(manager.isRemoteProcessFallback())
                .append("\nconnectionError=").append(manager.getConnectionError()).append("\n\n");

        text.append("[Settings]\nprofile=").append(manager.getProfile())
                .append("\ndevice=").append(manager.getDevice())
                .append("\nidentity=").append(manager.getIdentity())
                .append("\ntriggerMode=").append(manager.getTriggerMode())
                .append("\ntriggerSwap=").append(manager.isTriggerSwap())
                .append("\ntriggerInvert=").append(manager.isTriggerInvert())
                .append("\nstickDeadzone=").append(manager.isStickDeadzoneEnabled() ? 10 : 0)
                .append("\ngrab=").append(manager.isGrab())
                .append("\nautostart=").append(manager.isAutostart())
                .append("\ncloseOverlay=").append(manager.isCloseOverlay()).append("\n\n");

        text.append("[Latest bridge status]\nstate=").append(status.state)
                .append("\nrunning=").append(status.running())
                .append("\npidAlive=").append(status.pidAlive)
                .append("\nprofile=").append(status.profile)
                .append("\nphysical=").append(status.physical)
                .append("\nphysicalPath=").append(status.physicalPath)
                .append("\nvirtual=").append(status.virtualId)
                .append("\nevents=").append(status.events)
                .append("\nuptimeSeconds=").append(status.uptime).append("\n\n");

        text.append("[App event log: previous file]\n")
                .append(read(new File(logDir, PREVIOUS_APP_LOG)))
                .append("\n[App event log: current file]\n")
                .append(read(new File(logDir, APP_LOG)))
                .append("\n[Latest UI device scan]\n")
                .append(deviceList == null || deviceList.isEmpty() ? "(none)" : deviceList)
                .append("\n\n[Native status, device scan, runtime and Shizuku logs]\n")
                .append(nativeDiagnostics == null || nativeDiagnostics.isEmpty()
                        ? "(unavailable)" : nativeDiagnostics)
                .append("\n\n[When reporting]\n")
                .append("Please describe the expected behaviour, actual behaviour and reproduction steps.\n")
                .append("Review the report before sharing; device names and local input paths are included for diagnosis.\n");

        try (FileOutputStream stream = new FileOutputStream(report);
             Writer writer = new OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
            writer.write(text.toString());
        }
        return report;
    }

    static File directory(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), "diagnostics");
    }

    static File cacheDirectory(Context context) {
        return new File(context.getApplicationContext().getCacheDir(), "diagnostics");
    }

    private static void rotate(File dir, File target) throws IOException {
        File previous = new File(dir, PREVIOUS_APP_LOG);
        if (previous.exists() && !previous.delete()) {
            throw new IOException("Unable to remove old diagnostic log");
        }
        if (target.exists() && !target.renameTo(previous)) {
            throw new IOException("Unable to rotate diagnostic log");
        }
    }

    private static String read(File file) {
        if (!file.isFile()) return "(none)";
        StringBuilder out = new StringBuilder();
        char[] buffer = new char[8192];
        /* Decode a character stream instead of individual byte chunks: a UTF-8
         * Chinese character may straddle two reads and must not become U+FFFD. */
        try (java.io.Reader in = new java.io.InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8)) {
            int count;
            while ((count = in.read(buffer)) != -1) {
                out.append(buffer, 0, count);
            }
        } catch (IOException e) {
            return "(read failed: " + e + ")";
        }
        return out.toString();
    }

    private static String versionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName + " (" + info.versionCode + ")";
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String join(String[] values) {
        if (values == null || values.length == 0) return "unknown";
        StringBuilder out = new StringBuilder();
        for (String value : values) {
            if (out.length() > 0) out.append(',');
            out.append(value);
        }
        return out.toString();
    }
}
