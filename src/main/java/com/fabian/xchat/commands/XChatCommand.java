package com.fabian.xchat.commands;

import com.fabian.xchat.XChat;
import com.fabian.xchat.utils.ColorUtils;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

public class XChatCommand implements CommandExecutor, TabCompleter {

    private final XChat plugin;

    public XChatCommand(XChat plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        plugin.getDebugLogger().debug("XChatCommand", "Command executed by " + sender.getName() + ": /xchat " + (args.length > 0 ? args[0] : "(help)"));
        if (!sender.hasPermission("xchat.admin")) {
            ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("no-permission")));
            return true;
        }

        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "reload":
                plugin.getDebugLogger().debug("XChatCommand", "Reload initiated by " + sender.getName());
                plugin.saveIgnoredPlayers();
                plugin.getConfigManager().reload();
                ColorUtils.reload(plugin.getConfig());
                plugin.reloadDeathsConfig();
                plugin.reloadFormatsConfig();
                plugin.getBroadcastManager().reload();
                plugin.reloadLanguageManager();
                plugin.getTagsManager().loadConfigs();
                plugin.getChatHistoryManager().reload();
                plugin.registerDynamicCommands();
                plugin.reinitCrossServer();
                ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("reloaded")));
                break;

            case "version":
                ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("plugin-version").replace("%version%", plugin.getDescription().getVersion())));
                break;

            case "update":
                if (plugin.getUpdateChecker() != null) {
                    plugin.getUpdateChecker().checkForUpdates(sender);
                } else {
                    ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("update-checker-disabled")));
                }
                break;

            case "locate":
                if (args.length < 2) {
                    String current = plugin.getLanguageManager().getCurrentLanguage();
                    List<String> available = plugin.getLanguageManager().getAvailableLanguages();
                    ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("locate-usage")));
                    ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("locate-current").replace("%current%", current)));
                    ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("locate-available").replace("%available%", String.join(", ", available))));
                } else {
                    String newLang = args[1].toLowerCase();
                    boolean success = plugin.getLanguageManager().setLanguage(newLang);
                    if (success) {
                        plugin.getConfigManager().setValuePreservingComments("settings.language", newLang);
                        ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("locate-success").replace("%lang%", newLang)));
                    } else {
                        List<String> available = plugin.getLanguageManager().getAvailableLanguages();
                        ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("locate-not-found").replace("%lang%", newLang)));
                        ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("locate-available").replace("%available%", String.join(", ", available))));
                    }
                }
                break;

            case "help":
                sendHelp(sender);
                break;

            case "forcemessages":
                if (!sender.hasPermission("xchat.admin.forcemessages")) {
                    ColorUtils.sendComponent(sender, ColorUtils.format(null, plugin.getLanguageManager().getMessage("no-permission")));
                    break;
                }
                handleForceMessages(sender, args);
                break;

            case "debug":
                if (sender instanceof Player) {
                    Player player = (Player) sender;
                    if (plugin.getDebugLogger().getDebugPlayer() != null && plugin.getDebugLogger().getDebugPlayer().equals(player.getUniqueId())) {
                        plugin.getDebugLogger().setDebugPlayer(null);
                        ColorUtils.sendComponent(player,
                                ColorUtils.format(player, "%prefix% <gray>Debug mode: <red>disabled"));
                    } else {
                        plugin.getDebugLogger().setDebugPlayer(player.getUniqueId());
                        ColorUtils.sendComponent(player,
                                ColorUtils.format(player, "%prefix% <gray>Debug mode: <green>enabled <gray>(messages sent to you)"));
                    }
                } else {
                    boolean dbg = plugin.getConfig().getBoolean("debug", false);
                    plugin.getConfigManager().setValuePreservingComments("debug", !dbg);
                    plugin.getDebugLogger().setDebug(!dbg);
                    ColorUtils.sendComponent(sender,
                            ColorUtils.format(null, "%prefix% <gray>Debug mode: " + (!dbg ? "<green>enabled <gray>(console)" : "<red>disabled")));
                }
                break;

            default:
                sendHelp(sender);
                break;
        }

        return true;
    }

    private void handleForceMessages(CommandSender sender, String[] args) {
        if (args.length < 3) {
            String current = plugin.getLanguageManager().getCurrentLanguage();
            ColorUtils.sendComponent(sender, ColorUtils.format(null,
                    plugin.getLanguageManager().getMessage("force-messages-usage")));
            ColorUtils.sendComponent(sender, ColorUtils.format(null,
                    plugin.getLanguageManager().getMessage("force-messages-current").replace("%current%", current)));
            return;
        }

        String mode = args[1].toLowerCase();
        String target = args[2].toLowerCase();

        if (!mode.equals("new") && !mode.equals("keep")) {
            ColorUtils.sendComponent(sender, ColorUtils.format(null,
                    plugin.getLanguageManager().getMessage("force-messages-invalid-mode")));
            return;
        }

        String currentLang = plugin.getLanguageManager().getCurrentLanguage();

        if (mode.equals("keep")) {
            if (target.equals("all")) {
                plugin.getLanguageManager().forceKeep();
                int count = plugin.getLanguageManager().getAvailableLanguages().size();
                ColorUtils.sendComponent(sender, ColorUtils.format(null,
                        plugin.getLanguageManager().getMessage("force-messages-all").replace("%count%", String.valueOf(count))));
            } else {
                List<String> available = plugin.getLanguageManager().getAvailableLanguages();
                if (!available.contains(target) || !target.matches("[a-z0-9_-]+")) {
                    ColorUtils.sendComponent(sender, ColorUtils.format(null,
                            plugin.getLanguageManager().getMessage("language-not-found").replace("%available%", String.join(", ", available))));
                    return;
                }
                String resPath = "messages/" + target + ".yml";
                if (plugin.getResource(resPath) == null) {
                    ColorUtils.sendComponent(sender, ColorUtils.format(null,
                            plugin.getLanguageManager().getMessage("force-messages-no-changes").replace("%lang%", target)));
                    return;
                }
                plugin.getLanguageManager().forceKeep(target);
                if (target.equals(currentLang)) {
                    ColorUtils.sendComponent(sender, ColorUtils.format(null,
                            plugin.getLanguageManager().getMessage("force-messages-success").replace("%lang%", target)));
                } else {
                    ColorUtils.sendComponent(sender, ColorUtils.format(null,
                            plugin.getLanguageManager().getMessage("force-messages-no-changes").replace("%lang%", target)));
                }
            }
        } else {
            if (target.equals("all")) {
                plugin.getLanguageManager().forceNew();
                int count = 0;
                for (String lang : new String[]{"es", "en", "pt", "ja", "ru", "custom"}) {
                    if (plugin.getResource("messages/" + lang + ".yml") != null) {
                        count++;
                    }
                }
                ColorUtils.sendComponent(sender, ColorUtils.format(null,
                        plugin.getLanguageManager().getMessage("force-messages-reset-all").replace("%count%", String.valueOf(count))));
            } else {
                String resPath = "messages/" + target + ".yml";
                if (!target.matches("[a-z0-9_-]+") || plugin.getResource(resPath) == null) {
                    List<String> available = plugin.getLanguageManager().getAvailableLanguages();
                    ColorUtils.sendComponent(sender, ColorUtils.format(null,
                            plugin.getLanguageManager().getMessage("language-not-found").replace("%available%", String.join(", ", available))));
                    return;
                }
                plugin.getLanguageManager().forceNew(target);
                if (target.equals(currentLang)) {
                    ColorUtils.sendComponent(sender, ColorUtils.format(null,
                            plugin.getLanguageManager().getMessage("force-messages-reset-success").replace("%lang%", target)));
                } else {
                    ColorUtils.sendComponent(sender, ColorUtils.format(null,
                            plugin.getLanguageManager().getMessage("force-messages-reset-no-active").replace("%lang%", target)));
                }
            }
        }
    }

    private void sendHelp(CommandSender sender) {
        List<String> help = plugin.getLanguageManager().getMessageList("command-help");
        for (String s : help) {
            ColorUtils.sendComponent(sender, ColorUtils.format(null, s));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> completions = new ArrayList<>();
        if (args.length == 1 && sender.hasPermission("xchat.admin")) {
            String input = args[0].toLowerCase();
            List<String> subcommands = List.of("reload", "version", "update", "locate", "help", "debug", "forcemessages");
            for (String sub : subcommands) {
                if (sub.startsWith(input)) {
                    completions.add(sub);
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("forcemessages") && sender.hasPermission("xchat.admin.forcemessages")) {
            String input = args[1].toLowerCase();
            for (String mode : List.of("new", "keep")) {
                if (mode.startsWith(input)) {
                    completions.add(mode);
                }
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("forcemessages") && sender.hasPermission("xchat.admin.forcemessages")) {
            String input = args[2].toLowerCase();
            List<String> languages = plugin.getLanguageManager().getAvailableLanguages();
            if ("all".startsWith(input)) {
                completions.add("all");
            }
            for (String lang : languages) {
                if (lang.toLowerCase().startsWith(input)) {
                    completions.add(lang);
                }
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("locate") && sender.hasPermission("xchat.admin")) {
            List<String> available = plugin.getLanguageManager().getAvailableLanguages();
            for (String lang : available) {
                if (lang.toLowerCase().startsWith(args[1].toLowerCase())) {
                    completions.add(lang);
                }
            }
        }
        return completions;
    }
}
