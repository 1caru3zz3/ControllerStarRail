#!/usr/bin/env python3
"""Source contracts for bounded Shizuku reconnects and useful diagnostics."""

from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app" / "src" / "main" / "java" / "com" / "controllerstar" / "x360bridge"


def java_block(source, signature):
    """Return one Java method/constructor using balanced braces."""
    start = source.index(signature)
    opening = source.index("{", start)
    depth = 0
    for index in range(opening, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[start:index + 1]
    raise AssertionError("Unclosed Java block: " + signature)


class ShizukuReconnectContractTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manager = (JAVA / "BridgeManager.java").read_text(encoding="utf-8")
        cls.activity = (JAVA / "MainActivity.java").read_text(encoding="utf-8")
        cls.report = (JAVA / "DiagnosticLog.java").read_text(encoding="utf-8")

    def test_passive_refresh_does_not_reset_retry_state(self):
        connect = java_block(self.manager, "public void connect()")
        self.assertIn("connectLocked()", connect)
        self.assertNotIn("bindAttempts = 0", connect)
        self.assertNotIn("connectionGeneration++", connect)
        retry = java_block(self.manager, "public void retryConnection()")
        self.assertIn("bindAttempts = 0", retry)
        self.assertIn("connectionGeneration++", retry)
        self.assertIn("unbindUserServiceLocked()", retry)

    def test_binder_death_is_logged_and_waits_for_a_new_binder(self):
        self.assertIn("binderDeadListener = this::onShizukuBinderDead", self.manager)
        block = java_block(self.manager, "private void onShizukuBinderDead()")
        self.assertIn("DiagnosticLog.record", block)
        self.assertIn("unbindUserServiceLocked()", block)
        self.assertIn("Binder 已死亡", block)
        self.assertNotIn("scheduleRetryLocked", block)

    def test_connection_rejects_null_or_dead_binders(self):
        connected = java_block(
            self.manager, "public void onServiceConnected(ComponentName name, IBinder binder)"
        )
        self.assertIn("binder == null || !binder.pingBinder()", connected)
        self.assertIn("onUserServiceLost", connected)

    def test_lost_service_unbinds_before_scheduling_retry(self):
        lost = java_block(self.manager, "private void onUserServiceLost(String message)")
        self.assertIn("DiagnosticLog.record", lost)
        self.assertLess(lost.index("unbindUserServiceLocked()"), lost.index("scheduleRetryLocked"))
        failure = java_block(
            self.manager,
            "private void onConnectFailureLocked(String message, RuntimeException error)",
        )
        self.assertIn("unbindUserServiceLocked()", failure)
        self.assertIn("scheduleRetryLocked", failure)

    def test_remote_exception_uses_the_same_recovery_path(self):
        execute = java_block(self.manager, "public String execSync(String command)")
        remote_failure = execute.split("catch (RemoteException e)", 1)[1]
        self.assertIn("onUserServiceLost", remote_failure)
        self.assertIn("正在尝试重连", remote_failure)

    def test_shizuku_136_slow_start_has_a_full_server_timeout_and_backoff(self):
        self.assertIn("BIND_TIMEOUT_MILLIS = 35000L", self.manager)
        retry = java_block(self.manager, "private void scheduleRetryLocked(int generation)")
        self.assertIn("1L << Math.min(completedAttempts, 2)", retry)
        self.assertIn("retryScheduled = true", retry)
        self.assertLess(retry.index("retryScheduled = false"), retry.index("connectLocked()"))
        connect = java_block(self.manager, "private void connectLocked()")
        self.assertIn("if (retryScheduled) return", connect)
        self.assertIn("DiagnosticLog.record", retry)

    def test_waiting_ui_does_not_restart_or_queue_more_commands(self):
        prompt = java_block(self.manager, "public boolean isServiceConnecting()")
        self.assertIn("return binding", prompt)
        refresh = java_block(self.activity, "private void refresh(boolean manual)")
        self.assertIn("!manager.isCommandReady() && manager.isServiceConnecting()", refresh)
        self.assertLess(refresh.index("isServiceConnecting()"), refresh.index("manager.execAsync"))
        devices = java_block(self.activity, "private void refreshDevices(boolean showToast)")
        self.assertIn("!manager.isShizukuReady() || !manager.isCommandReady()", devices)
        self.assertIn("if (ready && System.currentTimeMillis()", self.activity)

    def test_remote_process_fallback_only_runs_after_a_user_service_failure(self):
        execute = java_block(self.manager, "public String execSync(String command)")
        self.assertIn("remoteProcessReady || remoteProcessFallbackAllowed", execute)
        self.assertIn("execRemoteProcessSync(command)", execute)
        timeout = java_block(self.manager, "private void onBindTimeout(int generation)")
        self.assertIn("remoteProcessFallbackAllowed = true", timeout)
        connect = java_block(self.manager, "private void connectLocked()")
        self.assertNotIn("remoteProcessFallbackAllowed = false", connect)
        fallback = java_block(self.manager, "private String execRemoteProcessSync(String command)")
        self.assertIn('getDeclaredMethod(\n                    "newProcess"', fallback)
        self.assertIn('new String[]{"sh", "-c", command}', fallback)
        self.assertIn("remoteProcessReady = true", fallback)
        self.assertIn("DiagnosticLog.record", fallback)
        self.assertIn("manager.isRemoteProcessFallback()", self.activity)
        self.assertIn("remoteProcessFallback=", self.report)

    def test_android_version_and_backend_guide_the_user(self):
        self.assertIn('SHEVERY_PACKAGE = "com.hamondev.shevery"', self.manager)
        recommend = java_block(self.manager, "public boolean shouldRecommendShevery()")
        self.assertIn("Build.VERSION.SDK_INT >= 37", recommend)
        backend = java_block(self.manager, "public boolean isSheveryBackend()")
        self.assertIn("Shizuku.getVersion() >= 14", backend)
        for snippet in [
            "需要启用 Shevery 兼容存根",
            "设置 → 应用 → 兼容性存根",
            "Android 17 建议使用 Shevery",
            "https://github.com/HmnDev-Tech/shevery/releases",
            "manager.getBackendName()",
        ]:
            with self.subTest(snippet=snippet):
                self.assertIn(snippet, self.activity)
        self.assertIn("backend=", self.report)
        self.assertIn("recommendShevery=", self.report)

    def test_report_and_hyperos_prompt_expose_the_external_dependency(self):
        self.assertIn("manager.getShizukuVersion()", self.report)
        self.assertIn("manager.getShizukuServerDetails()", self.report)
        for snippet in [
            "允许 Shizuku 自启动和后台运行",
            "省电策略设为「无限制」",
            "默认 USB 配置选择「不传输数据」",
            "停用 ADB 授权超时",
            "本应用无法代替它重启",
        ]:
            with self.subTest(snippet=snippet):
                self.assertIn(snippet, self.activity)


if __name__ == "__main__":
    unittest.main(verbosity=2)
