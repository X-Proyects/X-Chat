package com.fabian.xchat.managers;

import com.fabian.xapi.scheduler.SchedulerUtil;
import com.fabian.xapi.utils.SoundUtil;
import com.fabian.xchat.XChat;
import com.fabian.xchat.utils.ColorUtils;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class BroadcastManager {

    private final XChat plugin;
    private FileConfiguration config;
    private File configFile;
    private SchedulerUtil.TaskWrapper task;
    private int currentIndex = 0;
    private final Random random = new Random();

    public BroadcastManager(XChat plugin) {
        this.plugin = plugin;
        loadConfig();
    }

    public void loadConfig() {
        plugin.getDebugLogger().debug("BroadcastManager", "Loading announcements config...");
        configFile = new File(plugin.getDataFolder(), "announcements.yml");
        if (!configFile.exists()) {
            plugin.saveResource("announcements.yml", false);
        }
        config = YamlConfiguration.loadConfiguration(configFile);

        startTask();
    }

    private void startTask() {
        if (task != null) {
            task.cancel();
            task = null;
        }

        if (!config.getBoolean("settings.enabled", true)) {
            plugin.getDebugLogger().debug("BroadcastManager", "Announcements disabled in config");
            return;
        }

        int interval = config.getInt("settings.interval", 300);
        if (interval <= 0) return;

        plugin.getDebugLogger().debug("BroadcastManager", "Starting broadcast timer with interval: " + interval + "s");

        task = SchedulerUtil.runAsyncTimer(plugin, () -> {
            SchedulerUtil.runTask(plugin, this::broadcastNext);
        }, interval * 20L, interval * 20L);
    }

    private void broadcastNext() {
        if (Bukkit.getOnlinePlayers().isEmpty()) return;

        ConfigurationSection section = config.getConfigurationSection("announcements");
        if (section == null || section.getKeys(false).isEmpty()) return;

        List<String> keys = new ArrayList<>(section.getKeys(false));

        boolean randomOrder = config.getBoolean("settings.random-order", false);
        String selectedKey;

        if (randomOrder) {
            selectedKey = keys.get(random.nextInt(keys.size()));
        } else {
            if (currentIndex >= keys.size()) {
                currentIndex = 0;
            }
            selectedKey = keys.get(currentIndex++);
        }

        String path = "announcements." + selectedKey;
        List<String> lines = config.getStringList(path + ".lines");
        if (lines.isEmpty()) return;

        String announcementPrefix = config.getString("settings.prefix", "");
        if (announcementPrefix == null) announcementPrefix = "";

        String soundName = config.getString(path + ".sound", "");
        boolean crossServer = config.getBoolean(path + ".cross-server", true);
        boolean showServerPrefix = config.getBoolean(path + ".show-server-prefix", true);

        for (Player p : Bukkit.getOnlinePlayers()) {
            for (String line : lines) {
                String resolved = line.replace("{prefix}", announcementPrefix);
                ColorUtils.sendComponent(p, ColorUtils.format(p, resolved));
            }
            if (!soundName.isEmpty()) {
                SchedulerUtil.runForPlayer(plugin, p, () -> {
                    if (p.isOnline()) {
                        SoundUtil.play(p, soundName, 1.0f, 1.0f);
                    }
                });
            }
        }

        // Publish auto-announcement to other servers via Redis (legacy + JSON components)
        if (crossServer && plugin.getMessagingService() != null && plugin.getMessagingService().isEnabled()) {
            StringBuilder legacyLines = new StringBuilder();
            StringBuilder jsonLines = new StringBuilder();
            for (String line : lines) {
                String resolved = line.replace("{prefix}", announcementPrefix);
                Component comp = ColorUtils.format(null, resolved);
                String legacyLine = ColorUtils.toLegacyString(comp);
                String jsonLine = "";
                try {
                    jsonLine = GsonComponentSerializer.gson().serialize(comp);
                } catch (Throwable ignored) {}
                if (legacyLines.length() > 0) {
                    legacyLines.append("\n");
                    jsonLines.append("\n");
                }
                legacyLines.append(legacyLine);
                jsonLines.append(jsonLine);
            }
            // Cross-server format: "J\n" + (showServerPrefix ? "1" : "0") + "\n" + count + "\n" + legacy lines + "\n" + json lines
            String payload = "J\n" + (showServerPrefix ? "1" : "0") + "\n" + lines.size() + "\n" + legacyLines + "\n" + jsonLines;
            plugin.getMessagingService().publish("broadcast", "Console", "",
                    plugin.getServerName(), payload);
        }
    }

    public void reload() {
        loadConfig();
    }

    public void stop() {
        plugin.getDebugLogger().debug("BroadcastManager", "Stopping broadcast timer");
        if (task != null) {
            task.cancel();
            task = null;
        }
    }
}
