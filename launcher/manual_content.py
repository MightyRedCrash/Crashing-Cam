"""Embedded Spanish operating manual and architecture guide for Crashing-Cam."""

APP_VERSION = "1.0.0"
APP_DATE = "2026-12-17"

MANUAL_HTML = f"""
<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<style>
  body {{
    font-family: 'Segoe UI', Arial, sans-serif;
    background-color: #0b0f14;
    color: #e6edf3;
    line-height: 1.55;
    padding: 8px 12px;
  }}
  h1 {{ color: #58a6ff; font-size: 19px; margin-bottom: 6px; }}
  h2 {{ color: #79c0ff; font-size: 15px; margin-top: 18px; margin-bottom: 6px; border-bottom: 1px solid #283241; padding-bottom: 4px; }}
  p, li {{ font-size: 13px; color: #c9d1d9; }}
  ul, ol {{ padding-left: 20px; }}
  li {{ margin-bottom: 5px; }}
  .box {{
    background-color: #131922;
    border: 1px solid #283241;
    border-radius: 6px;
    padding: 10px 12px;
    margin: 10px 0;
  }}
  .warn {{
    background-color: #2b181b;
    border: 1px solid #ff1e2d;
    border-radius: 6px;
    padding: 10px 12px;
    margin: 10px 0;
    color: #ffd7da;
  }}
  code {{
    background-color: #1a222d;
    color: #7ee787;
    padding: 1px 5px;
    border-radius: 4px;
    font-family: Consolas, monospace;
  }}
</style>
</head>
<body>
  <h1>Crashing-Cam — Cómo funciona y Guía de Uso</h1>
  <div class="box">
    <strong>Versión:</strong> {APP_VERSION} &nbsp;|&nbsp;
    <strong>Última actualización:</strong> {APP_DATE}<br>
    Convierte un <strong>Samsung Galaxy A03</strong> en una cámara de seguridad 24/7 con acceso web directo en tu casa (Wi-Fi) y desde cualquier lugar del mundo (Tailscale), sin depender de servidores externos de terceros.
  </div>

  <h2>1. ¿Cómo funciona el sistema?</h2>
  <ul>
    <li><strong>En el Samsung A03 (la cámara):</strong> Corre la app nativa <code>Crashing-Cam.apk</code> en segundo plano con <em>WakeLock</em> y <em>WifiLock</em> para seguir transmitiendo aunque apague su pantalla. Incluye un servidor web embebido en el puerto <code>8080</code>.</li>
    <li><strong>Control total (Modo Kiosco):</strong> Si lo instalaste sin cuentas Google/Samsung, el teléfono queda bloqueado exclusivamente como cámara dedicada, deshabilitando apps de relleno (redes sociales, streaming, etc.) para dejar solo Wi-Fi, cámara y Tailscale.</li>
    <li><strong>Desde esta PC o cualquier celular/tablet:</strong> No necesitás instalar visores especiales. Este aplicativo verifica si la cámara responde y te abre el navegador directo en la dirección correspondiente.</li>
    <li><strong>Clave en caché:</strong> La primera vez que abrís la cámara desde un equipo ingresás tu clave privada. Queda guardada en el navegador para que las próximas veces entre directo al video en vivo.</li>
  </ul>

  <h2>2. Preparar el Samsung A03 (antes de instalar)</h2>
  <ol>
    <li><strong>Recomendado:</strong> Restaura el A03 de fábrica, conéctalo al Wi-Fi de tu casa y <strong>no inicies sesión</strong> en cuentas Google ni Samsung (requisito de Android para activar el bloqueo Kiosco total).</li>
    <li><strong>Proteger batería 24/7:</strong> En <em>Ajustes → Cuidado batería y dispositivo → Batería → Más ajustes</em>, activa <strong>Proteger batería</strong> (limita la carga al 85% para que no se dañe estando siempre enchufado).</li>
    <li><strong>Depuración USB:</strong> En <em>Ajustes → Acerca del teléfono → Información de software</em>, toca 7 veces <em>Número de compilación</em>. Luego entra a <em>Opciones de desarrollador</em> y activa <strong>Depuración por USB</strong>.</li>
  </ol>

  <h2>3. Instalación Plug &amp; Play</h2>
  <ol>
    <li>Conecta el Samsung A03 a la PC por cable USB.</li>
    <li>Haz clic en <strong>Instalar en Samsung A03 (USB)</strong> (o ejecuta <code>Instalar-Crashing-Cam.bat</code>).</li>
    <li>Define tu clave de acceso, elige si querés activar <strong>Tailscale</strong> (monitoreo fuera de casa) y confirma el cartel <em>Permitir depuración USB</em> en la pantalla del teléfono.</li>
    <li>Si activaste Tailscale, inicia sesión una única vez en la pantalla del A03 y activa el interruptor VPN.</li>
    <li>Al finalizar, el instalador guarda los accesos <code>Abrir-Crashing-Cam-Local.url</code> y <code>Abrir-Crashing-Cam-Remoto.url</code>, que este aplicativo detecta automáticamente.</li>
  </ol>

  <h2>4. Controles del visor en tiempo real</h2>
  <ul>
    <li><strong>Cámara Trasera / Frontal:</strong> Cambia en caliente entre ambas cámaras del teléfono.</li>
    <li><strong>Modo Filtro Noche:</strong> <em>Normal</em>, <em>Noche</em> (sube exposición, curva gamma y reduce ruido de color) o <em>Verde</em> (visión nocturna monocromática).</li>
    <li><strong>Linterna:</strong> Enciende o apaga el flash LED de la cámara trasera.</li>
    <li><strong>Batería y corte de luz:</strong> Muestra porcentaje de batería, temperatura (°C) y si está <strong>Enchufado</strong> o <strong>DESCONECTADO</strong> (con alerta roja y sonido opcional si se corta la energía).</li>
    <li><strong>Pantalla del A03:</strong> Mantenela en <em>Apagada</em> para evitar calentamiento continuo.</li>
  </ul>

  <h2>5. Volver a usar el teléfono normalmente</h2>
  <div class="warn">
    Para salir del Modo Kiosco en el propio teléfono: toca <strong>5 veces rápidas</strong> el texto de versión abajo de todo en la pantalla del A03 e ingresa tu clave. También podés conectar el USB y usar los botones <strong>Desactivar Kiosco</strong> y <strong>Restaurar Apps</strong> en la pestaña principal.
  </div>
</body>
</html>
"""
