"""Non-blocking background probe worker for checking camera LAN and Tailscale endpoints."""

from __future__ import annotations

import json
import urllib.error
import urllib.request
from typing import Dict

from PySide6.QtCore import QThread, Signal

from config_store import normalize_url


def probe_camera_endpoint(base_url: str, timeout_sec: float = 1.8) -> Dict[str, object]:
    """Query /api/session on a Crashing-Cam URL and return reachability metadata."""
    normalized = normalize_url(base_url)
    if not normalized:
        return {"online": False, "version": "", "detail": "Sin URL configurada"}

    target = f"{normalized}/api/session"
    req = urllib.request.Request(target, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=timeout_sec) as resp:
            body = resp.read(4096).decode("utf-8", errors="ignore")
            data = json.loads(body) if body else {}
            version = str(data.get("version") or "")
            return {
                "online": resp.status == 200,
                "version": version,
                "detail": f"En linea (v{version})" if version else "En linea",
            }
    except urllib.error.HTTPError as exc:
        return {"online": False, "version": "", "detail": f"HTTP {exc.code}"}
    except Exception as exc:
        return {"online": False, "version": "", "detail": str(exc) or "Sin respuesta"}


class CameraProbeWorker(QThread):
    """Background thread probing local and remote camera endpoints without blocking the GUI."""

    result_ready = Signal(dict)

    def __init__(self, local_url: str, remote_url: str, parent=None) -> None:
        super().__init__(parent)
        self._local_url = local_url
        self._remote_url = remote_url
        self._stop_flag = False

    def request_stop(self) -> None:
        """Signal the worker to abort remaining probes quickly."""
        self._stop_flag = True

    def run(self) -> None:
        results: Dict[str, Dict[str, object]] = {}
        for key, url in (("local", self._local_url), ("remote", self._remote_url)):
            if self._stop_flag:
                return
            results[key] = probe_camera_endpoint(url)

        if not self._stop_flag:
            self.result_ready.emit(results)
