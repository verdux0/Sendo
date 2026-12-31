# Registro de cobertura

Cada archivo de `src/main` y quién lo revisó. Ronda 1 = auditoría por módulos (cuatro agentes);
ronda 2 = auditoría transversal (descubrimiento y conexión; estados y ciclo de vida; resto de
responsabilidades). Lo que la ronda 2 no toca se cubre con la ronda 1 de su módulo.

| Módulo | Líneas | Archivo | Ronda 1 | Ronda 2 |
|---|---:|---|---|---|
| app | 1016 | `kotlin/io/github/verdux0/sendo/SendScreen.kt` | app | — |
| app | 920 | `kotlin/io/github/verdux0/sendo/MainActivity.kt` | app | descubrimiento, estados |
| app | 648 | `kotlin/io/github/verdux0/sendo/SendoApplication.kt` | app | descubrimiento, estados |
| app | 410 | `kotlin/io/github/verdux0/sendo/HomeScreen.kt` | app | — |
| app | 383 | `kotlin/io/github/verdux0/sendo/SettingsSections.kt` | app | — |
| app | 269 | `kotlin/io/github/verdux0/sendo/ChatWebScreen.kt` | app | — |
| app | 256 | `kotlin/io/github/verdux0/sendo/LiveQrScanner.kt` | app | — |
| app | 243 | `kotlin/io/github/verdux0/sendo/SettingsScreen.kt` | app | — |
| app | 202 | `kotlin/io/github/verdux0/sendo/TransferService.kt` | app | estados, responsabilidades |
| app | 174 | `kotlin/io/github/verdux0/sendo/SendoArt.kt` | app | — |
| app | 167 | `kotlin/io/github/verdux0/sendo/ReferenceSharing.kt` | app | estados, responsabilidades |
| app | 137 | `kotlin/io/github/verdux0/sendo/NearbyContent.kt` | app | descubrimiento |
| app | 133 | `kotlin/io/github/verdux0/sendo/Diagnostics.kt` | app | — |
| app | 130 | `kotlin/io/github/verdux0/sendo/WifiSignal.kt` | app | — |
| app | 122 | `kotlin/io/github/verdux0/sendo/SharingService.kt` | app | estados, responsabilidades |
| app | 122 | `kotlin/io/github/verdux0/sendo/SharedHistory.kt` | app | estados, responsabilidades |
| app | 114 | `AndroidManifest.xml` | app | — |
| app | 77 | `kotlin/io/github/verdux0/sendo/WifiJoiner.kt` | app | descubrimiento |
| app | 71 | `kotlin/io/github/verdux0/sendo/SendoTheme.kt` | app | — |
| app | 57 | `kotlin/io/github/verdux0/sendo/HotspotPermissions.kt` | app | — |
| app | 45 | `kotlin/io/github/verdux0/sendo/QrPhoto.kt` | app | — |
| app | 44 | `kotlin/io/github/verdux0/sendo/BridgeCaps.kt` | app | — |
| app | 32 | `kotlin/io/github/verdux0/sendo/WifiHints.kt` | app | — |
| app | 23 | `kotlin/io/github/verdux0/sendo/ConfirmDialog.kt` | app | — |
| app | 9 | `kotlin/io/github/verdux0/sendo/BuildConfigInfo.kt` | app | — |
| app | 7 | `kotlin/io/github/verdux0/sendo/NearbyServer.kt` | app | descubrimiento |
| core/chat | 1090 | `kotlin/io/github/verdux0/sendo/core/chat/ChatHub.kt` | chat/web | responsabilidades |
| core/chat | 316 | `kotlin/io/github/verdux0/sendo/core/chat/Protocol.kt` | chat/web | responsabilidades |
| core/chat | 100 | `kotlin/io/github/verdux0/sendo/core/chat/Names.kt` | chat/web | responsabilidades |
| core/chat | 56 | `kotlin/io/github/verdux0/sendo/core/chat/HelpBot.kt` | chat/web | responsabilidades |
| core/data | 83 | `kotlin/io/github/verdux0/sendo/core/data/ProfileStore.kt` | sesión/red | estados, responsabilidades |
| core/data | 42 | `kotlin/io/github/verdux0/sendo/core/data/NetworkSettingsStore.kt` | sesión/red | estados, responsabilidades |
| core/data | 10 | `kotlin/io/github/verdux0/sendo/core/data/Defaults.kt` | sesión/red | responsabilidades |
| core/data | 7 | `kotlin/io/github/verdux0/sendo/core/data/AppSettings.kt` | sesión/red | responsabilidades |
| core/network | 204 | `kotlin/io/github/verdux0/sendo/core/network/NearbyTransport.kt` | sesión/red | descubrimiento |
| core/network | 196 | `kotlin/io/github/verdux0/sendo/core/network/LocalName.kt` | sesión/red | — |
| core/network | 192 | `kotlin/io/github/verdux0/sendo/core/network/LocalOnlyHotspotSource.kt` | sesión/red | — |
| core/network | 170 | `kotlin/io/github/verdux0/sendo/core/network/NsdDiscovery.kt` | sesión/red | descubrimiento |
| core/network | 157 | `kotlin/io/github/verdux0/sendo/core/network/BleBridgeTransport.kt` | sesión/red | descubrimiento |
| core/network | 155 | `kotlin/io/github/verdux0/sendo/core/network/SubnetProbe.kt` | sesión/red | descubrimiento |
| core/network | 148 | `kotlin/io/github/verdux0/sendo/core/network/BridgeWire.kt` | sesión/red | — |
| core/network | 104 | `kotlin/io/github/verdux0/sendo/core/network/HotspotCredentials.kt` | sesión/red | — |
| core/network | 96 | `kotlin/io/github/verdux0/sendo/core/network/Discovery.kt` | sesión/red | descubrimiento |
| core/network | 74 | `kotlin/io/github/verdux0/sendo/core/network/InterfaceResolver.kt` | sesión/red | — |
| core/network | 69 | `kotlin/io/github/verdux0/sendo/core/network/NearbyWire.kt` | sesión/red | descubrimiento |
| core/network | 65 | `kotlin/io/github/verdux0/sendo/core/network/LocalNetwork.kt` | sesión/red | — |
| core/network | 48 | `kotlin/io/github/verdux0/sendo/core/network/NetWatch.kt` | sesión/red | descubrimiento |
| core/network | 40 | `kotlin/io/github/verdux0/sendo/core/network/NetworkFingerprint.kt` | sesión/red | — |
| core/network | 40 | `kotlin/io/github/verdux0/sendo/core/network/BridgeTransport.kt` | sesión/red | — |
| core/network | 25 | `kotlin/io/github/verdux0/sendo/core/network/SameWifiSource.kt` | sesión/red | — |
| core/network | 10 | `kotlin/io/github/verdux0/sendo/core/network/HotspotText.kt` | sesión/red | — |
| core/qr | 107 | `kotlin/io/github/verdux0/sendo/core/qr/JoinTarget.kt` | sesión/red | descubrimiento |
| core/qr | 49 | `kotlin/io/github/verdux0/sendo/core/qr/QrReader.kt` | sesión/red | — |
| core/qr | 30 | `kotlin/io/github/verdux0/sendo/core/qr/QrMatrix.kt` | sesión/red | — |
| core/qr | 25 | `kotlin/io/github/verdux0/sendo/core/qr/WifiQr.kt` | sesión/red | — |
| core/qr | 19 | `kotlin/io/github/verdux0/sendo/core/qr/QrSvg.kt` | sesión/red | — |
| core/server | 1536 | `resources/web/sendo.html` | servidor | descubrimiento, responsabilidades |
| core/server | 759 | `resources/web/biblioteca.html` | servidor | responsabilidades |
| core/server | 355 | `kotlin/io/github/verdux0/sendo/core/server/TransferRoutes.kt` | servidor | responsabilidades |
| core/server | 222 | `kotlin/io/github/verdux0/sendo/core/server/References.kt` | servidor | responsabilidades |
| core/server | 210 | `resources/web/i18n.js` | servidor | responsabilidades |
| core/server | 166 | `kotlin/io/github/verdux0/sendo/core/server/Uploads.kt` | servidor | responsabilidades |
| core/server | 161 | `kotlin/io/github/verdux0/sendo/core/server/ReferenceRoutes.kt` | servidor | responsabilidades |
| core/server | 137 | `kotlin/io/github/verdux0/sendo/core/server/ServedFileContent.kt` | servidor | responsabilidades |
| core/server | 124 | `kotlin/io/github/verdux0/sendo/core/server/SharedLibrary.kt` | servidor | responsabilidades |
| core/server | 109 | `kotlin/io/github/verdux0/sendo/core/server/Thumbnails.kt` | servidor | responsabilidades |
| core/server | 108 | `kotlin/io/github/verdux0/sendo/core/server/ReceptorPage.kt` | servidor | responsabilidades |
| core/server | 107 | `resources/web/ayuda-lento.html` | servidor | responsabilidades |
| core/server | 90 | `resources/web/ayuda-salas.html` | servidor | responsabilidades |
| core/server | 80 | `kotlin/io/github/verdux0/sendo/core/server/ContentUriFile.kt` | servidor | responsabilidades |
| core/server | 78 | `kotlin/io/github/verdux0/sendo/core/server/KtorTransferServer.kt` | servidor | responsabilidades |
| core/server | 78 | `kotlin/io/github/verdux0/sendo/core/server/DirectFileServer.kt` | servidor | responsabilidades |
| core/server | 75 | `kotlin/io/github/verdux0/sendo/core/server/ServerExtras.kt` | servidor | responsabilidades |
| core/server | 67 | `kotlin/io/github/verdux0/sendo/core/server/ChatRoutes.kt` | servidor | responsabilidades |
| core/server | 66 | `kotlin/io/github/verdux0/sendo/core/server/TransferServer.kt` | servidor | responsabilidades |
| core/server | 50 | `kotlin/io/github/verdux0/sendo/core/server/Common.kt` | servidor | responsabilidades |
| core/server | 49 | `kotlin/io/github/verdux0/sendo/core/server/ShareRegistry.kt` | servidor | responsabilidades |
| core/server | 48 | `resources/web/ayuda-unirse.html` | servidor | responsabilidades |
| core/server | 48 | `kotlin/io/github/verdux0/sendo/core/server/LocalOrigin.kt` | servidor | responsabilidades |
| core/server | 48 | `kotlin/io/github/verdux0/sendo/core/server/ChatPages.kt` | servidor | responsabilidades |
| core/server | 42 | `kotlin/io/github/verdux0/sendo/core/server/ZipWriter.kt` | servidor | responsabilidades |
| core/server | 39 | `kotlin/io/github/verdux0/sendo/core/server/FileNames.kt` | servidor | responsabilidades |
| core/server | 35 | `kotlin/io/github/verdux0/sendo/core/server/SpeedTest.kt` | servidor | responsabilidades |
| core/server | 15 | `kotlin/io/github/verdux0/sendo/core/server/WebI18n.kt` | servidor | responsabilidades |
| core/session | 750 | `kotlin/io/github/verdux0/sendo/core/session/SendSession.kt` | sesión/red | estados |
| core/session | 367 | `kotlin/io/github/verdux0/sendo/core/session/Relay.kt` | sesión/red | descubrimiento |
| core/session | 254 | `kotlin/io/github/verdux0/sendo/core/session/ReferenceClient.kt` | sesión/red | descubrimiento |
| core/session | 145 | `kotlin/io/github/verdux0/sendo/core/session/BridgeLinks.kt` | sesión/red | descubrimiento |
| core/session | 130 | `kotlin/io/github/verdux0/sendo/core/session/ChatRooms.kt` | sesión/red | estados, responsabilidades |
| core/session | 64 | `kotlin/io/github/verdux0/sendo/core/session/SessionState.kt` | sesión/red | estados |
| core/session | 38 | `kotlin/io/github/verdux0/sendo/core/session/NetworkDirectory.kt` | sesión/red | descubrimiento |
| core/session | 34 | `kotlin/io/github/verdux0/sendo/core/session/SessionReducer.kt` | sesión/red | estados |
| core/session | 15 | `kotlin/io/github/verdux0/sendo/core/session/Attempt.kt` | sesión/red | — |
