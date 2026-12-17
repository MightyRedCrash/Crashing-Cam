@echo off
title Crashing-Cam - Restaurar Apps del Samsung A03
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0installer\restore_apps.ps1"
echo.
pause
