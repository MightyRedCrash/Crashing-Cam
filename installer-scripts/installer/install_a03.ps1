<#
.SYNOPSIS
    Instalador Plug & Play de Crashing-Cam para Samsung Galaxy A03.
#>
$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
$AdbPath = Join-Path $RootDir "tools\platform-tools\adb.exe"
$CamApk = Join-Path $RootDir "apk\Crashing-Cam.apk"
$TailscaleApk = Join-Path $RootDir "apk\Tailscale.apk"

function Write-Step($msg) {
    Write-Host "`n==> $msg" -ForegroundColor Cyan
}

function Read-PlainFromSecureString([Security.SecureString]$sec) {
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
    try {
        return [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
    }
}

function Invoke-Adb {
    param([string[]]$AdbArgs)
    $out = & $AdbPath @AdbArgs 2>&1
    return ,@($LASTEXITCODE, ($out -join "`n"))
}

Clear-Host
Write-Host "============================================================" -ForegroundColor White
Write-Host "   CRASHING-CAM v1.0.0 - Instalador Plug & Play (Samsung A03)" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor White
Write-Host ""

if (-not (Test-Path $AdbPath)) {
    throw "No se encontro adb.exe en $AdbPath"
}
if (-not (Test-Path $CamApk)) {
    throw "No se encontro Crashing-Cam.apk en $CamApk"
}

# 1. Configuracion interactiva
Write-Step "Paso 1: Definir clave privada de la camara"
Write-Host "Esta clave te la pedira una unica vez cada celular o PC desde el navegador." -ForegroundColor Gray

$camKey = ""
while ($true) {
    $s1 = Read-Host "Ingresa la clave para ver la camara (minimo 4 caracteres)" -AsSecureString
    $k1 = (Read-PlainFromSecureString $s1).Trim()
    if ($k1.Length -lt 4) {
        Write-Host "La clave debe tener al menos 4 caracteres." -ForegroundColor Yellow
        continue
    }
    $s2 = Read-Host "Repeti la clave para confirmar" -AsSecureString
    $k2 = (Read-PlainFromSecureString $s2).Trim()
    if ($k1 -ne $k2) {
        Write-Host "Las claves no coinciden. Intenta de nuevo." -ForegroundColor Yellow
        continue
    }
    $camKey = $k1
    break
}

$useTailscale = $true
if (Test-Path $TailscaleApk) {
    $ansTs = Read-Host "`nActivar acceso remoto fuera de casa con Tailscale? (S/N, Enter = S)"
    if ($ansTs.Trim().ToUpper() -eq "N") { $useTailscale = $false }
} else {
    Write-Host "`n[Aviso] No se incluyo Tailscale.apk en la carpeta apk\. Se instalara solo modo red local." -ForegroundColor Yellow
    $useTailscale = $false
}

$useKiosk = $true
Write-Host "`nModo Camara Dedicada (Kiosco + limpieza):" -ForegroundColor White
Write-Host "  S = Telefono 100% dedicado (deshabilita Chrome, YouTube, Facebook, etc.)" -ForegroundColor Gray
Write-Host "  N = Conservar tus apps y cuentas actuales (solo instala la camara)" -ForegroundColor Gray
$ansKiosk = Read-Host "Activar Modo Camara Dedicada? (S/N, Enter = S)"
if ($ansKiosk.Trim().ToUpper() -eq "N") { $useKiosk = $false }

# 2. Esperar conexion USB ADB
Write-Step "Paso 2: Conectar Samsung Galaxy A03 por cable USB"
Write-Host "En el A03: Ajustes -> Acerca del telefono -> Informacion de software -> toca 7 veces 'Numero de compilacion'." -ForegroundColor Gray
Write-Host "Luego en Opciones de desarrollador activa 'Depuracion por USB' y acepta el cartel 'Permitir depuracion USB'." -ForegroundColor Gray

& $AdbPath start-server | Out-Null
while ($true) {
    $res = Invoke-Adb @("devices")
    $lines = $res[1] -split "`r?`n" | Where-Object { $_ -match "\S" -and $_ -notmatch "^List of devices" }
    $ready = $lines | Where-Object { $_ -match "\tdevice$" }
    $unauth = $lines | Where-Object { $_ -match "\tunauthorized$" }
    if ($ready) {
        Write-Host "Telefono detectado correctamente." -ForegroundColor Green
        break
    } elseif ($unauth) {
        Write-Host "Telefono conectado, esperando que aceptes el cartel 'Permitir depuracion USB' en la pantalla del A03..." -ForegroundColor Yellow
    } else {
        Write-Host "Esperando conexion USB del Samsung A03..." -ForegroundColor Gray
    }
    Start-Sleep -Seconds 2
}

# 3. Instalar Crashing-Cam
Write-Step "Paso 3: Instalando Crashing-Cam.apk en el telefono"
$inst = Invoke-Adb @("install", "-r", "-g", $CamApk)
if ($inst[0] -ne 0) {
    throw "Fallo la instalacion de Crashing-Cam.apk:`n$($inst[1])"
}
Write-Host "Crashing-Cam instalado y permisos otorgados." -ForegroundColor Green

# 4. Instalar Tailscale si corresponde
if ($useTailscale -and (Test-Path $TailscaleApk)) {
    Write-Step "Paso 4: Instalando Tailscale para monitoreo fuera de casa"
    $tsInst = Invoke-Adb @("install", "-r", "-g", $TailscaleApk)
    if ($tsInst[0] -eq 0) {
        Invoke-Adb @("shell", "dumpsys", "deviceidle", "whitelist", "+com.tailscale.ipn") | Out-Null
        Write-Host "Tailscale instalado." -ForegroundColor Green
    } else {
        Write-Host "No se pudo instalar Tailscale automaticamente: $($tsInst[1])" -ForegroundColor Yellow
    }
}

# 5. Optimizaciones 24/7 y Wi-Fi estable
Write-Step "Paso 5: Configurando estabilidad 24/7 (Wi-Fi y energia)"
Invoke-Adb @("shell", "dumpsys", "deviceidle", "whitelist", "+com.crashing.cam") | Out-Null
Invoke-Adb @("shell", "settings", "put", "global", "wifi_sleep_policy", "2") | Out-Null
Invoke-Adb @("shell", "settings", "put", "global", "stay_on_while_plugged_in", "3") | Out-Null
Write-Host "Exclusiones de bateria y politica Wi-Fi permanente aplicadas." -ForegroundColor Green

# 6. Kiosco y limpieza segura
if ($useKiosk) {
    Write-Step "Paso 6: Limpieza de apps innecesarias (debloat seguro) y Modo Kiosco"
    $bloatPackages = @(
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
    $disabledCount = 0
    foreach ($pkg in $bloatPackages) {
        $r = Invoke-Adb @("shell", "pm", "disable-user", "--user", "0", $pkg)
        if ($r[0] -eq 0 -and $r[1] -match "disabled") {
            $disabledCount++
        }
    }
    Write-Host "Apps innecesarias deshabilitadas: $disabledCount (Wi-Fi, Camara, Ajustes y Tailscale intactos)." -ForegroundColor Green

    $dpm = Invoke-Adb @("shell", "dpm", "set-device-owner", "com.crashing.cam/.admin.CrashingDeviceAdminReceiver")
    if ($dpm[0] -eq 0 -and $dpm[1] -match "Success") {
        Write-Host "Modo Kiosco (Device Owner) activado correctamente." -ForegroundColor Green
    } else {
        Write-Host "[Aviso] No se pudo activar Device Owner porque el telefono aun tiene una cuenta Google/Samsung activa." -ForegroundColor Yellow
        Write-Host "La camara funcionara igual en primer plano, pero para bloqueo Kiosco total quita las cuentas en Ajustes -> Cuentas y volve a correr este instalador." -ForegroundColor Yellow
    }
}

# 7. Provisionar clave de acceso (comillas simples POSIX para soportar simbolos y espacios en /system/bin/sh)
Write-Step "Paso 7: Configurando clave de acceso en la camara"
$safeKey = "'" + $camKey.Replace("'", "'\''") + "'"
$prov = Invoke-Adb @("shell", "am", "broadcast", "-n", "com.crashing.cam/.receiver.ProvisionReceiver", "-a", "com.crashing.cam.ACTION_SET_KEY", "--es", "key", $safeKey)
if ($prov[0] -ne 0) {
    Write-Host "Aviso al provisionar clave por broadcast: $($prov[1])" -ForegroundColor Yellow
} else {
    Write-Host "Clave privada configurada correctamente." -ForegroundColor Green
}

# 8. Si Tailscale fue instalado, ofrecer inicio de sesion rapido antes de lanzar camara
if ($useTailscale -and (Test-Path $TailscaleApk)) {
    Write-Step "Paso 8: Iniciar sesion en Tailscale (1 sola vez)"
    Invoke-Adb @("shell", "monkey", "-p", "com.tailscale.ipn", "-c", "android.intent.category.LAUNCHER", "1") | Out-Null
    Write-Host "Se abrio Tailscale en el Samsung A03. Inicia sesion con tu cuenta y conecta el interruptor VPN." -ForegroundColor Yellow
    Read-Host "Cuando Tailscale diga 'Connected' en el A03, presiona ENTER aqui para continuar"
}

# 9. Iniciar Crashing-Cam y detectar IPs
Write-Step "Paso 9: Iniciando Crashing-Cam y obteniendo direcciones de acceso"
Invoke-Adb @("shell", "am", "start", "-n", "com.crashing.cam/.ui.MainActivity") | Out-Null
Start-Sleep -Seconds 3

$ipOut = (Invoke-Adb @("shell", "ip", "-4", "-o", "addr", "show"))[1]
$localIp = $null
$tailscaleIp = $null

foreach ($line in ($ipOut -split "`r?`n")) {
    if ($line -match "inet\s+(\d+\.\d+\.\d+\.\d+)/") {
        $ip = $Matches[1]
        if ($ip -eq "127.0.0.1" -or $ip.StartsWith("169.254.")) { continue }
        $parts = $ip.Split('.')
        $first = [int]$parts[0]
        $second = [int]$parts[1]
        if ($first -eq 100 -and $second -ge 64 -and $second -le 127) {
            $tailscaleIp = $ip
        } elseif ($null -eq $localIp) {
            $localIp = $ip
        }
    }
}

Write-Host ""
Write-Host "============================================================" -ForegroundColor Green
Write-Host "   INSTALACION COMPLETADA" -ForegroundColor Green
Write-Host "============================================================" -ForegroundColor Green

if ($localIp) {
    $localUrl = "http://${localIp}:8080"
    Write-Host "  Red Local (Wi-Fi casa) : $localUrl" -ForegroundColor Cyan
    Set-Content -Path (Join-Path $RootDir "Abrir-Crashing-Cam-Local.url") -Value "[InternetShortcut]`r`nURL=$localUrl" -Encoding ASCII
} else {
    Write-Host "  Red Local (Wi-Fi casa) : Conecta el A03 al Wi-Fi y mira la IP en su pantalla." -ForegroundColor Yellow
}

if ($tailscaleIp) {
    $tsUrl = "http://${tailscaleIp}:8080"
    Write-Host "  Remoto (Tailscale)     : $tsUrl" -ForegroundColor Cyan
    Set-Content -Path (Join-Path $RootDir "Abrir-Crashing-Cam-Remoto.url") -Value "[InternetShortcut]`r`nURL=$tsUrl" -Encoding ASCII
} elseif ($useTailscale) {
    Write-Host "  Remoto (Tailscale)     : Todavia sin IP 100.x.x.x (revisa si Tailscale quedo conectado)." -ForegroundColor Yellow
}

Write-Host ""
Write-Host "Consejo Samsung A03: en Ajustes -> Cuidado bateria y dispositivo -> Bateria -> Mas ajustes -> activa 'Proteger bateria' (85%) para uso 24/7." -ForegroundColor Gray
