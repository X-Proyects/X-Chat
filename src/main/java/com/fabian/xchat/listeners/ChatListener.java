package com.fabian.xchat.listeners;

import com.fabian.xapi.scheduler.SchedulerUtil;
import com.fabian.xapi.utils.SoundUtil;
import com.fabian.xchat.XChat;
import com.fabian.xchat.utils.ColorUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@SuppressWarnings("deprecation")
public class ChatListener implements Listener {

    private static final Pattern URL_PATTERN = Pattern.compile("(?i)\\b(https?://|www\\.)\\S+\\b");
    private static final Pattern LEGACY_COLOR_PATTERN = Pattern.compile("&[0-9a-fk-orA-FK-OR]");
    private static final Pattern HEX_COLOR_PATTERN_1 = Pattern.compile("&#[A-Fa-f0-9]{6}");
    private static final Pattern HEX_COLOR_PATTERN_2 = Pattern.compile("<#[A-Fa-f0-9]{6}>");
    private static final Pattern MINIMESSAGE_TAG_PATTERN = Pattern.compile("<[^>]+>");
    private static final Pattern CLICK_TAG_PATTERN = Pattern.compile("<[/]?(?i)(click)[^>]*>");
    private static final Pattern HOVER_TAG_PATTERN = Pattern.compile("<[/]?(?i)(hover)[^>]*>");
    private static final Pattern INSERT_TAG_PATTERN = Pattern.compile("<[/]?(?i)(insert)[^>]*>");
    private static final Pattern FONT_TAG_PATTERN = Pattern.compile("<[/]?(?i)(font)[^>]*>");
    private static final Pattern RESERVED_INTERNAL_TAG_PATTERN = Pattern.compile("<[/]?(?i)(xchat_[^>]+|message)>");

    // Prefix for placeholders injected by interactive features (links, mentions, item tags, emojis)
    private static final String IPC_PREFIX = "xchat_";

    private final XChat plugin;
    private final Map<UUID, Long> lastMessageTime = new ConcurrentHashMap<>();
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    public ChatListener(XChat plugin) {
        this.plugin = plugin;
    }

    public void cleanupPlayer(UUID player) {
        if (player != null) {
            lastMessageTime.remove(player);
        }
    }

    // ──────────────────────────────────────────────────────
    //  MAIN CHAT EVENT
    // ──────────────────────────────────────────────────────
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        String rawMessage = event.getMessage();
        plugin.getDebugLogger().debug("ChatListener", "Processing chat event from " + player.getName() + ": " + rawMessage);

        // ── 1. Anti-Spam ──
        if (plugin.getConfig().getBoolean("filters.anti-spam.enabled")
                && !player.hasPermission(plugin.getConfig().getString("filters.anti-spam.bypass-permission", "xchat.bypass.spam"))) {
            long delay = plugin.getConfig().getInt("filters.anti-spam.delay-seconds") * 1000L;
            Long lastTime = lastMessageTime.get(player.getUniqueId());
            if (lastTime != null) {
                long timeLeft = (lastTime + delay) - System.currentTimeMillis();
                if (timeLeft > 0) {
                    String msg = plugin.getConfig().getString("filters.anti-spam.message", "");
                    if (!msg.isEmpty()) {
                        ColorUtils.sendComponent(player, ColorUtils.format(null, msg.replace("%time%", String.valueOf((timeLeft / 1000) + 1))));
                    }
                    event.setCancelled(true);
                    plugin.getDebugLogger().debug("ChatListener", "Anti-Spam: blocked message from " + player.getName() + " (" + (timeLeft / 1000 + 1) + "s remaining)");
                    return;
                }
            }
            lastMessageTime.put(player.getUniqueId(), System.currentTimeMillis());
        }

