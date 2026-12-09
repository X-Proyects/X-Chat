# Modrinth Changelog

```markdown
🚀 X-Chat v1.5 - Changelog

## ✨ New Features
- **X-API Shared Library Integration**: Fully migrated core subsystems to **X-API (`v1.4-beta`)**, unifying configuration management, dynamic localization, update checking, metrics, Folia/Bukkit schedulers, audio routing, and runtime library loading.
- **Intelligent X-API Auto-Downloader (`XAPIBootstrapper`)**: Automatically downloads `X-API.jar` during `onLoad()` from Modrinth, GitHub Releases, or Spiget with redirect handling and ZIP verification, with an automatic fallback to the internal bundled `lib/X-API.jar` if offline.
- **Interactive Player Names & Profiles**: Added interactive hover tooltips with PlaceholderAPI support (rank `%vault_prefix%`, ping `%player_ping%`, balance) and customizable click actions (`SUGGEST_COMMAND`, `RUN_COMMAND`, `OPEN_URL`, `COPY_TO_CLIPBOARD`).
- **Dynamic Custom Tags (`[item]`, `[pos]`, `[ping]`)**: Added standalone tag configs (`tags/item.yml`, `tags/pos.yml`, `tags/ping.yml`) allowing players to showcase their held item with hover lore, enchantments, and durability, show coordinates, and display latency with dynamic color tiers.
- **Cross-Server Synchronization (Redis & MySQL)**: Full real-time network support with Redis Pub/Sub for global chat, private messages (`/msg`, `/r`), SocialSpy, player ignores, mentions, and server prefix tags, supported by YAML, Redis, or MySQL (async HikariCP) storage.
- **Complete Chat Moderation Suite**: Integrated anti-spam with countdown warnings, anti-caps with lowercase/block actions, regex anti-advertising (IPs & Discord), and smart word censor with `partial` (`w**d`) or `full` (`****`) masking modes.
- **Custom Death Messages & Announcements**: Added `deaths.yml` covering all damage causes (PVP, mobs, fall, lava, void, fire, explosions, magic, projectiles) and `announcements.yml` for automated timed broadcasts with sound effects and cross-server dispatch.
- **Custom Emojis & Auto-Grammar**: Added custom chat emojis (`<3`, `:star:`, `:check:`, `:warning:`) with permission checks and auto-grammar formatting (first-letter capitalization and trailing period insertion).

## ⚡ Improvements
- **Lighter Plugin JAR & Memory Footprint**: Removed duplicated shaded utilities and runtime libraries (`libby-bukkit`, `bstats-bukkit`, `ConfigManager`, `LanguageManager`, `SchedulerUtil`), delegating runtime loading directly to X-API.
- **Adventure 4.17.0 Modern Pipeline**: Upgraded to Adventure 4.17.0 across all text modules, providing native `PaperAudiences` acceleration and graceful Spigot plain-text fallback for interactive components.
- **Comment-Preserving Config Updates**: `/xchat locate` and console `/xchat debug` now update `config.yml` while preserving all comments and formatting intact via `ConfigManager.setValuePreservingComments(...)`.
- **Isolated Debug Logger Context**: Migrated to per-plugin debug context (`XAPI.createDebugLogger(this, "X-Chat")`) with clean unregistration on disable to prevent console log collisions.
- **In-Memory & Async Disk Chat History**: Chat logger (`/history`, `/chatlog`) stores recent history in memory with scheduled asynchronous flushes to disk to eliminate main-thread lag.
- **Friendly Unknown Command Handling**: Replaces vanilla unknown command errors with customizable helpful messages while automatically ignoring BungeeCord/Velocity proxy commands (`server`, `lobby`, `hub`, `glist`, etc.).

## 🐛 Error Fixes
- **Minecraft 1.21.3+ Modern Sound Mappings**: Replaced all direct `Sound.valueOf(...)` calls in mentions, broadcasts, and announcements with `SoundUtil.play(...)`, fixing `IncompatibleClassChangeError` on modern Paper/Purpur 1.21.3+.
- **Missing X-API Classloader Crashes**: Fixed startup crashes when X-API is missing by switching to `softdepend: [X-API, PlaceholderAPI]` and guarding `onEnable`/`onDisable` with the auto-bootstrapper.
- **Command Namespace Sniffing & Tab-Complete Leaks**: Fixed command discovery exploits by blocking namespaced commands (like `/xchat:xchat`) in `CommandHideListener` while allowing `UnknownCommandListener` to handle execution.
- **Unresolved PlaceholderAPI Strings**: Added `unresolved-placeholders: "remove" | "keep"` setting to prevent raw `%placeholder%` tags from leaking into public chat when expansions are missing.
- **Cross-Server Redis Echo Loops**: Enforced unique server identification in cross-server packets to eliminate recursive self-messaging loops.
- **Color Code Formatting Bleed**: Fixed color formatting spillover when combining legacy color codes (`&`) and modern MiniMessage gradient tags.
```

