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
| 0 | Preparación: rama, carpeta, verificación de partida | en curso |
| 1 | Auditoría por subsistemas (4 agentes de solo lectura) y verificación de sus conclusiones | en curso |
| 2 | Documentar arquitectura, flujos y duplicidades; decidir refactorizaciones | pendiente |
| 3 | Refactorizaciones, una por commit, con pruebas | pendiente |
| 4 | Verificación final, diagramas al día, limitaciones | pendiente |

Cada etapa anota objetivo, archivos, cambios, pruebas, resultado y pendientes en
`REFACTOR_LOG.md` (cambios) y `TEST_RESULTS.md` (pruebas).