        // ── 2. Anti-Caps ──
        if (plugin.getConfig().getBoolean("filters.anti-caps.enabled")
                && !player.hasPermission(plugin.getConfig().getString("filters.anti-caps.bypass-permission", "xchat.bypass.caps"))) {
            int minLength = plugin.getConfig().getInt("filters.anti-caps.min-length");
            if (rawMessage.length() >= minLength) {
                long capsCount = rawMessage.chars().filter(Character::isUpperCase).count();
                double percent = (double) capsCount / rawMessage.length() * 100;
                if (percent >= plugin.getConfig().getDouble("filters.anti-caps.max-percent")) {
                    String action = plugin.getConfig().getString("filters.anti-caps.action");
                    if ("block".equalsIgnoreCase(action)) {
                        String msg = plugin.getConfig().getString("filters.anti-caps.message", "");
                        if (!msg.isEmpty()) ColorUtils.sendComponent(player, ColorUtils.format(null, msg));
                        event.setCancelled(true);
                        plugin.getDebugLogger().debug("ChatListener", "Anti-Caps: blocked message from " + player.getName() + " (" + percent + "% caps)");
                        return;
                    } else {
                        rawMessage = rawMessage.toLowerCase();
                        plugin.getDebugLogger().debug("ChatListener", "Anti-Caps: lowercased message from " + player.getName() + " (" + percent + "% caps)");
                    }
                }
            }
        }

        // ── 3. Smart Censor Filter ──
        if (plugin.getConfig().getBoolean("filters.blocked-words.enabled")) {
            List<String> words = plugin.getConfig().getStringList("filters.blocked-words.words");
            String mode = plugin.getConfig().getString("filters.blocked-words.mode", "partial");
            boolean bypass = player.hasPermission(plugin.getConfig().getString("filters.blocked-words.bypass-permission", "xchat.bypass.blocked-words"));

            if (!bypass) {
                boolean containsBadWord = false;
                for (String word : words) {
                    if (word == null || word.trim().isEmpty()) continue;
                    String lowerMsg = rawMessage.toLowerCase();
                    String lowerWord = word.toLowerCase();
                    int idx = lowerMsg.indexOf(lowerWord);
                    while (idx != -1) {
                        containsBadWord = true;
                        if ("full".equalsIgnoreCase(mode)) {
                            StringBuilder sb = new StringBuilder(rawMessage);
                            sb.replace(idx, idx + word.length(), "*".repeat(word.length()));
                            rawMessage = sb.toString();
                        } else {
                            String original = rawMessage.substring(idx, idx + word.length());
                            StringBuilder sb = new StringBuilder(rawMessage);
                            sb.replace(idx, idx + word.length(), censorPartial(original));
                            rawMessage = sb.toString();
                        }
                        lowerMsg = rawMessage.toLowerCase();
                        idx = lowerMsg.indexOf(lowerWord, idx + word.length());
                    }
                }
                if (containsBadWord) {
                    String msg = plugin.getConfig().getString("filters.blocked-words.message", "");
                    if (!msg.isEmpty()) {
                        String modeKey = "full".equalsIgnoreCase(mode) ? "censor-mode-full" : "censor-mode-partial";
                        String modeMsg = plugin.getLanguageManager().getMessage(modeKey);
                        ColorUtils.sendComponent(player, ColorUtils.format(null, msg.replace("%mode%", modeMsg != null ? modeMsg : mode)));
                    }
                }
            }
        }

        // ── 4. Anti-Advertising ──
        if (plugin.getConfig().getBoolean("filters.anti-advertising.enabled")
                && !player.hasPermission(plugin.getConfig().getString("filters.anti-advertising.bypass-permission", "xchat.bypass.advertising"))) {
            List<String> patterns = plugin.getConfig().getStringList("filters.anti-advertising.patterns");
            boolean match = false;
            for (String p : patterns) {
                if (p == null || p.isEmpty()) continue;
                try {
                    if (Pattern.compile(p).matcher(rawMessage).find()) {
                        match = true;
                        break;
                    }
                } catch (Exception ignored) {}
            }
            if (match) {
                plugin.getDebugLogger().debug("ChatListener", "Anti-Advertising: matched pattern for " + player.getName());
                String action = plugin.getConfig().getString("filters.anti-advertising.action", "block");
                String msg = plugin.getConfig().getString("filters.anti-advertising.message", "");
                if (!msg.isEmpty()) ColorUtils.sendComponent(player, ColorUtils.format(null, msg));
                if ("block".equalsIgnoreCase(action)) {
                    event.setCancelled(true);
                    return;
                }
            }
        }

