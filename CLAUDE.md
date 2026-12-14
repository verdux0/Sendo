# Sendo: reglas para programar

Lee `plan-programacion-ia.md` antes de empezar una tarea. La documentación interna ya no está
en el repositorio (`docs/` se ignora salvo `docs/releases/`): búscala en `docs/` si existe en tu
copia local o, en las sesiones del proyecto de Claude, en `/mnt/project-files/sendo/docs/`.
Si haces cambios en el plan, guárdalos ahí, no en Git. Las tareas llevan los ID del plan de
programación (`S1-01` … `S9-03`, `B4-xx`, `C5-xx`, `N6-01`, `D6-01`, en
`planes/04-plan-programacion-app.html`).

## Decisiones aprobadas

- Solo la app Android (variante 1). Nada de Raspberry Pi ni otro hardware.
- Kotlin, Compose + Material 3, Ktor CIO, ZXing, DataStore. Hilt entra cuando haga falta
  inyectar el servicio (fase 3).
- minSdk 26, targetSdk 36, compileSdk 37. `applicationId` `io.github.verdux0.sendo`.
- Orden de red: primero modo C (misma Wi-Fi), luego A (hotspot solo local), luego B.
- Enlace: varios receptores; desde la 0.4 no caduca a los 15 min. Un servidor con chat (todos desde
  la 1.1) solo se cierra con «Detener» o si Android quita la red; el apagado tras 10 min sin
  actividad queda solo para sesiones sin chat (1.6).
- Textos en español (`values/strings.xml`); inglés en la 1.0.
- Página web como recurso en `core/server/src/main/resources/web` (desde la fase 4, la galería
  `biblioteca.html`); sin dependencias externas y los datos siempre con `textContent`.
- Después del MVP: fase 4 biblioteca compartida (galería web, «Descargar todo», subidas de
  visitantes con autor, interruptor en la app), fase 5 chat local con nickname y estética
  hacker, fase 6 versión 1.0. Tareas nuevas B4-xx y C5-xx en el plan.
- QRServ (MIT) solo como referencia de lectura; si se reutiliza algo, conservar su aviso.

## Reglas fijas

- Dependencias: `app → session → (network, server, qr, data)`. Los módulos de abajo no se conocen.
- Nunca fijar `192.168.43.1`: la IP sale de la interfaz (`InterfaceResolver`).
- El servidor escucha solo en la IP de la red local, nunca en `0.0.0.0`.
- Hotspot, servidor y notificación se cierran en `finally`.
- Sin red externa ni analítica. Los archivos del dueño no se copian (se sirven desde `content://`);
  solo las subidas de visitantes se guardan, en la carpeta privada de la app y con límites.
- Servicio en primer plano tipo `connectedDevice`, nunca `dataSync`.
- Nada de APIs ocultas por reflexión hasta después de la 1.0.

## Flujo de trabajo

1. Una rama por tarea: `feat/S2-02-hotspot-local`. Commits estilo Conventional Commits.
2. Prueba unitaria primero si es lógica pura (reductor, QR, rangos, tokens).
3. `./gradlew lint testDebugUnitTest assembleDebug` y ktlint 1.8.0 en verde (la CI ejecuta los dos).
4. Pull request con pasos de prueba manual si toca red o servicio; el usuario prueba el APK
   del artefacto de CI y dice «funciona». Entonces merge con squash.
5. Al final de cada fase, parar y pedir la revisión de la fase.

El entorno de la IA no puede descargar el Android SDK: la compilación real ocurre en
GitHub Actions (`.github/workflows/ci.yml`). Para publicar una versión: subir `versionName` y
`versionCode` en `app/build.gradle.kts` y añadir `docs/releases/vX.Y.Z.md`; al llegar a `main`,
`release.yml` crea el release con la APK (desde aquí no se pueden subir tags).
