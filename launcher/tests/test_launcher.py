"""Unit and headless UI lifecycle tests for the Crashing-Cam desktop launcher."""

from __future__ import annotations

import os
import sys
import tempfile
import unittest
from pathlib import Path

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")

LAUNCHER_DIR = Path(__file__).resolve().parents[1]
if str(LAUNCHER_DIR) not in sys.path:
    sys.path.insert(0, str(LAUNCHER_DIR))

from PySide6.QtWidgets import QApplication  # noqa: E402

from config_store import ConfigStore, LauncherConfig, normalize_url, parse_url_shortcut  # noqa: E402
from icon_utils import build_multi_res_ico_bytes  # noqa: E402
from main import MainWindow  # noqa: E402
from manual_content import MANUAL_HTML  # noqa: E402


class LauncherTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.app = QApplication.instance() or QApplication([])

    def test_normalize_url_variants(self) -> None:
        self.assertEqual(normalize_url(""), "")
        self.assertEqual(normalize_url("192.168.1.50"), "http://192.168.1.50:8080")
        self.assertEqual(normalize_url("http://100.64.0.5:8080/"), "http://100.64.0.5:8080")
        self.assertEqual(normalize_url("https://cam.local:9000/"), "https://cam.local:9000")

    def test_parse_url_shortcut_and_config_roundtrip(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            (base / "Abrir-Crashing-Cam-Local.url").write_text(
                "[InternetShortcut]\r\nURL=http://192.168.1.77:8080\r\n",
                encoding="ascii",
            )
            (base / "Abrir-Crashing-Cam-Remoto.url").write_text(
                "[InternetShortcut]\r\nURL=http://100.99.1.2:8080\r\n",
                encoding="ascii",
            )

            self.assertEqual(
                parse_url_shortcut(base / "Abrir-Crashing-Cam-Local.url"),
                "http://192.168.1.77:8080",
            )

            store = ConfigStore(base)
            cfg = store.load()
            cfg, changed = store.import_installer_shortcuts(cfg)
            self.assertTrue(changed)
            store.save(cfg)

            reloaded = store.load()
            self.assertEqual(reloaded.local_url, "http://192.168.1.77:8080")
            self.assertEqual(reloaded.remote_url, "http://100.99.1.2:8080")

    def test_ico_contains_six_frames(self) -> None:
        ico = build_multi_res_ico_bytes()
        # ICO header: 2 bytes reserved(0), 2 bytes type(1), 2 bytes count(6)
        self.assertEqual(ico[:6], b"\x00\x00\x01\x00\x06\x00")

    def test_headless_mainwindow_lifecycle(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            # First-time state without .url shortcuts: onboarding banner should be visible
            win_empty = MainWindow(base_dir=base)
            self.assertFalse(win_empty.onboarding_banner.isHidden())
            self.assertFalse(win_empty.copy_url("local"))
            win_empty.close()

            # With .url shortcut present: auto-imported, onboarding hidden, copy works
            (base / "Abrir-Crashing-Cam-Local.url").write_text(
                "[InternetShortcut]\r\nURL=http://127.0.0.1:59999\r\n",
                encoding="ascii",
            )
            win = MainWindow(base_dir=base)
            self.assertEqual(win.tabs.count(), 2)
            self.assertEqual(win.local_edit.text(), "http://127.0.0.1:59999")
            self.assertTrue(win.onboarding_banner.isHidden())
            self.assertTrue(win.copy_url("local"))
            self.assertEqual(QApplication.clipboard().text(), "http://127.0.0.1:59999")
            self.assertIn("Samsung Galaxy A03", MANUAL_HTML)
            win.tabs.setCurrentIndex(1)
            self.assertEqual(win.cfg.last_tab, 1)
            win.close()
            self.app.processEvents()


if __name__ == "__main__":
    unittest.main(verbosity=2)
