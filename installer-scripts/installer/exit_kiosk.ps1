$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot
$AdbPath = Join-Path $RootDir "tools\platform-tools\adb.exe"

Write-Host "Enviando orden de salida del Modo Kiosco al Samsung A03..." -ForegroundColor Cyan
& $AdbPath wait-for-device

$rem = Read-Host "Queres tambien quitar el permiso de Device Owner para poder desinstalar Crashing-Cam normalmente? (S/N)"
$clearFlag = if ($rem.Trim().ToUpper() -eq "S") { "true" } else { "false" }

& $AdbPath shell am broadcast -n com.crashing.cam/.receiver.ProvisionReceiver -a com.crashing.cam.ACTION_EXIT_KIOSK --ez clearOwner $clearFlag
Write-Host "Listo. Modo Kiosco desactivado en el Samsung A03." -ForegroundColor Green
