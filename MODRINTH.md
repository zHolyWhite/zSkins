![Paper](https://img.shields.io/badge/Paper-1.20.1%20%7C%201.21.1%20%7C%2026.3-2f6feb?style=flat-square)
![Languages](https://img.shields.io/badge/languages-English%20%7C%20Espa%C3%B1ol-555?style=flat-square)

# zSkins

zSkins lets players on offline-mode servers wear the skin they want. They type `/skin` followed by a premium player's name or a link, and a few seconds later they're wearing it. Every skin is also kept as a plain PNG on your server, so you can always see, replace or back them up.

I made it for my own server because I wanted something simple: no database and no extra setup, just one command that works for every player.

---

## What it does

**Takes skins from almost anywhere.** A premium name (`/skin Notch`), a NameMC skin or profile, a Skindex page, or any direct link to a `.png`. Paste the link as it is and zSkins finds the image.

**Keeps one file per player.** Each player has `skins/<Name>.png`. When they change their skin, only the image is replaced and the file name stays the same. As an admin, you can also drop a PNG in that folder yourself and apply it with `/zskins update <player>`.

**Remembers old skins.** `/skins` opens a menu that shows every skin the player has worn. One click puts an old skin back on right away, with no waiting. Players can mark favorites so they're never removed from the list.

**Doesn't get in the way.** The skin is applied while the player is logging in, so they spawn already wearing it, with no flicker and no relog. All downloads and uploads happen off the main thread. Each image is only processed once, even if fifty players use the same skin.

**Has a cooldown you control.** Set it in `config.yml` or change it in game with `/zskins cooldown <seconds>`. If a change fails, for example because of a broken link, the player doesn't lose their cooldown.

**Gets the arms right.** Slim and classic arms are detected from the image. If you want a specific one, add it at the end: `/skin <link> slim`.

**Speaks English and Spanish.** Every message lives in a language file you can edit, with colors and gradients (MiniMessage format).

**Works on networks.** Install it on each Paper server behind Velocity or BungeeCord, point them all to the same folder, and players keep their skin when they switch servers.

---

## Getting started

1. Download the jar for your server version:
   - Paper 26.3: `zSkins-x.x.x-mc26.3.jar` (Java 25)
   - Paper 1.21.1: `zSkins-x.x.x-mc1.21.1.jar` (Java 21)
   - Paper 1.20.1: `zSkins-x.x.x-mc1.20.1.jar` (Java 17)
   - Spigot or Arclight 1.20.1: `zSkins-x.x.x-mc1.20.1-spigot.jar` (Java 17)
2. Put it in `plugins/` and restart the server.
3. Your players can now use `/skin <name or link>`.

Optional extras:
- Set `language: es` in `config.yml` for Spanish.
- Get a free key at [account.mineskin.org](https://account.mineskin.org/keys) and paste it into `mineskin-api-key`. You don't need it, but it lets more new skins be processed per minute, which helps on busy servers.

---

## Commands

**For players**

| Command | What it does |
|---|---|
| `/skin` or `/skins` | Opens the skins menu |
| `/skin <name or link>` | Changes your skin |
| `/skin <link> slim` or `classic` | Changes your skin with a specific arm type |
| `/skin <player>` | Copies the skin another player has on this server |
| `/skin update` | Applies the PNG an admin left for you |
| `/skin clear` | Goes back to the default skin |
| `/skin help` | Shows how to use it |

**For admins**

| Command | What it does |
|---|---|
| `/zskins set <player> <name or link>` | Changes someone else's skin |
| `/zskins update <player>` | Applies `skins/<player>.png` again |
| `/zskins clear <player>` | Removes someone's skin |
| `/zskins info <player>` | Shows the file, arms, source, date and cooldown |
| `/zskins cooldown <seconds>` | Changes the cooldown without restarting |
| `/zskins reload` | Reloads the config and messages |

**Permissions**

| Permission | Given to | Allows |
|---|---|---|
| `zskins.use` | everyone | `/skin` and `/skins` |
| `zskins.admin` | operators | `/zskins` and update notices |
| `zskins.bypass.cooldown` | operators | Changing skins without waiting |

---

## Configuration

```yaml
language: en              # en or es, or add your own file in lang/
cooldown-seconds: 300     # time between skin changes, per player
history-size: 18          # skins kept in each player's menu (favorites don't count)
join-hint: true           # tells players without a skin how to get one
mineskin-api-key: ""      # optional
storage-folder: ""        # shared folder for Velocity/BungeeCord networks
update-checker: true      # lets admins know when a new version is out
```

---

## How it works

Minecraft only shows skins that Mojang has signed, so a server can't just send a PNG to players. When a skin comes from a premium player, zSkins copies it straight from Mojang, already signed. When it comes from a link or a file, zSkins sends it to [MineSkin](https://mineskin.org), a free service that signs it. Either way, the final image is saved on your server:

```
plugins/zSkins/
├── skins/<Name>.png      the skin each player is wearing
├── library/<hash>.png    every skin used so far (this is what the menu shows)
├── cache/<hash>.json     the signatures, so no image is signed twice
└── players/<Name>.json   each player's history and favorites
```

---

## Velocity and BungeeCord

Install zSkins on every Paper server, not on the proxy. Then set `storage-folder` to the same absolute path on all of them, for example `/srv/network/zskins`. Players keep their skin when they move between servers, and each image is only signed once for the whole network.

---

## Questions

**Does it work on online-mode servers?**
It's made for offline mode. On online-mode servers players already have their own Mojang skin.

**A NameMC or Skindex link didn't work.**
Some sites block automatic downloads from time to time. Try the direct download link of the `.png`, or the name of a premium player who uses that skin.

**Do I need a MineSkin key?**
No. Without one everything works, but fewer new skins can be processed per minute.

**I found a bug or have an idea.**
Open an issue on [GitHub](https://github.com/zHolyWhite/zSkins).

---

<details>
<summary><b>Español</b></summary>

zSkins permite que los jugadores de servidores en modo offline usen la skin que quieran. Escriben `/skin` seguido del nombre de un jugador premium o de un enlace, y a los pocos segundos ya la llevan puesta. Cada skin también se guarda como un PNG en tu servidor, así que siempre puedes verlas, cambiarlas o respaldarlas.

- Acepta nombres premium, enlaces de NameMC (skins o perfiles), de Skindex o cualquier enlace directo a un `.png`.
- Cada jugador tiene su archivo `skins/<Nombre>.png`. Al cambiar de skin solo se reemplaza la imagen, y los admins pueden colocar archivos a mano.
- `/skins` abre un menú con todas las skins que usó el jugador. Con un clic vuelve a ponérsela, y puede marcar sus favoritas.
- La skin se aplica mientras el jugador entra, así que aparece ya con ella puesta, sin parpadeos.
- El cooldown se configura en `config.yml` o con `/zskins cooldown <segundos>`.
- Viene en español e inglés: pon `language: es` en `config.yml`.
- Funciona en redes con Velocity o BungeeCord usando una carpeta compartida.

Descarga el jar de tu versión (26.3, 1.21.1 o 1.20.1), ponlo en `plugins/` y reinicia el servidor.

</details>
