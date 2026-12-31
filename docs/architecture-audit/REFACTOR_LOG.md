# Registro de cambios

## Etapa 0 — preparación (c0f51c5, f05df85)
- Objetivo: rama `audit/arquitectura`, carpeta de seguimiento, verificación de partida.
- Archivos: `.gitignore` (excepción para `docs/architecture-audit/`), estos documentos.
- Pruebas: partida en verde (ver `TEST_RESULTS.md`).

## Etapa 3.1 — seguridad del servidor (f7ee9e8)
- Objetivo: cerrar S1 (HTML ejecutable) y S2 (enlace legible desde internet).
- Archivos: `ServedFileContent.kt`, `TransferRoutes.kt`, `ChatRoutes.kt`, nuevo `LocalOrigin.kt`;
  pruebas en `TransferRoutesTest`, `ChatRoutesTest`, nuevo `LocalOriginTest`.
- Cambios: `?inline=1` solo para imagen/vídeo/audio (no SVG); `nosniff` siempre; CORS de
  `/sendo` solo para orígenes de red local; el WebSocket exige que `Origin` sea el propio servidor.
- Pruebas: `core:server` 67/67 (4 nuevas). Nota: el motor de pruebas de Ktor no manda `Host`;
  la prueba lo pone a mano. Sin verificar en móvil: WebView de la app y navegadores reales.
- Pendiente: S3 (archivos de salas privadas) necesita decisión de diseño.

## Etapa 3.2 — fallos del chat
- Objetivo: C1 (expulsar de sala privada) y C2 (abuso de entradas y pases). Unifica el cubo de
  fichas duplicado (puente y conexión).
- Archivos: `ChatHub.kt`, `ChatHubTest.kt`.
- Cambios: `kick`/`ban` quitan al pase de `admitted`; clase `TokenBucket` única; `hello`, `join`
  y `part` pasan por un cubo de control (30 seguidos, 2 por segundo; holgado porque al reconectar
  la página vuelve a entrar en todas sus salas); una conexión crea como mucho 3 pases. La rama
  inalcanzable `is ClientMessage.Hello -> Unit` desaparece al reordenar `handle`.
- Pruebas: `core:chat` 43/43 (1 nueva y 1 ampliada), `core:session` 46/46.
- Sin cambiar: `/invitar nueva` sigue sin echar a quien ya entró (cambiarlo es decisión de
  producto); la página dice que «anula» la invitación, y es verdad para quien no ha entrado.

## Etapa 3.3 — fallos de sesión
- Objetivo: N1 (sesiones solapadas), N2 (`stop()` que podía lanzar), N5 (cancelación tragada).
- Archivos: `SendSession.kt`, `ReferenceClient.kt`, nuevo `Attempt.kt`, `SendSessionTest.kt`.
- Cambios: la sesión nueva espera (`join`) a que termine la anterior antes de tocar red o disco;
  `stop()` lee la lista de sucesores una sola vez; `attempt {}` sustituye a `runCatching` alrededor
  de llamadas `suspend` (baliza cercana y registros de `ReferenceClient`) y deja pasar la cancelación.
- Pruebas: `core:session` 47/47 (1 nueva, `restartingWaitsForTheOldSessionToCloseFirst`; falla sin
  el arreglo: comprobado quitándolo).
- Sin verificar en móvil: reinicio real del hotspot con la sesión vieja cerrándose.
- Pendientes de sesión documentados y no tocados: N3 (variables del bucle `watch`), N4 (sockets
  BLE), N7 (mDNS): sin pruebas posibles fuera del móvil, riesgo de romper más que de arreglar.

## Etapa 3.4 — fallos de la app
- Objetivo: P1, P2, P3, P4.
- Archivos: `SendoApplication.kt`, `MainActivity.kt`, `ReferenceSharing.kt`, `SharedHistory.kt`.
- Cambios: el perfil guardado se aplica a la sesión al cargarse (`applyProfile`, también quita la
  repetición de las cuatro llamadas); la variable local que tapaba `checking` se llama
  `lookingHere`; el arranque de `SharingService` va protegido; `SharedHistory.update {}` lee y
  guarda bajo el mismo cerrojo y sustituye a los tres `save(load() …)`.
- Pruebas: `app` no tiene pruebas (0 archivos). Verificado: compila y `lintDebug` sin errores.
  Sin verificar en móvil: «permitir visitantes» activo desde el arranque; aviso «comprobando tu
  Wi-Fi» mientras se busca en segundo plano.
- Pendientes de app documentados y no tocados: P5 (relevo atado a la actividad), P6 (fugas de
  cámara QR), P7 (dividir `AppRoute`/`SendRoute`): sin pruebas de app, riesgo alto.

## Etapa 3.5 — código muerto
- Objetivo: quitar lo que nada usa, comprobado de nuevo con grep en `app/`, `core/` (Kotlin, HTML,
  JS) justo antes de borrar.
