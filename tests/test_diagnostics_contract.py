#!/usr/bin/env python3
"""Source/manifest contracts for the user-initiated diagnostic report flow.

These are host-side structural checks, not Android instrumentation tests.
"""

from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app" / "src" / "main" / "java" / "com" / "controllerstar" / "x360bridge"


class DiagnosticFlowContractTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.activity = (JAVA / "MainActivity.java").read_text(encoding="utf-8")
        cls.report = (JAVA / "DiagnosticLog.java").read_text(encoding="utf-8")
        cls.provider = (JAVA / "DiagnosticProvider.java").read_text(encoding="utf-8")
        cls.application = (JAVA / "BridgeApplication.java").read_text(encoding="utf-8")
        cls.manager = (JAVA / "BridgeManager.java").read_text(encoding="utf-8")
        cls.manifest = (ROOT / "app" / "src" / "main" / "AndroidManifest.xml").read_text(
            encoding="utf-8"
        )

    def test_save_flow_restores_pending_report_and_truncates_overwrites(self):
        for snippet in [
            "STATE_PENDING_DIAGNOSTIC",
            "onSaveInstanceState(Bundle outState)",
            "savedInstanceState.getString(STATE_PENDING_DIAGNOSTIC)",
            "Intent.ACTION_CREATE_DOCUMENT",
            'openOutputStream(target, "wt")',
            '保存成功：',
            "待保存报告已失效",
        ]:
            with self.subTest(snippet=snippet):
                self.assertIn(snippet, self.activity)

    def test_share_flow_grants_read_access_to_a_read_only_provider(self):
        for snippet in [
            "Intent.ACTION_SEND",
            "Intent.EXTRA_STREAM",
            "ClipData.newUri",
            "Intent.FLAG_GRANT_READ_URI_PERMISSION",
            "DiagnosticProvider.uriFor",
        ]:
            with self.subTest(snippet=snippet):
                self.assertIn(snippet, self.activity)
        self.assertIn('!"r".equals(mode)', self.provider)
        self.assertIn("ParcelFileDescriptor.MODE_READ_ONLY", self.provider)
        self.assertIn("getCanonicalFile().getParentFile()", self.provider)
        self.assertIn('android:exported="false"', self.manifest)
        self.assertIn('android:grantUriPermissions="true"', self.manifest)
        self.assertNotIn("android.permission.INTERNET", self.manifest)
        self.assertNotIn("android.permission.WRITE_EXTERNAL_STORAGE", self.manifest)

    def test_report_contains_diagnostics_and_preserves_recent_share_targets(self):
        for snippet in [
            "static synchronized File writeReport",
            "[Shizuku]",
            "[Settings]",
            "[Latest bridge status]",
            "[App event log: previous file]",
            "[App event log: current file]",
            "[Latest UI device scan]",
            "[Native status, device scan, runtime and Shizuku logs]",
            "oldReports.length > 4",
            "yyyyMMdd-HHmmss-SSS",
        ]:
            with self.subTest(snippet=snippet):
                self.assertIn(snippet, self.report)
        self.assertIn("---NATIVE_LOG_LAST_500---", self.manager)
        self.assertIn("tail -n 500", self.manager)

    def test_shizuku_report_includes_upstream_crash_context(self):
        for snippet in [
            "---DEVICE_BUILD---",
            "ro.miui.ui.version.name",
            "ro.vendor.mediatek.platform",
            "---SHIZUKU_LOGCAT_LAST_500---",
            "ShizukuServiceStarter:V",
            "ShizukuApplication:V",
            "ShizukuRemoteProcess:V",
            "X360Bridge:V",
            "AndroidRuntime:E",
            "logcat -d -v threadtime",
        ]:
            with self.subTest(snippet=snippet):
                self.assertIn(snippet, self.manager)
        self.assertIn("Hardware: ", self.report)
        self.assertIn("remoteProcessFallback=", self.report)

    def test_crash_logging_always_delegates_to_the_android_handler(self):
        self.assertIn("Log.getStackTraceString(error)", self.application)
        self.assertIn('DiagnosticLog.record(this, "CRASH"', self.application)
        self.assertIn("finally {", self.application)
        self.assertIn("previous.uncaughtException(thread, error)", self.application)


if __name__ == "__main__":
    unittest.main(verbosity=2)