        // ── 5. Auto-Grammar ──
        if (plugin.getConfig().getBoolean("chat-settings.auto-grammar.enabled")
                && !player.hasPermission(plugin.getConfig().getString("chat-settings.auto-grammar.bypass-permission", "xchat.bypass.grammar"))) {
            if (plugin.getConfig().getBoolean("chat-settings.auto-grammar.capitalize-first", true) && !rawMessage.isEmpty()) {
                rawMessage = Character.toUpperCase(rawMessage.charAt(0)) + rawMessage.substring(1);
            }
            if (plugin.getConfig().getBoolean("chat-settings.auto-grammar.add-period", true) && !rawMessage.isEmpty()) {
                char last = rawMessage.charAt(rawMessage.length() - 1);
                if (last != '.' && last != '!' && last != '?' && last != ':' && last != ')') {
                    rawMessage += ".";
                }
            }
        }

        // ══════════════════════════════════════════════════
        //  FORMAT SYSTEM - Core
        // ══════════════════════════════════════════════════

        String formatName = resolveFormat(player);
        plugin.getDebugLogger().debug("ChatListener", "Resolved format for " + player.getName() + ": " + formatName);

        boolean allowLegacy = plugin.getFormatsConfig().getBoolean("formats." + formatName + ".allow-colors.legacy", false);
        boolean allowHex = plugin.getFormatsConfig().getBoolean("formats." + formatName + ".allow-colors.hex", false);
        boolean allowMini = plugin.getFormatsConfig().getBoolean("formats." + formatName + ".allow-colors.minimessage", false);

        if (player.hasPermission(plugin.getConfig().getString("general-permissions.all-colors", "xchat.colors"))) {
            allowLegacy = allowHex = allowMini = true;
        }

        String formatString = plugin.getFormatsConfig().getString("formats." + formatName + ".format",
                "<gray>%player_name% <dark_gray>» <white>{message}");

        // Save plain pre-tag text for cross-server mention detection
        String preMentionRaw = rawMessage;

        // Step 4: Protect URLs first so mentions/emojis/tags/legacy codes never corrupt URLs
        List<TagResolver> interactiveResolvers = new ArrayList<>();
        if (plugin.getConfig().getBoolean("chat-settings.auto-links.enabled", true)) {
            rawMessage = processAutoLinks(rawMessage, interactiveResolvers);
        } else if (allowLegacy || allowHex) {
            rawMessage = protectAmpersandsInUrls(rawMessage);
        }

        // Step 4.5: Apply PlaceholderAPI in the player's message (if enabled)
        if (plugin.getConfig().getBoolean("chat-settings.placeholders-in-message.enabled", false)
                && player.hasPermission(plugin.getConfig().getString("chat-settings.placeholders-in-message.permission", "xchat.placeholders"))) {
            rawMessage = ColorUtils.applyPapi(player, rawMessage);
        }

        // Step 4.6: Filter/escape colors and MiniMessage tags based on permissions
        // Preserve already-inserted <xchat_lN> tokens around filtering
        rawMessage = filterMessageColorsSafely(rawMessage, allowLegacy, allowHex, allowMini, player);

        // Step 4.7: Convert authorized legacy/hex codes to MiniMessage BEFORE system tags
        if (allowLegacy || allowHex) {
            rawMessage = ColorUtils.convertLegacyAndHex(rawMessage);
            rawMessage = rawMessage.replace('\u0000', '&');
        }

        // Step 5: Apply emojis via TagResolvers (avoids MiniMessage injection and respects link tokens)
        if (plugin.getConfig().getBoolean("chat-settings.emojis.enabled", false)) {
            boolean requirePerm = plugin.getConfig().getBoolean("chat-settings.emojis.require-permission", true);
            if (!requirePerm || player.hasPermission(plugin.getConfig().getString("chat-settings.emojis.permission", "xchat.emojis"))) {
                rawMessage = processEmojis(rawMessage, interactiveResolvers);
            }
        }

        // Step 6: Process dynamic tags [item], [pos], [ping] via TagResolvers
        if (plugin.getConfig().getBoolean("chat-settings.custom-tags.enabled", true)) {
            rawMessage = plugin.getTagsManager().processTags(player, rawMessage, interactiveResolvers);
        }

