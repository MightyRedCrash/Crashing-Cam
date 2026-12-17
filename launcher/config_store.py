"""Configuration persistence and URL helpers for the Crashing-Cam Windows launcher."""

from __future__ import annotations

import json
import re
import sys
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Tuple


def get_app_base_dir() -> Path:
    """Return the directory containing the frozen executable or the project root."""
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent


def normalize_url(raw: str, default_port: int = 8080) -> str:
    """Normalize a raw IP/hostname or URL into a clean http(s)://host:port string."""
    text = (raw or "").strip()
    if not text:
        return ""

    if not re.match(r"^[a-zA-Z][a-zA-Z0-9+.-]*://", text):
        text = f"http://{text}"

    match = re.match(r"^(https?://)([^/]+)(/.*)?$", text, flags=re.IGNORECASE)
    if not match:
        return text.rstrip("/")

    scheme, host_port, path = match.group(1).lower(), match.group(2), match.group(3) or ""
    if ":" not in host_port and not host_port.startswith("["):
        host_port = f"{host_port}:{default_port}"

    clean_path = path.rstrip("/")
    return f"{scheme}{host_port}{clean_path}"


def parse_url_shortcut(shortcut_path: Path) -> str:
    """Extract the target URL from a Windows .url InternetShortcut file."""
    if not shortcut_path.is_file():
        return ""
    try:
        content = shortcut_path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return ""

    for line in content.splitlines():
        stripped = line.strip()
        if stripped.upper().startswith("URL="):
            return normalize_url(stripped[4:])
    return ""


@dataclass
class LauncherConfig:
    """Persisted launcher state."""

    camera_name: str = "Samsung A03 - Principal"
    local_url: str = ""
    remote_url: str = ""
    window_geometry: str = ""
    last_tab: int = 0


class ConfigStore:
    """JSON configuration store under data/launcher_config.json."""

    def __init__(self, base_dir: Path | None = None) -> None:
        self.base_dir = base_dir or get_app_base_dir()
        self.data_dir = self.base_dir / "data"
        self.config_path = self.data_dir / "launcher_config.json"

    def load(self) -> LauncherConfig:
        """Load configuration from disk, returning defaults if missing or invalid."""
        if not self.config_path.is_file():
            return LauncherConfig()
        try:
            raw = json.loads(self.config_path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return LauncherConfig()

        return LauncherConfig(
            camera_name=str(raw.get("camera_name") or "Samsung A03 - Principal"),
            local_url=normalize_url(str(raw.get("local_url") or "")),
            remote_url=normalize_url(str(raw.get("remote_url") or "")),
            window_geometry=str(raw.get("window_geometry") or ""),
            last_tab=int(raw.get("last_tab") or 0),
        )

    def save(self, cfg: LauncherConfig) -> None:
        """Persist configuration safely to disk."""
        self.data_dir.mkdir(parents=True, exist_ok=True)
        payload = asdict(cfg)
        payload["local_url"] = normalize_url(cfg.local_url)
        payload["remote_url"] = normalize_url(cfg.remote_url)
        self.config_path.write_text(
            json.dumps(payload, indent=2, ensure_ascii=False),
            encoding="utf-8",
        )

    def import_installer_shortcuts(self, cfg: LauncherConfig) -> Tuple[LauncherConfig, bool]:
        """Populate empty or updated URLs from .url shortcuts in the installer directory."""
        local_shortcut = self.base_dir / "Abrir-Crashing-Cam-Local.url"
        remote_shortcut = self.base_dir / "Abrir-Crashing-Cam-Remoto.url"
        changed = False

        found_local = parse_url_shortcut(local_shortcut)
        if found_local and found_local != cfg.local_url:
            cfg.local_url = found_local
            changed = True

        found_remote = parse_url_shortcut(remote_shortcut)
        if found_remote and found_remote != cfg.remote_url:
            cfg.remote_url = found_remote
            changed = True

        return cfg, changed
