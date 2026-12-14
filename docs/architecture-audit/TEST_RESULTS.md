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
