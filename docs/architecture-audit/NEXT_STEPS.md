# Siguiente tarea

Etapa 3.3 (sesión), en `core/session/.../SendSession.kt`:
1. N1: que `start()` espere a que termine la sesión anterior antes de montar la nueva (y que su
   `finally` no toque estado ni carpetas de la nueva).
2. N2: `stop()` sin `hasFollowers()` + `first()` separados.
3. N5: no tragarse `CancellationException` en `runCatching` alrededor de `suspend`.

Después: 3.4 (app), 3.5 (código muerto), 3.6 (duplicidades U), 4 (documentos y verificación).
