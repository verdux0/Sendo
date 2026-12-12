# Sendo

App Android para compartir archivos y chatear con la gente de alrededor **sin internet**. Tu
móvil crea su propia red Wi-Fi (o usa la Wi-Fi en la que ya estáis) y hace de servidor. Los
demás se unen con un QR y entran desde el navegador, sin instalar nada. Funciona también con
iPhone. Pensada para fiestas, viajes o cualquier sitio sin cobertura.

## Qué hace

- **Salas estilo IRC**: cada sala tiene su chat y su biblioteca de archivos. La administra
  quien la crea (tema, aforo, moderadores, expulsar, cerrar). Salas privadas con invitación por QR.
- **Archivos sin copias**: lo que compartes se sirve directamente desde tu móvil. Los visitantes
  pueden subir archivos si lo permites, y se borran al detener.
- **Nada se guarda**: solo un nickname, sin registro ni datos personales. El chat vive en la
  memoria del servidor (los últimos 100 mensajes por sala) y desaparece al cerrar.
- **Varios servidores en la misma red** se ven entre sí, y dos redes cercanas se pueden unir por
  Bluetooth (puente cifrado, solo texto).
- **Escáner de QR en vivo**, diagnóstico de la Wi-Fi y prueba de velocidad.
- **Español e inglés**, según el idioma del móvil o del navegador de cada visitante.
- Sin red externa ni analítica: todo va por la red local.

## Descargar

Las APK están en [Releases](../../releases). Requieren Android 8.0 o superior. Desde la 1.5.0
van firmadas con la clave propia del proyecto: si tenías una versión anterior, desinstálala una
vez antes de instalar la nueva.

## Compilar

```bash
./gradlew lint testDebugUnitTest assembleDebug
ktlint "**/*.kt" "**/*.kts"   # ktlint 1.8.0; la CI lo ejecuta
```

Necesita JDK 17 y el Android SDK (compileSdk 37). El APK queda en
`app/build/outputs/apk/debug/`.

## Módulos

| Módulo | Qué hace |
| --- | --- |
| `app` | Interfaz en Compose. Solo observa el estado. |
| `core:session` | Dueño de la sesión de envío (servicio en primer plano, estados). |
| `core:network` | Modos de red A (hotspot solo local), B (hotspot del sistema), C (misma Wi-Fi) y detección de IP. |
| `core:server` | Servidor Ktor CIO, rutas, rangos HTTP, página del receptor. |
| `core:qr` | QR de red (`WIFI:`) y del enlace; lectura de QR para «Unirse». |
| `core:chat` | Salas, pases con nickname, roles y bot de #ayuda (sin Android). |
| `core:data` | Ajustes e historial. |

Regla de dependencias: `app → session → (network, server, qr, data, chat)`.

## Versiones

Las novedades de cada versión están en [`docs/releases/`](docs/releases/).
