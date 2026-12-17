$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot
$AdbPath = Join-Path $RootDir "tools\platform-tools\adb.exe"

Write-Host "Restaurando aplicaciones deshabilitadas en el Samsung A03..." -ForegroundColor Cyan
& $AdbPath wait-for-device

$packages = @(
    "com.facebook.katana",
    "com.facebook.system",
    "com.facebook.appmanager",
    "com.facebook.services",
    "com.netflix.mediaclient",
    "com.netflix.partner.activation",
    "com.microsoft.skydrive",
    "com.microsoft.office.officehubrow",
    "com.samsung.android.app.spage",
    "com.samsung.android.game.gamehome",
    "com.samsung.android.game.gametools",
    "com.samsung.android.app.tips",
    "com.samsung.android.bixby.agent",
    "com.samsung.android.app.routines",
    "com.samsung.android.aremoji",
    "com.samsung.android.arzone",
    "com.samsung.android.kidsinstaller",
    "com.sec.android.app.samsungapps",
    "com.samsung.android.scloud",
    "com.google.android.youtube",
    "com.google.android.apps.youtube.music",
    "com.google.android.videos",
    "com.google.android.apps.tachyon",
    "com.google.android.apps.docs",
    "com.google.android.apps.maps",
    "com.google.android.gm",
    "com.android.chrome"
)

foreach ($pkg in $packages) {
    & $AdbPath shell pm enable $pkg 2>$null | Out-Null
}

Write-Host "Aplicaciones restauradas correctamente." -ForegroundColor Green
