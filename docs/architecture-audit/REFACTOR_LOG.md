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
