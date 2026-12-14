# Resultados de pruebas

Comprobación completa: `./gradlew lint testDebugUnitTest assembleDebug` y ktlint 1.8.0
(`"**/*.kt" "!**/build/**"`). Las pruebas se cuentan sumando los XML de
`*/build/test-results/testDebugUnitTest/`.

## Partida (c0f51c5, 2026-12-14)

- Compilación: correcta (`assembleDebug`, APK copiado a `debug-apks/2.0.0-dev/`).
- Pruebas: 210, 0 fallos, 0 errores, 1 saltada (`WebDemo`, solo corre con `SENDO_DEMO=1`).
- ktlint: sin avisos.
- Lint: 0 errores. Avisos: `app` 42, `core:server` 5, `core:network` 4, resto 0.
  - `app`: UseKtx 15, PluralsCandidate 7, GradleDependency 5, InlinedApi 4, ObsoleteSdkInt 2,
    Wakelock 1, WakelockTimeout 1, UnusedResources 1 (`mipmap/ic_launcher_round`), y uno de cada
    de OldTargetApi, ObsoleteLintCustomCheck, MonochromeLauncherIcon, LocalContextResourcesRead,
    InsecureBaseConfiguration, DataExtractionRules.
  - `core:server`: UsableSpace 2, ExifInterface 2, UseRequiresApi 1.
  - `core:network`: InlinedApi 2, UseRequiresApi 1, AnnotateVersionCheck 1.

No hay pruebas de `app` ni de `core:data` (0 archivos de prueba). No hay pruebas instrumentadas:
lo que depende de Android real (Wi-Fi, hotspot, BLE, servicio, `content://`) solo se verifica a
mano en un móvil.

## Final de la auditoría (4de3439, 2026-12-14)

- Compilación: correcta (`assembleDebug`).
- Pruebas: 219 (9 nuevas), 0 fallos, 0 errores, 1 saltada (`WebDemo`).
  - Nuevas: `pagesAndScriptsAreNeverShownInsideTheServer`, `onlyPagesFromTheLocalNetworkMayReadTheBeacon`,
    `websocketFromAnotherSiteIsRefused`, `websocketFromTheServerPageIsAccepted`, 3 de `LocalOriginTest`,
    `oneConnectionCannotFloodEntriesOrPasses`, `restartingWaitsForTheOldSessionToCloseFirst`; ampliada
    `privateRoomsNeedAnInvitationAndStayHiddenFromOthers` (expulsar quita la entrada).
  - `restartingWaits…` comprobada fallando sin su arreglo.
- ktlint: sin avisos. Lint: 0 errores, mismos avisos que la partida (app 42, server 5, network 4).
- JS: `node --check` de los `<script>` de `sendo.html`, `biblioteca.html` e `i18n.js`.

### No ejecutado / no verificado
- No hay pruebas de `app` ni pruebas instrumentadas: los cambios de app (3.4, 3.5, 3.6) solo están
  compilados y pasados por lint.
- Sin probar en móvil: WebView de la app con la comprobación de `Origin`, «permitir visitantes»
  desde el arranque, reinicio real de sesión, página del chat tras quitar CSS/JS muerto.


## Ronda 2 (tras R1-R8, commit 53822ad)
- `./gradlew lint testDebugUnitTest assembleDebug`: verde. **231 pruebas** (219 + 12 nuevas), 0
  fallos, 1 saltada (`WebDemo`). Lint 0 errores (avisos: app 14, server 3, network 3, session 0,
  contados en SARIF). ktlint 1.8.0 limpio. `node --check` de `sendo.html` y `biblioteca.html`.
- Página real (servidor `WebDemo` en 127.0.0.1:18100, con curl): la plantilla sale con
  `RELAY_PORTS = [18100]`, sin `{{…}}`, y su JavaScript es válido. El navegador no estaba conectado:
  sin prueba visual.
- **Sin verificar en móvil**: R4 (arranque/parada/relevo), R6 (permisos), R7 (compartir desde la
  app con pase) y la búsqueda real por la red. La app no tiene pruebas automáticas.
