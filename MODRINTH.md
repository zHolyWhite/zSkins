![Paper](https://img.shields.io/badge/Paper-1.21.1%20%7C%2026.3-2f6feb?style=for-the-badge)
![Offline mode](https://img.shields.io/badge/offline--mode-ready-2ea043?style=for-the-badge)
![Velocity / BungeeCord](https://img.shields.io/badge/Velocity%20%2F%20BungeeCord-supported-8957e5?style=for-the-badge)
![Languages](https://img.shields.io/badge/lang-EN%20%7C%20ES-d29922?style=for-the-badge)

# 🎨 OfflineSkins

**Real skins for offline-mode servers. One command, any source, zero lag.**

Your players type `/skin Notch` or paste a NameMC link and they're wearing it a few seconds later. No accounts, no extra plugins, and every skin is kept as a PNG on **your** server.

---

## ✨ Why OfflineSkins?

| | |
|---|---|
| 🔗 **Any source** | Premium names, **NameMC** skins and profiles, **Skindex** pages or any direct `.png` link. Just paste it. |
| 🗂️ **Your files, your server** | Every player has `skins/<Name>.png`. Admins can drop a skin in by hand. Changing it only replaces the image, never the file name. |
| 🖼️ **Skins menu** | `/skins` shows every skin a player has worn as heads. Click to wear one again **instantly**, ★ favorite the best ones. |
| ⚡ **Zero lag** | Skins are applied *before* the player spawns: no flicker, no re-join. Every network call runs off the main thread. |
| 🧠 **Signs each image once** | Images are cached by SHA-256. A skin used by 50 players is uploaded **once**. |
| ⏱️ **Anti-spam cooldown** | Configurable in `config.yml` or in game with `/offlineskins cooldown`. A failed attempt doesn't cost the player their cooldown. |
| 💪 **Slim or classic arms** | Detected from the image, or forced with `/skin <link> slim`. |
| 🌍 **Fully translatable** | English and Spanish included. Every message uses MiniMessage: gradients, hover, click. |
| 🌐 **Network ready** | Install it on each Paper backend, point them at one shared folder and skins follow players everywhere. |
| 🔔 **Update notices** | Admins get a clickable message when a new version is out for *their* Minecraft version. |

---

## 🚀 Getting started

1. Drop the jar for your version in `plugins/` and restart:
   - **Paper 26.3** → `OfflineSkins-x.x.x-mc26.3.jar` (Java 25)
   - **Paper 1.21.1** → `OfflineSkins-x.x.x-mc1.21.1.jar` (Java 21)
2. Players type `/skin <premium name or link>`. That's it.
3. *(Optional)* Get a free key at [account.mineskin.org](https://account.mineskin.org/keys) and paste it in `mineskin-api-key` for more skins per minute.
4. *(Optional)* Set `language: es` for Spanish.

---

## 💬 Commands

### Players
| Command | What it does |
|---|---|
| `/skin` · `/skins` | Open the skins menu |
| `/skin <name or link>` | Wear a skin (premium name, NameMC, Skindex, `.png`) |
| `/skin <link> slim\|classic` | Force thin or classic arms |
| `/skin <online player>` | Copy the skin another player wears on this server |
| `/skin update` | Reload the PNG an admin left for you |
| `/skin clear` | Back to the default skin |
| `/skin help` | Show the help |

### Admins
| Command | What it does |
|---|---|
| `/offlineskins set <player> <name or link>` | Change someone's skin |
| `/offlineskins update <player>` | Re-apply `skins/<player>.png` |
| `/offlineskins clear <player>` | Remove someone's skin |
| `/offlineskins info <player>` | File, arms, source, date and cooldown |
| `/offlineskins cooldown <seconds>` | Change the cooldown live |
| `/offlineskins reload` | Reload config and messages |

### Permissions
| Permission | Default | |
|---|---|---|
| `offlineskins.use` | everyone | `/skin`, `/skins` |
| `offlineskins.admin` | op | `/offlineskins` and update notices |
| `offlineskins.bypass.cooldown` | op | No cooldown |

---

## ⚙️ Configuration

```yaml
language: en              # en | es (or add your own file in lang/)
cooldown-seconds: 300     # between skin changes, per player
history-size: 18          # skins kept in the /skins menu (favorites never expire)
join-hint: true           # tell players without a skin how to get one
mineskin-api-key: ""      # optional, more skins per minute
storage-folder: ""        # shared absolute path for Velocity/BungeeCord networks
update-checker: true
```

---

## 🛠️ How does it work?

Minecraft only renders skins signed by Mojang. For custom images OfflineSkins asks [MineSkin](https://mineskin.org) to sign them. Premium skins are copied straight from Mojang, already signed. Either way the final PNG is downloaded from Mojang's servers and stored on yours:

```
plugins/OfflineSkins/
├── skins/<Name>.png      ← what each player wears
├── library/<hash>.png    ← every skin ever used (powers the menu)
├── cache/<hash>.json     ← Mojang signatures, so nothing is signed twice
└── players/<Name>.json   ← history & favorites
```

<details>
<summary><b>🌐 Velocity / BungeeCord setup</b></summary>

Install OfflineSkins on **every Paper backend**, not on the proxy. Then set the same absolute `storage-folder` on all of them, for example `/srv/network/offlineskins`. Players keep their skin when they switch servers, and a skin is only signed once for the whole network.

</details>

<details>
<summary><b>❓ FAQ</b></summary>

**Does it work on online-mode servers?**
It's built for offline mode. Online-mode players already have their Mojang skin.

**Coming from KZSSkins?**
Your `plugins/KZSSkins` folder is moved to `plugins/OfflineSkins` automatically, skins included.

**A NameMC/Skindex link failed.**
Some sites block automated downloads. Use the direct `.png` download link or the premium player's name instead.

**Is a MineSkin key required?**
No. It only raises how many new skins can be signed per minute.

</details>

<details>
<summary><b>🇪🇸 Español</b></summary>

**Skins reales para servidores en modo offline.** Tus jugadores escriben `/skin Notch` o pegan un enlace de NameMC y en segundos la llevan puesta.

- 🔗 Nombres premium, **NameMC**, **Skindex** o cualquier enlace a un `.png`.
- 🗂️ Cada jugador tiene `skins/<Nombre>.png` en tu servidor, y los admins pueden colocarlas a mano.
- 🖼️ Menú `/skins` con todas las skins usadas: un clic para volver a ponértela, y ★ favoritas.
- ⚡ Se aplica antes de entrar: no parpadea y no consume el hilo principal.
- ⏱️ Cooldown configurable (`config.yml` o `/offlineskins cooldown`).
- 🌍 Español e inglés: pon `language: es`.
- 🌐 Compatible con Velocity y BungeeCord, con una carpeta compartida.

Descarga el jar de tu versión (**26.3** o **1.21.1**), ponlo en `plugins/` y listo.

</details>
