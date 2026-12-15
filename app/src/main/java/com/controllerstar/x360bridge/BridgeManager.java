package com.controllerstar.x360bridge;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

/**
 * Owns the Shizuku connection and builds every shell command the app needs.
 * The native bridge itself runs as a detached process, so this class is only
 * needed while a command is being issued.
 */
public final class BridgeManager {
    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    public static final String SHEVERY_PACKAGE = "com.hamondev.shevery";
    private static final String TAG = "X360Bridge";
    private static final int PERMISSION_REQUEST_CODE = 1001;
    private static final int MAX_BIND_ATTEMPTS = 3;
    /* Shizuku itself allows 30 seconds for a UserService to start. A shorter
     * client timeout can unbind a slow 13.6 service just before it connects. */
    private static final long BIND_TIMEOUT_MILLIS = 35000L;
    private static final long BIND_RETRY_DELAY_MILLIS = 1500L;
    public static final String BINARY = "/data/local/tmp/x360bridge";
    public static final String PREFIX = BINARY;
    public static final String STATUS_FILE = PREFIX + ".status";
    public static final String LOG_FILE = PREFIX + ".log";
    public static final String PID_FILE = PREFIX + ".pid";
    public static final String MARKER = "---LOG---";
    public static final String META_MARKER = "---META---";

    private static final String PREFS = "bridge_settings";
    private static final String KEY_PROFILE = "profile";
    private static final String KEY_DEVICE = "device";
    private static final String KEY_GRAB = "grab";
    private static final String KEY_AUTOSTART = "autostart";
    private static final String KEY_CLOSE_OVERLAY = "close_overlay";
    private static final String KEY_IDENTITY = "identity";
    private static final String KEY_TRIGGER_MODE = "trigger_mode";
    private static final String KEY_TRIGGER_SWAP = "trigger_swap";
    private static final String KEY_TRIGGER_INVERT = "trigger_invert";
    private static final String KEY_STICK_DEADZONE = "stick_deadzone";

    public static final String[] PROFILES = {"auto", "redmi", "xbox", "ps", "android", "switch", "generic", "t3pro"};
    public static final String[] PROFILE_LABELS = {
            "auto（推荐）", "redmi", "xbox", "ps", "android", "switch", "generic",
            "t3pro · 九尾狐一代（有线 DS4，交换 X / Y）"
    };

    /* Identity presets must stay in sync with IDENTITIES[] in native/uinput_x360.c. */
    public static final String[] IDENTITIES = {"xbox360", "xboxone", "xboxbt", "ds4", "dualsense"};
    public static final String[] IDENTITY_LABELS = {
            "Xbox 360（默认 · 星穹铁道）",
            "Xbox One（USB）",
            "Xbox Wireless（蓝牙 · 原神候选）",
            "DualShock 4（蓝牙 · 原神候选）",
            "DualSense（蓝牙 · 原神 / 鸣潮候选）"
    };
    public static final String[] TRIGGER_MODES = {"auto", "analog", "digital"};
    public static final String[] TRIGGER_MODE_LABELS = {
            "自动（推荐 · 识别薄膜扳机）",
            "强制模拟量",
            "强制二值（只分按下 / 松开）"
    };

    public static final class Status {
        public String state = "unknown";
        public String profile = "-";
        public String physical = "";
        public String physicalPath = "";
        public String virtualId = "045e:028e";
        public long events = 0;
        public long uptime = 0;
        public String log = "";
        public boolean pidAlive = false;
        public boolean running() {
            boolean active = "running".equals(state) || "waiting".equals(state) || "starting".equals(state);
            /* A stale status file must never make the UI believe the bridge is
             * alive: the detached process can be reclaimed by the system. */
            return active && pidAlive;
        }
    }

    public interface Callback {
        void onResult(String result);
    }

    private static BridgeManager instance;

    private final Context app;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile IX360Service service;
    private volatile boolean remoteProcessReady;
    private volatile boolean remoteProcessFallbackAllowed;
    private volatile String connectionError = "";
    private Shizuku.UserServiceArgs serviceArgs;
    private boolean binding;
    private boolean retryScheduled;
    private boolean permissionRequesting;
    private boolean permissionListenerAdded;
    private int bindAttempts;
    private int connectionGeneration;

