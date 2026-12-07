package com.fabian.xchat.listeners;

import com.fabian.xchat.XChat;
import com.fabian.xchat.utils.ColorUtils;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

public class UnknownCommandListener implements Listener {

    private final XChat plugin;
    private CommandMap cachedCommandMap;
    private Map<String, Command> cachedKnownCommands;

    @SuppressWarnings("unchecked")
    public UnknownCommandListener(XChat plugin) {
        this.plugin = plugin;
        try {
            Field commandMapField = Bukkit.getServer().getClass().getDeclaredField("commandMap");
            commandMapField.setAccessible(true);
            this.cachedCommandMap = (CommandMap) commandMapField.get(Bukkit.getServer());
            if (this.cachedCommandMap instanceof SimpleCommandMap) {
                Field knownCommandsField = SimpleCommandMap.class.getDeclaredField("knownCommands");
                knownCommandsField.setAccessible(true);
                this.cachedKnownCommands = (Map<String, Command>) knownCommandsField.get(this.cachedCommandMap);
            }
        } catch (Exception e) {
            plugin.getDebugLogger().debug("UnknownCommand", "Failed to reflect CommandMap: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUnknownCommand(PlayerCommandPreprocessEvent event) {
        if (!plugin.getConfig().getBoolean("chat-settings.errors.friendly-errors", true)) {
            return;
        }
        if (cachedCommandMap == null) {
            return;
        }

        String message = event.getMessage();
        if (message == null || message.length() <= 1) return;

        String raw = message.substring(1).split(" ")[0].toLowerCase();
        if (raw.isEmpty()) return;

        // Skip proxy/external commands configured to be ignored
        List<String> ignoredCommands = plugin.getConfig().getStringList("chat-settings.errors.ignored-commands");
        for (String ignored : ignoredCommands) {
            if (ignored != null && ignored.equalsIgnoreCase(raw)) {
                return;
            }
        }

        // Check registered commands and aliases using Spigot/Paper-compatible CommandMap reflection
        if (cachedCommandMap.getCommand(raw) != null) return;
        if (cachedKnownCommands != null && cachedKnownCommands.containsKey(raw)) return;

        event.setCancelled(true);
        plugin.getDebugLogger().debug("UnknownCommand", "Unknown command: " + raw + " from " + event.getPlayer().getName());

        String msg = plugin.getConfig().getString("chat-settings.errors.unknown-command", "");
        if (msg == null || msg.isEmpty()) {
            msg = plugin.getLanguageManager().getMessage("unknown-command");
        }
        msg = msg.replace("%command%", raw);
        ColorUtils.sendComponent(event.getPlayer(), ColorUtils.format(event.getPlayer(), msg));
    }
}
