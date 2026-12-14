# Duplicidades y decisiones

Decisión: **U** unificar ahora, **D** dejar (motivo), **P** propuesta para más adelante.

| Duplicidad | Dónde | Decisión |
|------------|-------|----------|
| Texto del problema de contraseña Wi-Fi | `SendScreen.kt:471-477`, `SettingsSections.kt:288-294` | U — hecho |
| Título de sección | `SendScreen.kt:953` `SectionTitle`, `HomeScreen.kt:313` `HomeSection` | U — hecho |
| Parser sí/no de comandos; buscar persona por nick | `ChatHub.kt:628-662`, `563-608` | U — hecho |
| Cubo de fichas (ritmo) | `ChatHub.kt:867-874` (puente), `1006-1013` (conexión) | U — hecho |
| Leer cuerpo con tope; respuesta de rechazo | `TransferRoutes.kt:286-296,342-348`, `ReferenceRoutes.kt:154-170` | U — hecho |
| Id aleatorio base64url | `ShareRegistry.kt:44`, `SharedLibrary.kt:111`, `References.kt:38` | U — hecho |
| Cargar plantillas del classpath | `ChatPages.kt:5`, `ReceptorPage.kt:8`, `WebI18n.kt:9` | U — hecho |
| Rangos de puertos | servidor 8080-8099; relevo 8080-8082; sondeo 8080-8081 | P: es también un fallo (N6); los módulos no se conocen, hace falta decidir dónde vive el rango y cuánto cuesta sondear 20 puertos por host |
| Comprobación de IPv4 privada | `InterfaceResolver.kt:62`, `JoinTarget.kt:60`, `Discovery.kt:81`, `Relay.kt:176`, ahora `LocalOrigin.kt` (servidor) | D: viven en módulos que no se conocen; unificar obligaría a un módulo común nuevo |
| Lógica de nombres de archivo `nombre (n).ext` | `Uploads.kt:69-81`, `ZipWriter.kt:27-39` | P |
| Ayudantes JS (`el`, `$`, almacenamiento, hora, tamaño, deslizar, visor) | `sendo.html` y `biblioteca.html` | P: compartirlos exige un `.js` común servido por una ruta nueva; se hará cuando se toque el visor |
| Paleta de colores, tipos de archivo, regex de id | Kotlin y JS | D: no hay forma de compartir sin generar código; se documenta |
| Cámara/escáner QR | `MainActivity.kt:281-311` y `601-635` | P (sin pruebas de app) |
| Construcción de notificaciones de servicio | `TransferService.kt:80-128`, `SharingService.kt:48-103` | P (sin pruebas de app) |
| `startSharing` / `takeOver` | `SendoApplication.kt:418-450` | U (con el arreglo P1) |
