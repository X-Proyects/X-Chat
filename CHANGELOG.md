🚀 X-Chat v1.5 - Changelog

## ✨ New Features
- **X-API Shared Library Integration**: X-Chat now integrates **X-API (`v1.4-beta`)** (`softdepend: [X-API, PlaceholderAPI]`), centralizing config management, language handling, update checking, metrics, Folia/Bukkit scheduling, color utilities, and runtime dependency loading.
- **X-API Auto-Downloader & Offline Fallback**: Added `XAPIBootstrapper` in `onLoad()` to automatically download `X-API.jar` from Modrinth, GitHub Releases, or Spiget if missing, or extract the bundled `lib/X-API.jar` as an offline fallback when downloads fail.
- **Adventure 4.17.0 Alignment**: Updated Adventure API dependencies (`adventure-api`, `adventure-key`, `adventure-text-minimessage`, `adventure-text-serializer-legacy`, `adventure-text-serializer-plain`, `adventure-text-serializer-gson` `4.17.0`, `examination-*` `1.3.0`, `option` `1.0.0`) to match X-API's shared runtime loader.

## ⚡ Improvements
- **Lighter Plugin JAR**: Removed duplicated internal utilities (`ConfigManager`, `LanguageManager`, `ConfigUpdater`, `UpdateChecker`, `SchedulerUtil`, `DebugLogger`) as well as shaded `libby-bukkit` and `bstats-bukkit` from the X-Chat build.
- **Isolated Debug Context**: Migrated all classes to a per-plugin `DebugLogger.Context` (`XAPI.createDebugLogger(this, "X-Chat")`) with proper cleanup via `DebugLogger.unregister(this)` on disable, preventing debug state collisions with other plugins.
- **Comment-Preserving Config Writes**: `/xchat locate` and console `/xchat debug` now save `settings.language` and `debug` via `ConfigManager.setValuePreservingComments(...)`, keeping `config.yml` comments intact.
- **Cleaner Reload & Language Management**: `/xchat reload` now updates the existing `LanguageManager` in place via `reload(lang, prefix)`, and `/xchat forcemessages <keep|new> <lang|all>` delegates both global and single-language operations to `LanguageManager.forceKeep(...)` and `forceNew(...)`.
- **Delegated Runtime Dependencies & Text Bridge**: `DependencyManager` now loads Adventure and database/Redis drivers (`jedis`, `commons-pool2`, `HikariCP`, `mysql-connector-j`) through `XAPI`, while `ColorUtils` bridges over `TextUtil` preserving `%prefix%`, `unresolved-placeholders`, Spigot console stripping, and `PaperAudiences` detection.

## 🐛 Error Fixes
- **Minecraft 1.21.3+ Sound Compatibility**: Replaced direct `Sound.valueOf(...)` calls in local mentions (`ChatListener`), cross-server mentions (`XChat`), and broadcasts (`BroadcastManager`) with `SoundUtil.play(...)`, fixing `IncompatibleClassChangeError` on 1.21.3+ and supporting cross-version aliases and registry keys.
- **Command Namespace Handling**: Updated `CommandHideListener` to use X-Chat's isolated debug logger and preserved tab-complete-only filtering so `UnknownCommandListener` continues handling unknown namespaced commands cleanly.
