# Auditoría: resultados

Método: cuatro agentes de solo lectura (app; session + network + qr + data; server; chat + web),
cada hallazgo con archivo:línea. Lo marcado **[verificado]** lo he comprobado yo leyendo el
código; lo demás está pendiente de comprobar antes de tocarlo. Líneas referidas a c0f51c5.

Gravedad: **A** alta (seguridad o pérdida de datos), **M** media (fallo o abuso posible),
**B** baja (limpieza).

## core:server

| # | G | Hallazgo | Evidencia |
|---|---|----------|-----------|
| S1 | A | **XSS almacenado.** El tipo MIME de una subida lo pone el navegador (`Uploads.mimeFor`) y el de una referencia, quien comparte. Con `?inline=1` se sirve `text/html` o `image/svg+xml` en el origen del servidor; sin `nosniff` ni CSP. Un visitante sube un `.html` y quien lo abre ejecuta su código con su pase. **[verificado]** | `Uploads.kt:124-129`, `ServedFileContent.kt:64-68`, `TransferRoutes.kt:198,224` |
| S2 | A | **Cualquier web puede leer el enlace.** `GET /sendo` no pide token, devuelve la ruta `/s/{token}` y lleva `Access-Control-Allow-Origin: *`. Una página de internet abierta en un móvil de la red local puede leerlo y abrir el WebSocket (no se comprueba `Origin`). Que los de la red local lo vean es a propósito (directorio de servidores); lo que sobra es el `*`. **[verificado]** | `TransferRoutes.kt:87-98`, `SendSession.kt:275`, `ChatRoutes.kt:30` |
| S3 | A | **Los archivos de una sala privada no están protegidos.** Las rutas eligen biblioteca solo por `?sala=`; con el token y el nombre de la sala se listan, descargan, comprimen y suben. **[verificado en sesión anterior]** | `TransferRoutes.kt:40,299-303`, `ChatRooms.kt:104` |
| S4 | M | Las subidas simultáneas no se cuentan: cada una puede gastar todo el margen (`used` se lee antes de copiar). El límite total es por sala, no por sesión. | `TransferRoutes.kt:312`, `SharedLibrary.kt:101`, `ChatRooms.kt:52` |
| S5 | M | Con `/ref` cualquiera puede atribuir archivos a otro nick (`passNamed` sin llave). | `ReferenceRoutes.kt:51` |
| S6 | M | Memoria que no se libera: mapa de quienes comparten por referencia, `progress` por archivo, cola de órdenes ilimitada; hasta ~125 MB de miniaturas por quien comparte. | `References.kt:30,75,116`, `TransferRoutes.kt:42-50` |
| S7 | M | Un `push` de `/ref` puede quedarse esperando sin límite de tiempo; `runBlocking` de hasta 15 s en hilos de E/S. | `References.kt:167,198,211-215` |
| S8 | B | `TransferProgress.finished` comprueba y marca sin atomicidad: «completado» puede salir dos veces. | `ServedFileContent.kt:39-44` |
| S9 | B | Un enlace caducado vuelve a lanzar `Expired` en cada petición. | `TransferRoutes.kt:355` |
| S10 | B | Una subida cancelada a medias puede dejar un archivo huérfano (sin verificar). | `Uploads.kt:118`, `TransferRoutes.kt:320-323` |

Sin problema: rutas de archivo (nombres saneados), cabeceras `Content-Disposition`/`Location`.

## core:chat y páginas web

| # | G | Hallazgo | Evidencia |
|---|---|----------|-----------|
| C1 | M | Expulsar de una sala privada no quita la entrada: vuelve sin código (`admitted`). `/invitar nueva` tampoco la quita aunque la página diga que «anula» la invitación. | `ChatHub.kt:562-569,677-680,714,949` |
| C2 | M | Sin límite de ritmo en `hello`/`join`/`part`: un cliente crea 2.000 pases y llena el servidor; cada `join` reenvía la lista de salas a todos. | `ChatHub.kt:447,476,741,754,988` |
| C3 | M | Por el puente, el nombre del servidor de origen lo pone el otro lado; puede hablar como `nick@Cualquiera`. | `ChatHub.kt:826,838,846` |
| C4 | B | `/msg` y `{@id}` dejan saber qué nicks existen y si están conectados en todo el servidor. | `ChatHub.kt:761-763,806` |
| C5 | B | `restore` no limpia `from` del historial ni comprueba ids de pase repetidos. | `ChatHub.kt:351,374` |
| C6 | B | La página calcula el id de una sala nueva por su cuenta en vez de como `Names.roomId`. | `sendo.html:1393`, `Names.kt:52-64` |

Sin problema: no hay `innerHTML` ni `eval` en las páginas; todo con `textContent`.

Nota de diseño (no es un fallo): la copia del relevo lleva las llaves de todos los pases y el
historial de las salas privadas al móvil que hereda. Es el modelo de confianza actual.

