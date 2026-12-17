# Crashing-Cam v1.0.0

Convierte un teléfono Android en desuso (optimizado para **Samsung Galaxy A03**) en una cámara de seguridad dedicada 24/7 con acceso web directo desde PC, celulares y tablets.

## Características principales

- **App Android nativa en Kotlin (`android/`)**:
  - Servicio en primer plano (`CameraStreamService`) con `PARTIAL_WAKE_LOCK` y `WifiLock` para transmitir 24/7 con pantalla apagada.
  - Alternancia en caliente entre **cámara trasera y frontal** (`CameraX`).
  - **Modo Filtro Noche** en tiempo real por LUT YUV (`OFF`, `ENHANCED`, `GREEN_VISION`) + compensación de exposición + linterna LED trasera.
  - **Telemetría de energía**: porcentaje de batería, estado **Enchufado / Desconectado**, temperatura (°C), señal Wi-Fi e IP local/Tailscale.
  - **Modo Kiosco (Device Owner)** opcional con auto-oscurecimiento de pantalla para evitar calentamiento.
  - **Autenticación con clave guardada en caché**: hash SHA-256 con salt en el teléfono y token persistente en navegador.
- **Visor Web Responsive embebido (`android/app/src/main/assets/web/index.html`)**:
  - Funciona sin dependencias externas en el puerto `8080` tanto en red local (Wi-Fi) como fuera de casa vía **Tailscale**.
- **Launcher de escritorio Windows (`launcher/`)**:
  - Aplicativo PySide6 portátil (`Crashing-Cam.exe`) con guía de uso integrada (`F1`), verificador asíncrono de conectividad y apertura directa del visor web.
- **Scripts de instalación Plug & Play (`installer-scripts/`)**:
  - Asistente automático en PowerShell para instalación por USB con ADB, provisionamiento de clave privada, configuración de Tailscale, debloat seguro y reversión de Modo Kiosco.

## Estructura del proyecto

- `android/` — Código fuente Android (Kotlin + Gradle) y tests unitarios JVM.
- `launcher/` — Código fuente del launcher Windows en PySide6 y tests unitarios/headless.
- `installer-scripts/` — Scripts `.bat` y `.ps1` para aprovisionamiento por ADB.
- `GUIA_DE_USUARIO.md` — Manual completo en español.

## Pruebas y compilación

```powershell
# Tests unitarios y APK release (Android)
gradle -p android testDebugUnitTest assembleRelease

# Tests unitarios y UI headless (Launcher Windows)
python -m unittest discover -s launcher/tests -p "test_*.py" -v
```
