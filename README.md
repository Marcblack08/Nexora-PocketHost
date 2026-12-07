# Nexora PocketHost

**0.7.0-beta.1:** local SQLite, JSON restore and experimental manual HTTPS (no automatic router mapping). See [beta setup and limitations](docs/manual-https-beta.md).

> **Security 0.7.0 review branch:** default loopback preview; optional 30-minute trusted Wi-Fi LAN sessions using an assigned TCP port. Public publication and all router mapping protocols are suspended. The historical 0.5.0/0.6.0 description below is not the current runtime behavior. See [phase 1](docs/security-phase-1.md) and [phase 2](docs/security-phase-2.md).

**Android 0.5.0** — convierte el propio teléfono Android en un servidor web para sitios estáticos importados mediante ZIP. No utiliza Vercel, Cloudflare, CDN, proxy, túnel ni alojamiento de terceros.

## Funciones

- Importar ZIP con `index.html` en la raíz y asignar un nombre de proyecto.
- Extraer los archivos en el almacenamiento privado de la aplicación.
- Protección contra Zip Slip y acceso fuera de la carpeta del sitio.
- Límites de importación: ZIP 100 MB, contenido extraído 250 MB y 5.000 entradas.
- Servidor HTTP en el teléfono, puerto por proyecto entre 8081 y 8180.
- Escucha en todas las interfaces mediante socket IPv6 comodín (`::`); la compatibilidad IPv4 dual-stack depende de Android y se debe validar en el dispositivo.
- Diagnóstico ampliado de IPv4 privada, IPv4 pública global, rango CGNAT probable, IPv6 global unicast y direcciones especiales.
- Clasificación por interfaz (Wi-Fi, datos móviles, Ethernet/USB) y recomendaciones por tipo de dirección.
- Guía integrada para reenvío TCP IPv4, reserva DHCP, IPv6 global y firewall.
- Perfil adaptativo de conexiones y límite de sitios simultáneos para teléfonos con RAM reducida.
- Estadísticas en memoria: conexiones HTTP activas, solicitudes, IP distintas observadas, bytes servidos, rutas más solicitadas, respuestas 404 y rechazos por saturación.
- Compatibilidad desde Android 8.0 (API 26).
- Interfaz Purple Nebula con mascota Nexo.

## Direcciones y acceso

La aplicación muestra tres clases de dirección:

- `127.0.0.1:PUERTO`: solo abre en el propio teléfono.
- `IP_LOCAL:PUERTO`: abre en dispositivos conectados a la misma red.
- `IP_PUBLICA:PUERTO` o `[IPV6_GLOBAL]:PUERTO`: puede abrir desde Internet solo si el operador, router y firewall permiten conexiones entrantes.

El alias `nexora-nombre-del-proyecto` es un identificador interno del proyecto. No es un dominio DNS mundial. Sin dominio y DNS no se puede crear automáticamente un nombre público resoluble usando solo el teléfono.

### Requisitos para llegar desde otro país

**Con IPv4:** el teléfono debe tener una ruta de salida en una red que permita conexiones entrantes. En Wi-Fi, el router debe tener una IPv4 pública y reenvío del puerto del proyecto hacia la IP local del teléfono. Si la conexión está detrás de CGNAT o el operador bloquea puertos entrantes, no será accesible directamente.

**Con IPv6:** el dispositivo debe recibir una IPv6 global y la red debe permitir conexiones entrantes al puerto. La aplicación identifica IPv6 global unicast (2000::/3) y la separa de ULA (fc00::/7). La detección no verifica el firewall del operador, router o dispositivo.

La app no consulta APIs externas para detectar tu IP pública y no configura automáticamente el router. Introduce la IP pública o el host manualmente en Ajustes cuando corresponda. La clasificación local identifica direcciones candidatas, pero no prueba la accesibilidad desde Internet.

### Advertencia de seguridad