        // Step 7: Process mentions via TagResolvers (skipping inside <...> system tags)
        if (plugin.getConfig().getBoolean("chat-settings.mentions.enabled")) {
            rawMessage = processMentions(player, rawMessage, interactiveResolvers);
        }

        // Step 8: Apply interactive name hover/click to format string
        TagResolver[] nameResolverHolder = new TagResolver[1];
        if (plugin.getConfig().getBoolean("chat-settings.interactive-name.enabled")) {
            formatString = applyInteractiveName(formatString, player, nameResolverHolder);
        }

        // Step 9: Build final Component via MiniMessage deserialization
        Component finalComponent = buildFinalComponent(player, formatString, rawMessage, interactiveResolvers, nameResolverHolder[0]);

        // ══════════════════════════════════════════════════
        //  OUTPUT
        // ══════════════════════════════════════════════════

        String finalStringForHistory = PlainTextComponentSerializer.plainText().serialize(finalComponent);
        plugin.getChatHistoryManager().addMessage(player.getUniqueId(), finalStringForHistory);

        event.getRecipients().removeIf(recipient ->
                recipient instanceof Player && plugin.isIgnoring(((Player) recipient).getUniqueId(), player.getUniqueId()));

        event.setCancelled(true);

        String legacyOutput = ColorUtils.toLegacyString(finalComponent);
        for (Player recipient : event.getRecipients()) {
            try {
                recipient.sendMessage(finalComponent);
            } catch (NoSuchMethodError | NoClassDefFoundError e) {
                recipient.sendMessage(legacyOutput);
            }
        }
        Bukkit.getConsoleSender().sendMessage(org.bukkit.ChatColor.stripColor(legacyOutput));

        if (plugin.getStorageProvider() != null) {
            final UUID pUuid = player.getUniqueId();
            final String pName = player.getName();
            final String sName = plugin.getServerName();
            if (Bukkit.isPrimaryThread()) {
                SchedulerUtil.runAsync(plugin, () -> plugin.getStorageProvider().saveChatLog(pUuid, pName, sName, finalStringForHistory));
            } else {
                plugin.getStorageProvider().saveChatLog(pUuid, pName, sName, finalStringForHistory);
            }
        }

        String jsonComponent = null;
        try {
            jsonComponent = GsonComponentSerializer.gson().serialize(finalComponent);
        } catch (Throwable t) {
            plugin.getDebugLogger().debug("ChatListener", "Failed to serialize component to JSON for cross-server", t);
        }

