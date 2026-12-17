@echo off
title Crashing-Cam - Instalador Plug and Play (Samsung A03)
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0installer\install_a03.ps1"
echo.
pause
