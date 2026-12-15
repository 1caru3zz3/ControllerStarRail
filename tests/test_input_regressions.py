#!/usr/bin/env python3
"""Host-side regression model for the 0.4.4 input-state fixes.

These tests exercise event sequences independently of Android hardware. They are
not a substitute for running the native bridge on a physical controller.
"""

from pathlib import Path
import unittest


UP, DOWN, LEFT, RIGHT = range(4)
STICK_CENTER = 32768


class InputModel:
    def __init__(self):
        self.dpad = [False] * 4
        self.hat_x = 0
        self.hat_y = 0
        self.stick_x = STICK_CENTER
        self.stick_y = STICK_CENTER
        self.emitted = []

    def dpad_key(self, code, value):
        down = value != 0  # autorepeat (2) is never used as a HAT magnitude
        if self.dpad[code] == down:
            return
        self.dpad[code] = down
        self.hat_x = int(self.dpad[RIGHT]) - int(self.dpad[LEFT])
        self.hat_y = int(self.dpad[DOWN]) - int(self.dpad[UP])
        self.emitted.append(("hat", self.hat_x, self.hat_y))

    def stick(self, axis, value):
        if axis == "x":
            self.stick_x = value
        else:
            self.stick_y = value
        self.emitted.append((axis, value))

    def resync(self, physical_keys, physical_axes):
        # The production bridge emits this neutral frame before querying state.
        self.dpad = [False] * 4
        self.hat_x = self.hat_y = 0
        self.stick_x = self.stick_y = STICK_CENTER
        self.emitted.append(("neutral",))
        for code in physical_keys:
            self.dpad_key(code, 1)
        for axis, value in physical_axes.items():
            self.stick(axis, value)


class InputRegressionTests(unittest.TestCase):
    def setUp(self):
        self.model = InputModel()

    def test_press_then_release_returns_hat_to_zero(self):
        self.model.dpad_key(RIGHT, 1)
        self.assertEqual((1, 0), (self.model.hat_x, self.model.hat_y))
        self.model.dpad_key(RIGHT, 0)
        self.assertEqual((0, 0), (self.model.hat_x, self.model.hat_y))

    def test_releasing_one_cross_direction_preserves_the_other(self):
        self.model.dpad_key(LEFT, 1)
        self.model.dpad_key(RIGHT, 1)
        self.assertEqual(0, self.model.hat_x)
        self.model.dpad_key(LEFT, 0)
        self.assertEqual(1, self.model.hat_x)
        self.model.dpad_key(RIGHT, 0)
        self.assertEqual(0, self.model.hat_x)

    def test_autorepeat_cannot_create_out_of_range_hat(self):
        self.model.dpad_key(UP, 1)
        before = list(self.model.emitted)
        self.model.dpad_key(UP, 2)
        self.assertEqual(before, self.model.emitted)
        self.assertIn(self.model.hat_y, (-1, 0, 1))
        self.model.dpad_key(UP, 0)
        self.assertEqual(0, self.model.hat_y)

    def test_releasing_one_diagonal_stick_axis_preserves_the_other(self):
        self.model.stick("x", 65535)
        self.model.stick("y", 65535)
        self.model.stick("x", STICK_CENTER)
        self.assertEqual(STICK_CENTER, self.model.stick_x)
        self.assertEqual(65535, self.model.stick_y)

    def test_dropped_events_neutralize_before_restoring_real_state(self):
        self.model.dpad_key(RIGHT, 1)
        self.model.stick("x", 65535)
        self.model.resync({LEFT}, {"x": 10000, "y": STICK_CENTER})
        self.assertIn(("neutral",), self.model.emitted)
        self.assertLess(
            self.model.emitted.index(("neutral",)),
            self.model.emitted.index(("hat", -1, 0)),
        )
        self.assertEqual(-1, self.model.hat_x)
        self.assertEqual(10000, self.model.stick_x)

    def test_dropped_release_cannot_leave_direction_or_stick_active(self):
        self.model.dpad_key(DOWN, 1)
        self.model.stick("y", 0)
        self.model.resync(set(), {"x": STICK_CENTER, "y": STICK_CENTER})
        self.assertEqual((0, 0), (self.model.hat_x, self.model.hat_y))
        self.assertEqual((STICK_CENTER, STICK_CENTER),
                         (self.model.stick_x, self.model.stick_y))

    def test_optional_deadzone_suppresses_drift_and_preserves_full_travel(self):
        def deadzone(value, percent):
            vmin, vmax = 0, 65535
            center = (vmin + vmax) // 2
            radius = (vmax - vmin) // 2
            width = radius * percent // 100
            magnitude = abs(value - center)
            if magnitude <= width:
                return center
            adjusted = (magnitude - width) * radius // (radius - width)
            return center - adjusted if value < center else center + adjusted

        self.assertEqual(32767, deadzone(32767, 10))
        self.assertEqual(32767, deadzone(32767 + 1000, 10))
        self.assertEqual(32767, deadzone(32767 - 1000, 10))
        self.assertEqual(0, deadzone(0, 10))
        self.assertEqual(65535, deadzone(65535, 10))
        self.assertEqual(40000, deadzone(40000, 0))


class NativeSourceContractTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        root = Path(__file__).resolve().parents[1]
        cls.source = (root / "native" / "uinput_x360.c").read_text(encoding="utf-8")

    def test_release_and_drop_guards_are_present_in_native_implementation(self):
        required = [
            "unsigned char dpad_keys[4]",
            "if (bridge.dpad_keys[index] == down) return;",
            "event->code == SYN_DROPPED",
            "resync_physical_state()",
            "EVIOCGKEY(sizeof(key_bits))",
            "EVIOCGABS(code)",
            "initialize_virtual_axes(bridge.virtual_fd)",
        ]
        for snippet in required:
            with self.subTest(snippet=snippet):
                self.assertIn(snippet, self.source)
        self.assertNotIn("hat_from_axis", self.source)

    def test_t3pro_ds4_profile_swaps_only_x_and_y(self):
        self.assertIn("{BTN_NORTH, BTN_WEST}, {BTN_WEST, BTN_NORTH}", self.source)
        self.assertIn('"t3pro", NULL, 0, t3pro_keys', self.source)
        t3pro = self.source.split("static const code_map_t t3pro_keys[]", 1)[1]
        t3pro = t3pro.split("};", 1)[0]
        self.assertNotIn("BTN_SOUTH", t3pro)
        self.assertNotIn("BTN_EAST", t3pro)
        self.assertIn('"t3pro · 九尾狐一代（有线 DS4，交换 X / Y）"',
                      (Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "java"
                       / "com" / "controllerstar" / "x360bridge" / "BridgeManager.java")
                      .read_text(encoding="utf-8"))

    def test_deadzone_is_opt_in_and_logged(self):
        root = Path(__file__).resolve().parents[1]
        manager = (root / "app" / "src" / "main" / "java" / "com" / "controllerstar"
                   / "x360bridge" / "BridgeManager.java").read_text(encoding="utf-8")
        self.assertIn("apply_stick_deadzone", self.source)
        self.assertIn('"--stick-deadzone"', self.source)
        self.assertIn("stick_deadzone > 50", self.source)
        self.assertIn("if (isStickDeadzoneEnabled())", manager)
        self.assertIn('command.append(" --stick-deadzone 10")', manager)
        self.assertIn("KEY_STICK_DEADZONE, false", manager)


if __name__ == "__main__":
    unittest.main(verbosity=2)
