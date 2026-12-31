# Diagramas de ejecución

Funciones con su archivo; líneas aproximadas a fecha de la auditoría.

## 1. Crear un servidor

```mermaid
sequenceDiagram
    participant UI as MainActivity.SendRoute
    participant App as SendoApplication
    participant S as SendSession.start
    participant Net as NetworkSource
    participant Srv as KtorTransferServer
    UI->>App: existingServer() (solo misma Wi-Fi)
    UI->>App: startSharing(files, mode)
    App->>S: start(files, sources, ChatOptions)
    App->>App: startForegroundService(TransferService)
    S->>S: previous?.join()  (la sesión anterior termina antes)
    S->>Net: acquire() con 15 s por fuente
    S->>Srv: start(ip, library, extras)
    S->>S: announce() mDNS/NSD, baliza BLE, BridgeLinks
    S->>S: follow() hasta inactividad, «Detener» o red perdida
    Note over S: finally: announceEnd, rooms.shutdown, server.stop, net.close, library.clear
```

## 2. Entrar en un servidor (visitante)

```mermaid
flowchart LR
    QR[QR / texto / foto] --> P[JoinTarget.parse]
    Near[Cercanos BLE] --> V[visit]
    P -->|enlace| R[openRooms → ChatWebScreen]
    P -->|Wi-Fi| W[joinWifi → WifiJoiner.join]
    V --> W
    W --> E[existingServer ×2: mDNS ‖ SubnetProbe]
    E --> R
    R --> F[followRelay: RelayFollower.run]
```

## 3. Mensaje de chat

```mermaid
sequenceDiagram
    participant Page as sendo.html
    participant WS as ChatRoutes /ws/{token}
    participant Hub as ChatHub
    Page->>WS: {"t":"say","room","text"} (Origin = el propio servidor)
    WS->>Hub: receive → handle
    Hub->>Hub: talk.take() (ritmo) · cleanMessage
    alt empieza por /
        Hub->>Hub: command / moderation
    else
        Hub->>Hub: speak: citedFiles {f:id}, mentioned {@id}
        Hub-->>Page: broadcast msg a la sala
        Hub-->>Hub: relay por el puente (texto plano) si sala enlazada y no privada
    end
```

## 4. Entrada a una sala

```mermaid
flowchart TD
    J[join] --> C{control.take}
    C -->|no| X1[error: vas muy rápido]
    C -->|sí| B{¿bloqueado?}
    B -->|sí| X2[error]
    B -->|no| Pv{¿privada y no la ve?}
    Pv -->|sí| Code{¿código bueno?}
    Code -->|no| X3[error: invitación]
    Code -->|sí| Adm[admitted += pase]
    Pv -->|no| Cap
    Adm --> Cap{¿cabe?}
    Cap -->|no| X4[error: llena]
    Cap -->|sí| OK[joined + historial; aviso a la sala]
```

`kick`/`ban` quitan el pase de `admitted` (desde esta auditoría).

## 5. Archivo pedido desde la página

```mermaid
flowchart LR
    Req["GET /d/{token}/{id}?sala=&inline="] --> T[findShare: token]
    T --> L["roomLibrary(?sala=)  ⚠ sin comprobar pase (S3)"]
    L --> I{¿RemoteFile?}
    I -->|sí| D[redirige al móvil de quien comparte o hace de relé]
    I -->|no| SF[ServedFileContent]
    SF --> H["inline solo imagen/vídeo/audio · nosniff"]
```

## 6. Relevo (el servidor se va y otro móvil sigue)

```mermaid
sequenceDiagram
    participant Old as SendSession (dueño)
    participant Desk as RelayDesk
    participant Heir as App visitante (RelayFollower)
    Heir->>Old: POST /relevo (cada poco)
    Old->>Desk: register(seguidor)
    Old-->>Heir: snapshot del chat + hash
    Note over Old: «Detener»
    Old->>Desk: startHandoff(); espera firstKnows() ≤ 4 s
    Heir->>Heir: takeOver → start(takeover) con el mismo token
    Old-->>Old: announceEnd(moving) a las páginas
    Note over Old,Heir: las páginas buscan /sendo en los siguientes y se mudan
```