        if (plugin.getMessagingService() != null && plugin.getMessagingService().isEnabled()) {
            String crossServerPayload = legacyOutput
                    + "\n" + (jsonComponent != null ? jsonComponent : "")
                    + "\n" + preMentionRaw;

            plugin.getMessagingService().publish("chat", player.getName(),
                    player.getUniqueId().toString(),
                    plugin.getServerName(), crossServerPayload);
        }
    }

    // ──────────────────────────────────────────────────────
    //  FORMAT RESOLUTION
    // ──────────────────────────────────────────────────────
    private String resolveFormat(Player player) {
        ConfigurationSection formatsSection = plugin.getFormatsConfig().getConfigurationSection("formats");
        if (formatsSection == null) {
            plugin.logWarning("[X-Chat] No 'formats' section found in formats.yml! Falling back to default.");
            return "default";
        }

        List<Map.Entry<String, Integer>> sorted = new ArrayList<>();
        for (String key : formatsSection.getKeys(false)) {
            int priority = plugin.getFormatsConfig().getInt("formats." + key + ".priority", 0);
            sorted.add(new AbstractMap.SimpleEntry<>(key, priority));
        }

        boolean higherIsBetter = plugin.getConfig().getBoolean("format-priority.higher-is-better", true);
        sorted.sort((a, b) -> higherIsBetter
                ? Integer.compare(b.getValue(), a.getValue())
                : Integer.compare(a.getValue(), b.getValue()));

        for (Map.Entry<String, Integer> entry : sorted) {
            String key = entry.getKey();
            String perm = plugin.getFormatsConfig().getString("formats." + key + ".permission");
            if (perm != null && player.hasPermission(perm)) {
                return key;
            }
        }

        return "default";
    }

    // ──────────────────────────────────────────────────────
    //  COLOR FILTERING (with safe MiniMessage escaping)
    // ──────────────────────────────────────────────────────
    private String filterMessageColorsSafely(String message, boolean allowLegacy, boolean allowHex, boolean allowMini, Player player) {
        // Temporarily mask already-generated system link tokens (<xchat_lN>) so they survive escaping/filtering
        List<String> systemTokens = new ArrayList<>();
        Matcher sysMatcher = Pattern.compile("<" + IPC_PREFIX + "l\\d+>").matcher(message);
        StringBuffer sysBuf = new StringBuffer();
        while (sysMatcher.find()) {
            String token = "\uE000SYS" + systemTokens.size() + "\uE000";
            systemTokens.add(sysMatcher.group());
            sysMatcher.appendReplacement(sysBuf, Matcher.quoteReplacement(token));
        }
        sysMatcher.appendTail(sysBuf);
        message = sysBuf.toString();

        // Prevent players from spoofing internal MiniMessage placeholder tags
        message = RESERVED_INTERNAL_TAG_PATTERN.matcher(message).replaceAll("");

        if (!allowLegacy) {
            message = LEGACY_COLOR_PATTERN.matcher(message).replaceAll("");
        }
        if (!allowHex) {
            message = HEX_COLOR_PATTERN_1.matcher(message).replaceAll("");
            message = HEX_COLOR_PATTERN_2.matcher(message).replaceAll("");
        }

        if (!allowMini) {
            if (allowHex) {
                // Preserve valid <#RRGGBB> tags, strip all other MiniMessage tags, and escape stray '<'
                List<String> hexTokens = new ArrayList<>();
                Matcher hexMatcher = HEX_COLOR_PATTERN_2.matcher(message);
                StringBuffer hexBuf = new StringBuffer();
                while (hexMatcher.find()) {
                    String token = "\uE001HEX" + hexTokens.size() + "\uE001";
                    hexTokens.add(hexMatcher.group());
                    hexMatcher.appendReplacement(hexBuf, Matcher.quoteReplacement(token));
                }
                hexMatcher.appendTail(hexBuf);
                message = hexBuf.toString();

                message = MINIMESSAGE_TAG_PATTERN.matcher(message).replaceAll("");
                message = miniMessage.escapeTags(message);

                for (int i = 0; i < hexTokens.size(); i++) {
                    message = message.replace("\uE001HEX" + i + "\uE001", hexTokens.get(i));
                }
            } else {
                message = MINIMESSAGE_TAG_PATTERN.matcher(message).replaceAll("");
                message = miniMessage.escapeTags(message);
            }
        } else {
            if (!canUseTag(player, "click")) message = CLICK_TAG_PATTERN.matcher(message).replaceAll("");
            if (!canUseTag(player, "hover")) message = HOVER_TAG_PATTERN.matcher(message).replaceAll("");
            if (!canUseTag(player, "insert")) message = INSERT_TAG_PATTERN.matcher(message).replaceAll("");
            if (!canUseTag(player, "font"))  message = FONT_TAG_PATTERN.matcher(message).replaceAll("");
        }

        for (int i = 0; i < systemTokens.size(); i++) {
            message = message.replace("\uE000SYS" + i + "\uE000", systemTokens.get(i));
        }

        return message;
    }

    // ──────────────────────────────────────────────────────
    //  EMOJIS (Component-based, respects <...> tags)
    // ──────────────────────────────────────────────────────
    private String processEmojis(String message, List<TagResolver> resolvers) {
        ConfigurationSection emojiSection = plugin.getConfig().getConfigurationSection("chat-settings.emojis.list");
        if (emojiSection == null) return message;

        int emojiIndex = 0;
        for (String key : emojiSection.getKeys(false)) {
            if (key == null || key.isEmpty()) continue;
            String emojiValue = emojiSection.getString(key);
            if (emojiValue == null) continue;

            // Also match escaped version in case miniMessage.escapeTags turned "<3" into "\<3"
            String escapedKey = miniMessage.escapeTags(key);
            boolean hasNormal = message.contains(key);
            boolean hasEscaped = !escapedKey.equals(key) && message.contains(escapedKey);
            if (!hasNormal && !hasEscaped) continue;

            Component emojiComp;
            try {
                emojiComp = miniMessage.deserialize(ColorUtils.convertLegacyAndHex(emojiValue));
            } catch (Exception e) {
                emojiComp = Component.text(emojiValue);
            }

            String placeholderName = IPC_PREFIX + "e" + (emojiIndex++);
            resolvers.add(Placeholder.component(placeholderName, emojiComp));
            String replacement = "<" + placeholderName + ">";

            if (hasEscaped) {
                message = replaceOutsideTags(message, escapedKey, replacement);
            }
            if (hasNormal) {
                message = replaceOutsideTags(message, key, replacement);
            }
        }
        return message;
    }

    private String replaceOutsideTags(String text, String target, String replacement) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            if (text.charAt(i) == '<') {
                int close = text.indexOf('>', i);
                if (close != -1) {
                    out.append(text, i, close + 1);
                    i = close + 1;
                    continue;
                }
            }
            if (text.startsWith(target, i)) {
                out.append(replacement);
                i += target.length();
            } else {
                out.append(text.charAt(i));
                i++;
            }
        }
        return out.toString();
    }

    // ──────────────────────────────────────────────────────
    //  MENTIONS (Component-based, ignores <...> tags)
    // ──────────────────────────────────────────────────────
    private String processMentions(Player player, String message, List<TagResolver> resolvers) {
        boolean requireSymbol = plugin.getConfig().getBoolean("chat-settings.mentions.require-symbol", false);
        String symbol = plugin.getConfig().getString("chat-settings.mentions.symbol", "@");
        String mentionFormat = plugin.getConfig().getString("chat-settings.mentions.format", "<yellow>%player%</yellow>");
        mentionFormat = ColorUtils.convertLegacyAndHex(mentionFormat);

        List<Player> onlinePlayers = new ArrayList<>(Bukkit.getOnlinePlayers());
        onlinePlayers.sort((p1, p2) -> Integer.compare(p2.getName().length(), p1.getName().length()));

        int mentionIndex = 0;
        for (Player target : onlinePlayers) {
            if (target.equals(player)) continue;

            String name = target.getName();
            String trigger = requireSymbol ? Pattern.quote(symbol + name) : "\\b" + Pattern.quote(name) + "\\b";
            Pattern pattern = Pattern.compile(trigger, Pattern.CASE_INSENSITIVE);

            String placeholderName = IPC_PREFIX + "m" + mentionIndex;
            String updated = replacePatternOutsideTags(message, pattern, "<" + placeholderName + ">");
            if (!updated.equals(message)) {
                Component mentionComp = buildMentionComponent(mentionFormat, name);
                resolvers.add(Placeholder.component(placeholderName, mentionComp));
                mentionIndex++;
                message = updated;

                // Folia & async-safe sound playback
                SchedulerUtil.runForPlayer(plugin, target, () -> playMentionSound(target));
            }
        }
        return message;
    }

    private String replacePatternOutsideTags(String text, Pattern pattern, String replacement) {
        StringBuilder out = new StringBuilder();
        int idx = 0;
        Matcher tagMatcher = MINIMESSAGE_TAG_PATTERN.matcher(text);
        while (tagMatcher.find()) {
            String segment = text.substring(idx, tagMatcher.start());
            if (!segment.isEmpty()) {
                out.append(pattern.matcher(segment).replaceAll(Matcher.quoteReplacement(replacement)));
            }
            out.append(tagMatcher.group());
            idx = tagMatcher.end();
        }
        if (idx < text.length()) {
            String tail = text.substring(idx);
            out.append(pattern.matcher(tail).replaceAll(Matcher.quoteReplacement(replacement)));
        }
        return out.toString();
    }

    private Component buildMentionComponent(String mentionFormat, String playerName) {
        String resolved = mentionFormat.replace("%player%", playerName);
        try {
            return miniMessage.deserialize(resolved);
        } catch (Exception e) {
            plugin.getDebugLogger().debug("ChatListener", "Failed to parse mention format, using fallback: " + resolved, e);
            return Component.text(playerName, NamedTextColor.YELLOW);
        }
    }

    private void playMentionSound(Player target) {
        if (!target.isOnline()) return;
        String soundName = plugin.getConfig().getString("chat-settings.mentions.sound", "ENTITY_EXPERIENCE_ORB_PICKUP");
        float vol = (float) plugin.getConfig().getDouble("chat-settings.mentions.volume", 1.0);
        float pitch = (float) plugin.getConfig().getDouble("chat-settings.mentions.pitch", 1.5);
        SoundUtil.play(target, soundName, vol, pitch);
    }

    // ──────────────────────────────────────────────────────
    //  AUTO-LINKS (Component-based)
    // ──────────────────────────────────────────────────────
    private String processAutoLinks(String message, List<TagResolver> resolvers) {
        Matcher urlMatcher = URL_PATTERN.matcher(message);
        StringBuffer sb = new StringBuffer();
        boolean isPaper = ColorUtils.isPaperAdventureAvailable();
        int linkIndex = 0;

        Component hoverComp = buildLinkHoverComponent();

        while (urlMatcher.find()) {
            String url = urlMatcher.group();
            String clickUrl = url.toLowerCase().startsWith("http") ? url : "https://" + url;

            Component linkComp;
            if (isPaper && hoverComp != null) {
                linkComp = Component.text(url)
                        .style(Style.style()
                                .decoration(TextDecoration.UNDERLINED, TextDecoration.State.TRUE)
                                .clickEvent(ClickEvent.openUrl(clickUrl))
                                .hoverEvent(HoverEvent.showText(hoverComp)));
            } else if (isPaper) {
                linkComp = Component.text(url)
                        .style(Style.style()
                                .decoration(TextDecoration.UNDERLINED, TextDecoration.State.TRUE)
                                .clickEvent(ClickEvent.openUrl(clickUrl)));
            } else {
                linkComp = Component.text(url)
                        .style(Style.style()
                                .decoration(TextDecoration.UNDERLINED, TextDecoration.State.TRUE)
                                .color(NamedTextColor.BLUE));
            }

            String placeholderName = IPC_PREFIX + "l" + (linkIndex++);
            resolvers.add(Placeholder.component(placeholderName, linkComp));
            urlMatcher.appendReplacement(sb, Matcher.quoteReplacement("<" + placeholderName + ">"));
        }
        urlMatcher.appendTail(sb);
        return sb.toString();
    }

    private Component buildLinkHoverComponent() {
        String linkHoverStr = plugin.getConfig().getString("chat-settings.auto-links.hover-text", "");
        if (linkHoverStr == null || linkHoverStr.isEmpty()) return null;
        linkHoverStr = ColorUtils.convertLegacyAndHex(linkHoverStr);
        try {
            return miniMessage.deserialize(linkHoverStr);
        } catch (Exception e) {
            plugin.getDebugLogger().debug("ChatListener", "Failed to parse link hover text, using plain text", e);
            return Component.text("Click to visit the link!");
        }
    }

    // ──────────────────────────────────────────────────────
    //  INTERACTIVE NAME
    // ──────────────────────────────────────────────────────
    private Component buildInteractiveNameHover(Player player, List<String> hoverLines) {
        if (hoverLines == null || hoverLines.isEmpty()) return null;

        List<Component> lines = new ArrayList<>();
        for (String line : hoverLines) {
            String resolved = line.replace("%player_name%", player.getName());
            resolved = ColorUtils.applyPapi(player, resolved);
            resolved = ColorUtils.convertLegacyAndHex(resolved);
            try {
                lines.add(miniMessage.deserialize(resolved));
            } catch (Exception e) {
                lines.add(Component.text(resolved));
            }
        }

        if (lines.size() == 1) return lines.get(0);

        net.kyori.adventure.text.TextComponent.Builder builder = Component.text();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) builder.append(Component.newline());
            builder.append(lines.get(i));
        }
        return builder.asComponent();
    }

    private String applyInteractiveName(String format, Player player, TagResolver[] nameResolverHolder) {
        List<String> hoverLines = plugin.getConfig().getStringList("chat-settings.interactive-name.hover-text");
        String playerName = player.getName();
        String clickValue = plugin.getConfig().getString("chat-settings.interactive-name.click-value", "/msg %player_name% ");

        Component hoverComp = buildInteractiveNameHover(player, hoverLines);

        String resolvedClickValue = clickValue.replace("%player_name%", playerName);
        String clickAction = plugin.getConfig().getString("chat-settings.interactive-name.click-action", "SUGGEST_COMMAND");

        ClickEvent clickEvent;
        switch (clickAction.toUpperCase()) {
            case "RUN_COMMAND":
                clickEvent = ClickEvent.runCommand(resolvedClickValue);
                break;
            case "OPEN_URL":
                clickEvent = ClickEvent.openUrl(resolvedClickValue);
                break;
            case "COPY_TO_CLIPBOARD":
                clickEvent = ClickEvent.copyToClipboard(resolvedClickValue);
                break;
            default:
                clickEvent = ClickEvent.suggestCommand(resolvedClickValue);
                break;
        }

        Component nameComp = Component.text(playerName)
                .style(Style.style()
                        .hoverEvent(hoverComp != null ? HoverEvent.showText(hoverComp) : null)
                        .clickEvent(clickEvent));

        String placeholderName = IPC_PREFIX + "name";
        TagResolver resolver = Placeholder.component(placeholderName, nameComp);
        if (nameResolverHolder != null && nameResolverHolder.length > 0) {
            nameResolverHolder[0] = resolver;
        }
        return format.replace("%player_name%", "<" + placeholderName + ">");
    }

    // ──────────────────────────────────────────────────────
    //  FINAL COMPONENT BUILDER
    // ──────────────────────────────────────────────────────
    private Component buildFinalComponent(Player player, String format, String message,
                                          List<TagResolver> extraResolvers,
                                          TagResolver interactiveNameResolver) {
        if (interactiveNameResolver == null) {
            String playerName = player != null ? player.getName() : "Console";
            format = format.replace("%player_name%", playerName);
        }

        format = ColorUtils.applyPapi(player, format);
        format = ColorUtils.convertLegacyAndHex(format);
        format = format.replace("{message}", "<message>");

        TagResolver[] extraArray = extraResolvers != null
                ? extraResolvers.toArray(new TagResolver[0])
                : new TagResolver[0];

        Component messageComponent;
        try {
            messageComponent = miniMessage.deserialize(message, extraArray);
        } catch (Exception e) {
            plugin.getDebugLogger().debug("ChatListener", "Failed to parse message MiniMessage, using plain text", e);
            messageComponent = Component.text(message);
        }

        List<TagResolver> allResolvers = new ArrayList<>();
        allResolvers.add(Placeholder.component("message", messageComponent));
        if (extraResolvers != null) {
            allResolvers.addAll(extraResolvers);
        }
        if (interactiveNameResolver != null) {
            allResolvers.add(interactiveNameResolver);
        }

        try {
            return miniMessage.deserialize(format, allResolvers.toArray(new TagResolver[0]));
        } catch (Exception e) {
            plugin.getDebugLogger().debug("ChatListener", "Failed to parse format with resolvers, attempting fallback", e);
            return messageComponent;
        }
    }

    private String protectAmpersandsInUrls(String text) {
        Matcher urlMatcher = URL_PATTERN.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (urlMatcher.find()) {
            String url = urlMatcher.group();
            String protectedUrl = url.replace('&', '\u0000');
            urlMatcher.appendReplacement(sb, Matcher.quoteReplacement(protectedUrl));
        }
        urlMatcher.appendTail(sb);
        return sb.toString();
    }

    // ──────────────────────────────────────────────────────
    //  HELPERS
    // ──────────────────────────────────────────────────────
    private String censorPartial(String word) {
        if (word.length() <= 2) return "*".repeat(word.length());
        StringBuilder sb = new StringBuilder();
        sb.append(word.charAt(0));
        for (int i = 1; i < word.length() - 1; i++) {
            sb.append('*');
        }
        sb.append(word.charAt(word.length() - 1));
        return sb.toString();
    }

    private boolean canUseTag(Player player, String tagType) {
        if (player.hasPermission(plugin.getConfig().getString("general-permissions.all-tags", "xchat.tags.all"))) {
            return true;
        }
        String basePath = "chat-settings.interactive-tags." + tagType + ".";
        boolean enabled = plugin.getConfig().getBoolean(basePath + "enabled", false);
        if (!enabled) return false;
        String perm = plugin.getConfig().getString(basePath + "permission", "");
        return perm.isEmpty() || player.hasPermission(perm);
    }
}