---

# SpigotMC Changelog (BBCode)

```bbcode
[CENTER][B][SIZE=6][COLOR=#00BFFF]X-Chat v1.5 - CHANGELOG[/COLOR][/SIZE][/B][/CENTER]

[SIZE=4][B][COLOR=#2ecc71]✨ New Features[/COLOR][/B][/SIZE]
[LIST]
[*]✨ [B]X-API Shared Library Integration:[/B] Fully migrated core subsystems to [B]X-API (v1.4-beta)[/B], unifying configuration management, dynamic localization, update checking, metrics, Folia/Bukkit schedulers, and runtime library loading.
[*]✨ [B]Intelligent X-API Auto-Downloader:[/B] Automatically downloads [ICODE]X-API.jar[/ICODE] during [ICODE]onLoad()[/ICODE] from Modrinth, GitHub Releases, or Spiget, with an automatic fallback to the internal bundled [ICODE]lib/X-API.jar[/ICODE] if offline.
[*]✨ [B]Interactive Player Names & Profiles:[/B] Added interactive hover tooltips with PlaceholderAPI support (rank, ping, balance) and customizable click actions ([ICODE]/msg %player_name% [/ICODE]).
[*]✨ [B]Dynamic Custom Tags ([item], [pos], [ping]):[/B] Added standalone tag configs ([ICODE]tags/item.yml[/ICODE], [ICODE]tags/pos.yml[/ICODE], [ICODE]tags/ping.yml[/ICODE]) allowing players to showcase their held item with hover lore and enchantments, show coordinates, and display real-time ping.
[*]✨ [B]Cross-Server Sync (Redis & MySQL):[/B] Full real-time network support with Redis Pub/Sub for global chat, private messages ([ICODE]/msg[/ICODE], [ICODE]/r[/ICODE]), SocialSpy, player ignores, mentions, and server prefix tags, backed by YAML, Redis, or MySQL (async HikariCP) storage.
[*]✨ [B]Complete Chat Moderation Suite:[/B] Integrated anti-spam with delay countdowns, anti-caps with lowercase/block actions, regex anti-advertising (IPs & Discord), and smart word censor with [ICODE]partial[/ICODE] ([ICODE]w**d[/ICODE]) or [ICODE]full[/ICODE] ([ICODE]****[/ICODE]) masking modes.
[*]✨ [B]Custom Death Messages & Announcements:[/B] Added [ICODE]deaths.yml[/ICODE] covering all damage causes (PVP, mobs, fall, lava, void, fire, explosions, magic, projectiles) and [ICODE]announcements.yml[/ICODE] for automated timed broadcasts with sound effects and cross-server dispatch.
[*]✨ [B]Custom Emojis & Auto-Grammar:[/B] Added custom chat emojis ([ICODE]<3[/ICODE], [ICODE]:star:[/ICODE], [ICODE]:check:[/ICODE], [ICODE]:warning:[/ICODE]) with permission checks and auto-grammar formatting (first-letter capitalization and trailing period insertion).
[/LIST]

[SIZE=4][B][COLOR=#f39c12]⚡ Improvements[/COLOR][/B][/SIZE]
[LIST]
[*]⚡ [B]Lighter Plugin JAR & Memory Footprint:[/B] Removed duplicated shaded utilities and runtime libraries ([ICODE]libby-bukkit[/ICODE], [ICODE]bstats-bukkit[/ICODE], [ICODE]ConfigManager[/ICODE], [ICODE]LanguageManager[/ICODE], [ICODE]SchedulerUtil[/ICODE]), delegating runtime loading directly to X-API.
[*]⚡ [B]Adventure 4.17.0 Modern Pipeline:[/B] Upgraded to Adventure 4.17.0 across all text modules, providing native [ICODE]PaperAudiences[/ICODE] acceleration and graceful Spigot plain-text fallback for interactive components.
[*]⚡ [B]Comment-Preserving Config Updates:[/B] [ICODE]/xchat locate[/ICODE] and console [ICODE]/xchat debug[/ICODE] now update [ICODE]config.yml[/ICODE] while preserving all comments and formatting intact via [ICODE]ConfigManager.setValuePreservingComments(...)[/ICODE].
[*]⚡ [B]Isolated Debug Logger Context:[/B] Migrated to per-plugin debug context ([ICODE]XAPI.createDebugLogger(this, "X-Chat")[/ICODE]) with clean unregistration on disable to prevent console log collisions.
[*]⚡ [B]In-Memory & Async Disk Chat History:[/B] Chat logger ([ICODE]/history[/ICODE], [ICODE]/chatlog[/ICODE]) stores recent history in memory with scheduled asynchronous flushes to disk to eliminate main-thread lag.
[*]⚡ [B]Friendly Unknown Command Handling:[/B] Replaces vanilla unknown command errors with customizable helpful messages while automatically ignoring proxy commands ([ICODE]server[/ICODE], [ICODE]lobby[/ICODE], [ICODE]hub[/ICODE], [ICODE]glist[/ICODE], etc.).
[/LIST]

[SIZE=4][B][COLOR=#e74c3c]⚙️ Bug Fixes[/COLOR][/B][/SIZE]
[LIST]
[*]⚙️ [B]Minecraft 1.21.3+ Modern Sound Mappings:[/B] Replaced all direct [ICODE]Sound.valueOf(...)[/ICODE] calls in mentions, broadcasts, and announcements with [ICODE]SoundUtil.play(...)[/ICODE], fixing [ICODE]IncompatibleClassChangeError[/ICODE] on modern Paper/Purpur 1.21.3+.
[*]⚙️ [B]Missing X-API Classloader Crashes:[/B] Fixed startup crashes when X-API is missing by switching to [ICODE]softdepend: [X-API, PlaceholderAPI][/ICODE] and guarding [ICODE]onEnable[/ICODE]/[ICODE]onDisable[/ICODE] with the auto-bootstrapper.
[*]⚙️ [B]Command Namespace Sniffing & Tab-Complete Leaks:[/B] Fixed command discovery exploits by blocking namespaced commands (like [ICODE]/xchat:xchat[/ICODE]) in [ICODE]CommandHideListener[/ICODE] while allowing [ICODE]UnknownCommandListener[/ICODE] to handle execution.
[*]⚙️ [B]Unresolved PlaceholderAPI Strings:[/B] Added [ICODE]unresolved-placeholders: "remove" | "keep"[/ICODE] setting to prevent raw [ICODE]%placeholder%[/ICODE] tags from leaking into public chat when expansions are missing.
[*]⚙️ [B]Cross-Server Redis Echo Loops:[/B] Enforced unique server identification in cross-server packets to eliminate recursive self-messaging loops.
[*]⚙️ [B]Color Code Formatting Bleed:[/B] Fixed color formatting spillover when combining legacy color codes ([ICODE]&[/ICODE]) and modern MiniMessage gradient tags.
[/LIST]
```
