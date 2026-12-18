"""Crashing-Cam Windows Desktop Launcher: instructions, connectivity probe, and 1-click viewer."""

from __future__ import annotations

import subprocess
import sys
import webbrowser
from pathlib import Path
from typing import Dict, Optional

from PySide6.QtCore import QByteArray, QEvent, QTimer, Qt
from PySide6.QtGui import QIcon, QKeySequence, QShortcut
from PySide6.QtWidgets import (
    QApplication,
    QFormLayout,
    QGridLayout,
    QGroupBox,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QMainWindow,
    QMessageBox,
    QPushButton,
    QTabWidget,
    QTextBrowser,
    QVBoxLayout,
    QWidget,
)

from config_store import ConfigStore, LauncherConfig, normalize_url
from icon_utils import apply_win32_window_icon, set_windows_app_user_model_id, write_unique_icon
from manual_content import APP_DATE, APP_VERSION, MANUAL_HTML
from probe_worker import CameraProbeWorker


APP_STYLESHEET = """
QMainWindow, QWidget {
    background-color: #0b0f14;
    color: #e6edf3;
    font-family: 'Segoe UI', Arial, sans-serif;
    font-size: 13px;
}
QTabWidget::pane {
    border: 1px solid #283241;
    border-radius: 8px;
    background-color: #10161f;
    padding: 8px;
}
QTabBar::tab {
    background-color: #131922;
    color: #8b949e;
    border: 1px solid #283241;
    border-bottom: none;
    border-top-left-radius: 6px;
    border-top-right-radius: 6px;
    padding: 8px 16px;
    margin-right: 4px;
    font-weight: 600;
}
QTabBar::tab:selected {
    background-color: #10161f;
    color: #58a6ff;
    border-color: #388bfd;
}
QGroupBox {
    border: 1px solid #283241;
    border-radius: 8px;
    margin-top: 10px;
    padding-top: 14px;
    font-weight: 600;
    color: #c9d1d9;
}
QGroupBox::title {
    subcontrol-origin: margin;
    left: 12px;
    padding: 0 6px;
}
QLineEdit {
    background-color: #0b0f14;
    border: 1px solid #283241;
    border-radius: 6px;
    padding: 7px 10px;
    color: #e6edf3;
}
QLineEdit:focus {
    border-color: #58a6ff;
}
QPushButton {
    background-color: #1a222d;
    border: 1px solid #30363d;
    border-radius: 6px;
    padding: 8px 14px;
    color: #e6edf3;
    font-weight: 600;
}
QPushButton:hover {
    background-color: #232e3d;
    border-color: #4b5563;
}
QPushButton#primaryBtn {
    background-color: #1f6feb;
    border-color: #388bfd;
    color: #ffffff;
    font-size: 14px;
    padding: 10px 18px;
}
QPushButton#primaryBtn:hover {
    background-color: #388bfd;
}
"""


