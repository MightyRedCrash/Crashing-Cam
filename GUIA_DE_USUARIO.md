# Guía de Usuario — Crashing-Cam

**Versión:** `1.0.0`  
**Última actualización:** `2026-12-17`  
**Dispositivo objetivo:** Samsung Galaxy A03 (Android 8–13) + Visor Web universal (PC, Android, iPhone, Tablet)

---

## 1. ¿Qué incluye el paquete?

Dentro de la carpeta del instalador (`Crashing-Cam-Installer`) encontrarás todo lo necesario en formato **Plug & Play**:

- `Crashing-Cam.exe`: Aplicativo de escritorio para Windows con las instrucciones integradas (`F1`), detector de conexión en vivo y apertura directa de la cámara (Red Local o Tailscale) en tu navegador.
- `Instalar-Crashing-Cam.bat`: Asistente automático en español para preparar, optimizar e instalar el Samsung Galaxy A03 por USB.
- `Desactivar-Kiosco-A03.bat`: Desbloquea el Modo Kiosco cuando quieras volver a usar el teléfono normalmente.
- `Restaurar-Apps-A03.bat`: Re-habilita las aplicaciones desactivadas durante la optimización.
- `apk/Crashing-Cam.apk`: Aplicación nativa firmada de la cámara.
- `apk/Tailscale.apk`: Cliente oficial de Tailscale (si se incluye en el paquete) para monitoreo seguro desde fuera de casa.
- `tools/platform-tools/`: Herramientas `adb.exe` portables (no necesitás instalar nada en Windows).

---

## 2. Preparación del Samsung Galaxy A03 (antes de conectar el USB)

Para lograr el **Modo Cámara Dedicada (Kiosco real)** sin procesos innecesarios:

1. *(Recomendado)* **Restaurar el teléfono de fábrica** y conectarlo a tu red **Wi-Fi**.
   - **Importante:** Durante el asistente inicial de Samsung, **no inicies sesión en ninguna cuenta de Google ni de Samsung** (Android solo permite activar *Device Owner / Modo Kiosco* si no hay cuentas configuradas).
2. **Proteger la batería para uso 24/7:**
   - Entra a **Ajustes → Cuidado batería y dispositivo → Batería → Más ajustes de batería → Proteger batería** y actívalo (limita la carga al **85%**, evitando que la batería se hinche estando siempre enchufado).
3. **Activar Depuración USB:**
   - Entra a **Ajustes → Acerca del teléfono → Información de software** y toca **7 veces** sobre **Número de compilación**.
   - Vuelve a **Ajustes → Opciones de desarrollador** y activa **Depuración por USB**.

---

## 3. Instalación Plug & Play

1. Conecta el Samsung A03 a tu PC con un cable USB de datos.
2. Haz doble clic en **`Instalar-Crashing-Cam.bat`**.
3. El asistente te pedirá:
   - **Clave privada de la cámara** (mínimo 4 caracteres). Esa clave se guarda cifrada (hash SHA-256 con salt) dentro del teléfono.
   - Si deseas activar **Tailscale** para monitorear desde fuera de casa (4G/5G u otro Wi-Fi).
   - Si deseas activar el **Modo Kiosco + limpieza segura** (deshabilita apps de relleno como Facebook, Netflix, YouTube, etc., dejando solo Wi-Fi, Cámara, Tailscale y Crashing-Cam).
4. Acepta en la pantalla del A03 el cartel **"¿Permitir depuración USB?"** (marca *Permitir siempre desde esta computadora*).
5. Si activaste Tailscale, se abrirá una vez en la pantalla del teléfono para que inicies sesión con tu cuenta (Google/Microsoft/GitHub) y actives el interruptor **Connected**.
6. Al finalizar, el instalador mostrará las direcciones web de acceso y creará accesos directos `.url` en la misma carpeta:
   - **Red Local (en casa):** `http://<IP-LOCAL>:8080`
   - **Remoto (fuera de casa):** `http://<IP-TAILSCALE>:8080`

---

## 4. Cómo monitorear desde PC, celulares o tablets

1. **Desde Windows (PC):** Abrí **`Crashing-Cam.exe`** (detecta automáticamente las URLs creadas por el instalador, verifica si la cámara responde y te abre el navegador con un clic, además de incluir esta guía en la pestaña *Cómo Funciona e Instrucciones* o tecla `F1`).
2. **Desde cualquier celular, tablet o PC manualmente:** Abre Chrome, Edge o Safari en cualquier equipo conectado a tu Wi-Fi (o conectado a tu misma cuenta de **Tailscale** si estás fuera de casa) e ingresa la URL que mostró el instalador (por ejemplo `http://192.168.1.50:8080`).
3. Escribe la **clave de la cámara** que configuraste al instalar.
   - Se guarda automáticamente en el caché/cookies de ese navegador (`localStorage` + cookie de sesión), así que **no tendrás que volver a escribirla** cada vez que entres desde ese dispositivo.

### Funciones del visor web en tiempo real
- **Cambiar cámara:** alterna al instante entre **Trasera** y **Frontal**.
- **Modo Filtro Noche:**
  - *Normal*: imagen estándar.
  - *Noche*: sube compensación de exposición + curva gamma/ganancia en tiempo real y reduce ruido de color en baja luz.
  - *Verde*: visión nocturna monocromática verde de alto contraste.
- **Linterna:** enciende/apaga el flash LED trasero (se desactiva automáticamente si pasas a cámara frontal).
- **Telemetría de energía:** muestra porcentaje de batería, temperatura (°C), señal Wi-Fi y si está **Enchufado** o **DESCONECTADO** (con banner rojo parpadeante y alerta sonora opcional si se corta la luz).
- **Calidad y rotación:** ajusta entre *Ahorro*, *Normal* y *Alta*, captura fotos instantáneas y rota la imagen si colocaste el teléfono de costado.
- **Pantalla del A03:** permite apagar el brillo/mostrar negro total para que el teléfono no caliente 24/7.

---

## 5. Administración local y recuperación del teléfono

- **Pantalla del Samsung A03:** se oscurece a negro a los 20 segundos para ahorrar energía y calor. Toca la pantalla una vez para ver la IP y batería durante 15 segundos.
- **Panel Admin en el teléfono:** toca **5 veces rápidas** el texto de versión abajo de todo en la pantalla del A03 e ingresa la clave para cambiar la contraseña o salir del Modo Kiosco.
- **Desactivar desde la PC:** conecta el A03 por USB y ejecuta **`Desactivar-Kiosco-A03.bat`** (y **`Restaurar-Apps-A03.bat`** si querés volver a habilitar las apps originales).