## core:session, core:network, core:qr, core:data

Límites de módulos: correctos (ningún módulo de abajo importa a otro; comprobado con grep).

| # | G | Hallazgo | Evidencia |
|---|---|----------|-----------|
| N1 | A | `start()` cancela la sesión anterior sin esperarla: su `finally` corre a la vez que la nueva, le resetea estado y `ChatRooms.shutdown` borra la carpeta `salas` compartida (subidas de la sesión nueva). | `SendSession.kt:224,510-547`, `ChatRooms.kt:122` |
| N2 | M | `stop()`: `hasFollowers()` y luego `hosts().first()`; si entre medias caduca, `NoSuchElementException` antes de cancelar. `appScope` no tiene manejador: tumba la app. | `SendSession.kt:609-612`, `SendoApplication.kt:102` |
| N3 | M | Variables compartidas sin sincronizar entre el bucle `watch` y `restartOwnNetwork`; `moveTo` puede correr dos veces; `announce()` desde dos hilos puede dejar anuncios NSD colgados. | `SendSession.kt:336-487` |
| N4 | M | Sockets BLE que no se cierran si `startAdvertising` falla o al cancelar; `BridgeChannel.open` bloquea sin atender cancelación. | `BleBridgeTransport.kt:57-130`, `NearbyTransport.kt:81-103`, `BridgeLinks.kt:98` |
| N5 | M | `runCatching` alrededor de funciones `suspend` se traga la cancelación. | `SendSession.kt:494-498`, `ReferenceClient.kt:76-99` |
| N6 | M | Puertos: el servidor prueba 8080-8099, pero el relevo busca en 8080-8082 y el sondeo de subred en 8080-8081: un servidor en 8083+ no se encuentra. `Defaults.PORT` no se usa. | `KtorTransferServer.kt:63`, `Relay.kt:184`, `SubnetProbe.kt:77`, `Defaults.kt:11` |
| N7 | B | `NsdDiscovery.announceHost`: si arrancar tarda más de 2 s, el respondedor mDNS sigue en el 5353 tras cerrar. | `NsdDiscovery.kt:64-65` |
| N8 | B | `start()` mide ~338 líneas con tres funciones locales y ~12 variables capturadas; 9 `StateFlow` fuera de `SessionState`. | `SendSession.kt:213-550` |

## app

| # | G | Hallazgo | Evidencia |
|---|---|----------|-----------|
| P1 | M | El ajuste guardado «permitir visitantes» no se aplica al arrancar el servidor: se pierde el valor cargado (`drop(1)`) y `startSharing`/`takeOver` no lo pasan. | `SendoApplication.kt:327-328,418-450`, `SendSession.kt:159` |
| P2 | M | `SendRoute` recibe `checking` pero una variable local con el mismo nombre lo tapa: el aviso «comprobando la Wi-Fi» no refleja la búsqueda en segundo plano. | `MainActivity.kt:561,692,919` |
| P3 | M | `ReferenceSharing` arranca un servicio en primer plano sin protegerlo; en Android 12+ desde segundo plano lanza excepción y tumba la app. | `ReferenceSharing.kt:151` |
| P4 | M | Historial compartido: `save(load() + …)` sin cerrojo entre medias; se pierden entradas. | `ReferenceSharing.kt:78,110`, `SendoApplication.kt:262-269` |
| P5 | M | Seguir el relevo vive en un `LaunchedEffect`: solo funciona con la actividad abierta. | `MainActivity.kt:443-448` |
| P6 | B | Fugas: `Surface` de la cámara QR sin liberar; bitmap sin reciclar si falla la lectura. | `LiveQrScanner.kt:196`, `QrPhoto.kt:39-42` |
| P7 | B | `AppRoute` ~383 líneas y ~20 estados; `SendRoute` ~367; `SendScreen.kt` 1.018 líneas. Lógica que corresponde a `core:session` (descubrimiento, relevo, `handoffLink`). | `MainActivity.kt:171-922` |

## Código muerto comprobado (grep en todo el repositorio)

`Defaults.PORT`; `TransferProgress.sent`; `AntennaCheck.Checking` (nunca se crea);
parámetros `yes`/`no`/`dismissIsNo` de `ConfirmDialog`; `ReferenceSharing.forget`; `onCancel` de
`NickScreen` (siempre null); parámetros `chatReady`/`bridge` de `ServerSettings`; rama
`is ClientMessage.Hello -> Unit` (inalcanzable); `helloSent` en `sendo.html`; CSS `.seg`,
`.preview`, `.visor .cargando` en `sendo.html`; claves de `i18n.js` sin uso («Solo un apodo. Nada
más.», «Pueden subir archivos», clave repetida «¿Quieres que otro se una?»). Solo usados por
pruebas (se dejan): `ChatHub.roomIds/roomList/bridgeCount`, `InterfaceResolver.pickForMode`,
`SubnetProbe.find`.
