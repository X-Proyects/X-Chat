# Modrinth Changelog

```markdown
🚀 X-Chat v1.6 - Changelog

## ✨ New Features
- **X-API v1.5 Integration**: Upgraded the shared library dependency from `X-API v1.4-beta` to `X-API v1.5.1` to maintain full binary compatibility and leverage the latest cross-version and security fixes.

## ⚡ Improvements
- **Accurate Language Counts in `/xchat forcemessages`**: Updated `XChatCommand` to use the exact `int` counts returned directly by `LanguageManager.forceKeep()` and `LanguageManager.forceNew()` when updating all languages instead of counting manually.
- **Safe `CommandMap` Resolution**: Replaced direct reflection on `CraftServer#commandMap` in `XChat` and `UnknownCommandListener` with `CommandUtil.getCommandMap()` from X-API v1.5.1 for safer cross-version compatibility on Paper, Spigot, and Folia.
- **Verified X-API Hot-Loading & Paper ClassLoader Linking**: Audited and verified `XAPIBootstrapper` (`ensurePresent` / `ensurePresentOnEnable`) and Paper's `ConfiguredPluginClassLoader` group linking so X-API loads dynamically on startup without premature classloading errors.

## 🐛 Error Fixes
- **Runtime `NoSuchMethodError` Prevention**: Aligned compiled bytecode method descriptors for `LanguageManager.forceKeep()` and `LanguageManager.forceNew()` (`int`/`boolean` return types in X-API v1.5+ vs `void` in `v1.4-beta`), preventing runtime crashes when running `/xchat forcemessages` on X-API v1.5.1+.
```

---

# SpigotMC Changelog (BBCode)

```bbcode
[CENTER][B][SIZE=6][COLOR=#00BFFF]X-Chat v1.6 - CHANGELOG[/COLOR][/SIZE][/B][/CENTER]

[SIZE=4][B][COLOR=#2ecc71]✨ New Features[/COLOR][/B][/SIZE]
[LIST]
[*]✨ [B]X-API v1.5 Integration:[/B] Upgraded the shared library dependency from [ICODE]X-API v1.4-beta[/ICODE] to [ICODE]X-API v1.5.1[/ICODE] to maintain full binary compatibility and leverage the latest cross-version and security fixes.
[/LIST]

[SIZE=4][B][COLOR=#f39c12]⚡ Improvements[/COLOR][/B][/SIZE]
[LIST]
[*]⚡ [B]Accurate Language Counts in [ICODE]/xchat forcemessages[/ICODE]:[/B] Updated [ICODE]XChatCommand[/ICODE] to use the exact [ICODE]int[/ICODE] counts returned directly by [ICODE]LanguageManager.forceKeep()[/ICODE] and [ICODE]LanguageManager.forceNew()[/ICODE] when updating all languages.
[*]⚡ [B]Safe [ICODE]CommandMap[/ICODE] Resolution:[/B] Replaced direct reflection on [ICODE]CraftServer#commandMap[/ICODE] in [ICODE]XChat[/ICODE] and [ICODE]UnknownCommandListener[/ICODE] with [ICODE]CommandUtil.getCommandMap()[/ICODE] from X-API v1.5.1 for safer cross-version Paper, Spigot, and Folia compatibility.
[*]⚡ [B]Verified X-API Hot-Loading & Paper ClassLoader Linking:[/B] Verified [ICODE]XAPIBootstrapper[/ICODE] ([ICODE]ensurePresent[/ICODE] / [ICODE]ensurePresentOnEnable[/ICODE]) and Paper's [ICODE]ConfiguredPluginClassLoader[/ICODE] group linking so X-API loads cleanly without premature classloading errors.
[/LIST]

[SIZE=4][B][COLOR=#e74c3c]⚙️ Bug Fixes[/COLOR][/B][/SIZE]
[LIST]
[*]⚙️ [B]Runtime [ICODE]NoSuchMethodError[/ICODE] Prevention:[/B] Aligned compiled method descriptors for [ICODE]LanguageManager.forceKeep()[/ICODE] and [ICODE]LanguageManager.forceNew()[/ICODE] ([ICODE]int[/ICODE]/[ICODE]boolean[/ICODE] return types in X-API v1.5+ vs [ICODE]void[/ICODE] in [ICODE]v1.4-beta[/ICODE]), preventing crashes when executing [ICODE]/xchat forcemessages[/ICODE] on X-API v1.5.1+.
[/LIST]
```
