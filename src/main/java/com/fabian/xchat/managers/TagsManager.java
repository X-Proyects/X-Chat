package com.fabian.xchat.managers;

import com.fabian.xchat.XChat;
import com.fabian.xchat.utils.ColorUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TagsManager {

    private static final LegacyComponentSerializer AMPERSAND_SERIALIZER = LegacyComponentSerializer.legacyAmpersand();

    private final XChat plugin;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private File tagsFolder;
    private FileConfiguration itemConfig;
    private FileConfiguration posConfig;
    private FileConfiguration pingConfig;

    public TagsManager(XChat plugin) {
        this.plugin = plugin;
        loadConfigs();
    }

    public void loadConfigs() {
        plugin.getDebugLogger().debug("TagsManager", "Loading tag configs...");
        tagsFolder = new File(plugin.getDataFolder(), "tags");
        if (!tagsFolder.exists()) {
            tagsFolder.mkdirs();
        }

        File itemFile = new File(tagsFolder, "item.yml");
        if (!itemFile.exists()) plugin.saveResource("tags/item.yml", false);
        itemConfig = YamlConfiguration.loadConfiguration(itemFile);

        File posFile = new File(tagsFolder, "pos.yml");
        if (!posFile.exists()) plugin.saveResource("tags/pos.yml", false);
        posConfig = YamlConfiguration.loadConfiguration(posFile);

        File pingFile = new File(tagsFolder, "ping.yml");
        if (!pingFile.exists()) plugin.saveResource("tags/ping.yml", false);
        pingConfig = YamlConfiguration.loadConfiguration(pingFile);
    }

    /**
     * Processes all custom tags in the message using Component TagResolvers
     * so interactive tags cannot be injected by players and styles stay intact.
     */
    public String processTags(Player player, String message, List<TagResolver> resolvers) {
        plugin.getDebugLogger().debug("TagsManager", "Processing tags for " + player.getName());
        message = processPingTag(player, message, resolvers);
        message = processPosTag(player, message, resolvers);
        message = processItemTag(player, message, resolvers);
        return message;
    }

    public String processTags(Player player, String message) {
        return processTags(player, message, new ArrayList<>());
    }

    private String processPingTag(Player player, String message, List<TagResolver> resolvers) {
        if (!pingConfig.getBoolean("enabled", true)) return message;
        boolean hasMaster = player.hasPermission(plugin.getConfig().getString("general-permissions.all-tags", "xchat.tags.all"));
        if (!hasMaster && !player.hasPermission(pingConfig.getString("permission", "xchat.tags.use"))) return message;

        List<String> triggers = pingConfig.getStringList("triggers");
        String format = pingConfig.getString("format", "<aqua>📡 {ping}ms</aqua>");
        format = ColorUtils.convertLegacyAndHex(format).replace("{ping}", String.valueOf(player.getPing()));

        Component pingComp;
        try {
            pingComp = miniMessage.deserialize(format);
        } catch (Exception e) {
            pingComp = Component.text(player.getPing() + "ms");
        }

        boolean replaced = false;
        for (String trigger : triggers) {
            if (trigger == null || trigger.isEmpty()) continue;
            Pattern trigPattern = Pattern.compile("(?i)" + Pattern.quote(trigger));
            Matcher matcher = trigPattern.matcher(message);
            if (matcher.find()) {
                if (!replaced) {
                    resolvers.add(Placeholder.component("xchat_ping", pingComp));
                    replaced = true;
                }
                message = matcher.replaceAll(Matcher.quoteReplacement("<xchat_ping>"));
            }
        }
        return message;
    }

    private String processPosTag(Player player, String message, List<TagResolver> resolvers) {
        if (!posConfig.getBoolean("enabled", true)) return message;
        boolean hasMaster = player.hasPermission(plugin.getConfig().getString("general-permissions.all-tags", "xchat.tags.all"));
        if (!hasMaster && !player.hasPermission(posConfig.getString("permission", "xchat.tags.use"))) return message;

        List<String> triggers = posConfig.getStringList("triggers");
        String format = posConfig.getString("format", "<green>📍 {x}, {y}, {z}</green>");
        format = ColorUtils.convertLegacyAndHex(format);
        org.bukkit.Location loc = player.getLocation();
        String worldName = loc.getWorld() != null ? loc.getWorld().getName() : "world";

        String resolved = format.replace("{x}", String.valueOf(loc.getBlockX()))
                                .replace("{y}", String.valueOf(loc.getBlockY()))
                                .replace("{z}", String.valueOf(loc.getBlockZ()))
                                .replace("{world}", worldName);

        Component posComp;
        try {
            posComp = miniMessage.deserialize(resolved);
        } catch (Exception e) {
            posComp = Component.text(loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ());
        }

        boolean replaced = false;
        for (String trigger : triggers) {
            if (trigger == null || trigger.isEmpty()) continue;
            Pattern trigPattern = Pattern.compile("(?i)" + Pattern.quote(trigger));
            Matcher matcher = trigPattern.matcher(message);
            if (matcher.find()) {
                if (!replaced) {
                    resolvers.add(Placeholder.component("xchat_pos", posComp));
                    replaced = true;
                }
                message = matcher.replaceAll(Matcher.quoteReplacement("<xchat_pos>"));
            }
        }
        return message;
    }

    private String processItemTag(Player player, String message, List<TagResolver> resolvers) {
        if (!itemConfig.getBoolean("enabled", true)) return message;
        boolean hasMaster = player.hasPermission(plugin.getConfig().getString("general-permissions.all-tags", "xchat.tags.all"));
        if (!hasMaster && !player.hasPermission(itemConfig.getString("permission", "xchat.item.show"))) return message;

        List<String> triggers = itemConfig.getStringList("triggers");
        boolean containsTrigger = false;
        for (String trigger : triggers) {
            if (trigger != null && !trigger.isEmpty() && message.toLowerCase().contains(trigger.toLowerCase())) {
                containsTrigger = true;
                break;
            }
        }
        if (!containsTrigger) return message;

        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType() == Material.AIR) {
            String emptyHand = ColorUtils.convertLegacyAndHex(itemConfig.getString("empty-hand", "<gray>[Empty Hand]</gray>"));
            Component emptyComp;
            try {
                emptyComp = miniMessage.deserialize(emptyHand);
            } catch (Exception e) {
                emptyComp = Component.text("[Empty Hand]");
            }
            resolvers.add(Placeholder.component("xchat_item_empty", emptyComp));
            for (String trigger : triggers) {
                if (trigger == null || trigger.isEmpty()) continue;
                message = message.replaceAll("(?i)" + Pattern.quote(trigger), Matcher.quoteReplacement("<xchat_item_empty>"));
            }
            return message;
        }

        String rawItemName = getRawItemName(item);
        Component itemNameComp = parseLegacyItemText(rawItemName);
        int amount = item.getAmount();

        int damage = 0;
        int maxDurability = item.getType().getMaxDurability();
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof Damageable && maxDurability > 0) {
            damage = ((Damageable) meta).getDamage();
        }
        int durability = Math.max(0, maxDurability - damage);

        Component hoverComp = buildItemHoverComponent(meta, itemNameComp, amount, durability, maxDurability);

        // Clean any legacy {item_hover} wrapper from older configs and substitute {item_name} safely as a Component
        String displayFormat = itemConfig.getString("display-format", "<gold>[<yellow>{item_name}</yellow>]</gold>");
        displayFormat = displayFormat.replace("<hover:show_text:'{item_hover}'>", "")
                                     .replace("</hover>", "");
        displayFormat = ColorUtils.convertLegacyAndHex(displayFormat)
                .replace("{item_name}", "<item_name>")
                .replace("{item_amount}", String.valueOf(amount));

        Component displayComp;
        try {
            displayComp = miniMessage.deserialize(displayFormat, Placeholder.component("item_name", itemNameComp));
        } catch (Exception e) {
            plugin.getDebugLogger().debug("TagsManager", "Failed to parse item display format, using fallback", e);
            displayComp = Component.text("[").append(itemNameComp).append(Component.text("]"));
        }

        if (hoverComp != null) {
            displayComp = displayComp.hoverEvent(HoverEvent.showText(hoverComp));
        }

        String clickAction = itemConfig.getString("click-action", "");
        if (clickAction != null && !clickAction.isEmpty() && ColorUtils.isPaperAdventureAvailable()) {
            try {
                String plainItemName = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(itemNameComp);
                switch (clickAction.toUpperCase()) {
                    case "SUGGEST_COMMAND": {
                        String suggestCmd = itemConfig.getString("click-value", "/iteminfo {player_name}")
                                .replace("{player_name}", player.getName())
                                .replace("{item_name}", plainItemName);
                        displayComp = displayComp.clickEvent(ClickEvent.suggestCommand(suggestCmd));
                        break;
                    }
                    case "RUN_COMMAND": {
                        String runCmd = itemConfig.getString("click-value", "")
                                .replace("{player_name}", player.getName())
                                .replace("{item_name}", plainItemName);
                        if (!runCmd.isEmpty()) {
                            displayComp = displayComp.clickEvent(ClickEvent.runCommand(runCmd));
                        }
                        break;
                    }
                    case "COPY_TO_CLIPBOARD": {
                        String copyText = itemConfig.getString("click-value", plainItemName)
                                .replace("{player_name}", player.getName())
                                .replace("{item_name}", plainItemName);
                        displayComp = displayComp.clickEvent(ClickEvent.copyToClipboard(copyText));
                        break;
                    }
                }
            } catch (Exception e) {
                plugin.getDebugLogger().debug("TagsManager", "Failed to create item click event", e);
            }
        }

        for (String trigger : triggers) {
            if (trigger == null || trigger.isEmpty()) continue;
            Pattern trigPattern = Pattern.compile("(?i)" + Pattern.quote(trigger));
            Matcher trigMatcher = trigPattern.matcher(message);
            if (trigMatcher.find()) {
                String placeholderName = "xchat_item";
                resolvers.add(Placeholder.component(placeholderName, displayComp));
                message = trigMatcher.replaceFirst(Matcher.quoteReplacement("<" + placeholderName + ">"));
                break; // Only replace first occurrence (one item per message)
            }
        }

        return message;
    }

    private Component buildItemHoverComponent(ItemMeta meta,
                                              Component itemNameComp, int amount,
                                              int durability, int maxDurability) {
        List<String> hoverLines = itemConfig.getStringList("hover-format");
        if (hoverLines == null || hoverLines.isEmpty()) return null;

        List<Component> lineComponents = new ArrayList<>();

        for (String line : hoverLines) {
            if (line == null) continue;
            String processedLine = ColorUtils.convertLegacyAndHex(line)
                    .replace("{item_name}", "<item_name>")
                    .replace("{item_amount}", String.valueOf(amount))
                    .replace("{item_durability}", String.valueOf(durability))
                    .replace("{item_max_durability}", String.valueOf(maxDurability));

            Component enchantsComp = Component.empty();
            if (processedLine.contains("{item_enchantments}")) {
                if (meta != null && meta.hasEnchants()) {
                    net.kyori.adventure.text.TextComponent.Builder enchBuilder = Component.text();
                    boolean first = true;
                    for (Map.Entry<Enchantment, Integer> entry : meta.getEnchants().entrySet()) {
                        if (!first) enchBuilder.append(Component.newline());
                        first = false;
                        String enchName = capitalize(entry.getKey().getKey().getKey().replace("_", " "));
                        enchBuilder.append(miniMessage.deserialize("<gray>" + enchName + " " + toRoman(entry.getValue()) + "</gray>"));
                    }
                    enchantsComp = enchBuilder.asComponent();
                } else if (processedLine.trim().equals("{item_enchantments}")) {
                    continue; // Skip empty enchantments line
                }
                processedLine = processedLine.replace("{item_enchantments}", "<item_enchantments>");
            }

            Component loreComp = Component.empty();
            if (processedLine.contains("{item_lore}")) {
                if (meta != null && meta.hasLore() && meta.getLore() != null && !meta.getLore().isEmpty()) {
                    net.kyori.adventure.text.TextComponent.Builder loreBuilder = Component.text();
                    List<String> lore = meta.getLore();
                    for (int i = 0; i < lore.size(); i++) {
                        if (i > 0) loreBuilder.append(Component.newline());
                        loreBuilder.append(parseLegacyItemText(lore.get(i)));
                    }
                    loreComp = loreBuilder.asComponent();
                } else if (processedLine.trim().equals("{item_lore}")) {
                    continue; // Skip empty lore line
                }
                processedLine = processedLine.replace("{item_lore}", "<item_lore>");
            }

            if (processedLine.trim().isEmpty()) {
                lineComponents.add(Component.empty());
                continue;
            }

            try {
                lineComponents.add(miniMessage.deserialize(
                        processedLine,
                        Placeholder.component("item_name", itemNameComp),
                        Placeholder.component("item_enchantments", enchantsComp),
                        Placeholder.component("item_lore", loreComp)
                ));
            } catch (Exception e) {
                lineComponents.add(Component.text(processedLine));
            }
        }

        // Trim trailing empty lines
        while (!lineComponents.isEmpty() && lineComponents.get(lineComponents.size() - 1).equals(Component.empty())) {
            lineComponents.remove(lineComponents.size() - 1);
        }

        if (lineComponents.isEmpty()) return null;
        if (lineComponents.size() == 1) return lineComponents.get(0);

        net.kyori.adventure.text.TextComponent.Builder builder = Component.text();
        for (int i = 0; i < lineComponents.size(); i++) {
            if (i > 0) builder.append(Component.newline());
            builder.append(lineComponents.get(i));
        }
        return builder.asComponent();
    }

    /**
     * Parses item display name / lore using LegacyComponentSerializer so
     * §/& colors render properly while MiniMessage tags in anvil items cannot inject events.
     */
    private Component parseLegacyItemText(String text) {
        if (text == null || text.isEmpty()) return Component.empty();
        return AMPERSAND_SERIALIZER.deserialize(text.replace('\u00a7', '&'));
    }

    @SuppressWarnings("deprecation")
    private String getRawItemName(ItemStack item) {
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return item.getItemMeta().getDisplayName();
        }
        return capitalize(item.getType().name().replace("_", " "));
    }

    private String capitalize(String str) {
        String[] words = str.toLowerCase().split(" ");
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            if (!word.isEmpty()) {
                sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1)).append(" ");
            }
        }
        return sb.toString().trim();
    }

    private String toRoman(int number) {
        String[] roman = {"O", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        if (number > 0 && number <= 10) return roman[number];
        return String.valueOf(number);
    }
}