El servidor integrado utiliza HTTP sin TLS. No publiques contraseñas, paneles privados ni datos sensibles. El alojamiento sirve solo archivos estáticos; no ejecuta PHP, Node.js ni código backend. Los archivos ocultos y directorios típicamente sensibles como `.git`, `.env`, `node_modules` y `__MACOSX` se bloquean desde el servidor.

El alias del proyecto no es un mecanismo de autenticación. Los contenidos publicados en una IP/puerto abierto deben considerarse públicos.

## Diagnóstico de conectividad directa (0.5.0)\n\n- IPv4 privada RFC1918: requiere acceso LAN o reenvío TCP en el router.\n- IPv4 compartida 100.64.0.0/10: CGNAT probable; solicita al operador IPv4 pública o salida de CGNAT.\n- IPv4 global: candidata, pero puede estar filtrada por firewall o por el operador.\n- IPv6 global unicast 2000::/3: candidata para acceso directo sin NAT; el firewall IPv6 debe permitir el puerto TCP del proyecto.\n- IPv6 ULA fc00::/7 y direcciones especiales: no son direcciones públicas de Internet.\n- Interfaces etiquetadas por nombre del sistema: Wi-Fi, datos móviles, Ethernet/USB u otra.\n\nNo existe una solución puramente local para atravesar CGNAT o un firewall del operador. La única alternativa compatible con conexión exclusivamente directa es obtener conectividad entrante real del ISP o del router. La app no puede garantizar que el puerto sea accesible desde otro país sin una prueba desde una red externa.\n\n## Estadísticas

- **Conexiones activas:** conexiones HTTP que están siendo procesadas en ese instante; no equivale a usuarios conectados mediante sesión persistente.
- **IP distintas:** cantidad de direcciones IP observadas durante la sesión del servidor. Una IP puede representar muchas personas o una sola persona puede cambiar de IP.
- **Solicitudes:** peticiones GET/HEAD procesadas.
- **Transferencia:** bytes de contenido enviados.
- **Rutas populares:** archivos más solicitados.
- **404 y saturación:** solicitudes a archivos inexistentes y conexiones rechazadas cuando la cola se llena.

Las estadísticas se mantienen en memoria y se reinician al detener o reiniciar el proceso del servidor.

## Rendimiento en teléfonos antiguos

- La aplicación funciona desde Android 8.0 (API 26).
- El servidor limita los hilos por sitio: 2 en dispositivos de RAM reducida y hasta 4 en dispositivos estándar.
- Limita los sitios simultáneos: 1 en equipos de RAM reducida y hasta 3 en equipos estándar.
- La cola de solicitudes es acotada para evitar consumo ilimitado de memoria.
- La aplicación no necesita GPU para servir archivos.
- Android o el fabricante pueden detener procesos por batería, temperatura o memoria. Para disponibilidad continua se recomienda alimentación estable y excluir PocketHost de restricciones agresivas de batería cuando Android lo permita.

## Pruebas necesarias antes de producción

1. Importar el ZIP de prueba e iniciar el servidor.
2. Abrir `127.0.0.1:8081` desde el teléfono.
3. Abrir la dirección LAN desde otro dispositivo en la misma Wi-Fi.
4. Probar una dirección IPv4 pública o IPv6 desde datos móviles de otro operador.
5. Medir varios clientes simultáneos, consumo de RAM, batería y temperatura.
6. Confirmar las reglas de firewall/puertos del router u operador.

La etiqueta **EN LÍNEA** solo indica que el servidor arrancó en el teléfono; no garantiza que Internet pueda alcanzar el dispositivo.

## Compilación

Requisitos: Android Studio, JDK 17, Android SDK 35 y Gradle 8.9.

En Android Studio: sincronizar el proyecto y ejecutar **Build → Build APK(s)**.

GitHub Actions ejecuta `gradle assembleDebug` en cada push a `main` y carga el APK como artefacto de la compilación.

## Alcance

PocketHost es un servidor de páginas estáticas alimentado por el teléfono. La accesibilidad desde Internet depende de la conectividad real y las reglas de red del proveedor; la app no puede eliminar restricciones CGNAT o bloqueos del operador sin introducir infraestructura intermediaria.
