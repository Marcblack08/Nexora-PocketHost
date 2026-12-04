# Nexora PocketHost

**Android MVP 0.1.0** — convierte un teléfono Android en un servidor para alojar páginas web estáticas importadas mediante ZIP.

## Qué incluye esta primera entrega

- Aplicación Android nativa con Kotlin y Jetpack Compose.
- Importación de archivos ZIP desde el selector de Android.
- Extracción en almacenamiento privado de la aplicación.
- Validación de `index.html` en la raíz del ZIP.
- Protección contra Zip Slip y rutas fuera del directorio del proyecto.
- Límites de importación: ZIP de 100 MB, contenido extraído de 250 MB y 5.000 entradas.
- Un servidor HTTP local por proyecto, usando puertos entre 8081 y 8180.
- Servicio Android en primer plano para mantener el servidor activo mientras la app no está visible.
- Panel para iniciar, detener y eliminar proyectos.
- GitHub Actions para compilar el APK de depuración.

## Estado actual

| Función | Estado |
|---|---|
| Importar ZIP | Implementada |
| Extraer y validar archivos | Implementada |
| Servidor HTTP local | Implementado; requiere pruebas en dispositivo |
| Varios proyectos / puertos | Implementado |
| Compilación automática APK | Workflow añadido |
| Cloudflare Tunnel | Pendiente |
| Dominio HTTPS público | Pendiente |
| Backend / PHP / Node.js | Fuera del alcance del MVP |

**Importante:** en esta versión las páginas se sirven localmente. Para que alguien en México u otro país pueda abrirlas por Internet, la siguiente fase debe integrar Cloudflare Tunnel con autenticación y enrutamiento seguro. No expongas directamente los puertos locales a Internet.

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
