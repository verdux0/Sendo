# Auditoría y simplificación de Sendo — plan general

Rama: `audit/arquitectura` (sale de `sendo-2` en `docs(claude)`, tras b395653). Sin push.

Fuente de verdad del progreso: este archivo y `NEXT_STEPS.md`. Si una sesión se corta, se
retoma leyendo los dos.

## Alcance

- Auditar los siete módulos (`app`, `core:session`, `core:chat`, `core:server`, `core:network`,
  `core:qr`, `core:data`) y las páginas web (`core/server/src/main/resources/web`).
- Documentar flujos principales, duplicidades, código muerto, riesgos.
- Refactorizar lo que sea seguro y verificable con las pruebas: quitar código muerto demostrado,
  unificar duplicidades, corregir fallos encontrados. Sin cambiar comportamiento visible salvo
  para corregir errores, y anotando cada cambio en `REFACTOR_LOG.md`.
- Fuera de alcance sin permiso: cambios de protocolo que rompan clientes ya instalados, cambios
  de producto (los privados 1 a 1 esperan su decisión), push y publicación.

## Etapas

| # | Etapa | Estado |
|---|-------|--------|
| 0 | Preparación: rama, carpeta, verificación de partida | hecha |
| 1 | Auditoría por subsistemas (4 agentes) y verificación | hecha (`AUDIT.md`) |
| 2 | Duplicidades y decisiones | hecha (`DUPLICATIONS.md`) |
| 3.1 | Seguridad del servidor: S1, S2 | hecha (f7ee9e8) |
| 3.2 | Fallos de chat: C1 (expulsar de sala privada), C2 (ritmo en hello/join/part y pases por conexión) | hecha |
| 3.3 | Fallos de sesión: N1 (sesiones solapadas), N2 (stop), N5 (cancelación tragada) | hecha |
| 3.4 | Fallos de app: P1 (visitantes), P2 (aviso Wi-Fi), P3 (servicio sin proteger), P4 (historial) | hecha |
| 3.5 | Código muerto comprobado | hecha |
| 3.6 | Duplicidades marcadas U | hecha |
| 4 | Verificación final, `ARCHITECTURE.md`, `FLOW_DIAGRAMS.md`, limitaciones | hecha |

Necesitan decisión del usuario (no se tocan sin ella): S3 (proteger archivos de salas privadas:
cambia cómo piden archivos las páginas), N6 (rango de puertos), dividir `ChatHub`,
`SendSession.start` y `AppRoute` (sin pruebas de app ni de dispositivo, riesgo alto).

Cada etapa anota objetivo, archivos, cambios, pruebas, resultado y pendientes en
`REFACTOR_LOG.md` (cambios) y `TEST_RESULTS.md` (pruebas).

## Ronda 2 — auditoría integral (centralización)

Encargo: auditoría por responsabilidades, flujos, diagramas, propuesta y plan; la refactorización
**solo tras aprobación**. Documento completo: `auditoria-arquitectura.html` (abrir en navegador).
Cobertura: `COVERAGE.md`.

| Fase | Estado |
|------|--------|
| A Inspección · B Mapeo (3 agentes transversales) | hecha |
| C Diagramas (6, Mermaid, comprobados en navegador) | hecha |
| D Diagnóstico · E Propuesta y plan R1-R9 | hecha |
| F Refactorización R1-R9 | **esperando aprobación** |
| G Verificación · H HTML con arquitectura final | pendiente |