- Quitado: `Defaults.PORT`; `TransferProgress.sent`; `AntennaCheck.Checking`; parámetros `yes`,
  `no`, `dismissIsNo` de `ConfirmDialog`; `ReferenceSharing.forget`; `onCancel` de `NickScreen`;
  parámetros `chatReady` y `bridge` de `ServerSettings`; `helloSent` y CSS `.seg`, `.preview`,
  `.visor .cargando` de `sendo.html`; dos claves sin uso y una repetida de `i18n.js`. (La rama
  inalcanzable de `handle` ya se fue en 3.2.)
- Se dejan: funciones que solo usan las pruebas (`ChatHub.roomIds/roomList/bridgeCount`,
  `InterfaceResolver.pickForMode`, `SubnetProbe.find`): sirven para probar.
- Pruebas: completa en verde, 219 (210 de partida + 9 nuevas), 0 fallos, 1 saltada; lint 0
  errores (mismos avisos que la partida); ktlint limpio; `node --check` de las páginas.

## Etapa 3.6 — duplicidades
- Objetivo: unificar las marcadas **U** en `DUPLICATIONS.md`.
- Cambios:
  - `core:chat`: `yesNo()` sustituye a tres copias del parser sí/no; `passByNick()` y el texto
    `NO_SUCH_NICK` a cuatro búsquedas de persona por nick.
  - `core:server`: nuevo `Common.kt` con `randomId`, `readCapped`/`readCappedText`, `reject` y
    `webResource`; quita tres generadores de id, dos lectores con tope, dos respuestas de rechazo
    (`refuse` usaba otro juego de caracteres) y tres cargadores de plantillas.
  - `app`: un solo `passwordProblemText` y un solo `SectionTitle` (`HomeSection` era igual).
- Pruebas: ver etapa 4.


# Ronda 2 — refactorización R1-R8 (plan aprobado)

| Paso | Commit | Qué | Pruebas nuevas |
|------|--------|-----|----------------|
| R1 | 472e945 | `SendoBeacon` (un lector de `/sendo`, `probe`, `answers`), `SendoBeacon.PORTS` 8080-8083 para servidor, subred, relevo y página (inyectados en la plantilla), `DiscoveryRules.serverLink`/`ServerLink`. Arregla `http://ip:-1` y la visita falsa de `reachable`. Fuera `RelayProbe`, `SubnetProbe.parse`, `reachable`, 5 expresiones de enlace. | lector y enlaces, `probe`, `answers`, enlace sin puerto en el relevo, puertos en la página |
| R2 | a94af64 | `ServerFinder` (core:session): `first`, `watch`, `locate`. La app y la sesión lo comparten; la sesión barre la subred durante la ventana de ceder sitio. | 5 del buscador; ceder sitio con mDNS bloqueado (comprobado que falla sin el arreglo) |
| R3 | 468ef20 | `Sharing` lleva `hostChatUrl`, `inheritedFrom`, `localAddress`; `Finished` lleva `yieldedTo`. Fuera 4 flujos, `link`, `chatReady`. `localNetwork` por sesión (arregla el aviso de mudanza equivocado al rearrancar). | heredero: dueño visible y ajustes bloqueados |
| R4 | 2a3b637 | `startSession`, `stopSession` (appScope), `leaveVisit`; tomar el relevo deja de compartir; `SharingService.onDestroy` deja de compartir. | (app sin pruebas: compilación + lint) |
| R5 | ace28e6 | `applyProfile` solo aplica lo que cambia (no reanuncia mDNS por la letra); `station` desde un sitio; fuera `routerSsid/Password` (no se borran del disco). | — |
| R6 | 0560010 | `FileAccess`: un dueño de los permisos de URI; libera solo lo que ni la sesión ni el historial usan. Fuera `persisted`, `keepAccess`, liberación propia del historial. | (app sin pruebas) |
| R7 | acb92cf | `/ref` decide el autor por el pase (`passOwner`, la misma regla que `/u`); la galería da el pase a la app, con respaldo para apps antiguas. Fuera `passNamed`. | autoría por pase y nunca por nick |
| R8 | 53822ad | `Foreground` (notificación, primer plano, Wi-Fi) común a los dos servicios; `attempt` en llamadas suspend. | — |

## Decisiones cambiadas respecto al plan (y por qué)
- `first()` sigue siendo «el primero que conteste», no «el más antiguo»: en cada Wi-Fi hay un solo
  servidor (lo asegura la regla de ceder sitio, ahora también sin mDNS) y esperar al barrido entero
  costaría ~3 s en cada búsqueda. `watch()` sí ordena del más antiguo al más nuevo.
- `handoff` sigue como flujo: es el resultado de `stop()`, no copia de otro estado; un estado
  `Stopped` obligaría a un paso de «aceptar» en toda la app.
- La visita (`chatUrl`) sigue en Compose y el seguimiento del relevo en la actividad (P5): pasarlo
  a la app cambia el comportamiento en segundo plano y solo se puede probar en móviles.
- El interruptor de subidas escribe en el chat y en la biblioteca a propósito (el chat puede
  rechazarlo si la sala principal no es del dueño). Las reglas de nick siguen por módulo (el
  servidor no puede conocer el chat). La vista de archivo para galería y citas no se unifica: dan
  formatos distintos y comparten 4 líneas.
- No hechos: errores con código (R8), sala principal con un solo nombre (R8), dividir `ChatHub` (R9).
