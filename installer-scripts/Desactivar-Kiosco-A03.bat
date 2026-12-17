@echo off
title Crashing-Cam - Desactivar Modo Kiosco
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0installer\exit_kiosk.ps1"
echo.
pause
