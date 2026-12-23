# zSkins

Skins for **offline-mode** Paper, Spigot and Arclight servers. Every player gets their own PNG on the server, and it works behind Velocity and BungeeCord.

*[Español más abajo](#español)*

## Features

- **`/skin <anything>`**: a premium name (`/skin Notch`), a NameMC skin or profile link, a Skindex link, or a direct `.png` link.
- **One PNG per player** in `skins/<ExactName>.png`. Changing a skin only replaces the image, never the file name. Admins can drop files there by hand.
- **`/skins` menu**: every skin a player has worn, shown as heads. Click to wear one again instantly, mark favorites, remove old ones.
- **Applied before joining**: the skin is on the profile before the player spawns, so there's no flicker and no extra packets.
- **Light on the CPU**: all network work runs off the main thread, each image is signed only once (SHA-256 cache), and a configurable cooldown limits changes.
- **Slim and classic arms** detected from the image, or forced with `/skin <link> slim`.
- **English and Spanish**, with every message editable (MiniMessage: colors, gradients, clickable text).
- **Update notices** for admins when a new version is on Modrinth.
- **Proxy ready**: point every backend at the same `storage-folder` and skins follow players across servers.

## How it works

Minecraft only shows skins signed by Mojang. zSkins signs custom images with [MineSkin](https://mineskin.org) and copies premium skins straight from Mojang. Then it saves the PNG on your server, so you always keep the original files.

## Commands

| Command | Permission | Description |
|---|---|---|
| `/skin` or `/skins` | `zskins.use` (everyone) | Open the skins menu |
| `/skin <name or link> [slim\|classic]` | `zskins.use` | Change your skin |
| `/skin update` | `zskins.use` | Reload the PNG an admin left for you |
| `/skin clear` | `zskins.use` | Go back to the default skin |
| `/skin help` | `zskins.use` | Show the help |
| `/zskins set <player> <name or link>` | `zskins.admin` (op) | Change someone's skin |
| `/zskins update\|clear\|info <player>` | `zskins.admin` | Manage a player's skin |
| `/zskins cooldown <seconds>` | `zskins.admin` | Change the cooldown in game |
| `/zskins reload` | `zskins.admin` | Reload config and messages |
| — | `zskins.bypass.cooldown` (op) | No cooldown |

## Installation

1. Requires **Paper, Spigot or Arclight 1.20.1** and **Java 17** (there are separate builds for Paper 1.20.1, 1.21.1 and 26.3).
2. Put `zSkins.jar` in `plugins/` and restart.
3. Optional: get a free key at [account.mineskin.org](https://account.mineskin.org/keys) and set `mineskin-api-key` in `config.yml` for more skins per minute.
4. Set `language: es` for Spanish.

**Velocity/BungeeCord**: install it on every backend server (not on the proxy) and set the same absolute `storage-folder` on all of them.

## Files

```
plugins/zSkins/
├── config.yml
├── lang/messages_en.yml, messages_es.yml
├── skins/<Name>.png      ← the skin each player wears
├── library/<hash>.png    ← every skin ever used (for the menu)
├── cache/<hash>.json     ← Mojang signatures
└── players/<Name>.json   ← each player's history and favorites
```

## Code

Every class starts with a comment explaining what it does. Start with `ZSkins.java` and follow from there:

| Class | Role |
|---|---|
| `ZSkins` | Entry point: startup, login skins, cooldown |
| `SkinCommands` | `/skin` and `/zskins` |
| `SkinService` | Reads, signs, saves and applies skins |
| `MineSkinClient` | Talks to the MineSkin API |
| `SkinHistory` | Each player's saved skins and favorites |
| `PlayerProfiles` | Minecraft internals (in `src/nms`): puts the skin on a player and refreshes them |
| `SkinMenu` | The `/skins` menu |
| `Messages` | Language files (MiniMessage) |
| `UpdateChecker` | New version notices from Modrinth |
| `SkinException` | Errors shown to players in their language |

## Building

```
./gradlew build      # jar in build/libs/ (needs Java 21 to run Gradle; the first build takes a few minutes)
./gradlew runServer  # test server with the plugin
```

---

## Español

Skins para servidores Paper, Spigot y Arclight en **modo offline**. Cada jugador tiene su propio PNG en el servidor, y funciona detrás de Velocity y BungeeCord.

- **`/skin <lo que sea>`**: un nombre premium (`/skin Notch`), un enlace de NameMC (skin o perfil), de Skindex o un `.png` directo.
- **Un PNG por jugador** en `skins/<NombreExacto>.png`. Al cambiar de skin solo se reemplaza la imagen, nunca el nombre del archivo. Los admins pueden colocar archivos a mano.
- **Menú `/skins`** con todas las skins que usó el jugador: un clic para volver a ponérsela, favoritas y borrar las viejas.
- **Se aplica antes de entrar**: no parpadea ni manda paquetes de más.
- **Liviano para la CPU**: la red va fuera del hilo principal, cada imagen se firma una sola vez y hay un cooldown configurable.
- **Brazos finos o clásicos** detectados solos, o forzados con `/skin <enlace> slim`.
- **Español e inglés**, con todos los mensajes editables (MiniMessage).
- **Aviso de versiones nuevas** desde Modrinth para los admins.

Dentro del código, cada clase empieza con un comentario que explica qué hace (ver la tabla de la sección *Code*).

Instalación: Paper, Spigot o Arclight 1.20.1 y Java 17 (hay otras versiones para Paper 1.20.1, 1.21.1 y 26.3), el jar en `plugins/`, y `language: es` en `config.yml`. En redes con proxy, instálalo en cada servidor con la misma ruta absoluta en `storage-folder`.
