# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

# Sendo: reglas para programar

La documentación interna (plan, `plan-programacion-ia.md`) no está en el repositorio (`docs/` se
ignora salvo `docs/releases/`): búscala en `docs/` si existe en tu copia local o, en las sesiones
del proyecto de Claude, en `/mnt/project-files/sendo/docs/`. Léela antes de una tarea si está.
Si haces cambios en el plan, guárdalos ahí, no en Git. Las tareas llevan los ID del plan de
programación (`S1-01` … `S9-03`, `B4-xx`, `C5-xx`, `N6-01`, `D6-01`, en
`planes/04-plan-programacion-app.html`).

## Comandos

- Todo (lo que ejecuta la CI): `./gradlew lint testDebugUnitTest assembleDebug`.
- Pruebas de un módulo: `./gradlew :core:chat:testDebugUnitTest`.
- Una prueba: `./gradlew :core:chat:testDebugUnitTest --tests "*ChatCitesTest*"` (vale un nombre
  de método con `--tests "*Clase.metodo*"`).
- ktlint 1.8.0 (CLI, no plugin de Gradle): `ktlint "**/*.kt" "!**/build/**"`; con `-F` corrige.
- `assembleDebug` copia el APK a `debug-apks/<versionName>/sendo-<versión>-<commit>-debug.apk`
  (tarea `copyDebugApkByVersion`; la carpeta no va a Git). Compila después de hacer el commit para
  que el nombre lleve el commit correcto.
- La página web es JavaScript dentro de HTML: para comprobar la sintaxis, extrae los `<script>` y
  pásalos por `node --check`. Para probarla en un navegador, `WebDemo` (prueba de `core/session`)
  arranca un servidor real en `127.0.0.1:18100` con `SENDO_DEMO=1` (ver el archivo para las demás
  variables); sin esa variable la prueba se salta.

## Arquitectura

- `core/chat`: `ChatHub`, todo el chat en memoria (pases, salas, historial, moderación, puente,
  copia para el relevo con `snapshot`/`restore`). `Protocol.kt` define los mensajes JSON del
  WebSocket. Un único `lock`; todo pasa dentro de `synchronized(lock)`.
  - Cada persona tiene un pase: `key` secreta (va en `#pase=` y en `localStorage`) e `id` público
    y estable, que sobrevive a reconexiones y al relevo. La autoría, las menciones (`{@id}`) y los
    permisos se guardan por `id`, nunca por nick.
  - Las citas de archivos viajan como `{f:fileId}` y el servidor las resuelve en `speak`; por el
    puente a otras redes solo cruza texto plano.
- `core/server`: Ktor CIO. Rutas de archivos (`TransferRoutes`, todas con `?sala=`), chat por
  WebSocket (`ChatRoutes`), referencias entre servidores. No conoce `core/chat`: habla con él por
  las interfaces de `ServerExtras.kt`. Las páginas (`resources/web/sendo.html` chat,
  `biblioteca.html` archivos dentro de un iframe, `i18n.js` textos es/en) no tienen dependencias.
- `core/session`: une todo. `SendSession` es el ciclo de vida (red, servidor, notificación,
  relevo, Bluetooth cercano); `ChatRooms` conecta `ChatHub` con una `SharedLibrary` por sala.
- `core/network`, `core/qr`, `core/data`: interfaces de red, QR, perfil en DataStore.
- `app`: Compose, `MainActivity`, servicio en primer plano y `SendoApplication`.

## Decisiones aprobadas

- Solo la app Android (variante 1). Nada de Raspberry Pi ni otro hardware.
- Kotlin, Compose + Material 3, Ktor CIO, ZXing, DataStore. Hilt entra cuando haga falta
  inyectar el servicio (fase 3).
- minSdk 26, targetSdk 36, compileSdk 37. `applicationId` `io.github.verdux0.sendo`.
- Orden de red: primero modo C (misma Wi-Fi), luego A (hotspot solo local), luego B.
- Enlace: varios receptores; desde la 0.4 no caduca a los 15 min, la sesión se cierra tras 10 min
  sin actividad o al pulsar «Detener».
- Textos en español e inglés: `values/strings.xml` y `values-en/` en la app, `i18n.js` en la web.
- Página web como recurso en `core/server/src/main/resources/web`; sin dependencias externas y los
  datos siempre con `textContent`.
- QRServ (MIT) solo como referencia de lectura; si se reutiliza algo, conservar su aviso.

## Reglas fijas

- Dependencias: `app → session → (network, server, qr, data, chat)`. Los módulos de abajo no se
  conocen.
- Nunca fijar `192.168.43.1`: la IP sale de la interfaz (`InterfaceResolver`).
- El servidor escucha solo en la IP de la red local, nunca en `0.0.0.0`.
- Hotspot, servidor y notificación se cierran en `finally`.
- Sin red externa ni analítica. Los archivos del dueño no se copian (se sirven desde `content://`);
  solo las subidas de visitantes se guardan, en la carpeta privada de la app y con límites.
- Servicio en primer plano tipo `connectedDevice`, nunca `dataSync`.
- Nada de APIs ocultas por reflexión hasta después de la 1.0.

## Flujo de trabajo

1. Una rama por tarea: `feat/S2-02-hotspot-local`. Commits estilo Conventional Commits. En la
   versión 2 se trabaja en la rama `sendo-2`, con un commit por fase o subfase.
2. Prueba unitaria primero si es lógica pura (reductor, QR, rangos, tokens).
3. `./gradlew lint testDebugUnitTest assembleDebug` y ktlint 1.8.0 en verde (la CI ejecuta los dos).
4. Pull request con pasos de prueba manual si toca red o servicio; el usuario prueba el APK
   del artefacto de CI y dice «funciona». Entonces merge con squash.
5. Al final de cada fase, parar y pedir la revisión de la fase. Nada de push ni de publicar
   versiones sin preguntar.

En las sesiones del proyecto de Claude no hay Android SDK y la compilación real ocurre en
GitHub Actions (`.github/workflows/ci.yml`); en la copia local sí se compila. Para publicar una
versión: subir `versionName` y `versionCode` en `app/build.gradle.kts` y añadir
`docs/releases/vX.Y.Z.md`; al llegar a `main`, `release.yml` crea el release con la APK (desde
aquí no se pueden subir tags).
