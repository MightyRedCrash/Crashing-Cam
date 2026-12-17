"""Dynamic multi-resolution .ico generator and Windows 11 taskbar HICON synchronization."""

from __future__ import annotations

import ctypes
import struct
import sys
import time
from pathlib import Path
from typing import Iterable, List

from PySide6.QtCore import QBuffer, QIODevice, QPointF, Qt
from PySide6.QtGui import QColor, QGuiApplication, QIcon, QImage, QPainter, QPen


ICON_SIZES = (16, 24, 32, 48, 64, 256)


def render_camera_icon_image(size: int) -> QImage:
    """Render the Crashing-Cam lens icon at the given square pixel size."""
    img = QImage(size, size, QImage.Format.Format_ARGB32)
    img.fill(Qt.GlobalColor.transparent)

    painter = QPainter(img)
    painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)

    s = float(size)
    margin = s * 0.06
    body_size = s - (2.0 * margin)

    # Outer dark rounded housing
    painter.setPen(QPen(QColor("#30363D"), max(1.0, s * 0.035)))
    painter.setBrush(QColor("#0D1117"))
    painter.drawRoundedRect(margin, margin, body_size, body_size, s * 0.22, s * 0.22)

    # Outer lens bezel
    cx, cy = s * 0.5, s * 0.5
    outer_r = s * 0.30
    painter.setPen(QPen(QColor("#58A6FF"), max(1.2, s * 0.045)))
    painter.setBrush(QColor("#161B22"))
    painter.drawEllipse(QPointF(cx, cy), outer_r, outer_r)

    # Inner iris
    inner_r = s * 0.14
    painter.setPen(Qt.PenStyle.NoPen)
    painter.setBrush(QColor("#58A6FF"))
    painter.drawEllipse(QPointF(cx, cy), inner_r, inner_r)

    # Live recording red dot (#FF1E2D)
    dot_r = max(1.6, s * 0.075)
    painter.setBrush(QColor("#FF1E2D"))
    painter.drawEllipse(QPointF(s * 0.74, s * 0.26), dot_r, dot_r)

    painter.end()
    return img


def build_multi_res_ico_bytes(sizes: Iterable[int] = ICON_SIZES) -> bytes:
    """Build a valid multi-frame PNG-encoded ICO binary containing all requested sizes."""
    png_frames: List[tuple[int, bytes]] = []
    for sz in sizes:
        image = render_camera_icon_image(sz)
        buf = QBuffer()
        buf.open(QIODevice.OpenModeFlag.WriteOnly)
        image.save(buf, "PNG")
        png_frames.append((sz, bytes(buf.data())))
        buf.close()

    header = struct.pack("<HHH", 0, 1, len(png_frames))
    directory = bytearray()
    offset = 6 + (16 * len(png_frames))

    for sz, data in png_frames:
        dim = 0 if sz >= 256 else sz
        directory.extend(struct.pack("<BBBBHHII", dim, dim, 0, 0, 1, 32, len(data), offset))
        offset += len(data)

    return header + bytes(directory) + b"".join(data for _, data in png_frames)


def write_unique_icon(icon_dir: Path) -> Path:
    """Write a timestamped .ico file and remove stale icon files to bypass Explorer cache."""
    icon_dir.mkdir(parents=True, exist_ok=True)
    for old in icon_dir.glob("crashing_cam_*.ico"):
        try:
            old.unlink()
        except OSError:
            pass

    target = icon_dir / f"crashing_cam_{int(time.time() * 1000)}.ico"
    target.write_bytes(build_multi_res_ico_bytes())
    return target


def set_windows_app_user_model_id(app_id: str = "Crashing.Cam.Launcher") -> None:
    """Assign an explicit AppUserModelID so Windows groups and pins the taskbar icon properly."""
    if sys.platform != "win32":
        return
    try:
        ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID(app_id)
    except Exception:
        pass


def apply_win32_window_icon(hwnd: int, ico_path: Path) -> None:
    """Load HICON handles from ico_path and apply them to the Win32 window and class."""
    if sys.platform != "win32" or not hwnd or not ico_path.is_file():
        return
    try:
        user32 = ctypes.windll.user32
        image_icon = 1
        lr_loadfromfile = 0x0010
        wm_seticon = 0x0080

        user32.LoadImageW.restype = ctypes.c_void_p
        user32.LoadImageW.argtypes = [
            ctypes.c_void_p,
            ctypes.c_wchar_p,
            ctypes.c_uint,
            ctypes.c_int,
            ctypes.c_int,
            ctypes.c_uint,
        ]
        user32.SendMessageW.restype = ctypes.c_ssize_t
        user32.SendMessageW.argtypes = [
            ctypes.c_void_p,
            ctypes.c_uint,
            ctypes.c_ssize_t,
            ctypes.c_void_p,
        ]

        set_class_long_ptr = getattr(user32, "SetClassLongPtrW", None)
        if set_class_long_ptr is not None:
            set_class_long_ptr.restype = ctypes.c_ssize_t
            set_class_long_ptr.argtypes = [ctypes.c_void_p, ctypes.c_int, ctypes.c_ssize_t]

        small_icon = user32.LoadImageW(None, str(ico_path), image_icon, 16, 16, lr_loadfromfile)
        big_icon = user32.LoadImageW(None, str(ico_path), image_icon, 48, 48, lr_loadfromfile)

        if small_icon:
            user32.SendMessageW(ctypes.c_void_p(hwnd), wm_seticon, 0, ctypes.c_void_p(small_icon))
            if set_class_long_ptr is not None:
                set_class_long_ptr(ctypes.c_void_p(hwnd), -34, ctypes.c_ssize_t(small_icon))
        if big_icon:
            user32.SendMessageW(ctypes.c_void_p(hwnd), wm_seticon, 1, ctypes.c_void_p(big_icon))
            if set_class_long_ptr is not None:
                set_class_long_ptr(ctypes.c_void_p(hwnd), -14, ctypes.c_ssize_t(big_icon))
    except Exception:
        pass


def export_static_ico(dest_path: Path) -> None:
    """Export a static .ico asset for PyInstaller bundling."""
    app = QGuiApplication.instance() or QGuiApplication([])
    _ = app
    dest_path.parent.mkdir(parents=True, exist_ok=True)
    dest_path.write_bytes(build_multi_res_ico_bytes())


if __name__ == "__main__":
    if len(sys.argv) >= 3 and sys.argv[1] == "--export-ico":
        export_static_ico(Path(sys.argv[2]))
