<div align="center">

# sendo

**Share files and chat with the people around you. No internet, no accounts, no trace.**

Your Android phone becomes a tiny local server: it creates its own Wi-Fi (or uses the one you are on),
and everyone else joins with a QR code from any browser. Nothing to install on their side, iPhone included.

[![Latest release](https://img.shields.io/github/v/release/verdux0/Sendo?include_prereleases&label=release&color=4fe08a)](https://github.com/verdux0/Sendo/releases)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-4fe08a?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose%20%2B%20Ktor-7f52ff?logo=kotlin&logoColor=white)
![No internet](https://img.shields.io/badge/internet-not%20needed-1d3a28)

<img src=".github/assets/hero.png" alt="Sendo: rooms, chat and shared files" width="100%">

</div>

## Why

Festivals, rooftops, trips, basements, the middle of nowhere: places with a lot of people and no signal.
Sendo turns one phone into the meeting point. Everyone joins the same local network, picks a nickname
and starts chatting and swapping photos, music and documents at Wi-Fi speed, without mobile data and
without anything leaving the room.

<div align="center">
<img src=".github/assets/demo.gif" alt="Chatting and swiping to the room's files" width="300">
</div>

## Features

| | |
| --- | --- |
| 💬 **IRC-style rooms** | Every room is a chat plus a file library. Whoever creates a room owns it: topic, capacity, moderators, kick, ban, close. |
| 📁 **Shared libraries** | Photo thumbnails, filters, search, «Download all» as a ZIP. Visitors can upload too, if you allow it. Your own files are served straight from your phone, never copied. |
| 🔒 **Private rooms** | `/private yes` hides a room; `/invite` shows a QR that lets someone in. Rooms can also be shared over a QR. |
| 🕵️ **Nothing is stored** | Just a nickname: no sign-up, no email, no analytics. Chat history lives only in memory (last 100 messages per room) and vanishes when the room closes. |
| 📡 **Works offline** | Local-only hotspot, the current Wi-Fi or a router with access points. The server listens only on the local network. |
| 🌉 **Bridge between networks** | Two nearby hosts can join their chats over Bluetooth LE, end-to-end encrypted (AES-256-GCM). Only text crosses; private rooms never do. |
| 🧭 **Several servers, one network** | Other Sendo servers on the same Wi-Fi show up automatically, and your nickname travels with you. |
| 📷 **Live QR scanner** | Point the camera and you are in. Gallery import and paste-a-link work too. |
| 🛠️ **Diagnostics** | Signal strength, «find a better access point» and a built-in speed test. |
| 🌍 **English and Spanish** | Follows the phone's language, and each visitor's browser language. |

## Screenshots

<div align="center">
<img src=".github/assets/rooms.png" alt="Room list" width="23%">
<img src=".github/assets/chat.png" alt="Chat" width="23%">
<img src=".github/assets/files.png" alt="Room files" width="23%">
<img src=".github/assets/create.png" alt="Create a room" width="23%">
</div>

## How it works

1. **Create.** Pick a name for your server and where it runs: your own network (the phone becomes the
   Wi-Fi) or the Wi-Fi you are already on.
2. **Share the QR.** The first QR joins the Wi-Fi, the second one opens Sendo in the browser.
3. **Talk and share.** Rooms, private messages (`/msg`), actions (`/me`), files per room. Swipe between
   *Chat* and *Files*. Type `/commands` anywhere for the full list.

When you stop the server, the network, the chat and every visitor upload are gone.

## Download

Grab the APK from [**Releases**](https://github.com/verdux0/Sendo/releases). Android 8.0 or newer.

> Since 1.5.0 builds are signed with the project's own key. If you installed an older version,
> uninstall it once before installing the new one; after that, updates install on top.

## Build from source

```bash
./gradlew lint testDebugUnitTest assembleDebug   # JDK 17 + Android SDK (compileSdk 37)
ktlint "**/*.kt" "**/*.kts"                      # ktlint 1.8.0, also run by CI
```

The debug APK ends up in `app/build/outputs/apk/debug/`. CI builds every pull request and publishes a
release when a new note lands in [`docs/releases/`](docs/releases/).

### Architecture

```
app  →  core:session  →  core:network · core:server · core:chat · core:qr · core:data
```

| Module | Responsibility |
| --- | --- |
| `app` | Jetpack Compose UI (Material 3). Only observes state. |
| `core:session` | Owns a sharing session: foreground service, state machine, rooms and bridge. |
| `core:network` | Local-only hotspot, same-Wi-Fi mode, interface/IP detection, NSD discovery, Bluetooth bridge. |
| `core:server` | Ktor CIO server: file routes with HTTP ranges, uploads, WebSocket chat, web pages. |
| `core:chat` | Rooms, nickname passes, roles, moderation and the #ayuda help bot. Pure Kotlin. |
| `core:qr` | Wi-Fi and link QR codes (ZXing), QR reading from camera frames and photos. |
| `core:data` | Settings (DataStore). |

The web client is plain HTML and JavaScript served from `core/server/src/main/resources/web`, with no
external dependencies; everything other people send is rendered with `textContent`.

### Principles

- No external network and no analytics. The server binds only to the local interface, never `0.0.0.0`.
- Your files are streamed from `content://` URIs, never copied. Only visitor uploads are stored, in
  the app's private folder, with size limits, and deleted when you stop.
- Hotspot, server and notification are always torn down together.

## Release notes

See [`docs/releases/`](docs/releases/) for what changed in each version.