    private final Shizuku.OnBinderReceivedListener binderListener = () -> {
        synchronized (this) {
            service = null;
            remoteProcessReady = false;
            remoteProcessFallbackAllowed = false;
            binding = false;
            retryScheduled = false;
            permissionRequesting = false;
            bindAttempts = 0;
            connectionError = "";
            connectionGeneration++;
        }
        connect();
    };
    private final Shizuku.OnBinderDeadListener binderDeadListener = this::onShizukuBinderDead;
    private final Shizuku.OnRequestPermissionResultListener permissionListener =
            (requestCode, grantResult) -> {
                if (requestCode != PERMISSION_REQUEST_CODE) return;
                synchronized (this) {
                    permissionRequesting = false;
                    retryScheduled = false;
                    bindAttempts = 0;
                    if (grantResult != PackageManager.PERMISSION_GRANTED) {
                        connectionError = "Shizuku 授权被拒绝";
                        connectionGeneration++;
                        return;
                    }
                    connectionError = "";
                }
                connect();
            };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (binder == null || !binder.pingBinder()) {
                onUserServiceLost("Shizuku 返回了无效的服务 Binder");
                return;
            }
            synchronized (BridgeManager.this) {
                service = IX360Service.Stub.asInterface(binder);
                remoteProcessReady = false;
                remoteProcessFallbackAllowed = false;
                binding = false;
                retryScheduled = false;
                bindAttempts = 0;
                connectionError = "";
                connectionGeneration++;
            }
            DiagnosticLog.record(app, "SHIZUKU", "UserService 已连接");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            onUserServiceLost("Shizuku 服务连接已断开");
        }

        @Override
        public void onBindingDied(ComponentName name) {
            onUserServiceLost("Shizuku 服务绑定已失效");
        }

        @Override
        public void onNullBinding(ComponentName name) {
            onUserServiceLost("Shizuku 返回了空的服务绑定");
        }
    };

    private BridgeManager(Context context) {
        app = context.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!permissionListenerAdded) {
            Shizuku.addRequestPermissionResultListener(permissionListener);
            Shizuku.addBinderReceivedListenerSticky(binderListener);
            Shizuku.addBinderDeadListener(binderDeadListener);
            permissionListenerAdded = true;
        }
        connect();
    }

    public static synchronized BridgeManager get(Context context) {
        if (instance == null) instance = new BridgeManager(context);
        return instance;
    }

    public boolean isShizukuReady() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to check Shizuku permission", e);
            return false;
        }
    }

    public boolean isShizukuRunning() {
        return Shizuku.pingBinder();
    }

    public boolean isShizukuInstalled() {
        try {
            app.getPackageManager().getPackageInfo(SHIZUKU_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public boolean isSheveryInstalled() {
        try {
            app.getPackageManager().getPackageInfo(SHEVERY_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public boolean isSheveryBackend() {
        if (!isSheveryInstalled() || !Shizuku.pingBinder()) return false;
        try {
            return Shizuku.getVersion() >= 14;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean shouldRecommendShevery() {
        return Build.VERSION.SDK_INT >= 37;
    }

    public String getBackendName() {
        return isSheveryBackend() ? "Shevery" : "Shizuku";
    }

    public String getShizukuVersion() {
        try {
            android.content.pm.PackageInfo info =
                    app.getPackageManager().getPackageInfo(SHIZUKU_PACKAGE, 0);
            long versionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? info.getLongVersionCode() : info.versionCode;
            return info.versionName + " (" + versionCode + ")";
        } catch (PackageManager.NameNotFoundException e) {
            return "not installed";
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    public String getShizukuServerDetails() {
        if (!Shizuku.pingBinder()) return "unavailable";
        try {
            return "api=" + Shizuku.getVersion()
                    + ", patch=" + Shizuku.getServerPatchVersion()
                    + ", uid=" + Shizuku.getUid();
        } catch (RuntimeException e) {
            return "unknown";
        }
    }

    public void connect() {
        synchronized (this) {
            /* Periodic status refreshes also call connect(). They must not reset
             * the retry budget or invalidate a delayed retry; only a fresh
             * Binder, a successful connection or an explicit retry may do so. */
            connectLocked();
        }
    }

    public void retryConnection() {
        synchronized (this) {
            service = null;
            remoteProcessReady = false;
            remoteProcessFallbackAllowed = false;
            binding = false;
            retryScheduled = false;
            permissionRequesting = false;
            bindAttempts = 0;
            connectionError = "";
            connectionGeneration++;
            unbindUserServiceLocked();
        }
        connect();
    }

    private void connectLocked() {
        try {
            if (remoteProcessReady) return;
            /* A passive refresh must wait for the scheduled backoff. The delayed
             * task clears this flag immediately before calling connectLocked. */
            if (retryScheduled) return;
            if (!Shizuku.pingBinder()) {
                service = null;
                binding = false;
                permissionRequesting = false;
                connectionError = "Shizuku 服务未运行";
                return;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                service = null;
                binding = false;
                if (permissionRequesting) return;
                permissionRequesting = true;
                connectionError = "";
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE);
                return;
            }
            permissionRequesting = false;
            if (service != null || binding) return;
            if (bindAttempts >= MAX_BIND_ATTEMPTS) return;
            if (serviceArgs == null) {
                serviceArgs = new Shizuku.UserServiceArgs(
                        new ComponentName(app, X360Service.class))
                        .daemon(false)
                        .processNameSuffix("x360")
                        .debuggable(false)
                        .version(1)
                        .tag("x360bridge");
            }
            binding = true;
            bindAttempts++;
            connectionError = "";
            final int generation = ++connectionGeneration;
            Shizuku.bindUserService(serviceArgs, connection);
            handler.postDelayed(() -> onBindTimeout(generation), BIND_TIMEOUT_MILLIS);
        } catch (RuntimeException e) {
            onConnectFailureLocked("Shizuku 连接请求失败", e);
        }
    }

    private void onBindTimeout(int generation) {
        synchronized (this) {
            if (generation != connectionGeneration || !binding || service != null) return;
            binding = false;
            remoteProcessFallbackAllowed = true;
            connectionError = "Shizuku 服务绑定超时";
            Log.w(TAG, connectionError + " (attempt " + bindAttempts + ")");
            DiagnosticLog.record(app, "SHIZUKU", connectionError + "，第 " + bindAttempts + " 次");
            unbindUserServiceLocked();
            scheduleRetryLocked(generation);
        }
    }

    private void onShizukuBinderDead() {
        synchronized (this) {
            service = null;
            remoteProcessReady = false;
            remoteProcessFallbackAllowed = false;
            binding = false;
            retryScheduled = false;
            permissionRequesting = false;
            bindAttempts = 0;
            connectionError = "Shizuku 服务已断开";
            connectionGeneration++;
            unbindUserServiceLocked();
        }
        /* A dead Shizuku binder cannot be restarted by this app. Record the
         * actual event and wait for OnBinderReceivedListener after the user or
         * Shizuku itself starts the service again. */
        Log.w(TAG, "Shizuku binder died; waiting for the service to restart");
        DiagnosticLog.record(app, "SHIZUKU",
                "Shizuku Binder 已死亡，服务可能已被系统停止；等待服务恢复");
    }

    private void onUserServiceLost(String message) {
        synchronized (this) {
            service = null;
            remoteProcessReady = false;
            remoteProcessFallbackAllowed = true;
            binding = false;
            connectionError = message;
            int generation = ++connectionGeneration;
            Log.w(TAG, message);
            DiagnosticLog.record(app, "SHIZUKU", message);
            /* Drop the old ServiceConnection before retrying. Otherwise a dead
             * or null binding can remain attached alongside the next attempt. */
            unbindUserServiceLocked();
            scheduleRetryLocked(generation);
        }
    }

    private void onConnectFailureLocked(String message, RuntimeException error) {
        binding = false;
        remoteProcessFallbackAllowed = true;
        permissionRequesting = false;
        connectionError = message + "：" + error.getClass().getSimpleName();
        int generation = ++connectionGeneration;
        Log.e(TAG, connectionError, error);
        DiagnosticLog.record(app, "SHIZUKU", connectionError + "：" + error);
        unbindUserServiceLocked();
        if (bindAttempts > 0) scheduleRetryLocked(generation);
    }

    private void scheduleRetryLocked(int generation) {
        if (generation != connectionGeneration || bindAttempts >= MAX_BIND_ATTEMPTS) return;
        int completedAttempts = Math.max(0, bindAttempts - 1);
        long delay = BIND_RETRY_DELAY_MILLIS * (1L << Math.min(completedAttempts, 2));
        retryScheduled = true;
        DiagnosticLog.record(app, "SHIZUKU", "将在 " + delay + " ms 后重试 UserService 连接");
        handler.postDelayed(() -> {
            synchronized (BridgeManager.this) {
                if (generation != connectionGeneration || service != null || binding) return;
                retryScheduled = false;
                connectLocked();
            }
        }, delay);
    }

    private void unbindUserServiceLocked() {
        if (serviceArgs == null) return;
        try {
            Shizuku.unbindUserService(serviceArgs, connection, false);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to unbind stale Shizuku user service", e);
        }
    }

    public boolean isServiceConnected() {
        return service != null;
    }

    public boolean isCommandReady() {
        return service != null || (remoteProcessReady && isShizukuReady());
    }

    public boolean isRemoteProcessFallback() {
        return remoteProcessReady;
    }

    public boolean isServiceConnecting() {
        return binding;
    }

    public String getConnectionError() {
        return connectionError;
    }

    public void execAsync(final String command, final Callback callback) {
        executor.execute(() -> {
            String result;
            try {
                result = execSync(command);
            } catch (Exception e) {
                /* Never swallow the callback: callers use it to clear their
                 * in-flight flag, otherwise every later action looks dead. */
                result = "ERROR: " + e;
            }
            final String output = result;
            if (callback != null) {
                android.os.Handler handler = new android.os.Handler(app.getMainLooper());
                handler.post(() -> callback.onResult(output));
            }
        });
    }

    public String execSync(String command) {
        IX360Service current = service;
        if (current == null && !remoteProcessReady) {
            connect();
            for (int attempt = 0; attempt < 25 && service == null; ++attempt) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            current = service;
        }
        if (current == null && isShizukuReady()
                && (remoteProcessReady || remoteProcessFallbackAllowed)) {
            return execRemoteProcessSync(command);
        }
        if (current == null) {
            String detail = connectionError;
            return "ERROR: Shizuku 服务未就绪"
                    + (detail.isEmpty() ? "，请确认 Shizuku 已启动并已授权本应用" : "：" + detail);
        }
        try {
            return current.exec(command);
        } catch (RemoteException e) {
            onUserServiceLost("Shizuku 远程调用失败：" + e.getClass().getSimpleName());
            return "ERROR: Shizuku 服务连接已断开，正在尝试重连：" + e;
        }
    }

    private String execRemoteProcessSync(String command) {
        boolean wasReady = remoteProcessReady;
        try {
            /* API 13 hides this legacy entry point, but it avoids UserService
             * initialization and its MediaTek/HyperOS procName crash. */
            Method method = Shizuku.class.getDeclaredMethod(
                    "newProcess", String[].class, String[].class, String.class);
            method.setAccessible(true);
            Process process = (Process) method.invoke(null, new Object[]{
                    new String[]{"sh", "-c", command}, null, null});
            String output = readAll(process.getInputStream());
            String error = readAll(process.getErrorStream());
            int code = process.waitFor();
            remoteProcessReady = true;
            connectionError = "";
            if (!wasReady) {
                DiagnosticLog.record(app, "SHIZUKU", "UserService 不可用，已启用远程进程兼容模式");
            }
            return (output + error + "\nexit=" + code).trim();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "ERROR: Shizuku 远程进程调用已中断";
        } catch (Exception e) {
            remoteProcessReady = false;
            Throwable cause = e instanceof InvocationTargetException
                    && ((InvocationTargetException) e).getCause() != null
                    ? ((InvocationTargetException) e).getCause() : e;
            connectionError = "远程进程兼容模式失败：" + cause;
            Log.w(TAG, "Shizuku remote process fallback failed", cause);
            DiagnosticLog.record(app, "SHIZUKU", connectionError);
            return "ERROR: Shizuku " + connectionError;
        }
    }

    private static String readAll(InputStream stream) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = stream.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }
        return output.toString("UTF-8");
    }

    /** Copies the ABI-matched binary out of assets so the shell can reach it. */
    public String binaryAssetName() {
        String[] abis = Build.SUPPORTED_ABIS;
        for (String abi : abis) {
            String candidate = "bin/" + abi + "/uinput_x360";
            if (assetExists(candidate)) return candidate;
        }
        return assetExists("uinput_x360") ? "uinput_x360" : null;
    }

    private boolean assetExists(String name) {
        try (InputStream in = app.getAssets().open(name)) {
            return in.available() >= 0;
        } catch (IOException e) {
            return false;
        }
    }

    private String extractBinary() throws IOException {
        String asset = binaryAssetName();
        if (asset == null) return null;
        File dir = app.getExternalFilesDir(null);
        if (dir == null) return null;
        File target = new File(dir, "uinput_x360");
        try (InputStream in = app.getAssets().open(asset);
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[16384];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
        return target.getAbsolutePath();
    }

    public String installCommand() throws IOException {
        String source = extractBinary();
        if (source == null) return null;
        /* Writing directly over a running executable fails with ETXTBSY
         * ("Text file busy"). Stage it under a temp name and rename instead:
         * rename() can replace a busy file, the live process keeps its inode. */
        String temp = BINARY + ".new";
        return "cp '" + source + "' " + temp + " && chmod 755 " + temp
                + " && mv -f " + temp + " " + BINARY;
    }

    public String buildStartCommand() throws IOException {
        String install = installCommand();
        if (install == null) return null;
        StringBuilder command = new StringBuilder(install);
        /* Clear any stale/old instance first (a dead process may have left a
         * pid file behind), so the singleton lock never blocks a restart. */
        command.append(" && if [ -f ").append(PID_FILE)
                .append(" ]; then kill $(cat ").append(PID_FILE)
                .append(") 2>/dev/null; sleep 1; fi");
        command.append(" && ").append(BINARY)
                .append(" --detach --prefix ").append(PREFIX)
                .append(" --profile ").append(getProfile())
                .append(" --identity ").append(getIdentity())
                .append(" --trigger-mode ").append(getTriggerMode());
        if (isTriggerSwap()) command.append(" --trigger-swap");
        if (isTriggerInvert()) command.append(" --trigger-invert");
        if (isStickDeadzoneEnabled()) command.append(" --stick-deadzone 10");
        String device = getDevice();
        if (device != null && device.length() > 0 && !"auto".equals(device)) {
            command.append(" --device ").append(device);
        }
        if (!isGrab()) command.append(" --no-grab");
        return command.toString();
    }

    public String buildStopCommand() {
        return "if [ -x " + BINARY + " ]; then " + BINARY + " --stop --prefix " + PREFIX
                + "; else echo 'bridge binary missing, nothing to stop'; fi";
    }

    public String buildListCommand() throws IOException {
        String install = installCommand();
        if (install == null) return null;
        return install + " && " + BINARY + " --list";
    }

    public String buildStatusCommand() {
        return "cat " + STATUS_FILE + " 2>/dev/null; echo '" + META_MARKER + "'"
                + "; if [ -f " + PID_FILE + " ] && kill -0 $(cat " + PID_FILE + ") 2>/dev/null; "
                + "then echo alive; else echo dead; fi; echo '" + MARKER + "'"
                + "; tail -n 40 " + LOG_FILE + " 2>/dev/null";
    }

    public String buildDiagnosticsCommand() {
        return "echo '---STATUS_JSON---'; cat " + STATUS_FILE + " 2>/dev/null"
                + "; echo; echo '---DEVICE_LIST---'; if [ -x " + BINARY + " ]; then "
                + BINARY + " --list; else echo 'bridge binary missing'; fi"
                + "; echo '---DEVICE_BUILD---'"
                + "; for key in ro.build.display.id ro.build.version.incremental"
                + " ro.miui.ui.version.name ro.hardware ro.board.platform"
                + " ro.vendor.mediatek.platform; do echo -n \"$key=\"; getprop $key; done"
                + "; echo '---NATIVE_LOG_LAST_500---'; tail -n 500 " + LOG_FILE + " 2>/dev/null"
                + "; echo '---SHIZUKU_LOGCAT_LAST_500---'"
                + "; logcat -d -v threadtime ShizukuServiceStarter:V ShizukuApplication:V"
                + " ShizukuRemoteProcess:V X360Bridge:V X360Diagnostics:V AndroidRuntime:E"
                + " '*:S' 2>/dev/null | tail -n 500";
    }

    public String buildOverlayCommand() {
        return "am force-stop com.xiaomi.gamecenter; echo '已关闭游戏中心浮层'";
    }

    public Status parseStatus(String raw) {
        Status status = new Status();
        if (raw == null) return status;
        int logAt = raw.indexOf(MARKER);
        String head = logAt >= 0 ? raw.substring(0, logAt) : raw;
        status.log = logAt >= 0 ? raw.substring(logAt + MARKER.length()).trim() : "";
        int metaAt = head.indexOf(META_MARKER);
        String json = metaAt >= 0 ? head.substring(0, metaAt) : head;
        if (metaAt >= 0) {
            status.pidAlive = head.substring(metaAt + META_MARKER.length()).contains("alive");
        }
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start < 0 || end <= start) return status;
        try {
            JSONObject object = new JSONObject(json.substring(start, end + 1));
            status.state = object.optString("state", "unknown");
            status.profile = object.optString("profile", "-");
            status.physical = object.optString("physical", "");
            status.physicalPath = object.optString("physical_path", "");
            status.virtualId = object.optString("vid", "045e") + ":"
                    + object.optString("pid_hex", "028e");
            status.events = object.optLong("events", 0);
            status.uptime = object.optLong("uptime", 0);
        } catch (Exception ignored) {
            status.state = "unknown";
        }
        return status;
    }

    public String getProfile() { return prefs.getString(KEY_PROFILE, "auto"); }
    public void setProfile(String value) { prefs.edit().putString(KEY_PROFILE, value).apply(); }
    public String getDevice() { return prefs.getString(KEY_DEVICE, "auto"); }
    public void setDevice(String value) { prefs.edit().putString(KEY_DEVICE, value).apply(); }
    public boolean isGrab() { return prefs.getBoolean(KEY_GRAB, true); }
    public void setGrab(boolean value) { prefs.edit().putBoolean(KEY_GRAB, value).apply(); }
    public boolean isAutostart() { return prefs.getBoolean(KEY_AUTOSTART, true); }
    public void setAutostart(boolean value) { prefs.edit().putBoolean(KEY_AUTOSTART, value).apply(); }
    public boolean isCloseOverlay() { return prefs.getBoolean(KEY_CLOSE_OVERLAY, false); }
    public void setCloseOverlay(boolean value) { prefs.edit().putBoolean(KEY_CLOSE_OVERLAY, value).apply(); }

    public String getIdentity() { return prefs.getString(KEY_IDENTITY, "xbox360"); }
    public void setIdentity(String value) { prefs.edit().putString(KEY_IDENTITY, value).apply(); }
    public String getTriggerMode() { return prefs.getString(KEY_TRIGGER_MODE, "auto"); }
    public void setTriggerMode(String value) { prefs.edit().putString(KEY_TRIGGER_MODE, value).apply(); }
    public boolean isTriggerSwap() { return prefs.getBoolean(KEY_TRIGGER_SWAP, false); }
    public void setTriggerSwap(boolean value) { prefs.edit().putBoolean(KEY_TRIGGER_SWAP, value).apply(); }
    public boolean isTriggerInvert() { return prefs.getBoolean(KEY_TRIGGER_INVERT, false); }
    public void setTriggerInvert(boolean value) { prefs.edit().putBoolean(KEY_TRIGGER_INVERT, value).apply(); }
    public boolean isStickDeadzoneEnabled() { return prefs.getBoolean(KEY_STICK_DEADZONE, false); }
    public void setStickDeadzoneEnabled(boolean value) { prefs.edit().putBoolean(KEY_STICK_DEADZONE, value).apply(); }
}
