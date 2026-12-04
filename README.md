# Nexora PocketHost

**Android MVP 0.3.0** — importa sitios estáticos desde ZIP, los sirve localmente en Android y permite publicar una copia pública en Cloudflare Workers con dirección `workers.dev`.

## Qué incluye esta primera entrega

- Aplicación Android nativa con Kotlin y Jetpack Compose.
- Importación de archivos ZIP desde el selector de Android.
- Extracción en almacenamiento privado de la aplicación.
- Validación de `index.html` en la raíz del ZIP.
- Protección contra Zip Slip y rutas fuera del directorio del proyecto.
- Límites de importación: ZIP de 100 MB, contenido extraído de 250 MB y 5.000 entradas.
- Un servidor HTTP local por proyecto, usando puertos entre 8081 y 8180.
- Servicio Android en primer plano para mantener el servidor activo mientras la app no está visible.
- Panel Purple Nebula con mascota Nexo y navegación por secciones.
- Nombre personalizado para cada proyecto y generación automática de slug.
- Dirección pública única con formato `https://nexora-<proyecto>.marcjjbeltran08.workers.dev`.
- Publicación de una copia estática a Cloudflare Workers; el servidor local continúa funcionando por separado.
- Token API de Cloudflare protegido con cifrado AES-GCM y Android Keystore.
- GitHub Actions para compilar el APK de depuración.

## Estado actual

| Función | Estado |
|---|---|
| Importar ZIP | Implementada |
| Extraer y validar archivos | Implementada |
| Servidor HTTP local | Implementado; requiere pruebas en dispositivo |
| Varios proyectos / puertos | Implementado |
| Compilación automática APK | Workflow añadido |
| Generación de dirección `workers.dev` | Implementada |
| Publicación estática en Cloudflare Workers | Integrada; requiere token del usuario y pruebas reales |
| Cloudflare Tunnel hacia el teléfono | No utilizado en este modelo |
| Backend / PHP / Node.js | Fuera del alcance del MVP |
| Backend / PHP / Node.js | Fuera del alcance del MVP |

**Importante:** la URL pública se reserva al importar el proyecto, pero no queda accesible hasta pulsar **Publicar en Internet** y completar la publicación en Cloudflare. El sitio público es una copia estática almacenada en la infraestructura de Cloudflare: no depende de que el teléfono permanezca encendido. El servidor local del teléfono es independiente y sigue usando `127.0.0.1` o la IP privada del dispositivo. No expongas directamente los puertos locales a Internet.

### Direcciones públicas y Cloudflare

Cada proyecto recibe una dirección con este patrón:

`https://nexora-<slug-del-proyecto>.marcjjbeltran08.workers.dev`

Por ejemplo, el nombre **Mi Tienda Online** produce el slug `mi-tienda-online` y la URL `https://nexora-mi-tienda-online.marcjjbeltran08.workers.dev`. Si el slug ya está ocupado por otro proyecto de PocketHost, se añade un sufijo numérico.

Para publicar:

1. En Cloudflare crea un API Token limitado a la cuenta, con permiso **Account → Workers Scripts → Edit** (Workers Scripts Write). No uses la Global API Key.
2. En PocketHost abre **Ajustes → Cloudflare · Publicación** y pega el token. Se cifra con una clave del Android Keystore local del dispositivo.
3. Importa un ZIP, asigna el nombre del proyecto y pulsa **Publicar en Internet**.
4. Comparte la URL solo después de que la app confirme que la publicación terminó correctamente.

La publicación admite sitios estáticos; los archivos backend PHP, Node.js o bases de datos dentro del ZIP no se ejecutan. PocketHost valida hasta 20.000 archivos, 25 MiB por archivo y limita el total por publicación a 100 MiB. La cuenta debe tener Workers y el subdominio `workers.dev` habilitados. Cloudflare controla los límites de Workers aplicables a la cuenta.

## Formato del ZIP

El archivo debe contener `index.html` en la raíz, no dentro de una carpeta adicional:

```text
website.zip
├── index.html
├── css/
│   └── style.css
├── js/
│   └── app.js
└── images/
    └── logo.png
```

Se alojan archivos estáticos HTML, CSS, JavaScript, imágenes, fuentes y documentos. No se ejecuta código backend incluido en el ZIP.

## Requisitos de desarrollo

- Android Studio.
- JDK 17.
- Android SDK 35.
- Android 8.0 (API 26) o superior.
- Gradle 8.9 / Android Gradle Plugin 8.7.3.

## Compilar con Android Studio

1. Abre el repositorio como proyecto en Android Studio.
2. Espera la sincronización de Gradle.
3. Conecta un dispositivo Android o inicia un emulador.
4. Ejecuta la configuración `app`.
5. Para crear el APK: **Build → Build Bundle(s) / APK(s) → Build APK(s)**.

## Compilar desde GitHub Actions

El workflow `.github/workflows/android.yml` ejecuta `gradle assembleDebug` en cada push a `main` y también puede iniciarse manualmente desde la pestaña **Actions**. El APK se publica como artefacto descargable del workflow.

## Probar en la red local

1. Importa un ZIP e inicia el proyecto.
2. Averigua la dirección IP local del teléfono en los ajustes Wi-Fi.
3. Desde otro dispositivo conectado a la misma red, abre `http://IP_DEL_TELEFONO:PUERTO`.

La dirección `127.0.0.1` solo funciona dentro del propio teléfono.

## Seguridad y limitaciones

- El servidor local es HTTP; no debe publicarse directamente en Internet.
- Android puede detener procesos por ahorro de batería o políticas del fabricante.
- El teléfono debe permanecer encendido y conectado a Internet para servir una página continuamente.
- La publicación pública necesitará un túnel saliente autenticado, control de dominios, HTTPS y reglas de acceso.
- Antes de producción se requieren pruebas de concurrencia, carga, manejo de errores, reinicio del servicio, consumo de batería y auditoría de seguridad.

## Estructura

- `MainActivity.kt`: panel de administración.
- `ZipSiteImporter.kt`: importación y extracción segura.
- `LocalWebServer.kt`: servidor HTTP estático.
- `HostingService.kt`: servicio foreground Android.
- `HostingRegistry.kt`: registro de servidores activos.
- `ProjectStore.kt`: persistencia local de proyectos.

## Marca

Nexora Digital — Nexora PocketHost.
