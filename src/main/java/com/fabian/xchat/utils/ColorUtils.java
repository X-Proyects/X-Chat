package com.fabian.xchat.utils;

import com.fabian.xapi.colors.TextUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * X-Chat Color & Formatting bridge over {@link TextUtil}.
 * <p>
 * Delegates base translation, hex downsampling, PlaceholderAPI invocation, and
 * Audience dispatch to X-API's {@link TextUtil}, while layering X-Chat's
 * config-driven behaviors ({@code %prefix%} token, unresolved-placeholder
 * filtering, and Paper native Adventure detection for interactive chat tags).
 */
public final class ColorUtils {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    // Paper Adventure detection (whether server natively supports hover/click Components)
    private static boolean paperAdventureAvailable = false;

    static {
        try {
            Class.forName("io.papermc.paper.adventure.PaperAudiences");
            paperAdventureAvailable = true;
        } catch (Exception e) {
            paperAdventureAvailable = false;
        }
    }

    private ColorUtils() {
    }

    // ──────────────────────────────────────────────────────
    //  CORE TRANSLATION (delegated to X-API TextUtil)
    // ──────────────────────────────────────────────────────

    public static String translateColors(String text) {
        return TextUtil.translateColors(text);
    }

    public static String translate(String input) {
        return TextUtil.translate(input);
    }

    public static List<String> translate(List<String> input) {
        return TextUtil.translate(input);
    }

    public static String stripColor(String input) {
        return TextUtil.stripColor(input);
    }

    // ──────────────────────────────────────────────────────
    //  COMPONENT-BASED FORMATTING
    // ──────────────────────────────────────────────────────

    public static Component format(Player player, String text) {
        if (text == null || text.isEmpty()) return Component.empty();
        text = applyPluginPrefix(text);
        text = applyPapi(player, text);
        text = convertLegacyAndHex(text);
        try {
            return MINI_MESSAGE.deserialize(text);
        } catch (Exception e) {
            return Component.text(translateColors(text));
        }
    }

    public static String formatLegacy(Player player, String text) {
        if (text == null || text.isEmpty()) return "";
        return translateColors(applyPapi(player, text));
    }

    public static Component component(String input) {
        return TextUtil.component(input);
    }

    public static List<Component> component(List<String> input) {
        return TextUtil.component(input);
    }

    public static Component miniMessage(String input) {
        return TextUtil.component(input);
    }

    // ──────────────────────────────────────────────────────
    //  CONVERSION HELPERS
    // ──────────────────────────────────────────────────────

    public static String convertLegacyAndHex(String text) {
        return TextUtil.convertLegacyAndHex(text);
    }

    public static String applyPapi(Player player, String text) {
        if (text == null || text.isEmpty()) return text;
        text = TextUtil.applyPapi(player, text);
        return stripUnresolvedPlaceholders(text);
    }

    public static String toLegacyString(Component component) {
        return TextUtil.toLegacyString(component);
    }

    // ──────────────────────────────────────────────────────
    //  SENDING
    // ──────────────────────────────────────────────────────

    public static void sendComponent(CommandSender sender, Component component) {
        if (sender == null || component == null) return;
        if (paperAdventureAvailable || sender instanceof Player) {
            TextUtil.sendComponent(sender, component);
            return;
        }
        sender.sendMessage(ChatColor.stripColor(toLegacyString(component)));
    }

    public static void sendComponent(CommandSender sender, String message) {
        send(sender, message);
    }

    public static void send(CommandSender sender, String message) {
        TextUtil.send(sender, message);
    }

    public static void broadcastLegacy(Player context, String text) {
        if (text == null || text.isEmpty()) return;
        String formatted = translateColors(text);
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            p.sendMessage(formatted);
        }
        org.bukkit.Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(formatted));
    }

    // ──────────────────────────────────────────────────────
    //  FEATURE DETECTION
    // ──────────────────────────────────────────────────────

    public static boolean isPAPIAvailable() {
        return TextUtil.isPapiAvailable();
    }

    public static boolean isPaperAdventureAvailable() {
        return paperAdventureAvailable;
    }

    // ── X-Chat extensions (plugin-specific) ───────────────

    private static final Pattern UNRESOLVED_PAPI_PATTERN = Pattern.compile("%[a-zA-Z0-9_.]+%");
    private static final Pattern BUILTIN_PLACEHOLDER_PATTERN = Pattern.compile("%player_name%");

    private static String unresolvedBehavior = "remove";
    private static String pluginPrefix = "";

    public static void init(FileConfiguration config) {
        unresolvedBehavior = config.getString("settings.unresolved-placeholders", "remove");
        pluginPrefix = config.getString("settings.prefix", "");
        if (pluginPrefix == null) pluginPrefix = "";
    }

    public static void reload(FileConfiguration config) {
        init(config);
    }

    public static String getUnresolvedBehavior() {
        return unresolvedBehavior;
    }

    private static String applyPluginPrefix(String text) {
        if (text == null) return text;
        return text.replace("%prefix%", pluginPrefix);
    }

    private static String stripUnresolvedPlaceholders(String text) {
        if (text == null || text.isEmpty()) return text;
        if (!"remove".equalsIgnoreCase(unresolvedBehavior)) return text;
        return UNRESOLVED_PAPI_PATTERN.matcher(text).replaceAll(match ->
                BUILTIN_PLACEHOLDER_PATTERN.matcher(match.group()).matches() ? match.group() : "");
    }
}
