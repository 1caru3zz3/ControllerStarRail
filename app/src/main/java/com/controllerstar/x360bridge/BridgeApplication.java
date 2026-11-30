package com.controllerstar.x360bridge;

import android.app.Application;
import android.util.Log;

/** Makes the Shizuku connection available to the activity, service and receivers. */
public class BridgeApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        installCrashLogger();
        DiagnosticLog.record(this, "APP", "应用进程启动");
        BridgeManager.get(this);
    }

    private void installCrashLogger() {
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        /* Android installs its own handler before Application.onCreate(). Keep
         * the original handler responsible for the actual crash termination. */
        if (previous == null) return;
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                DiagnosticLog.record(this, "CRASH", "线程 " + thread.getName()
                        + " 未捕获异常：\n" + Log.getStackTraceString(error));
            } catch (Exception loggingError) {
                Log.e("X360Diagnostics", "Unable to persist crash", loggingError);
            } finally {
                previous.uncaughtException(thread, error);
            }
        });
    }
}
