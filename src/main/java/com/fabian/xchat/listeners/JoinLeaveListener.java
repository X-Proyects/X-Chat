package com.fabian.xchat.listeners;

import com.fabian.xapi.scheduler.SchedulerUtil;
import com.fabian.xchat.XChat;
import com.fabian.xchat.storage.StorageProvider;
import com.fabian.xchat.storage.YamlStorageProvider;
import com.fabian.xchat.utils.ColorUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Set;
import java.util.UUID;

public class JoinLeaveListener implements Listener {

    private final XChat plugin;

    public JoinLeaveListener(XChat plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getDebugLogger().debug("JoinLeave", "Processing join for " + player.getName() + " (first join: " + !player.hasPlayedBefore() + ")");

        if (plugin.getConfig().getBoolean("join-leave.join.cancel-default", true)) {
            event.setJoinMessage(null);
        }

        if (!player.hasPlayedBefore() && plugin.getConfig().getBoolean("join-leave.first-join.enabled", true)) {
            String firstMsg = plugin.getConfig()
                    .getString("join-leave.first-join.message", "")
                    .replace("%player_name%", player.getName());
            if (!firstMsg.isEmpty()) {
                Component component = ColorUtils.format(player, firstMsg);
                String legacy = ColorUtils.toLegacyString(component);
                for (Player p : Bukkit.getOnlinePlayers()) {
                    ColorUtils.sendComponent(p, component);
                }
                Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(legacy));
                publishCrossServer("join", component, legacy);
            }
        } else if (plugin.getConfig().getBoolean("join-leave.join.enabled", true)) {
            String msg = plugin.getConfig()
                    .getString("join-leave.join.message", "")
                    .replace("%player_name%", player.getName());
            if (!msg.isEmpty()) {
                Component component = ColorUtils.format(player, msg);
                String legacy = ColorUtils.toLegacyString(component);
                for (Player p : Bukkit.getOnlinePlayers()) {
                    ColorUtils.sendComponent(p, component);
                }
                Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(legacy));
                publishCrossServer("join", component, legacy);
            }
        }

        // Publish player list update with UUID so other servers can resolve UUID <-> name
        plugin.publishPlayerUpdate(player.getName(), player.getUniqueId(), true);

        if (plugin.getChatHistoryManager() != null) {
            plugin.getChatHistoryManager().loadPlayer(player.getUniqueId());
        }

        // Asynchronously restore cross-server state from storage (spy, reply target, ignore list)
        StorageProvider sp = plugin.getStorageProvider();
        if (sp != null && !(sp instanceof YamlStorageProvider)) {
            UUID uuid = player.getUniqueId();
            SchedulerUtil.runAsync(plugin, () -> {
                if (!player.isOnline()) return;

                boolean spy = sp.isSpyEnabled(uuid);
                UUID replyTarget = sp.getLastMessageTarget(uuid);
                Set<UUID> ignored = sp.getIgnoredPlayers(uuid);

                SchedulerUtil.runTask(plugin, () -> {
                    if (!player.isOnline()) return;
                    plugin.setSpy(uuid, spy);
                    if (spy) {
                        plugin.getDebugLogger().debug("JoinLeave", "Restored spy state for " + player.getName() + " (enabled)");
                    }
                    if (replyTarget != null) {
                        plugin.setLastMessageTarget(uuid, replyTarget);
                        plugin.getDebugLogger().debug("JoinLeave", "Restored reply target for " + player.getName());
                    }
                    if (ignored != null) {
                        plugin.loadPlayerIgnoreCache(uuid, ignored);
                    }
                });
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        plugin.getDebugLogger().debug("JoinLeave", "Processing leave for " + player.getName());

        if (plugin.getConfig().getBoolean("join-leave.leave.cancel-default", true)) {
            event.setQuitMessage(null);
        }

        if (plugin.getConfig().getBoolean("join-leave.leave.enabled", true)) {
            String msg = plugin.getConfig()
                    .getString("join-leave.leave.message", "")
                    .replace("%player_name%", player.getName());
            if (!msg.isEmpty()) {
                Component component = ColorUtils.format(player, msg);
                String legacy = ColorUtils.toLegacyString(component);
                for (Player p : Bukkit.getOnlinePlayers()) {
                    ColorUtils.sendComponent(p, component);
                }
                Bukkit.getConsoleSender().sendMessage(ChatColor.stripColor(legacy));
                publishCrossServer("quit", component, legacy);
            }
        }

        plugin.publishPlayerUpdate(player.getName(), player.getUniqueId(), false);
        plugin.cleanupPlayer(player.getUniqueId());
    }

    private void publishCrossServer(String channel, Component component, String legacyMessage) {
        if (plugin.getMessagingService() != null && plugin.getMessagingService().isEnabled()) {
            String json = "";
            try {
                json = GsonComponentSerializer.gson().serialize(component);
            } catch (Throwable ignored) {}
            String payload = legacyMessage + "\n" + json;
            plugin.getMessagingService().publish(channel, "", "", plugin.getServerName(), payload);
        }
    }
}