class MainWindow(QMainWindow):
    """Main desktop launcher window for Crashing-Cam."""

    def __init__(self, base_dir: Optional[Path] = None) -> None:
        super().__init__()
        self.store = ConfigStore(base_dir)
        self.cfg: LauncherConfig = self.store.load()
        self.cfg, changed = self.store.import_installer_shortcuts(self.cfg)
        if changed:
            self.store.save(self.cfg)

        self._active_workers: list[CameraProbeWorker] = []
        self._current_probe: Optional[CameraProbeWorker] = None
        self._last_probe_results: Dict[str, Dict[str, object]] = {}
        self._ico_path: Optional[Path] = None

        self.setWindowTitle(f"Crashing-Cam v{APP_VERSION} • Centro de Control e Instrucciones")
        self.resize(780, 580)
        self.setMinimumSize(640, 480)

        self._build_ui()
        self._load_config_into_ui()
        self._restore_geometry()
        self._apply_app_icon()

        QShortcut(QKeySequence("F1"), self, activated=lambda: self.tabs.setCurrentIndex(1))
        QTimer.singleShot(150, self.start_probe)

    def _build_ui(self) -> None:
        central = QWidget()
        root_layout = QVBoxLayout(central)
        root_layout.setContentsMargins(14, 12, 14, 12)
        root_layout.setSpacing(10)

        # Header
        header = QHBoxLayout()
        title_lbl = QLabel("Crashing-Cam")
        title_lbl.setStyleSheet("font-size: 20px; font-weight: 700; color: #e6edf3;")
        dot_lbl = QLabel("●")
        dot_lbl.setStyleSheet("font-size: 16px; color: #ff1e2d;")
        sub_lbl = QLabel("Acceso directo al visor web + Guía operativa (F1)")
        sub_lbl.setStyleSheet("color: #8b949e; font-size: 12px;")

        header.addWidget(dot_lbl)
        header.addWidget(title_lbl)
        header.addSpacing(8)
        header.addWidget(sub_lbl)
        header.addStretch()
        root_layout.addLayout(header)

        # Tabs
        self.tabs = QTabWidget()
        self.tabs.addTab(self._build_connect_tab(), "Conectar y Abrir Cámara")
        self.tabs.addTab(self._build_manual_tab(), "Cómo Funciona e Instrucciones")
        self.tabs.currentChanged.connect(self._on_tab_changed)
        root_layout.addWidget(self.tabs, stretch=1)

        # Footer
        footer = QHBoxLayout()
        self.footer_status = QLabel("Listo. Presioná F1 para abrir las instrucciones.")
        self.footer_status.setStyleSheet("color: #8b949e; font-size: 12px;")
        ver_lbl = QLabel(f"v{APP_VERSION} ({APP_DATE})")
        ver_lbl.setStyleSheet("color: #6e7681; font-size: 12px;")
        footer.addWidget(self.footer_status)
        footer.addStretch()
        footer.addWidget(ver_lbl)
        root_layout.addLayout(footer)

        self.setCentralWidget(central)

    def _build_connect_tab(self) -> QWidget:
        tab = QWidget()
        layout = QVBoxLayout(tab)
        layout.setSpacing(10)

        # First-time onboarding banner (visible only when no URLs are configured yet)
        self.onboarding_banner = QLabel(
            "<b>¿Primera vez?</b> Conectá el Samsung A03 por USB y hacé clic en "
            "<b>Instalar en A03 (USB)</b> abajo. Si ya está instalado, pegá la IP de la cámara y presioná Enter."
        )
        self.onboarding_banner.setWordWrap(True)
        self.onboarding_banner.setStyleSheet(
            "background-color: #13233a; border: 1px solid #388bfd; border-radius: 8px; "
            "padding: 10px 12px; color: #dbeafe; font-size: 12px;"
        )
        layout.addWidget(self.onboarding_banner)

        # Config group
        cfg_box = QGroupBox("Direcciones de la cámara (Samsung Galaxy A03)")
        form = QFormLayout(cfg_box)
        form.setSpacing(9)

        self.name_edit = QLineEdit()
        self.name_edit.setPlaceholderText("Ej: Samsung A03 - Entrada")
        self.name_edit.editingFinished.connect(self._save_fields)

        local_row = QHBoxLayout()
        self.local_edit = QLineEdit()
        self.local_edit.setPlaceholderText("Ej: 192.168.1.50 (se completa http://...:8080)")
        self.local_edit.editingFinished.connect(self._save_fields)
        self.local_edit.returnPressed.connect(self.start_probe)
        self.btn_copy_local = QPushButton("Copiar")
        self.btn_copy_local.setFixedWidth(68)
        self.btn_copy_local.clicked.connect(lambda: self.copy_url("local"))
        self.local_badge = self._make_badge("SIN VERIFICAR", "#8b949e")
        local_row.addWidget(self.local_edit, stretch=1)
        local_row.addWidget(self.btn_copy_local)
        local_row.addWidget(self.local_badge)

        remote_row = QHBoxLayout()
        self.remote_edit = QLineEdit()
        self.remote_edit.setPlaceholderText("Ej: 100.64.0.10 (IP de Tailscale fuera de casa)")
        self.remote_edit.editingFinished.connect(self._save_fields)
        self.remote_edit.returnPressed.connect(self.start_probe)
        self.btn_copy_remote = QPushButton("Copiar")
        self.btn_copy_remote.setFixedWidth(68)
        self.btn_copy_remote.clicked.connect(lambda: self.copy_url("remote"))
        self.remote_badge = self._make_badge("SIN VERIFICAR", "#8b949e")
        remote_row.addWidget(self.remote_edit, stretch=1)
        remote_row.addWidget(self.btn_copy_remote)
        remote_row.addWidget(self.remote_badge)

        form.addRow("Nombre:", self.name_edit)
        form.addRow("URL Red Local (Wi-Fi):", local_row)
        form.addRow("URL Remota (Tailscale):", remote_row)
        layout.addWidget(cfg_box)

        # Open actions group
        open_box = QGroupBox("Abrir monitoreo en el navegador")
        open_v = QVBoxLayout(open_box)
        open_v.setSpacing(10)

        hint = QLabel(
            "La clave que configuraste al instalar se pide una única vez y queda guardada en caché en tu navegador."
        )
        hint.setWordWrap(True)
        hint.setStyleSheet("color: #8b949e; font-size: 12px;")
        open_v.addWidget(hint)

        btn_row = QHBoxLayout()
        self.btn_open_auto = QPushButton("Abrir Automático (Recomendado)")
        self.btn_open_auto.setObjectName("primaryBtn")
        self.btn_open_auto.clicked.connect(self.open_auto_url)

        self.btn_open_local = QPushButton("Abrir Red Local")
        self.btn_open_local.clicked.connect(lambda: self.open_specific_url("local"))

        self.btn_open_remote = QPushButton("Abrir Remoto (Tailscale)")
        self.btn_open_remote.clicked.connect(lambda: self.open_specific_url("remote"))

        btn_row.addWidget(self.btn_open_auto, stretch=2)
        btn_row.addWidget(self.btn_open_local, stretch=1)
        btn_row.addWidget(self.btn_open_remote, stretch=1)
        open_v.addLayout(btn_row)
        layout.addWidget(open_box)

        # Tools & Samsung A03 USB utilities (2-row responsive grid)
        tools_box = QGroupBox("Herramientas e instalación en Samsung A03 (USB)")
        tools_grid = QGridLayout(tools_box)
        tools_grid.setSpacing(8)

        self.btn_probe = QPushButton("Verificar conexión")
        self.btn_probe.clicked.connect(self.start_probe)

        self.btn_import = QPushButton("Importar .url")
        self.btn_import.clicked.connect(self.import_urls_clicked)

        self.btn_install = QPushButton("Instalar en A03 (USB)")
        self.btn_install.clicked.connect(lambda: self._run_installer_bat("Instalar-Crashing-Cam.bat"))

        self.btn_exit_kiosk = QPushButton("Desactivar Kiosco")
        self.btn_exit_kiosk.clicked.connect(lambda: self._run_installer_bat("Desactivar-Kiosco-A03.bat"))

        self.btn_restore = QPushButton("Restaurar Apps")
        self.btn_restore.clicked.connect(lambda: self._run_installer_bat("Restaurar-Apps-A03.bat"))

        self.btn_guide = QPushButton("Guía Rápida (F1)")
        self.btn_guide.clicked.connect(lambda: self.tabs.setCurrentIndex(1))

        tools_grid.addWidget(self.btn_probe, 0, 0)
        tools_grid.addWidget(self.btn_import, 0, 1)
        tools_grid.addWidget(self.btn_install, 0, 2)
        tools_grid.addWidget(self.btn_exit_kiosk, 1, 0)
        tools_grid.addWidget(self.btn_restore, 1, 1)
        tools_grid.addWidget(self.btn_guide, 1, 2)

        layout.addWidget(tools_box)
        layout.addStretch()
        return tab

    def _build_manual_tab(self) -> QWidget:
        tab = QWidget()
        layout = QVBoxLayout(tab)
        browser = QTextBrowser()
        browser.setOpenExternalLinks(True)
        browser.setHtml(MANUAL_HTML)
        browser.setStyleSheet("border: none; background-color: #0b0f14;")
        layout.addWidget(browser)
        return tab

    @staticmethod
    def _make_badge(text: str, color: str) -> QLabel:
        lbl = QLabel(text)
        lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        lbl.setMinimumWidth(120)
        lbl.setStyleSheet(
            f"border: 1px solid {color}; border-radius: 6px; padding: 4px 8px; "
            f"color: {color}; font-size: 11px; font-weight: 700;"
        )
        return lbl

    @staticmethod
    def _set_badge(badge: QLabel, text: str, color: str) -> None:
        badge.setText(text)
        badge.setStyleSheet(
            f"border: 1px solid {color}; border-radius: 6px; padding: 4px 8px; "
            f"color: {color}; font-size: 11px; font-weight: 700;"
        )

    def _load_config_into_ui(self) -> None:
        self.name_edit.setText(self.cfg.camera_name)
        self.local_edit.setText(self.cfg.local_url)
        self.remote_edit.setText(self.cfg.remote_url)
        if 0 <= self.cfg.last_tab < self.tabs.count():
            self.tabs.setCurrentIndex(self.cfg.last_tab)
        self._update_onboarding_visibility()

    def _update_onboarding_visibility(self) -> None:
        has_any_url = bool(self.cfg.local_url or self.cfg.remote_url)
        self.onboarding_banner.setVisible(not has_any_url)

    def _save_fields(self) -> None:
        self.cfg.camera_name = self.name_edit.text().strip() or "Samsung A03 - Principal"
        self.cfg.local_url = normalize_url(self.local_edit.text())
        self.cfg.remote_url = normalize_url(self.remote_edit.text())
        self.local_edit.setText(self.cfg.local_url)
        self.remote_edit.setText(self.cfg.remote_url)
        self._update_onboarding_visibility()
        self.store.save(self.cfg)

    def copy_url(self, kind: str) -> bool:
        """Copy the local or remote camera URL to the clipboard."""
        self._save_fields()
        target = self.cfg.local_url if kind == "local" else self.cfg.remote_url
        if not target:
            self.footer_status.setText("No hay URL para copiar en ese campo.")
            return False
        clipboard = QApplication.clipboard()
        if clipboard is not None:
            clipboard.setText(target)
        self.footer_status.setText(f"URL copiada al portapapeles: {target}")
        return True

    def _check_shortcuts_if_active(self) -> None:
        self.cfg, changed = self.store.import_installer_shortcuts(self.cfg)
        if changed:
            self.store.save(self.cfg)
            self._load_config_into_ui()
            self.footer_status.setText("Nuevas URLs detectadas desde el instalador.")
            self.start_probe()

    def changeEvent(self, event) -> None:  # noqa: N802
        super().changeEvent(event)
        if event.type() == QEvent.Type.ActivationChange and self.isActiveWindow():
            QTimer.singleShot(0, self._check_shortcuts_if_active)

    def _on_tab_changed(self, idx: int) -> None:
        self.cfg.last_tab = idx
        self.store.save(self.cfg)

    def import_urls_clicked(self) -> None:
        self._save_fields()
        self.cfg, changed = self.store.import_installer_shortcuts(self.cfg)
        self._load_config_into_ui()
        if changed:
            self.store.save(self.cfg)
            self.footer_status.setText("URLs importadas desde los accesos directos del instalador.")
            self.start_probe()
        else:
            self.footer_status.setText("No se encontraron archivos .url nuevos junto al ejecutable.")

    def start_probe(self) -> None:
        self._save_fields()
        if self._current_probe is not None:
            self._retire_worker(self._current_probe)

        self._set_badge(self.local_badge, "VERIFICANDO...", "#d29922")
        self._set_badge(self.remote_badge, "VERIFICANDO...", "#d29922")
        self.footer_status.setText("Verificando conectividad con la cámara...")

        worker = CameraProbeWorker(self.cfg.local_url, self.cfg.remote_url, self)
        worker.result_ready.connect(self._on_probe_results)
        worker.finished.connect(lambda w=worker: self._cleanup_worker(w))
        self._active_workers.append(worker)
        self._current_probe = worker
        worker.start()

    def _on_probe_results(self, results: Dict[str, Dict[str, object]]) -> None:
        self._last_probe_results = results
        local_info = results.get("local", {})
        remote_info = results.get("remote", {})

        if local_info.get("online"):
            self._set_badge(self.local_badge, "EN LÍNEA", "#3fb950")
        elif not self.cfg.local_url:
            self._set_badge(self.local_badge, "SIN URL", "#8b949e")
        else:
            self._set_badge(self.local_badge, "SIN RESPUESTA", "#f85149")

        if remote_info.get("online"):
            self._set_badge(self.remote_badge, "EN LÍNEA", "#3fb950")
        elif not self.cfg.remote_url:
            self._set_badge(self.remote_badge, "SIN URL", "#8b949e")
        else:
            self._set_badge(self.remote_badge, "SIN RESPUESTA", "#f85149")

        if local_info.get("online") or remote_info.get("online"):
            self.footer_status.setText("Cámara lista para abrir.")
        elif not self.cfg.local_url and not self.cfg.remote_url:
            self.footer_status.setText("Configurá tu Samsung A03 con 'Instalar en A03 (USB)' o pegá la IP arriba.")
        else:
            self.footer_status.setText("No se detectó respuesta aún (verificá Wi-Fi/Tailscale o revisá la IP).")

    def open_auto_url(self) -> None:
        self._save_fields()
        local_up = bool(self._last_probe_results.get("local", {}).get("online"))
        remote_up = bool(self._last_probe_results.get("remote", {}).get("online"))

        if local_up and self.cfg.local_url:
            target = self.cfg.local_url
        elif remote_up and self.cfg.remote_url:
            target = self.cfg.remote_url
        elif self.cfg.local_url:
            target = self.cfg.local_url
        elif self.cfg.remote_url:
            target = self.cfg.remote_url
        else:
            QMessageBox.information(
                self,
                "Falta configurar URL",
                "Primero ejecutá 'Instalar en A03' o escribí la URL local o de Tailscale de tu Samsung A03.",
            )
            return

        self._launch_browser(target)

    def open_specific_url(self, kind: str) -> None:
        self._save_fields()
        target = self.cfg.local_url if kind == "local" else self.cfg.remote_url
        if not target:
            label = "Red Local" if kind == "local" else "Tailscale Remoto"
            QMessageBox.information(
                self,
                f"Sin URL de {label}",
                f"Ingresa una dirección válida en el campo de {label} para abrirla.",
            )
            return
        self._launch_browser(target)

    def _launch_browser(self, url: str) -> None:
        webbrowser.open(url)
        self.footer_status.setText(f"Abriendo en navegador: {url}")

    def _run_installer_bat(self, bat_name: str) -> None:
        bat_path = self.store.base_dir / bat_name
        if not bat_path.is_file():
            QMessageBox.warning(
                self,
                "Archivo no encontrado",
                f"No se encontró {bat_name} en:\n{self.store.base_dir}",
            )
            return
        try:
            subprocess.Popen(
                ["cmd.exe", "/c", "start", "", str(bat_path)],
                cwd=str(self.store.base_dir),
            )
            self.footer_status.setText(f"Ejecutado {bat_name}.")
        except OSError as exc:
            QMessageBox.critical(self, "Error", f"No se pudo abrir {bat_name}:\n{exc}")

    def _retire_worker(self, worker: CameraProbeWorker) -> None:
        try:
            worker.result_ready.disconnect()
        except Exception:
            pass
        worker.request_stop()
        if worker is self._current_probe:
            self._current_probe = None

    def _cleanup_worker(self, worker: CameraProbeWorker) -> None:
        if worker in self._active_workers:
            self._active_workers.remove(worker)
        worker.deleteLater()

    def _apply_app_icon(self) -> None:
        try:
            self._ico_path = write_unique_icon(self.store.data_dir / "icons")
            icon = QIcon(str(self._ico_path))
            self.setWindowIcon(icon)
            QApplication.instance().setWindowIcon(icon)
            QTimer.singleShot(0, lambda: apply_win32_window_icon(int(self.winId()), self._ico_path))
        except Exception:
            pass

    def _restore_geometry(self) -> None:
        if self.cfg.window_geometry:
            try:
                raw = bytes.fromhex(self.cfg.window_geometry)
                self.restoreGeometry(QByteArray(raw))
            except ValueError:
                pass

    def closeEvent(self, event) -> None:  # noqa: N802
        self._save_fields()
        self.cfg.window_geometry = bytes(self.saveGeometry()).hex()
        self.store.save(self.cfg)
        for worker in list(self._active_workers):
            self._retire_worker(worker)
        super().closeEvent(event)


def main() -> int:
    set_windows_app_user_model_id("Crashing.Cam.Launcher")
    app = QApplication(sys.argv)
    app.setStyleSheet(APP_STYLESHEET)
    win = MainWindow()
    win.show()
    return app.exec()


if __name__ == "__main__":
    raise SystemExit(main())
