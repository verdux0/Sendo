# Arquitectura

## Actual

```
app ──► core:session ──► core:network   (Wi-Fi, hotspot, mDNS/NSD, BLE puente y cercanos)
                    ├──► core:server    (Ktor CIO: rutas, páginas web, bibliotecas)
                    ├──► core:chat      (ChatHub en memoria)
                    ├──► core:qr        (QR de Wi-Fi y enlaces)
                    └──► core:data      (perfil y ajustes en DataStore)
```

Los módulos de abajo no se conocen entre sí (comprobado con grep de imports). `core:server` y
`core:chat` se hablan solo a través de las interfaces de `ServerExtras.kt` (`ChatGateway`,
`ChatConnection`, `roomLibrary`, `passOf`…), que `core:session` (`ChatRooms`) implementa.

### Responsabilidades

| Módulo | Pieza central | Qué hace |
|--------|---------------|----------|
| `app` | `SendoApplication`, `MainActivity` (`AppRoute`, `SendRoute`), `TransferService`, `SharingService` | Interfaz Compose, permisos, servicio en primer plano, unirse a redes, compartir por referencia, historial |
| `core:session` | `SendSession` | Ciclo de vida: red → servidor → anuncios → relevo → puente → cierre en `finally` |
| `core:session` | `ChatRooms` | Une `ChatHub` con una `SharedLibrary` por sala |
| `core:session` | `Relay*`, `ReferenceClient`, `NetworkDirectory` | Relevo entre móviles, compartir desde un visitante, directorio de servidores |
| `core:server` | `KtorTransferServer`, `TransferRoutes`, `ChatRoutes`, `ReferenceRoutes` | HTTP y WebSocket; todo tras el token `/s/{token}` salvo `/sendo` |
| `core:server` | `SharedLibrary`, `Uploads`, `ServedFileContent` | Archivos servidos sin copiar (`content://`), subidas con límites |
| `core:server` | `resources/web` | `sendo.html` (chat), `biblioteca.html` (archivos, en iframe), `i18n.js` |
| `core:chat` | `ChatHub` | Pases, salas, historial, moderación, puente, copia para el relevo |

### Identidad y permisos

- Pase = llave secreta (en `#pase=` y `localStorage`) + id público estable. Autoría, menciones y
  permisos de sala van por id.
- El token de la sesión abre todo lo del servidor. Dentro, el chat decide quién ve qué sala; las
  **rutas de archivos no**: eligen biblioteca solo por `?sala=` (hallazgo S3, pendiente).

## Cambios hechos en esta auditoría

- `core:server`: nuevo `LocalOrigin` (orígenes de la red local) y `Common.kt` (id aleatorio,
  lectura con tope, rechazo, recursos web) en lugar de tres copias de cada uno.
- `core:chat`: `TokenBucket` único; ritmo para mensajes de control; ayudantes `yesNo` y
  `passByNick`.
- `core:session`: `attempt {}` (como `runCatching` pero sin tragarse la cancelación); la sesión
  nueva espera a la anterior.
- `app`: `applyProfile`, `SharedHistory.update`.

## Propuesta (no hecha: necesita decisión o pruebas que no existen)

1. **Archivos de salas privadas (S3).** Que las rutas de archivos comprueben el pase. Las páginas
   piden archivos con `<img src>` y enlaces, que no llevan cabeceras: opciones (a) cookie de pase
   puesta por el servidor al entrar, (b) id de biblioteca secreto por sala privada que solo
   reciben sus miembros en `joined`. Recomendación: (b), no cambia el modelo de sesión y basta con
   no usar el nombre de la sala como id de biblioteca.
2. **Dividir `ChatHub`** (1.076 líneas): registro de pases con índice por id, códec de copia
   (`snapshot`/`restore`), relé del puente, tabla de comandos. Hay buenas pruebas de chat (43): es
   la división de menor riesgo.
3. **Dividir `SendSession.start()`** (~338 líneas, ~12 variables capturadas entre corrutinas):
   pasar `announce`, `moveTo` y `restartNet` a una clase `RunningSession` con su estado.
4. **Sacar lógica de `MainActivity`** (`AppRoute` ~383 líneas): descubrimiento, seguir el relevo y
   `handoffLink` a `core:session`, donde se pueden probar. Hoy el relevo solo funciona con la
   actividad viva (P5).
5. **Rango de puertos único (N6):** el servidor usa 8080-8099 y quien busca solo 8080-8082.
